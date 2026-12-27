package com.oprawa.twitchhome.ui

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.oprawa.twitchhome.R
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.oprawa.twitchhome.chat.ChatMessage
import com.oprawa.twitchhome.BuildConfig
import com.oprawa.twitchhome.data.Channel
import com.oprawa.twitchhome.playback.LiveWait
import com.oprawa.twitchhome.settings.AppSettings
import com.oprawa.twitchhome.settings.ChatMode
import com.oprawa.twitchhome.settings.ClockPlacement
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onBack: () -> Unit,
    onAccount: (() -> Unit)? = null,
    onAbout: (() -> Unit)? = null,
    accountProfile: Channel? = null,
    onNotificationExampleSound: () -> Unit = {},
    accountDisplayName: String? = accountProfile?.name,
) {
    val editor = rememberSettingsEditorState()
    val first = remember { FocusRequester() }
    val target = editor.previewTarget()
    val page = editor.page
    val current = if (page == SettingsEditorPage.OVERVIEW) editor.overviewFocus else editor.focusedSetting
    var demoControls by remember(current, settings.controlsSeconds) { androidx.compose.runtime.mutableStateOf(true) }
    LaunchedEffect(current, settings.controlsSeconds) {
        if (current == "CONTROLS_TIME" && settings.controlsSeconds > 0) {
            delay(settings.controlsSeconds * 1_000L)
            demoControls = false
        }
    }
    val title = when (page) {
        SettingsEditorPage.OVERVIEW -> "Настройки"
        SettingsEditorPage.INTERFACE -> "Интерфейс"
        SettingsEditorPage.VIEWING -> "Плеер"
        SettingsEditorPage.NOTIFICATIONS -> "Уведомления"
        SettingsEditorPage.CLOCK -> "Часы"
        SettingsEditorPage.ABOUT -> "О приложении"
        SettingsEditorPage.OVERLAY -> "Чат поверх видео"
        SettingsEditorPage.THEATER -> "Кинотеатр"
    }
    val mode = when (target) {
        SettingsPreviewTarget.ANIMATIONS -> if (settings.chatEnabled) settings.chatMode else ChatMode.OVERLAY
        SettingsPreviewTarget.OVERLAY -> ChatMode.OVERLAY
        SettingsPreviewTarget.THEATER -> ChatMode.THEATER
        else -> settings.chatMode
    }
    val example = mode != settings.chatMode
    val profile = settings.copy(chatMode = mode)
    val wideText = LocalDensity.current.fontScale > 1.15f
    val entry = page == SettingsEditorPage.OVERVIEW || current in listOf("CLOCK", "OVERLAY", "THEATER")
    BackHandler { if (!editor.back()) onBack() }
    Column(Modifier.fillMaxSize().background(TvColors.Background)
        .padding(horizontal = 38.dp, vertical = if (wideText) 18.dp else 29.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = if(wideText) 12.dp else 21.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(TvColors.Raised, CircleShape), contentAlignment = Alignment.Center) {
                Text("←", color = TvColors.Text, fontSize = 19.sp)
            }
            Text(title, Modifier.weight(1f), color = TvColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(if (example) "Пример режима" else "Предпросмотр", color = TvColors.Muted, fontSize = 15.sp)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(37.dp)) {
            Column(Modifier.weight(if(wideText) .46f else .415f).fillMaxHeight()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    ChatSettingsControls(settings, onSave, first, state = editor,
                        onAccount = onAccount, onAbout = onAbout, accountName = accountDisplayName,
                        onNotificationSound = onNotificationExampleSound)
                }
                Row(Modifier.padding(start=5.dp, top=10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    SettingsKey(if (entry) "OK" else "← →")
                    Text(if (entry) "Открыть" else "Изменить", color = TvColors.Muted, fontSize = 13.sp)
                    SettingsKey("↩")
                    Text("Назад", color = TvColors.Muted, fontSize = 13.sp)
                }
            }
            Column(Modifier.weight(if(wideText) .54f else .585f).fillMaxHeight()) {
                SettingsExampleStage(
                    exposeBanner = (target == SettingsPreviewTarget.NOTIFICATIONS && settings.followNotificationsEnabled) ||
                        (target == SettingsPreviewTarget.BREAKS && settings.skipCommercials)
                ) {
                    when (target) {
                        SettingsPreviewTarget.ACCOUNT -> AccountSettingsPreview(accountDisplayName, accountProfile?.avatarUrl)
                        SettingsPreviewTarget.ABOUT -> BrandPreview()
                        SettingsPreviewTarget.CATALOG -> CatalogSettingsPreview(settings)
                        SettingsPreviewTarget.BREAKS -> {
                            Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
                                SettingsPreview(profile, showControls = false)
                            }
                            if (settings.skipCommercials) {
                                val width = if (profile.theaterEnabled) 1f - ChatLayout.theaterWidthFraction else 1f
                                val motion = rememberPreviewMotionEnabled(profile.animationsEnabled)
                                Box(Modifier.fillMaxHeight().fillMaxWidth(width).align(Alignment.CenterStart)) {
                                    CornerLiveWait(profile.copy(animationsEnabled = motion), LiveWait.COMMERCIAL)
                                }
                            }
                        }
                        SettingsPreviewTarget.NOTIFICATIONS -> NotificationSettingsPreview(settings)
                        else -> SettingsPreview(profile, showControls = current == "CHAT_MODE" || current == "VIEWING" ||
                            (current == "CONTROLS_TIME" && demoControls))
                    }
                }
                val desc = previewDescription(target, current, profile, accountDisplayName)
                val details = if (example) "Сейчас выбран режим «${chatModeLabel(settings.chatMode)}». " else ""
                Text(buildAnnotatedString {
                    append(desc.title)
                    if (desc.value.isNotBlank()) withStyle(SpanStyle(color = Color(0xff8ce8ce))) { append(" · " + desc.value) }
                }, color = TvColors.Text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = if(wideText) 9.dp else 15.dp, bottom = 6.dp))
                Text(details + desc.detail, color = TvColors.Muted, fontSize = 14.sp, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun SettingsKey(text: String) {
    Text(text, color = TvColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.border(1.dp, TvColors.Muted.copy(alpha=.6f), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp))
}

private data class Description(val title:String, val value:String, val detail:String)
private fun previewDescription(target: SettingsPreviewTarget, key: String?, s: AppSettings, account: String?) =
    when (target) {
        SettingsPreviewTarget.ACCOUNT -> Description("Аккаунт Twitch", account ?: "Гость",
            if (account == null) "Откройте QR-код и подтвердите вход на телефоне, чтобы видеть свои подписки и записи."
            else "Подписки и записи доступны. Откройте раздел, чтобы управлять входом.")
        SettingsPreviewTarget.CATALOG -> Description(if (key == "CARD_PREVIEW") "Предпросмотр эфиров" else "Интерфейс",
            previewModeLabel(s), if (key == "CARD_PREVIEW") {
                if (s.cardPreviewEnabled) "Задержите фокус на эфире для просмотра. В примере звук обозначен значком."
                else "На выделенной карточке остаётся обложка эфира."
            } else "Предпросмотр трансляций, анимации и часы на главной и в плеере.")
        SettingsPreviewTarget.ANIMATIONS -> Description("Анимации", enabledLabel(s.animationsEnabled),
            "Посмотрите, как появляются сообщения в чате. Без анимаций пример останется неподвижным.")
        SettingsPreviewTarget.BREAKS -> Description("Пропуск рекламы", enabledLabel(s.skipCommercials),
            if (s.skipCommercials) "Пропускаем рекламу с меткой Twitch. Если видео ещё нет, появится «Рекламная пауза». Эфир вернётся сам."
            else "В эфире и предпросмотре показываем все вставки Twitch со звуком, если он включён.")
        SettingsPreviewTarget.CLOCK -> Description("Часы", if (s.showClock) clockStyleLabel(s.clockStyle) else "Скрыты",
            when {
                !s.showClock -> "Включите часы для просмотра стиля и положения."
                s.clockPlacement == ClockPlacement.CHAT && !s.chatEnabled -> "Чат выключен, поэтому часы видны на видео."
                else -> "Положение в плеере — " + clockPlacementLabel(s.clockPlacement).lowercase() + "."
            })
        SettingsPreviewTarget.NOTIFICATIONS -> Description("Уведомления", enabledLabel(s.followNotificationsEnabled),
            if (s.followNotificationsEnabled) "В плеере появится сообщение о старте эфира подписки. Нужен вход в Twitch."
            else "Уведомления скрыты. Звук сработает только при включённых уведомлениях.")
        SettingsPreviewTarget.VIEWING -> if (key == "CONTROLS_TIME")
            Description("Скрывать кнопки", controlsTimeLabel(s.controlsSeconds),
                "Таймер работает только во время просмотра. На паузе, в меню и при перемотке кнопки остаются на экране.")
        else Description("Режим чата", chatModeLabel(s.chatMode),
            "Чат поверх видео или в боковой колонке. Настройки оформления хранятся отдельно.")
        SettingsPreviewTarget.OVERLAY, SettingsPreviewTarget.THEATER -> {
            val selection = SettingsChoice.entries.find { it.name == key }?.let { SettingsSelection(s, s.chatMode, it) }
            val value = if (selection == null) "" else selection.options[selection.selectedIndex].label
            Description(selection?.title ?: chatModeLabel(s.chatMode), value, when {
                s.theaterEnabled -> "Видео занимает 80% экрана. Чат расположен справа."
                key == "OPACITY" -> "Плотность фона чата — ${(s.chatOpacity*100).toInt()}%."
                else -> "Меняйте размер, положение и фон чата поверх видео."
            })
        }
        SettingsPreviewTarget.ABOUT -> Description("Twitch · Oprawa TV", BuildConfig.VERSION_NAME,
            "Независимый клиент Twitch для Android TV. Установка обновлений и лицензии.")
    }

@Composable
internal fun SettingChoice(label: String, value: String, modifier: Modifier = Modifier,
    canStepLeft: Boolean = true, canStepRight: Boolean = true,
    onFocused: () -> Unit = {}, change: (Int) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
        .onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            when (key.keyCode) {
                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val left = key.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT
                    if (key.action == AndroidKeyEvent.ACTION_DOWN && key.repeatCount == 0 &&
                        (if (left) canStepLeft else canStepRight)) change(if (left) -1 else 1)
                    true
                }
                AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (key.action == AndroidKeyEvent.ACTION_UP && !key.isCanceled) change(if(canStepRight) 1 else -1)
                    true
                }
                else -> false
            }
        }
        .semantics(mergeDescendants = true) {
            contentDescription = "$label: $value"
            onClick { change(if (canStepRight) 1 else -1); true }
            customActions = buildList {
                if (canStepLeft) add(CustomAccessibilityAction("Предыдущее значение") { change(-1); true })
                if (canStepRight) add(CustomAccessibilityAction("Следующее значение") { change(1); true })
            }
        }
        .focusable()
        .background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(12.dp))
        .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 20.sp, maxLines = 2,
            color = if (focused) TvColors.Background else TvColors.Text)
        val arrowInk = TvColors.Background
        val displayedValue = buildAnnotatedString {
            if (focused) withStyle(SpanStyle(color = if (canStepLeft) arrowInk else arrowInk.copy(alpha = .28f))) {
                append("‹  ")
            }
            append(value)
            if (focused) withStyle(SpanStyle(color = if (canStepRight) arrowInk else arrowInk.copy(alpha = .28f))) {
                append("  ›")
            }
        }
        Text(displayedValue, Modifier.widthIn(max = 158.dp), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2,
            color = if (focused) TvColors.Background else TvColors.Muted)
    }
}

