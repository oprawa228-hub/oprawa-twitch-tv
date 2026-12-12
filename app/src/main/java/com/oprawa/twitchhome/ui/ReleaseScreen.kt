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
import com.oprawa.twitchhome.update.RELEASE_REPOSITORY
import com.oprawa.twitchhome.update.ReleaseCheck
import com.oprawa.twitchhome.update.ReleaseChecker
import com.oprawa.twitchhome.update.VersionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ReleaseScreen(onBack: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(attempt) { mutableStateOf<ReleaseCheck?>(null) }
    val backFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    var retryRequested by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    LaunchedEffect(attempt) {
        withFrameNanos { }
        backFocus.requestFocus()
        result = withContext(Dispatchers.IO) { ReleaseChecker.check(BuildConfig.VERSION_NAME) }
    }
    LaunchedEffect(result) {
        if (result != null && retryRequested) {
            withFrameNanos { }
            retryFocus.requestFocus()
            retryRequested = false
        }
    }

    SettingsDetailPage("Обновления") {
        Row(
            Modifier.fillMaxWidth().background(TvColors.Surface, TvShapes.Panel).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val check = result
            Column(Modifier.weight(1f).heightIn(min = 176.dp), verticalArrangement = Arrangement.Center) {
                Text("На устройстве  ·  ${BuildConfig.VERSION_NAME}", color = TvColors.Link, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                val headline = when (check) {
                    null -> "Проверяем GitHub…"
                    is ReleaseCheck.Failure -> "Проверка не удалась"
                    is ReleaseCheck.Published -> when (check.status) {
                        VersionStatus.UPDATE_AVAILABLE -> "Доступна версия ${check.tag.removePrefix("v")}"
                        VersionStatus.CURRENT -> "Установлена последняя версия"
                        VersionStatus.LOCAL_AHEAD -> "Эта сборка новее опубликованной"
                    }
                }
                Text(headline, color = TvColors.Text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                when (check) {
                    null -> Text("Ищем последний стабильный выпуск.", color = TvColors.Muted, fontSize = 17.sp)
                    is ReleaseCheck.Failure -> Text(check.message(), color = TvColors.Error, fontSize = 17.sp)
                    is ReleaseCheck.Published -> {
                        Text("На GitHub  ·  ${check.tag}", color = TvColors.Muted, fontSize = 17.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("Наведите камеру телефона на QR-код, чтобы открыть страницу выпуска.",
                            color = TvColors.Muted, fontSize = 17.sp)
                    }
                }
            }
            if (check is ReleaseCheck.Published) ReleaseQr(check.pageUrl)
        }
        Text("github.com/$RELEASE_REPOSITORY", color = TvColors.Muted, fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvAction("Назад", onBack, Modifier.focusRequester(backFocus))
            if (result != null) {
                TvAction("Проверить снова", {
                    retryRequested = true
                    attempt++
                }, Modifier.focusRequester(retryFocus))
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
private fun ReleaseQr(url: String) {
    // Render whole modules on pixel boundaries, including ZXing's quiet zone.
    val matrix = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
    Canvas(Modifier.size(176.dp).semantics { contentDescription = "QR-код выпуска на GitHub" }) {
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
