package com.neilturner.aerialviews.providers.bing

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.neilturner.aerialviews.models.enums.AerialMediaSource
import com.neilturner.aerialviews.models.enums.AerialMediaType
import com.neilturner.aerialviews.models.enums.ProviderSourceType
import com.neilturner.aerialviews.models.prefs.BingMediaPrefs
import com.neilturner.aerialviews.models.videos.AerialMedia
import com.neilturner.aerialviews.providers.MediaProvider
import com.neilturner.aerialviews.providers.ProviderFetchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class BingMediaProvider(
    context: Context,
) : MediaProvider(context) {
    override val type = ProviderSourceType.LOCAL
    override val enabled: Boolean
        get() = BingMediaPrefs.enabled

    override fun settingsHash(): String = "$enabled:${System.currentTimeMillis() / TimeUnit.HOURS.toMillis(1)}"

    override suspend fun fetch(): ProviderFetchResult =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val cache =
                    BingPhotoCache(
                        File(context.filesDir, "bing-photos"),
                        download = { url, limit ->
                            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                                check(response.isSuccessful) { "Bing HTTP ${response.code}" }
                                val source = checkNotNull(response.body).source()
                                source.request(limit + 1)
                                require(source.buffer.size <= limit) { "Bing response exceeds size limit" }
                                source.readByteArray()
                            }
                        },
                        isImage = { bytes ->
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192
                        },
                    )
                val media = cache.photos().map { AerialMedia(Uri.fromFile(it), AerialMediaType.IMAGE, AerialMediaSource.LOCAL) }
                ProviderFetchResult.Success(media, "Bing China: ${media.size} cached photos")
            }
        }

    override suspend fun fetchMetadata(media: List<AerialMedia>): List<AerialMedia> = media

    companion object {
        private val lock = Mutex()
        private val client =
            OkHttpClient
                .Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .followRedirects(false)
                .build()
    }
}
