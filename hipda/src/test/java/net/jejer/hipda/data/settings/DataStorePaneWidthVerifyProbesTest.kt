package net.jejer.hipda.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import app.cash.turbine.test
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStorePaneWidthVerifyProbesTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private fun newDataStore(file: File, scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { file },
        )

    private fun settingsFile(name: String = "probe_settings.preferences_pb"): File =
        File(tempFolder.newFolder(), name)

    @Test
    fun widthPersistence_atomicMutualExclusion_andOrientationIsolation() = runTest {
        val file = settingsFile()
        val ds = newDataStore(file, backgroundScope)
        val repo = DataStoreSettingsRepository(ds)

        repo.settings.test {
            val initial = awaitItem()
            assertNull(initial.paneMiddleWidthPortraitDp)
            assertNull(initial.paneMiddleWidthLandscapeDp)

            // 非默认 preset 下写入自定义宽 -> 原子置回 DEFAULT 并独立按横竖屏保存
            repo.setPaneSplitLandscape(PaneSplit.BALANCED)
            assertEquals(PaneSplit.BALANCED, awaitItem().paneSplitLandscape)

            repo.setPaneMiddleWidthLandscapeDp(300)
            val afterLandWidth = awaitItem()
            assertEquals(300, afterLandWidth.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.DEFAULT, afterLandWidth.paneSplitLandscape)
            assertNull(afterLandWidth.paneMiddleWidthPortraitDp)

            repo.setPaneSplitPortrait(PaneSplit.COLLAPSED)
            assertEquals(PaneSplit.COLLAPSED, awaitItem().paneSplitPortrait)

            repo.setPaneMiddleWidthPortraitDp(245)
            val afterPortWidth = awaitItem()
            assertEquals(245, afterPortWidth.paneMiddleWidthPortraitDp)
            assertEquals(PaneSplit.DEFAULT, afterPortWidth.paneSplitPortrait)
            assertEquals(300, afterPortWidth.paneMiddleWidthLandscapeDp)

            // 切 preset（如无障碍「均衡」）原子清空同方向自定义宽，另一方向不受影响
            repo.setPaneSplitLandscape(PaneSplit.BALANCED)
            val afterBalanced = awaitItem()
            assertEquals(PaneSplit.BALANCED, afterBalanced.paneSplitLandscape)
            assertNull(afterBalanced.paneMiddleWidthLandscapeDp)
            assertEquals(245, afterBalanced.paneMiddleWidthPortraitDp)

            // 切回 DEFAULT 同样清空自定义宽
            repo.setPaneSplitPortrait(PaneSplit.DEFAULT)
            val afterDefault = awaitItem()
            assertEquals(PaneSplit.DEFAULT, afterDefault.paneSplitPortrait)
            assertNull(afterDefault.paneMiddleWidthPortraitDp)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun widthPersistence_boundaryAndCorruptionFallback_andProcessRestartRecovery() = runBlocking {
        val file = settingsFile("restart.preferences_pb")
        val job1: Job = SupervisorJob()
        val scope1 = CoroutineScope(job1)
        try {
            val ds1 = newDataStore(file, scope1)
            val repo1 = DataStoreSettingsRepository(ds1)

            // 写边界：< 220dp 视为无效并移除键
            repo1.setPaneMiddleWidthLandscapeDp(300)
            assertEquals(300, repo1.settings.first().paneMiddleWidthLandscapeDp)
            repo1.setPaneMiddleWidthLandscapeDp(SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP - 1)
            assertNull(repo1.settings.first().paneMiddleWidthLandscapeDp)

            repo1.setPaneMiddleWidthPortraitDp(0)
            assertNull(repo1.settings.first().paneMiddleWidthPortraitDp)
            repo1.setPaneMiddleWidthPortraitDp(-42)
            assertNull(repo1.settings.first().paneMiddleWidthPortraitDp)

            // 合法下限 220dp 持久化，跨实例重建恢复
            repo1.setPaneMiddleWidthLandscapeDp(300)
            repo1.setPaneMiddleWidthPortraitDp(SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP)
            val rawAfterWrite = ds1.data.first()
            assertEquals(300, rawAfterWrite[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_LANDSCAPE_DP])
            assertEquals(SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP, rawAfterWrite[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_PORTRAIT_DP])
        } finally {
            withContext(NonCancellable) { job1.cancelAndJoin() }
        }

        // 模拟磁盘损坏（直接写入 < 220 脏数据），重启新仓库应安全回退 null
        val job2: Job = SupervisorJob()
        val scope2 = CoroutineScope(job2)
        try {
            val ds2 = newDataStore(file, scope2)
            val repo2 = DataStoreSettingsRepository(ds2)
            val restored = repo2.settings.first()
            assertEquals(300, restored.paneMiddleWidthLandscapeDp)
            assertEquals(SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP, restored.paneMiddleWidthPortraitDp)

            ds2.edit { prefs ->
                prefs[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_LANDSCAPE_DP] = 100
                prefs[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_PORTRAIT_DP] = -5
            }
            val sanitized = DataStoreSettingsRepository(ds2).settings.first()
            assertNull(sanitized.paneMiddleWidthLandscapeDp)
            assertNull(sanitized.paneMiddleWidthPortraitDp)

            repo2.setPaneMiddleWidthLandscapeDp(null)
            assertFalse(ds2.data.first().contains(SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_LANDSCAPE_DP))
        } finally {
            withContext(NonCancellable) { job2.cancelAndJoin() }
        }
    }

    @Test
    fun fakeRepository_matchesRealDataStoreSemantics() = runTest {
        val ds = newDataStore(settingsFile(), backgroundScope)
        val real = DataStoreSettingsRepository(ds)
        val fake = FakeSettingsRepository()

        suspend fun both(op: suspend (SettingsRepository) -> Unit) {
            op(real)
            op(fake)
            assertEquals(real.settings.first(), fake.settings.first())
        }

        both { it.setPaneSplitLandscape(PaneSplit.BALANCED) }
        both { it.setPaneMiddleWidthLandscapeDp(340) }
        both { it.setPaneMiddleWidthPortraitDp(219) }
        both { it.setPaneMiddleWidthPortraitDp(260) }
        both { it.setPaneSplitLandscape(PaneSplit.COLLAPSED) }
        both { it.setPaneMiddleWidthLandscapeDp(null) }
        both { it.setPaneSplitPortrait(PaneSplit.DEFAULT) }
        assertTrue(fake.settings.first() == real.settings.first())
    }
}
