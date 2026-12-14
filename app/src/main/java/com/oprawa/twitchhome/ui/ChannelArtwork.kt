package com.oprawa.twitchhome.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import com.oprawa.twitchhome.LocalUhdCatalog
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.oprawa.twitchhome.data.Channel
import kotlinx.coroutines.delay

@Composable
internal fun ChannelAvatar(channel: Channel, modifier: Modifier = Modifier) {
    HomeAvatar(channel.name.ifBlank { channel.login }, channel.avatarUrl, modifier)
}

/** Reuse one decoded size between the rail, player and detail page. Never retry off-screen. */
@Composable
internal fun HomeAvatar(name: String, image: String, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val fallback = remember(name) {
        val tint = when (name.hashCode() and 3) {
            0 -> Color(0xFF644895)
            1 -> Color(0xFF315970)
            2 -> Color(0xFF794862)
            else -> Color(0xFF44477A)
        }
        Brush.linearGradient(listOf(tint, TvColors.Raised))
    }
    Box(modifier.clip(CircleShape).background(fallback), contentAlignment = Alignment.Center) {
        var ready by remember(image) { mutableStateOf(false) }
        if (!ready) Text(name.trim().take(1).uppercase(), fontSize = 14.sp,
            color = TvColors.Text, fontWeight = FontWeight.Bold, maxLines = 1)
        if (image.isNotBlank()) {
            val request = remember(context, image) {
                ImageRequest.Builder(context).data(image).size(128, 128).build()
            }
            var attempt by remember(image) { mutableIntStateOf(0) }
            var failed by remember(image) { mutableStateOf(false) }
            if (failed && attempt < 2) LaunchedEffect(image, attempt) {
                delay(if (attempt == 0) 1500L else 6000L)
                failed = false
                attempt++
            }
            key(image, attempt) {
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    onError = { failed = true; ready = false }, onSuccess = { ready = true; failed = false })
            }
        }
    }
}

internal fun arrivalShade(progress: Float) = .22f * (1f - progress.coerceIn(0f, 1f))

/** Fade the incoming pane only. Two live panes would compete for audio and D-pad focus. */
@Composable
internal fun Modifier.catalogArrival(route: String, enabled: Boolean): Modifier {
    if (!enabled) return this
    val motion = rememberPreviewMotionEnabled(enabled)
    val entrance = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(route) }
    LaunchedEffect(route, motion) {
        if (motion && previous != route) {
            previous = route
            entrance.snapTo(0f)
            entrance.animateTo(1f, tween(145))
        } else {
            previous = route
            entrance.snapTo(1f)
        }
    }
    if (LocalUhdCatalog.current) {
        // This pane sits on the solid root background. Blending that colour over
        // the pane gives the same fade without a page-sized alpha texture.
        return drawWithContent {
            drawContent()
            val shade = arrivalShade(entrance.value)
            if (shade > 0f) drawRect(TvColors.Background, alpha = shade)
        }.graphicsLayer {
            translationX = 7.dp.toPx() * (1f - entrance.value)
            clip = entrance.value < 1f
        }
    }
    return graphicsLayer {
        alpha = .78f + .22f * entrance.value
        translationX = 7.dp.toPx() * (1f - entrance.value)
    }
}

@Composable
internal fun PlaybackArtwork(url: String, modifier: Modifier = Modifier) {
    Box(modifier.background(TvColors.Background)) {
        if (url.isNotBlank()) AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            Color.Black.copy(alpha = .37f), Color.Black.copy(alpha = .6f), TvColors.Background
        ))))
    }
}

@Composable
internal fun ConnectingLabel(modifier: Modifier = Modifier) {
    Row(modifier.background(TvColors.Surface.copy(alpha = .93f), TvShapes.Control)
        .padding(horizontal = 18.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(TvColors.Link, CircleShape))
        Text("Подключение к Twitch…", color = TvColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}
