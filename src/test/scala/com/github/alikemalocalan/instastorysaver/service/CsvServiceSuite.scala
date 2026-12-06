package com.github.alikemalocalan.instastorysaver.service

import munit.FunSuite

final class CsvServiceSuite extends FunSuite {
  test("formatTimestamp and parseTimestamp round-trip UTC ISO dates") {
    val epochUtc = 1796515200000L // 2026-12-06T00:00:00Z
    val formatted = CsvService.formatTimestamp(Some(epochUtc))
    assertEquals(formatted, "2026-12-06")
    assertEquals(CsvService.parseTimestamp(formatted), Some(epochUtc))
    assertEquals(CsvService.formatTimestamp(None), "")
    assertEquals(CsvService.parseTimestamp("  "), None)
  }
}
