# COUI-Kit 替换与 Lucide 图标方案（决策稿）

- 任务：t10（coui-author）
- 日期：2026-12-15
- 仓库：ThroneForAndroid，分支 `coui-ui`（HEAD `c64a73bb`）
- 状态：**已通过核验（t17）与评审（t22 → t26 → t27 复评 pass），待实施**（用户口径①：先出方案，评审通过后再实施）；①–④ 已按 captain 默认口径落定（见 §13），用户可随时推翻
- 依据：`docs/design/coui-kit-migration-audit.md`（t8，Throne 侧调用面与图标）、`docs/design/coui-kit-evidence.md`（t9，上游接入事实）、用户 2026-12-15 三项决定
- 配套 OpenSpec 变更：`openspec/changes/coui-kit-migration/`
- 标记约定：【实测】= 本仓库或 t8/t9 直读证据；【CI 验证】= 本地不可验证，须由 GitHub Actions 给出结论

## 0. 结论摘要

1. **用户已定（2026-12-15）**：① 先出方案（OpenSpec 变更提案），评审通过后再实施；② 通用图标优先 Lucide，Lucide 没有的用 COUI-Kit 的 `coui-icons` 补；③ 允许把 `compileSdk` 从 37 抬到 37.1。
2. **目标依赖**：`io.github.itoseo:coui` + `io.github.itoseo:coui-icons` **17.0.1**（Maven Central，2026-12-12，MPL-2.0）；Lucide 用 `com.composables:icons-lucide-cmp:2.2.1`（MIT，上游 Lucide ISC）；`coui-material3` 按 ② 一并引入（同版本 17.0.1）。
3. **改动面【实测】**：suqi8 import 338 行 / 119 个符号 / 583 处使用点，全部在 `io.github.suqi8.coui.kmp.*`，分布在 `coui` 包 40/47 个 `.kt`；583 处使用点的计数口径见 audit 附录 B；判定 直映 6 / 改写 56 / **缺口 57（218 处）**。
4. **三处工具链硬差距**：
   - `compileSdk 37 < 37.1`（`buildSrc/src/main/kotlin/Helpers.kt:51`）→ 已批准抬升；
   - `Kotlin 2.3.20 < 库 kotlin-stdlib 2.4.20`；
   - `Compose BOM 2026.02.01（解析 1.10.4）< 库 Compose 1.13.0 / material3 1.5.0`。
   后两处按 **① 落定**：Kotlin 插件与 Compose 一并升到库基线（Kotlin 2.4.20 / Compose ≥1.13.0），与 `compileSdk 37.1` 同批（见 §3、§13）。
5. **四项已按 captain 默认口径落定**（原则：保留现有行为 + 彻底换掉 suqi8；用户可随时推翻）：① Kotlin 2.4.20 / Compose ≥1.13.0 与 `compileSdk 37.1` 同批；② M3 根主题保留 Monet 动态色；③ 迁 AndroidX Navigation 3 并移除 suqi8 `coui-nav`；④ 缺口组件用 COUI-Kit 基础组件 + Material3/AndroidX 重建，不保留任何 suqi8 artifact。
6. **批次**：9 个最小自洽批次（工具链 → 主题 → 图标 → 基础控件 → 列表/设置行与表单控件 → 对话框 → 缺口组件 → 骨架/背景源/导航 → 清理与发布）。suqi8 依赖保留到最后一批；回退按批次依赖逆序进行（依赖关系见 tasks 0. 约定）。批次明细见 `openspec/changes/coui-kit-migration/tasks.md`。
7. **验证边界**：编译与运行结论全部交 GitHub Actions（`preview.yml` / `preview`、`release.yml` / `release`）与真机；`aar.yml` / `build-aar` 不适用（核心未改动）；本地只做静态校验。

## 1. 现状与目标

### 1.1 现状【实测】

- 依赖：`app/build.gradle.kts:101-117` 声明 Compose BOM `2026.02.01`、`androidx.compose.material3:material3`，以及 suqi8 六件套 `2.1.0`（`coui-ui-android`、`coui-preference-android`、`coui-icons-android`、`coui-blur-android`、`coui-squircle-android`、`coui-nav-android`；其中 squircle 全仓 0 引用）。
- 调用面：338 行 import、119 个符号、583 处使用点（不含 import 行），**没有** `io.github.suqi8.coui.kmp` 之外的直接引用；`coui` 包 47 个 `.kt` 中 40 个含 suqi8 引用，引用最多的是 `CouiPage.kt`（29）、`RouteEditPage.kt`（20）、`ProtocolEditorPage.kt`（19）。
- 图标：只有 `COUIIcons`（18 个符号 / 32 处使用）与 1 处 `R.drawable`（`coui/ProfileActions.kt:29`）；全仓 **0 处** `androidx.compose.material.icons` import、0 处 `Icons.*`。
- 主题：`coui/MainActivity.kt:120-128` 用 `COUITheme(controller = ThemeController(mode))` 包裹 `AppShell()`，并提供 App 自定义的 `LocalCouiBlurEnabled`；`coui/CouiAppearance.kt` 持有 `night` / `monet` / `blur` 三个 `StateFlow`，`schemeMode()` 映射到 suqi8 `ColorSchemeMode`（MonetDark/MonetLight/MonetSystem/Dark/Light/System）。
- 导航：`coui/MainActivity.kt:23-24,143,149,636` 与 `coui/Route.kt:3` 使用 suqi8 `nav.core`（`NavDisplay` / `rememberNavController` / `NavController` / `NavKey`）。
- 外观设置键：`database/DataStore.kt:79-82`（`appTheme`、`useSystemTheme`、`nightTheme`、`amoledTheme`）与 `coui/CouiAppearance.kt:25` 的 `couiMaterialBlur`（直接读写 `configurationStore`，未在 `SettingsRegistry` 注册）。
- 历史背景：`docs/design/coui-replacement.md` 记录了 suqi8 COUI 替换（v2.1.1-coui.1 起）与既有取舍（协议编辑器 Compose 化、菜单改用列表对话框等）。

### 1.2 目标

- 用 ItosEO/COUI-Kit 17.0.1 替换 suqi8 COUI 2.1.0；迁移完成后 App 的 Compose UI 组件只来自 COUI-Kit 与宿主自建封装。
- 图标：通用图标优先 Lucide，Lucide 没有的用 `coui-icons`。
- 不新增功能；除经用户确认的变更外，不改变用户可见行为、文案、设置键与路由语义。