@Composable
internal fun SettingsPageLink(label: String, modifier: Modifier = Modifier,
    summary: String? = null, expanded: Boolean? = null, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().heightIn(min = 46.dp)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
        .onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (key.keyCode in setOf(AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)) {
                if (key.action == AndroidKeyEvent.ACTION_UP && !key.isCanceled) onClick()
                true
            } else false
        }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = if (summary == null) label else "$label: $summary"
            onClick { onClick(); true }
        }
        .focusable()
        .background(if (focused) TvColors.Focus else Color.Transparent, RoundedCornerShape(12.dp))
        .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val ink = if(focused) TvColors.Background else TvColors.Text
        val symbol = when(label) {
            "Аккаунт" -> PlayerGlyph.CHANNEL
            "Интерфейс" -> PlayerGlyph.SETTINGS
            "Плеер" -> PlayerGlyph.PLAY
            "Кинотеатр" -> PlayerGlyph.THEATER
            "Поверх видео" -> PlayerGlyph.CHAT
            "Уведомления" -> PlayerGlyph.SOUND
            "Часы" -> PlayerGlyph.CLOCK
            else -> PlayerGlyph.QUALITY
        }
        Box(Modifier.size(21.dp), contentAlignment=Alignment.Center) { PlayerGlyph(symbol,ink) }
        Text(label, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 20.sp, maxLines = 2,
            fontWeight=FontWeight.SemiBold,color=ink)
        if (summary != null) Text(summary, Modifier.widthIn(max = 145.dp),
            fontSize=14.sp, lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis,
            color = if(focused) TvColors.Background else TvColors.Muted)
        Text(when (expanded) { true -> "⌃"; false -> "⌄"; null -> "›" },
            modifier = Modifier.clearAndSetSemantics { }, fontSize = 21.sp,
            color = if (focused) TvColors.Background else TvColors.Muted)
    }
}

