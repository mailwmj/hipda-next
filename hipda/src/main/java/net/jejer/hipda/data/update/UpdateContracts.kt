package net.jejer.hipda.data.update

import android.content.Intent
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val size: Long,
    val notes: String,
    val minSdk: Int = 26,
)

enum class UpdateFailure { Check, Download, Verification, Install }

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val manifest: UpdateManifest) : UpdateState
    data class Downloading(val manifest: UpdateManifest, val downloadedBytes: Long, val totalBytes: Long) : UpdateState
    data class NeedsInstallPermission(val manifest: UpdateManifest) : UpdateState
    data class ConfirmInstall(val manifest: UpdateManifest, val confirmIntent: Intent) : UpdateState
    data class Installing(val manifest: UpdateManifest) : UpdateState
    data class Failed(val manifest: UpdateManifest?, val failure: UpdateFailure) : UpdateState
}

interface UpdateController {
    val state: StateFlow<UpdateState>
    fun autoCheckOnLaunch()
    fun checkNow()
    fun startUpdate()
    fun onInstallPermissionResult()
    fun onConfirmIntentLaunched()
    fun onConfirmIntentLaunchFailed()
    fun cancel()
    fun ignoreCurrent()
    fun dismiss()
}