### 1.3 不做的事

- 不改核心：不触碰 `ThroneCore.aar`、`nb4a.properties`、`.github/actions/throne-core/`。
- 不引入 `androidx.compose.material.icons`。
- 不改备份格式、设置键名、路由集合与导航语义。
- 与 `openspec/changes/michongs-core-migration/` 同一发布（用户已确认；换核变更不再引入产品风味维度）：批次不合并，该变更删除的 coui 页面只按现状删除。

## 2. 依赖与版本

| 组件 | 坐标 | 版本 | 来源 | 许可 | 备注 |
| --- | --- | --- | --- | --- | --- |
| COUI-Kit 核心 | `io.github.itoseo:coui` | `17.0.1` | Maven Central（2026-12-12）；tag `v17.0.1`（commit `1b5b6d8a`） | MPL-2.0 | 传递依赖：`navigation3-ui 1.2.1`、`dynamicanimation 1.1.0`、Compose `1.13.0`、`kotlin-stdlib 2.4.20` |
| COUI-Kit 图标 | `io.github.itoseo:coui-icons` | `17.0.1` | 同上 | MPL-2.0 | 可选模块；`CouiIcons`（Filled / Outlined / Monochrome / Bitmap）；仅用于 Lucide 无对应的底栏状态与 ColorOS 特有图形（captain 裁定 2026-12-15） |
| COUI-Kit M3 适配 | `io.github.itoseo:coui-material3` | `17.0.1` | 同上 | MPL-2.0 | 可选模块；**② 已定引入**；依赖 `material3 1.5.0` |
| Lucide（Compose） | `com.composables:icons-lucide-cmp` | `2.2.1` | Maven Central | MIT（上游 Lucide ISC） | `ImageVector`，以 `Lucide.*` 访问；POM 依赖 JetBrains Compose `foundation 1.9.3` + `kotlin-stdlib 2.2.21`，与 androidx Compose 共存【CI 验证】 |
| Lucide（Android 备选） | `com.composables:icons-lucide-android` | `2.2.1` | Maven Central | MIT | `R.drawable.lucide_*` + `painterResource`；仅在 `-cmp` 与 androidx Compose 冲突时改用 |

- 版本规则：`coui` / `coui-material3` / `coui-icons` **必须同版本**；前两位跟随 ColorOS 基线，第三位为正式版序号；`-alphaN` 仅发 JitPack。
- 移除（最后一批）：suqi8 六件套 `2.1.0`。
- 来源：t9 §1–§2（Maven Central `maven-metadata.xml`/POM、tag `v17.0.1` 源码、Lucide LICENSE 与 compose-icons README）。

## 3. 工具链改动

| 项 | 现状【实测】 | 库要求 | 处置 |
| --- | --- | --- | --- |
| `compileSdk` | `37`（`buildSrc/src/main/kotlin/Helpers.kt:51`） | `aarMetadata.minCompileSdk 37.1` | **抬到 37.1**（已批准；buildSrc 单点，改一处影响全部模块） |
| `buildToolsVersion` | `37.0.0`（`Helpers.kt:50`） | 未声明 | 随 `compileSdk` 核对【CI 验证】 |
| `minSdk` | `33`（`Helpers.kt:53`） | `31` | 满足；但 34+ 组件需版本分支（§8） |
| `targetSdk` | `37`（`Helpers.kt:54`） | — | 不变 |
| AGP | `9.4.0`（`buildSrc/build.gradle.kts:10`） | `>= 9.1.0` | 满足 |
| Java 字节码 | `VERSION_21`（`Helpers.kt:62-63`） | 库字节码 17 | 满足 |
| Kotlin | `2.3.20`（`buildSrc/build.gradle.kts:11`；根 `build.gradle.kts:12-13`），KSP `2.3.15`（根 `:11`） | POM 依赖 `kotlin-stdlib 2.4.20` | **① 已定**：Kotlin 插件升到 2.4.20；KSP 升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 CI 实证与 Kotlin 2.4.20 的兼容（captain 默认口径，用户可推翻）；低版本编译器消费 2.4 元数据预期报错【CI 验证】 |
| Compose | BOM `2026.02.01`（`app/build.gradle.kts:102`）→ 解析 `1.10.4` / `material3 1.4.0` | `1.13.0` / `material3 1.5.0` | **① 已定**：调整/移除会覆盖传递版本的 BOM 声明，使库要求的 Compose 1.13.0 / material3 1.5.0 生效（captain 默认口径，用户可推翻）；platform BOM 可能把库需要的版本压回 1.10.4，由 CI 实证【CI 验证】 |
| lint | `checkAllWarnings = true`、`warningsAsErrors = true`（`Helpers.kt:65-69`） | 大量 `@RequiresApi(34)` 入口 | 高风险：补齐版本分支前可能直接失败【CI 验证】 |

- 禁止用 `overrideLibrary` 绕过库的 `minSdk` / `minCompileSdk` 元数据检查（上游 compatibility.md 明确禁止）。
- 本地不可验证：AGP 9.4.0 是否接受非整数 `compileSdk 37.1`、对应 SDK 平台与 buildTools 是否可用，均由批次 1 的 CI 验证（t9 §7.1）。

## 4. 组件映射

### 4.1 判定汇总【实测】（t8 §1.3）

| 判定 | 符号数 | import 行 | 使用点 |
| --- | ---: | ---: | ---: |
| 直映（近名 API 直接替换） | 6 | 22 | 27 |
| 改写（有对应能力但签名/模型不同） | 56 | 188 | 338 |
| 缺口（核心库无对应物） | 57 | 128 | 218 |

完整 119 个符号的逐项映射见 t8 §2；按子包分布见 t8 §1.2（`basic` 48、`icon` 19、`preference` 15、`blur` 12、`effect` 7、`layout` 4、`overlay` 4、`theme` 3、`nav` 3、`utils` 3、`interfaces` 1）。

### 4.2 共享封装层的重写要点（t8 §4）

