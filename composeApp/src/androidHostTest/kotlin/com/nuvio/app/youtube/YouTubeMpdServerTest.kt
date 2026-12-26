package com.nuvio.app.youtube

import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeMpdServerTest {
    private val manifest = "<MPD><Period><AdaptationSet mimeType=\"video/mp4\"/></Period></MPD>".toByteArray()

    @Test
    fun playerCanReadThePublishedManifestOverLoopback() {
        val url = URI(YouTubeMpdServer.publish("test_video", manifest))
        assertEquals("127.0.0.1", url.host)
        val connection = url.toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            assertEquals(200, connection.responseCode)
            assertEquals("application/dash+xml", connection.contentType)
            assertContentEquals(manifest, connection.inputStream.use { it.readBytes() })
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun castOnlyAcceptsManifestsFromTheActiveLocalServer() {
        val url = YouTubeMpdServer.publish("cast_video", manifest)
        assertContentEquals(manifest, YouTubeMpdServer.castManifest(url))
        assertNull(YouTubeMpdServer.castManifest(url.replace("127.0.0.1", "example.invalid")))
        assertNull(YouTubeMpdServer.castManifest(url.replace("cast_video", "unknown")))
        assertNull(YouTubeMpdServer.castManifest("$url?extra=1"))
    }
}
