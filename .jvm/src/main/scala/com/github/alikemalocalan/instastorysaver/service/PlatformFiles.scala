package com.github.alikemalocalan.instastorysaver.service

import java.nio.file.{Files, Path}
import scala.util.Try

private[service] object PlatformFiles {
  def usableSpace(path: Path): Option[Long] =
    Try(Files.getFileStore(path).getUsableSpace).toOption
}