| 文件 | 现状（suqi8） | COUI-Kit 侧 | 判定 |
| --- | --- | --- | --- |
| `coui/CouiBlur.kt` | provider 注入模型（`MaterialBackdropProvider` / `MaterialBlurProvider` / `LocalMaterialBackdrop` / `LocalPopupMaterialBlur` / `MaterialBlurSpec` 等） | 显式 `backdrop` 参数 + 正文源/窗口源分流（`rememberCouiBackdrop()` / `ProvideCouiBackdrop` / `ProvideCouiMenuBackdrop` / `Modifier.couiBackdrop`） | **整体重写**；禁止自采样 |
| `coui/CouiAppearance.kt` | `ColorSchemeMode`（Monet/System）、`couiMaterialBlur` 键 | 无枚举；`Coui.initialize` + `LocalCouiDarkTheme` | **缺口**（②） |
| `coui/CouiDialogs.kt` | `OverlayDialog` / `OverlayListDialog` / `OverlaySecurityDialog` / `DialogButtonBar` / `DialogDefaults` | `Dialog` / `SingleChoiceDialog` / `InputDialog` + `CouiDialogAction` + `CouiDialogDefaults.material` | 改写；`OverlaySecurityDialog` 无对应（④） |
| `coui/CouiButtons.kt` | `IconButton`（40dp 圆）+ `COUITheme.colorScheme.*` | `com.itos.coui.icon.Icon`；通用 `IconButton` 缺失（顶栏 `TopAppBarButton` 需 API 34+） | **缺口**（④） |
| `coui/SettingRowWidgets.kt`（418 行，45 处使用点） | `BasicComponent` + preference 符号 + `OverlayDialog` | `Item` / `TextField` / `Dialog` + `CouiDialogAction` | **缺口为主**，全仓最大单文件改写面（④） |
| `coui/CouiPage.kt`（358 行，29 import） | `Scaffold` / `TopAppBar` / `SmallTopAppBar` / `PullToRefresh` / `SnackbarHost` / `VerticalScrollBar` / `TopAppBarGlow` / `FabPosition` / `ToolbarPosition` / 回弹与触觉 | `Scaffold` / `TopAppBar` + `TopAppBarSurface` / `CouiTopAppBarScrollBehavior` / `TopAppBarSearch` / `Modifier.couiVerticalScroll` / `rememberCouiOverscrollEffect` | 改写 + 多处缺口（④） |
| `coui/MainShell.kt` | `FloatingNavigationBar(Item)` / `Surface` / `layerBackdrop` / `LocalMaterialBackdrop` | `NavigationBar` + `CouiNavigationItem`（**API 34+**，需 backdrop）；`Surface` 缺失 | 改写 + API 33 降级分支 |
| `coui/MainActivity.kt` | `COUITheme(controller)` / `rememberCouiSchemeMode()` / `NavDisplay` / `rememberNavController` | `CouiTheme` + Application 级 `Coui.initialize`；导航见 §9 | 改写（②③） |

### 4.3 主题字段重映射【实测】（t8 §4.1，实际用到 10 个 `COUITheme.*` 字段）

| suqi8 字段 | 使用处 | COUI-Kit 侧 |
| --- | --- | --- |
| `colorScheme.cardBackground`（5） | GroupsPage、ProfileSelectPage、ProfilesPage 等 | `CouiTheme.colorScheme.surface` / `CouiPageDefaults.themeColors()`（需核对） |
| `colorScheme.primary`（2） | GraphsPage:141、ProfilesPage:226 | `CouiTheme.colorScheme.accent` / `primary`（需核对） |
| `colorScheme.orange`（2） | GraphsPage:142、LogsPage:97 | 无同名，需自定义色 |
| `colorScheme.error`（1） | LogsPage:96 | `CouiTheme.colorScheme.error`（需核对） |
| `colorScheme.labelSecondary`（1） | LogsPage:98 | `onSurfaceVariant` |
| `colorScheme.backgroundWithCard`（1） | CouiBlur.kt:38 | 无同名，用 `CouiTheme.colorScheme.background` |
| `colorScheme.isDark`（1） | CouiBlur.kt:97 | `CouiTheme.isDark` |
| `textStyles.caption`（2） / `textStyles.bodyS`（1） | SettingRowWidgets:204、HomeCards:160 | `rememberCouiTextStyle(CouiTextKind.*)` / `CouiTheme.typography` |
| `primary` / `onPrimary` / `disable` / `labelPrimary` | CouiButtons.kt:30,36,42-44 | 无 `disable` / `labelPrimary`，映射到 `contentColor` / `onSurfaceVariant` 等 |

## 5. 缺口与替代（④ 已定：COUI-Kit 基础组件 + Material3/AndroidX 重建）

下表列出 t8 判为「缺口」的消费者与 COUI-Kit 侧候选。**④ 已定（captain 默认口径，用户可推翻）**：缺口组件用 COUI-Kit 基础组件 + Material 3 / AndroidX 重建，不保留任何 suqi8 artifact；替代 MUST 保持现有用户可见行为与文案，任何行为差异须在实施前回报并经用户确认。

