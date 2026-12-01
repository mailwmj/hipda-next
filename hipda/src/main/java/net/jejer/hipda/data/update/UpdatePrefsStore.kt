package net.jejer.hipda.data.update

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal class UpdatePrefsStore(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun getLastAutoCheckAtMs(): Long? = withContext(ioDispatcher) {
        prefs().takeIf { it.contains(KEY_LAST_AUTO_CHECK_AT_MS) }?.getLong(KEY_LAST_AUTO_CHECK_AT_MS, 0L)
    }

    suspend fun setLastAutoCheckAtMs(timestampMs: Long) = withContext(ioDispatcher) {
        prefs().edit(commit = true) { putLong(KEY_LAST_AUTO_CHECK_AT_MS, timestampMs) }
    }

    suspend fun getIgnoredVersionCode(): Int = withContext(ioDispatcher) {
        prefs().getInt(KEY_IGNORED_VERSION_CODE, 0)
    }

    suspend fun setIgnoredVersionCode(versionCode: Int) = withContext(ioDispatcher) {
        prefs().edit(commit = true) { putInt(KEY_IGNORED_VERSION_CODE, versionCode) }
    }

    companion object {
        const val PREFS_NAME: String = "hipda_next_update"
        const val KEY_LAST_AUTO_CHECK_AT_MS: String = "last_auto_check_at_ms"
        const val KEY_IGNORED_VERSION_CODE: String = "ignored_version_code"
    }
}
