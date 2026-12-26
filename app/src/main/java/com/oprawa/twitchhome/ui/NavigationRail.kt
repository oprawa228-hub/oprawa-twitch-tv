package com.oprawa.twitchhome.ui

import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.oprawa.twitchhome.data.Channel
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/** UI state only: one host-owned subscription monitor supplies both the rail and catalog. */
data class FollowingSidebarState(
    val channels: List<Channel> = emptyList(),
    val signedIn: Boolean = false,
    val loading: Boolean = false,
    val initialized: Boolean = false,
    val error: String? = null,
    val favoriteIds: Set<String> = emptySet(),
    val unknownStatusIds: Set<String> = emptySet(),
)

private data class RailEntry(val key: String, val label: String)

private val entries = listOf(RailEntry("search", "Поиск"), RailEntry("home", "Главная"), RailEntry("following", "Каналы"),
    RailEntry("recordings", "Записи"), RailEntry("categories", "Категории"),
    RailEntry("streams", "Рекомендации"))
// OprawaTube: same edge, row centres, icon lane and label baseline at 960 × 540 dp.
private val compactRailWidth = 67.dp
private val expandedRailWidth = 265.dp
private val railShape = androidx.compose.foundation.shape.RoundedCornerShape(11.dp)
private val railWhite = Color(0xFFF8F9FA)
private val railPanel = Color(0xFF252729)

private class RailEdge {
    var width by mutableStateOf<State<Dp>?>(null)
    val shift: Dp get() = (width?.value ?: compactRailWidth) - compactRailWidth
}

private val LocalRailEdge = staticCompositionLocalOf<RailEdge?> { null }
private val panelEasing = CubicBezierEasing(.30f, .05f, .22f, 1f)

/** Increase contrast only behind the translated copy. Neither the artwork nor
 * the clock needs to move or be remeasured while the rail opens. */
@Composable
internal fun Modifier.menuTitleShade(): Modifier {
    val edge = LocalRailEdge.current ?: return this
    return graphicsLayer {
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        alpha = (edge.shift / (expandedRailWidth - compactRailWidth)).coerceIn(0f, 1f)
    }.background(Brush.horizontalGradient(0f to TvColors.Background.copy(alpha = .8f),
        .56f to TvColors.Background.copy(alpha = .58f), .75f to TvColors.Background.copy(alpha = .45f),
        .94f to Color.Transparent))
}

/** Match the other TV catalogs. The body keeps its measured size and text baselines.
 * Only the translating layer and the fixed trailing gradient read the moving edge. */
@Composable
internal fun Modifier.slideWithMenu(fade: Boolean = false): Modifier {
    val edge = LocalRailEdge.current ?: return this
    val ltr = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Ltr
    val base = if (!fade) this else drawWithCache {
        val strip = minOf(size.width, 112.dp.toPx())
        val start = if (ltr) size.width - strip else 0f
        val colors = listOf(Color.Transparent, TvColors.Background)
        val brush = Brush.horizontalGradient(if (ltr) colors else colors.reversed(),
            startX = start, endX = start + strip)
        val extent = Size(strip, size.height)
        val offset = Offset(start, 0f)
        onDrawWithContent {
            drawContent()
            val amount = (edge.shift / (expandedRailWidth - compactRailWidth)).coerceIn(0f, 1f)
            if (amount > 0) drawRect(brush, topLeft = offset, size = extent, alpha = amount)
        }
    }
    return base.graphicsLayer {
        translationX = edge.shift.toPx() * if (ltr) 1f else -1f
    }
}

