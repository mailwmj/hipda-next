package net.jejer.hipda.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Build
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dagger.hilt.internal.GeneratedComponentManagerHolder
import java.io.Closeable
import java.io.OutputStream

internal interface UpdateInstallSession : Closeable {
    fun openWrite(name: String, offsetBytes: Long, lengthBytes: Long): OutputStream
    fun fsync(out: OutputStream)
    fun commit(statusReceiver: IntentSender)
    fun abandon()
}

internal interface UpdateInstallerGateway {
    fun canRequestPackageInstalls(): Boolean
    fun createSession(packageName: String, sizeBytes: Long): Int
    fun openSession(sessionId: Int): UpdateInstallSession
    fun abandonSession(sessionId: Int)
    fun uncommittedSessionIds(): List<Int>
    fun createStatusIntentSender(sessionId: Int): IntentSender
}

internal class AndroidUpdateInstallerGateway(private val context: Context) : UpdateInstallerGateway {
    private val packageInstaller: PackageInstaller get() = context.packageManager.packageInstaller

    override fun canRequestPackageInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun createSession(packageName: String, sizeBytes: Long): Int =
        packageInstaller.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                setSize(sizeBytes)
            },
        )

    override fun openSession(sessionId: Int): UpdateInstallSession =
        packageInstaller.openSession(sessionId).let { session ->
            object : UpdateInstallSession {
                override fun openWrite(name: String, offsetBytes: Long, lengthBytes: Long) = session.openWrite(name, offsetBytes, lengthBytes)
                override fun fsync(out: OutputStream) = session.fsync(out)
                override fun commit(statusReceiver: IntentSender) = session.commit(statusReceiver)
                override fun abandon() = session.abandon()
                override fun close() = session.close()
            }
        }

    override fun abandonSession(sessionId: Int) = packageInstaller.abandonSession(sessionId)

    override fun uncommittedSessionIds(): List<Int> = packageInstaller.mySessions
        .filter { Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !it.isSealed }
        .map { it.sessionId }

    override fun createStatusIntentSender(sessionId: Int): IntentSender =
        createInstallStatusPendingIntent(context, sessionId).intentSender

    companion object {
        internal fun createInstallStatusPendingIntent(context: Context, sessionId: Int): PendingIntent {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(context, sessionId, Intent(context, UpdateInstallReceiver::class.java), flags)
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface UpdateInstallEntryPoint {
    fun updateController(): DefaultUpdateController
}

class UpdateInstallReceiver internal constructor(
    private val controllerResolver: (Context) -> DefaultUpdateController?,
) : BroadcastReceiver() {
    constructor() : this(::resolveFromHilt)

    override fun onReceive(context: Context, intent: Intent) {
        controllerResolver(context)?.onInstallCallback(intent)
    }

    companion object {
        private fun resolveFromHilt(context: Context): DefaultUpdateController? {
            val app = context.applicationContext ?: return null
            if (app !is GeneratedComponentManagerHolder) return null
            return runCatching {
                EntryPointAccessors.fromApplication(app, UpdateInstallEntryPoint::class.java).updateController()
            }.getOrNull()
        }
    }
}
