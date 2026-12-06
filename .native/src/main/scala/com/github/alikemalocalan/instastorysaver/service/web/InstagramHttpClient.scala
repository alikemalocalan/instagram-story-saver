package com.github.alikemalocalan.instastorysaver.service.web

import com.github.alikemalocalan.instastorysaver.Config
import com.github.alikemalocalan.instastorysaver.service.HttpConstants
import sttp.client4.*
import sttp.client4.curl.CurlBackend
import sttp.model.{HeaderNames, Method, Uri}

import java.io.IOException
import java.nio.file.{Files, Path}
import scala.concurrent.duration.*

/** Scala Native `libcurl` (`sttp.client4.curl.CurlBackend`) implementation of [[HttpGateway]]. */
object InstagramHttpClient extends HttpGateway {
  private val DefaultCaFile = "/etc/ssl/cert.pem"
  private lazy val backend: SyncBackend = CurlBackend()

  private val DownloadHeaders: Seq[(String, String)] = Seq(
    "user-agent" -> HttpConstants.UserAgent,
    "accept" -> "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
    "accept-language" -> HttpConstants.AcceptLanguage,
    "sec-ch-ua" -> HttpConstants.SecChUa,
    "sec-ch-ua-mobile" -> HttpConstants.SecChUaMobile,
    "sec-ch-ua-platform" -> HttpConstants.SecChUaPlatform,
    "sec-fetch-dest" -> "image",
    "sec-fetch-mode" -> "no-cors",
    "sec-fetch-site" -> "cross-site"
  )

  override def execute(request: HttpCall): (Int, String) = {
    val uri = parseUri(request.url)
    val base = basicRequest
      .method(Method.unsafeApply(request.method.toUpperCase), uri)
      .readTimeout(request.timeoutSeconds.seconds)
      .followRedirects(false)
      .response(asStringAlways)

    val withBody = request.body.fold(base)(body => base.body(body))
    val withHeaders = applyHeaders(withBody, request.headers)

    val response = sendRequest("request", request.url, withHeaders)

    checkLoginRedirect(request.url, response)
  }

  override def downloadToPath(url: String, targetPath: Path): Unit = {
    val uri = parseUri(url)
    if (uri.host.isEmpty || !uri.scheme.exists(s => s == "http" || s == "https")) {
      throw new IllegalArgumentException(s"Invalid or malformed HTTP URL: '$url'")
    }

    val base = basicRequest
      .get(uri)
      .readTimeout(Config.httpDownloadTimeoutMinutes.minutes)
      .followRedirects(true)
      .response(asPath(targetPath))

    val response = sendRequest("download", url, applyHeaders(base, DownloadHeaders))

    val status = response.code.code
    if (status < 200 || status >= 300 || response.body.isLeft) {
      Files.deleteIfExists(targetPath)
      throw new IOException(s"HTTP $status downloading $url")
    }
  }

  override def close(): Unit =
    try backend.close()
    catch { case _: Throwable => () }

  private def sendRequest[T](action: String, url: String, request: Request[T]): Response[T] =
    try request.send(backend)
    catch {
      case ex: IOException => throw ex
      case ex: Throwable =>
        val caMissingHint =
          if (!Files.isReadable(Path.of(DefaultCaFile)) && hasCaError(ex))
            s" (missing $DefaultCaFile; on OpenWrt install ca-bundle or symlink /etc/ssl/certs/ca-certificates.crt -> $DefaultCaFile)"
          else ""
        throw new IOException(s"HTTP $action failed for $url: ${ex.getMessage}$caMissingHint", ex)
    }

  private def hasCaError(ex: Throwable): Boolean =
    Iterator
      .iterate(ex)(_.getCause)
      .takeWhile(_ != null)
      .exists(t => Option(t.getMessage).exists(m => m.contains("SSL_CACERT") || m.contains("cert.pem")))

  private def parseUri(rawUrl: String): Uri =
    try Uri.unsafeParse(rawUrl.trim)
    catch {
      case ex: Throwable => throw new IllegalArgumentException(s"Invalid or malformed HTTP URL: '$rawUrl'", ex)
    }

  private def applyHeaders[T](
      request: Request[T],
      headers: Seq[(String, String)]
  ): Request[T] =
    headers.foldLeft(request) { case (req, (key, value)) =>
      req.header(key, value, onDuplicate = DuplicateHeaderBehavior.Replace)
    }

  private def checkLoginRedirect(requestUrl: String, response: Response[String]): (Int, String) = {
    val status = response.code.code
    if (status >= 300 && status < 400) {
      response.header(HeaderNames.Location).getOrElse("") match {
        case location if location.contains("/accounts/login/") || location.contains("login") =>
          throw new IOException(
            s"Instagram session is expired or invalid (Redirected to login: $location). Please refresh your cookies. requestUrl=$requestUrl"
          )
        case _ => ()
      }
    }
    (status, response.body)
  }
}