| 缺口能力（suqi8） | 消费者（`coui/` 下文件） | COUI-Kit 候选 |
| --- | --- | --- |
| `preference.*` 15 个符号 | SettingRowWidgets + 21 个页面（`PreferenceCategory` 22 import/35 处、`ArrowPreference` 8/12、`SwitchPreference` 8/14、`InputPreference` 3/12、`ButtonPreference` 1/11 等） | `Group(title=…)` + `Item` + `Switch` / `Checkbox` / `RadioButton` / `Slider` / `TextField` / `Button` + `Dialog` / `Menu` |
| `SnackbarHost` / `SnackbarHostState` | CouiPage、RouteEditPage | 无 |
| `PullToRefresh` | CouiPage | 无 |
| `VerticalScrollBar` / `rememberScrollBarAdapter` / `glowScrollOffsetPx` / `ExperimentalScrollBarApi` | CouiPage | 无（仅菜单内部 `CouiMenuScrollBar`） |
| `SmallTopAppBar` | CouiPage | `TopAppBar` + `CouiPageDefaults.toolbarHeight` |
| `TopAppBarGlow` | CouiPage | `TopAppBarSurface` 渐进模糊 |
| `scrollEndHaptic` | CouiPage | `View.performCouiHapticFeedback` |
| `FabPosition` / `ToolbarPosition` | CouiPage | `Scaffold` 位置参数（需逐项核对） |
| 通用 `IconButton` | CouiButtons、CouiPage、GroupEditPage、ProfilesPage、ProtocolEditorPage、RouteProfilesPage、SubscriptionsPage | 顶栏 `TopAppBarButton`（API 34+）/ `Button` + `Icon` / `Item` trailing |
| `Surface` | HomeCards、MainShell | `Box` + background 或宿主 M3 `Surface` |
| `Card`（高频容器，t8 判改写） | 23 个页面 | `Group`（`CouiPageDefaults.shape` / `horizontalMargin`） |
| `Chip` | LogsPage | 无（仅 `ChipTab*`，API 34+） |
| `TagView` | ProfileSelectPage、ProfilesPage | 无 |
| `MarqueeText` | HomeCards | 无 |
| `TopTips` | HomePage、MainActivity | 无 |
| `ListDetailLayout` | HomePage | 无 |
| `SearchHistory` | SettingsTabPage | 无 |
| `EmptyState` | DashboardPage | 无 |
| `CompleteState` / `CompleteStateType` | HomePage | 无 |
| `InstallLoadState` | GeoDownloadRow、RuleSetPicker、SubscriptionQueueRow | 无 |
| `SwipeAction` / `SwipeActionItem` / `rememberSwipeActionItemState` | GroupsPage、ProfilesPage、SubscriptionQueueRow、SubscriptionsPage | 仅 `swipereveal.CouiSwipeRevealDefaults` 预设 |
| `expandableGroup` | GroupEditPage、RouteEditPage | 无（`Group` / `Item` 未提供展开分组） |
| `OverlaySecurityDialog` | CouiDialogs、MainActivity | `Dialog` + 自定义内容（声明 + `Checkbox`） |
| `nav.core.*` | MainActivity、Route | `PredictiveBackNavDisplay`（navigation3）；无栈与控制器 | **③ 已定**：迁 AndroidX Navigation 3（§9） |
| `ThemeController` / `ColorSchemeMode` | MainActivity、CouiAppearance | 无；`Coui.initialize` + `LocalCouiDarkTheme` | **② 已定**：M3 根主题保留 Monet（§6） |
| provider 式模糊桥接（`MaterialBackdropProvider` / `MaterialBlurProvider` / `LocalMaterialBackdrop` / `LocalPopupMaterialBlur` / `MaterialBackdropSpec` / `MaterialBlurSpec` / `MaterialBlurStyle` / `ViewBlurStyle` / `MaterialBlurDefaults`） | CouiBlur、CouiPage、MainShell | 显式 `backdrop` + `ProvideCouiBackdrop` / `ProvideCouiMenuBackdrop`（§7） | 随骨架批次重写 |

## 6. 主题与外观（② 已定：M3 根主题，保留 Monet 动态色）

### 6.1 已定路径（A）与未采用路径（B，备查）

