# 交接与待办

> 只记当前状态和没做完的事。已完成批次的过程记录不留在这里（卡片与报告存档由维护者私下保管）。用户决策见 `decisions.md`，项目经验见 `lesson.md`。

## 当前状态（2026-12-12）
- 已发布 `v0.6.5`（tag 指向 main `0e1473f`，`versionCode 605`；发版证据见「进行中」首条）。
- 无进行中的卡片；下一批等派发，待办只剩真机确认与「审查遗留建议」。

## 进行中
- 已发布 `v0.6.5`（2026-12-12，tag 指向 main `0e1473f`；发版前含模拟器冒烟的完整 CI 48831095468 全绿，Release run 49042912362；APK `versionCode 605`、`minSdk 26` 由 CI 用 `aapt2 dump badging` 从签名后的 APK 读出并写入 `update.json`，签名证书 SHA-256 `c2f81599…186b` 与 v0.6.4 一致可覆盖安装；`releases/latest/download/update.json` 已实测可读、`releases/latest` 解析到 `v0.6.5`，下载 APK 实测 sha256 `05faf078…287a` 与 size `4720521` 与 `update.json` 一致）。内容：U38 正文顶部完整标题、U37 详情内开帖压入下钻栈（MAI-24/MAI-25）。
- 用户反馈 MAI-24/MAI-25 批次（2026-12-11，决定见 `decisions.md`）已合入 main 并随 0.6.5 发布：U38 正文顶部完整标题 `a081fbc`（Neon；R Sol APPROVE，B1 为卡片截图授权遗漏、负责人补授权；V pi PASS 22/22）；U37 详情内开帖压入下钻栈 `64688d0`（Neon；R Sol 三轮 APPROVE @c026ad5：B1 满栈推入硬切、B2 冗余默认参数、B3 满栈进入中途返回跳位；V pi PASS 15/15 @c026ad5，BASE 上复现 MAI-24）。探针分支 `verify/U37-probes`、`verify/U38-probes` 保留。
- 0.6.3 用户反馈批次（2026-12-05，决定见 `decisions.md`）已合入 main：U35 单栏返回/进入结束帧闪回旧页（主因：退场收敛帧 `clearToIdle()` 把 progress 归零而组合仍在过渡相位；另修 `appState` 晚一帧、玻璃挂起翻转、修饰符链拓扑跳变；R 由 Carbon→Sol 三轮 + 负责人 fixcheck @ad2bcad，V PASS 19/19，BASE 上同探针复现帧 16 位移 820.97→0；合入 `2a8f83f`）；U36 关于页 `发布页` 改开 GitHub Releases + 主动进入搜索自动弹键盘（R Sol 两轮 + 负责人 fixcheck @9ae7496，V PASS 19/19；合入 `c7b3295`）。已随 0.6.4 发布，闪屏修复待反馈用户升级后真机确认。
- 已发布 `v0.6.4`（2026-12-05，tag 指向 main `123a8f1`；发版前含模拟器冒烟的完整 CI 47507451259 全绿，Release run 47508672279；APK `versionCode 604`，签名证书 SHA-256 `c2f81599…186b` 与 v0.6.3 一致可覆盖安装；`releases/latest/download/update.json` 已实测可读，sha256 与 size 与 APK 一致）。内容：U35 闪屏回归、U36 发布页与搜索自动弹键盘。
- 本批接受的残留风险：U35 落位那一帧内的第二次输入（新手势起手、再按返回、等值深链重开）；落位前连按两次跨两级时硬切（无旧页回屏）。U36 三栏右栏已有帖子时再点已选中「搜索」不聚焦。
- 后续卡（未开）：壳层玻璃时序——短消息→消息根页首帧根页 `LayerBackdrop` 缺失（胶囊按 appState 隐藏 + `DisposableEffect` 需求登记在帧末）、松手提交时退场顶页实时→挂起与论坛顶栏玻璃源切换（需真机 120fps 复核）、三栏/铰链同级淡入淡出瞬时采样源 3 / 标记峰值 5（V-U35 观察，0.6.3 即如此）；测试偶发：`MinePagesBehaviorTest.rM6PolishS1_…`（`FavoritesViewModel` 撤销竞态）、`HiSegmentedControlTest`。
- 模型配额：antigravity Carbon/Hydrogen/Neon 当日配额用尽时审查改 Sol、验证本批临时改用 DeepSeek 新会话（与实现会话独立，探针沿用 Sol 所写）。
- 已发布 `v0.6.3`（2026-12-02，tag 指向 main `08a2234`；发版前含模拟器冒烟的完整 CI 46902563695 全绿，Release run 46904936082；APK `versionCode 603`，签名证书 SHA-256 `c2f81599…186b` 与 v0.6.2 一致可覆盖安装；`update.json` 已实测可读，sha256 与 size 与 APK 一致）。内容：U32、U33、U34。
- 0.6.3 批次（2026-12-02）已全部合入 main：U32 回复整帖去人名占位 + 草稿恢复引用可清空（R-U32 APPROVE @3ae69b6，合入 `83a3df9`）；U34 微信式单栏返回与进入动画（R-U34 APPROVE、V-U34 PASS @a3ed36c，合入 `1b7e4c3`）；U33 详情工具条随滚隐显（R-U33 APPROVE @ba479b6、V-U33 PASS @a7a1439，合入 `5ae7aeb`）。探针分支 `verify/U33-probes`、`verify/U34-probes` 保留。随 0.6.3 发布。待真机确认：微信式返回手感、工具条随滚隐显。
- 已发布 `v0.6.2`（2026-12-02，tag 指向 main `dcebb15`；发版前含模拟器冒烟的完整 CI 46835999730 全绿，Release run 46838013587；APK `versionCode 602`，签名证书 SHA-256 `c2f81599…186b` 与 v0.6.1 一致可覆盖安装；`update.json` 已实测可读，sha256 与 size 与 APK 一致）。内容：U29 单栏整屏右滑返回（设置开关默认开）+ 单栏返回跟手动画（R-U29 APPROVE @60b6520，V-U29 PASS）；U31 侧边栏模式去底部胶囊、四个根页菜单按钮与未读角标、顶栏不收起（R-U31 APPROVE @63df53f）；U30 根页右滑跟手拉出侧栏、与 U29 共用手势判定（R-U30 APPROVE @45d8007，V-U30 PASS）。独立探针分支 `verify/U29-probes`、`verify/U30-probes` 保留。
- 已发布 `v0.6.1`（2026-12-02，tag 指向 main `f56e97e`；发版前含模拟器冒烟的完整 CI 46711223482 全绿，Release run 46713315970；APK `versionCode 601`，签名证书 SHA-256 `c2f81599…186b` 与 v0.6.0 一致可覆盖安装；`update.json` 已实测可读，sha256 与 size 与 APK 一致）。内容：G4 降级态（省电等）贴边顶栏不画描边（R-G4 APPROVE @a22be1e）；顺带修复 `MessagesViewModelMockWebServerTest` 的 `isSending` 竞态（回包改为断言后入队）。
- 已发布 `v0.5.3`（2026-12-01，tag 指向 main `c55befd`；发版前 main CI 46513705891 与模拟器冒烟 46515576593 全绿，Release run 46516458682；APK `versionCode 503`，签名证书 SHA-256 `c2f81599…186b` 与 v0.5.2 一致可覆盖安装）。内容：U21 护眼背景、U22 窄屏侧边栏、U23 字号 30sp、U24 登录失败原因与日志、U25 斑马格、M1 未读同步与短消息头像、M3 版主高亮、T1 截图比对脚本。迭代分支 `iter/0.5.3` 已合回 main。
- 已发布 `v0.6.0`（2026-12-01，tag 指向 main `e175f4a`；发版前含模拟器冒烟的完整 CI 46583193450 全绿，Release run 46584719043；APK `versionCode 600`，签名证书 SHA-256 `c2f81599…186b` 与 v0.5.3 一致可覆盖安装；`releases/latest/download/update.json` 已实测可读，sha256 与 size 与 APK 一致）。内容：UPD-1/UPD-2 应用内检查更新、U26 帖子列表头像布局 / 斑马格开关 / 通栏选中、U27 中栏下限 160dp（顺带修复 Buy & Sell 选分类双请求的既有问题）、U28 搜索页紧凑化、C1 降彩度配色、M2 中栏连续拖动与论坛重选。
- 待用户决定：C2「20 个预设精简为 8 个低彩度精选色 + HiPDA 蓝种子色改 `#467A9B`」（方案见 `hipda-next.wt/_reports/RS-COLOR.md` 3.2，R-C1 备忘：暖纸侧栏胶囊微冷、圆点明度一并在 C2 收口）。
- 待真机确认：应用内更新的真机覆盖安装链路（0.6.1 已发布，可以开始），用 0.6.0 走一遍（检查 → 下载 → 未知来源授权 → 系统确认安装）；0.5.x 用户需手动下载 0.6.0。
- 已发布 `v0.5.3`（2026-12-01，tag 指向 main `c55befd`；发版前 main CI 46513705891 与模拟器冒烟 46515576593 全绿，Release run 46516458682；APK `versionCode 503`，签名证书 SHA-256 `c2f81599…186b` 与 v0.5.2 一致可覆盖安装）。内容：U21 护眼背景、U22 窄屏侧边栏、U23 字号 30sp、U24 登录失败原因与日志、U25 斑马格、M1 未读同步与短消息头像、M3 版主高亮、T1 截图比对脚本。迭代分支 `iter/0.5.3` 已合回 main。
- M2 已合入 main（`02459ca`；同步 main 后 CI 46541214658 全绿），随 0.6.0 发布。
- 0.6.0 进行中（发版已授权，见 `decisions.md` 2026-12-01）。卡片与报告在 `hipda-next.wt/_cards`、`_reports`：
  - UPD-1 检查更新核心（Neon 实现中；接口提交 `605c153`；完成后 R Carbon + V Hydrogen）。
  - UPD-2 检查更新界面（Neon 实现中，基于 `605c153`；已更正为不改 `SettingsViewModel.kt`）。UPD-1 合入后需把 main 合进 UPD-2 再跑 CI。
  - U26 帖子列表头像布局 / 斑马格开关 / 选中高亮 / 窄行规则（Neon，R）；U27 中栏下限 160dp + 窄顶栏（Neon，R + V）；U28 搜索页紧凑化（Neon，R）。三卡已按 Carbon 审卡 PR-U26-28 的 B1–B7 修订。
  - C1 降彩度配色（卡已写，Carbon 审卡 PR-C1 中；实现者并发已满 5，等空位派发）。C2「20 → 8 预设 + 换 HiPDA 蓝种子色」等用户决定。
  - 全部合入后：批次末基线重录卡（统一 `recordRoborazziDebug`，R 目视）→ main CI + 模拟器冒烟 → REL-0.6.0（versionCode 600、更新说明）→ 发布。
