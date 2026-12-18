package com.qm.updater.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkInspectorTest {

	@Test
	fun rejectsNonApkFilesAndZipWithoutManifest() {
		val dir = Files.createTempDirectory("apk-inspector-test").toFile()
		try {
			val html = File(dir, "error.html").apply { writeText("<html><body>403</body></html>") }
			assertFalse(ApkInspector.isApkContainer(html))
			assertFalse(ApkInspector.isApkContainer(File(dir, "missing.apk")))
			assertFalse(ApkInspector.isApkContainer(File(dir, "empty.apk").apply { writeText("") }))

			val plainZip = File(dir, "plain.zip")
			ZipOutputStream(plainZip.outputStream()).use { zip ->
				zip.putNextEntry(ZipEntry("readme.txt"))
				zip.write("hello".toByteArray())
				zip.closeEntry()
			}
			assertFalse(ApkInspector.isApkContainer(plainZip))

			val manifestZip = File(dir, "fake.apk")
			ZipOutputStream(manifestZip.outputStream()).use { zip ->
				zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
				zip.write(byteArrayOf(1, 2, 3))
				zip.closeEntry()
			}
			assertTrue(ApkInspector.isApkContainer(manifestZip))
		} finally {
			dir.deleteRecursively()
		}
	}
}