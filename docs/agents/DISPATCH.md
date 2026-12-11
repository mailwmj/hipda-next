# 调度配置（负责人用）

> 方法见 team-lead skill。本文件只写本项目的配置，冲突时以本文件为准。

## 0. 先问用户
- 要问：改包名 `net.jejer.hipda` 或签名；构建或发布 release；把仓库改为公开或开付费 CI 额度；删除现有功能；用真实账号对论坛做写操作（发帖、回复、短消息、改资料）；在本机启动模拟器。
- 不用问：开卡片分支、审查通过后合并到 `main` 并推送、触发 GitHub Actions、方案内的依赖升级、文档更新。

## 1. 机器与边界
| 机器 | Paseo host | 能做 | 不能做 |
|---|---|---|---|
| mir-A5（本机） | srv__-KdZo8yWrcE | 写代码、git、gh、按第 2 节规则串行编译 | 并发编译；未经同意启动模拟器 |
| Home-PC | srv_6ldXy4lma29O | 暂不使用 | — |
| GitHub Actions | — | 主力编译、单元测试、lint、Roborazzi 截图、阶段验收时的模拟器测试 | — |

## 2. 并发与工作目录
- 每张卡一个 worktree：`git worktree add ../hipda-next.wt/<卡号> -b card/<卡号>-<简名> origin/main`。一个目录同时只有一个写入者；只读的审查、调研可以并行。
- 编译以 GitHub Actions 为准：推送分支 → `gh run watch <id> --interval 60` → 失败时 `gh run view --log-failed`。不用默认间隔（3 秒），不写循环轮询：多个代理同时轮询会在一小时内耗尽 GitHub API 的 5000 次额度。遇到 `API rate limit exceeded` 时，用 `gh api rate_limit` 查重置时间，等到重置后再查，不要当成 CI 失败。
- 先本地、后 CI（本地测试策略）：实现者本地只跑本卡相关的测试（用 `--tests <包或类>` 指定），外加 `CopyTerminologyScanTest`、`MotionTokenScanTest` 与 `:hipda:assembleDebug`（按下一条方式 `flock` 串行，本机 SDK 路径见 `lesson.md`），本地变绿后才推送或 `gh workflow run`；不拿 CI 调试半成品（失败的运行会给负责人发邮件）。全量 `testDebugUnitTest` 与 Roborazzi `verify` 以 GitHub Actions CI 为准（仓库是公开的，Actions 不计费）。
- 本地编译必须这样运行：`flock /tmp/hipda-gradle.lock nice -n 10 ionice -c3 ./gradlew <任务> -Dorg.gradle.jvmargs=-Xmx3g -Dorg.gradle.workers.max=4`，结束后执行 `./gradlew --stop`。
- 实现者并发上限为 **5**（同时运行的代理含只读审查/验证最多 8 个）；本地编译仍按上一条 `flock` 串行。
- 卡片合入且 CI 绿灯（或验证卡给出结论、临时合并 worktree 用完）后，立即清理不再使用的工作区：删除对应 worktree（`git worktree remove` + `git worktree prune`）及已合入的本地 `card/*` 分支（保留 `verify/*` 探针分支），并在 Paseo 中归档对应工作区（`archive_workspace` / `paseo workspace archive`）及删除仅为该 worktree 注册的 Paseo 项目（`paseo project delete`）。