@Composable
private fun SettingsExampleStage(exposeBanner: Boolean, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).border(1.dp, TvColors.Raised, shape)
        .then(if (exposeBanner) Modifier else Modifier.clearAndSetSemantics { }), contentAlignment = Alignment.Center) {
        val factor = maxWidth.value / 960f
        Box(Modifier.requiredSize(960.dp, 540.dp).graphicsLayer { scaleX = factor; scaleY = factor }
            .background(Color.Black), content = content)
    }
}

@Composable
private fun BackgroundFrame(city:Boolean = false) {
    Image(painterResource(if (city) R.drawable.preview_city else R.drawable.preview_race), null,
        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.35f),
        Color.Transparent, Color.Transparent, Color.Black.copy(.88f)))))
}

@Composable
private fun SettingsPreview(settings:AppSettings, showControls:Boolean) {
    val theater = settings.theaterEnabled
    var tick by remember { mutableIntStateOf(0) }
    val motion = rememberPreviewMotionEnabled(settings.animationsEnabled)
    LaunchedEffect(motion, settings.chatEnabled) {
        if (motion && settings.chatEnabled) while (true) { delay(2100); tick++ }
    }
    val samples = listOf("solar" to "Кто с телевизора?", "mike" to "Какая атмосфера!",
        "eva" to "Привет, чат!", "t0ster" to "Вот это кадр", "maxim" to "Красота!", "rio" to "Левее!",
        "dash" to "Да ладнооо", "nikki" to "В клипы!", "reiko" to "Музыка просто топ", "cactus" to "Ещё круг?")
    val messages = remember(tick) {
        (tick until tick+15).map { i ->
            val sample = samples[i % samples.size]
            ChatMessage("preview-$i", sample.first, sample.second,
                listOf("#bf94ff", "#62f5c6", "#ffb16b", "#93c7ff")[i % 4])
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(if (theater) 1f-ChatLayout.theaterWidthFraction else 1f)) {
            Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(16f/9f)) { BackgroundFrame() }
            if (settings.clockPlacement == ClockPlacement.VIDEO || !settings.chatEnabled)
                TvClock(settings, Modifier.align(Alignment.TopEnd).padding(ChatLayout.inset))
            if (showControls) {
                Box(Modifier.fillMaxSize().playbackShade())
                PreviewHud(settings, Modifier.align(Alignment.BottomCenter))
            }
            if (settings.overlayEnabled) {
                val inset = ChatLayout.inset
                BoxWithConstraints(Modifier.fillMaxSize().padding(start = inset, end = inset,
                    top = if (showControls) 92.dp else if (settings.showClock && settings.clockPlacement == ClockPlacement.VIDEO) 57.dp else inset,
                    bottom = if (showControls) 190.dp else inset)) {
                    val spec = if (motion) tween<androidx.compose.ui.unit.Dp>(220) else snap()
                    val targetWidth = minOf(960.dp * ChatLayout.overlayWidth(settings), maxWidth)
                    val targetHeight = minOf(540.dp * ChatLayout.overlayHeight(settings), maxHeight)
                    val alignment = ChatLayout.alignment(settings.chatPosition)
                    val right = alignment == Alignment.TopEnd || alignment == Alignment.BottomEnd
                    val bottom = alignment == Alignment.BottomStart || alignment == Alignment.BottomEnd
                    val x by animateDpAsState(if (right) maxWidth - targetWidth else 0.dp, spec, label = "chat-x")
                    val y by animateDpAsState(if (bottom) maxHeight - targetHeight else 0.dp, spec, label = "chat-y")
                    val width by animateDpAsState(targetWidth, spec, label = "chat-width")
                    val height by animateDpAsState(targetHeight, spec, label = "chat-height")
                    ChatPanel(messages, settings, Modifier.offset {
                        IntOffset(
                            x.coerceAtMost(maxWidth - width.coerceAtMost(maxWidth)).roundToPx(),
                            y.coerceAtMost(maxHeight - height.coerceAtMost(maxHeight)).roundToPx()
                        )
                    }.width(width).height(height))
                }
            }
        }
        if (theater) ChatPanel(messages, settings, Modifier.align(Alignment.CenterEnd)
            .fillMaxWidth(ChatLayout.theaterWidthFraction).fillMaxHeight())
    }
}

