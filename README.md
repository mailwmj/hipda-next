<div align="center">

<img src="hipda/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="92" height="92" alt="HiPDA 图标">

<h1>HiPDA</h1>

<p>
  面向现代 Android 设备的 <strong>HiPDA（4d4y.com）</strong> 非官方客户端<br>
  <strong>实时液态毛玻璃视觉</strong> · <strong>折叠屏与宽屏自适应三栏阅读</strong> · <strong>纯 Kotlin &amp; Jetpack Compose</strong>
</p>

<p>
  <a href="https://github.com/mailwmj/hipda-next/releases">
    <img src="https://img.shields.io/github/v/release/mailwmj/hipda-next?style=flat-square&logo=github&label=Release" alt="Latest Release">
  </a>
  <a href="https://github.com/mailwmj/hipda-next/actions/workflows/android.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/mailwmj/hipda-next/android.yml?branch=main&style=flat-square&logo=githubactions&logoColor=white&label=CI" alt="CI Status">
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Jetpack Compose & Kotlin">
</p>

<p>
  <a href="https://github.com/mailwmj/hipda-next/releases"><strong>下载最新版 APK</strong></a>
  &nbsp;·&nbsp;
  <a href="#核心特性">核心特性</a>
  &nbsp;·&nbsp;
  <a href="#界面预览">界面预览</a>
  &nbsp;·&nbsp;
  <a href="#下载与安装">安装与权限</a>
  &nbsp;·&nbsp;
  <a href="#技术栈与构建">技术栈与构建</a>
  &nbsp;·&nbsp;
  <a href="#致谢">致谢</a>
</p>

<br>

<a href="docs/media/hipda-next-demo.mp4">
  <img src="docs/media/hipda-next-demo.webp" width="92%" alt="HiPDA 25 秒演示：液态玻璃与折叠屏展开三栏">
</a>
<br>
<a href="docs/media/hipda-next-demo.mp4"><strong>▶ 观看 25 秒演示视频</strong></a>

<br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/hero-wide-3pane-dark.png">
  <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/hero-wide-3pane-light.png">
  <img src="docs/screenshots/hero-wide-3pane-light.png" width="92%" alt="HiPDA 宽屏完整三栏界面预览">
</picture>

<br>
<sub>宽屏完整三栏阅读界面（预览图随 GitHub 浅色 / 深色主题自动切换）</sub>

</div>

---

## 核心特性

### 1. 实时液态毛玻璃视觉与交互

基于 [Kyant Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) 构建的实时液态玻璃材质层，仅用于悬浮在内容之上的核心控制层，保持正文阅读纯净通透：

- **悬浮玻璃交互层**：透明吸顶顶栏、窄屏悬浮底部导航胶囊、帖子详情一体化底部工具条（点击楼层号原地展开为内联跳页条），以及贴底升起的毛玻璃快速回复面板。
- **底部胶囊跟手拖拽切页**：在窄屏底部导航胶囊上按住并左右滑动，即可实时预选并吸附切换「论坛 / 消息 / 搜索 / 我的」。
- **三级硬件渲染 + 四路自动降级**：
  - **Android 13+（API 33+）**：实时高斯模糊 + 色彩活色增强 + AGSL 光学边缘折射。
  - **Android 12–12L（API 31–32）**：实时高斯模糊 + 色彩增强（自动关闭折射着色器）。
  - **Android 8–11（API ≤ 30）或系统省电 / 降低透明度 / 高对比度模式**：自动切换为 94% 不透明纯色表面与细腻描边，确保极端场景下的文字对比度与续航表现。
- **高刷性能约束**：全屏严格控制最多 3 块活跃实时玻璃区域、跨栏独立采样，兼顾 120Hz 滚动流畅度。

### 2. 折叠屏与宽屏自适应三栏布局

不针对单一机型写死规则，完全基于当前应用**可用窗口尺寸**与**物理铰链姿态**自适应排布，覆盖直板手机、大折叠内外屏、平板与自由分屏窗口：