- 0.5.3 迭代（2026-11-30 起）：本迭代所有提交推到 `iter/0.5.3`（从 main `c403fba` 拉出，CI 已对 `iter/**` 开启），卡片分支从它拉出、审查通过后合入它，不直接合入 main；迭代结束再整体合回 main。卡片：U21 护眼背景、U24 登录失败原因与日志（实现中）、U25 帖子列表斑马格（起草中）、U22 窄屏版块切换（U21 合入后）、U23 字号 30sp（U25 合入后）。待诊断：荣耀 Magic V 不进双栏。
- 已发布 `v0.5.2`（2026-11-30，tag 指向 `e2c9aed`；发版前 CI `46361582326` 含模拟器冒烟全绿，Release run `46362890140`；APK `versionCode 502`，签名证书 SHA-256 `c2f81599…186b` 与 v0.5.1 一致可覆盖安装）。内容：U18 底部胶囊玻璃、U19 切版块顶栏不跳、U20 胶囊缩小到 56dp（R-U20 APPROVE @c4de4ae）。调试预发布 `debug-0c52b69` 已删除。
- U18 已合入（底部胶囊 `BottomPill` 玻璃档，R-U18 APPROVE @2f98632 by Carbon，CI 46339572196）。
- U19 已合入（切版块时顶栏上行保持收起/展开，收起态切到顶部版块对齐不留空条，切换只请求第 1 页；R-U19 APPROVE @52fd03b，V-U19 首轮 FAIL B1 多发第 2 页 → 修复 @d0df003 复验 PASS，CI 46349108378）。
- U16 已合入 `main`（`5cc2514`，R-U16 APPROVE）；0.5.1 更新说明已补（`0e66398`）。
- U17 已合入（`f652997`，R-U17 APPROVE）；0.5.1 更新说明已同步（`ad1e704`）。
- CI-fast 已合入（`da12e99`）；README 配图已按 U16 重做并合入（`7e3b1e9`，脚本 `docs/screenshots/make_readme_shots.py`）。
- 已发布 `v0.5.1`（tag 指向 `12a314f`，模拟器冒烟 CI `46288611578` 全绿，Release run `46289680689`；APK 签名证书 SHA-256 `c2f81599…186b` 与 v0.5 一致，可覆盖安装）。

