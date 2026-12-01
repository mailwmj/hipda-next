package net.jejer.hipda.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.di.UpdateHttpClient
import okhttp3.Call
import okhttp3.OkHttpClient

@Singleton
class DefaultUpdateController internal constructor(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val clockMs: () -> Long,
    private val scope: CoroutineScope,
) : UpdateController {

    @Inject
    constructor(@ApplicationContext context: Context, @UpdateHttpClient httpClient: OkHttpClient) :
        this(context, httpClient, System::currentTimeMillis, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private class Task(val call: AtomicReference<Call?> = AtomicReference()) {
        lateinit var job: Job
        fun cancel() { job.cancel(); call.getAndSet(null)?.cancel() }
    }

    private val lock = Any()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val updatesDir: File get() = File(context.cacheDir, UPDATES_DIR_NAME)
    private val downloadSeq = AtomicLong(0L)
    private var autoTask: Task? = null
    private var manualTask: Task? = null
    private var workTask: Task? = null
    private var ignoreWriteJob: Job? = null
    private var activeSessionId: Int? = null
    private var activeInstallManifest: UpdateManifest? = null
    private val cleanupJob: Job = scope.launch(Dispatchers.IO) { performStartupCleanup() }

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun autoCheckOnLaunch() {
        synchronized(lock) {
            if (_state.value != UpdateState.Idle || autoTask?.job?.isActive == true || manualTask?.job?.isActive == true) return
            autoTask = launchTask { task ->
                try {
                    val now = clockMs()
                    val last = prefs().takeIf { it.contains(KEY_LAST_AUTO_CHECK_AT_MS) }?.getLong(KEY_LAST_AUTO_CHECK_AT_MS, 0L)
                    if (last != null && now >= last && (now - last) < AUTO_CHECK_INTERVAL_MS) return@launchTask
                    prefs().edit(commit = true) { putLong(KEY_LAST_AUTO_CHECK_AT_MS, now) }
                    val manifest = fetchManifestOrNull(task.call) ?: return@launchTask
                    if (!isNewerCompatible(manifest)) return@launchTask
                    synchronized(lock) { ignoreWriteJob }?.join()
                    val ignored = prefs().getInt(KEY_IGNORED_VERSION_CODE, 0)
                    val active = currentCoroutineContext().isActive
                    synchronized(lock) {
                        if (active && autoTask === task && _state.value == UpdateState.Idle && manifest.versionCode != ignored) {
                            autoTask = null
                            _state.value = UpdateState.Available(manifest)
                        }
                    }
                } finally {
                    synchronized(lock) { if (autoTask === task) autoTask = null }
                }
            }
        }
    }

    override fun checkNow() {
        val autoToCancel: Task?
        synchronized(lock) {
            if (_state.value is UpdateState.Downloading || _state.value is UpdateState.NeedsInstallPermission ||
                _state.value is UpdateState.ConfirmInstall || _state.value is UpdateState.Installing || manualTask?.job?.isActive == true
            ) return
            autoToCancel = autoTask.also { autoTask = null }
            _state.value = UpdateState.Checking
            manualTask = launchTask { task ->
                try {
                    val manifest = fetchManifestOrNull(task.call)
                    val next = when {
                        manifest == null -> UpdateState.Failed(null, UpdateFailure.Check)
                        isNewerCompatible(manifest) -> UpdateState.Available(manifest)
                        else -> UpdateState.UpToDate
                    }
                    val active = currentCoroutineContext().isActive
                    synchronized(lock) {
                        if (active && manualTask === task && _state.value == UpdateState.Checking) {
                            manualTask = null
                            _state.value = next
                        }
                    }
                } finally {
                    synchronized(lock) { if (manualTask === task) manualTask = null }
                }
            }
        }
        autoToCancel?.cancel()
    }

    override fun startUpdate() {
        val autoToCancel: Task?
        synchronized(lock) {
            val manifest = when (val current = _state.value) {
                is UpdateState.Available -> current.manifest
                is UpdateState.Failed -> current.manifest?.takeIf { current.failure != UpdateFailure.Check }
                else -> null
            } ?: return
            if (workTask?.job?.isActive == true) return
            autoToCancel = autoTask.also { autoTask = null }
            _state.value = UpdateState.Downloading(manifest, 0L, manifest.size)
            workTask = launchWorkTask { task -> stageAndInstall(manifest, task, allowDownload = true) }
        }
        autoToCancel?.cancel()
    }

    override fun onInstallPermissionResult() {
        synchronized(lock) {
            val current = _state.value as? UpdateState.NeedsInstallPermission ?: return
            if (workTask?.job?.isActive == true || activeSessionId != null || !context.packageManager.canRequestPackageInstalls()) return
            workTask = launchWorkTask { task -> stageAndInstall(current.manifest, task, allowDownload = false) }
        }
    }

    override fun onConfirmIntentLaunched() {
        synchronized(lock) { (_state.value as? UpdateState.ConfirmInstall)?.let { _state.value = UpdateState.Installing(it.manifest) } }
    }

    override fun onConfirmIntentLaunchFailed() {
        val sid = synchronized(lock) {
            val current = _state.value as? UpdateState.ConfirmInstall ?: return
            clearActiveSessionLocked().also { _state.value = UpdateState.Failed(current.manifest, UpdateFailure.Install) }
        }
        if (sid != null) abandonSessionBestEffort(sid)
    }

    override fun cancel() = abortToIdle(cancelManualCheck = true, onlyDismissible = false)

    override fun dismiss() = abortToIdle(cancelManualCheck = false, onlyDismissible = true)

    override fun ignoreCurrent() {
        synchronized(lock) {
            val versionCode = (_state.value as? UpdateState.Available)?.manifest?.versionCode ?: return
            _state.value = UpdateState.Idle
            val prev = ignoreWriteJob
            ignoreWriteJob = scope.launch(Dispatchers.IO) {
                prev?.join()
                prefs().edit(commit = true) { putInt(KEY_IGNORED_VERSION_CODE, versionCode) }
            }
        }
    }

    internal fun onInstallCallback(intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, INVALID_SESSION_ID)
        var sessionToAbandon: Int? = null
        synchronized(lock) {
            if (sessionId == INVALID_SESSION_ID || sessionId != activeSessionId) return
            val manifest = activeInstallManifest ?: return
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    if (_state.value is UpdateState.Installing) return
                    val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirmIntent != null) _state.value = UpdateState.ConfirmInstall(manifest, confirmIntent)
                    else { sessionToAbandon = clearActiveSessionLocked(); _state.value = UpdateState.Failed(manifest, UpdateFailure.Install) }
                }
                PackageInstaller.STATUS_SUCCESS -> clearActiveSessionLocked()
                PackageInstaller.STATUS_FAILURE_ABORTED -> { clearActiveSessionLocked(); _state.value = UpdateState.Idle }
                else -> { clearActiveSessionLocked(); _state.value = UpdateState.Failed(manifest, UpdateFailure.Install) }
            }
        }
        if (sessionToAbandon != null) abandonSessionBestEffort(sessionToAbandon)
    }

    private suspend fun stageAndInstall(manifest: UpdateManifest, task: Task, allowDownload: Boolean) {
        cleanupJob.join()
        val finalFile = File(updatesDir, "${manifest.versionCode}.apk")
        try {
            val cachedValid = finalFile.isFile &&
                UpdateNetwork.verifyFileSizeAndSha256(finalFile, manifest) &&
                verifyApkArchive(context, finalFile, manifest)
            if (!cachedValid) {
                if (!allowDownload) throw UpdateVerificationException("Cached APK verification failed")
                if (isActiveWork(task)) finalFile.delete()
                val tmpPart = File(updatesDir, "${manifest.versionCode}-${downloadSeq.incrementAndGet()}.apk.part")
                UpdateNetwork.downloadApkToPart(httpClient, manifest, tmpPart, task.call) { downloaded ->
                    synchronized(lock) { if (workTask === task && _state.value is UpdateState.Downloading) _state.value = UpdateState.Downloading(manifest, downloaded, manifest.size) }
                }
                if (!isActiveWork(task)) { tmpPart.delete(); throw CancellationException() }
                if (finalFile.exists()) finalFile.delete()
                if (!tmpPart.renameTo(finalFile)) { tmpPart.delete(); throw IOException("Failed to rename APK") }
                if (!verifyApkArchive(context, finalFile, manifest)) throw UpdateVerificationException("APK verification failed")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: UpdateVerificationException) {
            if (isActiveWork(task)) finalFile.delete()
            finishWorkWithState(task, UpdateState.Failed(manifest, UpdateFailure.Verification))
            return
        } catch (_: IOException) {
            finishWorkWithState(task, UpdateState.Failed(manifest, if (allowDownload) UpdateFailure.Download else UpdateFailure.Verification))
            return
        }
        if (!context.packageManager.canRequestPackageInstalls()) {
            finishWorkWithState(task, UpdateState.NeedsInstallPermission(manifest))
            return
        }
        commitInstallSession(manifest, finalFile, task)
    }

    private suspend fun commitInstallSession(manifest: UpdateManifest, apkFile: File, task: Task) {
        currentCoroutineContext().ensureActive()
        val pi = context.packageManager.packageInstaller
        val length = apkFile.length()
        var sessionId: Int? = null
        var session: PackageInstaller.Session? = null
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(length)
            }
            val sid = pi.createSession(params).also { sessionId = it }
            val registered = synchronized(lock) { if (workTask !== task) false else { activeSessionId = sid; activeInstallManifest = manifest; true } }
            if (!registered) { abandonSessionBestEffort(sid); return }
            val opened = pi.openSession(sid).also { session = it }
            opened.openWrite("base.apk", 0L, length).use { out ->
                apkFile.inputStream().use { it.copyTo(out) }
                opened.fsync(out)
            }
            val active = currentCoroutineContext().isActive
            val canCommit = synchronized(lock) {
                if (active && workTask === task && activeSessionId == sid) {
                    workTask = null
                    true
                } else false
            }
            if (!canCommit) { abandonSession(opened, sid); return }
            opened.commit(createInstallStatusPendingIntent(context, sid).intentSender)
            opened.close()
        } catch (e: CancellationException) {
            abandonSession(session, sessionId)
            synchronized(lock) { if (sessionId != null && activeSessionId == sessionId) clearActiveSessionLocked() }
            throw e
        } catch (e: Exception) {
            if (e is IOException || e is SecurityException || e is IllegalStateException || e is IllegalArgumentException) {
                abandonSession(session, sessionId)
                synchronized(lock) {
                    if ((sessionId != null && activeSessionId == sessionId) || workTask === task) {
                        if (workTask === task) workTask = null
                        if (sessionId != null && activeSessionId == sessionId) clearActiveSessionLocked()
                        _state.value = UpdateState.Failed(manifest, UpdateFailure.Install)
                    }
                }
            } else throw e
        }
    }

    private fun abortToIdle(cancelManualCheck: Boolean, onlyDismissible: Boolean) {
        val workToCancel: Task?
        val checkToCancel: Task?
        val sessionToAbandon: Int?
        synchronized(lock) {
            if (onlyDismissible) {
                when (_state.value) {
                    is UpdateState.NeedsInstallPermission -> Unit
                    is UpdateState.Available, is UpdateState.UpToDate, is UpdateState.Failed -> { _state.value = UpdateState.Idle; return }
                    else -> return
                }
            }
            workToCancel = workTask.also { workTask = null }
            checkToCancel = if (cancelManualCheck) manualTask.also { manualTask = null } else null
            sessionToAbandon = clearActiveSessionLocked()
            _state.value = UpdateState.Idle
        }
        workToCancel?.cancel()
        checkToCancel?.cancel()
        if (sessionToAbandon != null) abandonSessionBestEffort(sessionToAbandon)
    }

    private suspend fun fetchManifestOrNull(activeCall: AtomicReference<Call?>): UpdateManifest? = try {
        UpdateNetwork.fetchManifest(httpClient, activeCall)
    } catch (e: Exception) {
        if (e is IOException || e is SerializationException || e is IllegalArgumentException) null else throw e
    }

    private fun launchTask(block: suspend (Task) -> Unit): Task = Task().apply {
        job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) { block(this@apply) }
        job.start()
    }

    private fun launchWorkTask(block: suspend (Task) -> Unit): Task = launchTask { task ->
        try { block(task) } finally { synchronized(lock) { if (workTask === task) workTask = null } }
    }

    private fun isActiveWork(task: Task): Boolean = synchronized(lock) { workTask === task }

    private fun finishWorkWithState(task: Task, nextState: UpdateState) = synchronized(lock) {
        if (workTask === task) { workTask = null; _state.value = nextState }
    }

    private fun abandonSession(session: PackageInstaller.Session?, sessionId: Int?) {
        if (session != null) {
            try { session.abandon() } catch (_: SecurityException) {} catch (_: IllegalStateException) {}
            session.close()
        } else if (sessionId != null) {
            abandonSessionBestEffort(sessionId)
        }
    }

    private fun abandonSessionBestEffort(sessionId: Int) =
        try { context.packageManager.packageInstaller.abandonSession(sessionId) } catch (_: SecurityException) {}

    private fun clearActiveSessionLocked(): Int? = activeSessionId.also { activeSessionId = null; activeInstallManifest = null }

    private fun isNewerCompatible(manifest: UpdateManifest): Boolean =
        manifest.versionCode > BuildConfig.VERSION_CODE && Build.VERSION.SDK_INT >= manifest.minSdk

    private fun performStartupCleanup() {
        updatesDir.takeIf { it.isDirectory }?.listFiles().orEmpty().forEach { file ->
            val staleApk = file.name.endsWith(".apk") && (file.name.removeSuffix(".apk").toIntOrNull()?.let { it <= BuildConfig.VERSION_CODE } == true)
            if (file.name.endsWith(".part") || staleApk) file.delete()
        }
        context.packageManager.packageInstaller.mySessions
            .filter { Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !it.isSealed }
            .forEach { abandonSessionBestEffort(it.sessionId) }
    }

    companion object {
        internal const val PREFS_NAME: String = "hipda_next_update"
        internal const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
        internal const val UPDATES_DIR_NAME: String = "updates"
        private const val KEY_LAST_AUTO_CHECK_AT_MS: String = "last_auto_check_at_ms"
        private const val KEY_IGNORED_VERSION_CODE: String = "ignored_version_code"
        private const val INVALID_SESSION_ID: Int = -1
    }
}
