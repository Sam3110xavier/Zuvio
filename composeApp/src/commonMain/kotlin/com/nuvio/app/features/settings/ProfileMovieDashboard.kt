package com.nuvio.app.features.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedShortMonthName
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val ReviewShape = RoundedCornerShape(20.dp)
private val Violet = Color(0xFF7652D8)
private val Rose = Color(0xFFE35B9F)

@Composable
internal fun profileRuntimeLabel(ms: Long): String {
    if (ms <= 0) return "—"
    val minutes = (ms / 60_000L).coerceAtLeast(1L)
    return when {
        minutes < 60 -> stringResource(Res.string.profile_insights_minutes, minutes.toInt())
        minutes % 60 == 0L -> stringResource(Res.string.profile_insights_hours, (minutes / 60).toInt())
        else -> stringResource(Res.string.profile_stats_hours_minutes, (minutes / 60).toInt(), (minutes % 60).toInt())
    }
}

@Composable
private fun movieCount(count: Int): String =
    if (count == 1) stringResource(Res.string.profile_stats_one_movie)
    else stringResource(Res.string.profile_stats_movies, count)

@Composable
internal fun ProfileMovieDashboard(
    review: ProfileMovieReview,
    onMovies: (String, List<String>) -> Unit,
) {
    val colors = MaterialTheme.nuvio.colors
    val calendar = review.calendar
    val years = calendar.years
    var selection by remember { mutableIntStateOf(calendar.currentYear) }
    val year = selection.takeIf { it in years } ?: calendar.currentYear
    val months = calendar.byYear[year].orEmpty()
    val yearIds = remember(months) { months.values.flatten() }
    val yearMovies = remember(review, year) { yearIds.mapNotNull(review.byId::get) }
    val yearTitle = stringResource(Res.string.profile_stats_year_movies, movieCount(yearIds.size), year)
    val allTitle = stringResource(Res.string.profile_insights_stat_watched)
    val firstYear = calendar.byYear.keys.minOrNull()
    val firstMonth = firstYear?.let { calendar.byYear[it]?.keys?.minOrNull() }
    if (review.movies.isNotEmpty()) {
        MovieYearBanner(year, yearMovies) { onMovies(yearTitle, yearIds) }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(ReviewShape)
            .clickable(enabled = review.movies.isNotEmpty(), role = Role.Button) {
                onMovies(allTitle, review.movies.map { it.id })
            }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val stacked = maxWidth / LocalDensity.current.fontScale < 250.dp
            val countWidth = minOf(178.dp, maxWidth * .52f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (!stacked) MovieTotal(review.movies.size, Modifier.widthIn(max = countWidth))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (stacked) MovieTotal(review.movies.size)
                    Text(stringResource(Res.string.profile_stats_all), style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                    val subtitle = when {
                        review.movies.isEmpty() -> stringResource(Res.string.profile_stats_empty)
                        firstYear != null && firstMonth != null -> stringResource(
                            Res.string.profile_stats_since, localizedShortMonthName(firstMonth), firstYear,
                        )
                        else -> stringResource(Res.string.profile_stats_lifetime)
                    }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                }
            }
        }
        if (review.movies.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.textSecondary, modifier = Modifier.size(22.dp))
        }
    }
    if (review.movies.isEmpty()) return

    val timeLabel = stringResource(Res.string.profile_stats_runtime)
    val ratingLabel = stringResource(Res.string.profile_stats_rating)
    val longestLabel = stringResource(Res.string.profile_stats_longest)
    val longest = review.longest
    val empty = stringResource(Res.string.profile_stats_unavailable)
    val metrics = listOf(
        ProfileMetric(
            timeLabel, profileRuntimeLabel(review.movieTimeMs),
            stringResource(Res.string.profile_stats_coverage, review.timed.size, review.movies.size),
            onClick = if (review.timed.isEmpty()) null else ({ onMovies(timeLabel, review.timed.map { it.id }) }),
        ),
        ProfileMetric(
            ratingLabel, review.averageRating ?: "—",
            stringResource(Res.string.profile_stats_rated, review.rated.size),
            onClick = if (review.rated.isEmpty()) null else ({ onMovies(ratingLabel, review.rated.map { it.id }) }),
        ),
        favoriteMetric(stringResource(Res.string.profile_stats_genre), review.genre, onMovies),
        favoriteMetric(stringResource(Res.string.profile_stats_decade), review.decade, onMovies),
        favoriteMetric(stringResource(Res.string.profile_stats_director), review.director, onMovies),
        ProfileMetric(longestLabel, longest?.title ?: "—", longest?.runtimeMs?.let { profileRuntimeLabel(it) } ?: empty,
            longest?.let { { onMovies(longestLabel, listOf(it.id)) } }),
    )
    ProfileMetricGrid(metrics)
    Column(
        Modifier.fillMaxWidth().clip(ReviewShape).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, ReviewShape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val index = years.indexOf(year)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.profile_stats_monthly), modifier = Modifier.weight(1f),
                color = colors.textPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            IconButton(enabled = index < years.lastIndex, onClick = { selection = years[index + 1] }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(Res.string.profile_stats_older),
                    tint = if (index < years.lastIndex) colors.textPrimary else colors.textMuted.copy(alpha = .35f))
            }
            Text(year.toString(), color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
            IconButton(enabled = index > 0, onClick = { selection = years[index - 1] }) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(Res.string.profile_stats_newer),
                    tint = if (index > 0) colors.textPrimary else colors.textMuted.copy(alpha = .35f))
            }
        }
        if (months.isNotEmpty()) {
            val peak = months.values.maxOf { it.size }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 528.dp) 12 else 6
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    (1..12).chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { month ->
                                val ids = months[month].orEmpty()
                                val label = localizedShortMonthName(month)
                                val description = "$label $year · ${movieCount(ids.size)}"
                                Column(
                                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = ids.isNotEmpty(), role = Role.Button) {
                                            onMovies("$label $year", ids)
                                        }.semantics(mergeDescendants = true) { contentDescription = description },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(ids.size.toString(), style = MaterialTheme.typography.labelSmall,
                                        color = if (ids.isEmpty()) colors.textMuted else colors.textPrimary)
                                    Box(Modifier.size(20.dp, 66.dp).clip(RoundedCornerShape(6.dp))
                                        .background(colors.textMuted.copy(alpha = .1f)), contentAlignment = Alignment.BottomCenter) {
                                        if (ids.isNotEmpty()) {
                                            Box(Modifier.fillMaxWidth().height((66f * ids.size / peak).coerceAtLeast(3f).dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Brush.verticalGradient(listOf(if (ids.size == peak) Rose else Color(0xFFAB91FC), Violet))))
                                        }
                                    }
                                    Text(label, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Text(stringResource(Res.string.profile_stats_no_year), color = colors.textSecondary)
        }
        if (calendar.undated.isNotEmpty()) {
            val title = stringResource(Res.string.profile_stats_undated, calendar.undated.size)
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onMovies(title, calendar.undated) }
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        Text(stringResource(Res.string.profile_stats_date_note), color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun MovieTotal(count: Int, modifier: Modifier = Modifier) {
    Text(
        count.toString(), color = MaterialTheme.nuvio.colors.textPrimary, fontWeight = FontWeight.Bold,
        fontSize = 72.sp, lineHeight = 76.sp, letterSpacing = (-3).sp, maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 72.sp),
        modifier = modifier,
    )
}

@Composable
private fun favoriteMetric(
    label: String,
    group: ProfileMovieGroup?,
    onMovies: (String, List<String>) -> Unit,
): ProfileMetric {
    if (group == null) return ProfileMetric(label, "—", stringResource(Res.string.profile_stats_unavailable))
    return ProfileMetric(label, group.label, movieCount(group.ids.size)) { onMovies(group.label, group.ids) }
}

@Composable
private fun MovieYearBanner(year: Int, movies: List<ProfileMovie>, onClick: () -> Unit) {
    val posters = remember(movies) { movies.asSequence().mapNotNull { it.poster }.distinct().take(3).toList() }
    val time = remember(movies) { movies.sumOf { it.runtimeMs ?: 0L } }
    val caption = when {
        movies.isEmpty() -> stringResource(Res.string.profile_stats_no_year)
        time > 0L && movies.all { it.runtimeMs != null } ->
            stringResource(Res.string.profile_stats_year_time, movieCount(movies.size), profileRuntimeLabel(time))
        else -> movieCount(movies.size)
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().clip(ReviewShape)
            .background(Brush.horizontalGradient(listOf(Color(0xFF45288A), Color(0xFF762979), Color(0xFFAA356A))))
            .clickable(enabled = movies.isNotEmpty(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        val wide = maxWidth >= 500.dp && LocalDensity.current.fontScale < 1.4f
        val showPosters = maxWidth >= 260.dp && posters.isNotEmpty()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (wide) {
                Text(year.toString(), fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-2).sp,
                    color = Color.White, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (!wide) Text(year.toString(), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(stringResource(Res.string.profile_stats_year), color = Color.White,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(caption, color = Color.White.copy(alpha = .88f), style = MaterialTheme.typography.bodySmall)
            }
            if (showPosters) {
                Box(Modifier.width(if (wide) 116.dp else 80.dp).height(76.dp).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center) {
                    posters.reversed().forEachIndexed { i, url ->
                        val shift = i - (posters.size - 1) / 2f
                        val shape = RoundedCornerShape(6.dp)
                        AsyncImage(
                            model = url, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.offset(x = ((if (wide) 28 else 17) * shift).dp)
                                .rotate(shift * 11f).shadow(4.dp, shape).width(46.dp).aspectRatio(2f / 3)
                                .clip(shape).border(1.dp, Color.White.copy(alpha = .32f), shape),
                        )
                    }
                }
            }
            if (movies.isNotEmpty()) Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = Color.White,
                modifier = Modifier.size(20.dp))
        }
    }
}

internal class ProfileMetric(
    val label: String,
    val value: String,
    val detail: String = "",
    val onClick: (() -> Unit)? = null,
)

@Composable
internal fun ProfileMetricGrid(metrics: List<ProfileMetric>) {
    val colors = MaterialTheme.nuvio.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth / LocalDensity.current.fontScale >= 510.dp -> 3
            maxWidth / LocalDensity.current.fontScale >= 260.dp -> 2
            else -> 1
        }
        val narrowCards = maxWidth / columns / LocalDensity.current.fontScale < 220.dp
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            metrics.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { metric ->
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight().clip(ReviewShape)
                                .background(colors.surfaceCard).border(1.dp, colors.borderSubtle, ReviewShape)
                                .then(if (metric.onClick != null) Modifier.clickable(role = Role.Button, onClick = metric.onClick) else Modifier)
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(metric.label, color = colors.textSecondary, style = MaterialTheme.typography.labelMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val wrap = metric.value.length > (if (narrowCards) 10 else 25)
                            Text(metric.value, color = colors.textPrimary, fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.headlineSmall, maxLines = if (wrap) 2 else 1,
                                lineHeight = if (wrap) 23.sp else 32.sp, overflow = TextOverflow.Ellipsis,
                                autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = if (wrap) 18.sp else 25.sp))
                            if (metric.detail.isNotEmpty()) {
                                Text(metric.detail, style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
