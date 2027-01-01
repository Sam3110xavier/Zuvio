package com.nuvio.app.features.player.skip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.player.PlayerTitleArtwork
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.delay

@Composable
fun MovieRecommendationCard(
    recommendations: List<MetaPreview>,
    stage: Int,
    dismissed: Boolean,
    controlsVisible: Boolean,
    onOpen: (MetaPreview) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (recommendations.isEmpty()) return

    val ended = stage >= PlayerNextEpisodeRules.MOVIE_RECOMMENDATION_STAGE_ENDED
    val shouldShow = stage > 0 && (!dismissed || controlsVisible)
    var autoHidden by remember { mutableStateOf(false) }

    LaunchedEffect(stage) {
        autoHidden = false
    }

    LaunchedEffect(shouldShow, autoHidden, controlsVisible, ended) {
        if (shouldShow && !autoHidden && !controlsVisible && !ended) {
            delay(MOVIE_RECOMMENDATION_AUTO_HIDE_MS)
            autoHidden = true
        }
    }

    val visible = shouldShow && (ended || !autoHidden || controlsVisible)

    PlatformBackHandler(enabled = visible && !dismissed, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(animationSpec = tween(260), initialOffsetX = { it / 2 }) +
            fadeIn(animationSpec = tween(220)),
        exit = slideOutHorizontally(animationSpec = tween(200), targetOffsetX = { it / 2 }) +
            fadeOut(animationSpec = tween(160)),
        modifier = modifier,
    ) {
        val tmdbSettings by remember {
            TmdbSettingsRepository.ensureLoaded()
            TmdbSettingsRepository.uiState
        }.collectAsStateWithLifecycle()

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            contentPadding = PaddingValues(horizontal = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recommendations, key = { "${it.type}:${it.id}" }) { preview ->
                val suppliedLogo = preview.logo?.takeIf(String::isNotBlank)
                val lookupLanguage = tmdbSettings.language.takeIf {
                    suppliedLogo == null && (preview.id.startsWith("tmdb:") || tmdbSettings.enabled && tmdbSettings.useArtwork)
                }
                var fetchedLogo by remember(preview.id, preview.type, lookupLanguage) { mutableStateOf<String?>(null) }
                LaunchedEffect(preview.id, preview.type, lookupLanguage) {
                    if (lookupLanguage != null) {
                        fetchedLogo = TmdbMetadataService.fetchLocalizedLogo(preview.id, preview.type, lookupLanguage)
                    }
                }

                Box(
                    modifier = Modifier
                        .width(248.dp)
                        .height(140.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(enabled = visible) { onOpen(preview) },
                ) {
                    AsyncImage(
                        model = preview.banner ?: preview.poster,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                    PlayerTitleArtwork(
                        title = preview.name,
                        logoUrl = suppliedLogo ?: fetchedLogo,
                        showLogo = true,
                        textStyle = MaterialTheme.typography.labelLarge,
                        textColor = Color.White,
                        maxLines = 2,
                        maxLogoHeight = 38.dp,
                        maxLogoWidth = 160.dp,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(RecommendationTitleGradient)
                            .padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }
}

private val RecommendationTitleGradient = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))

private const val MOVIE_RECOMMENDATION_AUTO_HIDE_MS = 10_000L
