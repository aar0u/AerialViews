package com.neilturner.aerialviews.providers.bing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

internal class BingPhotoCacheTest {
    @TempDir
    lateinit var directory: File

    private fun feed(
        day: String = "20261205",
        url: String = "/th?id=OHR.Test_1920x1080.jpg",
    ): String = """{"images":[{"startdate":"$day","url":"$url"}]}"""

    @Test
    fun `relative image URLs stay on China host and have safe filenames`() {
        val photo = BingPhotoCache.parse(feed()).single()
        assertEquals("https://cn.bing.com/th?id=OHR.Test_1920x1080.jpg", photo.url)
        assertTrue(photo.filename.matches(Regex("20261205-[a-f0-9]{64}\\.jpg")))
        assertEquals("20261206", BingPhotoCache.chinaDay(1796486400000L))
    }

    @Test
    fun `reject foreign hosts schemes paths and unsafe dates`() {
        listOf("https://evil.example/th", "//evil.example/th", "http://cn.bing.com/th", "/other").forEach { url ->
            assertThrows(IllegalArgumentException::class.java) { BingPhotoCache.parse(feed(url = url)) }
        }
        assertThrows(IllegalArgumentException::class.java) { BingPhotoCache.parse(feed(day = "../bad")) }
    }

    @Test
    fun `successful day is downloaded once and next day refreshes`() =
        runTest {
            var requests = 0
            var day = "20261205"
            val cache =
                BingPhotoCache(directory, { url, _ ->
                    requests++
                    if (url == BingPhotoCache.FEED_URL) feed(day).toByteArray() else byteArrayOf(1, 2, 3)
                }, { true })
            val first = cache.photos("20261206")
            assertEquals(1, first.size)
            assertEquals(first, cache.photos("20261206"))
            assertEquals(2, requests)
            day = "20261206"
            assertEquals(2, cache.photos("20261207").size)
            assertEquals(4, requests)
            assertTrue(directory.listFiles().orEmpty().none { it.extension == "part" })
        }

    @Test
    fun `offline and invalid image preserve old photos and retry`() =
        runTest {
            val cache =
                BingPhotoCache(directory, { url, _ ->
                    if (url == BingPhotoCache.FEED_URL) feed().toByteArray() else byteArrayOf(1)
                }, { true })
            val original = cache.photos("20261206")
            val offline = BingPhotoCache(directory, { _, _ -> throw IOException("offline") }, { true })
            assertEquals(original, offline.photos("20261207"))
            val invalid =
                BingPhotoCache(directory, { url, _ ->
                    if (url == BingPhotoCache.FEED_URL) feed("20261206").toByteArray() else "not an image".toByteArray()
                }, { false })
            assertEquals(original, invalid.photos("20261207"))
            assertEquals("20261206", File(directory, "updated-day").readText())
            assertFalse(File(directory, "updated-day.part").exists())
        }

    @Test
    fun `empty cache reports network failure`() =
        runTest {
            val cache = BingPhotoCache(directory, { _, _ -> throw IOException("offline") }, { true })
            var failed = false
            try {
                cache.photos()
            } catch (_: IOException) {
                failed = true
            }
            assertTrue(failed)
        }

    @Test
    fun `cancellation is not swallowed by offline fallback`() =
        runTest {
            val cache = BingPhotoCache(directory, { _, _ -> throw CancellationException("stopped") }, { true })
            var cancelled = false
            try {
                cache.photos()
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
        }

    @Test
    fun `cache stays bounded over repeated daily updates`() =
        runTest {
            var day = "20261201"
            val cache =
                BingPhotoCache(directory, { url, _ ->
                    if (url == BingPhotoCache.FEED_URL) feed(day).toByteArray() else byteArrayOf(1)
                }, { true })
            repeat(25) { index ->
                day = "202612%02d".format(index + 1)
                assertTrue(cache.photos(day).size <= 8)
            }
            assertEquals(16, directory.listFiles().orEmpty().count { it.extension == "jpg" })
        }

    @Test
    fun `interrupted updates remove temporary files and never exceed sixteen image files`() =
        runTest {
            var day = "20261201"
            val cache =
                BingPhotoCache(directory, { url, _ ->
                    assertTrue(directory.listFiles().orEmpty().count { it.extension in setOf("jpg", "part") } <= 16)
                    if (url == BingPhotoCache.FEED_URL) {
                        val entries =
                            (1..8).joinToString(",") { index ->
                                """{"startdate":"$day","url":"/th?id=OHR.Test$day-$index.jpg"}"""
                            }
                        """{"images":[$entries]}""".toByteArray()
                    } else {
                        byteArrayOf(1)
                    }
                }, { true })
            repeat(10) { index ->
                day = "202612%02d".format(index + 1)
                assertEquals(8, cache.photos(day).size)
            }
            File(directory, "interrupted.jpg.part").writeBytes(byteArrayOf(9))
            File(directory, "updated-day.part").writeText("incomplete")
            assertEquals(8, cache.photos(day).size)
            assertEquals(16, directory.listFiles().orEmpty().count { it.extension == "jpg" })
            assertTrue(directory.listFiles().orEmpty().none { it.extension == "part" })
        }
}
