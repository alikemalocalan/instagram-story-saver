# Migration Notes

This document summarizes the dependency, transport, logging, and build migrations in this project:

- OkHttp → `HttpGateway` abstraction (`java.net.http.HttpClient` on JVM; experimental `sttp.client4` `CurlBackend` on Scala Native)
- json-android → uPickle JSON (`com.lihaoyi:upickle`) + typed DTOs
- SLF4J / Logback + Typesafe Config → `scribe` (`com.outr:scribe`) + pure-Scala env-backed `Config`
- Single-project sbt 2.0 → `sbt 2.1.2` + `sbt-scala-native-crossproject` (`appJVM` + optional `appNative`)

Preserved behavior: story/feed/highlight downloads, web session cookie/CSRF flow, following-list pagination, GraphQL "Not Found" handling, download retry/backoff, and safe writes via `.part` + atomic move.

---

## 1. HTTP layer: OkHttp → `HttpGateway` (Java HTTP & Experimental Scala Native `CurlBackend`)

### Dependencies removed / added

| Status | Dependency |
| :--- | :--- |
| Removed | `com.squareup.okhttp3:okhttp-jvm:5.5.0` |
| Removed | `com.squareup.okio:okio:3.18.2` |
| Removed | `org.jetbrains.kotlin:kotlin-stdlib:2.4.20` |
| JVM (`appJVM`) | JDK 21+ `java.net.http.HttpClient` |
| Native (`appNative`) | `com.softwaremill.sttp.client4:core:4.1.4` (`CurlBackend` + `libcurl`) |

`dependencyOverrides`, the JitPack resolver, and all OkHttp/Okio/Kotlin remnants in assembly and native-image settings were removed.

### Mapping

| OkHttp | Current implementation |
| :--- | :--- |
| `OkHttpClient` | `.jvm/.../InstagramHttpClient` (`HttpClient.newBuilder()`) / `.native/.../InstagramHttpClient` (`CurlBackend()`) |
| Header normalization via `Interceptor` | `HttpConstants.DefaultHeaders` + `HttpCall.headers` |
| `Request.Builder` / `.header()` | `HttpCall(method, url, headers, body, timeoutSeconds)` |
| `FormBody.Builder` | Shared pure-Scala UTF-8 `HttpGateway.formBody(...)` (no `java.net.URLEncoder`) |
| `.post(body)` | `HttpCall("POST", url, headers, Some(body))` |
| `.followRedirects(false)` + redirect interceptor | `HttpClient.Redirect.NEVER` (JVM) / `.followRedirects(false)` (sttp) + `checkLoginRedirect` in `InstagramHttpClient.execute` |
| `response.body().string()` | UTF-8 `String` returned via `(Int, String)` from `HttpGateway.execute` |
| `ConnectionPool`, `readTimeout` | Connect timeout `15s` + per-request timeout `30s` (configurable via `Config`) |
| `httpClient.dispatcher().executorService().shutdown()` | `HttpGateway.close()` (`HttpClient.close()` / `backend.close()`) |
| `body.byteStream()` for media downloads | `HttpGateway.downloadToPath(url, targetPath)` (`InputStream.transferTo` on JVM, `asPath` on Native) |
| `FileStore` free-space check | `PlatformFiles.usableSpace(path)` (`Files.getFileStore` on JVM, POSIX `statvfs` on Native) |

### Behavior notes

- Cookies and `x-csrftoken` are still sent manually through `InstagramSession`; neither JDK `HttpClient` nor `CurlBackend` uses a persistent cookie jar.
- API calls do not follow redirects (`HttpClient.Redirect.NEVER` / `.followRedirects(false)`). If `Location` contains `/accounts/login/` or `login`, an `IOException` is thrown; other 3xx responses are returned to the caller as before.
- Media downloads allow redirects (`HttpClient.Redirect.ALWAYS` / `.followRedirects(true)`); retry/backoff, free-space checks, `.part` temporary files, and `ATOMIC_MOVE` logic are unchanged.
- The `authority` header was removed; `Host`/`:authority` is derived from the URI.
- Requests do not ask for `Accept-Encoding`; responses are read as identity.
- Java 21+ is required on JVM (`HttpClient.close()` is available from Java 21).
- On Scala Native static Alpine builds, missing `/etc/ssl/cert.pem` raises an actionable hint pointing to OpenWrt `ca-bundle` (`/etc/ssl/certs/ca-certificates.crt` → `/etc/ssl/cert.pem`).

### Example

