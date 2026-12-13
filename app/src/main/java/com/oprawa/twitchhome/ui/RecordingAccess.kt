package com.oprawa.twitchhome.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.tv.material3.Text
import com.oprawa.twitchhome.playback.publicVodUrl

/** Only the canonical Twitch page can leave the app. No account data or signed HLS URL. */
@Composable
internal fun RecordingAccess(id: String, title: String, restricted: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val url = publicVodUrl(id)
    val first = remember { FocusRequester() }
    var noHandler by remember(id) { mutableStateOf(false) }
    LaunchedEffect(Unit) { first.requestFocus() }
    Row(Modifier.fillMaxSize().background(TvColors.Background).padding(horizontal = 62.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, color = TvColors.Link, fontSize = 16.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text(if (restricted) "Twitch ограничил доступ к записи" else "Не удалось открыть запись",
                fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = TvColors.Text)
            val hint = when {
                url == null -> "Вернитесь в каталог и выберите другую запись."
                noHandler -> "На телевизоре нет приложения для открытия ссылки. Отсканируйте QR-код телефоном."
                restricted -> "Запись недоступна для гостевого просмотра. Откройте её в Twitch с аккаунтом, у которого есть доступ."
                else -> "Twitch отклонил и новую ссылку. Попробуйте открыть запись в Twitch или вернитесь к ней позже."
            }
            Text(hint, fontSize = 17.sp, lineHeight = 23.sp, color = TvColors.Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvAction("Назад", onBack, Modifier.focusRequester(first))
                if (url != null) TvAction("Открыть в Twitch", {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
                    } catch (_: ActivityNotFoundException) {
                        noHandler = true
                    } catch (_: SecurityException) {
                        noHandler = true
                    }
                })
            }
        }
        if (url != null) Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PublicLinkQr(url, "QR-код записи на Twitch")
            Text("Открыть на телефоне", fontSize = 15.sp, color = TvColors.Muted)
        }
    }
}
