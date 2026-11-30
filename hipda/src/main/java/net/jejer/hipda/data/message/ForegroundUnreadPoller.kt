package net.jejer.hipda.data.message

import android.os.SystemClock
import javax.inject.Inject
import javax.inject.Singleton
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.network.access.AccessPriority

/** 前台主动未读检查节流器：按单调时钟每账号每 60 秒最多 1 次静默轮询，切号重置冷却，遇验证静默放弃。 */
@Singleton
class ForegroundUnreadPoller internal constructor(
    private val notifyRepository: NotifyRepository,
    private val authRepository: AuthRepository,
    private val clockMs: () -> Long,
) {
    @Inject
    constructor(notifyRepository: NotifyRepository, authRepository: AuthRepository) :
        this(notifyRepository, authRepository, SystemClock::elapsedRealtime)

    private val lock = Any()
    private var lastPollUid: String? = null
    private var lastPollStartedAtMs = Long.MIN_VALUE
    private var inFlightUid: String? = null
    private var inFlightGeneration = 0L

    suspend fun pollIfDue(): Boolean {
        val targetUid = authRepository.currentAccount.value?.uid ?: run {
            synchronized(lock) { lastPollUid = null; lastPollStartedAtMs = Long.MIN_VALUE; inFlightUid = null }
            return false
        }
        val myGen = synchronized(lock) {
            val now = clockMs()
            if (lastPollUid != targetUid) { lastPollUid = targetUid; lastPollStartedAtMs = Long.MIN_VALUE; inFlightUid = null }
            if (inFlightUid == targetUid) return false
            if (lastPollStartedAtMs != Long.MIN_VALUE && now - lastPollStartedAtMs < FOREGROUND_POLL_INTERVAL_MS) return false
            lastPollStartedAtMs = now
            inFlightUid = targetUid
            ++inFlightGeneration
        }
        try {
            notifyRepository.pollUnreadCounts(AccessPriority.BackgroundSilent)
            return true
        } finally {
            synchronized(lock) { if (inFlightGeneration == myGen && inFlightUid == targetUid) inFlightUid = null }
        }
    }

    companion object {
        const val FOREGROUND_POLL_INTERVAL_MS: Long = 60_000L
    }
}
