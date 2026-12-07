import scala.scalanative.build.{GC, Mode, NativeConfig}

// ==============================================================================
// Instagram Story Saver - Modern Scala 3 Build Definition (sbt 2.1 + CrossProject)
// ==============================================================================

ThisBuild / organization := "com.github.alikemalocalan"
ThisBuild / scalaVersion := "3.9.0"
ThisBuild / version := "1.0.0"

val upickleVersion = "4.4.3"
val mainargsVersion = "0.7.8"
val scribeVersion = "3.19.0"
val sttpVersion = "4.1.5"
val scalaJavaTimeVersion = "2.11.0"
val munitVersion = "1.3.6"

lazy val root = project
  .in(file("."))
  .aggregate(appJVM)
  .settings(
    name := "instastorysaver-root",
    Compile / unmanagedSourceDirectories := Seq.empty,
    Compile / unmanagedResourceDirectories := Seq.empty,
    Test / unmanagedSourceDirectories := Seq.empty,
    Test / unmanagedResourceDirectories := Seq.empty,
    assembly := (appJVM / assembly).value
  )

lazy val app = crossProject(JVMPlatform, NativePlatform)
  .crossType(CrossType.Pure)
  .in(file("."))
  .settings(
    name := "instastorysaver",
    Compile / mainClass := Some("com.github.alikemalocalan.instastorysaver.StorySaverCLI"),
    // sbt 2's `test` behaves like testQuick; always run the full fixture suite.
    Test / test := (Test / testOnly).toTask(" *").value,
    scalacOptions ++= Seq(
      "-source:3.9",
      "-encoding",
      "utf-8",
      "-deprecation",
      "-feature",
      "-unchecked"
    ),
    libraryDependencies ++= Seq(
      "com.lihaoyi" %% "upickle" % upickleVersion,
      "com.lihaoyi" %% "mainargs" % mainargsVersion,
      "com.outr" %% "scribe" % scribeVersion,
      "org.scalameta" %% "munit" % munitVersion % Test
    )
  )
  .jvmConfigure(_.enablePlugins(JavaAppPackaging, GraalVMNativeImagePlugin))
  .jvmSettings(
    // --------------------------------------------------------------------------
    // GraalVM Native Image Settings
    // --------------------------------------------------------------------------
    graalVMNativeImageOptions ++= {
      val isMac = System.getProperty("os.name", "").toLowerCase.contains("mac")
      val baseOptions = Seq(
        "-H:+UnlockExperimentalVMOptions",
        "--no-fallback",
        "-Os",
        "-march=armv8-a",
        "-R:MinHeapSize=16m",
        "-R:MaxHeapSize=64m",
        "-H:-IncludeStackTraces",
        "--enable-https",
        "--enable-http",
        "--install-exit-handlers"
      )
      if (isMac) {
        baseOptions ++ Seq(
          "-H:NativeLinkerOption=-Wl,-dead_strip"
        )
      } else {
        baseOptions ++ Seq(
          "-H:+StripDebugInfo",
          "-H:NativeLinkerOption=-Wl,--gc-sections",
          "-H:NativeLinkerOption=-Wl,-z,relro,-z,now"
        )
      }
    },

    // --------------------------------------------------------------------------
    // Assembly Fat JAR Merge Strategies
    // --------------------------------------------------------------------------
    assembly / assemblyJarName := s"${name.value}.jar",
    assembly / mainClass := Some("com.github.alikemalocalan.instastorysaver.StorySaverCLI"),
    assembly / assemblyMergeStrategy := {
      case PathList("META-INF", "services", _*)                                                => MergeStrategy.concat
      case PathList("META-INF", "versions", _*)                                                => MergeStrategy.first
      case PathList("META-INF", "maven", _*)                                                   => MergeStrategy.discard
      case PathList("META-INF", "proguard", _*)                                                => MergeStrategy.discard
      case PathList("META-INF", "MANIFEST.MF" | "INDEX.LIST" | "DEPENDENCIES" | "NOTICE" | "NOTICE.txt" | "LICENSE" | "LICENSE.txt") => MergeStrategy.discard
      case PathList("META-INF", p @ _*) if p.exists(_.toLowerCase.contains("notice")) || p.exists(_.toLowerCase.contains("license")) => MergeStrategy.discard
      case PathList("module-info.class")                                                       => MergeStrategy.discard
      case path if path.endsWith(".SF") || path.endsWith(".DSA") || path.endsWith(".RSA")      => MergeStrategy.discard
      case path if path.endsWith(".md") || path.endsWith(".markdown") || path.endsWith(".txt") => MergeStrategy.discard
      case path if path.toLowerCase.contains("license") || path.toLowerCase.contains("notice") => MergeStrategy.discard
      // Scala 3 TASTy metadata is compile-time only; not needed at runtime or in native-image.
      case path if path.endsWith(".tasty")                                                     => MergeStrategy.discard
      case other => MergeStrategy.defaultMergeStrategy(other)
    }
  )
  .nativeSettings(
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core" % sttpVersion,
      "io.github.cquiroz" %% "scala-java-time" % scalaJavaTimeVersion
    ),
    nativeConfig ~= configureNative,
    Test / nativeConfig ~= (cfg => configureNative(cfg).withEmbedResources(true))
  )

def configureNative(cfg: NativeConfig): NativeConfig = {
  val isMac = System.getProperty("os.name", "").toLowerCase.contains("mac")
  val staticBuild =
    sys.props.get("scalanative.static").contains("true") ||
      sys.env.get("SCALANATIVE_STATIC").contains("true")
  val extraLinkOpts =
    sys.env
      .get("SCALANATIVE_LINK_OPTS")
      .map(_.trim.split("\\s+").toSeq.filter(_.nonEmpty))
      .getOrElse(Seq.empty)

  val macHomebrewLibDir = file("/opt/homebrew/lib")
  val defaultOpts =
    if (!staticBuild && isMac && macHomebrewLibDir.exists()) Seq(s"-L${macHomebrewLibDir.getAbsolutePath}")
    else Seq.empty

  val staticOpts =
    if (staticBuild) Seq("-static") ++ extraLinkOpts
    else extraLinkOpts

  val releaseMode =
    if (staticBuild) Mode.releaseFast
    else cfg.mode

  val withClang = sys.env
    .get("SCALANATIVE_CLANG")
    .filter(_.nonEmpty)
    .fold(cfg)(p => cfg.withClang(file(p).toPath))
  val withClangPP = sys.env
    .get("SCALANATIVE_CLANGPP")
    .filter(_.nonEmpty)
    .fold(withClang)(p => withClang.withClangPP(file(p).toPath))

  withClangPP
    .withMode(releaseMode)
    .withGC(GC.immix)
    .withLinkingOptions(cfg.linkingOptions ++ defaultOpts ++ staticOpts)
}

lazy val appJVM = app.jvm
lazy val appNative = app.native