## 3. 模型路由
| 工作类型 | 首选 | 备选 | 思考级别 |
|---|---|---|---|
| 开发（全部实现卡） | antigravity `gemini-4-neon` | codex `gpt-6.2-sol` | xhigh（备选 high） |
| 调研与实现（用户指定时） | pi `tb-ds/deepseek-flash` | — | high |
| 编译与跑测（验证、跑测试） | antigravity `gemini-4-hydrogen`，每张卡开新会话 | antigravity `gemini-4-neon` | xhigh |
| 调研 | antigravity `gemini-4-neon` | antigravity `gemini-4-hydrogen` | xhigh |
| 代码独立审查 | codex `gpt-6.2-sol` | antigravity `gemini-4-neon`（新会话） | high（Neon 用 xhigh） |
| 审卡（派发前方案审查） | antigravity `gemini-4-neon`（新会话） | codex `gpt-6.2-sol` | xhigh（Sol 用 high） |
| 核查 Neon 的调研 | codex `gpt-6.2-sol` | antigravity `gemini-4-hydrogen` | high（Hydrogen 用 xhigh） |
| 翻代码、清单类调研、代码搜索 | antigravity `gemini-4-neon`（结构清楚的搜索）或 `gemini-4-hydrogen`（涉及 UI/交互/文案判断） | — | xhigh |
| 独立规划（负责人是 Claude） | antigravity `gemini-4-neon` | codex `gpt-6.2-astra` | xhigh |
| 方案、文案、交互、动效顾问 | antigravity `gemini-4-hydrogen` | antigravity `gemini-4-neon` | xhigh |
- agy 的模式一律用 `full-access`；思考级别用 `thinkingOptionId` 传。
- 不用 Haiku：翻代码和搜索按复杂度交给 Neon 或 Hydrogen。Hydrogen 的结论要核对 文件:行号 后才能用。
- 不用 `gemini-4-carbon`（2026-12-11 用户决定，以后都不用）。Neon 实现的卡由 codex `gpt-6.2-sol` 审查（异模型）；Sol 不可用时改 Neon 新会话。Hydrogen 配额用尽时验证改用 Neon（新会话）。独立探针验证可由用户指定 pi `tb-ds/deepseek-flash`（high）。编译跑测以 CI 输出为证据，不算独立审查。

## 4. 阻断项与敏感区
- 只有以下情况阻断合并，并且要能给出具体的触发路径：CI 编译或测试失败；解析器样本测试回归；登录、Cookie、GBK 编码或 Cloudflare 验证通道失效；折叠、展开或旋转导致崩溃，或丢失阅读状态；自动化测试对论坛发起写操作；违反第 2 节的本地编译规则；任何把站点内容（帖子、短消息、签名、链接、图片）交给系统或 WebView 打开、加载的代码未走 scheme 白名单（只允许 `http`、`https` 以及经过校验的 `mailto`，且每种危险 scheme 都要有反例测试）。
- 敏感区（轻量卡也要审查）：`okhttp/`、`async/LoginHelper.java`、`utils/HiParser*`、`bean/HiSettingsHelper.java`、`db/`、`async/PostHelper.java`、`job/PostJob.java`、Cloudflare 验证相关代码。

## 5. 卡片约定
- 风险分级与审查强度（不砍审查，靠并行与分级提速）：
  - **界面卡的截图由 `R` 目视**（核对排版、对比度、截断、深浅色与既有快照零漂移），不再单独为视觉复验派 `V`。
  - **截图目视范围**（2026-11-30 用户同意）：`R` 先跑 `scripts/screenshot_diff_report.py`（变化区域、变化比例、近乎纯色/空白检测），然后只看：全部新增截图、脚本标出的异常图（变化超出卡片声明区域、空白、变化量明显离群）、机械重录的每个测试类抽 1 张（浅/深/纯黑各至少 1）。发版前对 `main...iter/<版本>` 全部截图跑一次脚本汇总，加真机检查兜底。
  - **`V` 只用于复杂档**（走 `R + V`）：复杂档包括 **手势/逐帧时序、跨卡共享运行时状态（滚动、焦点、导航栈）、玻璃拓扑、编辑器和键盘联动、安全敏感区**。普通列表/表单页只走 `R`（含目视新增截图）。
  - **共享运行时状态写入规则**：两张卡都会写同一运行时状态时，计划里要指定唯一的写入方；后合入的那张卡，合入前由 `V` 在合并分支上加测。
  - **修复轮里的建议级小改动**：只做 `OPS` fixcheck（由负责人助理核对，结论写到 `_reports/<卡号>-fixcheck.md`）。
  - **阻断项修复**：只回原审查方；只有阻断项落在 `V` 的领域（逐帧、合并场景、视觉）时，才回 `V` 复验。
  - 拆卡按复杂度与判定方式（不按行数）；每张卡固定开销实测约 45 分钟，生产代码不足约 120 行的卡与相邻卡合并。