@Composable
private fun PreviewHud(s:AppSettings, modifier:Modifier) {
    val size = if (s.theaterEnabled) 39.dp else 44.dp
    val capsule = Modifier.background(Color(0xD4111215), CircleShape).padding(5.dp)
    @Composable fun button(glyph: PlayerGlyph, active: Boolean = false, badge: String? = null) {
        PlayerAction("", icon = glyph, active = active, iconSize = size, badge = badge, displayOnly = true) {}
    }
    Column(modifier.padding(horizontal = if (s.theaterEnabled) 28.dp else 38.dp).padding(bottom = 8.dp)) {
        Text("gearshift  ·  Forza Horizon 5", color=TvColors.Text, fontSize=17.sp)
        Text("Дрифт до рассвета", color=TvColors.Text, fontWeight=FontWeight.Bold, fontSize=26.sp, modifier=Modifier.padding(top=7.dp))
        LiveProgress(12_400, true)
        Box(Modifier.fillMaxWidth().padding(top=12.dp)) {
            Row(capsule.align(Alignment.CenterStart),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                button(PlayerGlyph.CHANNEL)
                button(PlayerGlyph.CLOCK)
                button(PlayerGlyph.CHAT,s.overlayEnabled)
                button(PlayerGlyph.THEATER,s.theaterEnabled)
            }
            PlayerAction("", Modifier.align(Alignment.Center), icon=PlayerGlyph.PAUSE, prominent=true, displayOnly=true) {}
            Row(capsule.align(Alignment.CenterEnd),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                button(PlayerGlyph.QUALITY, badge="Авто")
                button(PlayerGlyph.SOUND)
                button(PlayerGlyph.SETTINGS)
            }
        }
        Text("Пауза", modifier=Modifier.align(Alignment.CenterHorizontally).padding(top=4.dp).heightIn(min=20.dp),
            color=TvColors.Text, fontSize=14.sp)
    }
}

