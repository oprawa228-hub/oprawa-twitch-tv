package com.oprawa.twitchhome.ui

import androidx.compose.animation.core.tween
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oprawa.twitchhome.chat.ChatClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.transform
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.oprawa.twitchhome.chat.ChatMessage
import com.oprawa.twitchhome.chat.ChatPresentation
import com.oprawa.twitchhome.chat.ChatColor
import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.ChatPosition
import com.oprawa.twitchhome.settings.ClockPlacement

/** Shared normalized geometry for the actual player and the 960 × 540 settings stage. */
object ChatLayout {
    const val theaterWidthFraction = .20f
    fun overlayWidth(settings: AppSettings): Float = settings.overlaySize.widthFraction
    fun overlayHeight(settings: AppSettings): Float = settings.overlaySize.heightFraction
    val inset = 20.dp

    fun alignment(position: ChatPosition): Alignment = when (position) {
        ChatPosition.TOP_LEFT -> Alignment.TopStart
        ChatPosition.TOP_RIGHT -> Alignment.TopEnd
        ChatPosition.BOTTOM_LEFT -> Alignment.BottomStart
        ChatPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
    }
}

/** Consume snapshots only while the panel is visible. The IRC client still processes
 * every message and moderation event, even when many arrive in the same frame. */
@Composable
internal fun LiveChatPanel(chat: ChatClient, settings: AppSettings) {
    val snapshots = remember(chat) { chat.messages.transform { emit(it); delay(125) } }
    val messages = snapshots.collectAsStateWithLifecycle(initialValue = emptyList())
    val status = chat.status.collectAsStateWithLifecycle()
    ChatPanel(messages.value, settings, status = status.value)
}

@Composable
fun ChatPanel(messages: List<ChatMessage>, settings: AppSettings, modifier: Modifier = Modifier, status: String = "") {
    val shown = remember(messages) { messages.takeLast(100) }
    val state = rememberLazyListState()
    LaunchedEffect(shown.lastOrNull()?.id, settings.chatTextSizeSp, settings.chatMode, settings.overlaySize) {
        if (shown.isNotEmpty()) state.scrollToItem(shown.lastIndex)
    }
    val theater = settings.theaterEnabled
    val hasClock = settings.showClock && settings.clockPlacement == ClockPlacement.CHAT
    val background = if (theater) Color(0xFF111116)
        else Color(0xFF090910).copy(alpha = settings.chatOpacity.coerceIn(0f, 1f))
    Box(modifier.clip(RoundedCornerShape(if (theater) 0.dp else 12.dp)).background(background)) {
        Column(Modifier.fillMaxSize()) {
            if (theater) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PlayerGlyph(PlayerGlyph.CHAT, TvColors.Text)
                    Text("Чат", color = TvColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), maxLines = 1)
                    if (hasClock) TvClock(settings)
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 13.dp).height(1.dp).background(Color.White.copy(alpha=.14f)))
            } else if (hasClock) TvClock(settings, Modifier.align(Alignment.End).padding(horizontal = 10.dp, vertical = 6.dp))
            (when (status) {
                "replay_loading" -> "Загружаем чат записи…"
                "replay_reconnecting" -> "Переподключаем чат…"
                "replay_unavailable" -> "Чат записи недоступен"
                "replay_empty" -> "В этой части записи нет сообщений"
                else -> ChatPresentation.statusLabel(status, shown.isNotEmpty())
            })?.let { label ->
                Text(label, color = TvColors.Muted,
                    fontSize = settings.chatTextSizeSp.sp, modifier = Modifier.padding(10.dp))
            }
            LazyColumn(state = state, modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 13.dp, vertical = if (theater) 14.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (theater) 8.dp else 5.dp, Alignment.Bottom)) {
                items(shown, key = { it.id }) { message ->
                    val nickColor = remember(message.color) {
                        Color(ChatColor.readable(message.color))
                    }
                    val line = remember(message) { buildAnnotatedString {
                        withStyle(SpanStyle(color = nickColor, fontWeight = FontWeight.Bold)) {
                            append(message.nickname); append("  ")
                        }
                        append(message.text)
                    } }
                    Text(line, modifier = if (settings.animationsEnabled) Modifier.animateItem(
                        fadeInSpec = tween(110), placementSpec = null, fadeOutSpec = null) else Modifier,
                        style = TextStyle(shadow = Shadow(Color.Black, Offset(0f, 1f), 3f)),
                        color = TvColors.Text, fontSize = settings.chatTextSizeSp.sp,
                        lineHeight = (settings.chatTextSizeSp * 1.35f).sp)
                }
            }
        }
    }
}
