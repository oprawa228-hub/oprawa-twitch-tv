package com.oprawa.twitchhome.update

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import com.oprawa.twitchhome.BuildConfig
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import okio.ByteString.Companion.toByteString

class UpdateProvider : FileProvider()

internal data class ReadyUpdate(
    val release: ReleaseCheck.Published, val apk: File, val digest: String,
)

internal object UpdateInstaller {
    private const val MIME = "application/vnd.android.package-archive"
    private const val RESUME_TIME = 30 * 60 * 1000L
    private fun prefs(context: Context) = context.getSharedPreferences("update_return", Context.MODE_PRIVATE)
    fun directory(context: Context) = File(context.cacheDir, "updates")

    fun allowed(context: Context) = Build.VERSION.SDK_INT < 26 ||
        context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT < 26) throw UnsupportedOperationException()
        return Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null))
    }

    private fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val block = ByteArray(32768)
            while (true) {
                val n = input.read(block)
                if (n == -1) break
                hash.update(block, 0, n)
            }
        }
        return hash.digest().toByteString().hex()
    }

    fun prepare(context: Context, release: ReleaseCheck.Published, apk: File): ReadyUpdate {
        UpdateVerifier.verify(context, apk, release)
        return ReadyUpdate(release, apk, digest(apk))
    }

    fun recheck(context: Context, ready: ReadyUpdate) {
        if (ready.apk.length() !in 1..64L * 1024 * 1024) throw UntrustedUpdate()
        UpdateVerifier.verify(context, ready.apk, ready.release)
        if (digest(ready.apk) != ready.digest) throw UntrustedUpdate()
    }

    // Some TV builds kill the caller when permission changes. Save only a short-lived
    // reference to a verified private file. No external intent supplies any of these values.
    fun rememberPermissionRequest(context: Context, ready: ReadyUpdate) {
        val stored = prefs(context).edit().clear()
            .putLong("time", System.currentTimeMillis()).putInt("build", BuildConfig.VERSION_CODE)
            .putString("tag", ready.release.tag).putString("name", ready.apk.name)
            .putString("digest", ready.digest).commit()
        if (!stored) throw IOException()
    }

    fun forget(context: Context) = prefs(context).edit { clear() }

    fun pending(context: Context): ReadyUpdate? {
        val values = prefs(context)
        if (!values.contains("time")) return null
        val age = System.currentTimeMillis() - values.getLong("time", 0)
        val name = values.getString("name", "").orEmpty()
        val tag = values.getString("tag", "").orEmpty()
        val hash = values.getString("digest", "").orEmpty()
        val release = ReleaseCheck.Published(tag, VersionStatus.UPDATE_AVAILABLE)
        if (age !in 0..RESUME_TIME || values.getInt("build", -1) != BuildConfig.VERSION_CODE ||
            !Regex("""twitch-[A-Za-z0-9.-]+\.apk""").matches(name) ||
            !Regex("""[0-9a-f]{64}""").matches(hash) ||
            parseLatestRelease(302, release.pageUrl, BuildConfig.VERSION_NAME) != release
        ) {
            forget(context)
            return null
        }
        return ReadyUpdate(release, File(directory(context), name), hash)
    }

    fun clearStale(context: Context, keep: File?) {
        directory(context).listFiles()?.forEach {
            if (it != keep && it.isFile && it.name.startsWith("twitch-") && it.extension == "apk") it.delete()
        }
    }

    // The returned intent is always sent by the foreground activity, with no silent install.
    @Suppress("DEPRECATION")
    fun installIntent(context: Context, ready: ReadyUpdate): Intent {
        recheck(context, ready)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", ready.apk)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val flags = PackageManager.MATCH_DEFAULT_ONLY or
            (if (Build.VERSION.SDK_INT >= 24) PackageManager.MATCH_SYSTEM_ONLY else 0)
        val handler = context.packageManager.queryIntentActivities(intent, flags)
            .mapNotNull { it.activityInfo }
            .firstOrNull { it.exported && (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
            ?: throw android.content.ActivityNotFoundException()
        return intent.setClassName(handler.packageName, handler.name)
    }
}