@Composable
private fun PreviewButton(glyph: PlayerGlyph) {
    PlayerAction("", icon = glyph, displayOnly = true) {}
}

@Composable
private fun CatalogSettingsPreview(s:AppSettings) {
    Box(Modifier.fillMaxSize()) {
        BackgroundFrame(city=true)
        TvClock(s,Modifier.align(Alignment.TopEnd).padding(25.dp))
        Column(Modifier.fillMaxSize().padding(32.dp),verticalArrangement=Arrangement.Bottom) {
            Text("Ночь в Найт-Сити",color=TvColors.Text,fontSize=38.sp,fontWeight=FontWeight.Bold)
            Text("neonfox  ·  Cyberpunk 2077",color=TvColors.Text,fontSize=18.sp)
            Text("Сейчас в эфире",color=TvColors.Text,fontSize=22.sp,fontWeight=FontWeight.SemiBold,
                modifier=Modifier.padding(top=28.dp,bottom=12.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                repeat(3) { i ->
                    Box(Modifier.weight(1f).aspectRatio(16f/9f).clip(TvShapes.Panel)
                        .border(3.dp,if(i==0)TvColors.Focus else Color.Transparent,TvShapes.Panel)) {
                        BackgroundFrame(city=i==1)
                        if (i==0 && s.cardPreviewEnabled) Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                            PreviewButton(if (s.previewSoundEnabled) PlayerGlyph.SOUND else PlayerGlyph.MUTE)
                        }
                        Row(Modifier.align(Alignment.BottomStart).padding(10.dp)
                            .background(Color.Black.copy(.8f), TvShapes.Control).padding(horizontal=8.dp,vertical=4.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(8.dp).background(TvColors.Live,CircleShape))
                            Text(listOf("12,4 тыс.","18,6 тыс.","5,7 тыс.")[i],color=TvColors.Text,fontSize=14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationSettingsPreview(s:AppSettings) {
    Box(Modifier.fillMaxSize()) {
        BackgroundFrame()
        if(s.followNotificationsEnabled) LiveNotificationBanner(
            Channel(id="preview",login="neonfox",name="neonfox",title="Ночь в Найт-Сити",category="Cyberpunk 2077",
                imageUrl="",liveMessage="Начал трансляцию"),
            Modifier.align(Alignment.TopCenter).padding(24.dp).clearAndSetSemantics {
                contentDescription = "Пример уведомления о новом эфире"
            })
        if(s.followNotificationsEnabled) Box(Modifier.align(Alignment.BottomEnd).padding(28.dp)) {
            PreviewButton(if(s.notificationSoundEnabled) PlayerGlyph.SOUND else PlayerGlyph.MUTE)
        }
    }
}

@Composable
private fun AccountSettingsPreview(name:String?, avatar:String?) {
    Box(Modifier.fillMaxSize()) {
        BackgroundFrame(city=true)
        Column(Modifier.align(Alignment.BottomStart).padding(42.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (name!=null && !avatar.isNullOrBlank()) AsyncImage(avatar,null, Modifier.size(82.dp).clip(CircleShape))
            Text(name ?: "Гостевой режим",color=TvColors.Text,fontSize=39.sp,fontWeight=FontWeight.Bold)
            Text(if(name==null)"Эфиры и категории доступны без входа" else "Аккаунт Twitch подключён",
                color=TvColors.Text,fontSize=21.sp)
        }
    }
}

@Composable
private fun BrandPreview() {
    Image(painterResource(R.drawable.oprawa_banner), "Twitch · Oprawa TV",
        Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
}
