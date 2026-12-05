package net.jejer.hipda.feature.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.R
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.settings.*
import net.jejer.hipda.data.update.UpdateFailure
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.feature.common.*
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.update.GITHUB_RELEASES_LATEST_URL
import net.jejer.hipda.service.hasNotificationPermission
import net.jejer.hipda.ui.designsystem.*
import net.jejer.hipda.ui.designsystem.feedback.hiListItemPressIndication
import net.jejer.hipda.ui.designsystem.feedback.hiPressScale
import net.jejer.hipda.ui.designsystem.motion.*
import net.jejer.hipda.ui.designsystem.state.HiLoadingSpinner
import net.jejer.hipda.ui.designsystem.topbar.HiSolidTopBar
import net.jejer.hipda.ui.shell.ForumMetadata
import net.jejer.hipda.ui.shell.ForumMetadataRegistry

private enum class SettingsSubPage { ManageForums, Blacklist }
private enum class SettingsDialogKind { TailText, TailUrl, ForumServer, CacheLimit, QuietBegin, QuietEnd, ErrorLogs }

/** 纯色设置顶栏（委托设计系统统一 [HiSolidTopBar]，零毛玻璃，静止无底线、滚动后 0.5dp 底线淡入）。 */
@Composable
internal fun SettingsSolidTopBar(
    title: String,
    scrolled: Boolean,
    showBack: Boolean,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) = HiSolidTopBar(
    title = title,
    isScrolled = scrolled,
    modifier = modifier,
    showBack = showBack,
    onBack = onBack,
    titleHorizontalPadding = if (showBack && onBack != null) 4.dp else 0.dp,
    endPadding = if (showBack && onBack != null) 4.dp else 16.dp,
)

@Composable
internal fun HiExpandableSection(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = hiExpandVertically(HiMotion.spatialDefault(), expandFrom = Alignment.Top) + hiFadeIn(),
        exit = hiShrinkVertically(HiMotion.exit(HiMotion.spatialDefault()), shrinkTowards = Alignment.Top) + hiFadeOut(),
    ) { content() }
}