- **替换旧实现的卡**：范围里要列出会被合法弄失效的既有测试和截图，并授权更新；清单之外的失败仍按停止条件处理。
- R、V 卡使用通用模板：通用审查清单与独立验证清单统一写在 `/home/mir/Documents/hipda-next.wt/_cards/_review_common.md` 和 `_verify_common.md`；每张具体 `R-*.md`、`V-*.md` 卡只写对象、sha、CI 与本卡重点（不超过 10 行）。
- 拆卡对照（第三批）：A3a/A3b 拆得对（判定方式不同 + Cronet 未知）；A4a/A4b 拆错（检测器只供网关使用、判定方式相同、不解锁并行）；A5a/A5b 拆得对（A5a 可并行，WebView 部分只能真机判定）。
- **视觉卡按页面（截图归属）拆，不按组件类型拆**：同一批并行的界面卡，各自负责一组页面，截图基线互不重叠；新抽的共享组件单独成卡并先合入。按组件拆（标签/行/输入框/描边）会让同一张截图被多张卡同时改，每合一张其余卡都要合并 main、重录、复跑 CI、复审（0.5.1 批次 U8–U15 实测每轮约 30–40 分钟）。
- **批次末统一重录**：同批视觉卡合入 main 时，代码冲突照常由后合入方解决；截图冲突可先取任一侧，全部合入后由一张「基线重录」卡在 main 上一次性 `recordRoborazziDebug`，R 集中目视全部变化截图，CI 全绿后才发版。
- 卡号按阶段编：`M0-1`、`M0-2`……；分支 `card/<卡号>-<简名>`。
- 提交用 Conventional Commits，类型用英文，描述可以写中文。
- 自检以 CI 为准：编译 `assembleDebug`、单元测试 `testDebugUnitTest`、`lint`；有截图测试后加 `verifyRoborazziDebug`（以 M0/M4 卡实际落地的任务名为准）。
- 每张卡都要带上这些话：
  - 不要在整张卡提交并推送之前结束回合。
  - 本地编译必须遵守 `docs/agents/DISPATCH.md` 第 2 节。
  - 不要用真实账号对论坛做写操作。
  - 完成标准以 CI 运行结果为证据（给出 run 链接和 commit hash）。
- 界面字符串放在 `res/values/strings_<功能>.xml`。
- 每张实现卡都写上：输入校验只放在边界（磁盘、网络、站点 HTML、用户输入）；内部调用不加多余的空判断、不吞异常、不留兼容重载或兼容参数，生产代码不放测试钩子。
- 界面卡另加：优先用 Compose 标准组件，手写 `Layout`/`Modifier.Node`/状态机要说明理由；生产代码不含只为测试存在的代码；超过估计行数 1.5 倍先自查简化。（第三批三张 C 卡都写到估计的 2–3 倍，见 lesson.md）
- 代理最后一条回复不超过 600 字，结论在前；详细证据写到 `/home/mir/Documents/hipda-next.wt/_reports/<卡号>.md`。
- 修改轮按上文风险分级执行：建议级小改动由负责人助理（OPS）核对，结论写到 `_reports/<卡号>-fixcheck.md`；阻断项修复或大段重写只回原审查方（仅当阻断项落在 V 的逐帧、合并场景、视觉领域时才回 V 复验）。
- 卡片与报告的工作副本在 `/home/mir/Documents/hipda-next.wt/_cards`、`_reports`（代理按绝对路径读写）；已完成的卡片与报告不进公开仓库，批次结束时由负责人归档到维护者的私有存档。

## 6. 决策记录
- 用户的决定记在 `docs/agents/decisions.md`。
