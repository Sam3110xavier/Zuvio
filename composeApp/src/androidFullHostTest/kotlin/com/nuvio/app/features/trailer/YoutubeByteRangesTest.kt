package com.nuvio.app.features.trailer

import java.io.EOFException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class YoutubeByteRangesTest {
    @Test
    fun nonzeroSeekAndPartialFinalRangeKeepEveryByte() {
        val requests = mutableListOf<LongRange>()
        val ranges = YoutubeByteRanges(19, 11, 4) { start, end -> requests.add(start..end) }
        ranges.open()
        var closes = 0
        val reads = List(7) { ranges.read(3, { closes++ }) { it } }
        assertEquals(listOf(3, 1, 3, 1, 3, -1, -1), reads)
        assertEquals(listOf(19L..22L, 23L..26L, 27L..29L), requests)
        assertEquals(2, closes)
    }

    @Test
    fun later403ReachesThePlayer() {
        val ranges = YoutubeByteRanges(0, 10, 5) { start, _ ->
            if (start == 5L) throw IOException("HTTP 403 Forbidden")
        }
        ranges.open()
        assertEquals(5, ranges.read(10, {}) { it })
        assertFailsWith<IOException> { ranges.read(10, {}) { it } }
    }

    @Test
    fun truncatedFiniteRequestsAreNotSuccessfulCompletion() {
        val ranges = YoutubeByteRanges(0, 7, 4) { _, _ -> }
        ranges.open()
        assertFailsWith<EOFException> { ranges.read(4, {}) { -1 } }
    }

    @Test
    fun unknownLengthEndsOnShortResponse() {
        val ranges = YoutubeByteRanges(100, -1, 4) { _, _ -> }
        ranges.open()
        assertEquals(2, ranges.read(4, {}) { 2 })
        assertEquals(-1, ranges.read(4, {}) { -1 })
    }
}
