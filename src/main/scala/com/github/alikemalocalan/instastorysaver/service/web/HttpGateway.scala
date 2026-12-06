package com.github.alikemalocalan.instastorysaver.service.web

import com.github.alikemalocalan.instastorysaver.Config

import java.nio.charset.StandardCharsets
import java.nio.file.Path

/** Platform-neutral outbound HTTP request description. */
final case class HttpCall(
    method: String,
    url: String,
    headers: Seq[(String, String)] = Nil,
    body: Option[String] = None,
    timeoutSeconds: Long = Config.httpRequestTimeoutSeconds
)

/**
 * Transport boundary for outbound HTTP calls.
 *
 * JVM uses JDK `HttpClient`; experimental Scala Native uses `sttp` `CurlBackend` (`libcurl`).
 */
trait HttpGateway {
  val FormContentType: String = "application/x-www-form-urlencoded"

  /** Executes a text response request and applies session/login redirect checks. */
  def execute(request: HttpCall): (Int, String)

  /** Downloads a media URL directly to `targetPath`. Throws on invalid URLs and non-2xx responses. */
  def downloadToPath(url: String, targetPath: Path): Unit

  /** Encodes form fields using `application/x-www-form-urlencoded` rules without `java.net.URLEncoder`. */
  final def formBody(fields: Seq[(String, String)]): String =
    fields.map { case (key, value) => s"${encodeFormComponent(key)}=${encodeFormComponent(value)}" }.mkString("&")

  def close(): Unit

  private def encodeFormComponent(value: String): String = {
    val bytes = value.getBytes(StandardCharsets.UTF_8)
    val sb = new StringBuilder(bytes.length)
    var index = 0
    while (index < bytes.length) {
      val b = bytes(index) & 0xff
      if (
        (b >= 'a' && b <= 'z') ||
        (b >= 'A' && b <= 'Z') ||
        (b >= '0' && b <= '9') ||
        b == '-' || b == '_' || b == '.' || b == '*'
      ) {
        sb.append(b.toChar)
      } else if (b == ' ') {
        sb.append('+')
      } else {
        sb.append('%')
        sb.append(HttpGateway.HexChars((b >>> 4) & 0x0f))
        sb.append(HttpGateway.HexChars(b & 0x0f))
      }
      index += 1
    }
    sb.toString
  }
}

object HttpGateway {
  private val HexChars: Array[Char] = "0123456789ABCDEF".toCharArray
}
