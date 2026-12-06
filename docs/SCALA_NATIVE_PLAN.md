# Scala Native Support & Static Alpine/OpenWrt Plan

This document describes the architecture, build setup, and operational details of the experimental **Scala Native (`0.5.12`)** target for `instagram-story-saver`, alongside the default **JVM Fat JAR** and **GraalVM native-image** builds.

> **Status**: Implemented as an optional `crossProject` target (`appNative`) on `sbt 2.1.2` + `sbt-scala-native-crossproject 1.4.0`. Default CI and `sbt "clean; compile; test; assembly"` continue to target `appJVM`.

---

## 1. Cross-Platform Architecture (`CrossType.Pure`)

The project is split into `root`, `appJVM`, and `appNative` using `sbt-scala-native-crossproject` with `CrossType.Pure`:

| Layer | Path | Implementation |
| :--- | :--- | :--- |
| Shared domain, CLI, JSON, CSV | `src/` | Pure Scala 3.9.0, `uPickle`, `mainargs`, `scribe`, `java.nio.file`, `java.time` (backed by `scala-java-time` on Native) |
| Shared HTTP contract | `src/.../service/web/HttpGateway.scala` | `HttpCall`, `execute`, `downloadToPath`, and pure-Scala UTF-8 `formBody` (no `java.net.URLEncoder`) |
| JVM transport | `.jvm/.../service/web/InstagramHttpClient.scala` | JDK 21+ `java.net.http.HttpClient` |
| JVM filesystem check | `.jvm/.../service/PlatformFiles.scala` | `Files.getFileStore(path).getUsableSpace` |
| Native transport | `.native/.../service/web/InstagramHttpClient.scala` | `sttp.client4.curl.CurlBackend` (`libcurl`) |
| Native filesystem check | `.native/.../service/PlatformFiles.scala` | POSIX `statvfs` via `scala.scalanative.posix.sys.statvfs` |

Key design boundaries:

- **No JVM-only APIs in shared `src/`**: `java.net.http`, `java.net.URLEncoder`, and `FileStore` stay strictly under `.jvm/`.
- **Resource embedding for Native tests**: `Test / nativeConfig` enables `.withEmbedResources(true)` so `InstagramGraphQlSuite` fixtures under `src/test/resources/graphql/` run inside the compiled Native test binary via `getResourceAsStream`.
- **Same error observability**: Login redirects (`IOException`), HTTP status checks, `[GRAPHQL-SHAPE]`, and `[GRAPHQL-ERROR]` behave consistently across JVM and Native.

---

## 2. Corrections & Lessons Learned from Implementation

Several assumptions in the initial migration notes changed when verified against `sbt 2.1.2` and Alpine `musl`:

1. **Use `%%` (not `%%%`) in `sbt 2.1.2`**:
   Even with `sbt-scala-native-crossproject 1.4.0`, `sbt 2.1.2` rejects `%%%` (`value %%% is not a member of String`). In sbt 2.x, `%%` is platform-aware automatically when `ScalaNativePlugin` is active, resolving `_native0.5_3` artifacts for `appNative` and `_3` artifacts for `appJVM`.
2. **`scala-java-time` is required**:
   Shared `CsvService` uses `java.time.{Instant, LocalDate, LocalDateTime, ZoneOffset}` and `DateTimeFormatter.ISO_LOCAL_DATE`. Therefore `io.github.cquiroz %% "scala-java-time" % "2.7.0"` must stay in `.nativeSettings`.
3. **`Test / test` override for sbt 2.x**:
   `sbt 2` makes `test` behave like `testQuick` by default. `build.sbt` sets `Test / test := (Test / testOnly).toTask(" *").value` so `sbt test` and `sbt appNative/test` always execute all suites.
4. **Alpine `musl` static linking nuances (`Dockerfile.alpine-arm64`)**:
   - **No `c-ares-static` package**: In Alpine 3.22, `libcares.a` is shipped inside `c-ares-dev`.
   - **GCC LTO archives vs `ld.lld`**: Alpine compiles `libbrotli*.a` and `libpsl.a` with GCC LTO, which `ld.lld` cannot link directly. The `sn-clang` / `sn-clang++` wrapper compiles objects with `clang` / `clang++` and performs the final link with `/usr/bin/g++ -static`, using `pkg-config --static --libs libcurl libidn2` inside `-Wl,--start-group ... -Wl,--end-group`.
   - **`-Wl,--eh-frame-hdr` is mandatory with `g++ -static`**: GNU `ld` omits `PT_GNU_EH_FRAME` when linking statically unless `-Wl,--eh-frame-hdr` is explicitly passed. Scala Native's bundled `libunwind` relies on `PT_GNU_EH_FRAME` via `dl_iterate_phdr`; without this flag, throwing any Scala exception inside `scalanative_throw` (`Try(...)`, `intercept[...]`, `EOFException` in test RPC) terminates with `SIGABRT` (exit `134`).
