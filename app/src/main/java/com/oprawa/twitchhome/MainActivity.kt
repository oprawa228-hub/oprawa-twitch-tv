package com.oprawa.twitchhome

import androidx.compose.ui.input.key.onPreviewKeyEvent

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import com.oprawa.twitchhome.chat.ChatClient
import com.oprawa.twitchhome.data.*
import com.oprawa.twitchhome.playback.PlaybackSession
import com.oprawa.twitchhome.playback.VodAccess
import com.oprawa.twitchhome.playback.shouldRefreshVod
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.oprawa.twitchhome.playback.PlaybackResume
import com.oprawa.twitchhome.playback.PlaybackPolicy
import com.oprawa.twitchhome.settings.SettingsStore
import com.oprawa.twitchhome.ui.*
import com.oprawa.twitchhome.update.UpdateInstaller
import com.oprawa.twitchhome.update.ReleaseMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        val pending = UpdateInstaller.pending(applicationContext)
        setCatalogContent { uhd ->
            TwitchTheme {
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        UpdateInstaller.clearStale(applicationContext, pending?.apk)
                    }
                }
                var resume by remember { mutableStateOf(pending) }
                val monitor = remember { ReleaseMonitor(applicationContext) }
                CompositionLocalProvider(LocalReleaseMonitor provides monitor) {
                    if (resume != null) ReleaseScreen(resume) { resume = null } else {
                        LaunchedEffect(monitor.enabled) {
                            if (monitor.enabled) {
                                kotlinx.coroutines.delay(5000)
                                monitor.checkIfDue()
                            }
                        }
                        TwitchApp(uhd)
                    }
                }
            }
        }
    }
}

private const val clipsButtonKey = "action:clips"
private const val liveButtonKey = "action:live"
private const val favoriteButtonKey = "action:favorite"

