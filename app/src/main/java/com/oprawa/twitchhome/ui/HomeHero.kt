package com.oprawa.twitchhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.oprawa.twitchhome.LocalUhdCatalog
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.ClockStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val Lilac = Color(0xFFBD91FF)
private val ControlTint = Color(0xEB2B2A31)
private val Shade = Shadow(Color(0xA0000000), Offset(0f, 2f), 9f)
internal enum class HomeIcon { Play, User, Heart, Previous, Next, Game }

private val whitespace = Regex("\\s+")
private val livePrefix = Regex("""^(?:(?:🔴\uFE0F?|\[LIVE\]|\[В ЭФИРЕ\])\s*)+""", RegexOption.IGNORE_CASE)
private val command = Regex("""[\s|│┃•·]![\p{L}\d_]""")
private val trailingMentions = Regex("""[|│┃•·]\s*@[a-zA-Z0-9_]+(?:\s+@[a-zA-Z0-9_]+)*$""")

/** Strip trailing bot instructions from the home presentation only. The original title travels to playback. */
internal fun homeStreamTitle(channel: Channel): String {
    val title = channel.title.replace(whitespace, " ").trim().replace(livePrefix, "")
    val cut = command.find(title)?.range?.first ?: title.length
    val withoutCommands = title.substring(0, cut).trimEnd(' ', '|', '│', '┃', '•', '·')
    return withoutCommands.replace(trailingMentions, "").trim().ifBlank { channel.name }
}

