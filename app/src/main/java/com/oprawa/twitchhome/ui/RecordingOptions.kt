package com.oprawa.twitchhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.data.WatchLater
import java.util.Locale

internal enum class RecordingList(val title: String) {
    All("Записи"), Continue("Продолжить просмотр"), Later("Смотреть позже")
}

@Composable
internal fun RecordingTabs(
    current: RecordingList, recentCount: Int, savedCount: Int, focusActive: Boolean = false,
    select: (RecordingList) -> Unit
) {
    val activeFocus = remember { FocusRequester() }
    LaunchedEffect(focusActive, current) {
        if (focusActive) {
            withFrameNanos { }
            activeFocus.requestFocus()
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        RecordingList.entries.forEach { tab ->
            val selected = tab == current
            val label = when (tab) {
                RecordingList.All -> "Все записи"
                RecordingList.Continue -> "Продолжить · $recentCount"
                RecordingList.Later -> "Смотреть позже · $savedCount"
            }
            CatalogTab(label, selected, activeFocus) { select(tab) }
        }
        Spacer(Modifier.weight(1f))
        if (LocalDensity.current.fontScale <= 1.1f)
            Text("Удерживайте OK для действий", fontSize=12.sp, color=TvColors.Muted,
                maxLines=1, overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CatalogTab(label: String, selected: Boolean, activeFocus: FocusRequester, onClick: () -> Unit) {
    val compact = LocalDensity.current.fontScale > 1.15f
    Button(
        onClick = onClick,
        modifier = (if (selected) Modifier.focusRequester(activeFocus) else Modifier)
            .semantics { this.selected = selected },
        shape = ButtonDefaults.shape(shape = TvShapes.Control),
        scale = ButtonDefaults.scale(focusedScale = 1f),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) TvColors.Accent.copy(alpha=.28f) else TvColors.Raised,
            contentColor = if (selected) TvColors.Link else TvColors.Text,
            focusedContainerColor = TvColors.Focus, focusedContentColor = TvColors.Background,
        ),
        contentPadding = PaddingValues(horizontal = if(compact) 8.dp else 14.dp, vertical = 10.dp)
    ) {
        if (selected) {
            Box(Modifier.size(7.dp).background(TvColors.Accent, CircleShape))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = if(compact) 13.sp else 15.sp, maxLines = 1)
    }
}

// A VOD may still be growing when Twitch creates its first thumbnail.
// Never show a stale duration shorter than the viewer's saved position.
internal fun knownLength(positionMs: Long, seconds: Int): Long =
    if (seconds > 0 && positionMs < seconds * 1000L) seconds.toLong() else 0L

internal fun recordingProgress(positionMs: Long, seconds: Int): Float =
    if (knownLength(positionMs, seconds) == 0L) 0f else (positionMs / (seconds * 1000f)).coerceIn(0f, 1f)

internal fun adjacentVideoKey(videos: List<Video>, removed: String, prefix: String = "video:"): String? {
    val index = videos.indexOfFirst { it.id == removed }
    if (index < 0) return null
    return (videos.getOrNull(index + 1) ?: videos.getOrNull(index - 1))?.let { prefix + it.id }
}

@Composable
internal fun RecordingOptions(
    video: Video, position: Long, isRecent: Boolean, isSaved: Boolean,
    onPlay: (fromStart: Boolean) -> Unit, onSave: () -> Boolean,
    onHide: () -> Unit, onChannel: () -> Unit, onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    var full by remember { mutableStateOf(false) }
    val time = formatDuration((position / 1000L).coerceAtLeast(1), Locale.ROOT)
    val length = formatDuration(knownLength(position, video.durationSeconds), Locale.ROOT)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { withFrameNanos { }; first.requestFocus() }
        Row(Modifier.fillMaxWidth(.77f).widthIn(max = 780.dp).heightIn(max = 480.dp)
            .background(TvColors.Surface, TvShapes.Panel).border(1.dp, TvColors.Border, TvShapes.Panel)
            .padding(24.dp), horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1.05f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16/9f).clip(TvShapes.Control)
                    .background(Brush.linearGradient(listOf(TvColors.Accent.copy(alpha=.38f), TvColors.Raised))),
                    contentAlignment=Alignment.Center) {
                    PlayerGlyph(PlayerGlyph.PLAY, TvColors.Text, true)
                    if (video.imageUrl.isNotBlank()) AsyncImage(video.imageUrl, null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                    if (length.isNotEmpty()) Text(length, Modifier.align(Alignment.BottomEnd).padding(10.dp)
                        .background(Color.Black.copy(alpha=.87f), TvShapes.Control).padding(horizontal=8.dp,vertical=3.dp),
                        fontSize=13.sp, color=TvColors.Text)
                    val progress = recordingProgress(position, video.durationSeconds)
                    if (progress > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                        .background(TvColors.Border)) {
                        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(TvColors.Accent))
                    }
                }
                Text(video.title.ifBlank { video.channelLogin }, color = TvColors.Text, fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, lineHeight = 24.sp, overflow = TextOverflow.Ellipsis)
                Text(listOf(video.channelLogin, if (position > 0) "Просмотрено $time" else "Запись")
                    .filter(String::isNotBlank).joinToString("  ·  "), color=TvColors.Link, fontSize=14.sp,
                    maxLines=1, overflow=TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Действия с записью", color=TvColors.Muted, fontSize=15.sp)
                val wide = Modifier.fillMaxWidth()
                TvAction(if (position > 0) "Продолжить с $time" else "Смотреть",
                    { onPlay(false) }, wide.focusRequester(first))
                if (position > 0) TvAction("Смотреть с начала", { onPlay(true) }, wide)
                TvAction(if (isSaved) "Убрать из «Смотреть позже»" else "Смотреть позже",
                    { full = !onSave() }, wide)
                if (full) Text("В списке уже ${WatchLater.LIMIT} записей. Сначала уберите одну из них.",
                    color=TvColors.Error, fontSize=13.sp)
                if (isRecent) TvAction("Убрать из продолжения", onHide, wide)
                if (video.channelLogin.isNotBlank()) TvAction("Открыть канал", onChannel, wide)
                TvAction("Назад", onClose, wide)
            }
        }
    }
}
