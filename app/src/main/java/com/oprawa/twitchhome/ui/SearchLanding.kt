package com.oprawa.twitchhome.ui

import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.oprawa.twitchhome.data.Category

@Composable
internal fun SearchLanding(
    terms: List<String>, categories: List<Category>,
    onSubmit: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit,
    onCategory: (Category) -> Unit, fieldFocus: FocusRequester,
    restoreCategory: String? = null,
    entryFocus: FocusRequester = remember { FocusRequester() },
) {
    val clear = remember { FocusRequester() }
    val poster = remember { FocusRequester() }
    val buttons = remember(terms) { terms.associateWith { FocusRequester() } }
    var confirming by remember { mutableStateOf(false) }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    var nextTerm by remember { mutableStateOf<String?>(null) }
    val large = LocalDensity.current.fontScale > 1.15f
    val hasHistory = terms.isNotEmpty()
    val games = categories.distinctBy { it.id }.take(if (hasHistory) 3 else if (large) 5 else 6)
    val restored = remember { FocusRequester() }
    LaunchedEffect(restoreCategory, games.map { it.id }) {
        if (restoreCategory != null && games.any { it.id == restoreCategory }) {
            withFrameNanos { }
            restored.requestFocus()
        }
    }
    LaunchedEffect(returnTo, nextTerm, terms, confirming) {
        if (confirming) return@LaunchedEffect
        val target = nextTerm?.let { buttons[it] } ?: returnTo ?: return@LaunchedEffect
        withFrameNanos { }
        target.requestFocus()
        nextTerm = null
        returnTo = null
    }
    fun dismiss() {
        confirming = false
        returnTo = clear
    }
    if (confirming) {
        val cancel = remember { FocusRequester() }
        Dialog(onDismissRequest = ::dismiss) {
            LaunchedEffect(Unit) { withFrameNanos { }; cancel.requestFocus() }
            Column(Modifier.widthIn(max=450.dp).background(TvColors.Surface,TvShapes.Panel)
                .border(1.dp,TvColors.Border,TvShapes.Panel).padding(25.dp),
                verticalArrangement = Arrangement.spacedBy(17.dp)) {
                Text("Очистить историю поиска?", color=TvColors.Text, fontSize=22.sp, fontWeight=FontWeight.Bold)
                Text("Удалятся все запросы этого профиля на устройстве.",color=TvColors.Muted,fontSize=16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvAction("Отмена", ::dismiss, Modifier.focusRequester(cancel))
                    TvAction("Очистить", { confirming = false; returnTo = fieldFocus; onClear() })
                }
            }
        }
    }
    Row(Modifier.fillMaxSize().padding(start=24.dp, end=28.dp, top=10.dp, bottom=16.dp),
        horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        if (hasHistory) Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min=41.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Недавние запросы", Modifier.weight(1f), fontSize=if(large) 16.sp else 18.sp,
                    fontWeight=FontWeight.Bold, color=TvColors.Text, maxLines=1, overflow=TextOverflow.Ellipsis)
                TvAction("Очистить историю", { confirming = true }, Modifier.focusRequester(clear)
                    .focusProperties {
                        left = buttons.getValue(terms.first())
                        if (games.isNotEmpty()) right = poster
                    })
            }
            Spacer(Modifier.height(9.dp))
            Text("Удерживайте OK, чтобы удалить запрос", color=TvColors.Muted, fontSize=13.sp, maxLines=1,
                overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                terms.forEachIndexed { index, term ->
                    key(term) {
                        var focused by remember { mutableStateOf(false) }
                        val ink = if (focused) TvColors.Background else TvColors.Text
                        Row(Modifier.fillMaxWidth().heightIn(min=43.dp).focusRequester(buttons.getValue(term))
                            .then(if (index == 0) Modifier.focusRequester(entryFocus) else Modifier)
                            .focusProperties { right = clear }
                            .searchTarget("Искать · $term", { focused=it }, onHold = {
                                nextTerm = terms.getOrNull(index + 1) ?: terms.getOrNull(index - 1)
                                if (nextTerm == null) returnTo = fieldFocus
                                onRemove(term)
                            }) { onSubmit(term) }
                            .background(if(focused) TvColors.Focus else TvColors.Surface, TvShapes.Control)
                            .padding(horizontal=13.dp, vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Canvas(Modifier.size(19.dp)) {
                                val u = size.width/24f
                                val line = Stroke(2*u,cap=StrokeCap.Round)
                                drawArc(ink,200f,292f,false,Offset(3*u,3*u),Size(18*u,18*u),style=line)
                                drawLine(ink, Offset(3*u,4*u), Offset(3*u,10*u),2*u,StrokeCap.Round)
                                drawLine(ink, Offset(3*u,10*u), Offset(8*u,10*u),2*u,StrokeCap.Round)
                                drawLine(ink,center,Offset(12*u,7*u),2*u,StrokeCap.Round)
                                drawLine(ink,center,Offset(16*u,14*u),2*u,StrokeCap.Round)
                            }
                            Text(term,Modifier.weight(1f),color=ink,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            HomeGlyph(HomeIcon.Next,ink,15.dp)
                        }
                    }
                }
            }
        }
        if(games.isNotEmpty()) Column(Modifier.weight(1f)) {
            Box(Modifier.heightIn(min=41.dp),contentAlignment=Alignment.CenterStart) {
                Text("Популярные категории", color=TvColors.Text, fontSize=19.sp, fontWeight=FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                games.forEachIndexed { index, game ->
                    key(game.id) {
                        var focused by remember { mutableStateOf(false) }
                        Column(Modifier.weight(1f)
                            .then(if(index==0) Modifier.focusRequester(poster) else Modifier)
                            .then(if(index==0 && !hasHistory) Modifier.focusRequester(entryFocus) else Modifier)
                            .then(if(restoreCategory==game.id) Modifier.focusRequester(restored) else Modifier)
                            .searchTarget("Категория · ${game.name}",{ focused=it }) { onCategory(game) }
                            .border(2.dp, if (focused) TvColors.Focus else Color.Transparent, TvShapes.Panel)
                            .background(if (focused) TvColors.Raised else Color.Transparent, TvShapes.Panel).padding(4.dp)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.75f).clip(TvShapes.Control)
                                .background(Brush.linearGradient(listOf(TvColors.Accent.copy(alpha=.36f), TvColors.Raised))),
                                contentAlignment=Alignment.Center) {
                                HomeGlyph(HomeIcon.Game,TvColors.Link,37.dp)
                                if(game.imageUrl.isNotBlank()) AsyncImage(game.imageUrl,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                            }
                            Text(game.name,Modifier.padding(horizontal=4.dp,vertical=7.dp),color=TvColors.Text,
                                fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=2,lineHeight=17.sp,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else if(!hasHistory) {
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                Text("Введите запрос или воспользуйтесь микрофоном",color=TvColors.Muted,fontSize=18.sp)
            }
        }
    }
}

@Composable
private fun Modifier.searchTarget(
    label: String, onFocus: (Boolean) -> Unit, onHold: (() -> Unit)? = null, onOpen: () -> Unit,
): Modifier {
    val tap by rememberUpdatedState(onOpen)
    val hold by rememberUpdatedState(onHold)
    var held by remember { mutableStateOf(false) }
    return onFocusChanged { onFocus(it.isFocused); if(!it.isFocused) held=false }
        .onPreviewKeyEvent {
            val k = it.nativeKeyEvent
            if (k.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != KeyEvent.KEYCODE_ENTER &&
                k.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
            if (k.action == KeyEvent.ACTION_DOWN && k.repeatCount == 0) held = false
            if (k.isLongPress || k.eventTime - k.downTime >= ViewConfiguration.getLongPressTimeout()) held = true
            if (k.action == KeyEvent.ACTION_UP) {
                if (!k.isCanceled) (if(held) hold ?: tap else tap).invoke()
                held = false
            }
            true
        }
        .pointerInput(label) { detectTapGestures(onLongPress={ (hold ?: tap).invoke() },onTap={tap()}) }
        .semantics {
            role=Role.Button
            contentDescription=label
            onClick { tap(); true }
            if(onHold != null) onLongClick("Удалить запрос") { hold?.invoke(); true }
        }
        .focusable()
}
