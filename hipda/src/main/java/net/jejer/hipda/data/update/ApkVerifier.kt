package net.jejer.hipda.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest
import net.jejer.hipda.BuildConfig
import okio.ByteString.Companion.toByteString

internal fun verifyApkArchive(context: Context, apkFile: File, manifest: UpdateManifest): Boolean {
    val pm = context.packageManager
    val (archiveInfo, installedInfo) = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            archive to pm.getPackageInfo(context.packageName, flags)
        } else {
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
            } else {
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            @Suppress("DEPRECATION")
            archive to pm.getPackageInfo(context.packageName, flags)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        return false
    }
    if (archiveInfo.packageName != context.packageName) return false
    val versionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
    if (versionCode != manifest.versionCode.toLong() || versionCode <= BuildConfig.VERSION_CODE.toLong()) return false
    val archiveSigners = extractSignerSha256Set(archiveInfo)
    return archiveSigners.isNotEmpty() && archiveSigners == extractSignerSha256Set(installedInfo)
}

private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val si = info.signingInfo ?: return emptySet()
        if (si.hasMultipleSigners()) si.apkContentsSigners
        else si.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: si.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) }
    } else {
        @Suppress("DEPRECATION") info.signatures
    }
    if (signatures.isNullOrEmpty()) return emptySet()
    val digest = MessageDigest.getInstance("SHA-256")
    return signatures.mapTo(HashSet(signatures.size)) { digest.digest(it.toByteArray()).toByteString().hex() }
}
