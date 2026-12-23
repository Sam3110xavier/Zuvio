package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class ProfileMovieReviewTest {
    private val now = Instant.parse("2026-12-23T05:00:00Z").toEpochMilliseconds()
    private val base = now - 86_400_000L

    @Test
    fun usesLocalCalendarAtYearBoundary() {
        val date = Instant.parse("2025-12-31T19:00:00Z").toEpochMilliseconds()
        val marks = mapOf("film" to date)
        val india = profileMovieCalendar(marks, now, TimeZone.of("Asia/Kolkata"))
        val utc = profileMovieCalendar(marks, now, TimeZone.UTC)
        assertEquals(listOf("film"), india.byYear[2026]?.get(1))
        assertEquals(listOf("film"), utc.byYear[2025]?.get(12))
        assertEquals(listOf(2026, 2025), utc.years)
    }

    @Test
    fun separatesImportsAndMissingDatesWithoutLosingTitles() {
        val marks = mapOf(
            "watch" to now, "a" to base, "b" to base + 59_999,
            "c" to base + 1_000_000, "d" to base + 1_280_000, "e" to base + 1_590_000,
            "f" to base + 1_600_000, "unknown" to 0L, "future" to now + 1L,
        )
        val result = profileMovieCalendar(marks, now, TimeZone.UTC)
        assertEquals(listOf("watch"), result.byYear[2026]?.get(12))
        assertEquals(marks.keys - "watch", result.undated.toSet())
    }

    @Test
    fun exactBoundariesAreNotBulkMarks() {
        val result = profileMovieCalendar(mapOf("a" to base, "b" to base + 60_000, "c" to base + 600_000), now, TimeZone.UTC)
        assertTrue(result.undated.isEmpty())
        assertEquals(listOf("c", "b", "a"), result.byYear[2026]?.get(12))
    }

    @Test
    fun realMediaLengthsWinAndMissingLengthsStayUnknown() {
        assertEquals(72 * 60_000L, profileKnownRuntimeMs(72 * 60_000L, 120))
        assertEquals(22 * 60_000L, profileKnownRuntimeMs(1L, 22))
        assertNull(profileKnownRuntimeMs(0, null))
        assertNull(profileKnownRuntimeMs(null, 0))
        assertNull(profileKnownRuntimeMs(Long.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun excludesUnknownRatingsAndCountsEachMovieOncePerGroup() {
        val movies = listOf(
            film("one", "7,8", "2021", listOf("Drama", "Drama"), 90),
            film("two", "8.5/10", "2018-01-01", listOf("Comedy", "Drama"), 100),
            film("three", "N/A", "2017", listOf("Comedy"), null),
        )
        val review = ProfileMovieReview(movies, profileMovieCalendar(emptyMap(), now, TimeZone.UTC))
        assertEquals("8.2", review.averageRating)
        assertEquals(2, review.timed.size)
        assertEquals("two", review.longest?.id)
        assertEquals(listOf("one", "two"), review.genre?.ids)
        assertEquals("2010s", review.decade?.label)
        assertEquals(3, review.director?.ids?.size)
        assertNull("12".profileMovieRating())
        assertNull("0".profileMovieRating())
        assertNull("unknown".profileMovieYear())
    }

    @Test
    fun emptyHistoryHasNoInventedHighlights() {
        val review = ProfileMovieReview(emptyList(), profileMovieCalendar(emptyMap(), now, TimeZone.UTC))
        assertNull(review.averageRating)
        assertNull(review.genre)
        assertNull(review.longest)
        assertEquals(listOf(2026), review.calendar.years)
    }

    @Test
    fun ignoresOrphanedProgressAndMatchesTheExactEpisode() {
        val history = mapOf(
            "a" to ProfileWatchedDurationRef("movie:one", null, null),
            "b" to ProfileWatchedDurationRef("series:two", 1, 1),
            "c" to ProfileWatchedDurationRef("series:two", 2, 1),
            "d" to ProfileWatchedDurationRef("series:two", 3, 1),
        )
        val meta = mapOf(
            "movie:one" to ProfileTitleFacts(runtimeMinutes = 100, resolvedAtEpochMs = now),
            "series:two" to ProfileTitleFacts(
                runtimeMinutes = 40,
                episodeRuntimeMinutes = mapOf(profileEpisodeKey(1, 1) to 21, profileEpisodeKey(2, 1) to 37),
                resolvedAtEpochMs = now,
            ),
        )
        val result = profileWatchTimeSplit(mapOf("unmarked" to 300_000L, "a" to 80 * 60_000L), history, meta)
        assertEquals(2, result.timedEpisodes)
        assertEquals(58 * 60_000L, result.seriesMs)
        assertEquals(138 * 60_000L, result.totalMs)
        assertEquals(1, result.movies.size)
    }

    @Test
    fun largeHistoryIncludesOnlyKnownRuntimesAndAllDistinctFilms() {
        val history = buildMap {
            repeat(302) { put("film:$it", ProfileWatchedDurationRef("movie:$it", null, null)) }
            repeat(2116) { put("episode:$it", ProfileWatchedDurationRef("series:${it / 20}", 1, it % 20 + 1)) }
        }
        val progress = history.keys.associateWith { if (it.startsWith("film:")) 90 * 60_000L else 24 * 60_000L }
        val result = profileWatchTimeSplit(progress, history, emptyMap())
        assertEquals(302, result.movies.size)
        assertEquals(2116, result.timedEpisodes)
        assertEquals((302 * 90 + 2116 * 24) * 60_000L, result.totalMs)
        val dates = profileMovieCalendar(result.movies.keys.mapIndexed { i, id -> id to now - i * 7_200_000L }.toMap(), now, TimeZone.UTC)
        assertEquals(302, dates.byYear.values.sumOf { months -> months.values.sumOf { it.size } })
        assertTrue(dates.undated.isEmpty())
    }

    private fun film(id: String, rating: String, year: String, genres: List<String>, minutes: Int?) =
        ProfileMovie(id, id, null, profileKnownRuntimeMs(null, minutes), rating.profileMovieRating(),
            year.profileMovieYear(), genres, listOf("Director"))
}
