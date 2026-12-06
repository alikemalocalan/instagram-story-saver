package com.github.alikemalocalan.instastorysaver

import scribe.{Level, Logger}
import scribe.format.*

/** Central Scribe logging setup shared across CLI and services. */
object Logging {
  private val PlainFormatter: Formatter =
    formatter"$date $level $className - $messages$mdc"

  private var configured = false

  /** Configures root logging once at runtime with plain single-line output (no ANSI colors). */
  def configure(minimumLevel: Level = Level.Info): Unit = synchronized {
    if (!configured) {
      Logger.root
        .clearHandlers()
        .withHandler(
          formatter = PlainFormatter,
          minimumLevel = Some(minimumLevel)
        )
        .replace()
      configured = true
    }
  }

  def logger(cls: Class[?]): Logger =
    Logger(cls.getName)
}