/** 5 组设置主目录页（首行独立账号入口 + 5 组设置；单栏点进二级详情，宽屏/铰链作为分组栏常显并高亮当前组，零毛玻璃）。 */
@Composable
fun SettingsGroupsPane(
    selectedGroup: SettingsGroup,
    isSidebar: Boolean,
    showBack: Boolean,
    onBack: (() -> Unit)?,
    onSelectGroup: (SettingsGroup) -> Unit,
    contentPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    highlightSelected: Boolean = isSidebar,
    account: SavedAccount? = null,
    accountAvatarUrl: String? = null,
    onAccountClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val bgColor by animateColorAsState(cs.surface, HiMotion.effectsSlow(), label = "SettingsGroupsBg")
    val scrolled by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }

    Column(modifier.fillMaxSize().background(bgColor)) {
        SettingsSolidTopBar(stringResource(R.string.settings_title), scrolled, showBack, onBack)
        LazyColumn(state = listState, contentPadding = PaddingValues(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            item(key = "settings_account_entry") {
                SettingsAccountEntryRow(
                    account = account,
                    avatarUrl = accountAvatarUrl,
                    highlightSelected = highlightSelected,
                    onClick = onAccountClick,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = cs.outlineVariant.copy(alpha = 0.5f),
                    thickness = 0.5.dp,
                )
            }
            items(SettingsGroup.entries, key = { it.name }) { group ->
                val selected = highlightSelected && group == selectedGroup
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = if (highlightSelected) 8.dp else 0.dp, vertical = 2.dp)
                        .clip(if (highlightSelected) HiShapeTokens.Medium else HiShapeTokens.Small)
                        .background(if (selected) cs.secondaryContainer else Color.Transparent)
                        .defaultMinSize(minHeight = 56.dp)
                        .clickable(remember { MutableInteractionSource() }, hiListItemPressIndication()) { onSelectGroup(group) }
                        .semantics { if (highlightSelected) this.selected = selected }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(settingsGroupIcon(group), null, tint = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                    Text(settingsGroupTitle(group), style = MaterialTheme.typography.titleMedium, color = if (selected) cs.onSecondaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (!highlightSelected) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsAccountEntryRow(
    account: SavedAccount?,
    avatarUrl: String?,
    highlightSelected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val username = account?.username?.trim()?.takeIf { it.isNotEmpty() }
    val displayName = username ?: stringResource(R.string.shell_sidebar_login)
    val initial = username?.take(1)?.uppercase()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (highlightSelected) 8.dp else 0.dp, vertical = 2.dp)
            .clip(if (highlightSelected) HiShapeTokens.Medium else HiShapeTokens.Small)
            .defaultMinSize(minHeight = 56.dp)
            .clickable(remember { MutableInteractionSource() }, hiListItemPressIndication(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(HiShapeTokens.Full)
                .background(if (username != null) cs.primaryContainer else cs.surfaceContainerHigh)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            if (!initial.isNullOrEmpty()) {
                Text(
                    text = initial,
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
            AccountAvatarImage(avatarUrl = if (username != null) avatarUrl else null, size = 32.dp)
        }
        Text(
            text = displayName,
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

/** 5 组设置详情页（含管理版块、黑名单下钻子页；纯色顶栏零毛玻璃；主题切换与旋转均保留滚动位置与未提交文本）。 */
@Composable
fun SettingsDetailPane(
    group: SettingsGroup,
    viewModel: SettingsViewModel,
    onOpenSystemNotificationSettings: () -> Boolean,
    showBack: Boolean,
    onBack: (() -> Unit)?,
    onOpenThread: (ThreadNavArgs) -> Unit,
    externalLinkOpener: ExternalLinkOpener,
    blacklistContent: @Composable (onBack: () -> Unit, contentPadding: PaddingValues) -> Unit,
    contentPadding: PaddingValues,
    isDynamicColorSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    appVersionName: String = BuildConfig.VERSION_NAME,
    updateState: UpdateState = UpdateState.Idle,
    onCheckForUpdates: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var subPage by rememberSaveable(group) { mutableStateOf<SettingsSubPage?>(null) }
    BackHandler(enabled = subPage != null) { subPage = null }
    when (subPage) {
        SettingsSubPage.ManageForums -> { ManageForumsScreen(uiState.settings.followedForums, viewModel::addFollowedForum, viewModel::removeFollowedForum, viewModel::moveFollowedForum, { subPage = null }, contentPadding, modifier); return }
        SettingsSubPage.Blacklist -> { blacklistContent({ subPage = null }, contentPadding); return }
        null -> Unit
    }

    val cs = MaterialTheme.colorScheme
    val bgColor by animateColorAsState(cs.surface, HiMotion.effectsSlow(), label = "SettingsDetailBg")
    val snackbar = LocalPaneSnackbarController.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestViewModel by rememberUpdatedState(viewModel)
    val latestSettings by rememberUpdatedState(uiState.settings)
    var hasSystemNotificationPermission by remember(context) { mutableStateOf(hasNotificationPermission(context)) }
    var notificationPermissionDenied by rememberSaveable { mutableStateOf(false) }
    var pendingEnableNotificationsAfterSettings by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val wasGranted = hasSystemNotificationPermission
                val hasNow = hasNotificationPermission(context)
                hasSystemNotificationPermission = hasNow
                if (hasNow) {
                    notificationPermissionDenied = false
                    if (pendingEnableNotificationsAfterSettings || (!wasGranted && latestSettings.notificationsEnabled)) {
                        pendingEnableNotificationsAfterSettings = false
                        latestViewModel.setNotificationsEnabled(true)
                    }
                } else if (wasGranted && latestSettings.notificationsEnabled) {
                    pendingEnableNotificationsAfterSettings = false
                    notificationPermissionDenied = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationPermissionLauncher = if (LocalActivityResultRegistryOwner.current != null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasSystemNotificationPermission = granted || hasNotificationPermission(context)
            if (granted) {
                notificationPermissionDenied = false
                pendingEnableNotificationsAfterSettings = false
                latestViewModel.setNotificationsEnabled(true)
            } else {
                notificationPermissionDenied = true
                pendingEnableNotificationsAfterSettings = false
                latestViewModel.setNotificationsEnabled(false)
            }
        }
    } else {
        null
    }
    val effectiveNotificationsChecked = uiState.settings.notificationsEnabled && hasSystemNotificationPermission
    val onToggleNotifications: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            notificationPermissionDenied = false
            pendingEnableNotificationsAfterSettings = false
            viewModel.setNotificationsEnabled(false)
        } else {
            val hasNow = hasNotificationPermission(context)
            hasSystemNotificationPermission = hasNow
            when {
                hasNow -> {
                    notificationPermissionDenied = false
                    pendingEnableNotificationsAfterSettings = false
                    viewModel.setNotificationsEnabled(true)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && notificationPermissionLauncher != null -> {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> {
                    notificationPermissionDenied = true
                    pendingEnableNotificationsAfterSettings = false
                    viewModel.setNotificationsEnabled(false)
                }
            }
        }
    }
    val onOpenPermissionSettings: () -> Unit = {
        if (onOpenSystemNotificationSettings()) {
            pendingEnableNotificationsAfterSettings = true
        }
    }
    var activeDialog by rememberSaveable(group) { mutableStateOf<SettingsDialogKind?>(null) }
    var activeAboutDocument by rememberSaveable(group) { mutableStateOf<AboutAssetDocument?>(null) }
    val groupListStates = SettingsGroup.entries.associateWith { g -> key(g) { rememberLazyListState() } }
    val activeListState = groupListStates.getValue(group)
    val scrolled by remember(activeListState) { derivedStateOf { activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 0 } }

    val clearedFmt = stringResource(R.string.settings_cache_cleared)
    val copiedMsg = stringResource(R.string.settings_copied_content)
    val logsEmptyMsg = stringResource(R.string.settings_error_logs_empty)
    val releasePageNoBrowserMsg = stringResource(R.string.routing_error_no_browser)
    val logsTitle = stringResource(R.string.settings_error_logs_title)
    fun showContentSnackbar(msg: String) { scope.launch { snackbar.show(msg, PaneSnackbarTarget.ContentArea) } }
    fun withLogs(onNonEmpty: (String) -> Unit) = viewModel.loadErrorLogs { safe -> if (safe.isBlank()) showContentSnackbar(logsEmptyMsg) else onNonEmpty(safe) }

    Column(modifier.fillMaxSize().background(bgColor), horizontalAlignment = Alignment.CenterHorizontally) {
        SettingsSolidTopBar(settingsGroupTitle(group), scrolled, showBack, onBack)
        AnimatedContent(
            targetState = group,
            transitionSpec = { (hiFadeIn() togetherWith hiFadeOut()).using(null) },
            label = "SettingsGroupDetail",
            modifier = Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth(),
        ) { targetGroup ->
            LazyColumn(
                state = groupListStates.getValue(targetGroup),
                contentPadding = PaddingValues(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                when (targetGroup) {
                    SettingsGroup.Appearance -> appearanceItems(uiState.settings, isDynamicColorSupported, viewModel)
                    SettingsGroup.ForumAndPost -> forumAndPostItems(
                        uiState.settings, viewModel,
                        onOpenManageForums = { subPage = SettingsSubPage.ManageForums },
                        onOpenBlacklist = { subPage = SettingsSubPage.Blacklist },
                        onEditTailText = { activeDialog = SettingsDialogKind.TailText },
                        onEditTailUrl = { activeDialog = SettingsDialogKind.TailUrl },
                    )
                    SettingsGroup.Notification -> notificationItems(
                        settings = uiState.settings,
                        notificationsChecked = effectiveNotificationsChecked,
                        vm = viewModel,
                        onToggleNotifications = onToggleNotifications,
                        notificationPermissionDenied = notificationPermissionDenied,
                        onOpenPermissionSettings = onOpenPermissionSettings,
                        onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
                        onPickBegin = { activeDialog = SettingsDialogKind.QuietBegin },
                        onPickEnd = { activeDialog = SettingsDialogKind.QuietEnd },
                    )
                    SettingsGroup.NetworkAndCache -> networkAndCacheItems(
                        uiState, { activeDialog = SettingsDialogKind.ForumServer }, { activeDialog = SettingsDialogKind.CacheLimit },
                        onClearImageCache = { viewModel.clearImageCache { showContentSnackbar(String.format(clearedFmt, it)) } },
                        onClearWebCache = { viewModel.clearWebCache { showContentSnackbar(String.format(clearedFmt, it)) } },
                    )
                    SettingsGroup.About -> aboutItems(
                        appVersionName = appVersionName,
                        updateState = updateState,
                        onCheckForUpdates = onCheckForUpdates,
                        onOpenReleasePage = {
                            if (!externalLinkOpener.open(GITHUB_RELEASES_LATEST_URL)) showContentSnackbar(releasePageNoBrowserMsg)
                        },
                        onOpenDocument = { activeAboutDocument = it },
                        onViewLogs = { activeDialog = SettingsDialogKind.ErrorLogs; viewModel.loadErrorLogs(null) },
                        onCopyLogs = { withLogs { safe -> runCatching { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(logsTitle, safe)) }; showContentSnackbar(copiedMsg) } },
                        onShareLogs = { withLogs { safe -> runCatching { val s = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, logsTitle); putExtra(Intent.EXTRA_TEXT, safe) }; context.startActivity(Intent.createChooser(s, logsTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } },
                    )
                }
            }
        }
    }
    SettingsActiveDialogHost(activeDialog, uiState, viewModel) { activeDialog = null }
    activeAboutDocument?.let { doc ->
        AboutAssetDocumentDialog(document = doc, onDismiss = { activeAboutDocument = null })
    }
}

private fun LazyListScope.appearanceItems(settings: AppSettings, isDynamicColorSupported: Boolean, vm: SettingsViewModel) {
    item("appearance_content") {
        val isEffectivePureBlack = settings.pureBlack && when (settings.themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        Column(Modifier.fillMaxWidth()) {
            SegmentedSettingBlock(
                stringResource(R.string.settings_theme_title),
                listOf(ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system), ThemeMode.LIGHT to stringResource(R.string.settings_theme_light), ThemeMode.DARK to stringResource(R.string.settings_theme_dark)),
                settings.themeMode, vm::setThemeMode,
            )
            SwitchSettingRow(stringResource(R.string.settings_pure_black_title), stringResource(R.string.settings_pure_black_summary), settings.pureBlack, vm::setPureBlack)
            SegmentedSettingBlock(
                stringResource(R.string.settings_light_background_title),
                listOf(
                    LightBackground.STANDARD to stringResource(R.string.settings_light_background_standard),
                    LightBackground.PURE_WHITE to stringResource(R.string.settings_light_background_pure_white),
                    LightBackground.WARM_PAPER to stringResource(R.string.settings_light_background_warm_paper),
                    LightBackground.PALE_GREEN to stringResource(R.string.settings_light_background_pale_green),
                ),
                settings.lightBackground, vm::setLightBackground,
            )
            ThemeSeedSelectorBlock(settings.themeSeed, isDynamicColorSupported, vm::setThemeSeed)
            SegmentedSettingBlock(
                stringResource(R.string.settings_thread_list_layout_title),
                listOf(
                    ThreadListLayout.STANDARD to stringResource(R.string.settings_thread_list_layout_standard),
                    ThreadListLayout.AVATAR to stringResource(R.string.settings_thread_list_layout_avatar),
                ),
                settings.threadListLayout, vm::setThreadListLayout,
            )
            if (!isEffectivePureBlack) {
                SwitchSettingRow(stringResource(R.string.settings_thread_list_zebra_title), null, settings.threadListZebra, vm::setThreadListZebra)
            }
            FontSizeSettingBlock(settings.fontStep, settings.lineSpacing, vm::setFontStep)
            SegmentedSettingBlock(
                stringResource(R.string.settings_line_spacing_title),
                listOf(LineSpacing.COMPACT to stringResource(R.string.settings_line_spacing_compact), LineSpacing.STANDARD to stringResource(R.string.settings_line_spacing_standard), LineSpacing.LOOSE to stringResource(R.string.settings_line_spacing_loose)),
                settings.lineSpacing, vm::setLineSpacing,
            )
            SwitchSettingRow(stringResource(R.string.settings_swipe_back_title), null, settings.swipeBackEnabled, vm::setSwipeBackEnabled)
        }
    }
}

private fun LazyListScope.forumAndPostItems(
    settings: AppSettings,
    vm: SettingsViewModel,
    onOpenManageForums: () -> Unit,
    onOpenBlacklist: () -> Unit,
    onEditTailText: () -> Unit,
    onEditTailUrl: () -> Unit,
) {
    item("manage_forums") {
        val summary = remember(settings.followedForums) { ForumMetadataRegistry.resolveAll(settings.followedForums).joinToString("、") { it.fullName } }
        ClickableSettingRow(stringResource(R.string.settings_manage_forums_title), summary.ifBlank { null }, showChevron = true, onClick = onOpenManageForums)
    }
    item("forum_switch_style") {
        SegmentedSettingBlock(
            stringResource(R.string.settings_forum_switch_title),
            listOf(
                ForumSwitchStyle.TABS to stringResource(R.string.settings_forum_switch_tabs),
                ForumSwitchStyle.SIDEBAR to stringResource(R.string.settings_forum_switch_sidebar),
            ),
            settings.forumSwitchStyle, vm::setForumSwitchStyle,
        )
    }
    item("show_sticky") { SwitchSettingRow(stringResource(R.string.settings_show_sticky_title), null, settings.showStickyThreads, vm::setShowStickyThreads) }
    item("tail") {
        Column(Modifier.fillMaxWidth()) {
            SwitchSettingRow(stringResource(R.string.settings_tail_title), null, settings.tailEnabled, vm::setTailEnabled)
            HiExpandableSection(settings.tailEnabled) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                    ClickableSettingRow(stringResource(R.string.settings_tail_text_title), settings.tailText.ifBlank { null }, onClick = onEditTailText)
                    ClickableSettingRow(stringResource(R.string.settings_tail_url_title), settings.tailUrl.ifBlank { null }, onClick = onEditTailUrl)
                }
            }
        }
    }
    item("blacklist") { ClickableSettingRow(stringResource(R.string.settings_blacklist_title), null, showChevron = true, onClick = onOpenBlacklist) }
}

private fun LazyListScope.notificationItems(
    settings: AppSettings,
    notificationsChecked: Boolean,
    vm: SettingsViewModel,
    onToggleNotifications: (Boolean) -> Unit,
    notificationPermissionDenied: Boolean,
    onOpenPermissionSettings: () -> Unit,
    onOpenSystemNotificationSettings: () -> Boolean,
    onPickBegin: () -> Unit,
    onPickEnd: () -> Unit,
) {
    item("notifications_enabled") {
        Column(Modifier.fillMaxWidth()) {
            SwitchSettingRow(stringResource(R.string.settings_notifications_title), null, notificationsChecked, onToggleNotifications)
            HiExpandableSection(notificationPermissionDenied) {
                NotificationPermissionDeniedBanner(onOpenSettings = onOpenPermissionSettings)
            }
        }
    }
    item("notification_sound") { ClickableSettingRow(stringResource(R.string.settings_notification_sound_title), stringResource(R.string.settings_notification_sound_summary), showChevron = true) { onOpenSystemNotificationSettings() } }
    item("quiet_hours") {
        Column(Modifier.fillMaxWidth()) {
            SwitchSettingRow(stringResource(R.string.settings_quiet_hours_title), null, settings.silentModeEnabled, vm::setSilentModeEnabled)
            HiExpandableSection(settings.silentModeEnabled) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                    ClickableSettingRow(stringResource(R.string.settings_quiet_hours_begin), formatMinutesOfDay(settings.silentBeginMinutes), onClick = onPickBegin)
                    ClickableSettingRow(stringResource(R.string.settings_quiet_hours_end), formatMinutesOfDay(settings.silentEndMinutes), onClick = onPickEnd)
                }
            }
        }
    }
}

@Composable
private fun NotificationPermissionDeniedBanner(onOpenSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = HiShapeTokens.Medium,
        color = cs.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_notification_permission_denied),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onOpenSettings,
                interactionSource = interaction,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).hiPressScale(interaction),
            ) {
                Text(stringResource(R.string.settings_action_open_system_settings))
            }
        }
    }
}

private fun LazyListScope.networkAndCacheItems(
    uiState: SettingsUiState,
    onEditForumServer: () -> Unit,
    onPickCacheLimit: () -> Unit,
    onClearImageCache: () -> Unit,
    onClearWebCache: () -> Unit,
) {
    item("forum_server") { ClickableSettingRow(stringResource(R.string.settings_forum_server_title), uiState.settings.forumServer, onClick = onEditForumServer) }
    item("image_cache_limit") { ClickableSettingRow(stringResource(R.string.settings_image_cache_limit_title), formatCacheLimitMb(uiState.settings.imageCacheLimitMb), onClick = onPickCacheLimit) }
    cacheClearRow("clear_image_cache", R.string.settings_clear_image_cache_title, uiState.isClearingImageCache, { stringResource(R.string.settings_cache_used, formatCacheSizeBytes(uiState.imageCacheSizeBytes)) }, onClearImageCache)
    cacheClearRow("clear_web_cache", R.string.settings_clear_web_cache_title, uiState.isClearingWebCache, { null }, onClearWebCache)
}

private fun LazyListScope.cacheClearRow(key: String, titleRes: Int, clearing: Boolean, idleSummary: @Composable () -> String?, onClick: () -> Unit) {
    item(key) {
        ClickableSettingRow(
            title = stringResource(titleRes),
            summary = if (clearing) stringResource(R.string.settings_cache_clearing) else idleSummary(),
            enabled = !clearing,
            trailing = if (clearing) ({ HiLoadingSpinner(Modifier.size(20.dp), strokeWidth = 2.dp) }) else null,
            onClick = onClick,
        )
    }
}

private fun LazyListScope.aboutItems(
    appVersionName: String,
    updateState: UpdateState,
    onCheckForUpdates: () -> Unit,
    onOpenReleasePage: () -> Unit,
    onOpenDocument: (AboutAssetDocument) -> Unit,
    onViewLogs: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit,
) {
    item("version") { ClickableSettingRow(stringResource(R.string.settings_version_title), appVersionName, enabled = false, onClick = {}) }
    item("check_update") {
        val checking = updateState is UpdateState.Checking
        val availableVersion = when (updateState) {
            is UpdateState.Available -> updateState.manifest.versionName
            is UpdateState.Downloading -> updateState.manifest.versionName
            is UpdateState.NeedsInstallPermission -> updateState.manifest.versionName
            is UpdateState.ConfirmInstall -> updateState.manifest.versionName
            is UpdateState.Installing -> updateState.manifest.versionName
            else -> null
        }
        val summary = when {
            checking -> stringResource(R.string.update_settings_checking)
            updateState is UpdateState.UpToDate -> stringResource(R.string.update_settings_up_to_date)
            availableVersion != null -> stringResource(R.string.update_settings_available, availableVersion)
            updateState is UpdateState.Failed && updateState.failure == UpdateFailure.Check ->
                stringResource(R.string.update_settings_check_failed)
            else -> null
        }
        ClickableSettingRow(
            title = stringResource(R.string.update_settings_check_title),
            summary = summary,
            enabled = !checking,
            trailing = if (checking) ({ HiLoadingSpinner(Modifier.size(20.dp), strokeWidth = 2.dp) }) else null,
            onClick = onCheckForUpdates,
        )
    }
    item("release_page") { ClickableSettingRow(stringResource(R.string.settings_about_release_page), null, showChevron = true, onClick = onOpenReleasePage) }
    item("release_notes") { ClickableSettingRow(stringResource(R.string.settings_about_release_notes), null, showChevron = true) { onOpenDocument(AboutAssetDocument.ReleaseNotes) } }
    item("donors") { ClickableSettingRow(stringResource(R.string.settings_about_donors), null, showChevron = true) { onOpenDocument(AboutAssetDocument.Donors) } }
    item("license") { ClickableSettingRow(stringResource(R.string.settings_about_license), null, showChevron = true) { onOpenDocument(AboutAssetDocument.License) } }
    item("error_logs") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_error_logs_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.settings_error_logs_view to onViewLogs, R.string.settings_error_logs_copy to onCopyLogs, R.string.settings_error_logs_share to onShareLogs).forEach { (resId, action) ->
                    val interaction = remember { MutableInteractionSource() }
                    TextButton(action, Modifier.defaultMinSize(64.dp, 48.dp).hiPressScale(interaction), interactionSource = interaction) { Text(stringResource(resId)) }
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentedSettingBlock(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        HiSegmentedControl(options.map { it.second }, options.indexOfFirst { it.first == selected }) { onSelect(options[it].first) }
    }
}

@Composable
private fun ThemeSeedSelectorBlock(selectedSeed: String, isDynamicColorSupported: Boolean, onSelectSeed: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val themeState = HiTheme.state
    val isWallpaperSaved = selectedSeed.equals(AppSettings.THEME_SEED_WALLPAPER, ignoreCase = true)
    val isWallpaperActive = isDynamicColorSupported && isWallpaperSaved
    val effectiveSelectedId = when {
        isWallpaperActive -> null
        isWallpaperSaved -> HiColorPresets.Brand.id
        else -> selectedSeed
    }
    val swatchColors = remember(themeState.darkTheme, themeState.lightBackground) {
        HiColorPresets.ALL.map { preset ->
            hiColorSchemeFromSeed(
                seedColor = preset.color,
                darkTheme = themeState.darkTheme,
                lightBackground = themeState.lightBackground,
            ).primary
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_theme_color_title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface, modifier = Modifier.padding(horizontal = 16.dp))
        if (isDynamicColorSupported) {
            SwitchSettingRow(
                stringResource(R.string.settings_theme_color_wallpaper),
                summary = null,
                checked = isWallpaperSaved,
            ) { checked -> onSelectSeed(if (checked) AppSettings.THEME_SEED_WALLPAPER else HiColorPresets.Brand.id) }
        }
        FlowRow(
            Modifier.padding(horizontal = 16.dp).alpha(if (isWallpaperActive) 0.55f else 1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HiColorPresets.ALL.forEachIndexed { index, preset ->
                val isSelected = effectiveSelectedId == preset.id
                val swatchColor = swatchColors[index]
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier.size(48.dp).clip(HiShapeTokens.Full)
                        .clickable(interaction, hiListItemPressIndication()) { onSelectSeed(preset.id) }
                        .hiPressScale(interaction)
                        .semantics { contentDescription = preset.label; selected = isSelected; role = Role.RadioButton },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier.size(32.dp).border(2.dp, swatchColor, HiShapeTokens.Full),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(modifier = Modifier.size(24.dp).clip(HiShapeTokens.Full).background(swatchColor))
                        }
                    } else {
                        Box(
                            modifier = Modifier.size(28.dp).clip(HiShapeTokens.Full).background(swatchColor)
                                .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f), HiShapeTokens.Full),
                        )
                    }
                }
            }
        }
    }
}

