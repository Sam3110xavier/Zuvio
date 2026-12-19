package com.nuvio.app.features.trailer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.app.core.network.SharedOkHttpClient
import java.util.concurrent.TimeUnit
import androidx.media3.datasource.TransferListener

/**
 * A DataSource.Factory that wraps an OkHttp data source (so it uses the app's DNS) and appends YouTube's
 * `&range=start-end` query parameter on each request. YouTube throttles (and
 * kills) connections that try to download full adaptive streams in one shot,
 * but honours chunked range-param requests at full speed.
 *
 * Only activates for googlevideo.com URLs; all other URLs pass through untouched.
 */
@UnstableApi
class YoutubeChunkedDataSourceFactory(
    private val defaultRequestHeaders: Map<String, String> = emptyMap(),
    private val chunkSizeBytes: Long = CHUNK_SIZE
) : DataSource.Factory {

    companion object {
        /** 10 MB chunks – large enough to avoid too many requests, small enough to dodge throttle. */
        private const val CHUNK_SIZE = 10L * 1024 * 1024
    }

    override fun createDataSource(): DataSource {
        val upstreamFactory = OkHttpDataSource.Factory(trailerHttpClient)
        if (defaultRequestHeaders.isNotEmpty()) {
            upstreamFactory.setDefaultRequestProperties(defaultRequestHeaders)
        }
        val upstream = upstreamFactory.createDataSource()
        return YoutubeChunkedDataSource(upstream, chunkSizeBytes)
    }

    private class YoutubeChunkedDataSource(
        private val upstream: HttpDataSource,
        private val chunkSize: Long
    ) : DataSource {

        private var chunks: YoutubeByteRanges? = null

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val host = uri.host.orEmpty()
            val isYouTubeStream = (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) &&
                uri.getQueryParameter("range") == null && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
                !uri.path.orEmpty().contains("/manifest/") && !uri.path.orEmpty().contains("/seg/")

            if (!isYouTubeStream) {
                return upstream.open(dataSpec)
            }

            val ranges = YoutubeByteRanges(dataSpec.position, dataSpec.length, chunkSize) { start, end ->
                val uri = dataSpec.uri.buildUpon().appendQueryParameter("range", "$start-$end").build()
                val request = dataSpec.buildUpon()
                    .setUri(uri)
                    .setPosition(0)
                    .setLength(C.LENGTH_UNSET.toLong())
                    .build()
                upstream.open(request)
            }
            chunks = ranges
            ranges.open()
            return dataSpec.length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val ranges = chunks ?: return upstream.read(buffer, offset, length)
            return ranges.read(length, upstream::close) { size -> upstream.read(buffer, offset, size) }
        }

        override fun getUri(): Uri? = upstream.uri

        override fun close() {
            chunks = null
            upstream.close()
        }
    }
}

/** Follows redirects across protocols like the DefaultHttpDataSource it replaced. */
private val trailerHttpClient by lazy {
    SharedOkHttpClient.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

/** A finite Media3 request must never silently end at a network failure or chunk boundary. */
internal class YoutubeByteRanges(
    private var position: Long,
    private var remaining: Long,
    private val chunkSize: Long,
    private val openRange: (Long, Long) -> Unit,
) {
    private var unread = 0L

    fun open() {
        unread = if (remaining < 0L) chunkSize else minOf(chunkSize, remaining)
        require(unread > 0)
        openRange(position, position + unread - 1)
    }

    inline fun read(length: Int, close: () -> Unit, readBytes: (Int) -> Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1
        if (unread == 0L) {
            close()
            open()
        }
        val count = readBytes(minOf(length.toLong(), unread).toInt())
        if (count < 0) {
            if (remaining >= 0L) throw java.io.EOFException("Incomplete YouTube media range")
            remaining = 0L
            return -1
        }
        position += count
        unread -= count
        if (remaining >= 0L) remaining -= count
        return count
    }
}