@Composable
internal fun HomeHero(
    channel: Channel, slide: Int, count: Int, favorite: Boolean, clockEnabled: Boolean,
    clockSettings: AppSettings,
    height: Dp, edge: Dp, actions: HomeActions, watch: () -> Unit, details: () -> Unit,
    onFollowing: (() -> Unit)?, toggleFavorite: (() -> Unit)?, select: (Int) -> Unit,
) {
    val title = remember(channel.title, channel.name) { homeStreamTitle(channel) }
    val dark = TvColors.Background
    val scale = LocalDensity.current.fontScale
    val compact = height < 290.dp || scale > 1.15f
    val followingFocused = actions.isFocused("following")
    val uhd = LocalUhdCatalog.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
        val narrow = maxWidth < 800.dp
        val bodyWidth = maxWidth * (if (narrow) .59f else .53f)
        val singleSize = if (compact) 29 else if (narrow) 34 else 40
        val measurer = rememberTextMeasurer()
        val singleWidth = remember(measurer, title, singleSize) {
            measurer.measure(title, TextStyle(fontSize = singleSize.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-.65f).sp), maxLines = 1).size.width
        }
        val expandedTitle = singleWidth > with(LocalDensity.current) { (bodyWidth - edge).roundToPx() }
        val mainSize = when {
            !expandedTitle -> singleSize
            compact -> 23
            narrow -> 27
            else -> 30
        }
        val heroWidth = maxWidth * .76f
        val nameLimit = maxWidth * .35f
        val clear = Color.Transparent
        val source = remember(channel.imageUrl) { channel.imageUrl.replace("640x360", "1280x720") }
        var original by remember(source) { mutableStateOf(false) }
        // Reuse the static image and gradients as a single native-resolution layer.
        // Focus, titles, clock and slide controls never invalidate this artwork.
        val artwork = if (uhd) Modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        } else Modifier
        Box(Modifier.matchParentSize().then(artwork).background(dark)) {
            if (source.isNotBlank()) {
                AsyncImage(model = if (original) channel.imageUrl else source,
                    contentDescription = null, modifier = Modifier.width(heroWidth).fillMaxHeight().align(Alignment.TopEnd),
                    contentScale = ContentScale.Crop, onError = { original = true })
            }
            Box(Modifier.matchParentSize()
                .background(Brush.horizontalGradient(0f to dark, .24f to dark, .39f to dark.copy(alpha = .8f),
                    .60f to dark.copy(alpha = .26f), .79f to clear))
                .background(Brush.verticalGradient(0f to Color(0x84000000), .3f to clear, .53f to clear,
                    .83f to dark.copy(alpha = .68f), 1f to dark)))
        }
        Box(Modifier.matchParentSize().menuTitleShade())
        Row(Modifier.fillMaxWidth().padding(horizontal = edge).padding(top = if (compact) 14.dp else 19.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.slideWithMenu()) { TwitchMark(29.dp) }
            if (clockEnabled && clockSettings.showClock) HomeClock(clockSettings)
        }
        val buttonHeight = if (compact) 38.dp else 41.dp
        val controlOffset = if (compact) 19.dp else 36.dp
        val bodyTop = if (compact) 50.dp else 71.dp
        Column(Modifier.width(bodyWidth).slideWithMenu()
            .padding(start = edge).offset(y = bodyTop)
            .height((height - bodyTop - buttonHeight - controlOffset - 10.dp).coerceAtLeast(92.dp)),
            verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HomeAvatar(channel.name, channel.avatarUrl, Modifier.size(if (compact) 27.dp else 32.dp))
                Spacer(Modifier.width(10.dp))
                Text(channel.name, modifier = Modifier.widthIn(max = nameLimit),
                    fontWeight = FontWeight.Bold, color = TvColors.Text, fontSize = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (channel.viewers > 0) {
                    Spacer(Modifier.width(13.dp))
                    Box(Modifier.width(1.dp).height(13.dp).background(Color.White.copy(alpha = .35f)))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.size(8.dp).background(Color(0xFFFF3449), CircleShape))
                    Spacer(Modifier.width(7.dp))
                    val viewers = if (channel.viewers < 1_000) viewerLabel(channel.viewers)
                        else homeViewerCount(channel.viewers) + " зрителей"
                    Text(viewers, color = TvColors.Text, fontSize = 14.sp, maxLines = 1,
                        fontWeight = FontWeight.Medium, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(if (compact) 4.dp else 9.dp))
            Text(title, modifier = Modifier.weight(1f, fill = false),
                style = TextStyle(shadow = Shade), color = TvColors.Text,
                maxLines = if (expandedTitle) 2 else 1, overflow = TextOverflow.Ellipsis,
                fontSize = mainSize.sp, lineHeight = (mainSize * 1.11f).sp, letterSpacing = (-.65f).sp,
                fontWeight = FontWeight.Bold)
            if (channel.category.isNotBlank()) {
                Spacer(Modifier.height(if (compact) 5.dp else 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HomeGlyph(HomeIcon.Game, Color(0xFFDEDFE7), 19.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(channel.category, color = Color(0xFFDEDFE7), fontSize = 15.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(shadow = Shade))
                }
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = edge)
            .padding(bottom = controlOffset), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.slideWithMenu(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeAction(actions, "play", "Смотреть эфир · ${channel.name}", "Смотреть эфир", HomeIcon.Play,
                height = buttonHeight, onLongClick = details, onClick = watch)
            HomeAction(actions, "details", "Канал · ${channel.name}", "Канал", HomeIcon.User,
                height = buttonHeight, onClick = details)
            if (onFollowing != null) HomeAction(actions, "following",
                if (toggleFavorite == null) "Мои каналы" else "Избранное",
                if (!compact && !narrow && toggleFavorite != null && followingFocused) "Избранное" else "",
                HomeIcon.Heart, height = buttonHeight, lit = favorite, onClick = onFollowing, onLongClick = toggleFavorite)
            }
            Spacer(Modifier.weight(1f))
            if (count > 1) {
                HomeAction(actions, "prev", "Предыдущий эфир", "", HomeIcon.Previous,
                    short = true, onClick = { select(-1) })
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(count) { index ->
                        val active = index == slide
                        Box(Modifier.size(if (active) 17.dp else 6.dp, 6.dp)
                            .background(if (active) TvColors.Text else Color(0x81FFFFFF), CircleShape))
                    }
                }
                HomeAction(actions, "next", "Следующий эфир", "", HomeIcon.Next,
                    short = true, onClick = { select(1) })
            }
        }
        if (followingFocused && !compact && toggleFavorite != null) {
            val hint = if (favorite) "Удерживайте OK, чтобы убрать канал из избранного"
                else "Удерживайте OK, чтобы добавить канал в избранное"
            Text(hint, Modifier.align(Alignment.BottomStart).slideWithMenu().padding(start=edge, bottom=9.dp),
                fontSize=13.sp, fontWeight=FontWeight.Medium, color=TvColors.Link, maxLines=1)
        }
    }
}

