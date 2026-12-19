package com.nuvio.app.features.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.youtube.LocalYouTubePlayerAction

@Composable
internal fun oneTubeActions(): List<PlayerControlAction> {
    val action = LocalYouTubePlayerAction.current ?: return emptyList()
    fun tint(active: Boolean) = if (active) Color(0xFFFF4257) else Color.White
    return listOfNotNull(
        PlayerControlAction("YouTube", action.onClick, icon = Icons.Rounded.PlayCircle, tint = Color(0xFFFF0033)),
        action.onChannel?.let {
            PlayerControlAction(action.channelName?.takeIf { name -> name.isNotBlank() } ?: "Open channel",
                it, icon = Icons.Rounded.PlayCircle, avatar = action.channelImage)
        },
        action.onChat?.let {
            PlayerControlAction(if (action.chatOn) "Hide live chat" else "Show live chat", it,
                icon = Icons.Rounded.Forum, tint = tint(action.chatOn))
        },
        action.onSubscribe?.let {
            PlayerControlAction(if (action.subscribed) "Subscribed" else "Subscribe", it,
                icon = if (action.subscribed) Icons.Rounded.NotificationsActive else Icons.Rounded.PersonAdd,
                tint = tint(action.subscribed))
        },
        action.onLike?.let {
            PlayerControlAction(if (action.liked) "Remove like" else "Like", it,
                icon = Icons.Rounded.ThumbUp, tint = tint(action.liked))
        },
        action.onDislike?.let {
            PlayerControlAction(if (action.disliked) "Remove dislike" else "Dislike", it,
                icon = Icons.Rounded.ThumbDown, tint = tint(action.disliked))
        },
        action.onComments?.let { PlayerControlAction("Comments", it, icon = Icons.Rounded.Forum) },
        action.onLoop?.let {
            PlayerControlAction(if (action.looping) "Stop looping" else "Loop this video", it,
                icon = if (action.looping) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                tint = tint(action.looping))
        },
    )
}