| 维度 | A. M3 适配路径（**已定**；引入 `coui-material3`） | B. 原生路径（未采用，备查） |
| --- | --- | --- |
| 初始化 | `SagerNet.onCreate()`（**仅主进程**）调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`，不可重复（`check(!initialized)`） | 同样需要 `Coui.initialize`（原生 `CouiStyle`），仅主进程、仅一次 |
| 宿主主题根 | 需新增 `MaterialTheme` 根（当前全仓 0 处 `MaterialTheme` / `androidx.compose.material3` import） | 不需要 M3 根；`CouiTheme` 原生预设（`Theme.COUI` 蓝） |
| Monet 动态色 | 可经 `MaterialTheme`（`dynamicLightColorScheme` 等）保留；`CouiMaterial3Style()` 默认基于宿主 `primary` 生成 HCT 强调色（`useHctColors = false` 可关） | **原生主题不读壁纸动态色 → 现有 Monet 开关失效**（未采用） |
| 依赖影响 | 引入 `material3 1.5.0`、`material-color-utilities 5.0.1` | 不引入 M3 适配模块 |
| 视觉 | 组件默认配色/字体随宿主 `MaterialTheme`；局部可回退原生预设 | 更接近 ColorOS 原生观感 |

落定依据：保留现有行为——Monet 动态色与独立夜间模式是现有功能，原生路径不读壁纸动态色会使现有开关失效；M3 路径是唯一能同时满足 COUI-Kit 适配与保留动态色的方案。captain 默认口径，用户可推翻。

### 6.2 两条路径的共同约束【实测】

- Throne 有独立夜间模式（`SagerNet.kt:91-92` `Theme.apply()` / `Theme.applyNightTheme()`、`DataStore.nightTheme`、`NIGHT_AUTO_BATTERY`、`coui/CouiAppearance.kt:19-31`），因此**必须**在主题作用域边界 `CompositionLocalProvider(LocalCouiDarkTheme provides darkTheme)`；未提供时库回退 `isSystemInDarkTheme()`。
- 初始化只允许在主进程：`SagerNet.onCreate()` 同时服务 `:bg` 进程（`SagerNet.kt:55-56,63-79`），而 `:bg` 进程不创建 Compose UI；重复初始化会抛异常。
- 外观设置键保持不变：`appTheme` / `useSystemTheme` / `nightTheme` / `amoledTheme`（`DataStore.kt:79-82`）与 `couiMaterialBlur`（`CouiAppearance.kt:25`），以保证备份恢复继续工作。
- 过渡期采用**双主题嵌套**（`CouiTheme { COUITheme(controller) { … } }`）：未迁移的 suqi8 组件继续读 suqi8 主题，已迁移组件读 `CouiTheme`；最后一批移除 suqi8 主题。

## 7. 背景源与材质

- **正文源**：顶栏、底栏、Fab、浮动工具栏、搜索、输入栏使用正文背景源——COUI `Scaffold` 自动提供；第三方容器须显式挂 `.couiBackdrop(backdrop)`。
- **窗口源**：`Menu`、`Dialog`、`BottomSheet` 使用窗口背景源——`Scaffold` 不提供，须在根部挂 `ProvideCouiMenuBackdrop`。
- **禁止自采样**：不得在宿主侧自行录制/采样背景。
- `coui/CouiBlur.kt`（111 行、15 个 import）整体重写：suqi8 的 provider 桥接在 COUI-Kit 不存在，改为显式 `backdrop` 参数传递；`CouiPage.kt`、`MainShell.kt` 必须协同改写，否则菜单/弹窗材质失效。
- 门槛：采样 API 31+；`RuntimeShader` 渐进模糊/轮廓光/融球 33+；浮动表面/玻璃面板 34+；`Dialog` 材质需 33+ 且有窗口源，否则显式传非空 `material` 会抛异常。

## 8. API 门槛处理

- 仓库 `minSdk = 33`，因此 **API 34+ 组件在 API 33 设备上必须有宿主等价入口或运行时降级**：`NavigationBar`、`Fab`、`FloatingToolbar`、`TopAppBarButton` / `TopAppBarSearch`、`ChipTab` / `ChipTabRow`、`MessageInputBar`、带 `backdrop` 的 `Button` / `SegmentedControl`、浮动表面与玻璃面板。
- API 33+ 门槛：`ProgressBar`、`RuntimeShader` 渐进模糊、轮廓光、融球、弹窗与面板材质。
- 处理方式：统一版本分支（`Build.VERSION.SDK_INT`）+ 宿主等价入口；`CouiFloatingRenderer` / `CouiMetaballRenderer` / `CouiShadowRenderer` / `CouiConicProgressRenderer` 创建失败由宿主降级，且不得跨节点共享。
- 风险：`lint { warningsAsErrors = true }` 下，版本分支未补齐可能直接使构建失败【CI 验证】；不得以 suppress 掩盖真实的版本门槛问题。
- 验证：需要 API 33 与 API 34+ 两类设备/模拟器；x86_64 模拟器包需 `THRONE_VERIFY_ABI=x86_64` 构建。

## 9. 导航（③ 已定：AndroidX Navigation 3）

| 方案 | 做法 | 影响 |
| --- | --- | --- |
| **A. 迁 AndroidX Navigation 3（已定）** | 用 `navigation3-ui 1.2.1`（已是核心库 API 依赖）+ `PredictiveBackNavDisplay` / `CouiBackPreset`；`Route` 保持 sealed interface，改为 Navigation 3 的条目类型；`pendingNav` 语义保持 | 与库同源、预测返回可用；需要重写 `MainActivity` 导航装配与全部 `nav.push(...)` 调用点 |
| B. 过渡期保留 suqi8 `coui-nav`（不采用） | 组件迁移期间不动导航，最后一批再迁 | 导航行为零风险；但 suqi8 依赖无法在最后一批一次删净，清理批变大 |
| C. 宿主自建最小栈（不采用） | 不引入 Navigation 3，宿主实现 push/pop 栈 | 工作量与回归风险最高 |

落定依据：COUI-Kit 只提供 navigation3 转场预设，`navigation3-ui 1.2.1` 已是核心库 API 依赖；彻底移除 suqi8 `coui-nav` 符合「彻底换掉 suqi8」。captain 默认口径，用户可推翻。

不变量（必须保持）：`Route` 路由集合与参数、push/pop 语义、Activity 级 `pendingNav` 唤醒（首启 `CouiFirstStart`、导入 Intent、`promptVpnSignIn`）、返回手势行为。

## 10. 图标映射

### 10.1 映射表【实测】（t8 §3.1；17 个 Lucide 名称已对照 `lucide-static` `tags.json`，`Delete` 取 `trash`）

| suqi8 符号 | 使用处 | 目标 | 目标名 |
| --- | ---: | --- | --- |
| `COUIIcons.Add` | 4 | Lucide | `plus`（`Plus`） |
| `COUIIcons.Delete` | 3 | Lucide | `trash`（`Trash`；备选 `delete`） |
| `COUIIcons.Info` | 2 | Lucide | `info`（`Info`） |
| `COUIIcons.Back` | 1 | Lucide | `arrow-left`（`ArrowLeft`；RTL 镜像需自行处理） |
| `COUIIcons.More` | 1 | Lucide | `ellipsis`（`Ellipsis`） |
| `COUIIcons.Ok` | 6 | Lucide | `check`（`Check`） |
| `COUIIcons.Edit` | 3 | Lucide | `pencil`（`Pencil`） |
| `COUIIcons.GridView` | 2 | Lucide | `layout-grid`（`LayoutGrid`） |
| `COUIIcons.Pause` / `Play` | 1 + 1 | Lucide | `pause` / `play` |
| `COUIIcons.Notes` | 1 | Lucide | `notebook-pen`（`NotebookPen`） |
| `COUIIcons.Home` | 1 | Lucide | `house`（`House`） |
| `COUIIcons.Refresh` | 1 | Lucide | `refresh-cw`（`RefreshCw`） |
| `COUIIcons.Settings` | 1 | Lucide | `settings` |
| `COUIIcons.Paste` | 1 | Lucide | `clipboard-paste`（`ClipboardPaste`） |
| `COUIIcons.Copy` | 1 | Lucide | `copy` |
| `COUIIcons.ExpandLess` / `ExpandMore` | 1 + 1 | Lucide | `chevron-up` / `chevron-down` |

- 划分依据：用户决定「通用图标优先 Lucide，缺的才用 `coui-icons`」；captain 裁定（2026-12-15）：现有 18 个 `COUIIcons` 符号在 Lucide 均有对应，全部走 Lucide，`coui-icons` 只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形。
- 括号内 PascalCase 为 `icons-lucide-cmp` 的对象名形式（`Lucide.Check` 等），**实现时须按该库实际命名核对**。
- 1 处 `R.drawable`（`coui/ProfileActions.kt:29` `ic_qu_shadowsocks_launcher`）与 `AboutPage.kt` 的 mipmap 位图不属于图标体系，保持不变。

### 10.2 渲染规则【实测】（t9 §6.1）

- `com.itos.coui.icon.Icon` 三个重载均以 `modifier` 为首位参数，**必须用具名参数** `imageVector=` / `painter=` / `bitmap=`。
- 省略 `tint` 继承 `CouiTheme.contentColor`；`tint = Color.Unspecified` 保留原色；无固有尺寸回退 `24.dp`；位图按原始像素测量，需配 `Modifier.size`。
- 全仓不得引入 `androidx.compose.material.icons`。
- 视觉等价性（线宽、圆角、语义）需设计确认【需设计确认】（t9 §7.5）。

## 11. 批次与验证策略（概览）

| 批次 | 内容 | 关联决定 | 验证 |
| --- | --- | --- | --- |
| 1 | 工具链与依赖基线（`compileSdk 37.1`、新增 COUI-Kit/Lucide 依赖，suqi8 保留共存） | ① | CI（`preview.yml` / `preview`）；真机不适用（无行为变化） |
| 2 | 主题初始化与外观（`Coui.initialize`、`LocalCouiDarkTheme`、主题根、颜色字段重映射） | ② | CI + 真机（深浅色 / 动态色 / 模糊开关 / 备份恢复后主题 / 多进程） |
| 3 | 图标体系（18 符号全部 → Lucide；`coui-icons` 仅留给底栏状态与 ColorOS 特有图形） | — | CI + 真机（图标显示、RTL、tint、设计确认） |
| 4 | 基础控件与文本（`Text` / `Icon` / `Button` / `TextField` / `ProgressBar`） | — | CI + 真机（对应页面） |
| 5 | 列表容器、设置行与表单控件（`Card`→`Group`、`CardListGroup`→`Group`+`Divider`、preference 15 符号重建为 `Item` + `Switch` / `Checkbox` / `RadioButton` / `Slider` / `TextField` / `Button` / `ProgressBar`、`expandableGroup` 重建） | ④ | CI + 真机（12 个设置子页读/写路径） |
| 6 | 对话框与浮层（`Overlay*Dialog`→`Dialog` 系列、`DialogButtonBar`→`CouiDialogAction`、`OverlaySecurityDialog` 重建、窗口源 `ProvideCouiMenuBackdrop`） | ④ | CI + 真机（菜单/弹窗/首启知情同意、API 33 无材质降级） |
| 7 | 其余缺口组件（Snackbar / PullToRefresh / 滚动条 / TagView / MarqueeText / TopTips / ListDetailLayout / SearchHistory / 空态 / 完成态 / SwipeAction / Surface / Chip / 通用 IconButton / SmallTopAppBar / glow / 触觉） | ④ | CI + 真机（按组件逐项） |
| 8 | 页面骨架、背景源与导航（`Scaffold` / `TopAppBar` / `NavigationBar` / `Fab` / `CouiBlur` / `MainShell` / `CouiPage` / 导航） | ③ | CI（含 `THRONE_VERIFY_ABI=x86_64`）+ 真机（主链路、返回手势、材质、API 33 降级） |
| 9 | 清理 suqi8、移除过渡桥接、规范同步、全量回归与发布 | — | CI（`preview` + `release`）+ 真机全量回归 |

- 顺序原则：**叶子 → 容器 → 骨架 → 清理**。叶子组件不依赖 backdrop，可先在 suqi8 骨架内替换；骨架与背景源最后切换，避免中间批次出现「suqi8 `Scaffold` + COUI-Kit 材质组件」的错配。
- 每批结束后 App 必须仍可构建并保持既有行为；suqi8 依赖保留到批次 9；回退按批次依赖逆序进行（1→2；2→3、4、5、6、7、8；3→4；5→6；7→8；8→9）。
- `aar.yml` / `build-aar` 在所有批次均**不适用**（核心未改动；`preview`/`release` 内部仍会调用 `throne-core` 复合动作取 AAR）。
- 与 `michongs-core-migration` 同一发布：共享文件（`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`、`.github/workflows/preview.yml` 与 `.github/actions/android-build/action.yml`、`app/src/main/res/values*/strings.xml`、`README.md`）按发布编排顺序串行处理；冲突时以先落地方为准、后落地方 rebase 后重做该步骤并重新触发 CI（明细见 tasks 0. 约定）。

## 12. 风险与回退

| 风险 | 等级 | 缓解 | 回退 |
| --- | --- | --- | --- |
| 工具链不可本地验证（`compileSdk 37.1` / Kotlin / Compose） | 高 | 批次 1 单独验证并回传依赖解析证据 | 先回退全部下游批次，再回退批次 1 |
| KSP 无 2.4.x 版本（`symbol-processing-gradle-plugin` 的 latest / release 均为 `2.3.15`） | 高 | KSP 升到可用最新版并由 CI 实证与 Kotlin 2.4.20 的兼容；若不兼容，先排查 KSP 使用点是否可移除（见下），无法移除则批次 1 不得推进并回报 captain | 先回退全部下游批次，再回退批次 1 |
| API 34 门槛 + `minSdk 33` | 高 | 统一版本分支 + 宿主等价入口 + renderer 降级；API 33 真机验证 | 按依赖逆序回退对应批次 |
| `lint warningsAsErrors` | 中 | 批次 1/8 CI 验证；不得用 suppress 掩盖门槛问题 | 按依赖逆序回退对应批次 |
| 材质/模糊回归 | 高 | 正文源/窗口源分层；真机截图对比 | 按依赖逆序回退骨架批次（先批次 9） |
| 主题 / Monet 行为变化 | 高 | ② 已定（M3 根主题保留 Monet）；真机深浅色与动态色回归 | 先回退依赖批次 2 的下游（3–8），再回退批次 2 |
| 导航行为回归 | 高 | ③ 已定（AndroidX Navigation 3）；路由与 `pendingNav` 不变量回归 | 先回退批次 9，再回退批次 8 |
| 图标视觉差异 | 中 | 设计确认；Lucide 名称逐一核对 | 先回退批次 4，再回退批次 3 |
| 缺失组件交互差异 | 中 | ④ 已定（COUI-Kit + Material3/AndroidX 重建）；逐项真机验证 | 按依赖逆序回退批次 5–7（先下游后上游） |
| 过渡期双主题/双骨架复杂度 | 中 | 仅在批次 2–8 存在，批次 9 清理 | 按依赖逆序回退对应批次 |
| 与换核变更同发布的共享文件冲突 | 中 | 同一发布内按编排顺序串行处理共享文件；两变更分别触发 CI 并分别回传证据 | 各自按依赖逆序回退 |

KSP 使用点与影响（2026-12-15 实测）：`app/build.gradle.kts:5`（应用 `com.google.devtools.ksp` 插件）、`:24-28`（`ksp { room.incremental / room.schemaLocation / room.generateKotlin }`）、`:96`（`ksp("androidx.room:room-compiler:2.8.5")`）、根 `build.gradle.kts:11`（插件版本 `2.3.15`）、`gradle.properties:30-31`（`ksp.incremental=false`）。影响：KSP 承担 Room 注解处理，`app/src/main/java/io/nekohasekai/sagernet/database/` 共 21 个 `.kt` 文件，其中 8 个使用 `@Entity` / `@Dao` / `@Database`、11 个 `import androidx.room`（t28 集成复算）；移除 KSP 需改用 kapt 或放弃 Room，超出本变更范围，**实际不可移除**。

回退总原则：按批 `git revert`，且按批次依赖逆序（先下游后上游；依赖关系 1→2；2→3、4、5、6、7、8；3→4；5→6；7→8；8→9）；suqi8 依赖保留到批次 9；设置键、备份格式、路由集合在整个迁移中不变。

## 13. ①–④ 落定口径（captain 默认口径，用户可推翻）

| 项 | 落定口径 | 依据 | 影响 | 验证 |
| --- | --- | --- | --- | --- |
| ① 工具链 Kotlin / Compose | Kotlin 插件升到 2.4.20；KSP 升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 CI 实证与 Kotlin 2.4.20 的兼容；调整/移除会覆盖传递版本的 Compose BOM 声明，使库要求的 Compose 1.13.0 / material3 1.5.0 生效；与 `compileSdk 37.1` 同批 | 库 POM 依赖 `kotlin-stdlib 2.4.20` 与 Compose 1.13.0；低版本编译器消费 2.4 元数据预期报错，platform BOM 会把库需要的版本压回 1.10.4 | 改动面含 KSP、编译器插件与 BOM；批次 1 一次性对齐；KSP 不兼容时的处置见 §12 | 批次 1 的 CI 依赖解析与编译结果 |
| ② 主题路径 | 引入 `coui-material3`，新增 `MaterialTheme` 根；`SagerNet.onCreate()` 仅主进程调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；提供 `LocalCouiDarkTheme`；保留 Monet 动态色；外观设置键不变 | 保留现有行为（Monet 动态色与独立夜间模式是现有功能）；原生主题不读壁纸动态色，会使现有开关失效 | 新增 M3 根与 `material3 1.5.0`；`CouiMaterial3Style()` 默认基于宿主 `primary` 生成 HCT 强调色 | 真机深浅色 / 动态色 / 模糊开关 / 备份恢复后主题 |
| ③ 导航栈 | 迁 AndroidX Navigation 3（`navigation3-ui 1.2.1` + `PredictiveBackNavDisplay` / `CouiBackPreset`），彻底移除 suqi8 `coui-nav`；`Route` 路由集合与 `pendingNav` 语义不变 | COUI-Kit 只提供 navigation3 转场预设；Navigation 3 已是核心库 API 依赖；彻底移除 suqi8 符合「彻底换掉 suqi8」 | 需重写 `MainActivity` 导航装配与全部 `nav.push(...)` 调用点 | 真机页面跳转、返回手势、首启/导入跳转 |
| ④ 缺失组件重建 | 用 COUI-Kit 基础组件 + Material 3 / AndroidX 重建（`coui/kit/` 封装），不保留任何 suqi8 artifact；替代保持现有用户可见行为与文案 | 保留现有行为；不引入新功能；suqi8 依赖保留到清理批次再移除 | 工作量集中在 `SettingRowWidgets.kt` 与 `CouiPage.kt`；任何行为差异须实施前回报并经用户确认 | 逐组件真机验证与设计确认 |

以上四项为 captain 默认口径（用户未答复），用户可随时推翻；推翻某项时只回退/调整对应批次的步骤，不重排已完成批次。

## 14. 证据索引

- t8：`docs/design/coui-kit-migration-audit.md`（§1 调用面、§2 119 符号映射、§3 图标、§4 封装层、§5 工具链、§6 风险、附录 A/B 全量清单）。
- t9：`docs/design/coui-kit-evidence.md`（§1 版本与发布、§2 工具链与 POM、§3 Throne 差距、§4 组件与 API 门槛、§5 M3 与主题、§6 图标与 Lucide、§7 待验证项、§8 取证索引）。
- 本仓库：`app/build.gradle.kts:101-117`；`buildSrc/src/main/kotlin/Helpers.kt:49-72`；`buildSrc/build.gradle.kts:10-11`；`build.gradle.kts:10-14`；`app/src/main/java/io/nekohasekai/sagernet/SagerNet.kt:45,55-56,58,63-79,90-92`；`app/src/main/java/io/nekohasekai/sagernet/coui/{MainActivity.kt:22-26,118-150,628-645, CouiAppearance.kt:19-93, CouiBlur.kt, CouiPage.kt, MainShell.kt, CouiDialogs.kt, CouiButtons.kt, SettingRowWidgets.kt, Route.kt:3}`；`app/src/main/java/io/nekohasekai/sagernet/database/{DataStore.kt:79-82, SettingsRegistry.kt:444-456}`；`.github/workflows/{preview.yml, release.yml, aar.yml}`；`.github/actions/android-build/action.yml`。
- 上游（t9 §8）：COUI-Kit main `9356b7483601e8d20795a1a06da1c11a7e709e7e`、tag `v17.0.1`（`1b5b6d8a527b56f1f3928f7c78db0d60d36622df`）；Maven Central `io/github/itoseo/{coui,coui-material3,coui-icons}`；Lucide LICENSE 与 compose-icons README。
- 本稿未做：任何 Android/Go 编译、任何 `app/` 或构建文件修改、任何上游二进制下载或运行。

## 15. 交付状态与验证清单（t28 集成）

- **状态**：已通过核验（t17，`docs/design/coui-kit-verification-report.md`）与评审（t22 needs_revision → t26 修复 T22-F1–F5 → t27 复评 pass）；按用户口径①「先出方案，评审通过后再实施」，**尚未改动任何 `app/` 代码与构建文件**，未 commit/push。
- **文档集与交叉链接**：`docs/design/coui-kit-migration-audit.md`（t8）→ `docs/design/coui-kit-evidence.md`（t9）→ 本稿（t10 起）→ `docs/design/coui-kit-verification-report.md`（t17）；OpenSpec 变更 `openspec/changes/coui-kit-migration/`：`.openspec.yaml`、`proposal.md`、`design.md`、`tasks.md`（9 个批次、85 个步骤）与 `specs/{ui-toolkit,repository-governance,settings-storage}/spec.md`（11 条 requirement，均有 WHEN/THEN）。
- **已定口径**
  - 用户三项决定（2026-12-15）：① 先方案后实施；② 通用图标优先 Lucide、缺的用 `coui-icons` 补；③ 允许 `compileSdk` 37 → 37.1。
  - captain 默认口径（用户可随时推翻，见 §13）：① 工具链——Kotlin 插件升到 2.4.20、KSP 升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 CI 实证兼容、Compose 一并升到库基线，与 `compileSdk 37.1` 同批；② 主题——引入 `coui-material3`、M3 根主题、保留 Monet 动态色、`SagerNet.onCreate()` 主进程调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`、提供 `LocalCouiDarkTheme`；③ 导航——迁 AndroidX Navigation 3，彻底移除 suqi8 `coui-nav`；④ 缺口组件——用 COUI-Kit 基础组件 + Material3/AndroidX 在 `coui/kit/` 重建，不保留任何 suqi8 artifact。
  - 图标：现有 18 个 `COUIIcons` 符号全部走 Lucide（`Delete` 取 `trash`，备选 `delete`），`coui-icons` 仅补 Lucide 没有的底栏状态与 ColorOS 特有图形；全仓不得引入 `androidx.compose.material.icons`。
