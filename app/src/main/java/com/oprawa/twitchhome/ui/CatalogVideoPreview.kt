package com.oprawa.twitchhome.ui

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import com.oprawa.twitchhome.playback.AvcResolutionCompatibility
import com.oprawa.twitchhome.playback.LiveBreakPlayback
import com.oprawa.twitchhome.playback.LiveHlsSourceFactory
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.data.LiveSource
import com.oprawa.twitchhome.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

internal val LocalSkipCommercials = androidx.compose.runtime.staticCompositionLocalOf { true }

/** A catalog owns one preview, independently of the full-screen player's MediaSession. */
internal class CatalogPreview(val channelId: String, val player: ExoPlayer) {
    var rendered by mutableStateOf(false)
}

private val previewSerials = AtomicLong()

/** Main-thread lease: a newly visible preview silences the previous surface synchronously. */
@androidx.annotation.OptIn(UnstableApi::class)
private object PreviewAudio {
    val attributes: AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    private var owner: ExoPlayer? = null
    fun claim(player: ExoPlayer) {
        if (owner === player) return
        owner?.let(::release)
        owner = player
        player.setAudioAttributes(attributes, true)
        player.volume = .45f
    }
    fun release(player: ExoPlayer) {
        player.volume = 0f
        if (owner === player) {
            owner = null
            player.setAudioAttributes(attributes, false)
        }
    }
}

/** Main-thread ownership makes coroutine cancellation and composition disposal idempotent. */
@androidx.annotation.OptIn(UnstableApi::class)
private class PreviewPlayer(val player: ExoPlayer) {
    private val serial = previewSerials.incrementAndGet()
    private var released = false

    fun firstFrame() {
        if (!released) debugEvent("firstFrame")
    }

    fun release() {
        if (released) return
        released = true
        PreviewAudio.release(player)
        val muted = player.volume == 0f
        val audioDisabled = C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes
        player.release()
        if (BuildConfig.DEBUG) Log.d("TwitchCatalogPreview",
            "instance=$serial event=release muted=$muted audioDisabled=$audioDisabled")
    }

