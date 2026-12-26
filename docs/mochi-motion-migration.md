# Mochi Compose 动效与控件改造变更说明（A / B / C）

- 日期：2026-12-26
- 基线提交：`435a1329`（`fix(platform): 强化 LX 音源直链探测校验与请求竞速取消`）
- 新增依赖：`io.github.feice11:mochi-compose:0.7.0`（Apache-2.0，Maven Central）
- 改造范围：A 动效内核替换、B 内容变换包、C 专用控件单点替换
- 约束：未搬用 `effect/glass` 中标注 Proprietary 的着色器源码；新文件统一放在 `ui/component/motion/` 与 `ui/theme/`，避免 `ui/screen/nowplaying/` 触发目录源文件数门禁；未打包 release、未提交、未推送。

> **注意**：当前工作区同时存在另一组与本次 A/B/C 无关的未提交改动（LX 下载音质、缓冲超时提示逻辑等，见第八节）。本次打出的 debug 包会同时包含两组改动，提交前请按需拆分。

---

## 一、变更总览

| 方向 | 目标 | 结果 |
| --- | --- | --- |
| A · 动效内核 | 用 Mochi 的 `MochiSpringState` / `mochiSpring` 替换 `Animatable` 与旧弹簧，并保留既有动效签名 | 完成 |
| B · 内容变换 | 图标原位变形、文案模糊换字、长标题跑马灯、提示层退让 | 完成 |
| C · 专用控件 | 滑块、滚筒、任务卡片、分享面板、Undo 提示 | 完成 |

---

## 二、A · 动效内核替换

### 1. 依赖与主题桥接

| 文件 | 变更 |
| --- | --- |
| `gradle/libs.versions.toml` | 新增 `mochiCompose = "0.7.0"` 与 `mochi-compose` 库条目 |
| `app/build.gradle.kts` | `implementation(libs.mochi.compose)` |
| `ui/theme/NeriMochiTheme.kt`（新增） | `ColorScheme.toMochiColorScheme()` 将拾光 40+ 语义色一一映射到 `MochiColorScheme`；`ProvideNeriMochiTheme()` 用 `MochiHostTheme` 包裹，并处理两个陷阱：① 恢复拾光原来的 `LocalIndication`（Mochi 默认会替换按压指示）；② `LocalMochiReduceMotion provides !motionEnabled`，与 `NeriMotion.motionEnabled()` 同源（Mochi 默认恒为减少动效） |
| `ui/theme/NeriTheme.kt` | 在 `MaterialTheme` 内接入 `ProvideNeriMochiTheme`，Mochi 控件随主题换色 / 明暗实时变化 |
| `ui/theme/NeriDesign.kt` | 新增 `NeriMotion.mochiSmooth()` / `mochiSnappy()`（转发 `MochiSprings`）；保留 `iconPop` / `silkySpring` 兼容签名；新增 `motionEnabled()`（读 `ValueAnimator.areAnimatorsEnabled()`）供低动态统一退化 |
| `ui/component/motion/NeriMochiMotion.kt`（新增） | `rememberNeriSpring()` 封装 `MochiSpringState`；`neriIconPopSpring()`（280ms / bounce 0.40）；`neriSettleSpring()`（400ms 临界阻尼）；`NeriMorphIcon()` 封装 `MochiMorphIcon` 并带能力探测回退（见第五节） |

### 2. 组件改造

