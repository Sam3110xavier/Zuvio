package com.nuvio.app.features.downloads

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.ui.PlayerView
import com.nuvio.app.features.player.FullscreenPlayerDialog
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal actual object DownloadPreview {
    actual val supported = true
    actual fun position(item: DownloadItem, after: Long) = DownloadsStorage.previewPosition(item.fileName, after)

    // Keep preview EOF, seeks and errors out of the normal watched/autoplay pipeline.
    @androidx.annotation.OptIn(UnstableApi::class)
    @Composable
    actual fun Show(item: DownloadItem, onClose: () -> Unit) {
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val scheduler = remember(context) { DownloadsPlatformDownloader.scheduler(context) }
        val player = remember(item.id, context, owner) {
            val extractors = DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
            val source = ProgressiveMediaSource.Factory(
                { GrowingDownloadSource(context.applicationContext, scheduler, item) }, extractors,
            ).setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
                .createMediaSource(MediaItem.fromUri(Uri.fromParts("preview", item.id, null)))
            ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(AudioAttributes.DEFAULT, true)
                setMediaSource(source, DownloadPreview.position(item, 0L) ?: 0L)
                prepare()
                playWhenReady = true
            }
        }
        var message by remember(player) { mutableStateOf<StringResource?>(null) }
        var played by remember(player) { mutableStateOf(false) }
        val bookmark = remember(player) { mutableLongStateOf(0L) }
        fun save() {
            if (played && bookmark.longValue > 0 && scheduler.store.get(item.fileName)?.item?.id == item.id) {
                DownloadsStorage.savePreview(item.fileName, bookmark.longValue)
            }
        }
        DisposableEffect(player, owner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    save()
                    player.pause()
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                save()
                player.release()
            }
        }
        LaunchedEffect(player) {
            var bufferingTicks = 0
            var ticks = 0
            while (true) {
                if (player.isPlaying) {
                    played = true
                    bookmark.longValue = player.currentPosition
                }
                bufferingTicks = if (player.playbackState == Player.STATE_BUFFERING) bufferingTicks + 1 else 0
                message = when {
                    player.playerError != null -> Res.string.download_preview_unavailable
                    player.playbackState == Player.STATE_ENDED -> Res.string.download_preview_end
                    bufferingTicks < 4 -> null
                    !played -> Res.string.download_preview_index
                    else -> Res.string.download_preview_wait
                }
                if (++ticks % 10 == 0 && player.isPlaying) save()
                delay(500)
            }
        }
        FullscreenPlayerDialog(onDismiss = onClose) {
            Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
                    if (item.status == DownloadStatus.Paused) {
                        TextButton(onClick = { DownloadsRepository.resumeDownload(item.id) }) {
                            Text(stringResource(Res.string.download_preview_resume), color = Color.White)
                        }
                    }
                    TextButton(onClick = onClose) { Text(stringResource(Res.string.action_close), color = Color.White) }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    AndroidView(
                        factory = { PlayerView(it) },
                        update = { it.player = player },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { it.player = null },
                    )
                    message?.let { text ->
                        val paused = text == Res.string.download_preview_wait && item.status == DownloadStatus.Paused
                        Text(
                            stringResource(if (paused) Res.string.download_preview_paused else text),
                            color = Color.White,
                            modifier = Modifier.align(Alignment.TopCenter).background(Color.Black.copy(alpha = 0.75f)).padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}
