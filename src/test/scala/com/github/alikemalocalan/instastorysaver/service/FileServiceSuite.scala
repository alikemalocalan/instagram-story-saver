package com.github.alikemalocalan.instastorysaver.service

import com.github.alikemalocalan.instastorysaver.model.{MediaType, UrlOperation}
import com.github.alikemalocalan.instastorysaver.service.web.{HttpCall, HttpGateway}
import munit.FunSuite

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

final class FileServiceSuite extends FunSuite {
  private def deleteRecursively(path: Path): Unit = {
    if (Files.isDirectory(path)) {
      val stream = Files.list(path)
      try stream.forEach(deleteRecursively)
      finally stream.close()
    }
    Files.deleteIfExists(path)
  }

  test("saveLocally does not download when the target file already exists") {
    val destination: Path = Files.createTempDirectory("instastorysaver-skip")
    val operation = UrlOperation("https://cdn.example.com/existing.jpg", "alice", MediaType.Stories)
    val target = destination.resolve(operation.fileFullPath)
    Files.createDirectories(target.getParent)
    Files.write(target, "already saved".getBytes(StandardCharsets.UTF_8))

    var downloadAttempts = 0
    val gateway = new HttpGateway {
      override def execute(request: HttpCall): (Int, String) =
        throw new AssertionError("execute must not be used when skipping")

      override def downloadToPath(url: String, targetPath: Path): Unit = {
        downloadAttempts += 1
        throw new AssertionError("downloadToPath must not be used when skipping")
      }

      override def close(): Unit = ()
    }

    try {
      FileService.saveLocally(List(operation), destination.toString, gateway = gateway)

      assertEquals(downloadAttempts, 0)
      assertEquals(new String(Files.readAllBytes(target), StandardCharsets.UTF_8), "already saved")
    } finally {
      deleteRecursively(destination)
    }
  }
}