@Composable
private fun HomeClock(settings: AppSettings) {
    val locale = remember { Locale.forLanguageTag("ru-RU") }
    val date = remember { SimpleDateFormat("EEE, d MMMM", locale) }
    val time = remember { SimpleDateFormat("HH:mm", locale) }
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = Date()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Text(date.format(now).replaceFirstChar { it.titlecase(locale) }, color = TvColors.Text,
            fontSize = 14.sp, style = TextStyle(shadow = Shade))
        if (settings.clockStyle == ClockStyle.CLASSIC) {
            Text(time.format(now), color = TvColors.Text, fontWeight = FontWeight.Bold,
                fontSize = 19.sp, style = TextStyle(shadow = Shade))
        } else TvClock(settings, textOverride = time.format(now))
    }
}

@Composable
internal fun HomeAction(
    actions: HomeActions, id: String, description: String, text: String, icon: HomeIcon,
    height: Dp = 41.dp, short: Boolean = false, lit: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val focused = actions.isFocused(id)
    val more = id.startsWith("all:")
    val size = if (short) 30.dp else height
    val color = when {
        focused -> TvColors.Background
        more -> Color(0xFFD8C9F0)
        else -> TvColors.Text
    }
    val fill = when {
        focused -> TvColors.Focus
        id == "play" -> TvColors.Accent
        short && !more -> Color(0xA91A191F)
        else -> ControlTint
    }
    Row(Modifier.homeTarget(actions, id, description, onLongClick, onClick).height(size)
        .then(if (text.isEmpty()) Modifier.width(size) else Modifier)
        .background(fill, CircleShape)
        .padding(horizontal = if (text.isEmpty()) 0.dp else if (short) 10.dp else 17.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (more) {
            Text(text, fontSize = 14.sp, color = color, fontWeight = FontWeight.Medium, maxLines = 1)
            Spacer(Modifier.width(3.dp))
        }
        HomeGlyph(icon, if (lit) { if (focused) TvColors.Accent else Lilac } else color,
            if (short) 16.dp else 18.dp, lit)
        if (!more && text.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(text, fontSize = 15.sp, color = color, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
internal fun HomeGlyph(icon: HomeIcon, ink: Color, width: Dp, filled: Boolean = false) {
    Canvas(Modifier.size(width)) {
        val u = size.width / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val line = Stroke(2.1f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (icon) {
            HomeIcon.Play -> drawPath(Path().apply {
                moveTo(6 * u, 3 * u); lineTo(21 * u, 12 * u); lineTo(6 * u, 21 * u); close()
            }, ink)
            HomeIcon.User -> {
                drawCircle(ink, 4.1f * u, p(12f, 7.5f), style = line)
                drawArc(ink, 180f, 180f, false, p(3.2f, 14f), Size(17.6f * u, 13f * u), style = line)
            }
            HomeIcon.Next, HomeIcon.Previous -> {
                val x = if (icon == HomeIcon.Next) 9f else 15f
                drawPath(Path().apply {
                    moveTo(x * u, 6 * u); lineTo((24f - x) * u, 12 * u); lineTo(x * u, 18 * u)
                }, ink, style = line)
            }
            HomeIcon.Heart -> {
                val heart = Path().apply {
                    moveTo(12 * u, 21 * u)
                    cubicTo(-8 * u, 8 * u, 6 * u, -1 * u, 12 * u, 6 * u)
                    cubicTo(18 * u, -1 * u, 32 * u, 8 * u, 12 * u, 21 * u)
                    close()
                }
                if (filled) drawPath(heart, ink) else drawPath(heart, ink, style = line)
            }
            HomeIcon.Game -> {
                drawPath(Path().apply {
                    moveTo(8 * u, 5 * u); lineTo(16 * u, 5 * u)
                    cubicTo(21 * u, 5 * u, 24 * u, 17 * u, 21 * u, 19 * u)
                    lineTo(16 * u, 16 * u); lineTo(8 * u, 16 * u); lineTo(3 * u, 19 * u)
                    cubicTo(0f, 17 * u, 3 * u, 5 * u, 8 * u, 5 * u)
                }, ink, style = line)
                drawLine(ink, p(6f, 10.5f), p(10f, 10.5f), 2 * u)
                drawLine(ink, p(8f, 8.5f), p(8f, 12.5f), 2 * u)
                drawCircle(ink, u, p(15f, 11f)); drawCircle(ink, u, p(18f, 9f))
            }
        }
    }
}
