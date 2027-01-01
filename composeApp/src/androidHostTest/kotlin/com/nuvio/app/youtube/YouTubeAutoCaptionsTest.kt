package com.nuvio.app.youtube

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YouTubeAutoCaptionsTest {
    @Test
    fun rollingLinesDoNotStackOrOverlap() {
        val input = """
            WEBVTT

            00:00:00.000 --> 00:00:03.000
            <c>First line</c>

            00:00:02.000 --> 00:00:04.000
            First line
            <00:00:02.010><c>Next line</c>

            00:00:04.000 --> 00:00:04.010
            Next line
        """.trimIndent()
        assertTrue(YouTubeAutoCaptions.looksAutomatic(input))
        assertEquals(
            """
                WEBVTT

                00:00:00.000 --> 00:00:02.000
                First line

                00:00:02.000 --> 00:00:04.010
                Next line
            """.trimIndent(),
            YouTubeAutoCaptions.tidy(input).trim(),
        )
    }

    @Test
    fun leavesNonWebVttContentIntact() {
        val input = "<tt><body/></tt>"
        assertEquals(input, YouTubeAutoCaptions.tidy(input))
    }

    @Test
    fun removesCarriedAndRepeatedLines() {
        assertEquals("New", YouTubeAutoCaptions.cleanRollingCue("Old\r\nNew\r\nNew", "Old"))
    }
}
