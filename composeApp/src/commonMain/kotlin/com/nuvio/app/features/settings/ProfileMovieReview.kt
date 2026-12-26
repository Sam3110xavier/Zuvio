package com.nuvio.app.features.settings

import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Watch history keeps one mark per movie. A bulk import can tell us what was watched, but not when. */
internal class ProfileMovieCalendar(
    val currentYear: Int,
    val byYear: Map<Int, Map<Int, List<String>>>,
    val undated: List<String>,
) {
    val years = (byYear.keys + currentYear).sortedDescending()
}

internal fun profileMovieCalendar(
    marks: Map<String, Long>,
    nowMs: Long,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): ProfileMovieCalendar {
    val sorted = marks.entries.sortedByDescending { it.value }
    val unreliable = BooleanArray(sorted.size)
    // Test overlapping windows before excluding anything, so a cluster crossing midnight stays together.
    for (i in sorted.indices) {
        val time = sorted[i].value
        if (time <= 0L || time > nowMs) {
            unreliable[i] = true
            continue
        }
        for (width in 1..2) {
            val other = sorted.getOrNull(i + width)?.value ?: break
            if (other <= 0L) break
            val window = if (width == 1) 60_000L else 600_000L
            if (time - other < window) {
                for (j in i..i + width) unreliable[j] = true
            }
        }
    }
    val undated = mutableListOf<String>()
    val byYear = mutableMapOf<Int, MutableMap<Int, MutableList<String>>>()
    sorted.forEachIndexed { index, (id, time) ->
        if (unreliable[index]) {
            undated += id
        } else {
            val date = Instant.fromEpochMilliseconds(time).toLocalDateTime(zone).date
            byYear.getOrPut(date.year) { mutableMapOf() }.getOrPut(date.month.ordinal + 1) { mutableListOf() } += id
        }
    }
    return ProfileMovieCalendar(Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).year, byYear, undated)
}

internal class ProfileMovie(
    val id: String,
    val title: String,
    val poster: String?,
    val runtimeMs: Long?,
    val rating: Double?,
    val releaseYear: Int?,
    val genres: List<String>,
    val directors: List<String>,
)

internal class ProfileMovieGroup(val label: String, val ids: List<String>)

internal class ProfileMovieReview(val movies: List<ProfileMovie>, val calendar: ProfileMovieCalendar) {
    val byId = movies.associateBy { it.id }
    val rated = movies.filter { it.rating != null }.sortedByDescending { it.rating }
    val averageRating = rated.takeIf { it.isNotEmpty() }?.let { entries ->
        val tenths = (entries.sumOf { it.rating!! } * 10 / entries.size).roundToInt()
        "${tenths / 10}.${tenths % 10}"
    }
    val timed = movies.filter { it.runtimeMs != null }
    val movieTimeMs = timed.sumOf { it.runtimeMs ?: 0L }
    val longest = timed.maxByOrNull { it.runtimeMs!! }
    val genre = favorite { it.genres }
    val director = favorite { it.directors }
    val decade = favorite { film -> listOfNotNull(film.releaseYear?.let { "${it / 10 * 10}s" }) }

    private fun favorite(labels: (ProfileMovie) -> List<String>): ProfileMovieGroup? {
        val groups = mutableMapOf<String, MutableList<String>>()
        for (movie in movies) {
            for (label in labels(movie).distinct()) {
                groups.getOrPut(label) { mutableListOf() } += movie.id
            }
        }
        return groups.entries.maxByOrNull { it.value.size }?.let { ProfileMovieGroup(it.key, it.value) }
    }
}

private val profileYearPattern = Regex("""\b(18[89]\d|19\d\d|20\d\d)\b""")

internal fun String?.profileMovieYear(): Int? =
    this?.let { profileYearPattern.find(it)?.value?.toIntOrNull() }

internal fun String?.profileMovieRating(): Double? =
    this?.trim()?.removeSuffix("/10")?.trim()?.replace(',', '.')?.toDoubleOrNull()
        ?.takeIf { it > 0.0 && it <= 10.0 }

// Provider history can contain a 1 ms completion sentinel. Only use a real media length.
// A movie or episode contributes exactly once, regardless of the number of progress rows.
internal fun profileKnownRuntimeMs(mediaMs: Long?, catalogMinutes: Int?): Long? =
    mediaMs?.takeIf { it in 1_000L..86_400_000L }
        ?: catalogMinutes?.takeIf { it in 1..1_440 }?.times(60_000L)

internal class ProfileTitleFacts(
    val genres: List<String> = emptyList(),
    val runtimeMinutes: Int? = null,
    val episodeRuntimeMinutes: Map<Long, Int> = emptyMap(),
    val resolvedAtEpochMs: Long,
    val partial: Boolean = false,
    val title: String? = null,
    val poster: String? = null,
    val rating: Double? = null,
    val year: Int? = null,
    val directors: List<String> = emptyList(),
)

internal fun profileEpisodeKey(season: Int, episode: Int): Long =
    (season.toLong() shl 32) or (episode.toLong() and 0xFFFFFFFFL)

internal class ProfileWatchedDurationRef(
    val titleKey: String,
    val season: Int?,
    val episode: Int?,
) {
    val isMovie get() = titleKey.startsWith("movie:")
}

internal class ProfileWatchTimeSplit(
    val movies: Map<String, Long>,
    val seriesMs: Long,
    val timedEpisodes: Int,
) {
    private val movieMs = movies.values.sum()
    val totalMs = movieMs + seriesMs
    val movieShare: Float? = if (totalMs > 0L) movieMs.toFloat() / totalMs else null
}

internal fun profileWatchTimeSplit(
    progressDurationByKey: Map<String, Long>,
    watchedDurationRefs: Map<String, ProfileWatchedDurationRef>,
    facts: Map<String, ProfileTitleFacts>,
): ProfileWatchTimeSplit {
    // Only history is authoritative. Unmarking a title may leave its old resume position behind.
    val movies = mutableMapOf<String, Long>()
    var seriesMs = 0L
    var timedEpisodes = 0
    for ((activityKey, ref) in watchedDurationRefs) {
        val meta = facts[ref.titleKey]
        val minutes = when {
            ref.isMovie -> meta?.runtimeMinutes
            ref.season != null && ref.episode != null ->
                meta?.episodeRuntimeMinutes?.get(profileEpisodeKey(ref.season, ref.episode))
            else -> null
        }
        val duration = profileKnownRuntimeMs(progressDurationByKey[activityKey], minutes) ?: continue
        if (ref.isMovie) {
            movies[ref.titleKey] = duration
        } else {
            seriesMs += duration
            timedEpisodes++
        }
    }
    return ProfileWatchTimeSplit(movies, seriesMs, timedEpisodes)
}