```scala
val call = HttpCall(
  method = "POST",
  url = GraphQlContract.GraphQlEndpoint,
  headers = graphQlHeaders(referer),
  body = Some(httpGateway.formBody(Seq("doc_id" -> docId, "variables" -> ujson.write(variables))))
)

val (status, body) = httpGateway.execute(call)
```

---

## 2. JSON layer: json-android → uPickle

### Dependencies removed / added

| Status | Dependency |
| :--- | :--- |
| Removed | `com.github.ErrorxCode:json-android:1.0` (JitPack) |
| Removed | `io.circe:circe-core/parser/generic:0.14.17` (Cats + Jawn chain) |
| Added | `com.lihaoyi:upickle:4.4.3` |

### Mapping

| json-android | uPickle / typed DTO layer |
| :--- | :--- |
| `JSONObject` / `JSONArray` | `ujson.Value` for intermediate JSON; typed `case class` DTOs for response shapes |
| `new JSONObject(raw)` | `InstagramJsonParser.parseJson(raw)` → `Option[Value]`, then `decodeDto[A]` |
| `obj.optJSONObject("x")` | `Option[...] = None` DTO field, populated by `macroRW` |
| `obj.optJSONArray("x")` | `Option[List[A]] = None` field, normalized with `values(...)` |
| `obj.optString("x", "")` | `Option[String] = None` field, normalized with `nonEmpty(...)` |
| `obj.optInt/optLong("x")` | `Option[Int]` / `Option[Long]` fields |
| `JSONObject.NULL` | `ujson.Null` / `None` |
| `jsonObject.toString` | `ujson.write(value)` |
| `new JSONArray().put(...)` | `ujson.Arr(...)` or typed DTO lists |
| `obj.getJSONArray("errors")` | `GraphQlErrorResponse.errors: Option[List[GraphQlError]]` |

Shared helpers (`parseJson`, `decodeDto`, `values`, `nonEmpty`, `url`, `warnOnMissingShape`) keep all parsing code independent of HTTP and free of manual key traversal.

### Error and empty-data behavior

- Malformed JSON logs a warning and returns `None` instead of throwing; callers continue with `ujson.Obj()`.
- If the GraphQL `errors` array contains `summary: "Not Found"`, an empty reels response is produced; other errors become `IOException`.
- If `xdt_viewer.user` is missing or null, the session is considered expired and `IllegalStateException` is thrown.

### Stories HTML parsing fix

The preloaded state on `/stories/<user>/` sometimes contains extra root fields such as `,"extensions":...` after the main JSON. `extractJsonObject` finds the end of the object starting at `{` by counting balanced braces while respecting strings and escapes, ignoring trailing fields.

---

## 3. Logging & Configuration: SLF4J + Typesafe Config → Scribe + Env `Config`

### Dependencies removed / added

| Status | Dependency |
| :--- | :--- |
| Removed | `ch.qos.logback:logback-classic` / SLF4J (`org.slf4j`) |
| Removed | `com.typesafe:config` (`application.conf`) |
| Added | `com.outr:scribe:3.19.0` |

### Key changes

- `Logging.scala`: configures `scribe.Logger.root` once via `Logging.configure()` with `PlainFormatter` (`$date $level $className - $messages$mdc`), avoiding ANSI escape sequences and working uniformly on JVM, GraalVM native-image, and Scala Native.
- `Config.scala`: replaces HOCON config parsing with typed Scala defaults and environment variable readers (`readEnv`, `readFirstEnv`, `readBoolean`, `readNumber`).
- `build.sbt`: removed the obsolete `--initialize-at-build-time=org.slf4j,com.typesafe.config` option from `graalVMNativeImageOptions`.

---

## 4. Build, CrossProject, GraalVM & Experimental Scala Native Settings

| Setting | Value |
| :--- | :--- |
| Scala | `3.9.0` |
| sbt | `2.1.2` |
| sbt-native-packager | `1.13.0` |
| sbt-assembly | `2.5.0` |
| sbt-scala-native | `0.5.12` |
| sbt-scala-native-crossproject | `1.4.0` (`CrossType.Pure`) |
| Java (JVM / GraalVM) | `21+` |
| Native extra dependencies | `sttp.client4:4.1.4`, `scala-java-time:2.7.0` |

Key build files:

- `build.sbt` — `root` aggregates `appJVM` and forwards `assembly := (appJVM / assembly).value`; `app = crossProject(JVMPlatform, NativePlatform).crossType(CrossType.Pure)` uses sbt 2 platform-aware `%%` syntax, `Test / test := (Test / testOnly).toTask(" *").value`, GraalVM options, assembly merge strategy, and `configureNative`.
- `project/plugins.sbt` — `sbt-native-packager`, `sbt-assembly`, `sbt-scala-native`, `sbt-scala-native-crossproject`.
- `project/build.properties` — `sbt.version=2.1.2`.
- `Dockerfile.arm64` / `build-arm64.sh` — GraalVM ARM64 Linux bundle.
- `Dockerfile.alpine-arm64` / `build-alpine-arm64.sh` / `.github/workflows/build-openwrt-arm64.yml` — Experimental static Alpine `musl` ARM64 Scala Native binary + OpenWrt 24.10 verification (see [SCALA_NATIVE_PLAN.md](SCALA_NATIVE_PLAN.md)).

Current `graalVMNativeImageOptions` in `build.sbt` (plus platform-specific `-Wl,-dead_strip` on macOS or `-H:+StripDebugInfo`, `-Wl,--gc-sections`, `-Wl,-z,relro,-z,now` on Linux):

```
-H:+UnlockExperimentalVMOptions
--no-fallback
-Os
-march=armv8-a
-R:MinHeapSize=16m
-R:MaxHeapSize=64m
-H:-IncludeStackTraces
--enable-http
--enable-https
--install-exit-handlers
```

`--enable-http` / `--enable-https` are required by `java.net.http.HttpClient` and were kept. Neither uPickle nor Scribe requires build-time initialization flags.

The compiler source level is pinned with `-source:3.9`, and `assembly` discards compile-only `*.tasty` files (reducing the Circe-era fat JAR from 14.1 MB / 7,789 entries down to 8.0 MB / 4,747 entries during the uPickle migration).

---

## 5. Verification

Default JVM build, unit/fixture tests, and fat JAR assembly:

```bash
sbt "clean; compile; test; assembly"
```

After building `target/out/jvm/scala-3.9.0/instastorysaver/instastorysaver.jar`, confirm no removed library classes remain:

```bash
jar tf target/out/jvm/scala-3.9.0/instastorysaver/instastorysaver.jar \
  | grep -Ei "okhttp|okio|kotlin|android/org/json|logback|typesafe"   # no output expected
```

Experimental static Linux/OpenWrt ARM64 (`musl`) Scala Native build & tests:

```bash
./build-alpine-arm64.sh
```

---

## 6. Agent-friendly safeguards

So AI agents can react quickly when Instagram GraphQL changes again:

- `GraphQlContract.scala`: single source of truth for doc ids, URLs, operations, and expected response paths.
- `InstagramJsonParser`: `[GRAPHQL-SHAPE]` warning when an expected path disappears; `[GRAPHQL-ERROR]` for GraphQL/HTTP errors.
- `src/test/resources/graphql/`: sanitized response fixtures.
- `src/test/scala/.../InstagramGraphQlSuite.scala`: fixture-based regression tests (`sbt test`).
- `AGENTS.md` and [GRAPHQL_PLAYBOOK.md](GRAPHQL_PLAYBOOK.md): symptom → file mapping and step-by-step response guide.

A typical change touches: `GraphQlContract.scala` + the relevant DTO + fixture + test.

---

## 7. Typed DTO + uPickle codec layer

Manual JSON traversal with `objField` / `arrField` / `str` / `int` / `long` was removed from `InstagramJsonParser`. Wire shapes now live in typed models, and domain conversion is a separate layer.

| File | Purpose |
| :--- | :--- |
| `service/web/dto/InstagramDtos.scala` | `case class` mirrors of Instagram JSON fields; optional fields are `Option[...] = None` |
| `service/web/InstagramDecoders.scala` | All uPickle `ReadWriter`s defined in one place with `macroRW` |
| `service/web/InstagramJsonParser.scala` | Codec selection, DTO → domain conversion, `[GRAPHQL-SHAPE]` warnings |

Key points:

- uPickle only tolerates missing keys when the case class field has a default, so every optional DTO field uses `Option[...] = None`. The `values(...)` helper converts `None` to `Nil` at the domain boundary.
- Fields such as `pk` / reel `id` / `media_ids` may arrive as strings or numbers; `StringOrNumber` uses uPickle's `Reader[String]`, which preserves the raw JSON number text.
- `MediaItem` → `Edge[MediaItem]` (carousel) is recursive, so `mediaItemRW` is declared as a `lazy given`.
- Use `import InstagramDecoders.{given, *}` so the `given`s are visible; a plain `import InstagramDecoders.*` is not enough.
- GraphQL `errors` are decoded with the `GraphQlErrorResponse` DTO; "Not Found" behavior is unchanged.
- `stories_wrong_shape.json` verifies that `parseStories` does not throw on an unexpected response shape.
