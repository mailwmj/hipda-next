package net.jejer.hipda.data.update

import android.annotation.SuppressLint
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest

internal interface PackageManagerBridge {
    fun getPackageArchiveInfo(apkPath: String, flags: Long): PackageInfo?
    fun getInstalledPackageInfo(packageName: String, flags: Long): PackageInfo?
}

internal class AndroidPackageManagerBridge(private val pm: PackageManager) : PackageManagerBridge {
    override fun getPackageArchiveInfo(apkPath: String, flags: Long): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apkPath, flags.toInt())
        }

    override fun getInstalledPackageInfo(packageName: String, flags: Long): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags))
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(packageName, flags.toInt())
        }
    }.getOrNull()
}

internal class ApkVerifier(
    private val packageName: String,
    private val currentVersionCode: Int,
    private val sdkInt: Int,
    private val bridge: PackageManagerBridge,
) {
    fun verify(apkFile: File, manifest: UpdateManifest): Boolean {
        val flags = signingQueryFlags(sdkInt)
        val archiveInfo = bridge.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        if (archiveInfo.packageName != packageName) return false
        val versionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        if (versionCode != manifest.versionCode.toLong() || versionCode <= currentVersionCode.toLong()) return false
        val installedInfo = bridge.getInstalledPackageInfo(packageName, flags) ?: return false
        val archiveSigners = extractSignerSha256Set(archiveInfo, sdkInt)
        return archiveSigners.isNotEmpty() && archiveSigners == extractSignerSha256Set(installedInfo, sdkInt)
    }

    companion object {
        @Suppress("DEPRECATION")
        @SuppressLint("InlinedApi")
        internal fun signingQueryFlags(sdkInt: Int): Long = when {
            sdkInt >= Build.VERSION_CODES.TIRAMISU -> PackageManager.GET_SIGNING_CERTIFICATES.toLong()
            sdkInt >= Build.VERSION_CODES.P -> (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong()
            else -> PackageManager.GET_SIGNATURES.toLong()
        }

        internal fun extractSignerSha256Set(info: PackageInfo, sdkInt: Int): Set<String> {
            val signatures: Array<out Signature>? = if (sdkInt >= Build.VERSION_CODES.P && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                extractApi28Signers(info)
            } else {
                @Suppress("DEPRECATION") info.signatures
            }
            if (signatures.isNullOrEmpty()) return emptySet()
            val digest = MessageDigest.getInstance("SHA-256")
            return signatures.mapTo(HashSet(signatures.size)) { sig ->
                digest.reset()
                digest.digest(sig.toByteArray()).toLowerHex()
            }
        }

        @RequiresApi(Build.VERSION_CODES.P)
        private fun extractApi28Signers(info: PackageInfo): Array<out Signature>? {
            val si = info.signingInfo ?: return null
            return if (si.hasMultipleSigners()) si.apkContentsSigners
            else si.apkContentsSigners?.takeIf { it.isNotEmpty() } ?: si.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) }
        }
    }
}