@Composable
internal fun CatalogNavigationLayout(
    modifier: Modifier = Modifier,
    waitingForContent: Boolean = false,
    fixedHero: Boolean = false,
    channelPreview: Boolean = false,
    rail: @Composable (needsInitialFocus: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    var layoutHasFocus by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val edge = remember { RailEdge() }
    CompositionLocalProvider(LocalRailEdge provides edge) {
        Box(modifier.fillMaxSize().onFocusChanged { layoutHasFocus = it.hasFocus }.focusGroup()) {
            Box(Modifier.zIndex(1f)) { rail(waitingForContent && windowFocused && !layoutHasFocus) }
            val start = if (channelPreview) expandedRailWidth else compactRailWidth
            Box(Modifier.fillMaxSize().padding(start = start).clipToBounds()) {
                val page = Modifier.fillMaxSize()
                Box(if (fixedHero || channelPreview) page else page.slideWithMenu(fade = true)) { content() }
            }
        }
    }
}

/** Search above the library, confirmed live channels below it, Settings alone at the bottom. */
@Composable
fun NavigationRail(
    selected: String,
    onSelect: (String) -> Unit,
    accountName: String,
    modifier: Modifier = Modifier,
    onFocusOwnership: (Boolean) -> Unit = {},
    following: FollowingSidebarState = FollowingSidebarState(signedIn = accountName.isNotBlank()),
    onChannelPreview: (Channel) -> Unit = {},
    onChannelSelect: (Channel) -> Unit = {},
    onChannelDetails: (Channel) -> Unit = {},
    onChannelFocusChanged: (String?) -> Unit = {},
    allowExpand: Boolean = true,
    animationsEnabled: Boolean = true,
    needsInitialFocus: Boolean = false,
    onReturnToSelected: (() -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxHeight()) {
    // Six destinations + Settings + spacing/divider; only show complete shortcut rows.
    val capacity = ((maxHeight - 362.dp) / 43.dp).toInt().coerceIn(0, 4)
    var railFocused by remember { mutableStateOf(false) }
    val expanded = railFocused && allowExpand
    val motion = rememberPreviewMotionEnabled(animationsEnabled)
    val openWidth = expandedRailWidth
    val width = animateDpAsState(if (expanded) openWidth else compactRailWidth,
        animationSpec = if (motion) tween(260, easing = panelEasing) else snap(), label = "navigation width")
    val sharedEdge = LocalRailEdge.current
    DisposableEffect(sharedEdge, width) {
        sharedEdge?.width = width
        onDispose { if (sharedEdge?.width === width) sharedEdge.width = null }
    }
    val labelsVisible by remember { derivedStateOf { width.value > compactRailWidth } }
    // Derive text opacity from the same edge that moves the catalog. A quick reversal
    // never starts a second transition, changes row bounds or delays accepting input.
    val labelModifier = Modifier.revealedTextWidth(openWidth - 84.dp).graphicsLayer {
        // The two text lines never overlap. Avoid one alpha texture per label.
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        val progress = (width.value - compactRailWidth) / (openWidth - compactRailWidth)
        alpha = ((progress - .12f) / .70f).coerceIn(0f, 1f)
    }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val channelsById = remember(following.channels, following.unknownStatusIds) {
        following.channels.filter { it.live && it.id !in following.unknownStatusIds }.associateBy { it.id }
    }
    // Freeze the relative order within each group while navigating. Newly live favorites
    // take priority over other shortcuts, but a polling reorder never moves the current row.
    var order by remember(following.signedIn, accountName) { mutableStateOf<List<String>>(emptyList()) }
    val channelIds = remember(railFocused, order, following.channels, following.unknownStatusIds, following.favoriteIds, capacity) {
        val live = channelsById.keys
        val stable = if (railFocused) order.filter { it in live } else emptyList()
        val favorites = following.favoriteIds.filter { it in live }
        val candidates = (stable + favorites + live).distinct()
        val (pinned, others) = candidates.partition { it in following.favoriteIds }
        (pinned + others).take(capacity)
    }
    val channels = channelIds.mapNotNull(channelsById::get)
    val focusedChannelId = focusedKey?.takeIf { it.startsWith("live:") }?.removePrefix("live:")
    val removedIndex = if (railFocused && focusedChannelId != null && focusedChannelId !in channelIds) {
        order.indexOf(focusedChannelId)
    } else -1
    val requesterCache = remember { mutableMapOf<String, FocusRequester>() }
    val focusKeys = entries.map { it.key } + channelIds.map { "live:$it" } + "settings"
    val requesters = remember(focusKeys) {
        requesterCache.keys.retainAll(focusKeys.toSet())
        focusKeys.associateWith { requesterCache.getOrPut(it) { FocusRequester() } }
    }
    val currentRequesters by rememberUpdatedState(requesters)
    LaunchedEffect(needsInitialFocus, selected) {
        if (needsInitialFocus) {
            // Let the mounted content claim its first button/card. During a slow load
            // there is no body target to receive the first remote key.
            withFrameNanos { }
            (currentRequesters[selected] ?: currentRequesters.getValue("home")).requestFocus()
        }
    }
    fun focusChannel(id: String) {
        currentRequesters["live:$id"]?.requestFocus()
    }
    SideEffect {
        order = channelIds
        // The removed node relinquishes focus during apply. Restore it to the same slot
        // before a new frame can collapse the rail or hand input to the catalog.
        if (removedIndex >= 0) {
            if (channels.isEmpty()) requesters.getValue("settings").requestFocus()
            else focusChannel(channelIds[removedIndex.coerceAtMost(channelIds.lastIndex)])
        }
    }
    Column(Modifier.clipToBounds().layout { measurable, constraints ->
        // Clip the fixed-size rows during expansion. Each row, label and avatar is
        // measured once at the final width rather than at every animation tick.
        val pixels = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
        val full = (if (labelsVisible) openWidth else compactRailWidth).roundToPx()
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val panel = measurable.measure(constraints.copy(minWidth = full, maxWidth = full))
        layout(pixels, panel.height) { panel.placeRelative(0, 0) }
    }.fillMaxHeight()
        .background(if (expanded) Color(0xFF131517) else Color(0xFF101113))
        .onFocusChanged {
            railFocused = it.hasFocus
            onFocusOwnership(it.hasFocus)
            if (!it.hasFocus) onChannelFocusChanged(null)
        }
        .onPreviewKeyEvent {
            if (it.nativeKeyEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                it.nativeKeyEvent.keyCode in listOf(AndroidKeyEvent.KEYCODE_DPAD_UP,
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT)) onFocusOwnership(true)
            false
        }
        .focusProperties {
            onEnter = {
                when (requestedFocusDirection) {
                    FocusDirection.Left -> {
                        val target = requesters[selected] ?: requesters.getValue("home")
                        if (!target.requestFocus()) cancelFocusChange()
                    }
                    FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()
                }
            }
        }
        .focusGroup().padding(start = 13.dp, end = 13.dp, top = 24.dp, bottom = 23.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        entries.forEachIndexed { index, entry ->
            RailRow(entry.label, entry.key == selected, labelsVisible, labelModifier = labelModifier,
                modifier = Modifier.focusRequester(requesters.getValue(entry.key)),
                onFocused = { focusedKey = entry.key; onChannelFocusChanged(null) },
                onSelect = { onSelect(entry.key) },
                onRight = onReturnToSelected?.takeIf { entry.key == selected },
                onDirection = { direction ->
                    when {
                        direction == AndroidKeyEvent.KEYCODE_DPAD_UP && index == 0 -> true
                        direction == AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                            requesters.getValue(entries[index - 1].key).requestFocus(); true
                        }
                        direction == AndroidKeyEvent.KEYCODE_DPAD_DOWN && index < entries.lastIndex -> {
                            requesters.getValue(entries[index + 1].key).requestFocus(); true
                        }
                        direction == AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (channels.isNotEmpty()) focusChannel(channelIds.first()) else requesters.getValue("settings").requestFocus()
                            true
                        }
                        else -> false
                    }
                }) { ink -> RailIcon(entry.key, ink) }
        }
        if (channels.isNotEmpty()) {
            Box(Modifier.padding(start = 6.dp, top = 7.dp, bottom = 6.dp).size(28.dp, 1.dp).background(railPanel))
            Column(modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                channels.forEachIndexed { index, channel ->
                    androidx.compose.runtime.key(channel.id) {
                    RailRow(channel.name, selected == "live:${channel.id}", labelsVisible, labelModifier = labelModifier,
                        modifier = Modifier.focusRequester(requesters.getValue("live:${channel.id}")),
                        description = "${channel.name}, в эфире, ${viewerLabel(channel.viewers)}",
                        detail = when {
                            channel.viewers <= 0 -> "В эфире"
                            channel.viewers < 1_000 -> viewerLabel(channel.viewers)
                            else -> "${homeViewerCount(channel.viewers)} зрителей"
                        },
                        onFocused = { focusedKey = "live:${channel.id}"; onChannelFocusChanged(channel.id) },
                        onPreview = { onChannelPreview(channel) },
                        onSelect = { onChannelSelect(channel) },
                        onLongSelect = { onChannelDetails(channel) },
                        onDirection = { direction ->
                            when {
                                direction == AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                                    if (index == 0) requesters.getValue("streams").requestFocus()
                                    else focusChannel(channelIds[index - 1])
                                    true
                                }
                                direction == AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (index == channels.lastIndex) requesters.getValue("settings").requestFocus()
                                    else focusChannel(channelIds[index + 1])
                                    true
                                }
                                else -> false
                            }
                        }) { _ -> RailChannelAvatar(channel, channel.id in following.favoriteIds) }
                    }
                }
            }
        } else Spacer(Modifier.weight(1f))
        RailRow("Настройки", selected == "settings", labelsVisible, labelModifier = labelModifier,
            modifier = Modifier.focusRequester(requesters.getValue("settings")),
            onFocused = { focusedKey = "settings"; onChannelFocusChanged(null) },
            onSelect = { onSelect("settings") },
            onDirection = { direction -> when (direction) {
                AndroidKeyEvent.KEYCODE_DPAD_DOWN -> true
                AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                    if (channels.isNotEmpty()) focusChannel(channelIds.last()) else requesters.getValue("streams").requestFocus()
                    true
                }
                else -> false
            } }) { ink ->
                Box(contentAlignment = Alignment.Center) {
                    RailIcon("settings", ink)
                    if (LocalReleaseMonitor.current?.available != null) {
                        Box(Modifier.align(Alignment.TopEnd).offset(5.dp, (-4).dp).size(11.dp)
                            .background(TvColors.Link, CircleShape).border(1.5.dp, TvColors.Background, CircleShape)
                            .semantics { contentDescription = "Доступно обновление" })
                    }
                }
            }
    }
    }
}