private val FontSizeDecreaseIcon: ImageVector by lazy {
    ImageVector.Builder("Settings.FontSizeDecrease", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(18f, 13f); horizontalLineTo(6f)
            curveToRelative(-0.55f, 0f, -1f, -0.45f, -1f, -1f)
            reflectiveCurveToRelative(0.45f, -1f, 1f, -1f)
            horizontalLineToRelative(12f)
            curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
            reflectiveCurveToRelative(-0.45f, 1f, -1f, 1f); close()
        }
    }.build()
}

internal fun resolveFontStepFromSliderValue(rawValue: Float): Int =
    rawValue.roundToInt().coerceIn(0, HiFontSizeStep.entries.lastIndex)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FontSizeSettingBlock(fontStep: Int, lineSpacing: LineSpacing, onSelectStep: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val stepEnum = remember(fontStep) { HiThemeSettingsAdapter.resolveFontSizeStep(fontStep) }
    val maxStep = HiFontSizeStep.entries.lastIndex
    val stepLabel = "${stepEnum.baseSp.toInt()}sp"
    val linePreset = when (lineSpacing) { LineSpacing.COMPACT -> HiLineHeightPreset.COMPACT; LineSpacing.STANDARD -> HiLineHeightPreset.STANDARD; LineSpacing.LOOSE -> HiLineHeightPreset.RELAXED }
    val previewTokens = remember(stepEnum, linePreset) { hiTypographyTokens(stepEnum, linePreset) }
    val targetValue = stepEnum.ordinal.toFloat()
    val sliderState = remember(maxStep) { SliderState(value = targetValue, steps = HiFontSizeStep.entries.size - 2, trackRange = 0f..maxStep.toFloat()) }
    if (sliderState.value != targetValue) sliderState.value = targetValue

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HiCappedFontScale {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_font_size_title), style = MaterialTheme.typography.titleMedium, color = cs.onSurface, modifier = Modifier.weight(1f))
                Text(stepLabel, style = MaterialTheme.typography.labelLarge, color = cs.primary)
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = HiShapeTokens.Medium, color = cs.surfaceContainerLow) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.settings_font_preview_title), style = previewTokens.threadTitle, color = cs.onSurface)
                Text(stringResource(R.string.settings_font_preview_body), style = previewTokens.postBody, color = cs.onSurfaceVariant)
            }
        }
        HiCappedFontScale {
            val stepButtonColors = IconButtonDefaults.iconButtonColors(
                contentColor = cs.onSurface,
                disabledContentColor = cs.onSurface.copy(alpha = 0.38f),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val decInt = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { onSelectStep((stepEnum.ordinal - 1).coerceAtLeast(0)) },
                    enabled = stepEnum.ordinal > 0,
                    colors = stepButtonColors,
                    interactionSource = decInt,
                    modifier = Modifier.size(48.dp).hiPressScale(decInt),
                ) { Icon(FontSizeDecreaseIcon, stringResource(R.string.settings_font_size_decrease)) }
                val sliderInteraction = remember { MutableInteractionSource() }
                // 标准 Box 解除 Row.weight(1f) 紧最小宽约束，并为 M3 Slider 10dp 水平无障碍聚焦外扩留白
                Box(Modifier.weight(1f).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    Slider(
                        state = sliderState,
                        onValueChange = { onSelectStep(resolveFontStepFromSliderValue(it)) },
                        colors = SliderDefaults.colors(inactiveTrackColor = cs.surfaceContainerHighest),
                        interactionSource = sliderInteraction,
                        thumb = {
                            Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                                SliderDefaults.Thumb(interactionSource = sliderInteraction)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 48.dp).semantics { stateDescription = stepLabel },
                    )
                }
                val incInt = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { onSelectStep((stepEnum.ordinal + 1).coerceAtMost(maxStep)) },
                    enabled = stepEnum.ordinal < maxStep,
                    colors = stepButtonColors,
                    interactionSource = incInt,
                    modifier = Modifier.size(48.dp).hiPressScale(incInt),
                ) { Icon(Icons.Rounded.Add, stringResource(R.string.settings_font_size_increase)) }
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(title: String, summary: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) =
    ClickableSettingRow(title, summary, role = Role.Switch, toggleChecked = checked, trailing = { Switch(checked = checked, onCheckedChange = null) }) { onCheckedChange(!checked) }

