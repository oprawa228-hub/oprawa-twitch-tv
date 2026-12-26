package com.oprawa.twitchhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.LiveSource
import com.oprawa.twitchhome.data.Video

/** Non-interactive companion to the focused shortcut. The rail owns OK and long OK. */
@Composable
fun SidebarChannelPreview(
    channel: Channel,
    videoEnabled: Boolean,
    soundEnabled: Boolean = false,
    animationsEnabled: Boolean = true,
    resolvePreview: suspend (Channel) -> LiveSource,
) {
    val preview = rememberCatalogVideoPreview(channel, videoEnabled, false, resolvePreview, soundEnabled)
    Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 28.dp, top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 108.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelAvatar(channel, Modifier.size(44.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(channel.name, color = TvColors.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                    lineHeight = 27.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@${channel.login}", color = TvColors.Muted, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(1.dp).height(18.dp).background(TvColors.Border))
            Box(Modifier.size(8.dp).background(TvColors.Live, CircleShape))
            Text(if (channel.viewers >= 1000) "${homeViewerCount(channel.viewers)} зрителей"
                else viewerLabel(channel.viewers), color = TvColors.Text, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(TvShapes.Panel).background(TvColors.Surface)) {
            val art = channel.imageUrl
            if (art.isNotBlank()) {
                val large = remember(art) { art.replace("640x360", "1280x720") }
                var useOriginal by remember(art) { mutableStateOf(false) }
                AsyncImage(if (useOriginal) art else large, null, Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop, onError = { useOriginal = true })
            }
            preview?.let { CatalogVideoPreview(it, Modifier.matchParentSize(), animationsEnabled) }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, .55f to Color(0xB509090E), 1f to Color(0xF508080C)))
                .padding(start = 22.dp, end = 22.dp, top = 58.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("В эфире", Modifier.background(Color(0xFFC81D40), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold)
                    if (channel.category.isNotBlank()) Text(channel.category, color = TvColors.Text,
                        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(channel.title.ifBlank { channel.name }, color = TvColors.Text, fontSize = 25.sp,
                    letterSpacing = (-.4f).sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("OK", Modifier.background(TvColors.Raised, TvShapes.Control).padding(horizontal = 9.dp, vertical = 4.dp),
                color = TvColors.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("Смотреть эфир", color = TvColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("Удерживайте OK, чтобы открыть канал", color = TvColors.Muted, fontSize = 14.sp)
        }
    }
}

internal fun videoDate(video: Video): String =
    Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(video.createdAt)?.destructured?.let { (year, month, day) ->
        "$day.$month.$year"
    }.orEmpty()

@Composable
fun ChannelHeader(channel: Channel) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp).clip(TvShapes.Panel)
        .background(TvColors.Surface)) {
        if (channel.bannerUrl.isNotBlank()) AsyncImage(channel.bannerUrl, null,
            Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(TvColors.Surface,
            TvColors.Surface.copy(alpha = .9f), TvColors.Surface.copy(alpha = .65f)))).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ChannelAvatar(channel, Modifier.size(48.dp))
                Column(Modifier.weight(1f)) {
                    Text(channel.name, color = TvColors.Text, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@${channel.login}", color = TvColors.Muted, fontSize = 13.sp)
                }
            }
            if (channel.description.isNotBlank()) Text(channel.description, color = TvColors.Text,
                fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (channel.live) "${channel.category}  ·  ${viewerLabel(channel.viewers)}" else "Сейчас не в эфире · записи и клипы ниже",
                color = TvColors.Muted, fontSize = 12.sp)
        }
    }
}
