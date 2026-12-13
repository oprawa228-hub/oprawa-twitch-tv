package com.oprawa.twitchhome.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.oprawa.twitchhome.BuildConfig
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.oprawa.twitchhome.update.*
import java.io.File
import kotlinx.coroutines.*

private enum class Step { Lookup, Idle, Download, Check, Ready, Permission, Launch }
private data class Bytes(val done: Long, val total: Long?) {
    val fraction get() = total?.takeIf { it > 0 }?.let { (done.toFloat() / it).coerceIn(0f, 1f) }
    fun label(): String {
        fun mb(bytes: Long) = java.lang.String.format(java.util.Locale.forLanguageTag("ru"), "%.1f", bytes / 1048576.0)
        return if (fraction == null) "Скачано ${mb(done)} МБ"
        else "${(fraction!! * 100).toInt()}%  ·  ${mb(done)} из ${mb(total!!)} МБ"
    }
}

@Composable
internal fun ReleaseScreen(
    resume: ReadyUpdate? = null,
    check: (suspend () -> ReleaseCheck)? = null,
    download: (suspend (ReleaseCheck.Published, (Long, Long?) -> Unit) -> File)? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<ReleaseCheck?>(resume?.release) }
    var ready by remember { mutableStateOf<ReadyUpdate?>(null) }
    var stage by remember { mutableStateOf(if (resume == null) Step.Lookup else Step.Check) }
    var task by remember { mutableStateOf<Job?>(null) }
    var bytes by remember { mutableStateOf<Bytes?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var rejected by remember { mutableStateOf(false) }
    var permission by remember { mutableStateOf(UpdateInstaller.allowed(app)) }
    val mainFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val notesFocus = remember { FocusRequester() }
    val monitor = LocalReleaseMonitor.current
    var reading by remember { mutableStateOf(false) }
    var restoreNotesFocus by remember { mutableStateOf(false) }
    val release = (result as? ReleaseCheck.Published)?.takeIf { it.status == VersionStatus.UPDATE_AVAILABLE }
    val downloading = stage == Step.Download || stage == Step.Check
    val waiting = stage == Step.Launch || stage == Step.Permission

    fun leave() {
        if (downloading) {
            task?.cancel()
            stage = Step.Idle
            bytes = null
            return
        }
        if (waiting) return
        UpdateInstaller.forget(app)
        ready?.apk?.delete()
        onBack()
    }
    BackHandler { leave() }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        UpdateInstaller.forget(app)
        permission = UpdateInstaller.allowed(app)
        issue = if (!permission) "Разрешение не выдано. Вы можете вернуться к установке позже." else null
        stage = Step.Ready
    }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        permission = UpdateInstaller.allowed(app)
        stage = Step.Ready
        issue = "Установка не завершена. Можно попробовать ещё раз."
    }

    fun failed(error: Exception) {
        if (error is CancellationException) throw error
        rejected = error is UntrustedUpdate
        if (rejected || ready?.apk?.isFile == false) {
            ready?.apk?.delete()
            ready = null
        }
        stage = if (ready != null) Step.Ready else Step.Idle
        issue = when {
            rejected -> "Файл не прошёл проверку целостности, версии или подписи. Установка заблокирована."
            ready != null -> "Не удалось открыть системный экран. Проверьте разрешение на установку приложений в Android TV."
            else -> "Проверьте интернет и свободное место на устройстве. Затем повторите загрузку."
        }
    }

    fun acquire(target: ReleaseCheck.Published, saved: ReadyUpdate? = null) {
        stage = if (saved == null) Step.Download else Step.Check
        bytes = null
        issue = null
        rejected = false
        task = scope.launch {
            var temp: File? = saved?.apk
            try {
                val verified = if (saved != null) {
                    withContext(Dispatchers.IO) { UpdateInstaller.recheck(app, saved) }
                    saved
                } else {
                    val progress = { done: Long, total: Long? ->
                        if (isActive) bytes = Bytes(done, total)
                    }
                    val file = download?.invoke(target, progress)
                        ?: UpdateDownload.fetch(target, UpdateInstaller.directory(app), progress)
                    temp = file
                    stage = Step.Check
                    withContext(Dispatchers.IO) { UpdateInstaller.prepare(app, target, file) }
                }
                permission = UpdateInstaller.allowed(app)
                ready = verified
                temp = null
                stage = Step.Ready
            } catch (e: Exception) {
                failed(e)
            } finally {
                temp?.delete()
            }
        }
    }

    fun install(update: ReadyUpdate) {
        if (stage != Step.Ready) return
        issue = null
        permission = UpdateInstaller.allowed(app)
        stage = if (permission) Step.Launch else Step.Permission
        task = scope.launch {
            try {
                if (!permission) {
                    withContext(Dispatchers.IO) { UpdateInstaller.rememberPermissionRequest(app, update) }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        settings.launch(UpdateInstaller.permissionIntent(app))
                    } else {
                        UpdateInstaller.forget(app)
                        stage = Step.Ready
                    }
                } else {
                    val intent = withContext(Dispatchers.IO) { UpdateInstaller.installIntent(app, update) }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        installer.launch(intent)
                    } else stage = Step.Ready
                }
            } catch (e: Exception) {
                if (e !is CancellationException) UpdateInstaller.forget(app)
                failed(e)
            }
        }
    }

    LaunchedEffect(attempt) {
        if (resume != null && attempt == 0) {
            UpdateInstaller.forget(app)
            acquire(resume.release, resume)
        } else {
            result = check?.invoke() ?: monitor?.manual() ?: ReleaseChecker.check(BuildConfig.VERSION_NAME)
            stage = Step.Idle
        }
    }
    LaunchedEffect(stage, result) {
        if (!waiting) {
            withFrameNanos { }
            when {
                release != null -> mainFocus
                result != null && attempt > 0 -> retryFocus
                else -> backFocus
            }.requestFocus()
        }
    }

    if (reading) {
        WhatsNew(release?.tag) {
            reading = false
            restoreNotesFocus = true
        }
        return
    }
    LaunchedEffect(Unit) {
        if (restoreNotesFocus) {
            notesFocus.requestFocus()
            restoreNotesFocus = false
        }
    }
    SettingsDetailPage("Обновления") {
        Row(
            Modifier.fillMaxWidth().background(TvColors.Surface, TvShapes.Panel).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val current = result
            Column(Modifier.weight(1f).heightIn(min = 176.dp), verticalArrangement = Arrangement.Center) {
                Text("На устройстве  ·  ${BuildConfig.VERSION_NAME}", color = TvColors.Link, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                val headline = when {
                    current == null -> "Проверяем GitHub…"
                    current is ReleaseCheck.Failure -> "Проверка не удалась"
                    rejected -> "Обновление отклонено"
                    stage == Step.Download -> "Загружаем обновление"
                    stage == Step.Check -> "Проверяем файл и подпись…"
                    ready != null -> "Версия ${ready!!.release.tag.removePrefix("v")} готова к установке"
                    issue != null -> "Не удалось скачать обновление"
                    release != null -> "Доступна версия ${release.tag.removePrefix("v")}"
                    current is ReleaseCheck.Published && current.status == VersionStatus.CURRENT -> "Установлена последняя версия"
                    else -> "Эта сборка новее опубликованной"
                }
                Text(headline, color = TvColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                val detail = when {
                    current == null -> "Ищем последний стабильный выпуск."
                    current is ReleaseCheck.Failure -> current.message()
                    issue != null -> issue.orEmpty()
                    stage == Step.Download -> bytes?.label() ?: "Получаем контрольную сумму с GitHub…"
                    stage == Step.Check -> "Сверяем версию и издателя приложения."
                    stage == Step.Launch -> "Подтвердите обновление в окне Android TV."
                    ready != null && !permission -> "Разрешите установку для Twitch · Oprawa TV в настройках Android. Затем вернитесь сюда."
                    ready != null -> "Файл проверен. Подтвердите обновление в системном окне Android TV."
                    release != null -> "Скачайте обновление на телевизор. История, избранное и настройки сохранятся."
                    current is ReleaseCheck.Published -> "На GitHub  ·  ${current.tag}"
                    else -> ""
                }
                Text(detail, color = if (issue != null || current is ReleaseCheck.Failure) TvColors.Error else TvColors.Muted,
                    fontSize = 17.sp)
                if (stage == Step.Download) {
                    Spacer(Modifier.height(14.dp))
                    val amount = bytes?.fraction
                    if (amount == null) androidx.compose.material3.LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(), color = TvColors.Link, trackColor = TvColors.Raised)
                    else androidx.compose.material3.LinearProgressIndicator(progress = { amount },
                        modifier = Modifier.fillMaxWidth(), color = TvColors.Link, trackColor = TvColors.Raised)
                } else if (current is ReleaseCheck.Published && release == null) {
                    Spacer(Modifier.height(12.dp))
                    Text("QR-код открывает описание выпуска на GitHub.", color = TvColors.Muted, fontSize = 17.sp)
                }
            }
            if (current is ReleaseCheck.Published) PublicLinkQr(current.pageUrl, "QR-код выпуска на GitHub")
        }
        Text("github.com/$RELEASE_REPOSITORY", color = TvColors.Muted, fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (release != null) {
                val action = when {
                    downloading -> "Отменить"
                    waiting -> "Открываем…"
                    ready != null && !permission -> "Разрешить установку"
                    ready != null -> "Установить"
                    issue != null -> "Повторить загрузку"
                    else -> "Скачать обновление"
                }
                TvAction(action, {
                    when {
                        waiting -> Unit
                        downloading -> leave()
                        ready != null -> install(ready!!)
                        else -> acquire(release)
                    }
                }, Modifier.focusRequester(mainFocus))
            }
            if (!downloading && !waiting) {
                TvAction("Назад", ::leave, Modifier.focusRequester(backFocus))
                if (result != null && ready == null) {
                    TvAction("Проверить снова", {
                        issue = null
                        rejected = false
                        stage = Step.Lookup
                        result = null
                        attempt++
                    }, Modifier.focusRequester(retryFocus))
                }
                if (result is ReleaseCheck.Published) {
                    TvAction("Что нового", { reading = true }, Modifier.focusRequester(notesFocus))
                }
            }
        }
    }
}