@Composable
private fun TwitchApp(uhd: UhdCatalog?) {
    var railOwnsFocus by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val repository = remember { TwitchRepository() }
    val settingsStore = remember { SettingsStore(context) }
    val settings by settingsStore.state.collectAsStateWithLifecycle()
    val legacyLive = BuildConfig.LEGACY_TV_CLIENT_ID.isNotEmpty()
    val host: TwitchActivityState = androidx.lifecycle.viewmodel.compose.viewModel()
    val auth = host.auth
    val authState by auth.state.collectAsStateWithLifecycle()
    val navigation = remember(host, authState.loggedIn, authState.displayName) {
        host.attachNavigation(authState.loggedIn, authState.displayName)
    }
    var accountProfile by remember { mutableStateOf<Channel?>(null) }
    LaunchedEffect(authState.loggedIn, authState.displayName) {
        accountProfile = null
        if (authState.loggedIn) try {
            val user = auth.helixGet("users", emptyMap()).optJSONArray("data")?.optJSONObject(0)
            if (user != null) accountProfile = Channel(user.optString("id"), user.optString("login"),
                user.optString("display_name"), "", "", "", live = false,
                avatarUrl = user.optString("profile_image_url"), description = user.optString("description"))
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
    }
    val liveSources = remember(repository, auth, legacyLive) {
        LiveSourceResolver(session = { if (legacyLive) auth.legacyLiveSession() else null },
            guest = repository::resolveLive, authenticated = repository::resolveLegacyLive,
            nowMs = SystemClock::elapsedRealtime,
            onEvent = { if (BuildConfig.DEBUG) android.util.Log.i("TwitchPlayback", it) })
    }
    LaunchedEffect(authState.loggedIn, authState.displayName) { liveSources.clear() }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var appForeground by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            appForeground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val followingMonitor = remember(authState.loggedIn, authState.displayName) {
        FollowingMonitor { auth.followedChannels() }
    }
    val followingState by followingMonitor.state.collectAsStateWithLifecycle()
    val currentFollowing by rememberUpdatedState(followingState)
    var followingRefreshRequested by remember(followingMonitor) { mutableIntStateOf(0) }
    val catalogState = rememberSaveableStateHolder()
    var route by navigation.route
    val history = navigation.history
    val selections = navigation.selections
    var watching by navigation.watching
    val identity = if (authState.loggedIn) "account:" + authState.displayName.lowercase(Locale.ROOT) else "guest"
    val shelf = remember(identity) { ContinueWatching(context, identity) }
    var homeChannels by remember(identity) { mutableStateOf(emptyList<Channel>()) }
    var homeGames by remember(identity) { mutableStateOf(emptyList<Category>()) }
    var homeArchive by remember(identity) { mutableStateOf(emptyList<Video>()) }
    var homeUpdatedAt by remember(identity) { mutableLongStateOf(0L) }
    var requestedHomeRefresh by remember(identity) { mutableIntStateOf(0) }
    val later = remember(identity) { WatchLater(context, identity) }
    val pins = remember(identity) { FavoriteChannels(context, identity) }
    var favorites by remember(pins) { mutableStateOf(pins.read()) }
    val favoriteMonitor = remember(pins, favorites) {
        val logins = favorites.map { it.login }
        FollowingMonitor { repository.favoriteStatuses(logins) }
    }
    val status by favoriteMonitor.state.collectAsStateWithLifecycle()
    var statusRequest by remember(pins) { mutableIntStateOf(0) }
    // A cached bookmark alone cannot establish that the channel is live or offline.
    val freshChannels = remember(status.channels, status.error, followingState.channels, followingState.error) {
        status.channels.takeIf { status.error == null }.orEmpty() +
            followingState.channels.takeIf { followingState.error == null }.orEmpty()
    }
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val displayFollows = remember(followingState.channels, status.channels, favorites, homeChannels) {
        channelsWithAvatars(followingState.channels, status.channels + homeChannels + favorites)
    }
    val favoriteRows = remember(favorites, freshChannels, homeChannels, status.channels, followingState.channels) {
        favoriteChannelsWithStatus(favorites, freshChannels, status.channels + followingState.channels + homeChannels)
    }
    val unknownFavorites = remember(favorites, freshChannels) {
        favoriteIds - freshChannels.map { it.id }.toSet()
    }
    val shortcuts = remember(favoriteRows, displayFollows, homeChannels, authState.loggedIn, followingState.error, unknownFavorites) {
        val others = if (authState.loggedIn) displayFollows.takeIf { followingState.error == null }.orEmpty() else homeChannels
        (favoriteRows + others).distinctBy { it.id }.filter { it.live && it.id !in unknownFavorites }
    }
    var libraryRevision by remember(identity) { mutableIntStateOf(0) }
    var menuVideo by remember(identity, route.key) { mutableStateOf<Video?>(null) }
    val playbackPositions = remember(identity, watching, libraryRevision) { PlaybackHistory(context,identity).vodPositions() }
    val recent = remember(shelf, watching, libraryRevision) {
        shelf.read().filter { (playbackPositions[it.id] ?: 0L) > 0L }
    }
    val saved = remember(later, libraryRevision) { later.read() }
    val recordingList = when {
        route.kind == "recordings" -> RecordingList.All
        route.kind != "library" -> null
        route.value == "later" -> RecordingList.Later
        else -> RecordingList.Continue
    }
    val localRows = when (recordingList) {
        RecordingList.Continue -> recent
        RecordingList.Later -> saved
        else -> null
    }
    var playerControlsVisible by remember { mutableStateOf(false) }
    var railChannelPreview by remember(identity) { mutableStateOf<Channel?>(null) }
    var focusedRailChannelId by remember { mutableStateOf<String?>(null) }
    var catalogEntryGeneration by remember { mutableLongStateOf(0L) }
    var settingsOpen by navigation.settingsOpen
    var accountOpen by navigation.accountOpen
    var aboutOpen by navigation.aboutOpen
    // Let the rail move focus to a live neighbour without committing the transient route.
    LaunchedEffect(shortcuts) {
        val shown = railChannelPreview ?: return@LaunchedEffect
        val fresh = shortcuts.firstOrNull { it.id == shown.id }
        railChannelPreview = fresh
    }
    // Android may place initial focus in the first rail item before data arrives.
    // Only a deliberate remote move should prevent the catalog's initial restoration.
    var userNavigated by remember(watching, settingsOpen, aboutOpen, accountOpen) { mutableStateOf(false) }
    var query by navigation.query
    val searchHistory = remember(identity) { RecentSearches(context, identity) }
    var terms by remember(searchHistory) { mutableStateOf(searchHistory.read()) }
    var searchCategory by remember(identity) { mutableStateOf<String?>(null) }
    LaunchedEffect(route.kind, identity) {
        if (route.kind == "search" && homeGames.isEmpty()) {
            homeGames = optionalRows {
                if (authState.loggedIn) HelixCatalogRepository(auth::helixGet).categoriesPage().items else repository.categories()
            }
        }
    }
    var searchFilter by navigation.searchFilter
    var searchFiltersFocused by remember(route.kind) { mutableStateOf(false) }
    var voiceUnavailable by remember { mutableStateOf(false) }
    // Identity is part of the cache boundary: logout cannot leave a personal catalog behind.
    val catalogCache = remember(authState.loggedIn, authState.displayName) { linkedMapOf<String, CatalogPager<CatalogItem>>() }
    val searches = remember(authState.loggedIn, authState.displayName) { mutableMapOf<String, SearchCatalog>() }
    val channelInfo = remember(authState.loggedIn, authState.displayName) { mutableStateMapOf<String, Channel>() }
    val pager = remember(route.key, catalogCache) {
        val requested = route
        val signedIn = authState.loggedIn
        var helix = HelixCatalogRepository(auth::helixGet)
        var recordingChannels = emptyList<Channel>()
        val cacheable = requested.kind !in setOf("following", "account", "library")
        val existing = if (cacheable) catalogCache.remove(requested.key) else null
        val result = existing ?: CatalogPager<CatalogItem>({ it.key },
            allowEmptyPageProgress = requested.kind == "recordings") { after ->
            if (after == null) helix = HelixCatalogRepository(auth::helixGet)
            when (requested.kind) {
                "home" -> {
                    val top = if (signedIn) auth.withAvatars(helix.streamsPage().items) else repository.streams()
                    if (top.isNotEmpty()) homeUpdatedAt = SystemClock.elapsedRealtime()
                    CatalogPage(channelsWithAvatars(top, homeChannels).map { CatalogItem.Stream(it) }, null)
                }
                "streams", "category" -> {
                    val categoryId = requested.value.takeIf { requested.kind == "category" }
                    val page = if (signedIn) helix.streamsPage(categoryId, after).let { it.copy(items = auth.withAvatars(it.items)) }
                        else CatalogPage(repository.streams(categoryId), null)
                    CatalogPage(page.items.map { CatalogItem.Stream(it) }, page.nextCursor)
                }
                "categories" -> {
                    val page = if (signedIn) helix.categoriesPage(after) else CatalogPage(repository.categories(), null)
                    CatalogPage(page.items.map { CatalogItem.Game(it) }, page.nextCursor)
                }
                "channel", "clips" -> {
                    if (requested.kind == "channel" && after == null) {
                        // Header failure must not block available recordings or the clips action.
                        channelInfo[requested.key] = try {
                            if (signedIn) helix.channel(requested.value) else repository.channel(requested.value)
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { Channel(requested.value, requested.value,
                            requested.title.ifBlank { requested.value }, "", "", "", live = false) }
                    }
                    val page = if (requested.kind == "clips") {
                        if (signedIn) helix.clipsPage(requested.value, after) else CatalogPage(repository.clips(requested.value), null)
                    } else {
                        if (signedIn) helix.videosPage(requested.value, after) else CatalogPage(repository.videos(requested.value), null)
                    }
                    CatalogPage(page.items.map { CatalogItem.Recording(it) }, page.nextCursor)
                }
                "recordings" -> {
                    if (!signedIn) {
                        val sources = homeChannels.ifEmpty { repository.streams() }
                        val rows = homeArchive.ifEmpty { recentBroadcasts(sources,repository::homeVideos) }
                        return@CatalogPager CatalogPage(rows.distinctBy{it.id}.map { CatalogItem.Recording(it) },null)
                    }
                    if (after == null) recordingChannels = currentFollowing.channels
                    val page = helix.recordingsPage(recordingChannels, after)
                    CatalogPage(page.items.map { CatalogItem.Recording(it) }, page.nextCursor)
                }
                // Following is supplied directly by the shared monitor, never a duplicate request.
                "following" -> CatalogPage(emptyList(), null)
                else -> CatalogPage(emptyList(), null)
            }
        }
        // A quick-channel preview has no catalog page. It must not evict the catalog
        // we're returning to, nor consume one LRU slot for every focused channel.
        if (cacheable) {
            catalogCache[requested.key] = result
            while (catalogCache.size > 3) {
                val oldest = catalogCache.keys.firstOrNull {
                    it != requested.key && history.none { entry -> entry.key == it }
                } ?: break
                catalogCache.remove(oldest)?.cancel()
                searches.remove(oldest)
                channelInfo.remove(oldest)
                selections.remove(oldest)
                catalogState.removeState(oldest)
            }
        }
        result
    }
    val pagerPage by pager.state.collectAsStateWithLifecycle()
    val search = remember(route.key, authState.loggedIn, authState.displayName) {
        if (route.kind == "search" && route.value.isNotBlank()) {
            searches.getOrPut(route.key) { repository.catalogSearch(route.value) }
        } else null
    }
    val searchState = search?.state?.collectAsStateWithLifecycle()?.value
    val searchFailures = searchState?.failedTypes.orEmpty()
    val page = searchState?.page ?: if (route.kind == "search" || localRows != null) {
        CatalogPageState(initialized = true, hasMore = false)
    } else pagerPage
    var retrySearch by remember(search) { mutableIntStateOf(0) }
    LaunchedEffect(search, retrySearch) {
        if (search != null && (!search.state.value.page.initialized || retrySearch > 0)) search.load()
    }
    val isFollowing = route.kind == "following"
    val channelList = if (isFollowing) ChannelList.from(route.value, authState.loggedIn) else null
    val inFavorites = channelList == ChannelList.Favorites
    val liveFollows = remember(displayFollows) { displayFollows.filter { it.live } }
    val channels = when (channelList) {
        ChannelList.All -> displayFollows
        ChannelList.Live -> liveFollows
        ChannelList.Favorites -> favoriteRows
        null -> remember(page.items) {
            page.items.mapNotNull { (it as? CatalogItem.Stream)?.channel }
        }
    }
    LaunchedEffect(identity,route.kind,channels) {
        if (route.kind!="home" || channels.isEmpty()) return@LaunchedEffect
        homeChannels=channels
        if(homeGames.isEmpty()) launch {
            homeGames=optionalRows { if(authState.loggedIn) HelixCatalogRepository(auth::helixGet).categoriesPage().items else repository.categories() }
        }
        if(homeArchive.isEmpty()) launch {
            val catalog = if (authState.loggedIn) HelixCatalogRepository(auth::helixGet) else null
            homeArchive=recentChannelBroadcasts(channels) { channel ->
                catalog?.homeVideos(channel) ?: repository.homeVideos(channel.login)
            }
        }
    }
    val categories = remember(page.items) { page.items.mapNotNull { (it as? CatalogItem.Game)?.category } }
    val videos = localRows ?: remember(page.items) { page.items.mapNotNull { (it as? CatalogItem.Recording)?.video } }
    val channel = channelInfo[route.key]
    // Never open a different broadcaster after a saved Twitch login changes owners.
    val oldFavorite = if (channel != null && channel.id != channel.login &&
        history.lastOrNull()?.let { it.kind == "following" && it.value == ChannelList.Favorites.value } == true)
        favorites.firstOrNull {
            it.id != channel.id && it.login.equals(channel.login, true) &&
                selections[history.last().key] == "channel:" + it.id
        } else null
    val awaitingFollows = route.kind == "recordings" && authState.loggedIn && !followingState.initialized
    val waitingForCatalog = when {
        route.kind in setOf("search", "account", "library") -> false
        inFavorites -> false
        isFollowing || awaitingFollows ->
            followingState.channels.isEmpty() && !followingState.initialized && followingState.error == null
        else -> channel == null && page.items.isEmpty() && (page.loading || !page.initialized) && page.error == null
    }
    var pageJob by remember(pager) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun loadMore() { if (pageJob?.isActive != true) pageJob = scope.launch { pager.loadNext() } }
    fun closeSettings() { settingsOpen=false; catalogState.removeState("settings-panel") }
    fun sectionRoute(kind: String) = Route(kind,
        value = if (kind == "following" && !authState.loggedIn) ChannelList.Favorites.value else "",
        title = when (kind) {
        "home" -> "Главная"
        "following" -> "Каналы"
        "recordings" -> "Записи"
        "categories" -> "Категории"
        "search" -> "Поиск"
        else -> "Рекомендации"
    })
    fun restoreRailOrigin() {
        railChannelPreview = null
        userNavigated = false
        catalogEntryGeneration++
    }
    fun refreshFollowing() { followingRefreshRequested++ }

    fun sectionFor(destination: Route): String =
        destination.railSection ?: history.lastOrNull { it.railSection != null }?.railSection ?: "streams"

    fun showCatalog(next: Route) {
        // Explicit navigation restores content focus. Only a deliberate rail hover keeps it.
        userNavigated = false
        railChannelPreview = null
        catalogEntryGeneration++
        if (next.kind == "search") query = next.value
        route = next
    }
    fun navigate(next: Route, push: Boolean = true) {
        if (push) history.add(route) else history.clear()
        showCatalog(next)
    }
    fun toggleFavorite(ch: Channel) {
        if (favorites.any { it.id == ch.id }) {
            pins.remove(ch.id)
            val key = Route("following", ChannelList.Favorites.value).key
            if (selections[key] == "channel:" + ch.id) {
                val next = nextFavoriteKey(favorites, ch.id)
                if (next != null) selections[key] = next else selections.remove(key)
            }
        } else if (!pins.add(ch)) {
            val message = if (favorites.size >= FavoriteChannels.LIMIT)
                "В избранном уже ${FavoriteChannels.LIMIT} каналов. Сначала уберите один из них."
            else "Не удалось сохранить канал. Попробуйте ещё раз."
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
        favorites = pins.read()
    }
    fun recordingRoute(tab: RecordingList): Route = when(tab) {
        RecordingList.All -> sectionRoute("recordings")
        RecordingList.Continue -> Route("library", "continue", tab.title)
        RecordingList.Later -> Route("library", "later", tab.title)
    }
    fun openVideo(video: Video, fromStart: Boolean = false) {
        menuVideo = null
        watching = Watching(video.id, video.kind, video.channelLogin, video.title, video.channelLogin, video=video)
            .apply { if (fromStart) resume = PlaybackResume(0L, true) }
    }
    fun libraryChanged(removed: Video?, list: RecordingList) {
        if (removed != null) {
            val rows = if (list == RecordingList.Continue) recent else saved
            val listKey = recordingRoute(list).key
            val homeKey = sectionRoute("home").key
            val prefix = if (list == RecordingList.Continue) "video:" else "later:"
            if (selections[listKey] == "video:${removed.id}") {
                val neighbour = adjacentVideoKey(rows, removed.id)
                if (neighbour == null) selections.remove(listKey) else selections[listKey] = neighbour
            }
            if (selections[homeKey] == prefix + removed.id ||
                (rows.size == 1 && selections[homeKey] == "all:${recordingRoute(list).value}")) {
                selections[homeKey] = adjacentVideoKey(rows, removed.id, prefix) ?: "all:vod"
            }
        }
        menuVideo = null
        libraryRevision++
        catalogEntryGeneration++
    }
    fun submitSearch(value: String) {
        val term = RecentSearches.normalize(value)
        if (route.kind != "search") return
        if (term.isNotEmpty()) {
            searchHistory.add(term)
            terms = searchHistory.read()
        }
        searchCategory = null
        query = term
        if (route.value != term) {
            showCatalog(if (term.isBlank()) sectionRoute("search") else Route("search", term, "Результаты поиска"))
        }
    }
    val voiceSearch = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }?.let(::submitSearch)
        }
    }
    fun back() {
        if (railOwnsFocus && userNavigated || railChannelPreview != null) {
            restoreRailOrigin();railOwnsFocus=false
            return
        }
        if (route.kind == "search" && route.value.isNotEmpty()) {
            searchCategory = null
            showCatalog(sectionRoute("search"))
        } else if (history.isNotEmpty()) {
            showCatalog(history.removeAt(history.lastIndex))
        } else if (route.kind != "home") showCatalog(sectionRoute("home"))
        else (context as? android.app.Activity)?.finish()
    }
    fun openChannel(ch: Channel) {
        if(ch.live) watching = Watching(ch.login,"live",ch.login,ch.title,ch.name,ch)
        else navigate(Route("channel",ch.login,ch.name))
    }
    LaunchedEffect(followingMonitor, authState.loggedIn, lifecycle, followingRefreshRequested) {
        if (authState.loggedIn) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                followingMonitor.refresh()
                delay(if (followingMonitor.state.value.error == null) 30_000 else 10_000)
            }
        }
    }
    val catalogVisible = watching == null && !settingsOpen && !accountOpen && !aboutOpen
    LaunchedEffect(favoriteMonitor, lifecycle, catalogVisible, statusRequest) {
        if (favorites.isNotEmpty() && catalogVisible) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                favoriteMonitor.refresh()
                delay(60_000)
            }
        }
    }
    LaunchedEffect(watching) { playerControlsVisible = watching != null }
    LaunchedEffect(pager, route.kind != "recordings" || followingState.initialized) {
        val usesPager = route.kind !in setOf("following", "account", "search", "library") &&
            (route.kind != "recordings" || !authState.loggedIn || followingState.initialized)
        if (usesPager && !pager.state.value.initialized) pager.loadNext()
    }
    LaunchedEffect(pager, watching, appForeground, requestedHomeRefresh, settingsOpen, accountOpen) {
        if (route.kind != "home" || watching != null || !appForeground || settingsOpen || accountOpen) return@LaunchedEffect
        val elapsed = SystemClock.elapsedRealtime() - homeUpdatedAt
        if (homeUpdatedAt == 0L || elapsed >= 180_000L) {
            if (pager.refreshFeed()) {
                // Optional shelves update independently. Never blank the previous rows on network failure.
                val fresh = pager.state.value.items.mapNotNull { (it as? CatalogItem.Stream)?.channel }
                launch {
                    val updated = optionalRows { if(authState.loggedIn) HelixCatalogRepository(auth::helixGet).categoriesPage().items else repository.categories() }
                    if (updated.isNotEmpty()) homeGames = updated
                }
                launch {
                    val catalog = if (authState.loggedIn) HelixCatalogRepository(auth::helixGet) else null
                    val updated = recentChannelBroadcasts(fresh) { channel ->
                        catalog?.homeVideos(channel) ?: repository.homeVideos(channel.login)
                    }
                    if (updated.isNotEmpty()) homeArchive = updated
                }
            }
        }
    }
    DisposableEffect(pager) { onDispose { pageJob?.cancel(); pager.cancel() } }
    BackHandler(enabled=watching==null && !settingsOpen && !aboutOpen && !accountOpen) { back() }
    val density = LocalDensity.current
    val scale = uhd?.densityScale(watching == null && !accountOpen && route.kind != "search" && menuVideo == null) ?: 1f
    CompositionLocalProvider(LocalUhdCatalog provides (scale == 2f),
        LocalSkipCommercials provides settings.skipCommercials,
        LocalDensity provides Density(density.density * scale, density.fontScale)) {
    Box(Modifier.fillMaxSize().background(TvColors.Background)) {
        val active=watching
        if(!settingsOpen && !aboutOpen && !accountOpen) {
        if(active!=null) {
            key(active.id,active.kind) {
                Viewing(active,repository,settingsStore,identity,shelf,
                    onChannelPage={watching=null;if(route.kind!="channel" || route.value!=active.login)navigate(Route("channel",active.login,active.subtitle))},resolveLive=liveSources::play,onBack={watching=null},
                    onControlsVisibleChanged={playerControlsVisible=it})
            }
        } else CatalogNavigationLayout(Modifier.onPreviewKeyEvent { event ->
            if (event.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN &&
                event.nativeKeyEvent.keyCode in listOf(android.view.KeyEvent.KEYCODE_DPAD_UP,
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) { userNavigated = true }
            false
        }, waitingForContent = waitingForCatalog, fixedHero = route.kind == "home",
            channelPreview = railChannelPreview != null, rail = { needsFocus ->
            NavigationRail(selected=railChannelPreview?.let { "live:${it.id}" } ?: sectionFor(route),
                onFocusOwnership={ owns -> railOwnsFocus=owns },
                // Right from the current section only returns to the focused card.
                // OK on Home remains the deliberate feed refresh action.
                onReturnToSelected = { restoreRailOrigin() },
                allowExpand=userNavigated,
                needsInitialFocus=needsFocus,
                animationsEnabled=settings.animationsEnabled,
                onChannelFocusChanged={ id ->
                    focusedRailChannelId=id
                    if (id == null) railChannelPreview=null
                },
                accountName=if(authState.loggedIn)authState.displayName else "",
                following=FollowingSidebarState(shortcuts, authState.loggedIn,
                    followingState.loading,followingState.initialized,followingState.error, favoriteIds, unknownFavorites),
                // The live preview is transient UI. It never replaces the selected route or pager.
                onChannelPreview={ ch -> if(userNavigated && focusedRailChannelId == ch.id) railChannelPreview=ch },
                onChannelSelect={ ch -> restoreRailOrigin();openChannel(ch) },
                onChannelDetails={ ch -> restoreRailOrigin();navigate(Route("channel",ch.login,ch.name)) },
                onSelect={section ->
                    userNavigated=false
                    when(section) {
                        "settings" -> { restoreRailOrigin();settingsOpen=true }
                        else -> {
                            val origin = route
                            when {
                                section == sectionFor(origin) -> {
                                    if (section == "home" && origin.kind == "home") {
                                        homeUpdatedAt = 0L
                                        requestedHomeRefresh++
                                    }
                                    restoreRailOrigin()
                                }
                                section == "search" -> {
                                    restoreRailOrigin()
                                    searchCategory = null
                                    navigate(sectionRoute("search"))
                                }
                                else -> navigate(sectionRoute(section), false)
                            }
                        }
                    }
                })
        }) {
            Column(Modifier.fillMaxSize().catalogArrival(railChannelPreview?.let { "live:${it.id}" } ?: route.key, settings.animationsEnabled)) {
                if(route.kind=="account") {
                    AccountScreen(auth, settings.animationsEnabled, onBack={back()}, profile=accountProfile)
                } else if (oldFavorite != null) {
                    MessageScreen(oldFavorite.name, "У этого адреса теперь другой владелец.",
                        "Убрать из избранного", autoFocus=!railOwnsFocus || !userNavigated) {
                        toggleFavorite(oldFavorite)
                        back()
                    }
                } else if(railChannelPreview != null) {
                    SidebarChannelPreview(railChannelPreview!!, settings.cardPreviewEnabled && focusedRailChannelId==railChannelPreview?.id,
                        settings.previewSoundEnabled, settings.animationsEnabled) { liveSources.preview(it.login) }
                } else {
                    val searchFieldFocus = remember(route.kind) { FocusRequester() }
                    val searchEntryFocus = remember(route.kind) { FocusRequester() }
                    if(route.kind=="search") {
                        val noMatches = page.initialized && !page.loading && page.error == null && when (searchFilter) {
                            SearchFilter.All -> page.items.isEmpty() && searchFailures.isEmpty()
                            SearchFilter.Channels -> channels.isEmpty() && SearchCatalogType.Channels !in searchFailures
                            SearchFilter.Categories -> categories.isEmpty() && SearchCatalogType.Categories !in searchFailures
                            SearchFilter.Recordings -> videos.isEmpty() && SearchCatalogType.Recordings !in searchFailures
                        }
                        LaunchedEffect(route.key, catalogEntryGeneration, noMatches) {
                            val focusField = if (route.value.isBlank()) homeGames.take(6).none { it.id == searchCategory } else noMatches
                            if (focusField && !userNavigated) {
                                withFrameNanos { }
                                searchFieldFocus.requestFocus()
                            }
                        }
                        key(route.value) {
                        SearchHeader(query, { query = it }, ::submitSearch,
                            fieldFocus = searchFieldFocus,
                            landingFocus = searchEntryFocus.takeIf { route.value.isBlank() && (terms.isNotEmpty() || homeGames.isNotEmpty()) },
                            filter = searchFilter,
                            onFilterChange = { searchFilter = it },
                            onFilterFocus = { searchFiltersFocused = it },
                            modifier = Modifier.fillMaxWidth().padding(start = 24.dp,
                                end = if (settings.showClock) 112.dp else 24.dp, top = 16.dp, bottom = 8.dp),
                            onVoice = {
                                voiceUnavailable = false
                                try {
                                    voiceSearch.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                                        .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Поиск в Twitch"))
                                } catch (_: android.content.ActivityNotFoundException) { voiceUnavailable = true }
                            })
                        }
                        if (voiceUnavailable) Text("Голосовой ввод недоступен на этом устройстве. Введите запрос с клавиатуры.",
                            Modifier.padding(horizontal = 24.dp), color = TvColors.Muted, fontSize = 14.sp)
                    }
                    // Only the channel header needs to observe the current selection.
                    // A D-pad step inside a shelf must not invalidate the entire page.
                    val selected = if (route.kind == "channel") selections[route.key] else null
                    val headerSelected = route.kind == "channel" && (selected == null ||
                        selected == clipsButtonKey || selected == liveButtonKey || selected == favoriteButtonKey)
                    channel?.let { ch ->
                        val clipsFocus = remember(route.key) { FocusRequester() }
                        val liveFocus = remember(route.key) { FocusRequester() }
                        val pinFocus = remember(route.key) { FocusRequester() }
                        val existing = favorites.firstOrNull { it.id == ch.id }
                            ?: favorites.firstOrNull { ch.id == ch.login && it.login.equals(ch.login, true) }
                        val validChannel = ch.id.isNotBlank() && ch.id.all(Char::isDigit) && ch.id != ch.login
                        val canFavorite = existing != null || validChannel
                        LaunchedEffect(route.key, catalogEntryGeneration) {
                            if (headerSelected && (!railOwnsFocus || !userNavigated)) {
                                val target = when {
                                    selected == favoriteButtonKey && canFavorite -> pinFocus
                                    (selected == null || selected == liveButtonKey) && ch.live -> liveFocus
                                    else -> clipsFocus
                                }
                                target.requestFocus()
                            }
                        }
                        ChannelHeader(ch)
                        Row(Modifier.padding(horizontal=24.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            if(ch.live) TvAction("Смотреть эфир",{openChannel(ch)}, Modifier.focusRequester(liveFocus)
                                .onFocusChanged { if (it.isFocused) selections[route.key] = liveButtonKey })
                            TvAction("Клипы",{navigate(Route("clips",ch.login,"Клипы · ${ch.name}"))}, Modifier.focusRequester(clipsFocus)
                                .onFocusChanged { if (it.isFocused) selections[route.key] = clipsButtonKey })
                            if (canFavorite) FavoriteButton(existing != null, Modifier.focusRequester(pinFocus)
                                .onFocusChanged { if (it.isFocused) selections[route.key] = favoriteButtonKey }) {
                                // A fallback header disappears as a target when the local pin is removed.
                                if (!validChannel) clipsFocus.requestFocus()
                                toggleFavorite(existing ?: ch)
                            }
                        }
                    }
                    if (route.kind == "search" && route.value.isBlank()) {
                        Box(Modifier.weight(1f)) {
                            SearchLanding(terms, homeGames, onSubmit=::submitSearch,
                                onRemove={ term -> searchHistory.remove(term); terms = searchHistory.read() },
                                onClear={ searchHistory.clear(); terms = emptyList() },
                                onCategory={
                                    searchCategory = it.id
                                    navigate(Route("category",it.id,it.name,it.imageUrl))
                                },
                                fieldFocus=searchFieldFocus,
                                entryFocus=searchEntryFocus,
                                restoreCategory=searchCategory.takeIf { !railOwnsFocus || !userNavigated })
                        }
                    } else Box(Modifier.weight(1f)) { catalogState.SaveableStateProvider(route.key) {
                        key(authState.loggedIn, authState.displayName) {
                        CatalogScreen(title=if(channel != null) "Последние записи" else route.title.ifBlank {"Twitch"},home=route.kind=="home",clockEnabled=settings.showClock,homeClockSettings=settings,
                            homeFollowing=displayFollows, favoriteIds=favoriteIds, onFavorite=::toggleFavorite,
                            onHomeFollowing={navigate(sectionRoute("following").copy(value=ChannelList.Favorites.value))},
                            onBrowse={navigate(sectionRoute("streams"))},onHomeCategories={navigate(sectionRoute("categories"))},
                            onHomeRecords={navigate(sectionRoute("recordings"))},
                            onHomeContinue={navigate(recordingRoute(RecordingList.Continue))},
                            onHomeLater={navigate(recordingRoute(RecordingList.Later))},
                            savedVideos=saved,
                            historyKeys=remember(recent) { recent.mapTo(hashSetOf()) { it.id } },
                            playbackPositions=playbackPositions,
                            recordingHeader=if (recordingList == null) null else ({
                                RecordingTabs(recordingList, recent.size, saved.size,
                                    focusActive=videos.isEmpty() && page.initialized && !page.loading &&
                                        !page.hasMore && page.error == null && !awaitingFollows && (!railOwnsFocus || !userNavigated)) { tab ->
                                    showCatalog(recordingRoute(tab))
                                }
                            }),
                            channelHeader=if (channelList == null) null else ({
                                ChannelTabs(channelList, authState.loggedIn, followingState.channels.size,
                                    liveFollows.size, favorites.size,
                                    focusActive=!inFavorites && channels.isEmpty() && followingState.initialized &&
                                        followingState.error == null && (!railOwnsFocus || !userNavigated),
                                    onSelect={ tab ->
                                        if (tab == channelList) {
                                            if (inFavorites) statusRequest++ else refreshFollowing()
                                        }
                                        showCatalog(sectionRoute("following").copy(value=tab.value))
                                    }, onSignIn={ accountOpen=true })
                            }),
                            unknownStatusIds=if (inFavorites) unknownFavorites else emptySet(),
                            emptyContent=if (!inFavorites) null else ({
                                EmptyFavorites(!railOwnsFocus || !userNavigated) {
                                    searchCategory = null
                                    navigate(sectionRoute("search"))
                                }
                            }),
                            emptyMessage=when (channelList) {
                                ChannelList.All -> "Здесь появятся каналы, которые вы отслеживаете в Twitch."
                                ChannelList.Live -> "Сейчас никто из отслеживаемых каналов не в эфире."
                                else -> when (recordingList) {
                                RecordingList.Later -> "Удерживайте OK на записи и выберите «Смотреть позже»."
                                RecordingList.Continue -> "Здесь появятся записи, которые вы начали смотреть."
                                else -> "Здесь пока ничего нет"
                                }
                            },
                            channels=if(route.kind=="home") remember(displayFollows, channels) {
                                homeStreams(displayFollows, channels)
                            } else channels,
                            categories=if(route.kind=="home")homeGames else categories,
                            videos=if(route.kind=="home") remember(recent, homeArchive) {
                                (recent + homeArchive).distinctBy { it.id }
                            } else videos,
                            videoOwners=if (videos.isEmpty() || route.kind=="home") emptyList() else
                                remember(channel, displayFollows, homeChannels) {
                                    listOfNotNull(channel) + displayFollows + homeChannels
                                },
                            busy=if(inFavorites) false else if(isFollowing || awaitingFollows) followingState.loading || !followingState.initialized && followingState.error==null else page.loading || !page.initialized,
                            error=when {
                                inFavorites -> if (status.error != null && unknownFavorites.isNotEmpty())
                                    "Не удалось обновить статусы каналов." else null
                                isFollowing || awaitingFollows -> followingState.error
                                else -> page.error
                            },
                            selectedKey={ selections[route.key] },onChannel={openChannel(it)},
                            onCategory={navigate(Route("category",it.id,it.name,it.imageUrl))},
                            onVideo={openVideo(it)},onVideoOptions={menuVideo=it},
                            onRetry={ if(inFavorites) statusRequest++ else if(isFollowing || awaitingFollows) refreshFollowing() else { if (!page.hasMore) pager.reset(); loadMore() } },
                            onFocused={selections[route.key]=it},
                            hasMore=!isFollowing && !awaitingFollows && page.hasMore,onLoadMore={loadMore()},limitReached=!isFollowing && page.limitReached,
                            categoryArt=route.categoryArt,
                            searchQuery=route.value.takeIf { route.kind == "search" }, searchFilter=searchFilter,
                            searchFailures=searchFailures, onSearchRetry={
                                if (search?.state?.value?.page?.loading == false) retrySearch++
                            },
                            searchFallbackFocus=searchFieldFocus.takeIf { route.kind == "search" },
                            animationsEnabled=settings.animationsEnabled,
                            loadLatestVideo=if (isFollowing) ({ login -> repository.videos(login).firstOrNull() }) else null,
                            guestLimited=!authState.loggedIn && route.kind in setOf("streams","category","categories","channel","clips"),
                            revision=page.revision + catalogEntryGeneration,
                            previewEnabled=settings.cardPreviewEnabled, previewSoundEnabled=settings.previewSoundEnabled,
                            resolvePreview={ liveSources.preview(it.login) },
                            allowFocusRestore=menuVideo == null && localRows?.isEmpty() != true && !headerSelected && (!railOwnsFocus || !userNavigated) && (route.kind!="search" || route.value.isNotBlank() && !searchFiltersFocused),
                            onChannelDetails={navigate(Route("channel",it.login,it.name))})
                        }
                    } }
                }
            }
        }
        }
        FollowNotifications(followingMonitor, enabled=settings.followNotificationsEnabled && authState.loggedIn,
            eligible=watching?.kind in setOf("live", "vod"), soundEnabled=settings.notificationSoundEnabled,
            animationsEnabled=settings.animationsEnabled, loadLiveMessage={ repository.liveMessage(it) },
            blocked=!appForeground || settingsOpen || aboutOpen || accountOpen || watching!=null && playerControlsVisible,
            currentLogin=watching?.login ?: railChannelPreview?.login,
            modifier=Modifier.align(Alignment.TopCenter).padding(top=20.dp))
        if(route.kind!="home" && settings.showClock && watching==null && !settingsOpen && !aboutOpen && !accountOpen)
            TvClock(settings, Modifier.align(Alignment.TopEnd).padding(end=28.dp,top=18.dp))
        if(settingsOpen && !aboutOpen && !accountOpen) Box(Modifier.fillMaxSize().background(TvColors.Background)) {
            catalogState.SaveableStateProvider("settings-panel") {
                SettingsScreen(settings,onSave={settingsStore.save(it)},onBack={closeSettings()},
                    onAccount={accountOpen=true},onAbout={aboutOpen=true},
                    accountProfile=accountProfile, accountDisplayName=authState.displayName.takeIf { authState.loggedIn }, onNotificationExampleSound={scope.launch { playLiveNotificationSound() }})
            }
        }
        if(accountOpen) Box(Modifier.fillMaxSize().background(TvColors.Background)) {
            BackHandler { accountOpen=false }
            AccountScreen(auth, settings.animationsEnabled, onBack={accountOpen=false}, profile=accountProfile)
        }
        if(aboutOpen) Box(Modifier.fillMaxSize().background(TvColors.Background)) {
            BackHandler { aboutOpen=false }
            AuthorScreen(onBack={aboutOpen=false})
        }
        menuVideo?.let { video ->
            val isSaved = saved.any { it.id == video.id }
            RecordingOptions(video, playbackPositions[video.id] ?: 0L, recent.any { it.id == video.id }, isSaved,
                onPlay={ openVideo(video, it) },
                onSave={
                    val added = later.toggle(video)
                    if (added || isSaved) libraryChanged(video.takeIf { isSaved }, RecordingList.Later)
                    added || isSaved
                },
                onHide={
                    // Removing the card never resets position or playback speed.
                    shelf.update(video, 0)
                    libraryChanged(video, RecordingList.Continue)
                },
                onChannel={
                    menuVideo=null
                    if (route.kind != "channel" || route.value != video.channelLogin)
                        navigate(Route("channel", video.channelLogin, video.channelLogin))
                },
                onClose={menuVideo=null})
        }
        }
    }
}

@Composable private fun Viewing(target:Watching,repository:TwitchRepository,store:SettingsStore,identity:String,shelf:ContinueWatching,onChannelPage:()->Unit,resolveLive:suspend (String,Boolean)->LiveSource,onBack:()->Unit,
    onControlsVisibleChanged:(Boolean)->Unit) {
    val context=LocalContext.current
    val skipCommercials = LocalSkipCommercials.current
    val session=remember { PlaybackSession(context, skipCommercials = skipCommercials) }
    val resume = remember(target) { target.resume }
    val lifecycleOwner=LocalLifecycleOwner.current
    var metadata by remember(target.id) { mutableStateOf(target.channel) }
    LaunchedEffect(target.login, lifecycleOwner) {
        if (target.login.isNotBlank()) lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                try { metadata = repository.channel(target.login) }
                catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
                if (target.kind != "live") break
                delay(60_000)
            } while (true)
        }
    }
    val chat=remember { ChatClient() }
    val settings by store.state.collectAsStateWithLifecycle()
    var chatPreviewEnabled by remember { mutableStateOf<Boolean?>(null) }
    val chatNeeded = chatPreviewEnabled ?: settings.chatEnabled
    val currentChatEnabled by rememberUpdatedState(chatNeeded)
    var resolving by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var denied by remember { mutableStateOf(false) }
    val access by remember(session) { session.state.map { it.vodAccess }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = null)
    val liveUrlRejected by remember(session) { session.state.map { it.liveUrlRejected }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(initialValue = false)
    var retry by remember { mutableIntStateOf(0) }
    val positions=remember(identity) { PlaybackHistory(context,identity) }
    val storyboards=remember { VodStoryboardRepository() }
    fun savePosition() {
        // A failed prepare or a quick Back on "С начала" must not erase the old resume point.
        if (target.kind == "vod" && session.player.currentPosition == 0L &&
            session.player.playbackState != androidx.media3.common.Player.STATE_READY &&
            session.player.playbackState != androidx.media3.common.Player.STATE_ENDED) return
        session.resumePoint()?.let { target.resume = it }
        if(target.kind!="live" && session.player.mediaItemCount>0) {
            val position=PlaybackPolicy.positionToSave(session.player.currentPosition, session.player.duration,
                session.player.playbackState == androidx.media3.common.Player.STATE_ENDED)
            positions.save(target.kind,target.id,position)
            target.video?.let { shelf.update(it,position) }
        }
    }
    DisposableEffect(session,lifecycleOwner) {
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_STOP -> { savePosition();session.onBackground();chat.close() }
                Lifecycle.Event.ON_START -> { session.onForeground();if(target.kind=="live" && currentChatEnabled) chat.connect(target.login) }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(session) { onDispose {
        savePosition()
        chat.release();session.release()
    } }
    LaunchedEffect(session, lifecycleOwner) {
        if (target.kind != "live") lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(15_000); if (session.player.isPlaying) savePosition() }
        }
    }
    LaunchedEffect(target.login, chatNeeded) {
        if(target.kind=="live" && chatNeeded && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) chat.connect(target.login) else chat.close()
    }
    LaunchedEffect(target,retry) {
        val requestStartedAtMs = SystemClock.elapsedRealtime()
        resolving=true;error=null;denied=false
        try {
            val variants = if(target.kind=="clip") repository.resolveClipVariants(target.id) else emptyList()
            val live = if (target.kind == "live") resolveLive(target.id, retry == 0) else null
            val url = live?.url ?: when (target.kind) {
                "clip" -> variants.first().url
                else -> repository.resolveVideo(target.id)
            }
            val restart = resume.takeIf { retry == 0 || session.player.mediaItemCount == 0 ||
                (target.kind == "vod" && target.resume?.positionMs == 0L && session.player.currentPosition == 0L) }
            session.play(url,"${target.kind}:${target.id}",target.kind=="live",restart?.positionMs ?: positions.read(target.kind,target.id),
                requestStartedAtMs=requestStartedAtMs, progressiveVariants=variants, initialPlayWhenReady=resume?.playWhenReady ?: true,
                liveSource = live)
            if (target.kind == "vod") session.setPlaybackSpeed(positions.readSpeed(target.id))
            if(!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))session.onBackground()
        } catch(cancel:CancellationException){throw cancel}
        catch(e:Exception){
            denied = target.kind == "vod" && e is TwitchException && e.reason == TwitchError.ACCESS_DENIED
            error=if(e is TwitchException)e.message else "Не удалось подключиться. Проверьте сеть и повторите."
        }
        finally{resolving=false}
    }
    val renew = !resolving && error == null && (shouldRefreshVod(access, retry) ||
        (target.kind == "live" && liveUrlRejected))
    LaunchedEffect(renew) {
        // The collected snapshot can lag a just-prepared player by one frame.
        if (renew && (target.kind != "live" || session.state.value.liveUrlRejected)) {
            savePosition()
            resolving = true
            retry++
        }
    }
    val inaccessible = denied || (!resolving && error == null && access != null && !renew)
    val replay = if (target.kind == "vod" && chatNeeded && !resolving && error == null && access == null)
        rememberVodChat(target.id, session, repository) else ReplayChat(emptyList(), "replay_loading")
    BackHandler(enabled=resolving||error!=null||inaccessible||renew){onBack()}
    val poster = target.channel?.imageUrl ?: target.video?.imageUrl.orEmpty()
    if(inaccessible) RecordingAccess(target.id, target.title, denied || access == VodAccess.RESTRICTED, onBack)
    else if(error!=null) MessageScreen("Видео недоступно",error!!,"Повторить"){retry++}
    else if(resolving||renew) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
        PlaybackArtwork(poster, Modifier.matchParentSize())
        ConnectingLabel()
    }
    else PlayerScreen(session,if(target.kind=="live") metadata?.title?.takeIf { it.isNotBlank() } ?: target.title else target.title,target.subtitle,{ savePosition(); onBack() },
        chatContent=when (target.kind) {
            "live" -> { previewSettings -> LiveChatPanel(chat, previewSettings) }
            "vod" -> { previewSettings -> ChatPanel(replay.messages, previewSettings, status=replay.status) }
            else -> null
        },
        settings=settings,onSettingsChange={store.save(it)},
        isVod=target.kind=="vod", onSpeedChange={positions.saveSpeed(target.id,it)},
        loadStoryboard=if(target.kind=="vod") ({storyboards.load(target.id)}) else null,
        channelName=metadata?.name ?: target.subtitle,
        avatarUrl=metadata?.avatarUrl.orEmpty().ifBlank { target.channel?.avatarUrl.orEmpty() }, posterUrl=poster,
        category=if(target.kind=="live") metadata?.category.orEmpty() else "",
        viewers=if(target.kind=="live") metadata?.viewers else null,
        onChatPreview={chatPreviewEnabled=it},onRetry={savePosition();retry++},
        onControlsVisibleChanged=onControlsVisibleChanged,onOpenChannel={ savePosition(); onChannelPage() })
}

@Composable private fun MessageScreen(title:String,message:String,action:String?,autoFocus:Boolean=true,onAction:()->Unit) {
    val first=remember { FocusRequester() }
    LaunchedEffect(autoFocus) { if(autoFocus) first.requestFocus() }
    Column(Modifier.fillMaxSize().padding(40.dp),verticalArrangement=Arrangement.spacedBy(24.dp)) {
        Text(title,fontSize=28.sp,color=TvColors.Text);Text(message, modifier=if(action == null) Modifier.focusRequester(first).focusable() else Modifier,
            color=TvColors.Muted,fontSize=18.sp)
        if(action != null) TvAction(action,onAction,modifier=Modifier.focusRequester(first))
    }
}