| 窗口形态 | 触发条件 | 导航与分栏结构 | 典型场景 |
| :--- | :--- | :--- | :--- |
| **手机单栏** | 宽度 `< 600dp` 或高度 `< 480dp` | 底部悬浮毛玻璃胶囊 + 吸顶版块标签栏（支持左右滑动切版块） | 手机竖/横屏、折叠屏外屏、窄分屏 |
| **图标轨单栏** | 宽度 `600–679dp` | 左侧 `64dp` 常驻图标轨（可浮层展开 `240dp` 完整侧栏）+ 单栏内容 | 窄宽分屏、8.8" 小平板竖屏 |
| **紧凑三栏** | 宽度 `680–839dp` | 左 `64dp` 图标轨 + 中栏帖子列表 + 右栏帖子正文（右栏恒 `≥ 360dp`） | **折叠屏自然展开态**（如 Galaxy Z Fold 内屏） |
| **完整三栏** | 宽度 `≥ 840dp` | 常驻展开左侧栏（可一键收起）+ 中栏列表 + 右栏正文（正文居中上限 `680dp`） | 大折叠横展、主流平板横屏 |
| **铰链双栏** | 竖向物理铰链半折分隔 | 自动避开物理折痕对齐铰链分栏，左栏列表 + 右栏详情 | 折叠屏半折书本态 |

- **自由调宽与一键沉浸**：三栏下支持拖拽中右分隔线调节列表与正文比例，并按横竖屏分别记忆；详情顶栏提供一键「全屏阅读」切换。
- **折叠 / 展开 / 旋转无损续读**：在内外屏切换、半折或屏幕旋转时，完整保留当前版块、帖子页码、楼层偏移与未发送的回复草稿，不刷新重载。

### 3. 为长帖打造的阅读与回帖体验

- **Compose 原生正文渲染**：直接解析并原生渲染富文本、三套经典论坛表情、图片、附件、投票与楼层引用高亮；深色与 OLED 纯黑模式下自动校准作者自定义文字颜色的可读性。
- **顺手的长帖工具**：向下自动续载下一页、向上无跳动衔接上一页；自动记忆阅读位置与跳楼位置栈；支持「只看楼主 / 只看此人」与点击底栏楼层号快速跳转顶楼、最新回复或指定页。
- **不打断浏览的快速回复**：贴底毛玻璃快速回复面板支持自动保存草稿、插入表情与图片；在三栏模式下仅于右栏底部升起，左中两栏可继续翻阅参考。
- **沉浸式多图查看器**：缩略图位置过渡进出、双指缩放、超长图顶对齐、下拉跟手关闭、原图进度下载与分享。

### 4. 个性化主题与现代 Android 体验

- **Material 3 与 OLED 纯黑**：支持 Android 12+ 跟随壁纸动态取色、20 套内置主题色、浅色 / 深色 / OLED 纯黑背景，以及 5 档字号与 3 档行距的实时排版预览。
- **克制的弹簧动效与无障碍**：全应用采用统一的物理弹簧动效体系，遵循系统「减少动态效果」设置；支持预测性返回手势与 Android 系统主题图标。
- **可靠的网络与账号管理**：自动处理 Discuz! GBK 编码与 Emoji 实体转码；基于 Tink 加密存储多账号凭据并支持快捷切换；内置无感衔接的 Cloudflare 安全验证通道；支持后台短消息与提醒轮询。

---

## 界面预览

> 所有主预览图均支持随 GitHub 当前主题自动切换浅色 / 深色外观；在 Android 13+ 真机上还会额外呈现边缘光学折射效果。

### 折叠屏与宽屏三栏