@Composable
private fun RailRow(label: String, active: Boolean, labelsVisible: Boolean, modifier: Modifier, labelModifier: Modifier,
    description: String = label, detail: String? = null, onFocused: () -> Unit,
    onPreview: (() -> Unit)? = null, onSelect: () -> Unit, onLongSelect: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onDirection: (Int) -> Boolean, icon: @Composable (Color) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var longActivated by remember { mutableStateOf(false) }
    var pressedKey by remember { mutableIntStateOf(AndroidKeyEvent.KEYCODE_UNKNOWN) }
    // Only live rows are allowed to schedule previews. Leaving a row cancels the job.
    if (onPreview != null && focused) {
        val preview by rememberUpdatedState(onPreview)
        LaunchedEffect(Unit) { delay(150); preview() }
    }
    val ink = when { focused -> Color(0xFF0B0C0E); active -> railWhite; else -> Color(0xFFB7BBC1) }
    Row(modifier.fillMaxWidth().height(41.dp)
        .focusProperties { left = FocusRequester.Cancel }
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) onFocused() else {
                longActivated = false
                pressedKey = AndroidKeyEvent.KEYCODE_UNKNOWN
            }
        }
        .onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            when (key.keyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (key.action == AndroidKeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                        pressedKey = key.keyCode
                        longActivated = false
                    }
                    // A stream may end while OK is held. Do not select its replacement on release.
                    if (pressedKey != key.keyCode) return@onPreviewKeyEvent true
                    val held = key.isLongPress || key.eventTime - key.downTime >= ViewConfiguration.getLongPressTimeout()
                    // Android's injected/platform long press may flag the repeated DOWN while
                    // the subsequent UP does not retain that flag or the same duration.
                    if (key.action == AndroidKeyEvent.ACTION_DOWN && held && onLongSelect != null) longActivated = true
                    if (key.action == AndroidKeyEvent.ACTION_UP) {
                        val details = key.keyCode != AndroidKeyEvent.KEYCODE_DPAD_RIGHT && (longActivated || held)
                        pressedKey = AndroidKeyEvent.KEYCODE_UNKNOWN
                        longActivated = false
                        if (!key.isCanceled) {
                            when {
                                key.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT && onRight != null -> onRight()
                                onLongSelect != null && details -> onLongSelect()
                                else -> onSelect()
                            }
                        }
                    }
                    true
                }
                else -> key.action == AndroidKeyEvent.ACTION_DOWN && onDirection(key.keyCode)
            }
        }
        .semantics(mergeDescendants = true) {
            role = Role.Button; selected = active; contentDescription = description
            onClick { onSelect(); true }
            if (onLongSelect != null) onLongClick("Открыть канал") { onLongSelect(); true }
        }
        .focusable()
        .background(when { focused -> railWhite; active -> railPanel; else -> Color.Transparent }, railShape),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(41.dp), contentAlignment = Alignment.Center) { icon(ink) }
        if (labelsVisible) Column(Modifier.weight(1f).then(labelModifier)) {
            Text(label, color = ink, fontSize = if (detail == null) 16.sp else 15.sp,
                lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (focused || detail != null) FontWeight.Bold else FontWeight.Normal)
            if (detail != null) Text(detail, color = if (focused) Color(0xFF464652) else TvColors.Muted,
                fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Lay out the final line once and reveal it at the moving edge. Rewrapping or
// recomputing the ellipsis at every intermediate width makes labels flicker.
private fun Modifier.revealedTextWidth(width: Dp) =
    clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).width(width)

@Composable
private fun RailChannelAvatar(channel: Channel, favorite: Boolean) {
    Box(Modifier.size(30.dp)) {
        ChannelAvatar(channel, Modifier.fillMaxSize())
        if (favorite) Box(Modifier.align(Alignment.TopStart).size(12.dp).background(TvColors.Surface, CircleShape),
            contentAlignment = Alignment.Center) {
            HomeGlyph(HomeIcon.Heart, TvColors.Link, 9.dp, filled = true)
        }
        Box(Modifier.align(Alignment.BottomEnd).size(9.dp).background(TvColors.Live, CircleShape)
            .border(1.5.dp, TvColors.Surface, CircleShape))
    }
}

/** Simple, consistent 24-unit outlined symbols; no extra icon font or remote assets. */
@Composable
private fun RailIcon(kind: String, color: Color) {
    Canvas(Modifier.size(23.dp)) {
        val unit = size.width / 24f
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        val stroke = Stroke(1.8f * unit, cap = StrokeCap.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, point(x1, y1), point(x2, y2), strokeWidth = 1.8f * unit, cap = StrokeCap.Round)
        when (kind) {
            "home" -> {
                line(2f,11f,12f,2.5f);line(12f,2.5f,22f,11f)
                line(5f,9f,5f,21f);line(19f,9f,19f,21f)
                line(5f,21f,10f,21f);line(14f,21f,19f,21f)
                line(10f,21f,10f,14f);line(14f,21f,14f,14f);line(10f,14f,14f,14f)
            }
            "recordings" -> {
                drawRoundRect(color, point(3f, 5f), Size(18 * unit, 14 * unit), CornerRadius(2 * unit), style = stroke)
                drawPath(Path().apply { moveTo(10 * unit, 8 * unit); lineTo(16 * unit, 12 * unit); lineTo(10 * unit, 16 * unit); close() }, color, style = stroke)
            }
            "streams" -> {
                drawCircle(color, 9 * unit, center, style = stroke)
                drawPath(Path().apply {
                    moveTo(16 * unit, 8 * unit); lineTo(13.5f * unit, 13.5f * unit)
                    lineTo(8 * unit, 16 * unit); lineTo(10.5f * unit, 10.5f * unit); close()
                }, color, style = stroke)
            }
            "search" -> {
                drawCircle(color, 7 * unit, point(10f, 10f), style = stroke)
                line(15f, 15f, 21f, 21f)
            }
            "categories" -> {
                listOf(3f to 3f, 14f to 3f, 3f to 14f, 14f to 14f).forEach { (x, y) ->
                    drawRoundRect(color, point(x, y), Size(7 * unit, 7 * unit), CornerRadius(unit), style = stroke)
                }
            }
            "following" -> {
                val heart = Path().apply {
                    moveTo(12 * unit, 21 * unit)
                    cubicTo(9 * unit, 18 * unit, 2 * unit, 13 * unit, 2 * unit, 8 * unit)
                    cubicTo(2 * unit, 2 * unit, 9 * unit, 1 * unit, 12 * unit, 7 * unit)
                    cubicTo(15 * unit, 1 * unit, 22 * unit, 2 * unit, 22 * unit, 8 * unit)
                    cubicTo(22 * unit, 13 * unit, 15 * unit, 18 * unit, 12 * unit, 21 * unit)
                }
                drawPath(heart, color, style = stroke)
            }
            "account" -> {
                drawCircle(color, 4 * unit, point(12f, 7f), style = stroke)
                val shoulders = Path().apply {
                    moveTo(4 * unit, 21 * unit)
                    cubicTo(4 * unit, 11 * unit, 20 * unit, 11 * unit, 20 * unit, 21 * unit)
                }
                drawPath(shoulders, color, style = stroke)
            }
            "settings" -> {
                drawCircle(color, 6.5f * unit, center, style = stroke)
                drawCircle(color, 2.5f * unit, center, style = stroke)
                repeat(8) { index ->
                    val angle = index * Math.PI / 4
                    line(12 + cos(angle).toFloat() * 6.5f, 12 + sin(angle).toFloat() * 6.5f,
                        12 + cos(angle).toFloat() * 9f, 12 + sin(angle).toFloat() * 9f)
                }
            }
            "about" -> {
                drawCircle(color, 9 * unit, center, style = stroke)
                drawCircle(color, unit, point(12f, 7f))
                line(12f, 11f, 12f, 17f)
            }
        }
    }
}