- **交付清单**：上列 4 份 `docs/design/coui-kit-*.md` + `openspec/changes/coui-kit-migration/`（含 3 个 delta spec）+ 本节。
- **必须由 CI / 真机完成的验证清单（本地禁止任何 Gradle/Go 编译）**

| 步骤 | workflow / job | 预期 | 需回传证据 |
|---|---|---|---|
| tasks 1.8 | `preview.yml` / `preview`（构建任务 `app:assembleOssRelease`，同一发布内不因产品风味维度变化；`.debug` 包名） | 依赖解析成功、APK 产出；若因 Kotlin/Compose 版本失败，按 ① 落定后只修本批 | workflow 链接与日志、`coui` / `coui-icons` / `icons-lucide-cmp` 及传递依赖解析版本、APK 列表、`apksigner`/`zipalign` |
| tasks 1.9 / 1.10 | 真机、`aar.yml` / `build-aar` | 均不适用（1.9 只改工具链与依赖声明；1.10 核心未改动） | — |
| tasks 2.8 / 2.9 | `preview.yml` / `preview`；真机（API 33 与 API 34+ 各一） | 构建通过；冷启动初始化无崩溃、深浅色/跟随系统/省电模式即时生效、Monet 动态色与材质模糊开关生效、备份恢复与旋转/进程重建后主题保持 | workflow 链接与日志、APK 列表；截图、logcat、变更前后设置值 |
| tasks 3.8 / 3.9 / 3.10 | `preview.yml` / `preview`；真机；设计确认 | 图标显示、`arrow-left` 的 RTL 镜像、深浅色与动态色 tint；与迁移前同页截图对比；视觉等价性经设计确认（未确认不得进入批次 4） | workflow 链接与日志、APK 列表；截图；设计确认记录与对比截图 |
| tasks 4.9 / 4.10 | `preview.yml` / `preview`；真机 | 协议编辑器、JSON 编辑器、日志页、诊断页等文本/输入/进度场景 | workflow 链接与日志、APK 列表；截图与 logcat |
| tasks 5.8 / 5.9 | `preview.yml` / `preview`；真机 | 12 个设置子页读/写路径、开关即时生效、重启后保持、备份恢复一致 | workflow 链接与日志、APK 列表；截图、设置值对比 |
| tasks 6.8 / 6.9 | `preview.yml` / `preview`；真机 | 菜单列表对话框、输入对话框、确认/取消、首启知情同意、API 33 无材质降级 | workflow 链接与日志、APK 列表；截图与 logcat |
| tasks 7.8 / 7.9 | `preview.yml` / `preview`；真机 | 逐组件：Snackbar、PullToRefresh、滚动条、标签、跑马灯、提示条、列表详情、搜索历史、空态/完成态、滑动操作、展开分组、圆形图标按钮 | workflow 链接与日志、APK 列表；截图与 logcat |
| tasks 8.9 / 8.10 | `preview.yml` / `preview`（默认 arm64；另以 `THRONE_VERIFY_ABI=x86_64` 跑一次）；真机（API 33、API 34+、x86_64 模拟器） | 主链路导航、返回手势与预测返回、顶栏/底栏材质、弹窗材质、API 33 降级入口 | workflow 链接与日志、两次 APK 列表、`apksigner`/`zipalign`；截图、录屏、logcat |
| tasks 9.7 / 9.8 / 9.9 | `preview.yml` / `preview`（含 `THRONE_VERIFY_ABI=x86_64`）与 `release.yml` / `release`（`publish=false`，仅产出 artifact）；真机全量回归 | 主链路、全部 coui 页面、设置写路径、订阅/导入/备份/恢复/自动清除 Unavailable、深浅色/动态色/模糊、图标、返回手势；归档前 delta 已合入主规范 | workflow 链接与日志、APK 列表、`SHA256SUMS`、`apksigner`/`zipalign`；截图、logcat、回归清单 |

