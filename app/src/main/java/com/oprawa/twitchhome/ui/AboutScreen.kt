package com.oprawa.twitchhome.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import androidx.tv.material3.Text
import com.oprawa.twitchhome.BuildConfig
import com.oprawa.twitchhome.R
import com.oprawa.twitchhome.update.ReleaseMonitor
import com.oprawa.twitchhome.update.releaseNotes

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalReleaseMonitor = staticCompositionLocalOf<ReleaseMonitor?> { null }

@Composable
internal fun WhatsNew(tag: String? = null, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val installed = BuildConfig.VERSION_NAME
    val focus = remember { FocusRequester() }
    val notes by produceState<List<String>?>(null, tag) {
        value = releaseNotes(context, installed, tag) ?: emptyList()
    }
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { focus.requestFocus() }
    SettingsDetailPage("Что нового в ${tag?.removePrefix("v") ?: installed.removeSuffix("-dev")}") {
        Column(Modifier.fillMaxWidth().background(TvColors.Surface, TvShapes.Panel).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val rows = notes
            when {
                rows == null -> Text("Загружаем описание…", color = TvColors.Muted, fontSize = 18.sp)
                rows.isEmpty() -> Text("Описание недоступно. Его можно открыть по QR-коду на экране обновлений.",
                    color = TvColors.Muted, fontSize = 18.sp)
                else -> rows.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("•", color = TvColors.Link, fontSize = 20.sp)
                        Text(line, color = TvColors.Text, fontSize = 18.sp, lineHeight = 24.sp)
                    }
                }
            }
        }
        TvAction("Назад", onBack, Modifier.focusRequester(focus))
    }
}

private enum class LicenseDocument(val title: String, val asset: String) {
    Notices("Сторонние компоненты", "THIRD_PARTY_NOTICES.txt"),
    License("Лицензия приложения", "LICENSE.txt"),
}

