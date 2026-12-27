package com.oprawa.twitchhome.ui

import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick as semanticLongClick
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.tv.material3.Text
import com.oprawa.twitchhome.data.VodPlaybackSpeed
import com.oprawa.twitchhome.data.VodStoryboard
import com.oprawa.twitchhome.playback.LiveWait
import com.oprawa.twitchhome.playback.PlaybackSession
import com.oprawa.twitchhome.playback.PlaybackState
import com.oprawa.twitchhome.playback.PlaybackStatus
import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.ChatMode
import com.oprawa.twitchhome.settings.ChatPosition
import com.oprawa.twitchhome.settings.ClockPlacement
import kotlinx.coroutines.delay
import java.util.Locale

private val PlayerBackground get() = TvColors.Background
private val PlayerPanel get() = TvColors.Surface
private val PlayerFocus get() = TvColors.Focus
private val PlayerText get() = TvColors.Text
private val PlayerMuted get() = TvColors.Muted
private val PlayerHeading = TextStyle(shadow = Shadow(Color(0xA0000000), Offset(0f, 2f), 9f))

private enum class HudControl { Rewind, PlayPause, Forward, Speed, Quality, Chat, Theater, Clock, Channel, Sound, Options }

/** Owns UI layers only; the caller owns and releases [session]. */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    session: PlaybackSession,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    channelName: String = subtitle,
    avatarUrl: String = "",
    category: String = "",
    viewers: Int? = null,
    chatContent: (@Composable (AppSettings) -> Unit)? = null,
    settings: AppSettings = AppSettings(),
    onSettingsChange: (AppSettings) -> Unit = {},
    onChatPreview: (Boolean?) -> Unit = {},
    onRetry: () -> Unit = { session.retry() },
    onControlsVisibleChanged: (Boolean) -> Unit = {},
    isVod: Boolean = false,
    onSpeedChange: (Float) -> Unit = {},
    loadStoryboard: (suspend () -> VodStoryboard?)? = null,
    posterUrl: String = "",
    onOpenChannel: (() -> Unit)? = null,
) {
    // Clock, chat and the live HUD have independent clocks. A sliding live window
    // has no progress bar to update and must not invalidate the entire player twice a second.
    val playback = session.state.collectAsStateWithLifecycle()
    val state by remember(session, playback) {
        derivedStateOf(structuralEqualityPolicy()) {
            val current = playback.value
            if (current.isLive) current.copy(positionMs = 0, durationMs = 0, bufferedPositionMs = 0,
                droppedFrames = 0, playbackSpeed = 1f) else current
        }
    }
    val liveEnded = state.isLive && state.status == PlaybackStatus.Ended
    val showResult = state.status == PlaybackStatus.Error || liveEnded
    val host = androidx.compose.ui.platform.LocalView.current
    val stayAwake = state.playWhenReady && (state.status == PlaybackStatus.Ready || state.status == PlaybackStatus.Buffering)
    DisposableEffect(host, stayAwake) {
        val previous = host.keepScreenOn
        if (stayAwake) host.keepScreenOn = true
        onDispose { host.keepScreenOn = previous }
    }
    var hudVisible by remember(session) { mutableStateOf(true) }
    var speedOpen by remember(session) { mutableStateOf(false) }
    var qualityOpen by remember(session) { mutableStateOf(false) }
    var chatSettingsOpen by remember(session) { mutableStateOf(false) }
    var draftSettings by remember(session) { mutableStateOf(settings) }
    var profileOrigin by remember { mutableStateOf("chat") }
    var interaction by remember { mutableLongStateOf(0) }
    var swallowedKey by remember { mutableStateOf<Int?>(null) }
    var returnFocus by remember { mutableStateOf<String?>(null) }
    val screenFocus = remember { FocusRequester() }
    val pauseFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val speedFocus = remember { FocusRequester() }
    val selectedSpeedFocus = remember { FocusRequester() }
    val autoFocus = remember { FocusRequester() }
    val timelineFocus = remember { FocusRequester() }
    val theaterFocus = remember { FocusRequester() }
    val storyboardLoader by rememberUpdatedState(loadStoryboard)
    var storyboard by remember(session, state.mediaId) { mutableStateOf<VodStoryboard?>(null) }
    LaunchedEffect(session, state.mediaId, loadStoryboard != null) {
        if (state.mediaId.isNotBlank()) storyboard = storyboardLoader?.invoke()
    }
    var seek by remember(session) { mutableStateOf(SeekDraft()) }
    var seekWasPlaying by remember { mutableStateOf(false) }
    var timelineEnabled by remember(session) { mutableStateOf(false) }
    var muted by remember(session) { mutableStateOf(session.player.volume == 0f) }
    var savedVolume by remember(session) { mutableFloatStateOf(session.player.volume.takeIf { it > 0f } ?: 1f) }
    var hudHeight by remember { mutableStateOf(200.dp) }
    var videoViewport by remember(session) { mutableStateOf(IntSize.Zero) }
    var clockHeight by remember { mutableStateOf(48.dp) }
    val presentation = rememberPresentationState(session.player, keepContentOnReset = false)
    val videoAspect = presentation.videoSizeDp?.let { it.width / it.height }
        ?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
    val density=LocalDensity.current
    var timelineFocused by remember { mutableStateOf(false) }
    var focusedControl by remember { mutableStateOf(HudControl.PlayPause) }
    val retryFocus = remember { FocusRequester() }
    val chatFocus = remember { FocusRequester() }
    val clockFocus = remember { FocusRequester() }
    val optionsFocus = remember { FocusRequester() }
    val draftFocus = remember { FocusRequester() }
    val editor = rememberSettingsEditorState()
    val effectiveSettings = if (chatSettingsOpen) draftSettings.let { preview ->
        when(editor.page) {
            SettingsEditorPage.OVERLAY -> preview.copy(chatMode=ChatMode.OVERLAY)
            SettingsEditorPage.THEATER -> preview.copy(chatMode=ChatMode.THEATER)
            else -> preview
        }
    } else settings
    LaunchedEffect(chatSettingsOpen, effectiveSettings.chatEnabled) {
        onChatPreview(if (chatSettingsOpen) effectiveSettings.chatEnabled else null)
    }
    DisposableEffect(Unit) { onDispose { onChatPreview(null) } }
    val panelOpen = qualityOpen || speedOpen || chatSettingsOpen
    val reportControls by rememberUpdatedState(onControlsVisibleChanged)
    LaunchedEffect(hudVisible, panelOpen, showResult) {
        reportControls(hudVisible || panelOpen || showResult)
    }
    LaunchedEffect(state.status, state.isLive) {
        if (state.status == PlaybackStatus.Ended && !state.isLive) hudVisible = true
    }
    DisposableEffect(session) { onDispose { reportControls(false) } }
    fun closeSpeed() { returnFocus = "speed"; speedOpen = false; hudVisible = true; interaction++ }
    fun closeQuality() { returnFocus = "quality"; qualityOpen = false; hudVisible = true; interaction++ }
    fun openProfile(page: SettingsEditorPage, origin: String) {
        draftSettings = settings
        editor.reset()
        editor.open(page)
        profileOrigin = origin
        qualityOpen = false
        chatSettingsOpen = true
        interaction++
    }
    fun closeProfile() {
        returnFocus = profileOrigin
        chatSettingsOpen = false
        hudVisible = true
        interaction++
    }

    fun moveSeek(direction: Int, heldMs: Long) {
        if (state.isLive || state.durationMs <= 0 || !session.player.isCurrentMediaItemSeekable) return
        if (!seek.active) {
            seekWasPlaying = state.showPauseAction
            seek = seek.begin(session.player.currentPosition, state.durationMs)
            session.pause()
        }
        seek = seek.move(direction, heldMs)
    }
    fun cancelSeek() {
        seek = seek.cancel()
        if (seekWasPlaying) session.resume()
        interaction++
    }
    fun handleBack() {
        when {
            seek.active -> cancelSeek()
            chatSettingsOpen -> closeProfile()
            qualityOpen -> closeQuality()
            speedOpen -> closeSpeed()
            hudVisible && !showResult -> { hudVisible = false; interaction++ }
            else -> onBack()
        }
    }
    BackHandler { handleBack() }

    val focusedWindow = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focusedWindow, showResult) {
        if (!focusedWindow || showResult) {
            swallowedKey = null
            if (seek.active) {
                seekWasPlaying = false
                seek = seek.cancel()
            }
        }
    }

    LaunchedEffect(qualityOpen) {
        if (qualityOpen && (state.canAutoSelectQuality || state.qualityOptions.isNotEmpty())) autoFocus.requestFocus()
    }
    LaunchedEffect(speedOpen) {
        if (speedOpen) selectedSpeedFocus.requestFocus()
    }
    LaunchedEffect(chatSettingsOpen) {
        if (chatSettingsOpen) draftFocus.requestFocus()
    }
    LaunchedEffect(hudVisible, panelOpen, showResult, liveEnded) {
        if (!hudVisible || panelOpen || showResult) timelineFocused = false
        // One focus owner for panel returns, including Quality opened from the error screen.
        androidx.compose.runtime.withFrameNanos { }
        val returning = if (!panelOpen) returnFocus else null
        when {
            panelOpen -> Unit
            returning == "quality" && !liveEnded && (!showResult || state.qualityOptions.isNotEmpty()) -> qualityFocus.requestFocus()
            showResult -> retryFocus.requestFocus()
            returning == "speed" -> speedFocus.requestFocus()
            returning == "chat" -> chatFocus.requestFocus()
            returning == "theater" -> theaterFocus.requestFocus()
            returning == "clock" -> clockFocus.requestFocus()
            returning == "options" -> optionsFocus.requestFocus()
            returning == "timeline" && ((state.isLive && state.canCatchUp) || (!state.isLive && timelineEnabled)) ->
                timelineFocus.requestFocus()
            hudVisible -> pauseFocus.requestFocus()
            else -> screenFocus.requestFocus()
        }
        if (!panelOpen) returnFocus = null
    }
    val canHideControls = state.isPlaying || (state.waitingForLive && state.playWhenReady)
    LaunchedEffect(hudVisible, interaction, panelOpen, canHideControls, timelineFocused, seek.active,
        settings.controlsSeconds, focusedWindow) {
        if (hudVisible && !panelOpen && canHideControls && !timelineFocused && !seek.active &&
            settings.controlsSeconds > 0 && focusedWindow) {
            delay(settings.controlsSeconds * 1_000L)
            hudVisible = false
        }
    }

    val theater = effectiveSettings.chatMode == ChatMode.THEATER
    val showChat = chatContent != null && effectiveSettings.chatEnabled && !qualityOpen && !speedOpen
    val showSideChat = showChat && theater
    val clockInChat = showChat && effectiveSettings.clockPlacement == ClockPlacement.CHAT
    val videoClockVisible = effectiveSettings.showClock && !clockInChat && !qualityOpen && !speedOpen
    val hudChromeVisible = hudVisible && !panelOpen && !showResult
    // The stream can catch up while the button is focused, or pause via a media key.
    // Return focus before detaching the badge so arrows and auto-hide keep working.
    LaunchedEffect(hudChromeVisible, timelineFocused, state.canCatchUp) {
        if (hudChromeVisible && timelineFocused && state.isLive && !state.canCatchUp) {
            pauseFocus.requestFocus()
        }
    }
    val videoInset = if (panelOpen) 24.dp else 0.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val playbackAreaWidth = maxWidth - if (panelOpen) 300.dp else 0.dp
    Row(Modifier.fillMaxSize().background(PlayerBackground)
        .focusRequester(screenFocus)
        // The fullscreen key target is needed only while controls are hidden.
        // Otherwise Android's initial focus can land here and strand D-pad navigation.
        .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            val code = native.keyCode
            val down = native.action == AndroidKeyEvent.ACTION_DOWN
            val arrow = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT || code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
            // A focus transfer can swallow the release from the old node. A new
            // press must never be treated as the tail of the previous gesture.
            if (down && native.repeatCount == 0) swallowedKey = null
            if (code == AndroidKeyEvent.KEYCODE_BACK && !chatSettingsOpen) {
                // Consume before Compose focus navigation can move child focus to this root.
                // DOWN (including repeats) does nothing; one uncancelled UP closes one layer.
                if (native.action == AndroidKeyEvent.ACTION_UP && !native.isCanceled) handleBack()
                true
            } else if (swallowedKey == code) {
                if (down && arrow && seek.active && native.repeatCount > 0) {
                    moveSeek(if (code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, native.eventTime - native.downTime)
                }
                if (native.action == AndroidKeyEvent.ACTION_UP) swallowedKey = null
                true
            } else if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT && (qualityOpen || speedOpen)) {
                if (down && native.repeatCount == 0) {
                    swallowedKey = code
                    if (qualityOpen) closeQuality() else closeSpeed()
                }
                true
            } else if (code == AndroidKeyEvent.KEYCODE_DPAD_DOWN && seek.active) {
                if (down && native.repeatCount == 0) {
                    swallowedKey = code
                    cancelSeek()
                    pauseFocus.requestFocus()
                }
                true
            } else if (!hudVisible && !panelOpen && !showResult && code in revealKeys) {
                if (down && native.repeatCount == 0) {
                    swallowedKey = code
                    if (arrow && !state.isLive && state.durationMs > 0 && session.player.isCurrentMediaItemSeekable) {
                        timelineEnabled = true
                        returnFocus = "timeline"
                        moveSeek(if (code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, 0)
                    } else if (state.isLive && state.canCatchUp && code == AndroidKeyEvent.KEYCODE_DPAD_UP) {
                        returnFocus = "timeline"
                    } else if (state.isLive && code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) {
                        returnFocus = "quality"
                    }
                    hudVisible = true
                    interaction++
                }
                true
            } else {
                if (native.action == AndroidKeyEvent.ACTION_DOWN) interaction++
                false
            }
        }.focusable(enabled = !hudVisible && !panelOpen && !showResult)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().background(if (panelOpen) PlayerBackground else Color.Black)) {
            // The ContentFrame stays at the same composition location when panels change size.
            Column(Modifier.fillMaxSize().padding(videoInset)) {
                Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { videoViewport = it },
                    contentAlignment = Alignment.Center) {
                    ContentFrame(player = session.player, modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit)
                    // The stream's poster may be minutes old. Once the decoder has
                    // produced video, leave the surface and its last frame in place.
                    if (state.firstFrameMs == null && (state.waitingForLive ||
                        (state.status == PlaybackStatus.Buffering && posterUrl.isNotBlank()))) {
                        PlaybackArtwork(posterUrl, Modifier.matchParentSize())
                    }
                    val wait = state.liveWait
                    if (wait != null && !showResult) {
                        // Keep this delay across HUD toggles and changes of wait reason.
                        // Nothing should flash for a gap we can cross immediately.
                        var visible by remember(session, state.mediaId) { mutableStateOf(false) }
                        LaunchedEffect(session, state.mediaId) { delay(500); visible = true }
                        if (!hudChromeVisible && (!state.playWhenReady || visible)) {
                            CornerLiveWait(effectiveSettings, wait,
                                playing = state.playWhenReady, overlayChat = showChat && !theater)
                        }
                    }
                }
                if (panelOpen) {
                    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp)) {
                        Text(title, color = PlayerText, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, color = PlayerMuted, fontSize = 13.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (chatSettingsOpen && effectiveSettings.chatMode != draftSettings.chatMode)
                            Text("Предпросмотр выключенного профиля", color=TvColors.Link, fontSize=12.sp)
                    }
                }
            }

            if (videoViewport != IntSize.Zero && (showChat && !theater || videoClockVisible)) {
                // The frame fits the video into its viewport, leaving letterbox space outside.
                val viewportWidth = with(density) { videoViewport.width.toDp() }
                    .coerceAtMost((maxWidth - videoInset * 2).coerceAtLeast(0.dp))
                val viewportHeight = with(density) { videoViewport.height.toDp() }
                    .coerceAtMost((maxHeight - videoInset * 2).coerceAtLeast(0.dp))
                val videoWidth = minOf(viewportWidth, viewportHeight * videoAspect)
                val videoHeight = videoWidth / videoAspect
                val videoTop = videoInset + (viewportHeight - videoHeight) / 2
                val videoBottom = maxHeight - videoTop - videoHeight
                val inset = ChatLayout.inset
                val chatTop = maxOf(inset, if (videoClockVisible) clockHeight + 4.dp else 0.dp,
                    if (hudChromeVisible) (videoHeight * .17f) else 0.dp)
                val chatBottom = maxOf(inset, if (hudChromeVisible) hudHeight - videoBottom else 0.dp)
                Box(Modifier.offset((maxWidth - videoWidth) / 2, videoTop)
                    .size(videoWidth, videoHeight).clipToBounds().zIndex(1f)) {
                    if (videoClockVisible) {
                        TvClock(effectiveSettings, Modifier.align(Alignment.TopEnd)
                            .onSizeChanged { clockHeight = with(density) { it.height.toDp() } }
                            .padding(start = inset, end = inset, top = inset))
                    }
                    if (chatContent != null && showChat && !theater && !seek.active) {
                        BoxWithConstraints(Modifier.fillMaxSize().padding(
                            start = inset, end = inset, top = chatTop, bottom = chatBottom,
                        )) {
                            val animation = if (effectiveSettings.animationsEnabled) tween<androidx.compose.ui.unit.Dp>(220) else snap()
                            val targetWidth = (videoWidth * ChatLayout.overlayWidth(effectiveSettings)).coerceAtMost(maxWidth)
                            val targetHeight = (videoHeight * ChatLayout.overlayHeight(effectiveSettings)).coerceAtMost(maxHeight)
                            val alignment = ChatLayout.alignment(effectiveSettings.chatPosition)
                            val x by animateDpAsState(if (alignment == Alignment.TopEnd || alignment == Alignment.BottomEnd) maxWidth - targetWidth else 0.dp, animation)
                            val y by animateDpAsState(if (alignment == Alignment.BottomStart || alignment == Alignment.BottomEnd) maxHeight - targetHeight else 0.dp, animation)
                            val width by animateDpAsState(targetWidth, animation)
                            val height by animateDpAsState(targetHeight, animation)
                            Box(Modifier.offset {
                                IntOffset(
                                    x.coerceAtMost(maxWidth - width.coerceAtMost(maxWidth)).roundToPx(),
                                    y.coerceAtMost(maxHeight - height.coerceAtMost(maxHeight)).roundToPx(),
                                )
                            }
                                .width(width).height(height)) {
                                chatContent(effectiveSettings)
                            }
                        }
                    }
                }
            }

            if (!state.waitingForLive && state.status == PlaybackStatus.Buffering && state.playWhenReady) {
                if (state.firstFrameMs == null) ConnectingLabel(Modifier.align(Alignment.Center).zIndex(2f))
                else if (!seek.active) RebufferLabel(Modifier.align(Alignment.Center).zIndex(2f))
            }

            if (showResult && !panelOpen) {
                Column(Modifier.align(Alignment.Center).zIndex(2f).width(440.dp)
                    .background(PlayerPanel, RoundedCornerShape(8.dp)).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(if (liveEnded) "Эфир завершён" else "Видео недоступно", color = PlayerText, fontSize = 23.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text(if (liveEnded) "Если стример вернулся, подключитесь ещё раз."
                        else state.error ?: "Попробуйте открыть канал заново.", color = PlayerMuted,
                        fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PlayerAction(if (liveEnded) "Обновить эфир" else "Повторить", Modifier.focusRequester(retryFocus)) { onRetry() }
                        if (liveEnded && onOpenChannel != null) {
                            PlayerAction("Канал") { onOpenChannel() }
                        } else if (!liveEnded && state.qualityOptions.isNotEmpty()) {
                            PlayerAction("Качество", Modifier.focusRequester(qualityFocus)) { qualityOpen = true }
                        }
                        PlayerAction("Назад") { onBack() }
                    }
                }
            } else if (hudChromeVisible) {
                Box(Modifier.fillMaxSize().playbackShade())
                val edge = if (maxWidth < 810.dp) 28.dp else 38.dp
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { hudHeight=with(density) { it.height.toDp() } }
                    .padding(start=edge, end=edge, top=14.dp, bottom=8.dp)) {
                    // The title leaves room for a real storyboard frame while seeking.
                    if (!seek.active) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            val name = channelName.ifBlank { subtitle }
                            if (avatarUrl.isNotBlank() || name.isNotBlank())
                                HomeAvatar(name, avatarUrl, Modifier.size(32.dp)
                                    .border(1.dp, Color.White.copy(alpha=.22f), CircleShape))
                            if (name.isNotBlank()) Text(name, color=PlayerText, fontSize=17.sp, style=PlayerHeading,
                                fontWeight=FontWeight.Bold, maxLines=1, overflow=TextOverflow.Ellipsis)
                            if (category.isNotBlank()) Text("·  $category", color=Color(0xFFE2E2E9), style=PlayerHeading,
                                fontSize=14.sp, maxLines=1, overflow=TextOverflow.Ellipsis,
                                modifier=Modifier.weight(1f, fill=false))
                        }
                        Text(title, color=PlayerText, style=PlayerHeading, fontSize=if (showSideChat) 24.sp else 27.sp,
                            fontWeight=FontWeight.Bold, lineHeight=32.sp, maxLines=2,
                            overflow=TextOverflow.Ellipsis, modifier=Modifier.padding(top=7.dp))
                    }
                    if (state.isLive) LiveProgress(viewers, state.showPauseAction, liveWait = state.liveWait,
                        motion = effectiveSettings.animationsEnabled,
                        showCatchUp = state.canCatchUp || timelineFocused,
                        badgeModifier = Modifier.focusRequester(timelineFocus).focusProperties { down = pauseFocus }
                            .onFocusChanged { timelineFocused = it.isFocused },
                        onCatchUp = {
                            pauseFocus.requestFocus()
                            session.seekToLive()
                        })
                    else VodProgress(state, seek.targetMs, timelineEnabled,
                        Modifier.focusRequester(timelineFocus).focusProperties { down=pauseFocus },
                        storyboard = storyboard,
                        onFocus = { timelineFocused=it },
                        onMove = ::moveSeek, onConfirm = {
                            val result=seek.confirm(); seek=result.next
                            result.targetMs?.let { session.seekTo(it, seekWasPlaying) }
                        })
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=12.dp)) {
                        // Side groups can vary in width, but never participate in centering play/pause.
                        val compact = maxWidth < 690.dp
                        val actionWidth = when {
                            maxWidth < 510.dp -> 30.dp
                            compact -> 34.dp
                            maxWidth < 810.dp -> 39.dp
                            else -> 44.dp
                        }
                        val gap = if (compact) 3.dp else 5.dp
                        val capsule = Modifier.background(Color(0xD4111215), CircleShape).padding(gap)
                        Row(capsule.align(Alignment.CenterStart), horizontalArrangement=Arrangement.spacedBy(gap),
                            verticalAlignment=Alignment.CenterVertically) {
                            if (onOpenChannel != null) PlayerAction("Канал", icon=PlayerGlyph.CHANNEL, iconSize=actionWidth,
                                onFocused={ focusedControl=HudControl.Channel }, onClick=onOpenChannel)
                            PlayerAction("Часы", Modifier.focusRequester(clockFocus), icon=PlayerGlyph.CLOCK, iconSize=actionWidth,
                                onFocused={ focusedControl = HudControl.Clock },
                                onLongClick={ pending -> swallowedKey=pending; openProfile(SettingsEditorPage.CLOCK,"clock") }) {
                                onSettingsChange(settings.copy(showClock=!settings.showClock))
                            }
                            if (chatContent != null) {
                                PlayerAction(if(settings.overlayEnabled) "Чат: вкл" else "Чат: выкл",
                                    Modifier.focusRequester(chatFocus), active=settings.overlayEnabled, icon=PlayerGlyph.CHAT, iconSize=actionWidth,
                                    onFocused={ focusedControl = HudControl.Chat },
                                    onLongClick={ pending -> swallowedKey=pending; openProfile(SettingsEditorPage.OVERLAY,"chat") }) {
                                    onSettingsChange(settings.toggleChat(ChatMode.OVERLAY))
                                }
                                PlayerAction(if(settings.theaterEnabled) "Кинотеатр: вкл" else "Кинотеатр: выкл",
                                    Modifier.focusRequester(theaterFocus), active=settings.theaterEnabled, icon=PlayerGlyph.THEATER, iconSize=actionWidth,
                                    onFocused={ focusedControl = HudControl.Theater },
                                    onLongClick={ pending -> swallowedKey=pending; openProfile(SettingsEditorPage.THEATER,"theater") }) {
                                    onSettingsChange(settings.toggleChat(ChatMode.THEATER))
                                }
                            }
                        }
                        Row(Modifier.align(Alignment.Center),
                            horizontalArrangement=Arrangement.spacedBy(gap*2), verticalAlignment=Alignment.CenterVertically) {
                            if (!state.isLive) PlayerAction("Назад на 10 секунд", icon=PlayerGlyph.BACK, iconSize=actionWidth,
                                onFocused={ focusedControl = HudControl.Rewind }) { session.seekBy(-10_000) }
                            PlayerAction(if (state.showPauseAction) "Пауза" else if (state.isLive) "К эфиру" else "Смотреть",
                                Modifier.focusRequester(pauseFocus).focusProperties {
                                    if (state.isLive && state.canCatchUp) up = timelineFocus
                                }, icon=if(state.showPauseAction) PlayerGlyph.PAUSE else PlayerGlyph.PLAY,
                                prominent=true, onFocused={ timelineEnabled=true; focusedControl = HudControl.PlayPause }) {
                                if (state.showPauseAction) session.pause() else session.resume()
                            }
                            if (!state.isLive) PlayerAction("Вперёд на 10 секунд", icon=PlayerGlyph.FORWARD, iconSize=actionWidth,
                                onFocused={ focusedControl = HudControl.Forward }) { session.seekBy(10_000) }
                        }
                        Row(capsule.align(Alignment.CenterEnd), horizontalArrangement=Arrangement.spacedBy(gap),
                            verticalAlignment=Alignment.CenterVertically) {
                            val quality = state.activeQuality.ifBlank { "Авто" }
                            PlayerAction("Качество", Modifier.focusRequester(qualityFocus), icon=PlayerGlyph.QUALITY,
                                iconSize=actionWidth, badge=if (compact) null else quality.substringBefore('p').let {
                                    if (quality.contains('p')) "${it}p" else it
                                }, onFocused={ focusedControl = HudControl.Quality }) { qualityOpen=true }
                            if (isVod && !state.isLive) PlayerAction("Скорость · ${VodPlaybackSpeed.label(state.playbackSpeed)}",
                                Modifier.focusRequester(speedFocus), icon = PlayerGlyph.SPEED,
                                badge = VodPlaybackSpeed.label(state.playbackSpeed).replace('.', ',').takeIf { state.playbackSpeed != 1f },
                                iconSize=actionWidth, onFocused={ focusedControl = HudControl.Speed }) { speedOpen=true }
                            PlayerAction(if(muted) "Включить звук" else "Выключить звук",
                                icon=if(muted) PlayerGlyph.MUTE else PlayerGlyph.SOUND,
                                iconSize=actionWidth, onFocused={ focusedControl = HudControl.Sound }) {
                                if (muted) session.player.volume = savedVolume else {
                                    savedVolume = session.player.volume.takeIf { it > 0f } ?: 1f
                                    session.player.volume = 0f
                                }
                                muted = session.player.volume == 0f
                            }
                            PlayerAction(if(chatContent==null) "Настройки часов" else "Настройки чата",
                                Modifier.focusRequester(optionsFocus), icon=PlayerGlyph.SETTINGS, iconSize=actionWidth,
                                onFocused={ focusedControl = HudControl.Options }) {
                                openProfile(when {
                                    chatContent==null -> SettingsEditorPage.CLOCK
                                    settings.theaterEnabled -> SettingsEditorPage.THEATER
                                    else -> SettingsEditorPage.OVERLAY
                                }, "options")
                            }
                        }
                    }
                    val caption = if (timelineFocused) {
                        if (state.isLive) "Вернуться к прямому эфиру" else if (seek.active) "" else "Перемотка"
                    } else when (focusedControl) {
                        HudControl.Channel -> "Канал"
                        HudControl.Rewind -> "Назад на 10 секунд"
                        HudControl.PlayPause -> if (state.showPauseAction) "Пауза"
                            else if (state.isLive) "К эфиру" else "Воспроизвести"
                        HudControl.Forward -> "Вперёд на 10 секунд"
                        HudControl.Speed -> "Скорость · ${VodPlaybackSpeed.label(state.playbackSpeed).replace('.', ',')}"
                        HudControl.Quality -> "Качество · ${state.activeQuality.ifBlank { "Авто" }}"
                        HudControl.Sound -> if (muted) "Включить звук" else "Выключить звук"
                        HudControl.Options -> if (chatContent==null) "Настройки часов" else "Настройки чата"
                        HudControl.Chat -> "Чат поверх видео"
                        HudControl.Theater -> "Кинотеатр"
                        HudControl.Clock -> "Часы"
                    }
                    val captionAlignment = when {
                        timelineFocused -> TextAlign.Center
                        focusedControl == HudControl.PlayPause || focusedControl == HudControl.Rewind ||
                            focusedControl == HudControl.Forward -> TextAlign.Center
                        focusedControl == HudControl.Chat || focusedControl == HudControl.Theater ||
                            focusedControl == HudControl.Clock || focusedControl == HudControl.Channel -> TextAlign.Start
                        else -> TextAlign.End
                    }
                    Text(caption, color = PlayerText, fontSize = 13.sp, fontWeight=FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = captionAlignment,
                        modifier = Modifier.fillMaxWidth().padding(top=4.dp).heightIn(min = 20.dp))
                }
            }
        }

        if (showSideChat) {
            Box(Modifier.width(playbackAreaWidth * ChatLayout.theaterWidthFraction)
                .fillMaxHeight().background(PlayerPanel)) { chatContent(effectiveSettings) }
        }
        if (speedOpen) {
            Column(Modifier.width(300.dp).fillMaxHeight().background(PlayerPanel)
                .border(1.dp, TvColors.Border).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Скорость воспроизведения", color = PlayerText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    VodPlaybackSpeed.options.forEach { speed ->
                        val selected = speed == VodPlaybackSpeed.sanitize(state.playbackSpeed)
                        PlayerAction(VodPlaybackSpeed.label(speed),
                            Modifier.fillMaxWidth().then(if (selected) Modifier.focusRequester(selectedSpeedFocus) else Modifier),
                            active = selected) {
                            session.setPlaybackSpeed(speed)
                            onSpeedChange(speed)
                            closeSpeed()
                        }
                    }
                }
                PlayerAction("Назад", Modifier.fillMaxWidth()) { closeSpeed() }
            }
        } else if (qualityOpen) {
            Column(Modifier.width(300.dp).fillMaxHeight().background(PlayerPanel)
                .border(1.dp, TvColors.Border).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Качество видео", color = PlayerText, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                Text(if (state.canAutoSelectQuality) "Авто учитывает скорость сети и возможности устройства"
                    else "Выберите качество клипа", color = PlayerMuted, fontSize = 12.sp)
                LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex =
                    if(state.selectedQualityId==null) 0 else (state.qualityOptions.indexOfFirst { it.id==state.selectedQualityId }.coerceAtLeast(0) + if(state.canAutoSelectQuality) 1 else 0)),
                    modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.canAutoSelectQuality) item {
                        val actual = state.activeQuality.takeIf { state.selectedQualityId == null && it.isNotBlank() }
                        PlayerAction(if (state.selectedQualityId == null) "✓ Авто" + (actual?.let { "  ·  $it" } ?: "") else "Авто",
                            Modifier.fillMaxWidth().then(if (state.selectedQualityId == null) Modifier.focusRequester(autoFocus) else Modifier)) {
                            session.selectQuality(null); closeQuality()
                        }
                    }
                    items(state.qualityOptions, key = { it.id }) { quality ->
                        PlayerAction(if (quality.id == state.selectedQualityId) "✓ ${quality.label}" else quality.label,
                            Modifier.fillMaxWidth().then(if (quality.id == state.selectedQualityId || (!state.canAutoSelectQuality &&
                                state.selectedQualityId == null && quality.id == state.qualityOptions.firstOrNull()?.id)) Modifier.focusRequester(autoFocus)
                                else Modifier)) {
                            session.selectQuality(quality.id); closeQuality()
                        }
                    }
                    if (state.qualityOptions.isEmpty()) item {
                        Text("Варианты появятся после загрузки видео", color = PlayerMuted,
                            fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                    }
                }
                PlayerAction("Назад", Modifier.fillMaxWidth()) { closeQuality() }
            }
        } else if (chatSettingsOpen) {
            Column(Modifier.width(300.dp).fillMaxHeight().background(PlayerPanel)
                .border(1.dp, TvColors.Border).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatSettingsControls(draftSettings, { draftSettings = it; onSettingsChange(it) }, draftFocus, state = editor,
                        onCloseProfile = { closeProfile() })
                }
            }
        }
    }
    }

}