private fun ReleaseCheck.Failure.message() = when (this) {
    ReleaseCheck.Failure.CONNECTION -> "Нет связи с GitHub. Проверьте подключение к интернету и повторите."
    ReleaseCheck.Failure.NO_RELEASE -> "Стабильный выпуск на GitHub пока недоступен."
    ReleaseCheck.Failure.RATE_LIMIT -> "GitHub временно ограничил запросы. Попробуйте позже."
    ReleaseCheck.Failure.SERVICE -> "GitHub сейчас недоступен. Повторите проверку позже."
    ReleaseCheck.Failure.INVALID -> "Не удалось подтвердить данные выпуска. Обновите их позже."
}

@Composable
internal fun PublicLinkQr(url: String, label: String) {
    // Render whole modules on pixel boundaries, including ZXing's quiet zone.
    val matrix = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
    Canvas(Modifier.size(176.dp).semantics { contentDescription = label }) {
        drawRect(Color.White)
        val step = (size.minDimension / matrix.width).toInt().coerceAtLeast(1)
        val origin = (size.minDimension.toInt() - step * matrix.width) / 2
        val module = Size(step.toFloat(), step.toFloat())
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(
                Color.Black,
                Offset((origin + x * step).toFloat(), (origin + y * step).toFloat()),
                module,
            )
        }
    }
}