5. **OpenWrt CA certificate layout**:
   - Alpine's static `libcurl.a` compiles in `/etc/ssl/cert.pem` (`CURLOPT_CAINFO`) and `/etc/ssl/certs`.
   - On OpenWrt, installing `ca-bundle` creates `/etc/ssl/certs/ca-certificates.crt` and symlinks `/etc/ssl/cert.pem -> /etc/ssl/certs/ca-certificates.crt`, so TLS verification works out-of-the-box without bypassing verification.
   - If `/etc/ssl/cert.pem` is absent on another target distro (causing `curl error 77` / `SSL_CACERT_BADFILE`), `.native/.../InstagramHttpClient.scala` appends an explicit hint pointing to `ca-bundle` / `/etc/ssl/cert.pem`.

---

## 3. Build, Test & Packaging Matrix

### JVM (Primary / Default CI)

Run via [.github/workflows/scala.yml](../.github/workflows/scala.yml):

```bash
sbt "clean; compile; test; assembly"
```

- Output fat JAR: `target/out/jvm/scala-3.9.0/instastorysaver/instastorysaver.jar`
- GraalVM ARM64 Linux bundle: `./build-arm64.sh` (uses `Dockerfile.arm64`)

### Static Linux / OpenWrt ARM64 (`musl`) via Scala Native (Experimental)

Local Docker build script:

```bash
./build-alpine-arm64.sh
```

What it does (via [Dockerfile.alpine-arm64](../Dockerfile.alpine-arm64)):

1. Starts from `alpine:3.22` (`linux/arm64`) with `openjdk21-jdk`, `sbt 2.1.2`, `clang`, `build-base`, `curl-static`, and transitive static TLS/DNS/compression archives (`openssl-libs-static`, `nghttp2-static`, `zlib-static`, `zstd-static`, `brotli-static`, `libpsl-static`, `libidn2-static`, `libunistring-static`, `c-ares-dev`).
2. Installs `/usr/local/bin/sn-clang` & `sn-clang++` (`SCALANATIVE_STATIC=true`, `Mode.releaseFast`, `GC.immix`).
3. Runs `sbt "appNative/test; appNative/nativeLink"`.
4. Strips `instastorysaver` into `/dist/instastorysaver`, checks `--help`, verifies static linkage via `ldd` (`Not a valid dynamic program`), and exports `instastorysaver-linux-musl-arm64/instastorysaver`.

On-demand GitHub Actions build & OpenWrt verification:

- [.github/workflows/build-openwrt-arm64.yml](../.github/workflows/build-openwrt-arm64.yml) (`workflow_dispatch` on `ubuntu-24.04-arm`): builds `Dockerfile.alpine-arm64`, runs `appNative/test`, verifies the binary directly inside `openwrt/rootfs:armsr-armv8-openwrt-24.10` (`--help`, static `ldd`, `opkg install ca-bundle`, optional HTTPS smoke test + missing-CA hint), uploads artifacts, and optionally attaches `instastorysaver-linux-musl-arm64.tar.gz` to a GitHub release when `tag` is provided.

### Local Dynamic Scala Native Commands (Optional)

```bash
sbt appNative/Test/compile
sbt "appNative/test; appNative/nativeLink"
```

> **macOS note**: Dynamic linking requires `curl` and `libidn2` headers/libraries (e.g., Homebrew under `/opt/homebrew/lib`, configured automatically in `configureNative` inside `build.sbt`). If `libidn2` is not installed locally on macOS, compile-only checks (`sbt appNative/Test/compile`) work locally while full link/test runs inside `Dockerfile.alpine-arm64`.

---

## 4. Verification & Acceptance Criteria

Every change touching `appNative`, `HttpGateway`, `PlatformFiles`, or `Dockerfile.alpine-arm64` should satisfy:

1. **JVM regression & assembly**:
   ```bash
   sbt "clean; compile; test; assembly"
   ```
2. **Static Alpine ARM64 Native suite & link**:
   ```bash
   ./build-alpine-arm64.sh
   ```
   - `sbt "appNative/test"` passes all test suites (`ConfigSuite`, `LoggingSuite`, `CsvServiceSuite`, `FileServiceSuite`, `InstagramGraphQlSuite`) with zero errors.
   - `instastorysaver-linux-musl-arm64/instastorysaver --help` prints CLI options.
   - `ldd` confirms no dynamic library dependencies.
3. **HTTPS / TLS runtime smoke test (never using real cookies/tokens)**:
   Verify in a minimal `alpine:3.22` (`linux/arm64`) container with dummy credentials that HTTPS requests reach `www.instagram.com` cleanly (e.g., logging expected `HTTP 302` / login redirect without crashing) and fail properly if CA certificates are removed.

---

## 5. Security & Scope Guardrails

- Never commit real cookies, `sessionid`, `csrftoken`, or private configs. Test fixtures must use `cdn.example.com` and dummy values only.
- TLS peer/host verification must never be disabled in `CurlBackend`.
- Scala Native remains an optional/experimental target; JVM fat JAR builds and `AGENTS.md` rules remain unchanged.
