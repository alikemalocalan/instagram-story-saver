package com.github.alikemalocalan.instastorysaver

import java.io.File
import scala.util.Try

/** Centralized runtime defaults and optional environment-variable overrides. */
object Config {
  val DefaultDestinationFolder: String =
    s"${sys.props.getOrElse("user.home", ".")}${File.separator}instagram-stories"
  val DefaultIncludeHighlights: Boolean = false
  val DefaultIncludeFeeds: Boolean = false
  val DefaultConcurrency: Int = 1
  val DefaultCheckIntervalDays: Int = 7
  val DefaultFollowingCsvFileName: String = "following.csv"
  val DefaultInitialBackfillDays: Int = 30

  val DefaultRetryCount: Int = 3
  val DefaultMinFreeSpaceBytes: Long = 50L * 1024 * 1024
  val DefaultFollowingPageDelayMs: Long = 400L
  val DefaultStoryPageDelayMs: Long = 250L
  val DefaultMediaInfoDelayMs: Long = 100L
  val DefaultUserDelayMs: Long = 500L
  val DefaultMaxFollowingPages: Int = 200

  val DefaultHttpConnectTimeoutSeconds: Long = 15L
  val DefaultHttpRequestTimeoutSeconds: Long = 30L
  val DefaultHttpDownloadTimeoutMinutes: Long = 5L

  private[instastorysaver] def readEnv(
      name: String,
      lookup: String => Option[String] = sys.env.get
  ): Option[String] =
    lookup(name).map(_.trim).filter(_.nonEmpty)

  private[instastorysaver] def readFirstEnv(
      names: Seq[String],
      lookup: String => Option[String] = sys.env.get
  ): Option[String] =
    names.iterator.flatMap(readEnv(_, lookup)).toSeq.headOption

  private[instastorysaver] def readBoolean(
      name: String,
      default: Boolean,
      lookup: String => Option[String] = sys.env.get
  ): Boolean =
    readEnv(name, lookup).map(_.toLowerCase) match {
      case Some("true" | "1" | "yes") => true
      case Some("false" | "0" | "no") => false
      case _                          => default
    }

  private[instastorysaver] def readNumber[A](
      name: String,
      default: A,
      parse: String => A,
      isValid: A => Boolean,
      lookup: String => Option[String] = sys.env.get
  ): A =
    readEnv(name, lookup)
      .flatMap(raw => Try(parse(raw)).toOption)
      .filter(isValid)
      .getOrElse(default)

  // CLI & path defaults
  val destinationFolder: String =
    readFirstEnv(Seq("DESTINATION_FOLDER", "DOWNLOAD_FOLDER")).getOrElse(DefaultDestinationFolder)

  val includeHighlights: Boolean =
    readBoolean("INCLUDE_HIGHLIGHTS", DefaultIncludeHighlights)

  val includeFeeds: Boolean =
    readBoolean("INCLUDE_FEEDS", DefaultIncludeFeeds)

  // Deprecated CLI option; FileService downloads sequentially.
  val concurrency: Int =
    readNumber("CONCURRENCY", DefaultConcurrency, _.toInt, _ > 0)

  val checkIntervalDays: Int =
    readNumber("CHECK_INTERVAL_DAYS", DefaultCheckIntervalDays, _.toInt, _ > 0)

  val followingCsvFileName: String =
    readEnv("FOLLOWING_CSV_FILE").getOrElse(DefaultFollowingCsvFileName)

  val initialBackfillDays: Int =
    readNumber("INITIAL_BACKFILL_DAYS", DefaultInitialBackfillDays, _.toInt, _ >= 0)

  // Download, retry & rate-limit settings
  val retryCount: Int =
    readNumber("RETRY_COUNT", DefaultRetryCount, _.toInt, _ > 0)

  val minFreeSpaceBytes: Long =
    readNumber("MIN_FREE_SPACE_BYTES", DefaultMinFreeSpaceBytes, _.toLong, _ >= 0L)

  val followingPageDelayMs: Long =
    readNumber("FOLLOWING_PAGE_DELAY_MS", DefaultFollowingPageDelayMs, _.toLong, _ >= 0L)

  val storyPageDelayMs: Long =
    readNumber("STORY_PAGE_DELAY_MS", DefaultStoryPageDelayMs, _.toLong, _ >= 0L)

  val mediaInfoDelayMs: Long =
    readNumber("MEDIA_INFO_DELAY_MS", DefaultMediaInfoDelayMs, _.toLong, _ >= 0L)

  val userDelayMs: Long =
    readNumber("USER_DELAY_MS", DefaultUserDelayMs, _.toLong, _ >= 0L)

  val maxFollowingPages: Int =
    readNumber("MAX_FOLLOWING_PAGES", DefaultMaxFollowingPages, _.toInt, _ > 0)

  // HTTP timeout settings
  val httpConnectTimeoutSeconds: Long =
    readNumber("HTTP_CONNECT_TIMEOUT_SECONDS", DefaultHttpConnectTimeoutSeconds, _.toLong, _ > 0L)

  val httpRequestTimeoutSeconds: Long =
    readNumber("HTTP_REQUEST_TIMEOUT_SECONDS", DefaultHttpRequestTimeoutSeconds, _.toLong, _ > 0L)

  val httpDownloadTimeoutMinutes: Long =
    readNumber("HTTP_DOWNLOAD_TIMEOUT_MINUTES", DefaultHttpDownloadTimeoutMinutes, _.toLong, _ > 0L)
}
