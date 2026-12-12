package com.oprawa.twitchhome.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

internal object UpdateVerifier {
    internal class Identity(
        val packageName: String,
        val version: String,
        val code: Long,
        val signers: List<ByteArray>,
    )

    // Compare current signers only. A past certificate in a rotation history cannot authorize an update.
    @Suppress("DEPRECATION")
    internal fun identity(info: PackageInfo): Identity {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return Identity(
            info.packageName.orEmpty(),
            info.versionName.orEmpty(),
            PackageInfoCompat.getLongVersionCode(info),
            signers.orEmpty().map { it.toByteArray() },
        )
    }

    internal fun accepts(
        appId: String,
        installed: Identity,
        candidate: Identity,
        release: ReleaseCheck.Published,
    ): Boolean {
        if (appId.isBlank() || installed.packageName != appId || candidate.packageName != appId) return false
        if (installed.code <= 0L || candidate.code <= installed.code) return false
        if (release.status != VersionStatus.UPDATE_AVAILABLE || candidate.version != release.tag.removePrefix("v")) return false
        // Re-evaluate the tag against the actually installed APK, even if the lookup was cached.
        if (parseLatestRelease(302, release.pageUrl, installed.version) != release) return false
        val current = installed.signers.singleOrNull() ?: return false
        val next = candidate.signers.singleOrNull() ?: return false
        return current.isNotEmpty() && current.contentEquals(next)
    }

    @Suppress("DEPRECATION")
    internal val signingFlags: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

    /** Run on an I/O dispatcher before handing the downloaded APK to Android. */
    @Suppress("DEPRECATION")
    fun verify(context: Context, apk: File, release: ReleaseCheck.Published) {
        val valid = try {
            val directory = File(context.cacheDir, "updates").canonicalFile
            if (!apk.isFile || apk.extension != "apk" || apk.canonicalFile != File(directory, apk.name)) {
                throw UntrustedUpdate()
            }
            val pm = context.packageManager
            val appId = context.packageName
            val installed = pm.getPackageInfo(appId, signingFlags)
            val candidate = pm.getPackageArchiveInfo(apk.absolutePath, signingFlags) ?: throw UntrustedUpdate()
            accepts(appId, identity(installed), identity(candidate), release)
        } catch (_: Exception) {
            false
        }
        if (!valid) throw UntrustedUpdate()
    }
}
