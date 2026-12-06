package com.neilturner.aerialviews.providers.bing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.coroutineContext

internal class BingPhotoCache(
    private val directory: File,
    private val download: (String, Long) -> ByteArray,
    private val isImage: (ByteArray) -> Boolean,
) {
    data class Photo(
        val filename: String,
        val url: String,
    )

    suspend fun photos(day: String = chinaDay()): List<File> {
        check(directory.isDirectory || directory.mkdirs())
        directory.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".part") }.forEach {
            check(it.delete()) { "Could not remove interrupted Bing download" }
        }
        prune(16)
        val marker = File(directory, "updated-day")
        if (marker.exists() && marker.readText() == day && cached().isNotEmpty()) return cached().take(8)

        try {
            val photos = parse(download(FEED_URL, 256 * 1024).toString(Charsets.UTF_8))
            require(photos.isNotEmpty()) { "Bing returned no photos" }
            for (photo in photos) {
                coroutineContext.ensureActive()
                val target = File(directory, photo.filename)
                if (target.isFile && target.length() > 0) continue
                val bytes = download(photo.url, MAX_IMAGE_BYTES)
                coroutineContext.ensureActive()
                require(bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES && isImage(bytes)) { "Invalid Bing image" }
                prune(15)
                val temporary = File(directory, "${photo.filename}.part")
                try {
                    temporary.writeBytes(bytes)
                    check(temporary.renameTo(target)) { "Could not save Bing photo" }
                } finally {
                    temporary.delete()
                }
            }
            val temporary = File(directory, "updated-day.part")
            temporary.writeText(day)
            check(temporary.renameTo(marker)) { "Could not save Bing update date" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached().isEmpty()) throw IOException("Bing update failed and no cached photos exist", e)
        }

        return cached().take(8)
    }

    // Reserve a slot before writing so interruptions cannot exceed sixteen image files, including the temporary file.
    private fun prune(limit: Int) {
        cached().drop(limit).forEach {
            check(it.delete()) { "Could not prune Bing photo cache" }
        }
    }

    private fun cached(): List<File> =
        directory
            .listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.matches(Regex("[0-9]{8}-[a-f0-9]{64}\\.jpg")) && it.length() > 0 }
            .sortedByDescending { it.name }

    companion object {
        const val FEED_URL = "https://cn.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=zh-CN"
        const val MAX_IMAGE_BYTES = 8L * 1024 * 1024

        fun chinaDay(now: Long = System.currentTimeMillis()): String =
            SimpleDateFormat("yyyyMMdd", Locale.ROOT)
                .apply {
                    timeZone = TimeZone.getTimeZone("Asia/Shanghai")
                }.format(Date(now))

        fun parse(json: String): List<Photo> =
            Json
                .parseToJsonElement(json)
                .jsonObject
                .getValue("images")
                .jsonArray
                .take(8)
                .map { entry ->
                    val image = entry.jsonObject
                    val day = image.getValue("startdate").jsonPrimitive.content
                    require(day.matches(Regex("[0-9]{8}"))) { "Invalid Bing date" }
                    val url = "https://cn.bing.com".toHttpUrl().resolve(image.getValue("url").jsonPrimitive.content)
                    require(url != null && url.isHttps && url.host == "cn.bing.com" && url.encodedPath == "/th") {
                        "Invalid Bing image URL"
                    }
                    val hash =
                        MessageDigest
                            .getInstance("SHA-256")
                            .digest(url.toString().toByteArray())
                            .joinToString("") { "%02x".format(it) }
                    Photo("$day-$hash.jpg", url.toString())
                }.distinctBy { it.filename }
    }
}