| 组件 | 变更说明 |
| --- | --- |
| `ui/component/motion/AnimatedFavoriteIcon.kt` | 去掉 `AnimatedContent`；按压 80ms 预压到 0.94、松手按按住时长换算初速度走 `neriIconPopSpring` 回弹；图标用 `MochiMorphIcon` 描边心 → 实心心原位变形；收藏成功时 `Canvas` 绘制 8 点径向光点（180ms，ease-out）；仅写 `graphicsLayer` / `Canvas`，不改布局边界；保留 `FavoritePressScale` 等常量与纯函数供测试 |
| `ui/screen/tab/library/LibraryPullToRefresh.kt` | 原 Material3 默认指示器替换为黑胶风格 `LibraryVinylRefreshIndicator`：拖拽期 `snapTo` 零延迟跟手（`vinylRotationForPull` 360° 满行程），松手按最近整圈用 `navigationTravel()` 归位，刷新中 1400ms/圈线性旋转；低动态时保持静止 |
| `ui/component/playback/WaveformSlider.kt` | 拇指拖动缩放与波形振幅从 `animateFloatAsState` 改为 `rememberNeriSpring` + `mochiSnappy(260)` / `mochiSmooth(500)`，Canvas 内直接读 `spring.value`，动画帧不触发重组 |
| `ui/component/playback/NowPlayingPlayButton.kt` | 按住 80ms 预压到 0.94，松手 `neriIconPopSpring` 回弹；禁用或低动态时立即 `snapTo(1f)` |
| `ui/component/playback/PlaybackControlIndicator.kt` | 播放 / 暂停 / 等待图标改用 `NeriMorphIcon` 原位变形；保留 450ms 缓冲等待阈值、等待圈与图标淡入逻辑 |

---

## 三、B · 内容变换包

| 场景 | 实现 | 文件 |
| --- | --- | --- |
| 进度信息行（平台 / 音质 / 编码）文案切换 | `MochiBlurText(..., maxLines = 1)` 原位模糊替换，尺寸平滑过渡不顶动封面 | `ui/screen/nowplaying/NowPlayingPlaybackControls.kt` |
| 播放页切歌名 | `MochiBlurCrossfade(targetState = displayName)` 包裹 `NowPlayingSongTitle`；保留长按菜单、点击切平台、`marqueeEnabled = false` 时静止不滚动的原有行为 | `ui/screen/nowplaying/NowPlayingTrackIdentity.kt` |
| 迷你播放器长歌名 | 平板端、手机端两处改用 `MochiMarqueeText`（单次滚动、26dp/s、停留 1s、两端 12dp 渐隐），沿用原有字号自适应范围；`EllipsizingMiniPlayerText` 保留供布局测试 | `ui/component/playback/NeriMiniPlayer.kt` |
| 缓冲超时提示层 | 播放页 `NowPlayingStyleShell` 新增 `overlay` 插槽；提示横幅由 `AnimatedVisibility` 改为 `MochiBlurVisibility` 让位；**未恢复此前已删除的自动隐藏控制条** | `NowPlayingStyleShell.kt`、`NowPlayingScreen.kt` |
| 播放 / 暂停 / 静音 / 收藏图标 | `NeriMorphIcon` 原位变形（同 A 节） | 见第二节 |

---

## 四、C · 专用控件单点替换

| 场景 | 控件 | 说明 |
| --- | --- | --- |
| 音效与均衡器（预置增益、PEQ 频率 / 增益 / Q、倍速音调等） | `MochiSlider` | 替换 `MiuixSettingsSlider`；保留 `snapToStep` 步进吸附与 `commitOnRelease` 松手提交逻辑，所有滑块行共用 | 
| 睡眠定时 | `MochiWheelPicker` | 5–120 分钟、每 5 分钟一档的 iOS 风格滚筒，替代原倒计时文字 + Slider；`sleep_timer_minutes` 复数文案与开始按钮取值不变 | 
| 下载任务列表 | `MochiTaskProgressCard` | 替换 `LinearProgressIndicator` + `DownloadProgress`；标题为歌曲名，真实音质 / 降级提示与准备、收尾、重试、排队状态合并进 `status`，速度进 `rate`；总大小未知时 `progress = null` 走不定进度 | 
| 分享 | `MochiShareSheet` | 「更多选项 → 分享」不再直接拉起系统分享：先弹出带封面 / 歌名 / 歌手预览的分享面板。远程歌曲：复制链接、分享到其他应用、复制歌曲信息；本地歌曲：分享文件、复制歌曲信息。复制成功优先走顶部胶囊提示，未挂载时回退 Snackbar。同时移除已不再需要的 `onDismissSheet` 透传链路（`MoreOptionsMainContent` / `NowPlayingSecondaryActions`） | 
| Undo 反馈 | `MochiToastHost` | 新增 `ui/component/motion/NeriMochiToast.kt`（`NeriMochiToasts` + `NeriMochiToastHost`），在 `AppNavigationScaffold` 根组合全局挂载。歌单插入撤销（`LocalPlaylistDetailModernContent`）优先走顶部胶囊 5 秒环形倒计时 Undo，未挂载宿主时自动回退原有 Snackbar 流程；撤销结果提示同样优先胶囊 | 