## 待真机确认
- 0.6.5 U37 下钻栈手感：帖内站内链接与资料页「TA 的帖子」两条入口都逐级返回；满 10 层后再压入时截回已有那层；单栏与三栏各自的表现。
- 0.6.5 U38 正文顶部完整标题与顶栏标题的交接：滚到标题被顶栏遮住时淡入、回滚时隐藏，三栏右栏与单栏都看一遍。
- 应用内更新链路：用 0.6.4 → 0.6.5 走一遍（检查 → 下载 → 未知来源授权 → 系统确认安装），顺带确认覆盖安装不丢登录态。
- 0.6.4 闪屏修复：反馈用户升级 0.6.4 后确认单栏返回/进入结束帧不再闪（用户 2026-12-05 决定直接发正式版，不先发调试包）。
- 0.6.4 U36 键盘自动弹出：从底部导航、侧栏、桌面快捷方式进入搜索时的弹键盘时机与返回再进入不弹的手感。
- 0.5.3 护眼背景：Fold8 上看暖纸/淡绿彩度；暖纸下底部胶囊选中态对比度约 4.21:1（R-U21 记录）。
- 0.5.3 未读同步（M1）：真实站点 `forumdisplay.php` 页头 `a#prompt_pm` 是否实时、非空 `notice.php` 提醒页结构——测试只用离线构造夹具；登录后收一条短消息/回复看底栏角标与「提醒」直落。
- 荣耀 Magic V 不进双栏：诊断为窗口宽度 600–679dp（显示大小偏大），已整理给用户的确认问题（显示大小、开发者选项最小宽度、应用显示比例、不要开平行视界）；未改代码。
- 窄屏切版块顶栏不跳（U19）：用户用调试包没测成（调试包与正式版同包名、需卸载正式版，「HiPDA 预览」图标是组件页），在 0.5.2 正式包上确认。
- Fold8 物理半开（自然展开方向、竖向铰链）没有切到铰链双栏；`calculateShellPaneLayout` 正确，疑似 `hingeList` 没拿到竖向分隔铰链。debug 包「HiPDA 预览」里有铰链读数页（G3），半折时看读数即可区分是系统没上报还是读取有误。
- 看图偶发停在缩略图位置、双击后连底层正文一起放大：缩略图未透传已修（U8）；「底层正文放大」代码上不成立，系统放大功能已排除，需要当时的截图确认放大的是不是图片本身的内容。
- 帖子底部工具条与内联跳页条在真机上的模糊效果（G3 修复后未在真机看过）。
- 底部导航胶囊液态透镜的按压/拖动手感、真机 AGSL 折射与色散（U7）。
- 120Hz 三栏滚动帧率（3 块实时玻璃）；快速甩动时上方图片解码完成是否打断惯性（R-E2b S2）。
- 安全提问答错时真实站点返回原文，确认是否缺「登录失败」前缀（R-E15 S5）。
- `MainActivity` 为 `singleTop`，外部应用不带 `NEW_TASK` 拉起时留在调用方任务栈，按使用习惯确认是否要改（R-M7-1 S2）。

