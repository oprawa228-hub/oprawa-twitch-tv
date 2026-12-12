package com.oprawa.twitchhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.oprawa.twitchhome.data.Channel

internal enum class ChannelList(val value: String) {
    All(""), Live("live"), Favorites("favorites");

    companion object {
        fun from(value: String, signedIn: Boolean) = when {
            !signedIn || value == Favorites.value -> Favorites
            value == Live.value -> Live
            else -> All
        }
    }
}

@Composable
internal fun ChannelTabs(
    current: ChannelList, signedIn: Boolean, followed: Int, live: Int, favorites: Int,
    focusActive: Boolean, onSelect: (ChannelList) -> Unit, onSignIn: () -> Unit,
) {
    val activeFocus = remember { FocusRequester() }
    LaunchedEffect(focusActive, current) {
        if (focusActive) {
            withFrameNanos { }
            activeFocus.requestFocus()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=4.dp, top=16.dp, end=84.dp, bottom=4.dp)) {
        val compact = maxWidth < 610.dp || LocalDensity.current.fontScale > 1.15f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (!signedIn || !compact) Text("Каналы", Modifier.padding(end=9.dp), color=TvColors.Text,
                fontSize=if (compact) 19.sp else 23.sp, fontWeight=FontWeight.Bold, maxLines=1)
            if (signedIn) {
                CatalogTab("Все · $followed", current == ChannelList.All, activeFocus) { onSelect(ChannelList.All) }
                CatalogTab("В эфире · $live", current == ChannelList.Live, activeFocus) { onSelect(ChannelList.Live) }
            }
            CatalogTab("Избранное · $favorites", current == ChannelList.Favorites, activeFocus) {
                onSelect(ChannelList.Favorites)
            }
            if (!signedIn) {
                Spacer(Modifier.weight(1f))
                TvAction("Войти в Twitch", onSignIn)
            }
        }
    }
}

@Composable
internal fun EmptyFavorites(focus: Boolean, onSearch: () -> Unit) {
    val search = remember { FocusRequester() }
    LaunchedEffect(focus) {
        if (focus) {
            withFrameNanos { }
            search.requestFocus()
        }
    }
    Column(Modifier.fillMaxSize().padding(bottom=26.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(78.dp).background(Brush.linearGradient(listOf(TvColors.Accent.copy(alpha=.45f),
            TvColors.Accent.copy(alpha=.08f))), CircleShape), contentAlignment=Alignment.Center) {
            HomeGlyph(HomeIcon.Heart, TvColors.Link, 36.dp, filled = true)
        }
        Spacer(Modifier.height(18.dp))
        Text("Любимые каналы всегда рядом", fontSize=24.sp, fontWeight=FontWeight.Bold, color=TvColors.Text)
        Spacer(Modifier.height(8.dp))
        Text("Откройте канал и нажмите «В избранное». Он появится здесь и в боковом меню.",
            fontSize=15.sp, color=TvColors.Muted, textAlign=androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight=21.sp, modifier=Modifier.widthIn(max=480.dp))
        Spacer(Modifier.height(20.dp))
        TvAction("Найти канал", onSearch, Modifier.focusRequester(search))
    }
}

@Composable
internal fun FavoriteButton(saved: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier,
        shape = ButtonDefaults.shape(shape = TvShapes.Control),
        scale = ButtonDefaults.scale(focusedScale = 1f),
        colors = ButtonDefaults.colors(
            containerColor = if (saved) TvColors.Accent.copy(alpha=.25f) else TvColors.Raised,
            contentColor = if (saved) TvColors.Link else TvColors.Text,
            focusedContainerColor = TvColors.Focus, focusedContentColor = TvColors.Background,
        )) {
        HomeGlyph(HomeIcon.Heart, LocalContentColor.current, 18.dp, filled = saved)
        Spacer(Modifier.width(8.dp))
        Text(if(saved) "Убрать из избранного" else "В избранное",
            fontSize=16.sp, maxLines=1, overflow=TextOverflow.Ellipsis)
    }
}

internal fun nextFavoriteKey(channels: List<Channel>, id: String): String? {
    val index = channels.indexOfFirst { it.id == id }
    if (index < 0) return null
    return (channels.getOrNull(index + 1) ?: channels.getOrNull(index - 1))?.let { "channel:" + it.id }
}
