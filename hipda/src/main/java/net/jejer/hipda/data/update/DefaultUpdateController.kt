package net.jejer.hipda.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.di.UpdateHttpClient
import okhttp3.OkHttpClient

@Singleton
class DefaultUpdateController internal constructor(
    private val httpClient: OkHttpClient,
    private val prefsStore: UpdatePrefsStore,
    private val apkVerifier: ApkVerifier,
    private val installer: UpdateInstallerGateway,
    private val updatesDir: File,
    private val packageName: String,
    private val currentVersionCode: Int,
    private val currentSdkInt: Int,
    private val clockMs: () -> Long,
    private val ioDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
) : UpdateController {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @UpdateHttpClient httpClient: OkHttpClient,
    ) : this(
        httpClient = httpClient,
        prefsStore = UpdatePrefsStore(context, Dispatchers.IO),
        apkVerifier = ApkVerifier(context.packageName, BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT, AndroidPackageManagerBridge(context.packageManager)),
        installer = AndroidUpdateInstallerGateway(context),
        updatesDir = File(context.cacheDir, UPDATES_DIR_NAME),
        packageName = context.packageName,
        currentVersionCode = BuildConfig.VERSION_CODE,
        currentSdkInt = Build.VERSION.SDK_INT,
        clockMs = System::currentTimeMillis,
        ioDispatcher = Dispatchers.IO,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    private val lock = Any()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var autoCheckJob: Job? = null
    private var manualCheckJob: Job? = null
    private var workJob: Job? = null
    private var activeSessionId: Int? = null
    private var activeInstallManifest: UpdateManifest? = null
    private var cachedIgnoredVersionCode: Int? = null
    private val cleanupJob: Job = scope.launch(ioDispatcher) { performStartupCleanup() }

    override fun autoCheckOnLaunch() {
        synchronized(lock) {
            if (_state.value != UpdateState.Idle || autoCheckJob?.isActive == true || manualCheckJob?.isActive == true) return
            val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    val now = clockMs()
                    if (isWithinAutoCheckWindow(now, prefsStore.getLastAutoCheckAtMs())) return@launch
                    prefsStore.setLastAutoCheckAtMs(now)
                    val manifest = runCatching { UpdateNetwork.fetchManifest(httpClient) }.getOrNull() ?: return@launch
                    if (!isNewerCompatible(manifest)) return@launch
                    val persistedIgnored = prefsStore.getIgnoredVersionCode()
                    val active = currentCoroutineContext().isActive
                    synchronized(lock) {
                        val ignored = cachedIgnoredVersionCode ?: persistedIgnored
                        if (active && autoCheckJob === self && _state.value == UpdateState.Idle && manifest.versionCode != ignored) {
                            _state.value = UpdateState.Available(manifest)
                        }
                    }
                } finally {
                    synchronized(lock) { if (autoCheckJob === self) autoCheckJob = null }
                }
            }
            autoCheckJob = job
            job.start()
        }
    }

    override fun checkNow() {
        synchronized(lock) {
            if (_state.value is UpdateState.Downloading || _state.value is UpdateState.NeedsInstallPermission ||
                _state.value is UpdateState.ConfirmInstall || _state.value is UpdateState.Installing
            ) return
            if (manualCheckJob?.isActive == true) return
            autoCheckJob?.cancel()
            autoCheckJob = null
            _state.value = UpdateState.Checking
            val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    val result = runCatching { UpdateNetwork.fetchManifest(httpClient) }
                    val active = currentCoroutineContext().isActive
                    synchronized(lock) {
                        if (!active || manualCheckJob !== self || _state.value != UpdateState.Checking) return@synchronized
                        _state.value = result.fold(
                            onSuccess = { if (isNewerCompatible(it)) UpdateState.Available(it) else UpdateState.UpToDate },
                            onFailure = { UpdateState.Failed(null, UpdateFailure.Check) },
                        )
                    }
                } finally {
                    synchronized(lock) { if (manualCheckJob === self) manualCheckJob = null }
                }
            }
            manualCheckJob = job
            job.start()
        }
    }

    override fun startUpdate() {
        synchronized(lock) {
            val manifest = when (val current = _state.value) {
                is UpdateState.Available -> current.manifest
                is UpdateState.Failed -> current.manifest?.takeIf { current.failure != UpdateFailure.Check }
                else -> null
            } ?: return
            if (workJob?.isActive == true) return
            autoCheckJob?.cancel()
            autoCheckJob = null
            _state.value = UpdateState.Downloading(manifest, 0L, manifest.size)
            launchWork { job -> runDownloadAndInstall(manifest, job) }
        }
    }

    override fun onInstallPermissionResult() {
        synchronized(lock) {
            val current = _state.value as? UpdateState.NeedsInstallPermission ?: return
            if (workJob?.isActive == true || activeSessionId != null || !installer.canRequestPackageInstalls()) return
            val manifest = current.manifest
            launchWork { job ->
                try {
                    cleanupJob.join()
                    val finalFile = apkFileFor(manifest.versionCode)
                    if (!isValidCachedApk(finalFile, manifest)) {
                        finalFile.delete()
                        failWorkIfActive(job, manifest, UpdateFailure.Verification)
                        return@launchWork
                    }
                    commitInstallSession(manifest, finalFile, job)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    failWorkIfActive(job, manifest, UpdateFailure.Install)
                }
            }
        }
    }

    override fun onConfirmIntentLaunched() {
        synchronized(lock) {
            val current = _state.value as? UpdateState.ConfirmInstall ?: return
            _state.value = UpdateState.Installing(current.manifest)
        }
    }

    override fun onConfirmIntentLaunchFailed() {
        val sid = synchronized(lock) {
            val current = _state.value as? UpdateState.ConfirmInstall ?: return
            clearActiveSessionLocked().also { _state.value = UpdateState.Failed(current.manifest, UpdateFailure.Install) }
        }
        if (sid != null) runCatching { installer.abandonSession(sid) }
    }

    override fun cancel() {
        var sessionToAbandon: Int?
        var jobToCancel: Job?
        var checkToCancel: Job?
        synchronized(lock) {
            jobToCancel = workJob.also { workJob = null }
            checkToCancel = manualCheckJob.also { manualCheckJob = null }
            sessionToAbandon = clearActiveSessionLocked()
            _state.value = UpdateState.Idle
        }
        jobToCancel?.cancel()
        checkToCancel?.cancel()
        if (sessionToAbandon != null) scope.launch(ioDispatcher) { runCatching { installer.abandonSession(sessionToAbandon) } }
    }

    override fun ignoreCurrent() {
        val versionCode = synchronized(lock) {
            val current = _state.value as? UpdateState.Available ?: return
            cachedIgnoredVersionCode = current.manifest.versionCode
            _state.value = UpdateState.Idle
            current.manifest.versionCode
        }
        scope.launch(ioDispatcher) { prefsStore.setIgnoredVersionCode(versionCode) }
    }

    override fun dismiss() {
        synchronized(lock) {
            if (_state.value is UpdateState.Available || _state.value is UpdateState.UpToDate ||
                _state.value is UpdateState.NeedsInstallPermission || _state.value is UpdateState.Failed
            ) {
                _state.value = UpdateState.Idle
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
                    val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirmIntent != null) {
                        _state.value = UpdateState.ConfirmInstall(manifest, confirmIntent)
                    } else {
                        sessionToAbandon = clearActiveSessionLocked()
                        _state.value = UpdateState.Failed(manifest, UpdateFailure.Install)
                    }
                }
                PackageInstaller.STATUS_SUCCESS -> clearActiveSessionLocked()
                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    clearActiveSessionLocked()
                    _state.value = UpdateState.Idle
                }
                else -> {
                    clearActiveSessionLocked()
                    _state.value = UpdateState.Failed(manifest, UpdateFailure.Install)
                }
            }
        }
        if (sessionToAbandon != null) runCatching { installer.abandonSession(sessionToAbandon) }
    }

    private suspend fun runDownloadAndInstall(manifest: UpdateManifest, job: Job) {
        val finalFile = apkFileFor(manifest.versionCode)
        val partFile = partFileFor(manifest.versionCode)
        try {
            cleanupJob.join()
            if (!isValidCachedApk(finalFile, manifest)) {
                finalFile.delete()
                UpdateNetwork.downloadApkToPart(httpClient, manifest, partFile) { downloaded ->
                    synchronized(lock) {
                        if (workJob === job && _state.value is UpdateState.Downloading) {
                            _state.value = UpdateState.Downloading(manifest, downloaded, manifest.size)
                        }
                    }
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.delete()
                    finalFile.delete()
                    throw IOException("Failed to rename APK")
                }
                if (!runCatching { apkVerifier.verify(finalFile, manifest) }.getOrDefault(false)) {
                    finalFile.delete()
                    throw UpdateVerificationException("APK verification failed")
                }
            }
            if (!installer.canRequestPackageInstalls()) {
                synchronized(lock) { if (workJob === job) _state.value = UpdateState.NeedsInstallPermission(manifest) }
                return
            }
            commitInstallSession(manifest, finalFile, job)
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (_: UpdateVerificationException) {
            finalFile.delete()
            partFile.delete()
            failWorkIfActive(job, manifest, UpdateFailure.Verification)
        } catch (_: Throwable) {
            partFile.delete()
            failWorkIfActive(job, manifest, UpdateFailure.Download)
        }
    }

    private suspend fun commitInstallSession(manifest: UpdateManifest, apkFile: File, job: Job) {
        currentCoroutineContext().ensureActive()
        val length = apkFile.length()
        var sessionId: Int? = null
        var session: UpdateInstallSession? = null
        try {
            sessionId = installer.createSession(packageName, length)
            val registered = synchronized(lock) {
                if (workJob !== job) false else {
                    activeSessionId = sessionId
                    activeInstallManifest = manifest
                    true
                }
            }
            if (!registered) {
                runCatching { installer.abandonSession(sessionId) }
                return
            }
            session = installer.openSession(sessionId)
            session.openWrite(SESSION_ENTRY_NAME, 0L, length).use { out ->
                apkFile.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            session.commit(installer.createStatusIntentSender(sessionId))
            session.close()
        } catch (e: CancellationException) {
            abandonAndClear(session, sessionId)
            throw e
        } catch (_: Throwable) {
            abandonAndClear(session, sessionId)
            failWorkIfActive(job, manifest, UpdateFailure.Install)
        }
    }

    private fun launchWork(block: suspend (Job) -> Unit) {
        val job = scope.launch(ioDispatcher, start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]!!
            try {
                block(self)
            } finally {
                synchronized(lock) { if (workJob === self) workJob = null }
            }
        }
        workJob = job
        job.start()
    }

    private fun abandonAndClear(session: UpdateInstallSession?, sessionId: Int?) {
        if (session != null) {
            runCatching { session.abandon() }
            runCatching { session.close() }
        } else if (sessionId != null) {
            runCatching { installer.abandonSession(sessionId) }
        }
        if (sessionId != null) synchronized(lock) { if (activeSessionId == sessionId) clearActiveSessionLocked() }
    }

    private fun clearActiveSessionLocked(): Int? = activeSessionId.also {
        activeSessionId = null
        activeInstallManifest = null
    }

    private fun failWorkIfActive(job: Job, manifest: UpdateManifest, failure: UpdateFailure) {
        synchronized(lock) { if (workJob === job) _state.value = UpdateState.Failed(manifest, failure) }
    }

    private fun isNewerCompatible(manifest: UpdateManifest): Boolean =
        manifest.versionCode > currentVersionCode && currentSdkInt >= manifest.minSdk

    private fun isValidCachedApk(file: File, manifest: UpdateManifest): Boolean =
        file.isFile &&
            UpdateNetwork.verifyFileSizeAndSha256(file, manifest) &&
            runCatching { apkVerifier.verify(file, manifest) }.getOrDefault(false)

    private fun performStartupCleanup() {
        updatesDir.takeIf { it.isDirectory }?.listFiles().orEmpty().forEach { file ->
            val name = file.name
            val staleApk = name.endsWith(APK_SUFFIX) &&
                (name.removeSuffix(APK_SUFFIX).toIntOrNull()?.let { it <= currentVersionCode } == true)
            if (name.endsWith(PART_SUFFIX) || staleApk) file.delete()
        }
        runCatching { installer.uncommittedSessionIds() }.getOrDefault(emptyList())
            .forEach { runCatching { installer.abandonSession(it) } }
    }

    private fun apkFileFor(versionCode: Int): File = File(updatesDir, "$versionCode$APK_SUFFIX")

    private fun partFileFor(versionCode: Int): File = File(updatesDir, "$versionCode$APK_SUFFIX$PART_SUFFIX")

    companion object {
        internal const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
        internal const val UPDATES_DIR_NAME: String = "updates"
        private const val INVALID_SESSION_ID: Int = -1
        private const val APK_SUFFIX: String = ".apk"
        private const val PART_SUFFIX: String = ".part"
        private const val SESSION_ENTRY_NAME: String = "base.apk"

        internal fun isWithinAutoCheckWindow(nowMs: Long, lastAttemptMs: Long?): Boolean =
            lastAttemptMs != null && nowMs >= lastAttemptMs && (nowMs - lastAttemptMs) < AUTO_CHECK_INTERVAL_MS
    }
}