## 审查遗留建议（未做，按需开卡）
- 测试偶发（需排查，涉及请求上限）：`ThreadBottomToolbarAutoHideTest.acceptance7_mockWebServerAutoLoad_scrollHideDoesNotTriggerExtraNextPageRequests` 在 V-U37 探针 CI 48827238931 抖红（下一批请求 2 而非 1），重跑绿；与 V-U38 观察的短页连续补批可能同源，先在 main 上复现再定是否回归。`MessagesViewModelMockWebServerTest` 在 CI 48778446675 挂起 2 小时（无超时 `takeRequest()`，R-U37 判为既有）；建议给 CI 单测加超时（改 `build.gradle.kts`，需用户同意）。
- R-U38：引用跳楼截图在顶栏标题淡入完成后再捕获；补「`uiState.title` 为空、`args.title` 兜底」时的楼层下标用例。V-U38 观察：全部页面都很短时单次手势连续补 2 批（`[1,2,3]`），未在 origin/main 上确认是否既有，需对照自动续载上限规则核查。
- 既有问题（pre-existing）：停用横滑的列表（侧边栏模式、≥600dp 侧栏模式）在单行内横向拖动松手会被判为点击打开帖子（V-U22，`ForumPane.kt:163`）。
- R-U23：debug 预览样张文案仍写「五档字号」；R-M3：`ThreadListRow.kt:92,98` 显式 `minContrastRatio` 与默认值相同可省略。
- 底部胶囊尺寸（R-U20）：`ShellIndicatorLayout.kt:72` 的 `BottomPillLineHeightStyle` 补注释说明 `Mode.Tight` 只用于固定的中文导航短标签；`HiShellScrollAndPressTest.kt:927` 提示文案「64dp」与 `product-design.md:210` 的「72dp」历史论证可同步。
- 切版块顶栏（R-U19）：`ForumPane` 里一次性对齐标记 `booleanArrayOf(true)` 可换成具名包装，提高可读性。
- 底部胶囊（R-U18）：去掉 `HiGlassBackdropConfig.specularHighlightEnabled` 冗余派生属性与重复令牌 `BottomPillBlurSaturation`；`HiNavigationPill` 对 `glassSuspended` 的重复判断可合并；真机定稿着色后在对比度单测补 `BottomPill` 用例。
- 账号头像（R-U17）：测试桩改用默认参数以删去插槽过渡重载（约省 25 行）、折行超长定义；账号浮层循环补 `key(account.uid)`；`AccountAvatarEntriesU17Test` 补切号/删号后的地址断言。
- `NextAppRootOfflineImageLoaderScanTest`（355 行源码扫描）在已有 Coil SPI 外网拦截下偏重，有误报/漏报风险，可收敛为检查拦截记录的轻量 TestRule（R-U16 R2-S1）。
- 收藏页三栏没有选中高亮（U12 未做，需改外壳与槽位接线）。
- 自动加载：断网下拉刷新可能多试探一次下一页（R-U12 R2-S1）；论坛暂停后的手动续载已有上限。
- U15b 可精简约 55 行：`PostImageBlock` 图片大小改单个 `Text` + 不换行空格、`HiStateAction` 还原为 data class、去掉内层冗余 `Surface`；需登录错误页在内容重载前约 150ms 可能闪出「查看详情」，改为统一传 `displayDetails`（R-U15b）。
- 侧栏 `HiSidebarAccount` / `onAccountClick` 兼容参数可清理（R-U15a）。
- 切主题瞬间玻璃可能有 1 帧空采样源，可改用 `rememberUpdatedState(background)`（R-G3 S1）。
- 看图顶部「第 N 楼 · 作者」白字在浅色图上方对比度偏低，可加轻阴影或加深渐隐。
- 编辑器草稿提示条可同步为轻文字行（R-U13 ③）；投票冒号正则收紧（R-U14 S1）；长按菜单补 `onLongClick` 标签断言（R-U11）。
- 同一次重组里既切会话又跨形态时，旧会话焦点恢复可能抢走新帖标题焦点（R-U6 B4，用户难以触发）。
- `NextAppRoot` 中 `latestMiddleWidthDp`、`latestBottomPaddingDp` 仍由 `SideEffect` 回写（几何差 1 帧）。
- `PostBodyRenderer` 可直传楼内图片序号，省去 `ImageViewerBoundsRegistry` 的 `duplicateSlots`（R-M7-P1 S3）。
- `HiGlassTokens` 的 `ProgressFill*` 孤儿令牌待清理（U2 后遗留）。
- 跳页条按估算楼层换算页码并定位楼层（backlog）。
- `ThreadBottomToolbar` 楼层位数变化（9↔10、99↔100）时左段宽度可与中段同步弹簧（R-U2 S2）。