### 新增 / 调整的文案资源

`modules/common/src/main/res/values{,-zh,-en}/strings_common.xml` 新增：

- `action_copy_link`：复制链接 / Copy Link
- `action_system_share`：分享到其他应用 / Share to Other Apps

---

## 五、兼容性与回退策略

1. **`MochiMorphIcon` 在 Robolectric 环境不可用**：API 34+ 会通过 `androidx.graphics.path` 原生库遍历 `Path`，JVM 单测缺该库会抛 `UnsatisfiedLinkError`。`NeriMorphIcon` 用 `lazy` 探测 `System.loadLibrary("androidx.graphics.path")`，失败时退回静态 `Icon`，真机仍走 `MochiMorphIcon`。`PlaybackControlIndicatorComposeTest` 已同步调整。
2. **`capsule:2.1.3` 为 Java 21 字节码**：Robolectric 单测需用 JDK 21 启动 Gradle，并指定 JDK 17 工具链路径（与 CI `gradle-tests` 的 JDK 21 一致）：
   `JAVA_HOME=<jdk21> ./gradlew :app:testDebugUnitTest -Porg.gradle.java.installations.paths=<jdk17>`；仅编译 / 打包用 JDK 17 即可。
3. **本地歌曲无分享链接**：`MochiShareSheet` 对本地歌曲只提供整文件分享与复制歌曲信息，不暴露复制链接。
4. **低动态统一退化**：`NeriMotion.motionEnabled()` 为 false 时，按压 / 光点 / 黑胶旋转 / 跑马灯等一律落到最终态，不残留中间帧。
5. **版权边界**：只使用 Mochi 的 Apache-2.0 动画、内容与基础组件，未搬运 `effect/glass` 下标注 Proprietary 的着色器。

---

## 六、文件清单

### 新增（3 个主源码 + 1 个测试）

- `app/src/main/java/moe/ouom/neriplayer/ui/theme/NeriMochiTheme.kt`
- `app/src/main/java/moe/ouom/neriplayer/ui/component/motion/NeriMochiMotion.kt`
- `app/src/main/java/moe/ouom/neriplayer/ui/component/motion/NeriMochiToast.kt`
- `app/src/test/java/moe/ouom/neriplayer/ui/component/motion/SilkyMotionTest.kt`

### 修改 · 构建与主题

- `gradle/libs.versions.toml`
- `app/build.gradle.kts`
- `app/src/main/java/moe/ouom/neriplayer/ui/theme/NeriTheme.kt`
- `app/src/main/java/moe/ouom/neriplayer/ui/theme/NeriDesign.kt`

### 修改 · 组件与页面

- `ui/component/motion/AnimatedFavoriteIcon.kt`
- `ui/component/download/ActiveDownloadTaskList.kt`
- `ui/component/playback/NeriMiniPlayer.kt`
- `ui/component/playback/NowPlayingPlayButton.kt`
- `ui/component/playback/PlaybackControlIndicator.kt`
- `ui/component/playback/SleepTimerDialog.kt`
- `ui/component/playback/WaveformSlider.kt`
- `ui/navigation/AppNavigationScaffold.kt`
- `ui/screen/nowplaying/NowPlayingPlaybackControls.kt`
- `ui/screen/nowplaying/NowPlayingScreen.kt`
- `ui/screen/nowplaying/NowPlayingSecondaryActions.kt`
- `ui/screen/nowplaying/NowPlayingStyleShell.kt`
- `ui/screen/nowplaying/NowPlayingTrackIdentity.kt`
- `ui/screen/nowplaying/actions/MoreOptionsMainContent.kt`
- `ui/screen/playlist/LocalPlaylistDetailModernContent.kt`
- `ui/screen/tab/library/LibraryPullToRefresh.kt`
- `ui/screen/tab/settings/audio/AudioEffectsControls.kt`