@Composable
private fun ClickableSettingRow(
    title: String,
    summary: String?,
    showChevron: Boolean = false,
    enabled: Boolean = true,
    role: Role? = null,
    toggleChecked: Boolean? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp)
            .then(
                when {
                    !enabled -> Modifier
                    toggleChecked != null -> Modifier.toggleable(toggleChecked, remember { MutableInteractionSource() }, hiListItemPressIndication(), role = role) { onClick() }
                    else -> Modifier.clickable(remember { MutableInteractionSource() }, hiListItemPressIndication(), role = role, onClick = onClick)
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            trailing != null -> trailing()
            showChevron -> Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

/** 管理版块页：增删与排序关注版块，实时写入 [SettingsRepository]（零毛玻璃）。 */
@Composable
fun ManageForumsScreen(
    followedForumIds: List<Int>,
    onAddForum: (Int) -> Unit,
    onRemoveForum: (Int) -> Unit,
    onMoveForum: (Int, Int) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val scrolled by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
    val followed = remember(followedForumIds) { ForumMetadataRegistry.resolveAll(followedForumIds) }
    val available = remember(followedForumIds) { followedForumIds.toSet().let { set -> ForumMetadataRegistry.BuiltInForums.filterNot { it.fid in set } } }

    Column(modifier.fillMaxSize().background(cs.surface)) {
        SettingsSolidTopBar(stringResource(R.string.settings_manage_forums_title), scrolled, showBack = true, onBack = onBack)
        LazyColumn(state = listState, contentPadding = PaddingValues(top = 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            item("hdr_f") { Text(stringResource(R.string.settings_manage_forums_followed), style = MaterialTheme.typography.labelLarge, color = cs.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }) }
            itemsIndexed(followed, key = { _, f -> "f_${f.fid}" }) { idx, forum ->
                ForumRow(forum, Modifier.animateItem(HiMotion.effectsDefault(), HiMotion.spatialDefault(), HiMotion.exit(HiMotion.effectsDefault()))) {
                    IconButton({ onMoveForum(idx, idx - 1) }, Modifier.defaultMinSize(48.dp, 48.dp), enabled = idx > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "${stringResource(R.string.settings_manage_forums_move_up)} ${forum.fullName}") }
                    IconButton({ onMoveForum(idx, idx + 1) }, Modifier.defaultMinSize(48.dp, 48.dp), enabled = idx < followed.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "${stringResource(R.string.settings_manage_forums_move_down)} ${forum.fullName}") }
                    IconButton({ onRemoveForum(forum.fid) }, Modifier.defaultMinSize(48.dp, 48.dp)) { Icon(Icons.Rounded.Close, "${stringResource(R.string.settings_manage_forums_remove)} ${forum.fullName}") }
                }
            }
            if (available.isNotEmpty()) {
                item("hdr_a") {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = cs.outlineVariant.copy(alpha = 0.6f))
                    Text(stringResource(R.string.settings_manage_forums_available), style = MaterialTheme.typography.labelLarge, color = cs.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() })
                }
                items(available, key = { "a_${it.fid}" }) { forum ->
                    ForumRow(forum, Modifier.animateItem(HiMotion.effectsDefault(), HiMotion.spatialDefault(), HiMotion.exit(HiMotion.effectsDefault()))) {
                        IconButton({ onAddForum(forum.fid) }, Modifier.defaultMinSize(48.dp, 48.dp)) { Icon(Icons.Rounded.Add, "${stringResource(R.string.settings_manage_forums_add)} ${forum.fullName}", tint = cs.primary) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ForumRow(forum: ForumMetadata, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(32.dp).clip(HiShapeTokens.Small).background(cs.surfaceContainerHigh), Alignment.Center) {
            if (forum.icon != null) Icon(forum.icon, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
            else Text(forum.badgeMonogram, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        Text(forum.fullName, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsActiveDialogHost(dialog: SettingsDialogKind?, uiState: SettingsUiState, vm: SettingsViewModel, onDismiss: () -> Unit) {
    val urlErr = stringResource(R.string.settings_url_invalid)
    when (dialog) {
        SettingsDialogKind.TailText -> TextInputDialog(stringResource(R.string.settings_tail_text_title), uiState.settings.tailText, { null }, onDismiss) { vm.setTailText(it); onDismiss() }
        SettingsDialogKind.TailUrl -> TextInputDialog(stringResource(R.string.settings_tail_url_title), uiState.settings.tailUrl, { if (SettingsUrlValidator.validateTailUrl(it) == null) urlErr else null }, onDismiss) { if (vm.setTailUrl(it)) onDismiss() }
        SettingsDialogKind.ForumServer -> TextInputDialog(stringResource(R.string.settings_forum_server_title), uiState.settings.forumServer, { if (SettingsUrlValidator.validateForumServer(it) == null) urlErr else null }, onDismiss) { if (vm.setForumServer(it)) onDismiss() }
        SettingsDialogKind.CacheLimit -> AlertDialog(
            onDismissRequest = onDismiss, shape = HiShapeTokens.Large,
            title = { Text(stringResource(R.string.settings_image_cache_limit_title)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    IMAGE_CACHE_LIMIT_OPTIONS_MB.forEach { mb ->
                        Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.RadioButton) { vm.setImageCacheLimitMb(mb); onDismiss() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(mb == uiState.settings.imageCacheLimitMb, onClick = null); Text(formatCacheLimitMb(mb), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onDismiss, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_close)) } },
        )
        SettingsDialogKind.QuietBegin, SettingsDialogKind.QuietEnd -> {
            val isBegin = dialog == SettingsDialogKind.QuietBegin
            val mins = Math.floorMod(if (isBegin) uiState.settings.silentBeginMinutes else uiState.settings.silentEndMinutes, 24 * 60)
            val state = rememberTimePickerState(mins / 60, mins % 60, is24Hour = true)
            AlertDialog(
                onDismissRequest = onDismiss, shape = HiShapeTokens.Large,
                properties = DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.padding(horizontal = 24.dp).widthIn(min = 280.dp, max = 480.dp),
                title = { Text(stringResource(if (isBegin) R.string.settings_quiet_hours_begin else R.string.settings_quiet_hours_end)) },
                text = { TimeInput(state) },
                dismissButton = { TextButton(onDismiss, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_cancel)) } },
                confirmButton = { TextButton({ val m = state.hour * 60 + state.minute; if (isBegin) vm.setSilentBeginMinutes(m) else vm.setSilentEndMinutes(m); onDismiss() }, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_confirm)) } },
            )
        }
        SettingsDialogKind.ErrorLogs -> AlertDialog(
            onDismissRequest = onDismiss, shape = HiShapeTokens.Large,
            title = { Text(stringResource(R.string.settings_error_logs_title)) },
            text = {
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp)) {
                    val logs = uiState.errorLogsText.orEmpty()
                    when {
                        uiState.isLoadingLogs -> HiLoadingSpinner(Modifier.align(Alignment.Center).size(24.dp))
                        logs.isBlank() -> Text(stringResource(R.string.settings_error_logs_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                        else -> Text(logs, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))
                    }
                }
            },
            confirmButton = { TextButton(onDismiss, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_close)) } },
        )
        null -> Unit
    }
}

@Composable
private fun TextInputDialog(title: String, initialValue: String, validator: (String) -> String?, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable(title, initialValue) { mutableStateOf(initialValue) }
    var err by rememberSaveable(title) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, shape = HiShapeTokens.Large,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 24.dp).widthIn(min = 280.dp, max = 480.dp),
        title = { Text(title) },
        text = {
            HiFilledTextField(
                value = text, onValueChange = { text = it; err = null }, singleLine = true, inModal = true, errorText = err,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
            )
        },
        dismissButton = { TextButton(onDismiss, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_cancel)) } },
        confirmButton = { TextButton({ val e = validator(text); if (e != null) err = e else onConfirm(text) }, Modifier.defaultMinSize(48.dp, 48.dp)) { Text(stringResource(R.string.settings_action_confirm)) } },
    )
}

@Composable
internal fun settingsGroupTitle(group: SettingsGroup): String = stringResource(
    when (group) {
        SettingsGroup.Appearance -> R.string.settings_group_appearance
        SettingsGroup.ForumAndPost -> R.string.settings_group_forum_post
        SettingsGroup.Notification -> R.string.settings_group_notification
        SettingsGroup.NetworkAndCache -> R.string.settings_group_network_cache
        SettingsGroup.About -> R.string.settings_group_about
    },
)

private fun settingsGroupIcon(group: SettingsGroup): ImageVector = when (group) {
    SettingsGroup.Appearance -> Icons.Rounded.Settings
    SettingsGroup.ForumAndPost -> Icons.AutoMirrored.Rounded.List
    SettingsGroup.Notification -> Icons.Rounded.Notifications
    SettingsGroup.NetworkAndCache -> Icons.Rounded.Build
    SettingsGroup.About -> Icons.Rounded.Info
}
