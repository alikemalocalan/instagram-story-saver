package com.github.alikemalocalan.instastorysaver

import mainargs.ParserForMethods
import munit.FunSuite

final class ConfigSuite extends FunSuite {
  test("readEnv trims values and ignores empty strings") {
    val env = Map(
      "EMPTY" -> "   ",
      "SET" -> "  alice  "
    )
    assertEquals(Config.readEnv("MISSING", env.get), None)
    assertEquals(Config.readEnv("EMPTY", env.get), None)
    assertEquals(Config.readEnv("SET", env.get), Some("alice"))
  }

  test("readFirstEnv prefers primary env key over legacy fallback") {
    val env = Map(
      "DESTINATION_FOLDER" -> "  /data/stories  ",
      "DOWNLOAD_FOLDER" -> "/legacy/stories"
    )
    assertEquals(
      Config.readFirstEnv(Seq("DESTINATION_FOLDER", "DOWNLOAD_FOLDER"), env.get),
      Some("/data/stories")
    )
    assertEquals(
      Config.readFirstEnv(Seq("DESTINATION_FOLDER", "DOWNLOAD_FOLDER"), Map("DOWNLOAD_FOLDER" -> "/legacy").get),
      Some("/legacy")
    )
  }

  test("readBoolean parses common boolean tokens and falls back on invalid values") {
    val env = Map(
      "T1" -> "true",
      "T2" -> " 1 ",
      "T3" -> "YES",
      "F1" -> "false",
      "F2" -> "0",
      "F3" -> "no",
      "BAD" -> "maybe"
    )
    assertEquals(Config.readBoolean("T1", false, env.get), true)
    assertEquals(Config.readBoolean("T2", false, env.get), true)
    assertEquals(Config.readBoolean("T3", false, env.get), true)
    assertEquals(Config.readBoolean("F1", true, env.get), false)
    assertEquals(Config.readBoolean("F2", true, env.get), false)
    assertEquals(Config.readBoolean("F3", true, env.get), false)
    assertEquals(Config.readBoolean("BAD", true, env.get), true)
    assertEquals(Config.readBoolean("MISSING", false, env.get), false)
  }

  test("readNumber falls back to default when missing, malformed, or invalid") {
    val env = Map(
      "BAD" -> "abc",
      "ZERO" -> "0",
      "NEGATIVE" -> "-3",
      "VALID" -> " 14 "
    )
    assertEquals(Config.readNumber("MISSING", 7, _.toInt, _ > 0, env.get), 7)
    assertEquals(Config.readNumber("BAD", 7, _.toInt, _ > 0, env.get), 7)
    assertEquals(Config.readNumber("ZERO", 7, _.toInt, _ > 0, env.get), 7)
    assertEquals(Config.readNumber("NEGATIVE", 7, _.toInt, _ > 0, env.get), 7)
    assertEquals(Config.readNumber("VALID", 7, _.toInt, _ > 0, env.get), 14)
  }

  test("StorySaverCLI builds help text with Config defaults") {
    val help = ParserForMethods(StorySaverCLI).helpText()
    assert(help.contains("--destination-folder"))
    assert(help.contains("--include-highlights"))
    assert(help.contains("--include-feeds"))
    assert(help.contains("--check-interval-days"))
  }
}
