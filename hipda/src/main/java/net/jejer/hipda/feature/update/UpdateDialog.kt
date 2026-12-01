package net.jejer.hipda.feature.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import net.jejer.hipda.R
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateFailure
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.formatCacheSizeBytes
import net.jejer.hipda.ui.designsystem.HiShapeTokens

const val GITHUB_RELEASES_LATEST_URL: String = "https://github.com/mailwmj/hipda-next/releases/latest"

/** 全局唯一的更新弹窗与安装确认页宿主，由 `NextAppRoot` 挂载。 */
@Composable
fun UpdateDialogHost(
    controller: UpdateController,
    externalLinkOpener: ExternalLinkOpener,
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestContext by rememberUpdatedState(context)

    LaunchedEffect(lifecycleOwner, controller) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            controller.state.collect { current ->
                if (current is UpdateState.ConfirmInstall) {
                    if (ConfirmInstallLaunchTracker.tryMarkLaunched(controller, current)) {
                        launchConfirmInstall(latestContext, current.confirmIntent, controller)
                    }
                } else {
                    ConfirmInstallLaunchTracker.clear(controller)
                }
            }
        }
    }

    when (val current = state) {
        is UpdateState.Available -> UpdateAlertDialog(
            title = stringResource(R.string.update_dialog_available_title, current.manifest.versionName),
            onDismissRequest = controller::dismiss,
            modifier = modifier,
            text = current.manifest.notes.takeIf { it.isNotBlank() }?.let { notes ->
                {
                    Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        Text(
                            text = notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            dismissButton = {
                UpdateDialogAction(R.string.update_action_later, controller::dismiss)
                UpdateDialogAction(R.string.update_action_ignore, controller::ignoreCurrent)
            },
            confirmButton = { UpdateDialogAction(R.string.update_action_update, controller::startUpdate) },
        )
        is UpdateState.Downloading -> {
            val progress = if (current.totalBytes > 0L) {
                (current.downloadedBytes.toFloat() / current.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            UpdateAlertDialog(
                title = stringResource(R.string.update_dialog_downloading_title),
                onDismissRequest = controller::cancel,
                dismissOnClickOutside = false,
                modifier = modifier,
                text = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = stringResource(
                                R.string.update_dialog_downloading_progress,
                                formatCacheSizeBytes(current.downloadedBytes),
                                formatCacheSizeBytes(current.totalBytes),
                            ),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = { UpdateDialogAction(R.string.update_action_cancel, controller::cancel) },
            )
        }
        is UpdateState.NeedsInstallPermission -> NeedsInstallPermissionDialog(
            onDismiss = controller::dismiss,
            onInstallPermissionResult = controller::onInstallPermissionResult,
            modifier = modifier,
        )
        is UpdateState.Failed -> if (current.failure != UpdateFailure.Check) {
            FailedUpdateDialog(
                failure = current.failure,
                onRetry = controller::startUpdate,
                onOpenGitHub = {
                    externalLinkOpener.open(GITHUB_RELEASES_LATEST_URL)
                    controller.dismiss()
                },
                onDismiss = controller::dismiss,
                modifier = modifier,
            )
        }
        UpdateState.Idle,
        UpdateState.Checking,
        UpdateState.UpToDate,
        is UpdateState.ConfirmInstall,
        is UpdateState.Installing -> Unit
    }
}

@Composable
private fun NeedsInstallPermissionDialog(
    onDismiss: () -> Unit,
    onInstallPermissionResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnPermissionResult by rememberUpdatedState(onInstallPermissionResult)
    var pendingPermissionReturn by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingPermissionReturn) {
                pendingPermissionReturn = false
                latestOnPermissionResult()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    UpdateAlertDialog(
        title = stringResource(R.string.update_dialog_permission_title),
        onDismissRequest = onDismiss,
        modifier = modifier,
        text = {
            Text(
                text = stringResource(R.string.update_dialog_permission_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        dismissButton = { UpdateDialogAction(R.string.update_action_cancel, onDismiss) },
        confirmButton = {
            UpdateDialogAction(R.string.update_action_open_settings) {
                pendingPermissionReturn = true
                if (!openUnknownAppSourcesSettings(context)) pendingPermissionReturn = false
            }
        },
    )
}

@Composable
private fun FailedUpdateDialog(
    failure: UpdateFailure,
    onRetry: () -> Unit,
    onOpenGitHub: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleRes = when (failure) {
        UpdateFailure.Download -> R.string.update_dialog_download_failed_title
        UpdateFailure.Verification -> R.string.update_dialog_verification_failed_title
        UpdateFailure.Install -> R.string.update_dialog_install_failed_title
        UpdateFailure.Check -> return
    }
    UpdateAlertDialog(
        title = stringResource(titleRes),
        onDismissRequest = onDismiss,
        modifier = modifier,
        text = if (failure == UpdateFailure.Verification) {
            {
                Text(
                    text = stringResource(R.string.update_dialog_verification_failed_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            null
        },
        dismissButton = {
            UpdateDialogAction(R.string.update_action_close, onDismiss)
            UpdateDialogAction(R.string.update_action_open_github, onOpenGitHub)
        },
        confirmButton = { UpdateDialogAction(R.string.update_action_retry, onRetry) },
    )
}

@Composable
private fun UpdateAlertDialog(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnClickOutside: Boolean = true,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = HiShapeTokens.Large,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = dismissOnClickOutside,
            usePlatformDefaultWidth = false,
        ),
        modifier = modifier.padding(horizontal = 24.dp).widthIn(min = 280.dp, max = 520.dp),
        title = { Text(title) },
        text = text,
        dismissButton = dismissButton,
        confirmButton = confirmButton,
    )
}

@Composable
private fun UpdateDialogAction(@StringRes labelRes: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.defaultMinSize(48.dp, 48.dp)) {
        Text(stringResource(labelRes))
    }
}

private fun launchConfirmInstall(
    context: Context,
    confirmIntent: Intent,
    controller: UpdateController,
) {
    val intentToLaunch = if (context.findActivity() == null) {
        Intent(confirmIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } else {
        confirmIntent
    }
    val launched = try {
        context.startActivity(intentToLaunch)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    if (launched) controller.onConfirmIntentLaunched() else controller.onConfirmIntentLaunchFailed()
}

private fun openUnknownAppSourcesSettings(context: Context): Boolean {
    val addNewTask = context.findActivity() == null
    val primary = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.fromParts("package", context.packageName, null),
    ).apply { if (addNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
        if (addNewTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    for (intent in listOf(primary, fallback)) {
        try {
            context.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    return false
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 按对象引用身份记录每个 [UpdateController] 已启动的 [UpdateState.ConfirmInstall]，避免旋转或 Activity 重建重复启动。 */
private object ConfirmInstallLaunchTracker {
    private class Entry(
        val controller: WeakReference<UpdateController>,
        var state: WeakReference<UpdateState.ConfirmInstall>,
    )

    private val entries = ArrayList<Entry>(2)

    @Synchronized
    fun tryMarkLaunched(controller: UpdateController, state: UpdateState.ConfirmInstall): Boolean {
        entries.removeAll { it.controller.get() == null }
        val existing = entries.firstOrNull { it.controller.get() === controller }
        if (existing != null) {
            if (existing.state.get() === state) return false
            existing.state = WeakReference(state)
            return true
        }
        entries += Entry(WeakReference(controller), WeakReference(state))
        return true
    }

    @Synchronized
    fun clear(controller: UpdateController) {
        entries.removeAll { it.controller.get() == null || it.controller.get() === controller }
    }
}
