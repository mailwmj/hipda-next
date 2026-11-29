# AGENTS.md

给在本仓库工作的开发者与代码代理的约定。

## 模块
- `hipda`：Android 应用（Jetpack Compose、Hilt、Room、OkHttp、Coil）。
- `core-parser`：纯 JVM 的论坛 HTML 解析器（jsoup），用离线样本测试，不依赖 Android。
- `emoji`：论坛表情资源。
- `baselineprofile`：Baseline Profile 生成。

## 构建与测试
- JDK 17。以 GitHub Actions 的结果为准。
- 编译：`./gradlew :hipda:assembleDebug`
- 单元测试与截图校验：`./gradlew testDebugUnitTest :core-parser:test -Proborazzi.test.verify=true`
- 改动界面后重录截图：`./gradlew :hipda:recordRoborazziDebug --tests <截图测试类>`，只录受影响的类；新增或变更的截图要逐张看过再提交。

## 硬约束
- 测试不得访问真实站点（4d4y.com 有 Cloudflare 验证），网络测试只用 MockWebServer；任何自动化都不得对论坛做写操作（发帖、回复、短消息、改资料）。
- 站点内容（帖子、短消息、签名、链接、图片）交给系统或 WebView 打开前必须走 scheme 白名单（`http`、`https`、经校验的 `mailto`），每种危险 scheme 都要有反例测试。
- 论坛页面是 GBK 编码，表单也按 GBK 提交。
- 界面文本放在 `res/values/strings_<功能>.xml`，内容取自 `docs/design/copy.md`；`CopyTerminologyScanTest` 会检查禁用词。
- 动效时长与曲线只用 `ui/designsystem/motion/HiMotion.kt` 的令牌，`MotionTokenScanTest` 会检查。
- 自动触发的网络请求（自动加载更多、预取）要有上限，并有测试证明每次用户操作最多发出多少批请求。

## 设计
- 设计规范：`docs/design/product-design.md`（代码按章节号引用，改文档时保持章节编号）。
- 界面文案：`docs/design/copy.md`。