@Composable
fun AuthorScreen(onBack: () -> Unit) {
    var document by remember { mutableStateOf<LicenseDocument?>(null) }
    var lastDocument by remember { mutableStateOf<LicenseDocument?>(null) }
    var checking by remember { mutableStateOf(false) }
    val updateFocus = remember { FocusRequester() }
    val notesFocus = remember { FocusRequester() }
    var reading by remember { mutableStateOf(false) }
    var returnToNotes by remember { mutableStateOf(false) }
    val monitor = LocalReleaseMonitor.current
    val noticesFocus = remember { FocusRequester() }
    val licenseFocus = remember { FocusRequester() }
    if (checking) {
        ReleaseScreen { checking = false }
        return
    }
    if (reading) {
        WhatsNew { reading = false; returnToNotes = true }
        return
    }
    val opened = document
    BackHandler { if (opened != null) document = null else onBack() }
    if (opened != null) {
        val assets = LocalContext.current.assets
        val body by produceState<String?>(null, opened, assets) {
            value = withContext(Dispatchers.IO) {
                try {
                    assets.open(opened.asset).bufferedReader().use { it.readText() }
                } catch (_: IOException) {
                    "Не удалось открыть текст из приложения."
                }
            }
        }
        val displayed = remember(body, opened) {
            val text = body ?: "Открываем текст…"
            if (opened == LicenseDocument.Notices) formatComponentNotices(text) else AnnotatedString(text)
        }
        DocumentReader(opened.title, displayed) { document = null }
    } else {
        LaunchedEffect(Unit) {
            if (returnToNotes) {
                notesFocus.requestFocus()
                returnToNotes = false
            } else when (lastDocument) {
                null -> updateFocus.requestFocus()
                LicenseDocument.Notices -> noticesFocus.requestFocus()
                LicenseDocument.License -> licenseFocus.requestFocus()
            }
        }
        SettingsDetailPage("О приложении") {
            Row(
                Modifier.fillMaxWidth().background(TvColors.Surface, TvShapes.Panel).padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.ic_launcher_glitch), null,
                    Modifier.size(84.dp).background(TvColors.Accent, TvShapes.Panel))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Twitch · Oprawa TV", color = TvColors.Link, fontSize = 16.sp)
                    Text("Версия ${BuildConfig.VERSION_NAME}", color = TvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                    Text(monitor?.available?.let { "Доступно обновление до версии $it" }
                        ?: if (monitor?.enabled == true) "Проверяем обновления при запуске раз в сутки."
                        else "Проверить обновления можно вручную.",
                        color = TvColors.Muted, fontSize = 18.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction("Проверить обновления", {
                    lastDocument = null
                    checking = true
                }, Modifier.focusRequester(updateFocus))
                TvAction("Что нового", { reading = true }, Modifier.focusRequester(notesFocus))
                if (monitor != null) {
                    TvAction("Автопроверка · " + if (monitor.enabled) "Вкл." else "Выкл.", monitor::toggle)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction(LicenseDocument.Notices.title, {
                    lastDocument = LicenseDocument.Notices
                    document = lastDocument
                }, Modifier.focusRequester(noticesFocus))
                TvAction(LicenseDocument.License.title, {
                    lastDocument = LicenseDocument.License
                    document = lastDocument
                }, Modifier.focusRequester(licenseFocus))
            }
            TvAction("Назад", onBack)
        }
    }
}

private val notesHeading = Regex("""^ {0,3}#{1,6}\s+(.+?)(?:\s+#+)?\s*$""")
private val notesBullet = Regex("""^(\s*)[-+*]\s+""")
private val notesLink = Regex("""!?\[([^\]\r\n]+)\]\(((?:[^()\r\n]|\([^()\r\n]*\))*)\)""")
private val notesEmphasis = Regex("""(\*\*|__|`)(.+?)\1""")

internal fun formatComponentNotices(markdown: String): AnnotatedString = buildAnnotatedString {
    val heading = SpanStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
    val secondary = SpanStyle(color = TvColors.Muted, fontSize = 16.sp)
    val sources = mutableListOf<Pair<String, String>>()
    var sourceHeading = "Источники"
    fun plain(text: String) = notesEmphasis.replace(text) { it.groupValues[2] }
    fun separate() { if (length > 0) append("\n\n") }
    markdown.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
        val cells = if (line.startsWith('|') && line.endsWith('|')) {
            line.removeSurrounding("|").split('|').map { plain(it.trim()) }
        } else emptyList()
        when {
            cells.size == 4 && cells[0] == "Компонент" -> {
                separate()
                withStyle(secondary) { append(cells.take(3).joinToString(" · ")) }
                sourceHeading = cells[3]
            }
            cells.size == 4 && cells.all { it.startsWith("---") } -> Unit
            cells.size == 4 -> {
                separate()
                withStyle(heading) { append(cells[0]) }
                append("\n" + cells[1] + "\n")
                withStyle(secondary) { append(cells[2]) }
                sources += cells[0] to cells[3]
            }
            else -> {
                separate()
                val title = notesHeading.matchEntire(line)?.groupValues?.get(1)
                if (title != null) withStyle(heading) { append(plain(title)) } else append(plain(line))
            }
        }
    }
    if (sources.isNotEmpty()) {
        separate()
        withStyle(heading) { append(sourceHeading) }
        sources.forEach { (component, links) ->
            separate()
            withStyle(heading) { append(component) }
            append('\n')
            val expanded = notesLink.replace(links) { "${it.groupValues[1]} · ${it.groupValues[2]}" }
            withStyle(secondary) { append(expanded.replace(", ", "\n")) }
        }
    }
}

@Composable
private fun DocumentReader(title: String, body: AnnotatedString, onBack: () -> Unit) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val line = with(LocalDensity.current) { 72.dp.roundToPx() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.fillMaxSize().background(TvColors.Background).padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, color = TvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .background(TvColors.Surface, TvShapes.Panel)
                .border(2.dp, if (focused) TvColors.Focus else TvColors.Border, TvShapes.Panel)
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val delta = when {
                        event.key == Key.DirectionUp && scroll.canScrollBackward -> -line
                        event.key == Key.DirectionDown && scroll.canScrollForward -> line
                        else -> return@onPreviewKeyEvent false
                    }
                    scope.launch { scroll.scrollTo(scroll.value + delta) }
                    true
                }
                .focusable()
                .padding(20.dp),
        ) {
            Text(body, Modifier.verticalScroll(scroll), color = TvColors.Text, fontSize = 18.sp, lineHeight = 26.sp)
        }
        TvAction("Назад", onBack)
    }
}
