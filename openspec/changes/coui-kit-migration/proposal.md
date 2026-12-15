# Proposal

## Why

App 的全部 Compose UI 建立在 suqi8 COUI `2.1.0` 上（`app/build.gradle.kts:112-117` 的 `io.github.suqi8.coui.kmp` 六件套；`coui` 包 40/47 个 `.kt` 含 suqi8 引用，共 338 行 import、119 个符号、583 处使用点）。用户决定把 COUI toolkit 换用 [ItosEO/COUI-Kit](https://github.com/ItosEO/COUI-Kit)，并让图标优先使用 [Lucide](https://lucide.dev/icons/)。

取证结论（`docs/design/coui-kit-migration-audit.md`、`docs/design/coui-kit-evidence.md`、`docs/design/coui-kit-decision.md`）：

- COUI-Kit `17.0.1`（Maven Central，2026-12-12，MPL-2.0）要求 `minSdk 31`、`aarMetadata.minCompileSdk 37.1`、`minAgpVersion 9.1.0`、Java 17；`coui` / `coui-material3` / `coui-icons` 必须同版本。
- Throne 现状 `compileSdk 37`、`minSdk 33`、AGP `9.4.0`、Java 21：仅 `compileSdk` 不满足（用户已批准抬到 37.1）；另有 Kotlin `2.3.20` < 库 `kotlin-stdlib 2.4.20`、Compose BOM `2026.02.01`（解析 `1.10.4`）< 库 `1.13.0` 两处风险，按 ① 落定：Kotlin 插件与 Compose 一并升到库基线（Kotlin 2.4.20 / Compose ≥1.13.0），与 `compileSdk 37.1` 同批。
- COUI-Kit **没有** preference 包、导航栈、Snackbar、PullToRefresh、滚动条、TagView、MarqueeText 等；t8 判定 直映 6 / 改写 56 / **缺口 57（218 处）**。
- COUI-Kit 的模糊/材质模型是显式 `backdrop` + 正文源/窗口源分流，与 suqi8 的 provider 注入不同，`CouiBlur.kt` / `CouiPage.kt` / `MainShell.kt` 必须协同重写。
- 大量组件标注 `@RequiresApi(34)`，而仓库 `minSdk = 33`，必须补版本分支与降级。
- 图标现状只有 `COUIIcons` 18 个符号 / 32 处使用与 1 处 `R.drawable`，全仓 0 处 `androidx.compose.material.icons`；COUI-Kit 官方文档两处写明「其他通用图标建议优先考虑 Lucide Icons」。

## What Changes

- **工具链**：`buildSrc/src/main/kotlin/Helpers.kt:51` 的 `compileSdk` 由 `37` 抬到 `37.1`（用户已批准）；Kotlin 插件与 Compose BOM 一并升到库基线（Kotlin 2.4.20 / Compose ≥1.13.0），与 `compileSdk 37.1` 同批（①）。
- **依赖**：新增 `io.github.itoseo:coui:17.0.1`、`io.github.itoseo:coui-material3:17.0.1`（② 已定引入）、`com.composables:icons-lucide-cmp:2.2.1`，以及 `io.github.itoseo:coui-icons:17.0.1`（仅用于 Lucide 无对应的底栏状态与 ColorOS 特有图形）；suqi8 六件套保留到最后一个批次再移除（过渡期共存，同名符号用 import 别名）。
- **主题**：`SagerNet.onCreate()`（仅主进程）调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；在主题作用域边界提供 `LocalCouiDarkTheme`；主题根与 10 个 `COUITheme.*` 字段重映射；外观设置键（`appTheme` / `useSystemTheme` / `nightTheme` / `amoledTheme` / `couiMaterialBlur`）保持不变。按 ② 落定：引入 M3 根主题（`MaterialTheme` 根 + `Coui.initialize(defaultStyle = CouiMaterial3Style())`），保留 Monet 动态色。
- **组件**：119 个符号按 直映 / 改写 / 缺口 迁移；共享封装（`CouiBlur`、`CouiAppearance`、`CouiDialogs`、`CouiButtons`、`SettingRowWidgets`、`CouiPage`、`MainShell`、`MainActivity`）重写；缺口组件按 ④ 用 COUI-Kit 基础组件 + Material3/AndroidX 重建，不保留任何 suqi8 artifact。
- **背景源**：顶栏/底栏/Fab/浮动工具栏/搜索/输入栏用正文源，`Menu`/`Dialog`/`BottomSheet` 用窗口源（根部 `ProvideCouiMenuBackdrop`），禁止自采样。
- **API 门槛**：API 34+ / 33+ 组件统一版本分支 + 宿主等价入口 + renderer 创建失败降级。
- **导航**：按 ③ 迁到 AndroidX Navigation 3（`navigation3-ui 1.2.1` + `PredictiveBackNavDisplay` / `CouiBackPreset`），彻底移除 suqi8 `coui-nav`；`Route` 路由集合、push/pop、`pendingNav` 唤醒语义不变。
- **图标**：18 个符号全部走 Lucide；`coui-icons` 只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形（captain 裁定 2026-12-15）；不引入 `androidx.compose.material.icons`。
- **批次**：9 个最小自洽批次（1 工具链与依赖基线 → 2 主题初始化与外观 → 3 图标体系 → 4 基础控件与文本 → 5 列表容器、设置行与表单控件 → 6 对话框与浮层 → 7 其余缺口组件 → 8 页面骨架、背景源与导航 → 9 清理 suqi8、移除过渡桥接、规范同步、全量回归与发布），每批后紧跟 CI/真机验证。

## Capabilities

### New Capabilities

- `ui-toolkit`：定义 Compose UI 组件库的依赖来源、版本对齐与构建基线、主题初始化与深浅模式、背景源分层、API 门槛降级、图标策略、缺失组件的宿主替代、导航与路由语义、批次可回退要求。

### Modified Capabilities

- `repository-governance`：新增「Android 构建工具链基线」——工具链在 `buildSrc` 单点维护、`compileSdk` 不得低于依赖声明的 `minCompileSdk`、AGP 不得低于 `minAgpVersion`、禁止 `overrideLibrary`、升级由 GitHub Actions 验证。
- `settings-storage`：新增「外观设置键在 UI 库迁移中保持稳定」——外观键名/类型/默认值不变，失效选项保留键并安全忽略，备份恢复继续工作。

### 条件涉及（已定口径下）

- `i18n`：按已定口径（② 保留 Monet 动态色、④ 保持现有行为与文案），本变更不修改任何字符串资源；若实施中出现必须调整文案的情况，须另加 delta，并保持语言目录与基准对齐、不新增缺失（`uv run tools/diagnostics/i18n_coverage.py` 相对变更前基线不得新增缺失项）。
- 已逐个核对且**不涉及**：`app-widgets`（桌面小部件为传统 XML/RemoteViews）、`proxy-connection`、`connectivity-testing`、`profile-management`、`backup-restore`、`outbound-protocols`、`routing-rules`、`auto-selector`、`diagnostics-logging`。

## Impact

- **核心**：不涉及。不触碰 `ThroneCore.aar`、`nb4a.properties`、`.github/actions/throne-core/`。
- **Android**：涉及。`app/src/main/java/io/nekohasekai/sagernet/coui/` 下 40 个含 suqi8 引用的 `.kt`；`SagerNet.kt`（初始化）；`app/build.gradle.kts`（依赖）。
- **构建链**：涉及。`buildSrc/src/main/kotlin/Helpers.kt`（`compileSdk`）、`app/build.gradle.kts`（依赖、Kotlin 2.4.20、KSP 可用最新版与 Compose BOM 调整，①）。
- **开发工具布局**：不变（诊断脚本仍只在 `tools/diagnostics/`，经 `uv run` 执行）。
- **验证边界**：本地只做静态校验；APK 构建与运行时行为全部交给 GitHub Actions（`preview.yml` / `preview`、`release.yml` / `release`）与真机。`aar.yml` / `build-aar` 不适用（核心未改动）。
- **行为兼容性**：按已定口径（② 保留 Monet 动态色、④ 保持现有行为），不改变用户可见行为、文案、设置键、路由语义与备份格式。
- **同一发布的另一变更**：`openspec/changes/michongs-core-migration/`（换核与删 xray）与本变更同一发布（用户已确认；换核变更不再引入产品风味维度）。两变更批次不合并、各自提交与验证；共享文件（`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`、`.github/workflows/preview.yml` 与 `.github/actions/android-build/action.yml`、`app/src/main/res/values*/strings.xml`、`README.md`）按发布编排顺序串行处理，冲突时以先落地方为准、后落地方 rebase 后重做该步骤并重新触发 CI。`verify_abi` 输入由换核变更批次 1 在同一发布内提供。

## 来源与目标版本

- 目标组件库：ItosEO/COUI-Kit `17.0.1`——Maven Central `io.github.itoseo:coui` / `coui-icons` / `coui-material3`（2026-12-12 发布）；上游 tag `v17.0.1`（commit `1b5b6d8a527b56f1f3928f7c78db0d60d36622df`），main HEAD `9356b7483601e8d20795a1a06da1c11a7e709e7e`；许可证 MPL-2.0。
- 图标：Lucide（上游 ISC）经 `com.composables:icons-lucide-cmp:2.2.1`（MIT）接入；备选 `com.composables:icons-lucide-android:2.2.1`。
- 现基线：suqi8 `io.github.suqi8.coui.kmp:*-android:2.1.0`；`compileSdk 37`、`minSdk 33`、`targetSdk 37`、AGP `9.4.0`、Gradle `9.6.0`、Kotlin `2.3.20`、KSP `2.3.15`、Compose BOM `2026.02.01`。
- 证据报告：`docs/design/coui-kit-migration-audit.md`（t8）、`docs/design/coui-kit-evidence.md`（t9）、`docs/design/coui-kit-decision.md`（t10/t16）。

## ①–④ 落定口径（captain 默认口径，用户可推翻）

| 项 | 落定口径 | 依据 | 影响 |
| --- | --- | --- | --- |
| ① 工具链 Kotlin / Compose | Kotlin 插件升到 2.4.20；KSP 升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 CI 实证与 Kotlin 2.4.20 的兼容；调整/移除会覆盖传递版本的 Compose BOM 声明，使 Compose 1.13.0 / material3 1.5.0 生效；与 `compileSdk 37.1` 同批 | 库 POM 依赖 `kotlin-stdlib 2.4.20` 与 Compose 1.13.0；platform BOM 会把库需要的版本压回 1.10.4 | 改动面含 KSP、编译器插件与 BOM；批次 1 一次性对齐，由 CI 实证 |
| ② 主题路径 | 引入 `coui-material3`，新增 `MaterialTheme` 根；`SagerNet.onCreate()` 仅主进程调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；提供 `LocalCouiDarkTheme`；保留 Monet 动态色 | 保留现有行为；原生主题不读壁纸动态色会使现有开关失效 | 新增 M3 根与 `material3 1.5.0` |
| ③ 导航栈 | 迁 AndroidX Navigation 3（`navigation3-ui 1.2.1` + `PredictiveBackNavDisplay` / `CouiBackPreset`），彻底移除 suqi8 `coui-nav` | COUI-Kit 只提供 navigation3 转场预设；Navigation 3 已是核心库 API 依赖 | 需重写 `MainActivity` 导航装配与全部 `nav.push(...)` 调用点 |
| ④ 缺失组件重建 | 用 COUI-Kit 基础组件 + Material 3 / AndroidX 重建，不保留任何 suqi8 artifact；替代保持现有用户可见行为与文案 | 保留现有行为；不引入新功能 | 工作量集中在 `SettingRowWidgets.kt` 与 `CouiPage.kt`；行为差异须实施前回报并经用户确认 |

以上四项为 captain 默认口径（用户未答复），用户可随时推翻；推翻某项时只回退/调整对应批次的步骤，不重排已完成批次。