    private fun debugEvent(event: String) {
        if (BuildConfig.DEBUG) Log.d("TwitchCatalogPreview",
            "instance=$serial event=$event muted=${player.volume == 0f} " +
                "audioDisabled=${C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes}")
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class CatalogPreviewResources {
    // A quick pass through a grid never needs a network stack or a cleanup thread.
    private val client = lazy(LazyThreadSafetyMode.NONE) { OkHttpClient() }
    val http get() = client.value
    private var current: PreviewPlayer? = null
    private var closed = false

    fun own(player: ExoPlayer): PreviewPlayer {
        current?.release()
        return PreviewPlayer(player).also { current = it }
    }

    fun release(player: PreviewPlayer?) {
        player?.release()
        if (current === player) current = null
    }

    fun close() {
        if (closed) return
        closed = true
        // Release the decoder/loading task before retiring its private network client.
        // This also works if Compose disposes before the cancelled coroutine's finally block.
        release(current)
        if (!client.isInitialized()) return
        // TLS socket close can write close_notify: cancel/evict must never run on Main.
        // Queue cleanup on this client's executor before retiring that executor itself.
        val closingClient = http
        val cleanupExecutor = closingClient.dispatcher.executorService
        cleanupExecutor.execute {
            try {
                closingClient.dispatcher.cancelAll()
                closingClient.connectionPool.evictAll()
            } finally {
                cleanupExecutor.shutdown()
            }
        }
    }
}

/** A small independent buffer for the one visible preview. Subclassing Media3's
 * implementation keeps its PlayerId-aware allocator and all lifecycle callbacks. */
@androidx.annotation.OptIn(UnstableApi::class)
private class PreviewLoadControl(private val liveBreak: LiveBreakPlayback) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    1_000, 1_000, 5_000, 5_000, 250, 250, 500, 500,
    DEFAULT_TARGET_BUFFER_BYTES,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
    DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS_FOR_LOCAL_PLAYBACK,
    DEFAULT_BACK_BUFFER_DURATION_MS, DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
) {
    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        liveBreak.readyToStart() && super.shouldStartPlayback(parameters)
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun buildCatalogPreviewPlayer(context: Context, dataSource: DataSource.Factory,
    liveBreak: LiveBreakPlayback, skipCommercials: Boolean): ExoPlayer {
    val mediaSource = DefaultMediaSourceFactory(context).setDataSourceFactory(dataSource)
    val renderers = DefaultRenderersFactory(context)
        .setMediaCodecSelector(AvcResolutionCompatibility.selector()).setEnableDecoderFallback(true)
    return ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(LiveHlsSourceFactory(mediaSource, dataSource, null, false, skipCommercials))
        .setLoadControl(PreviewLoadControl(liveBreak))
        .build()
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun rememberCatalogVideoPreview(
    channel: Channel?,
    enabled: Boolean,
    scrolling: Boolean,
    resolvePreview: (suspend (Channel) -> LiveSource)?,
    soundEnabled: Boolean = false,
): CatalogPreview? {
    val context = LocalContext.current.applicationContext
    val skipCommercials = LocalSkipCommercials.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val currentResolver by rememberUpdatedState(resolvePreview)
    val currentSound by rememberUpdatedState(soundEnabled)
    val resources = remember { CatalogPreviewResources() }
    DisposableEffect(resources) {
        onDispose { resources.close() }
    }
    var preview by remember { mutableStateOf<CatalogPreview?>(null) }
    LaunchedEffect(soundEnabled, preview?.player, preview?.rendered) {
        preview?.let { active ->
            active.player.trackSelectionParameters = active.player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !soundEnabled).build()
            if (soundEnabled && active.rendered && foreground) PreviewAudio.claim(active.player)
            else PreviewAudio.release(active.player)
        }
    }

    LaunchedEffect(channel?.id, channel?.login, channel?.live, enabled, scrolling, skipCommercials,
        foreground, resolvePreview != null) {
        preview = null
        if (channel == null || !channel.live || !enabled || scrolling || !foreground) return@LaunchedEffect
        val resolver = currentResolver ?: return@LaunchedEffect
        var ownedPlayer: PreviewPlayer? = null
        try {
            // Crossing cards never starts a decoder or fetches a signed media URL.
            delay(700)
            val source = withTimeout(12_000) { resolver(channel) }
            coroutineContext.ensureActive()
            if (source.url.isBlank()) return@LaunchedEffect
            val dataSource = OkHttpDataSource.Factory(resources.http)
            val liveBreak = LiveBreakPlayback()
            val player = buildCatalogPreviewPlayer(context, dataSource, liveBreak, skipCommercials)
            val owned = resources.own(player)
            ownedPlayer = owned
            val activePreview = CatalogPreview(channel.id, player)
            var firstFrame = false
            var ended = false
            player.volume = 0f
            // Volume zero alone still requests Android audio focus. Acquire it only
            // for an audible, visible preview, and give it back during a commercial.
            player.setAudioAttributes(PreviewAudio.attributes, false)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !currentSound)
                .setMaxVideoSize(640, 360)
                .setMaxVideoBitrate(1_200_000)
                .build()
            player.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    if (!liveBreak.waiting && liveBreak.readyToStart()) activePreview.rendered = true
                    if (!firstFrame) owned.firstFrame()
                    firstFrame = true
                }
                override fun onPlayerError(error: PlaybackException) {
                    source.discard()
                    ended = true
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        source.discard()
                        ended = true
                    }
                }
            })
            preview = activePreview
            player.setMediaItem(MediaItem.Builder().setUri(source.url).setTag(source)
                .setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                    .setMinPlaybackSpeed(.97f).setMaxPlaybackSpeed(1.03f).build()).build())
            player.prepare()
            player.play()
            var deadline = android.os.SystemClock.elapsedRealtime() + 15_000
            while (!ended) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (liveBreak.update(player)) {
                    activePreview.rendered = false
                    PreviewAudio.release(player)
                    if (liveBreak.progressing(now)) deadline = now + 15_000
                } else if (firstFrame && player.isPlaying) {
                    activePreview.rendered = true
                    liveBreak.rememberPreview(player, source)
                    deadline = now + 15_000
                }
                if (now >= deadline) break
                delay(400)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Preview is optional: retain the poster without an error banner or URL logging.
            if (BuildConfig.DEBUG) Log.d("TwitchCatalogPreview", "preview_error=" + error.javaClass.simpleName)
        } finally {
            if (preview?.player === ownedPlayer?.player) preview = null
            resources.release(ownedPlayer)
        }
    }
    return preview
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun CatalogVideoPreview(preview: CatalogPreview, modifier: Modifier = Modifier,
    animationsEnabled: Boolean = true) {
    val motion = rememberPreviewMotionEnabled(animationsEnabled)
    val reveal by androidx.compose.animation.core.animateFloatAsState(if (preview.rendered) 1f else 0f,
        androidx.compose.animation.core.tween(if (motion) 240 else 0), label = "preview first frame")
    // Keep the poster visible until a real decoded frame exists. TextureView follows card
    // clipping and scrolling; the surface has no focus target and owns no MediaSession.
    ContentFrame(
        player = preview.player,
        modifier = modifier.graphicsLayer { alpha = reveal },
        surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        contentScale = ContentScale.Fit,
        shutter = {},
    )
}
