package com.nuvio.app.features.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.youtube.LocalYouTubePlayerAction

@Composable
internal fun oneTubeActions(): List<PlayerControlAction> {
    val action = LocalYouTubePlayerAction.current ?: return emptyList()
    fun tint(active: Boolean) = if (active) Color(0xFFFF4257) else Color.White
    return listOfNotNull(
        PlayerControlAction("YouTube", action.onClick, icon = Icons.Rounded.PlayCircle, tint = Color(0xFFFF0033)),
        action.onChat?.let {
            PlayerControlAction(if (action.chatOn) "Hide live chat" else "Show live chat", it,
                icon = Icons.Rounded.Forum, tint = tint(action.chatOn))
        },
        action.onLoop?.let {
            PlayerControlAction(if (action.looping) "Stop looping" else "Loop this video", it,
                icon = if (action.looping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                tint = tint(action.looping))
        },
    )
}
