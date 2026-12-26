package com.oprawa.twitchhome.ui

import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.oprawa.twitchhome.data.Category
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.LiveSource
import com.oprawa.twitchhome.data.Video
import com.oprawa.twitchhome.settings.AppSettings
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private data class ShelfItem(
    val key: String, val title: String, val image: String, val subtitle: String = "",
    val channel: Channel? = null, val badge: String = "", val avatar: String = "",
    val progress: Float = 0f, val details: (() -> Unit)? = null, val open: () -> Unit,
)

private data class Shelf(
    val key: String, val title: String, val columns: Int, val items: List<ShelfItem>, val more: () -> Unit,
)

// The TV uses explicit row anchors. Generic caret scrolling would drag the masthead
// out of view when moving horizontally between the hero controls.
private object HomeScrollSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

// Keep every focus target attached. Only the first shelf fits below the hero, so
// prefetch the next row on D-pad focus and cover arbitrary offsets on manual scroll.
internal fun needsHomeArtwork(index: Int, focusedRow: Int, visible: Boolean): Boolean =
    visible || index <= focusedRow + 1

/** Only the visible cards are composed, full lists belong to the separate catalog routes. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    channels: List<Channel>, categories: List<Category>, videos: List<Video>, following: List<Channel>,
    historyKeys: Set<String>, playbackPositions: Map<String, Long>,
    selectedKey: () -> String?, revision: Long, allowFocusRestore: Boolean,
    clockEnabled: Boolean, clockSettings: AppSettings,
    motion: Boolean, previewEnabled: Boolean, previewSoundEnabled: Boolean,
    resolvePreview: (suspend (Channel) -> LiveSource)?, onFocused: (String) -> Unit,
    onChannel: (Channel) -> Unit, onDetails: (Channel) -> Unit,
    onCategory: (Category) -> Unit, onVideo: (Video) -> Unit,
    onBrowse: () -> Unit, onCategories: () -> Unit, onRecords: () -> Unit, onFollowing: (() -> Unit)?,
    onContinue: () -> Unit, saved: List<Video>, onLater: () -> Unit,
    onVideoOptions: ((Video) -> Unit)?, favoriteIds: Set<String>, onFavorite: ((Channel) -> Unit)?,
) {
    val live = remember(channels) { channels.filter { it.live }.distinctBy { it.id } }
    val heroes = remember(live) { live.take(5) }
    var selectedHero by rememberSaveable { mutableStateOf(heroes.first().id) }
    val slide = heroes.indexOfFirst { it.id == selectedHero }.coerceAtLeast(0)
    val feature = heroes[slide]
    val largeText = LocalDensity.current.fontScale > 1.15f
    val slots = if (largeText) 3 else 4
    val posters = if (largeText) 5 else 6
    val scroll = rememberScrollState()
    val onOpen by rememberUpdatedState(onChannel)
    val onChannelInfo by rememberUpdatedState(onDetails)
    val onOpenCategory by rememberUpdatedState(onCategory)
    val onOpenVideo by rememberUpdatedState(onVideo)
    val options by rememberUpdatedState(onVideoOptions)
    val liveItems = remember(live, feature.id, slots) {
        live.filterNot { it.id == feature.id }.take(slots).map { stream ->
            ShelfItem("channel:${stream.id}", homeStreamTitle(stream), stream.imageUrl,
                listOf(stream.name, stream.category).filter(String::isNotBlank).joinToString(" · "),
                stream, homeViewerCount(stream.viewers), stream.avatarUrl,
                details = { onChannelInfo(stream) }) { onOpen(stream) }
        }
    }
    val games = remember(categories, posters) {
        categories.distinctBy { it.id }.take(posters).map { game ->
            ShelfItem("category:${game.id}", game.name, game.imageUrl) { onOpenCategory(game) }
        }
    }
    val (continueCards, records, bookmarks) = remember(videos, following, channels, slots, playbackPositions, historyKeys, saved, onVideoOptions != null) {
        val owners = (channels + following).associateBy { it.login.lowercase(Locale.ROOT) }
        val (started, fresh) = videos.distinctBy { it.id }.partition { it.id in historyKeys || "video:${it.id}" in historyKeys || "vod:${it.id}" in historyKeys }
        fun cards(input: List<Video>, prefix: String = "video:") = input.take(slots).map { record ->
            val owner = owners[record.channelLogin.lowercase(Locale.ROOT)]
            val positionMs = playbackPositions[record.id] ?: 0L
            ShelfItem(prefix + record.id, record.title.ifBlank { record.channelLogin }, record.imageUrl,
                owner?.name ?: record.channelLogin,
                badge = formatDuration(knownLength(positionMs, record.durationSeconds), Locale.getDefault())
                    .ifBlank { if (positionMs > 0) "С ${formatDuration(positionMs / 1000, Locale.ROOT)}" else "" },
                avatar = owner?.avatarUrl.orEmpty(),
                progress = recordingProgress(positionMs, record.durationSeconds),
                details = if (options != null) ({ options?.invoke(record); Unit })
                    else owner?.let { { onChannelInfo(it) } }) { onOpenVideo(record) }
        }
        Triple(cards(started), cards(fresh), cards(saved, "later:"))
    }
    val shelves = remember(slots, posters, liveItems, games, continueCards, bookmarks, records,
        onBrowse, onCategories, onContinue, onLater, onRecords) { listOf(
        Shelf("streams", "Сейчас в эфире", slots, liveItems, onBrowse),
        Shelf("games", "Популярные категории", posters, games, onCategories),
        Shelf("continue", "Продолжить просмотр", slots, continueCards, onContinue),
        Shelf("later", "Смотреть позже", slots, bookmarks, onLater),
        Shelf("vod", "Записи", slots, records, onRecords),
    ).filter { it.items.isNotEmpty() } }

    // Explicit destinations avoid accidental jumps into the floating "Все" actions above each row.
    val rows = remember(onFollowing != null, heroes.size, shelves) {
        val buttons = buildList {
            add("play"); add("details")
            if (onFollowing != null) add("following")
            if (heroes.size > 1) { add("prev"); add("next") }
        }
        listOf(buttons) + shelves.map { row -> row.items.map { it.key } + "all:${row.key}" }
    }
    val keys = remember(rows) { rows.flatten() }
    val cache = remember { mutableMapOf<String, FocusRequester>() }
    val targets = remember(keys) {
        cache.keys.retainAll(keys.toSet())
        keys.associateWith { cache.getOrPut(it) { FocusRequester() } }
    }
    val latestTargets by rememberUpdatedState(targets)
    val selected by rememberUpdatedState(selectedKey)
    val focusState = remember { mutableStateOf<String?>(null) }
    var focused by focusState
    // The feature feed and the archive refresh independently. Save a stable shelf
    // and column across the player, even if the original item disappears.
    var lastShelf by rememberSaveable { mutableStateOf("") }
    var lastColumn by rememberSaveable { mutableIntStateOf(0) }
    // Removing the focused node can synchronously assign focus to the first
    // visible stream. Capture the old location before Compose detaches it.
    val displaced = remember(rows, allowFocusRestore, revision) {
        focused?.takeIf { allowFocusRestore && it !in targets }?.let {
            Triple(it, lastShelf, lastColumn)
        }
    }
    val scrollAnchors = remember { mutableMapOf<String, Int>() }
    val focusedRow by remember(rows) {
        derivedStateOf { (rows.indexOfFirst { focused in it } - 1).coerceAtLeast(-1) }
    }
    val activeRow = shelves.getOrNull(focusedRow)?.key
    val hasFocus by remember { derivedStateOf { focused != null } }
    val current by remember(liveItems, previewEnabled) {
        derivedStateOf { if (previewEnabled) liveItems.firstOrNull { it.key == focused }?.channel else null }
    }
    val preview = rememberCatalogVideoPreview(current, previewEnabled && allowFocusRestore,
        scroll.isScrollInProgress, resolvePreview, previewSoundEnabled)
    LaunchedEffect(allowFocusRestore, revision, rows) {
        if (!allowFocusRestore) return@LaunchedEffect
        val target = displaced?.first ?: selected() ?: "play"
        val shelf = rows.firstOrNull { it.last() == (displaced?.second ?: lastShelf) }
        // Wait only for a missing row. A replacement within the row is immediate.
        if (displaced == null && target !in latestTargets && shelf == null && (target.startsWith("category:") ||
                target.startsWith("video:") || target.startsWith("later:"))) {
            delay(600)
        }
        withFrameNanos { }
        if (displaced != null || focused == null || focused !in latestTargets) {
            val recording = target.startsWith("later:") || target.startsWith("video:") ||
                target == "all:continue" || target == "all:later"
            val line = shelf ?: if (recording) rows.firstOrNull { it.last() == "all:vod" } else null
            // The final element is the «Все» action, not a card.
            val neighbor = line?.let { it[(displaced?.third ?: lastColumn).coerceIn(0, it.lastIndex - 1)] }
            val request = latestTargets[target] ?: latestTargets[neighbor] ?: latestTargets.getValue("play")
            if (!request.requestFocus()) latestTargets.getValue("play").requestFocus()
        }
    }
    LaunchedEffect(activeRow, hasFocus, rows) {
        if (!hasFocus) return@LaunchedEffect
        val destination = when (activeRow) {
            null, "streams" -> 0
            else -> scrollAnchors[activeRow] ?: run {
                withFrameNanos { }
                scrollAnchors[activeRow] ?: return@LaunchedEffect
            }
        }
        if (scroll.value != destination.coerceAtMost(scroll.maxValue)) scroll.scrollTo(destination)
    }
    val directions = remember(rows, targets) { HomeDirections(rows, targets) }
    val reportFocus by rememberUpdatedState(onFocused)
    val actions = remember(directions) {
        HomeActions(focusState, directions) { key, gained ->
            if (gained) {
                focused = key
                val line = rows.firstOrNull { key in it && it.last().startsWith("all:") }
                lastShelf = line?.last().orEmpty()
                lastColumn = line?.indexOf(key) ?: 0
                reportFocus(key)
            } else if (focused == key) focused = null
        }
    }
    // The catalog root already paints this exact solid colour. Avoid filling
    // the whole 4K page again during every focus and panel transition.
    val page = Modifier.fillMaxSize()
    BoxWithConstraints(if (com.oprawa.twitchhome.LocalUhdCatalog.current) page
        else page.background(TvColors.Background)) {
        val edge = maxHeight * .0556f
        val edgePx = with(LocalDensity.current) { edge.roundToPx() }
        val heroHeight = maxHeight * (if (largeText) .495f else .5815f)
        val firstShelfHeight = maxHeight - heroHeight
        CompositionLocalProvider(LocalBringIntoViewSpec provides HomeScrollSpec) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).focusProperties {
            onEnter = {
                if (requestedFocusDirection == FocusDirection.Right) {
                    (targets[selected()] ?: targets.getValue("play")).requestFocus()
                }
            }
        }.focusGroup()) {
            HomeHero(feature, slide, heroes.size, feature.id in favoriteIds, clockEnabled, clockSettings,
                heroHeight, edge, actions, { onOpen(feature) }, { onChannelInfo(feature) }, onFollowing,
                onFavorite?.let { toggle -> { toggle(feature) } }) { delta ->
                selectedHero = heroes[(slide + delta + heroes.size) % heroes.size].id
            }
            shelves.forEachIndexed { index, shelf ->
                key(shelf.key) {
                    var requested by remember { mutableStateOf(false) }
                    // A non-zero scroll offset does not mean every lower shelf is visible.
                    // Also cover touch/wheel scrolling without a focused card.
                    var top by remember { mutableIntStateOf(Int.MAX_VALUE) }
                    val visible by remember(scroll) {
                        derivedStateOf { scroll.value > 0 && top < scroll.value + scroll.viewportSize }
                    }
                    val artwork = requested || needsHomeArtwork(index, focusedRow, visible)
                    // Retain already requested artwork on Back and when the rail takes focus.
                    if (artwork && !requested) SideEffect { requested = true }
                    if (index > 0) Spacer(Modifier.height(24.dp))
                    // The initial viewport ends after the first row even if the expanding rail narrows its cards.
                    Column(Modifier.fillMaxWidth().slideWithMenu(fade = true)
                        .heightIn(min = if (index == 0) firstShelfHeight else 0.dp).onPlaced {
                        val y = it.positionInParent().y.roundToInt()
                        top = y
                        scrollAnchors[shelf.key] = (y - edgePx).coerceAtLeast(0)
                    }.padding(horizontal = edge)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(shelf.title, Modifier.weight(1f), color = TvColors.Text, fontSize = 22.sp,
                                lineHeight = 29.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!largeText && shelf.key in listOf("continue", "later", "vod") && activeRow == shelf.key && options != null) {
                                Text("Удерживайте OK для действий", color=TvColors.Muted, fontSize=12.sp, maxLines=1)
                                Spacer(Modifier.width(20.dp))
                            }
                            HomeAction(actions, "all:${shelf.key}", "Все · ${shelf.title}", "Все", HomeIcon.Next,
                                short = true, onClick = shelf.more)
                        }
                        Spacer(Modifier.height(13.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                            shelf.items.forEach { item ->
                                key(item.key) {
                                    HomeCard(item, Modifier.weight(1f), actions, shelf.key == "games",
                                        preview?.takeIf { it.channelId == item.channel?.id }, motion, artwork)
                                }
                            }
                            repeat(shelf.columns - shelf.items.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(edge))
        }
        }
    }
}

internal class HomeDirections(
    private val rows: List<List<String>>,
    private val targets: Map<String, FocusRequester>,
) {
    fun focus(id: String): FocusRequester = targets.getValue(id)
    fun move(id: String, code: Int): Boolean {
        val row = rows.indexOfFirst { id in it }
        if (row < 0) return false
        val col = rows[row].indexOf(id)
        val next = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (col == 0) return false else rows[row][col - 1]
            KeyEvent.KEYCODE_DPAD_RIGHT -> rows[row].getOrNull(col + 1)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val target = row + if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                val line = rows.getOrNull(target) ?: return true
                when {
                    target == 0 -> "play"
                    id.startsWith("all:") -> line.last()
                    row == 0 -> if (id == "next" || id == "prev") line[line.lastIndex - 1] else line.first()
                    else -> line[(col * (line.size - 1).toFloat() / (rows[row].size - 1))
                        .roundToInt().coerceAtMost(line.lastIndex - 1)]
                }
            }
            else -> return false
        }
        if (next != null) targets[next]?.requestFocus()
        return true
    }
}

internal class HomeActions(
    private val selected: State<String?>,
    val directions: HomeDirections,
    val onFocus: (String, Boolean) -> Unit,
) {
    // Each button observes its own flag, not every selection elsewhere in the tree.
    @Composable
    fun isFocused(id: String): Boolean =
        remember(selected, id) { derivedStateOf { selected.value == id } }.value
}

@Composable
internal fun Modifier.homeTarget(
    actions: HomeActions, id: String, label: String, details: (() -> Unit)? = null, open: () -> Unit,
): Modifier {
    var held by remember(id) { mutableStateOf(false) }
    val click by rememberUpdatedState(open)
    val info by rememberUpdatedState(details)
    return focusRequester(actions.directions.focus(id))
        .onFocusChanged {
            if (!it.isFocused) held = false
            actions.onFocus(id, it.isFocused)
        }
        .onPreviewKeyEvent { event ->
            val k = event.nativeKeyEvent
            when (k.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0) held = false
                    if (k.isLongPress || k.eventTime - k.downTime >= ViewConfiguration.getLongPressTimeout()) held = true
                    if (k.action == KeyEvent.ACTION_UP && !k.isCanceled) {
                        if (held) (info ?: click).invoke() else click()
                        held = false
                    }
                    true
                }
                else -> k.action == KeyEvent.ACTION_DOWN && actions.directions.move(id, k.keyCode)
            }
        }
        .pointerInput(id) {
            detectTapGestures(onLongPress = { (info ?: click).invoke() }, onTap = { click() })
        }
        .semantics {
            role = Role.Button
            contentDescription = label
            onClick { click(); true }
            if (details != null) onLongClick(when {
                id == "following" -> "Добавить или убрать канал из избранного"
                id.startsWith("video:") || id.startsWith("later:") -> "Действия с записью"
                else -> "Открыть канал"
            }) { info?.invoke(); true }
        }
        .focusable()
}

internal fun homeViewerCount(viewers: Int): String = when {
    viewers <= 0 -> "Эфир"
    viewers < 1_000 -> viewers.toString()
    else -> "%.1f".format(Locale.forLanguageTag("ru-RU"), viewers / 1_000f).removeSuffix(",0") + " тыс."
}

@Composable
private fun HomeCard(
    item: ShelfItem, modifier: Modifier, actions: HomeActions, poster: Boolean,
    preview: CatalogPreview?, motion: Boolean, artwork: Boolean,
) {
    val avatar = if (artwork) item.avatar else ""
    val description = listOf(item.title, item.subtitle, item.badge).filter { it.isNotBlank() }.joinToString(", ")
    Column(modifier.homeTarget(actions, item.key, description, item.details, item.open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (poster) .75f else 16f / 9f)) {
            Box(Modifier.matchParentSize().clip(RoundedCornerShape(10.dp)).background(TvColors.Surface)) {
                var loaded by remember(item.image) { mutableStateOf(false) }
                if (artwork && !loaded) ChannelBackdrop(item.subtitle.ifBlank { item.title }, avatar)
                if (artwork && item.image.isNotBlank()) AsyncImage(item.image, null, Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop, onSuccess = { loaded = true }, onError = { loaded = false })
                if (preview != null) CatalogVideoPreview(preview, Modifier.fillMaxSize(), motion)
                if (item.progress > 0f) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp)
                        .background(Color(0xA0000000))) {
                        Box(Modifier.fillMaxWidth(item.progress).fillMaxHeight().background(TvColors.Accent))
                    }
                }
                if (item.badge.isNotBlank()) {
                    Row(Modifier.align(if (item.channel != null) Alignment.BottomStart else Alignment.BottomEnd)
                        .padding(7.dp).background(Color(0xE808080C), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (item.channel != null) Box(Modifier.size(7.dp).background(Color(0xFFFF3449), CircleShape))
                        Text(item.badge, color = TvColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            HomeCardFocus(actions, item.key)
        }
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.channel != null || item.avatar.isNotBlank()) {
                HomeAvatar(item.channel?.name ?: item.subtitle, avatar, Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(item.title, color = TvColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = TvColors.Muted, fontSize = 12.sp,
                    lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun BoxScope.HomeCardFocus(actions: HomeActions, id: String) {
    if (actions.isFocused(id)) Box(Modifier.matchParentSize().border(3.dp, TvColors.Focus, RoundedCornerShape(10.dp)))
}

@Composable
internal fun ChannelBackdrop(name: String, avatar: String) {
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(Color(0xFF3B2858), Color(0xFF17151F)))), contentAlignment = Alignment.Center) {
        if (avatar.isNotBlank()) HomeAvatar(name, avatar, Modifier.size(52.dp))
        else Text(name, color=TvColors.Text, fontSize=15.sp,
            modifier=Modifier.padding(12.dp), maxLines=2, overflow=TextOverflow.Ellipsis)
    }
}