<table>
  <tr>
    <td align="center" width="50%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/foldable-compact-3pane-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/foldable-compact-3pane-light.png">
        <img src="docs/screenshots/foldable-compact-3pane-light.png" alt="折叠屏紧凑三栏布局">
      </picture>
      <br>
      <sub><strong>折叠屏紧凑三栏（749×559dp）</strong><br>左 64dp 图标轨 · 中帖子列表 · 右正文与毛玻璃底栏</sub>
    </td>
    <td align="center" width="50%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/foldable-quick-reply-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/foldable-quick-reply-light.png">
        <img src="docs/screenshots/foldable-quick-reply-light.png" alt="三栏右栏毛玻璃快速回复面板">
      </picture>
      <br>
      <sub><strong>三栏毛玻璃快速回复</strong><br>面板仅在右栏底部升起并模糊透出引用，左中两栏可继续浏览</sub>
    </td>
  </tr>
</table>

### 手机单栏与液态毛玻璃

<table>
  <tr>
    <td align="center" width="33.3%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/phone-forum-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/phone-forum-light.png">
        <img src="docs/screenshots/phone-forum-light.png" alt="手机端论坛列表与毛玻璃底部导航胶囊">
      </picture>
      <br>
      <sub><strong>论坛列表 &amp; 毛玻璃导航胶囊</strong><br>吸顶荧光笔版块标签与跟手拖拽胶囊</sub>
    </td>
    <td align="center" width="33.3%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/phone-thread-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/phone-thread-light.png">
        <img src="docs/screenshots/phone-thread-light.png" alt="手机端帖子阅读与液态玻璃顶底栏">
      </picture>
      <br>
      <sub><strong>原生正文 &amp; 液态玻璃顶底栏</strong><br>三套经典表情、图片附件与引用跳转</sub>
    </td>
    <td align="center" width="33.3%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/phone-appearance-oled.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/phone-appearance-light.png">
        <img src="docs/screenshots/phone-appearance-light.png" alt="外观与阅读设置">
      </picture>
      <br>
      <sub><strong>外观与排版定制</strong><br>动态取色、20 套配色、OLED 纯黑与字号预览</sub>
    </td>
  </tr>
</table>

<details>
<summary><strong>展开查看更多形态与深色 / OLED 纯黑预览</strong>（半折铰链双栏 · 浮层展开侧栏 · 深色与纯黑对比）</summary>
<br>

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/screenshots/foldable-hinge-2pane-light.png" alt="折叠屏半折书本态铰链双栏">
      <br>
      <sub><strong>半折书本态（铰链双栏）</strong><br>对齐物理折痕分栏，紧凑玻璃胶囊避开铰链居中</sub>
    </td>
    <td align="center" width="50%">
      <img src="docs/screenshots/foldable-drawer-overlay-light.png" alt="紧凑三栏浮层展开完整侧栏">
      <br>
      <sub><strong>紧凑三栏 · 浮层展开完整侧栏</strong><br>点击图标轨顶栏一键展开完整文字侧栏，不重排内容区</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="33.3%">
      <img src="docs/screenshots/phone-forum-dark.png" alt="深色模式论坛列表">
      <br>
      <sub><strong>深色模式 · 论坛列表</strong></sub>
    </td>
    <td align="center" width="33.3%">
      <img src="docs/screenshots/phone-thread-dark.png" alt="深色模式帖子详情">
      <br>
      <sub><strong>深色模式 · 帖子详情</strong></sub>
    </td>
    <td align="center" width="33.3%">
      <img src="docs/screenshots/phone-appearance-oled.png" alt="OLED 纯黑模式外观设置">
      <br>
      <sub><strong>OLED 纯黑 · 外观设置</strong></sub>
    </td>
  </tr>
</table>

</details>

---

## 下载与安装

