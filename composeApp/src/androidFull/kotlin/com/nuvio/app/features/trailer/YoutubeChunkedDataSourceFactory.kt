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
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_error_unable_to_play_stream
import org.jetbrains.compose.resources.getString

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

        private var currentUri: Uri? = null
        private var isYouTubeStream = false
        private var totalContentLength = C.LENGTH_UNSET.toLong()
        private var currentChunkStart = 0L
        private var currentChunkEnd = 0L
        private var bytesReadInChunk = 0L
        private var originalDataSpec: DataSpec? = null

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            val host = uri.host.orEmpty()
            isYouTubeStream = (host == "googlevideo.com" || host.endsWith(".googlevideo.com")) &&
                uri.getQueryParameter("range") == null && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET &&
                !uri.path.orEmpty().contains("/manifest/") && !uri.path.orEmpty().contains("/seg/")

            if (!isYouTubeStream) {
                return upstream.open(dataSpec)
            }

            originalDataSpec = dataSpec
            currentChunkStart = dataSpec.position
            totalContentLength = dataSpec.length

            return openNextChunk()
        }

        private fun openNextChunk(): Long {
            val spec = originalDataSpec ?: throw IllegalStateException(
                runBlocking { getString(Res.string.player_error_unable_to_play_stream) },
            )
            val end = if (totalContentLength != C.LENGTH_UNSET.toLong()) {
                minOf(currentChunkStart + chunkSize - 1, currentChunkStart + totalContentLength - 1)
            } else {
                currentChunkStart + chunkSize - 1
            }
            currentChunkEnd = end

            // Append &range=start-end to the URL (YouTube's own range param, not HTTP Range header)
            val rangedUri = spec.uri.buildUpon()
                .appendQueryParameter("range", "$currentChunkStart-$currentChunkEnd")
                .build()

            val chunkedSpec = spec.buildUpon()
                .setUri(rangedUri)
                .setPosition(0)           // position within this chunk's response
                .setLength(C.LENGTH_UNSET.toLong()) // let the server decide
                .build()

            bytesReadInChunk = 0
            upstream.open(chunkedSpec)
            return if (totalContentLength != C.LENGTH_UNSET.toLong()) totalContentLength else C.LENGTH_UNSET.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (!isYouTubeStream) {
                return upstream.read(buffer, offset, length)
            }

            // Count every read, including the first buffer after each chunk boundary.
            // Network failures must reach Media3 and the player's bounded refresh path.
            while (true) {
                val remaining = currentChunkEnd - currentChunkStart + 1 - bytesReadInChunk
                if (remaining > 0L) {
                    val count = upstream.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
                    if (count == C.RESULT_END_OF_INPUT) {
                        if (totalContentLength != C.LENGTH_UNSET.toLong()) throw java.io.EOFException()
                        return C.RESULT_END_OF_INPUT
                    }
                    bytesReadInChunk += count
                    return count
                }
                if (totalContentLength == bytesReadInChunk) return C.RESULT_END_OF_INPUT
                upstream.close()
                currentChunkStart += bytesReadInChunk
                if (totalContentLength != C.LENGTH_UNSET.toLong()) totalContentLength -= bytesReadInChunk
                openNextChunk()
            }
        }

        override fun getUri(): Uri? = upstream.uri ?: currentUri

        override fun close() {
            upstream.close()
            currentUri = null
            originalDataSpec = null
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
