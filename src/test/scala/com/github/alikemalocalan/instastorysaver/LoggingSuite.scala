package com.github.alikemalocalan.instastorysaver

import munit.FunSuite
import scribe.Level

final class LoggingSuite extends FunSuite {
  test("configure initializes plain single-line formatter without throwing") {
    Logging.configure(Level.Info)
    val logger = Logging.logger(getClass)
    logger.info("Scribe logging configured for test verification.")
  }
}