前往 **[GitHub Releases](https://github.com/mailwmj/hipda-next/releases)** 下载最新正式签名安装包（`hipda-next-v*.apk`）。

- **系统要求**：Android 8.0（API 26）及以上；实时模糊需要 Android 12+，液态边缘折射需要 Android 13+。
- **独立包名**：使用 `net.jejer.hipda.next`，可与其他客户端并存安装，互不覆盖数据。
- **账号说明**：本应用为只读/发帖客户端，不提供论坛注册功能，使用前需拥有 HiPDA 账号。

### 权限说明

| 权限 | 是否必需 | 用途 |
| :--- | :---: | :--- |
| `INTERNET` | 必需 | 访问 HiPDA 论坛、加载帖子图片与提交回复 |
| `ACCESS_NETWORK_STATE` | 必需 | 识别网络与省流状态，调整图片自动加载策略 |
| `POST_NOTIFICATIONS` | 可选（Android 13+） | 在收到新短消息或帖子提醒时发送系统通知 |
| `WRITE_EXTERNAL_STORAGE` | 仅 Android 9 及以下 | 保存下载的图片与附件（Android 10+ 通过 MediaStore 保存，无需此权限） |

---

## 技术栈与构建

| 类别 | 选型 |
| :--- | :--- |
| **语言与 UI** | Kotlin 2.4 · Jetpack Compose · Material 3 · Material 3 Adaptive · `androidx.window` |
| **导航与状态** | Navigation 3 · Hilt (KSP) · Kotlin Coroutines &amp; Flow · WorkManager |
| **液态毛玻璃** | [Kyant Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) |
| **网络与解析** | OkHttp 5 · Cronet (`cronet-okhttp`) · Jsoup（纯 JVM 模块 `:core-parser`） |
| **图片与媒体** | Coil 3 · [Telephoto](https://github.com/saket/telephoto) |
| **本地存储与加密** | Room · DataStore · Google Tink |
| **测试与性能** | JUnit · MockWebServer · Turbine · Robolectric · Roborazzi · Baseline Profile |

<details>
<summary><strong>模块结构与本地构建说明</strong></summary>

### 模块划分

```text
├── hipda/            # 主应用模块（Compose UI、自适应三栏外壳、液态玻璃、数据层与 DI）
├── core-parser/      # 纯 JVM 的 Discuz! HTML 解析器与数据模型（无 Android 依赖）
├── emoji/            # 论坛经典表情图片资源与映射
└── baselineprofile/  # 冷启动与列表滚动 Baseline Profile 生成模块
```

### 构建环境

- **JDK**：JDK 17（编译构建）与 JDK 21（运行单元测试与 Roborazzi 截图测试）
- **工具链**：Gradle 9.9.2 · AGP 9.5.2 · Kotlin 2.4.21
- **Android SDK**：`compileSdk 37.1` · `targetSdk 36` · `minSdk 26`

### 常用命令

```bash
# 构建 Debug 与 Release APK
./gradlew assembleDebug assembleRelease

# 运行 Lint 检查
./gradlew lintDebug

# 运行单元测试与 Roborazzi 截图回归校验
./gradlew testDebugUnitTest :core-parser:test -Proborazzi.test.verify=true
```

</details>

---

## 致谢

- 特别感谢 **[HiPDA·NG](https://github.com/GreenSkinMonster/hipda)**（以及原作者 **jejer** 的 HiPDA 简洁版）多年来的开源积累，本项目在功能设计与论坛协议理解上受益良多。
- 感谢以下优秀开源项目为本项目提供核心能力与交互灵感：
  - [AndroidLiquidGlass (Backdrop)](https://github.com/Kyant0/AndroidLiquidGlass) &amp; [Shapes](https://github.com/Kyant0/Shapes) — 液态毛玻璃渲染引擎
  - [kudo-android](https://github.com/woliubang256/kudo-android) — 部分悬浮栏形态与交互灵感
  - [OkHttp](https://github.com/square/okhttp) · [Jsoup](https://jsoup.org/) · [Coil](https://github.com/coil-kt/coil) · [Telephoto](https://github.com/saket/telephoto) · [Android Jetpack &amp; Material 3](https://developer.android.com/jetpack)