### 修改 · 资源与测试

- `modules/common/src/main/res/values/strings_common.xml`
- `modules/common/src/main/res/values-zh/strings_common.xml`
- `modules/common/src/main/res/values-en/strings_common.xml`
- `app/src/test/java/moe/ouom/neriplayer/ui/component/playback/PlaybackControlIndicatorComposeTest.kt`

---

## 七、验证记录

- `./gradlew :app:compileDebugKotlin`：BUILD SUCCESSFUL
- `python3 -B tools_pub/quality/module_boundaries.py`：`Module boundaries: passed`
- 定向单元测试（全部通过）：`SilkyMotionTest`、`PlaybackControlIndicatorComposeTest`、`PlaybackTitleAndBadgeComposeTest`、`NowPlayingSongTitleTest`、`NowPlayingTrackIdentityTest`、`WaveformSliderTest` / `WaveformSliderGestureTest`、`NeriMiniPlayerComposeTest`、`MiniPlayerProgressOutlineTest`、`NeriTabletMiniPlayerProgressRenderTest`、`PlaylistDeleteFeedbackSnackbarTest`、`PlaylistBatchExportFeedbackSnackbarTest`、`AudioEffectsPresentationTest`、`OwnedMainSourceLineBudgetTest`、`AppNavigationScaffoldComposeTest`、`AppNavigationVisibilityComposeTest`
- Debug 测试包：`./gradlew :app:assembleDebug` BUILD SUCCESSFUL（8m 1s，359 tasks）
  - 产物：`app/build/outputs/apk/debug/app-debug.apk`（约 71 MB）
  - 包名：`moe.ouom.neriplayer.debug`；versionName `1.6.4`；versionCode `26122612`；minSdk 28

---

## 八、工作区中不属于本次 A/B/C 的并行改动

以下改动在本次任务开始前已存在于工作区，本次未修改其逻辑（仅 `ActiveDownloadTaskList` 的呈现层与 `NowPlayingScreen` 的提示层因此受益），但会被一起编进 debug 包：

- **LX 音源下载音质支持**：`modules/download/runtime/...`（`AudioDownloadManager*`、`AudioDownloadSourceResolver`、`GlobalDownloadManager*`、`DownloadTaskPresentation`）、`modules/local/.../DownloadAudioQualitySettings.kt`、`modules/model/.../DownloadProgress.kt`、`modules/platform/.../LxHttpClient.kt` / `LxMusicInfo.kt` / `LxSourceInfo.kt` / `LxSourceRepository.kt`、`SettingsDownloadSection.kt`、`SettingsAudioQualitySection.kt`、`strings_downloads.xml`（三语言）及相关测试、`LxDownloadQualitySupportTest.kt`
- **缓冲超时提示逻辑**：`NowPlayingPlaybackControls.kt` 中 `NOW_PLAYING_BUFFERING_TIMEOUT_MS`、`shouldShowBufferingTimeout`、`rememberBufferingTimeoutState`、`NowPlayingBufferingTimeoutBanner`，以及 `strings_playback.xml`（三语言）新增的三条文案。本次只把它的呈现层从 `AnimatedVisibility` 换成 `MochiBlurVisibility` 并补充 `overlay` 插槽。

---

## 九、后续建议

1. 真机回归：`MochiMorphIcon` 对 Material 描边图标的 `Path` 解析、`MochiSlider` 手感、`MochiWheelPicker` 惯性吸附、黑胶下拉在低端机上的帧率。
2. `MochiShareSheet` 目前只作为操作列表使用（`targets` / `contacts` 为空，未渲染联系人条与系统目标条）；如需系统分享目标直选，可后续补充。
3. 睡眠定时当前用 `MochiWheelPicker` 已满足；如需更紧凑的交互，可评估 `MochiDurationPicker`。
4. 提交前按团队习惯拆分提交（Mochi 改造 / LX 下载音质 / 缓冲超时提示），并决定是否补充 CI 说明。
