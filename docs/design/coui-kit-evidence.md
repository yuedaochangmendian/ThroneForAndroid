# COUI-Kit 与 Lucide 接入取证（t9）

- 任务：t9（coui-kit-analyst）｜查阅日期：2026-12-15｜仓库：ThroneForAndroid（分支 coui-ui）
- 目标：把 ItosEO/COUI-Kit 与 Lucide 的**上游接入事实**查实，供换核方案与 OpenSpec 变更引用。Throne 侧调用面盘点见 t8 的 `docs/design/coui-kit-migration-audit.md`，本文件只补上游事实、API 门槛、M3 适配与图标/Lucide 证据。
- 方法：`git clone --depth 1` 取 COUI-Kit main（HEAD `9356b7483601e8d20795a1a06da1c11a7e709e7e`，2026-12-15 13:40:54 +0800）与 tag `v17.0.1`；Maven Central `maven-metadata.xml`/POM、Google Maven BOM POM、`raw.githubusercontent.com` 直读 LICENSE/README。`gh api` 在本机被 GitHub 匿名限流、且 `gh` 自身会挂住，故改用 clone + curl。
- 标记约定：【证实】= 本次直读源码/POM/文档；【无法核实】= 需 CI/真机或上游未声明。

## 0. 摘要

1. 【证实】Maven Central 上 `io.github.itoseo:coui` / `coui-material3` / `coui-icons` **最新同版本 = 17.0.1**（2026-12-12 15:37 UTC 发布，三者 lastUpdated 一致）。
2. 【证实】库基线：`minSdk 31`、`aarMetadata.minCompileSdk 37.1`、`minAgpVersion 9.1.0`、Java 17 字节码、许可证 **MPL-2.0**。
3. 【证实】Throne 现状与库要求有 3 处硬差距：`compileSdk 37 < 37.1`、`Kotlin 2.3.20 < 库 kotlin-stdlib 2.4.20`、`Compose BOM 2026.02.01 → 1.10.4 < 库 1.13.0`。
4. 【证实】Throne `minSdk 33`，因此**所有 API 34+ 组件**（底栏、Fab、FloatingToolbar、顶栏按钮、顶栏搜索、ChipTab、MessageInputBar、带 backdrop 的 Button/SegmentedControl）在 API 33 设备上必须宿主自备替代或运行时分支。
5. 【证实】COUI-Kit **没有导航栈**（无 NavDisplay / rememberNavController / NavKey）、**没有 preference 包**、没有 Snackbar / PullToRefresh / Card / Surface 等；Throne 的 suqi8 `nav.core` 与 `preference.*` 无上游对应。
6. 【证实】M3 适配必须 `Application.onCreate()` 调一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`，不可重复；Throne 有独立深浅开关（`DataStore.nightTheme`），必须在主题边界提供 `LocalCouiDarkTheme`。
7. 【证实】Throne 当前 **0 处 `androidx.compose.material3` import、0 处 `MaterialTheme`**；而 COUI 原生主题**不读壁纸动态色**，所以现有 Monet 动态色要么走 M3 路径（需新增 MaterialTheme 根），要么丢失。
8. 【证实】图标策略：核心 `coui` 提供 `com.itos.coui.icon.Icon`（ImageVector/Painter/ImageBitmap，API 31+）；`CouiIcons` 在可选 `coui-icons`；官方文档两处写明**「其他通用图标建议优先考虑 Lucide Icons」**。
9. 【证实】Lucide 的 Android/Compose 接入：`com.composables:icons-lucide-cmp:2.2.1`（ImageVector，`Lucide.Icon`）或 `com.composables:icons-lucide-android:2.2.1`（`R.drawable`），MIT；上游 Lucide 本体 ISC。

## 1. 版本与发布事实

| 事实 | 结论 | 证据 |
| --- | --- | --- |
| Maven Central 最新版本 | `17.0.1`（`coui`/`coui-material3`/`coui-icons` 一致，lastUpdated 20261212） | https://repo1.maven.org/maven2/io/github/itoseo/coui/maven-metadata.xml（另两个 artifact 同目录） |
| 版本号规则 | 17.0.0 起前两位跟随 ColorOS 基线，第三位为正式版序号；`-alphaN` 仅发 JitPack；三件套同版本同步 | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/getting-started.md；https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/CHANGELOG.md |
| 发布 tag | `v17.0.1`（annotated tag `2cd0926b` → commit `1b5b6d8a527b56f1f3928f7c78db0d60d36622df`）；另有 `v17.0.0`、`v17.0.1-alpha1` | `git ls-remote --tags` |
| main HEAD | `9356b7483601e8d20795a1a06da1c11a7e709e7e`（2026-12-15 13:40:54 +0800，晚于 17.0.1 发布） | 本次 clone |
| 许可证 | Mozilla Public License 2.0（POM `licenses` + 仓库 LICENSE） | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/LICENSE；https://repo1.maven.org/maven2/io/github/itoseo/coui/17.0.1/coui-17.0.1.pom |
| 坐标 | `io.github.itoseo:coui`（核心）；可选 `io.github.itoseo:coui-material3`、`io.github.itoseo:coui-icons`；JitPack 坐标 `com.github.itoseo.coui-kit:*` | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/getting-started.md |

## 2. 工具链与依赖（POM 与 tag 源码实测）

| 项 | 库要求 | 证据 |
| --- | --- | --- |
| minSdk | `31` | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts（`minSdk = 31`） |
| minCompileSdk | `37.1`（`aarMetadata.minCompileSdk = release(37){minorApiLevel=1}`） | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts；https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/compatibility.md |
| 库自身 compileSdk | `37.2`（`release(37){minorApiLevel=2}`） | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts |
| minAgpVersion | `9.1.0` | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts |
| Java 字节码 | 17（`sourceCompatibility/targetCompatibility = VERSION_17`） | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts |
| 库开发基线 | AGP `9.4.1`、Kotlin `2.4.20`、Compose `1.13.0`、material3 `1.5.0` | https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/gradle/libs.versions.toml |
| `coui` 传递依赖 | compile：`androidx.compose.ui:ui:1.13.0`、`animation:1.13.0`、`foundation:1.13.0`、`androidx.navigation3:navigation3-ui:1.2.1`、`kotlin-stdlib:2.4.20`；runtime：`lifecycle-runtime-compose:2.10.0`、`compose.runtime:1.13.0`、**`androidx.dynamicanimation:dynamicanimation:1.1.0`**、`core-ktx:1.19.1` | https://repo1.maven.org/maven2/io/github/itoseo/coui/17.0.1/coui-17.0.1.pom |
| `coui-material3` 依赖 | `io.github.itoseo:coui:17.0.1`、`androidx.compose.material3:material3:1.5.0`、`kotlin-stdlib:2.4.20`、`com.materialkolor:material-color-utilities:5.0.1` | https://repo1.maven.org/maven2/io/github/itoseo/coui-material3/17.0.1/coui-material3-17.0.1.pom |
| `coui-icons` 依赖 | `androidx.compose.ui:ui:1.13.0`、`androidx.compose.runtime:runtime:1.13.0`、`kotlin-stdlib:2.4.20`、`io.github.itoseo:coui:17.0.1`(runtime) | https://repo1.maven.org/maven2/io/github/itoseo/coui-icons/17.0.1/coui-icons-17.0.1.pom |
| DynamicAnimation 对齐 | 库请求 `1.1.0`，由 Gradle 按宿主依赖图解析；不可用 `overrideLibrary` 绕过 minSdk | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/compatibility.md |

## 3. Throne 现状与差距

| 项 | Throne 现状（证据） | 库要求 | 判定 |
| --- | --- | --- | --- |
| compileSdk | `37`（buildSrc/src/main/kotlin/Helpers.kt:51），buildToolsVersion `37.0.0`（:50） | `minCompileSdk 37.1` | **不满足**，须抬到 37.1（buildSrc 单点） |
| minSdk / targetSdk | `33` / `37`（Helpers.kt:53-54） | `minSdk 31` | 满足；但 33 低于多数浮动组件的 34 门槛 |
| AGP | `9.4.0`（buildSrc/build.gradle.kts:10） | `>= 9.1.0` | 满足 |
| Kotlin | `2.3.20`（buildSrc/build.gradle.kts:11；root build.gradle.kts:12-13），KSP `2.3.15` | POM 依赖 `kotlin-stdlib:2.4.20` | **有风险**：低版本编译器消费 2.4 元数据通常报「compiled with an incompatible version of Kotlin」，需 CI 验证 |
| Compose | `platform(androidx.compose:compose-bom:2026.02.01)`（app/build.gradle.kts:102）→ 实测 BOM 解析为 `ui/animation/foundation/runtime 1.10.4`、`material3 1.4.0`（https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2026.02.01/compose-bom-2026.02.01.pom） | POM 要求 `1.13.0` / `material3 1.5.0` | **有风险**：platform BOM 会覆盖传递依赖版本，可能把库需要的 1.13.0 压回 1.10.4 |
| material3 使用 | 依赖已声明（app/build.gradle.kts:106），但全仓 **0 处 `androidx.compose.material3.*` import、0 处 `MaterialTheme`** | M3 适配路径依赖宿主 `MaterialTheme` | 走 M3 路径需新增 MaterialTheme 根 |
| Java | `VERSION_21`（Helpers.kt:62-63） | 库字节码 17 | 满足 |
| lint | `warningsAsErrors = true`（Helpers.kt:69） | 大量 `@RequiresApi(34)` 入口 | 补齐版本分支前 lint 可能直接失败 |
| 包名 | suqi8 `io.github.suqi8.coui.kmp.*`（app/build.gradle.kts:112-117，2.1.0） | COUI-Kit `com.itos.coui.*` | 命名空间不冲突；但 `Icon/Text/Button/Slider/Switch/Scaffold/TextField` 同名，需 import 别名（文档建议 `import com.itos.coui.icon.Icon as CouiIcon`） |

## 4. 组件类别 → COUI-Kit 入口与 API 门槛

API 门槛来源：各组件文档首段 + 源码 `@RequiresApi`（https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui/src/main/java/com/itos/coui，共 159 个 .kt）。括号内为 suqi8 侧现状。

| 类别 | COUI-Kit 入口（包 `com.itos.coui.*`） | API 门槛 | suqi8 现状 / 备注 |
| --- | --- | --- | --- |
| 顶栏 | `topappbar.TopAppBar`、`LargeTopAppBar`、`CollapsingTopAppBar`、`TopAppBarSurface`（API 31+，33+ 渐进模糊）；`TopAppBarButton`、`TopAppBarButtonGroup`、`TopAppBarSearch`、`TopAppBarSearchButton`、`TopAppBarSearchAction`（**34+**） | 31 / 33 / 34 | suqi8 `TopAppBar`、`SmallTopAppBar`、`TopAppBarDefaults`、`TopAppBarSearchState`、`TopAppBarSearchBar`；**SmallTopAppBar 无对应**，需用 `TopAppBar` 自定义 |
| 底栏 | `navigation.NavigationBar`（`items: List<CouiNavigationItem>`、`selectedIndex`、`leftAction`/`rightAction`，需 backdrop 或 COUI Scaffold 栏位） | **34+**（`@RequiresApi(34)`） | suqi8 `FloatingNavigationBar` / `FloatingNavigationBarItem`；API 33 设备须宿主提供普通底栏替代 |
| Fab | `floatingactionbutton.Fab` + `CouiFabDefaults` / `CouiFabColor` | **34+** | suqi8 `FloatingActionButton`、`FabPosition` |
| 浮动工具栏 | `floatingtoolbar.FloatingToolbar`（`FloatingToolbarActions.kt:86-88`）+ `CouiFloatingToolbarDefaults` | **34+** | suqi8 未使用；需不包含自身的 `CouiBackdrop` 源 |
| 常驻搜索 | `search.SearchBar` + `CouiSearchBarState` / `CouiSearchBarDefaults` | 31+（34+ 浮动材质；33 仅聚光；31–32 普通填色） | suqi8 `SearchHistory` **无对应** |
| 输入栏 | `messageinput.MessageInputBar` / `MessageInputBarSurface` | **34+**（且需不透明 SDR 正文源） | suqi8 未使用 |
| Dialog | `dialog.Dialog`、`InputDialog`、`LoadingDialog`、`SingleChoiceDialog`、`CouiDialogDefaults` | 31+；材质需 **33+** 且有窗口源（`ProvideCouiMenuBackdrop`），否则显式传非空 `material` 抛异常 | suqi8 `OverlayDialog` / `OverlayListDialog` / `OverlayInputDialog` / `OverlaySecurityDialog` / `DialogDefaults` / `DialogButtonBar` / `DialogButtonBarAction` / `ListDialogItem`；**OverlaySecurityDialog 无对应** |
| BottomSheet | `sheet.BottomSheet` + `CouiSheetDefaults` / `SheetToolbar` | 基础 31+；面板材质 33+；顶部按钮浮动材质 34+ | suqi8 未使用 |
| Menu | `menu.Menu`（两个 `<T>` 重载）+ `CouiMenuAnchor` / `CouiMenuStyle` / `CouiMenuBackdrop` | 31+（33 以下为普通 Gaussian，不等价 Fast Kawase）；Fast Kawase + 轮廓光需 **33+** | suqi8 未使用（列表走 OverlayListDialog） |
| Group / Item / Divider / Footer | `layout.Group`、`Item`、`Divider`、`Footer`（`CouiPageComponents.kt:76/100/113/125`）+ `CouiPageDefaults` | 31+ | suqi8 `CardListGroup`、`Card`、`PreferenceCategory`、`expandableGroup`；**preference 包整体无对应**，须在 Group/Item 上重建 |
| Button | `button.Button`（主入口带 `contentPadding` + 尾随 `RowScope` 槽；`Button(text=…)` 已弃用）+ `CouiButtonDefaults` | 31+（33+ 轮廓光/跟手光）；传 `backdrop` 需 **34+**，低版本抛 `IllegalStateException` | suqi8 `TextButton`、`IconButton`；**IconButton 无独立入口**（Button + Icon） |
| TextField | `textfield.TextField`、`UnderlinedTextField`、`TextFieldSelector` + `CouiTextFieldDefaults` | 31+ | suqi8 `TextField`、`InputPreference` |
| Switch | `switch.Switch` + `CouiSwitchDefaults` | 31+ | suqi8 `SwitchPreference` / `StatusSwitchingPreference` / `SwitchWithDividerPreference`（须改写为 Item + Switch） |
| Checkbox / RadioButton | `checkbox.Checkbox`、`radiobutton.RadioButton` + 各自 `Defaults` | 31+ | suqi8 `CheckboxPreference` / `RadioButtonPreference` |
| Slider | `slider.Slider` + `CouiSliderDefaults` | 31+ | suqi8 `SlideSelectPreference` |
| ProgressBar | `progressbar.ProgressBar` + `CouiProgressBarDefaults`（`ConicGlowProgressBar` 已弃用） | **33+**（`@RequiresApi(TIRAMISU)`） | suqi8 `LinearProgressIndicator`、`LoadInstallProgressPreference` |
| ChipTabRow | `chip.ChipTabRow`、`ChipTab`、`ChipTabButton` + `CouiChipTabDefaults` | **34+** | suqi8 `ChipTabRow`；suqi8 `Chip` **无对应** |
| SegmentedControl | `segmentbutton.SegmentedControl` + `CouiSegmentedControlDefaults` | 31+ 填色；传 `backdrop` 需 **34+**（低版本抛 `IllegalStateException`） | suqi8 未使用 |
| 选择器 | `picker.WheelPicker`、`CalendarPicker` + `CouiPickerDefaults` | 31+ | suqi8 未使用 |
| Icon / Text | `icon.Icon`（3 重载：imageVector / painter / bitmap，`modifier` 为首位参数，必须具名参数）；`text.Text` + `CouiTextKind` | 31+ | suqi8 `Icon`、`Text`、`COUIIcons` |
| 页面容器 | `layout.Scaffold`（自动录制正文视口作为顶/底栏与 FAB 的背景源） | 31+ | suqi8 `Scaffold`；第三方容器须手动 `.couiBackdrop(backdrop)` |
| 主题 | `theme.CouiTheme` / `Coui` / `CouiPresets` / `LocalCouiDarkTheme` / `LocalCouiContentColor` / `LocalCouiTextStyle` | 31+ | suqi8 `COUITheme`、`ThemeController`、`ColorSchemeMode` |
| 背景/模糊 | `backdrop.CouiBackdrop`、`ProvideCouiBackdrop`；`effect.*`（CouiGradientBlur、CouiMaterial、CouiFloatingSurfaces、CouiGlassPanel、CouiShadow…）；菜单窗口源 `ProvideCouiMenuBackdrop` | 采样 31+；RuntimeShader 渐进模糊/轮廓光/融球 33+；浮动表面/玻璃面板 34+ | suqi8 `blur.*` 与 `effect.*`（`LocalMaterialBackdrop` / `MaterialBlurProvider` / `MaterialBackdropSpec` / `MaterialBlurSpec` / `LocalPopupMaterialBlur` 等 **provider 注入模型**）→ COUI 改为**显式 backdrop 参数 + 正文源/窗口源分流**，须重写桥接层 |
| 滚动/回弹 | `scroll.CouiOverscrollEffect`、`CouiScrollFlingBehavior` | 31+ | suqi8 `overScrollVertical`、`scrollEndHaptic`、`rememberCOUIFlingBehavior` |

### 4.1 上游确认「无对应」的 suqi8 能力（扫描 `coui` 源码树 159 个 .kt 未命中）

- 导航栈：`nav.core.NavDisplay`、`rememberNavController`、`NavController`、`NavKey`（Throne 用在 `coui/MainActivity.kt:23-24,143,636`、`coui/Route.kt:3`）。COUI-Kit 只有 `navigation3.PredictiveBackNavDisplay` + `CouiBackPreset`（**为现有返回栈提供转场预设**），没有控制器与栈。
- preference 包：15 个符号（`PreferenceCategory`、`ArrowPreference`、`SwitchPreference`、`InputPreference`、`ButtonPreference`、`ListPreferenceEntry`、`MultiSelectListPreference`、`CheckboxPreference`、`RadioButtonPreference`、`SlideSelectPreference`、`StatusSwitchingPreference`、`SwitchWithDividerPreference`、`AppInfoPreference`、`ActivityDialogPreference`、`LoadInstallProgressPreference`）。
- 其它：`SnackbarHost`/`SnackbarHostState`、`PullToRefresh`、`EmptyState`/`CompleteState`/`CompleteStateType`/`InstallLoadState`、`MarqueeText`、`TagView`、`Card`、`Surface`、`VerticalScrollBar`/`rememberScrollBarAdapter`/`ExperimentalScrollBarApi`、`ListDetailLayout`、`TopTips`、`SearchHistory`、`SwipeAction`/`SwipeActionItem`/`rememberSwipeActionItemState`（COUI 仅 `swipereveal.CouiSwipeRevealDefaults` 预设）、`BasicComponent`、`Chip`、`SmallTopAppBar`、通用 `IconButton`。

## 5. M3 适配与主题

| 事实 | 结论 | 证据 |
| --- | --- | --- |
| 初始化入口 | `Coui.initialize(defaultStyle = CouiMaterial3Style())` 必须在 `Application.onCreate()` 调一次（创建 Compose UI 前），`check(!initialized)` **不可重复调用** | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/README.md（接入 Material 3）；https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui/src/main/java/com/itos/coui/theme/Coui.kt（`object Coui`、`fun initialize(defaultStyle: CouiStyle)`） |
| Throne 接入点 | `io.nekohasekai.sagernet.SagerNet`（`SagerNet.kt:45` 类声明、`:58` `onCreate`；`AndroidManifest.xml` `android:name="io.nekohasekai.sagernet.SagerNet"`） | 本仓库源码 |
| 独立深浅开关 | 需在宿主主题 Provider 的 `@Composable` 作用域边界 `CompositionLocalProvider(LocalCouiDarkTheme provides darkTheme)`；`LocalCouiDarkTheme = staticCompositionLocalOf<Boolean?> { null }`，未提供时回退 `isSystemInDarkTheme()` | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/README.md；https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui/src/main/java/com/itos/coui/theme/CouiTheme.kt（L73/L80/L121） |
| Throne 是否需要 | **需要**。Throne 有独立夜间模式（`SagerNet.kt:92 Theme.applyNightTheme()`、`DataStore.nightTheme`、`NIGHT_AUTO_BATTERY`；`coui/CouiAppearance.kt:19-31,68-75`） | 本仓库源码 |
| HCT 强调色 | `CouiMaterial3Style()` 默认基于宿主 `primary` 生成 HCT 强调色；`CouiMaterial3Style(useHctColors = false)` 关闭 | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/appearance.md（L27-37）；`coui-material3/.../CouiMaterial3Style.kt:27` |
| 原生主题与动态色 | 原生主题采用中性表面 + `Theme.COUI` 蓝色强调色，**不读取壁纸动态色** | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/appearance.md（L24） |
| 外观解析优先级 | 组件 `dark` 与 `CouiTheme.isDark` 不一致时回退对应模式原生预设；局部 `CouiTheme` 可为子树建立原生/自定义外观 | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/appearance.md（L39-62） |

**对 Throne 的直接影响**：Throne 现在的 Monet 动态色来自 suqi8 `ColorSchemeMode.Monet*`（`CouiAppearance.kt:68-75`），走 COUI 原生主题会丢；走 M3 路径则必须先引入 `MaterialTheme` 根（当前 0 处使用）。

## 6. 图标策略与 Lucide 接入

### 6.1 COUI-Kit 图标策略【证实】

- 核心 `coui` 提供 `com.itos.coui.icon.Icon`：绘制 `ImageVector` / `Painter` / `ImageBitmap`，API 31+；三个重载均以 `modifier` 为首位参数，**必须用具名参数** `imageVector=` / `painter=` / `bitmap=`（与 M3 `Icon(vector, desc)` 位置参数相反）。省略 `tint` 继承 `CouiTheme.contentColor`；`tint = Color.Unspecified` 保留原色；无固有尺寸时回退 `24.dp`；位图按原始像素测量，需配 `Modifier.size`。证据：https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/components/icons.md、https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui/src/main/java/com/itos/coui/icon/Icon.kt。
- `com.itos.coui.icons.CouiIcons` 在**可选模块** `coui-icons`（依赖 `coui` 读主题，核心不依赖图标模块）；`Filled` / `Outlined` / `Bitmap` 三组，本次读取 `CouiIcons.kt` 共约 121 处 `val` 声明（含 `Monochrome` 内部对象）；`Back`/`Next` 支持 RTL 镜像；矢量资源同时保留为 `@drawable/coui_*` 供传统 View 使用。证据：https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui-icons/src/main/java/com/itos/coui/icons/CouiIcons.kt。
- 选型建议原文：**「其他通用图标建议优先考虑 Lucide Icons」**（https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/components/icons.md L28；https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/README.md L45）。仅底栏导航状态、ColorOS 特有图形、组件操作图标（`CouiIcons.Filled.Add`、`CouiIcons.Outlined.Search`）推荐用 COUI 图标。

### 6.2 Lucide 在 Android/Compose 的接入方式【证实】

| 项 | 结论 | 证据 |
| --- | --- | --- |
| 上游许可 | **ISC**（Copyright (c) 2026 Lucide Icons and Contributors） | https://raw.githubusercontent.com/lucide-icons/lucide/main/LICENSE |
| Compose Multiplatform 变体 | `com.composables:icons-lucide-cmp:2.2.1`（Maven Central 唯一版本）；POM：`kotlin-stdlib 2.2.21`、`org.jetbrains.compose.foundation:foundation 1.9.3`；许可 MIT | https://repo1.maven.org/maven2/com/composables/icons-lucide-cmp/maven-metadata.xml 、…/2.2.1/icons-lucide-cmp-2.2.1.pom |
| Android 变体 | `com.composables:icons-lucide-android:2.2.1`（版本 0.0.1/1.0.0/1.1.0/2.2.1，latest 2.2.1，2025-12-18）；POM：`kotlin-stdlib 2.2.21`、`androidx.compose.foundation:foundation 1.9.3`；许可 MIT | https://repo1.maven.org/maven2/com/composables/icons-lucide-android/maven-metadata.xml 、…/2.2.1/icons-lucide-android-2.2.1.pom |
| 旧坐标（勿用） | `com.composables:icons-lucide:1.1.0`（2024-12-18，Kotlin 2.0.0 / foundation 1.6.11），README 已改推 2.2.1 的 `-cmp` / `-android` | https://repo1.maven.org/maven2/com/composables/icons-lucide/maven-metadata.xml |
| 用法 | Android 变体=VectorDrawable，经 `painterResource(R.drawable.lucide_*)`；CMP 变体=Compose `ImageVector`，作为对象扩展 `Lucide.Icon`（约 1.6k 图标） | https://raw.githubusercontent.com/composablehorizons/compose-icons/main/README.md（## Lucide、Basic Usage） |
| 与 COUI `Icon` 的配合 | 直接把 Lucide 图形喂给 `com.itos.coui.icon.Icon`：`Icon(imageVector = Lucide.Plus, contentDescription = …)`（CMP 变体）或 `Icon(painter = painterResource(R.drawable.lucide_plus), contentDescription = …)`（Android 变体）；省略 `tint` 即跟随 `CouiTheme.contentColor`，需原色时 `tint = Color.Unspecified` | https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/components/icons.md |

### 6.3 Throne 现有图标 → 候选映射（建议，未逐一核对视觉等价）

suqi8 侧现存 `COUIIcons`（本次扫描：14 个 import / 32 处出现；t8 §3.1 记为 18 符号/32 处）与 `icon.extended.*`（31 个 import：`Add`、`Ok`、`Edit`、`Back`、`Home`、`Settings`、`Delete`、`Pause`、`Play`、`Info`、`Notes`、`Refresh`、`Copy`、`Paste`、`More`、`ExpandLess`、`ExpandMore`、`GridView`）。COUI-Kit `CouiIcons` 已有 `Add`/`More`/`Back`/`Next`/`Close`/`Search`/`Popup` 等；其余建议走 Lucide：

| suqi8 | Lucide 候选 | suqi8 | Lucide 候选 |
| --- | --- | --- | --- |
| Add | `Plus`（或 `CouiIcons.Filled.Add`） | Ok | `Check` |
| Edit | `Pencil` | Back | `ArrowLeft` / `ChevronLeft`（或 `CouiIcons.Back`） |
| Home | `House` | Settings | `Settings` |
| Delete | `Trash`（备选 `Delete`） | Pause / Play | `Pause` / `Play` |
| Info | `Info` | Notes | `NotebookPen` |
| Refresh | `RefreshCw` | Copy / Paste | `Copy` / `ClipboardPaste` |
| More | `Ellipsis`（或 `CouiIcons.More`） | ExpandLess / ExpandMore | `ChevronUp` / `ChevronDown` |
| GridView | `LayoutGrid` | — | — |

captain 裁定（2026-12-15）：18 个符号全部走 Lucide，`coui-icons` 只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形；上表中的 `CouiIcons.*` 备选不再采用。`Delete` 的对应名以 `Trash` 为准（备选 `Delete`），实现时按 `icons-lucide-cmp` 的实际对象名核对。

## 7. 无法核实 / 待 CI·真机验证

1. 【无法核实】`compileSdk 37.1` 是否被 AGP 9.4.0 接受、对应 SDK 平台与 buildTools 37.1 是否可用（本机不编译）。
2. 【无法核实】Kotlin 2.3.20 是否能消费 `kotlin-stdlib 2.4.20` 元数据（预期报错，需 CI 实证）。
3. 【无法核实】`compose-bom:2026.02.01`（1.10.4）与库要求的 Compose 1.13.0 的最终解析结果及运行期行为（是否需换 BOM 或去 BOM）。
4. 【无法核实】`icons-lucide-cmp` 的 `org.jetbrains.compose.foundation:1.9.3` 与 androidx Compose 1.13.0 共存是否冲突。
5. 【无法核实】Lucide 图标与 COUI 图标的视觉一致性、以及 Throne 现有图标语义是否等价（需设计确认）。
6. 【无法核实】API 33 设备上各 34+ 组件的宿主替代方案（底栏/Fab/顶栏按钮/搜索/ChipTab）是否满足现有交互。
7. 【无法核实】`navigation3-ui 1.2.1` 与 Throne 现有 suqi8 `nav.core` 的共存或迁移路径。

## 8. 取证索引

- COUI-Kit main HEAD `9356b7483601e8d20795a1a06da1c11a7e709e7e`：
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/getting-started.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/compatibility.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/guide/appearance.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/components/icons.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/docs/components/README.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/README.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/CHANGELOG.md
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui/src/main/java/com/itos/coui（159 个 .kt；关键：layout/CouiPageComponents.kt、topappbar/*、navigation/NavigationBar.kt、floatingactionbutton/Fab.kt、floatingtoolbar/FloatingToolbarActions.kt、search/SearchBar.kt、messageinput/MessageInputBar.kt、dialog/*、sheet/BottomSheet.kt、menu/Menu.kt、chip/*、segmentbutton/SegmentedControl.kt、progressbar/ProgressBar.kt、picker/*、icon/Icon.kt、theme/Coui.kt、theme/CouiTheme.kt）
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui-icons/src/main/java/com/itos/coui/icons/CouiIcons.kt
  - https://github.com/ItosEO/COUI-Kit/blob/9356b7483601e8d20795a1a06da1c11a7e709e7e/coui-material3/src/main/java/com/itos/coui/material3/CouiMaterial3Style.kt
- tag `v17.0.1`（commit `1b5b6d8a527b56f1f3928f7c78db0d60d36622df`）：https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/coui/build.gradle.kts、https://github.com/ItosEO/COUI-Kit/blob/v17.0.1/gradle/libs.versions.toml
- Maven Central：https://repo1.maven.org/maven2/io/github/itoseo/{coui,coui-material3,coui-icons}/maven-metadata.xml 及各 `17.0.1/*.pom`
- Google Maven：https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2026.02.01/compose-bom-2026.02.01.pom
- Lucide：https://raw.githubusercontent.com/lucide-icons/lucide/main/LICENSE ；https://raw.githubusercontent.com/composablehorizons/compose-icons/main/README.md ；https://repo1.maven.org/maven2/com/composables/{icons-lucide-cmp,icons-lucide-android}/maven-metadata.xml
- 本仓库：app/build.gradle.kts:102,106,112-117；buildSrc/src/main/kotlin/Helpers.kt:49-54,62-69；buildSrc/build.gradle.kts:10-11；build.gradle.kts:11-13；gradle/wrapper/gradle-wrapper.properties:2；app/src/main/java/io/nekohasekai/sagernet/SagerNet.kt:45,58,92；app/src/main/java/io/nekohasekai/sagernet/coui/{CouiAppearance.kt,MainActivity.kt,Route.kt}；app/src/main/AndroidManifest.xml
- 相关文档：docs/design/coui-kit-migration-audit.md（t8，Throne 侧调用面与映射全表）

## 附：相关文档（t28 集成）

- 上游（本文件的输入）：`docs/design/coui-kit-migration-audit.md`（t8，Throne 侧调用面与映射全表）
- 下游：`docs/design/coui-kit-decision.md`（t10 起）、`docs/design/coui-kit-verification-report.md`（t17）、`openspec/changes/coui-kit-migration/`