@Composable
private fun VodProgress(state: PlaybackState, targetMs: Long?, enabled: Boolean, modifier: Modifier,
    storyboard: VodStoryboard?,
    onFocus: (Boolean) -> Unit, onMove: (Int, Long) -> Unit, onConfirm: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shown = targetMs ?: state.positionMs
    Column(modifier.onFocusChanged { focused=it.isFocused; onFocus(it.isFocused) }
        .semantics { contentDescription="Перемотка записи: ${if(targetMs != null) "Перейти к " else ""}${timeText(shown)}" }
        .onPreviewKeyEvent { event ->
            val key=event.nativeKeyEvent
            when(key.keyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if(key.action==AndroidKeyEvent.ACTION_DOWN) onMove(
                        if(key.keyCode==AndroidKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, key.eventTime-key.downTime)
                    true
                }
                in confirmKeys -> { if(key.action==AndroidKeyEvent.ACTION_UP && !key.isCanceled) onConfirm(); true }
                AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> targetMs != null
                else -> false
            }
        }.focusable(enabled=enabled), verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if (targetMs != null && storyboard != null) {
            VodStoryboardPreview(storyboard, targetMs, state.durationMs)
        }
        val delta = shown - state.positionMs
        if (targetMs != null) {
            val deltaText = (if (delta < 0) "−" else "+") + timeText(kotlin.math.abs(delta))
            Text("Перейти к ${timeText(shown)} · $deltaText", color=PlayerText,
                fontSize=15.sp, fontWeight=FontWeight.Medium, textAlign=TextAlign.Center,
                modifier=Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth().heightIn(min=32.dp), horizontalArrangement=Arrangement.spacedBy(12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(timeText(state.positionMs), color=PlayerText, fontSize=14.sp, fontWeight=FontWeight.SemiBold)
            Canvas(Modifier.weight(1f).height(24.dp)) {
                val y=size.height/2
                val width=size.width-12.dp.toPx()
                val start=6.dp.toPx()
                fun x(time:Long)=start+width*(if(state.durationMs>0) time.toFloat()/state.durationMs else 0f).coerceIn(0f,1f)
                val thickness = (if (focused) 6.dp else 4.dp).toPx()
                val cap = androidx.compose.ui.graphics.StrokeCap.Round
                drawLine(Color.White.copy(alpha=.30f), Offset(start,y),Offset(start+width,y),thickness,cap)
                drawLine(Color.White.copy(alpha=.36f),Offset(start,y),Offset(x(state.bufferedPositionMs),y),thickness,cap)
                drawLine(PlaybackPurple,Offset(start,y),Offset(x(shown),y),thickness,cap)
                if(targetMs!=null) drawCircle(Color.White,3.dp.toPx(),Offset(x(state.positionMs),y))
                if(focused) drawCircle(PlaybackPurple.copy(alpha=.58f),11.dp.toPx(),Offset(x(shown),y))
                drawCircle(if (focused) Color.White else PlaybackPurple,
                    (if(focused) 8.dp else 6.dp).toPx(),Offset(x(shown),y))
            }
            Text(if(state.durationMs>0) timeText(state.durationMs) else "—", color=PlayerText,
                fontSize=14.sp, fontWeight=FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RebufferLabel(modifier: Modifier) {
    // Brief seeks and rendition changes should not flash a message over the picture.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(350); visible = true }
    if (visible) Text("Буферизация…", color = PlayerText, fontSize = 16.sp,
        modifier = modifier.background(PlayerPanel.copy(alpha = 0.92f), RoundedCornerShape(6.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp))
}

@Composable
internal fun BoxScope.CornerLiveWait(settings: AppSettings, reason: LiveWait, playing: Boolean = true,
    overlayChat: Boolean = settings.overlayEnabled) {
    val leftChat = overlayChat && (settings.chatPosition == ChatPosition.TOP_LEFT ||
        settings.chatPosition == ChatPosition.BOTTOM_LEFT)
    LiveWaitBadge(reason, playing, settings.animationsEnabled,
        Modifier.align(if (leftChat) Alignment.BottomEnd else Alignment.BottomStart)
            .padding(horizontal = 28.dp, vertical = 24.dp))
}

@Composable
private fun LiveWaitBadge(reason: LiveWait, playing: Boolean, motion: Boolean, modifier: Modifier = Modifier) {
    val label = when {
        !playing -> "Пауза"
        reason == LiveWait.COMMERCIAL -> "Рекламная пауза"
        reason == LiveWait.REJOINING -> "Возврат в эфир"
        else -> "Ожидание данных"
    }
    Row(modifier.semantics { liveRegion = LiveRegionMode.Polite }
        .background(Color(0xED1A1921), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (playing) {
            val pulse = if (motion) rememberInfiniteTransition(label = "liveWait").animateFloat(
                initialValue = 1f, targetValue = .45f,
                animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "liveWaitDot")
            else null
            // Read only in draw. No per-frame recomposition of the video, text or chat.
            Canvas(Modifier.size(7.dp)) { drawCircle(Color(0xFFBD94FF), alpha = pulse?.value ?: 1f) }
        }
        Text(label, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private val PlaybackPurple = Color(0xFFA66DF9)

internal fun Modifier.playbackShade(): Modifier = background(Brush.verticalGradient(
    0f to Color.Black.copy(alpha=.55f), .19f to Color.Transparent,
    .34f to Color.Transparent, .53f to Color.Black.copy(alpha=.38f),
    .68f to Color.Black.copy(alpha=.64f), .90f to Color.Black.copy(alpha=.82f),
    1f to Color.Black.copy(alpha=.94f)))

@Composable
internal fun LiveProgress(viewers: Int?, playing: Boolean, modifier: Modifier = Modifier, showCatchUp: Boolean = false,
    liveWait: LiveWait? = null, motion: Boolean = false, badgeModifier: Modifier = Modifier, onCatchUp: () -> Unit = {}) {
    // A sliding HLS window position is not the stream's age and cannot be used as a clock.
    Row(modifier.fillMaxWidth().heightIn(min=32.dp), horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if (showCatchUp) PlayerAction("К эфиру", modifier = badgeModifier, active = true, onClick = onCatchUp)
        else if (liveWait != null) LiveWaitBadge(liveWait, playing, motion)
        else Text(if (playing) "В эфире" else "Пауза",
            color=Color.White, fontSize=13.sp,
            lineHeight=17.sp, fontWeight=FontWeight.Bold,
            modifier=Modifier.background(if (playing) Color(0xFFC3223C) else Color(0xFF414149), CircleShape)
                .padding(horizontal=10.dp, vertical=3.dp))
        Canvas(Modifier.weight(1f).height(24.dp)) {
            val edge = Offset(size.width-6.dp.toPx(), size.height/2)
            drawLine(if (playing) PlaybackPurple else Color.White.copy(alpha=.62f),
                Offset(0f, edge.y), edge, 4.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(if (playing) PlaybackPurple else Color.White,6.dp.toPx(),edge)
        }
        if (viewers != null) {
            Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                PlayerGlyph(PlayerGlyph.VIEWERS, PlayerText)
                val count = if (viewers < 1_000) viewerLabel(viewers) else homeViewerCount(viewers) + " зрителей"
                Text(count, color=PlayerText, fontSize=14.sp, fontWeight=FontWeight.SemiBold,
                    modifier=Modifier.semantics { contentDescription=viewerLabel(viewers) })
            }
        }
    }
}

@Composable
internal fun PlayerAction(label: String, modifier: Modifier = Modifier,
    active: Boolean = false, icon: PlayerGlyph? = null, prominent: Boolean = false, badge: String? = null,
    iconSize: androidx.compose.ui.unit.Dp = 44.dp,
    displayOnly: Boolean = false,
    onFocused: () -> Unit = {}, onLongClick: ((Int?) -> Unit)? = null, onClick: () -> Unit) {
    var actualFocus by remember { mutableStateOf(false) }
    val focused = if (displayOnly) prominent else actualFocus
    var longTriggered by remember { mutableStateOf(false) }
    var pressedKey by remember { mutableIntStateOf(AndroidKeyEvent.KEYCODE_UNKNOWN) }
    val hasIcon = icon != null || badge != null
    val buttonShape = if (hasIcon) CircleShape else TvShapes.Control
    val buttonExtent = when {
        prominent -> Modifier.size(56.dp)
        badge != null -> Modifier.height(iconSize).width(iconSize + when {
            iconSize < 38.dp -> 9.dp
            icon == PlayerGlyph.QUALITY && iconSize >= 44.dp -> 28.dp
            else -> 18.dp
        })
        hasIcon -> Modifier.size(iconSize)
        else -> Modifier
    }
    Box(modifier.then(buttonExtent)
        .then(if (displayOnly) Modifier else Modifier.onFocusChanged {
            actualFocus = it.isFocused
            if (it.isFocused) onFocused() else {
                longTriggered = false
                pressedKey = AndroidKeyEvent.KEYCODE_UNKNOWN
            }
        })
        .background(when {
            focused -> PlayerFocus
            active -> Color(0xFF483069)
            hasIcon -> Color(0xEE25262A)
            else -> TvColors.Raised
        }, buttonShape)
        .then(if (active && focused) Modifier.border(2.dp, PlaybackPurple, buttonShape) else Modifier)
        .then(if (displayOnly) Modifier else Modifier.onKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (key.keyCode in confirmKeys) {
                val held = key.isLongPress || key.eventTime - key.downTime >= ViewConfiguration.getLongPressTimeout()
                if (key.action == AndroidKeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                    pressedKey = key.keyCode
                    longTriggered = false
                }
                if (pressedKey != key.keyCode) return@onKeyEvent true
                if (key.action == AndroidKeyEvent.ACTION_DOWN && held && !longTriggered && onLongClick != null) {
                    longTriggered = true
                    onLongClick(key.keyCode)
                }
                if (key.action == AndroidKeyEvent.ACTION_UP) {
                    pressedKey = AndroidKeyEvent.KEYCODE_UNKNOWN
                    if (!key.isCanceled && !longTriggered) {
                        if (held && onLongClick != null) onLongClick(null) else onClick()
                    }
                    longTriggered = false
                }
                true // A held OK never produces a second short action on release.
            } else false
        }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if(hasIcon) contentDescription=label
            selected = active
            onClick { onClick(); true }
            if (onLongClick != null) semanticLongClick("Открыть настройки") { onLongClick(null); true }
        }
        .focusable()).then(if(!hasIcon) Modifier.padding(horizontal = 14.dp, vertical = 11.dp) else Modifier),
        contentAlignment = if(hasIcon) Alignment.Center else Alignment.CenterStart) {
        if (hasIcon) {
            val color = when {
                focused -> PlayerBackground
                active -> Color(0xFFE0C8FF)
                else -> PlayerText
            }
            if (badge != null) {
                Text(badge, color=color, fontSize=(if (iconSize < 38.dp) 11 else 14).sp,
                    lineHeight=16.sp, fontWeight=FontWeight.SemiBold, maxLines=1,
                    overflow=TextOverflow.Ellipsis)
            } else if (icon != null) PlayerGlyph(icon, color, prominent)
        } else Text(label, color = if (focused) PlayerBackground else PlayerText, fontSize = 14.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val confirmKeys = setOf(AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)
private val revealKeys = confirmKeys + setOf(AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN,
    AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT)

private fun timeText(timeMs: Long): String {
    val seconds = (timeMs / 1_000).coerceAtLeast(0)
    return if (seconds >= 3_600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3_600,
        (seconds / 60) % 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}
