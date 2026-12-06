package com.github.alikemalocalan.instastorysaver

import com.github.alikemalocalan.instastorysaver.service.InstaService
import com.github.alikemalocalan.instastorysaver.service.web.{InstagramHttpClient, InstagramSession}
import mainargs.{ParserForMethods, arg, main}
import scribe.Logger

import scala.util.{Failure, Success, Try}

object StorySaverCLI {
  private val logger: Logger = Logging.logger(getClass)

  private def createInstagramClient(
      username: String,
      sessionId: String,
      csrfToken: String
  ): InstagramSession =
    if (sessionId.trim.nonEmpty && csrfToken.trim.nonEmpty) {
      InstaService.fromSession(sessionId.trim, csrfToken.trim, username)
    } else {
      throw new IllegalArgumentException("Both --session-id and --csrf-token must be provided.")
    }

  @main
  def run(
      @arg(name = "username", doc = "Instagram username")
      username: String,
      @arg(name = "session-id", doc = "Instagram sessionid cookie value (required)")
      sessionId: String,
      @arg(name = "csrf-token", doc = "Instagram csrftoken cookie value (required)")
      csrfToken: String,
      @arg(name = "destination-folder", doc = "Destination folder path for downloaded media")
      destinationFolder: String = Config.destinationFolder,
      @arg(name = "include-highlights", doc = "Also download profile story highlights")
      includeHighlights: Boolean = Config.includeHighlights,
      @arg(name = "include-feeds", doc = "Also download recent user feed posts")
      includeFeeds: Boolean = Config.includeFeeds,
      @arg(name = "concurrency", doc = "Deprecated: downloads are sequential; value is ignored")
      concurrency: Int = Config.concurrency,
      @arg(name = "check-interval-days", doc = "Days before re-checking feeds/highlights via following.csv (default: 7)")
      checkIntervalDays: Int = Config.checkIntervalDays
  ): Unit = {
    Logging.configure()
    if (concurrency != 1) {
      logger.warn("--concurrency is deprecated; downloads are sequential and this value is ignored.")
    }

    try {
      Try {
        val session = createInstagramClient(username, sessionId, csrfToken)
        given InstagramSession = session

        logger.info(s"Starting daily story save pipeline for @${username}...")
        InstaService.saveStories(destinationFolder)

        if (includeHighlights) {
          logger.info("Processing followed users' story highlights via following.csv...")
          InstaService.saveUserHighLightStories(
            destinationFolder = destinationFolder,
            intervalDays = checkIntervalDays
          )
        }

        if (includeFeeds) {
          logger.info("Processing followed users' feed posts via following.csv...")
          InstaService.saveFeeds(
            destinationFolder = destinationFolder,
            intervalDays = checkIntervalDays
          )
        }
      } match {
        case Success(_) =>
          logger.info("Successfully finished saving Instagram media.")
        case Failure(ex: IllegalStateException) =>
          logger.error(s"Execution aborted: ${ex.getMessage}")
        case Failure(ex) =>
          logger.error(s"Error saving media: ${ex.getMessage}", ex)
      }
    } finally {
      InstagramHttpClient.close()
    }
  }

  def main(args: Array[String]): Unit = {
    Logging.configure()
    ParserForMethods(this).runOrExit(args.toIndexedSeq)
  }
}
