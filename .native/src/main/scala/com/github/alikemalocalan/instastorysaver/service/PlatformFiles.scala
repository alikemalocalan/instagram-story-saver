package com.github.alikemalocalan.instastorysaver.service

import java.nio.file.Path
import scala.scalanative.posix.sys.statvfs
import scala.scalanative.unsafe.*
import scala.scalanative.unsigned.*

private[service] object PlatformFiles {
  /** Queries POSIX `statvfs` for available unprivileged bytes on the target filesystem. */
  def usableSpace(path: Path): Option[Long] =
    Zone {
      val buf = alloc[statvfs.statvfs]()
      if (statvfs.statvfs(toCString(path.toAbsolutePath.toString), buf) == 0) {
        val frsize = (!buf)._2.toLong
        val bsize = (!buf)._1.toLong
        val blockSize = if (frsize > 0L) frsize else bsize
        val availBlocks = (!buf)._5.toLong
        if (blockSize > 0L && availBlocks >= 0L) Some(availBlocks * blockSize) else None
      } else {
        None
      }
    }
}