- **遗留与注意**
  - t17 报告 §6 的 G1–G9 均已在后续轮次处理（43/47→40/47、10→9 批次、x86_64 `verify_abi` 依赖声明、18 个符号点名、图标全走 Lucide、i18n 门禁改为「不新增缺失」、设计确认步骤、编号空格、audit 行数口径标注）。
  - t27 的非阻塞更正已落：`database` 包为 21 个 `.kt`（8 个使用 `@Entity`/`@Dao`/`@Database`、11 个 `import androidx.room`），结论（KSP 承担 Room 注解处理、实际不可移除）不变。
  - x86_64 验证构建依赖 `preview.yml` 的 `verify_abi` 输入：同一发布内由换核变更 `michongs-core-migration` 批次 1 提供，按发布编排顺序满足；本变更不重复引入。
  - CI 构建任务名为 `app:assembleOssRelease`（`preview.yml:50`）；同一发布内换核变更不再引入产品风味维度，任务名不因此变化，仍以 workflow 当时定义为准。
  - 与换核变更同一发布：批次不合并；共享文件（`Helpers.kt`、`app/build.gradle.kts`、`preview.yml` 与 `android-build`、`values*/strings.xml`、`README.md`）按发布编排顺序串行处理，冲突时以先落地方为准、rebase 后重做并重跑 CI。

（完）
