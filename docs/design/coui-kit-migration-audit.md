# COUI-Kit 迁移审计：suqi8 COUI 调用面与图标使用

- 任务：t8（coui-auditor）｜日期：2026-12-15｜仓库：ThroneForAndroid（分支 coui-ui）
- 目标：盘点当前 `io.github.suqi8.coui.kmp`（2.1.0）调用面，为替换成 ItosEO/COUI-Kit（`io.github.itoseo:coui`，Maven Central 最新 17.0.1）提供精确改动面。
- 范围：只读审计 `app/src`；未改任何 `app/` 代码与构建文件，本文件是本次唯一写入。
- 方法：本仓库源码静态扫描（469 个 .kt/.java）+ COUI-Kit `main` 分支 `docs/components`、`docs/effects`、`docs/guide` 与 `coui/src/main/java/com/itos/coui` 源码树（159 个文件）+ GitHub code search 佐证缺口。

## 0. 结论摘要

1. **调用面规模**：`app/src` 内 suqi8 COUI import **338 行**、**119 个不同符号**、**583 处使用点**（不含 import 行）。全部落在 `io.github.suqi8.coui.kmp.*`，**没有非 kmp 的直接引用**。
2. **判定分布**：直映 6 符号 / 27 处使用；改写 56 符号 / 338 处；**缺口 57 符号 / 218 处**。
3. **图标现状**：只有两类来源——suqi8 `COUIIcons`（**18 个符号 / 32 处使用**）与 drawable/mipmap 位图（`coui` 包内仅 **1** 处 `R.drawable`，AboutPage 另用 mipmap 位图）。**全仓 0 处 `androidx.compose.material.icons` import、0 处 `Icons.*` 使用**。
4. **最大工作量**：COUI-Kit **没有 preference 包**——`preference.*` 15 个符号必须在 `Group`/`Item` + `Switch`/`Checkbox`/`Slider`/`TextField` + `Dialog`/`Menu` 上重建，`coui/SettingRowWidgets.kt`（45 处使用点）是集中改写点。
5. **第二大工作量**：模糊/材质桥接层 `coui/CouiBlur.kt` 依赖 suqi8 的 **provider 注入模型**（`LocalMaterialBackdrop` / `MaterialBackdropProvider` / `MaterialBlurProvider` / `LocalPopupMaterialBlur`）；COUI-Kit 改为**显式 backdrop 参数 + 正文源/窗口源分流**，无 provider 桥接。
6. **明确缺口**：PullToRefresh、VerticalScrollBar/rememberScrollBarAdapter、SnackbarHost、MarqueeText、TagView、TopTips、ListDetailLayout、SearchHistory、EmptyState/CompleteState/InstallLoadState、SwipeAction*、expandableGroup、通用 IconButton、SmallTopAppBar、OverlaySecurityDialog、ThemeController/ColorSchemeMode 等。
7. **工具链**：仓库 `compileSdk = 37`（buildSrc/src/main/kotlin/Helpers.kt:51），COUI-Kit 要求 `minCompileSdk 37.1`（docs/guide/compatibility.md）→ **必须改 buildSrc 单点**；`minSdk 33 ≥ 31` ✅、`AGP 9.4.0 ≥ 9.1.0` ✅、Java 21 ≥ 库字节码 17 ✅。

## 1. 调用面总览

### 1.1 依赖与包结构

`app/build.gradle.kts:112-117` 当前引入 6 个 suqi8 产物（均 2.1.0）：

```
io.github.suqi8.coui.kmp:coui-ui-android:2.1.0
io.github.suqi8.coui.kmp:coui-preference-android:2.1.0
io.github.suqi8.coui.kmp:coui-icons-android:2.1.0
io.github.suqi8.coui.kmp:coui-blur-android:2.1.0
io.github.suqi8.coui.kmp:coui-squircle-android:2.1.0   // 全仓 0 处 squircle/Squircle 引用
io.github.suqi8.coui.kmp:coui-nav-android:2.1.0
```

COUI-Kit 模块：`io.github.itoseo:coui`（核心）、可选 `coui-material3`、`coui-icons`，三者须同版本；核心库不依赖 Material 3 / Material Icons。

### 1.2 按子包分布

| 子包 | 符号数 | import 行 | COUI-Kit 对应 |
| --- | ---: | ---: | --- |
| `basic` | 48 | 147 | layout / button / textfield / text / icon / navigation / floatingactionbutton / chip / progressbar / search / topappbar |
| `preference` | 15 | 63 | **无**（需自建） |
| `icon` | 19 | 45 | icons（可选 coui-icons）或 Lucide |
| `layout` | 4 | 21 | dialog（CouiDialogDefaults / CouiDialogAction） |
| `blur` | 12 | 20 | backdrop / effect |
| `theme` | 3 | 18 | theme（CouiTheme / Coui.initialize） |
| `overlay` | 4 | 9 | dialog / sheet |
| `effect` | 7 | 8 | backdrop / effect |
| `nav` | 3 | 3 | — |
| `utils` | 3 | 3 | scroll / input |
| `interfaces` | 1 | 1 | 无 |
| **合计** | **119** | **338** | — |

### 1.3 判定汇总

| 判定 | 符号数 | import 行 | 使用点 |
| --- | ---: | ---: | ---: |
| 直映 | 6 | 22 | 27 |
| 改写 | 56 | 188 | 338 |
| 缺口 | 57 | 128 | 218 |

### 1.4 文件分布（`coui` 包 47 个 .kt，40 个含 suqi8 引用）

口径：「suqi8 引用行」= 该文件中含 `io.github.suqi8` 的行数（import 行 + 全限定名使用行，40 个文件合计 357；纯 import 行合计 338）；「文件行数」= 文件总行数（含空行）。§4 封装层表中的「N 行」统一为非空行数。

| suqi8 引用行 | 文件行数 | 文件 |
| ---: | ---: | --- |
| 29 | 374 | `coui/CouiPage.kt` |
| 20 | 1172 | `coui/RouteEditPage.kt` |
| 19 | 570 | `coui/ProtocolEditorPage.kt` |
| 16 | 285 | `coui/ProfilesPage.kt` |
| 15 | 122 | `coui/CouiBlur.kt` |
| 14 | 846 | `coui/GroupEditPage.kt` |
| 14 | 259 | `coui/HomeCards.kt` |
| 14 | 429 | `coui/SettingRowWidgets.kt` |
| 13 | 222 | `coui/MainShell.kt` |
| 12 | 190 | `coui/GroupsPage.kt` |
| 12 | 251 | `coui/PerAppPage.kt` |
| 12 | 217 | `coui/RuleSetPicker.kt` |
| 11 | 124 | `coui/RouteProfilesPage.kt` |
| 11 | 192 | `coui/SubscriptionsPage.kt` |
| 10 | 577 | `coui/WebDavPage.kt` |
| 9 | 194 | `coui/SettingsTabPage.kt` |
| 8 | 167 | `coui/AppPickerPage.kt` |
| 8 | 102 | `coui/CouiDialogs.kt` |
| 8 | 203 | `coui/HomePage.kt` |
| 8 | 310 | `coui/XmlSettingsPage.kt` |
| 7 | 101 | `coui/AddSubscriptionDialog.kt` |
| 7 | 137 | `coui/LogsPage.kt` |
| 7 | 733 | `coui/MainActivity.kt` |
| 7 | 110 | `coui/ProfileSelectPage.kt` |
| 6 | 183 | `coui/AppearancePage.kt` |
| 6 | 201 | `coui/DiagnosticsPage.kt` |
| 6 | 161 | `coui/GraphsPage.kt` |
| 6 | 202 | `coui/RawJsonEditorPage.kt` |
| 6 | 491 | `coui/VpnAuthPage.kt` |
| 5 | 71 | `coui/AboutPage.kt` |
| 5 | 58 | `coui/BackupPage.kt` |
| 5 | 375 | `coui/JsonEditPage.kt` |
| 5 | 111 | `coui/SubscriptionQueueRow.kt` |
| 4 | 43 | `coui/ImportUrlDialog.kt` |
| 4 | 80 | `coui/UpdatePage.kt` |
| 3 | 49 | `coui/CouiButtons.kt` |
| 2 | 70 | `coui/GeoDownloadRow.kt` |
| 1 | 94 | `coui/CouiAppearance.kt` |
| 1 | 349 | `coui/DashboardPage.kt` |
| 1 | 68 | `coui/Route.kt` |

## 2. 组件映射表（全部 119 个符号）

判定口径：**直映**＝近名 API 直接替换；**改写**＝有对应能力但签名/模型不同；**缺口**＝核心库无对应物，需宿主替代或自建。

| suqi8 符号 | import | 使用点 | COUI-Kit 对应 | 判定 | 依据 |
| --- | ---: | ---: | --- | --- | --- |
| `basic.BasicComponent` | 18 | 66 | Item（icon/title/summary/trailing/onClick 槽位） | 改写 | docs/components/item.md |
| `basic.COUIScrollBehavior` | 1 | 1 | 同上（无同名工厂） | 改写 | topappbar 包文件清单 |
| `basic.Card` | 24 | 50 | Group（`com.itos.coui.layout`，CouiPageComponents.kt） | 改写 | docs/components/group.md；圆角/边距由 CouiPageDefaults.shape / horizontalMargin 提供 |
| `basic.CardListGroup` | 22 | 42 | Group + Divider | 改写 | group.md / divider.md |
| `basic.CardListPosition` | 1 | 1 | Group/Item 自动布局（CouiPageDefaults.groupSpacing / categoryTopSpacing） | 改写 | group.md「多项分组的首尾留白」 |
| `basic.Chip` | 1 | 1 | 无独立 Chip；仅 ChipTab / ChipTabButton / ChipTabRow | 缺口 | chip 包文件清单 |
| `basic.ChipTabRow` | 2 | 2 | `com.itos.coui.chip.ChipTabRow`（API 34+） | 直映 | docs/components/chip-tab.md |
| `basic.CompleteState` | 1 | 1 | 无 | 缺口 | code search: CompleteState = 0 |
| `basic.CompleteStateType` | 1 | 5 | 无 | 缺口 | code search: CompleteState = 0 |
| `basic.EmptyState` | 1 | 2 | 无（code search 仅 1 处命中，非核心组件） | 缺口 | code search: EmptyState = 1 |
| `basic.FabPosition` | 1 | 2 | Scaffold 参数需逐项核对（无同名常量） | 缺口 | docs/components/scaffold.md |
| `basic.FloatingActionButton` | 2 | 2 | `Fab`（API 34+，需 backdrop） | 改写 | docs/components/fab.md |
| `basic.FloatingNavigationBar` | 1 | 1 | `NavigationBar`（API 34+，需 backdrop） | 改写 | docs/components/navigation-bar.md |
| `basic.FloatingNavigationBarItem` | 1 | 1 | `CouiNavigationItem` | 改写 | navigation-bar.md；navigation 包 |
| `basic.Icon` | 11 | 15 | `com.itos.coui.icon.Icon`（imageVector / painter / bitmap） | 直映 | docs/components/icons.md；icon/Icon.kt |
| `basic.IconButton` | 6 | 10 | 无通用 IconButton；顶栏用 `TopAppBarButton`（API 34+），行内用 Item trailing 或宿主 M3 IconButton | 缺口 | core 无 iconbutton 包；topappbar/TopAppBarButton.kt |
| `basic.InstallLoadState` | 3 | 18 | 无 | 缺口 | code search: InstallLoadState = 0 |
| `basic.LinearProgressIndicator` | 1 | 1 | `ProgressBar`（API 33+）/ `ConicGlowProgressBar` | 改写 | docs/components/progress-bar.md |
| `basic.ListDetailLayout` | 1 | 1 | 无 | 缺口 | code search: ListDetailLayout = 0 |
| `basic.MarqueeText` | 1 | 1 | 无 | 缺口 | code search: MarqueeText = 0 |
| `basic.PullToRefresh` | 1 | 2 | 无 | 缺口 | code search: PullToRefresh = 0 |
| `basic.Scaffold` | 2 | 2 | `com.itos.coui.layout.Scaffold`（可选；自动提供正文 backdrop） | 直映 | docs/components/scaffold.md |
| `basic.ScrollBehavior` | 1 | 2 | `CouiTopAppBarScrollBehavior` / `CouiCollapsingAppBarState` | 改写 | topappbar/CouiTopAppBarScrollBehavior.kt |
| `basic.SearchHistory` | 1 | 1 | 无 | 缺口 | search 包文件清单 |
| `basic.SmallTopAppBar` | 1 | 1 | 无 Small 变体；用 TopAppBar + CouiPageDefaults.toolbarHeight | 缺口 | topappbar 包文件清单 |
| `basic.SnackbarHost` | 1 | 1 | 无 | 缺口 | code search: SnackbarHost = 0 |
| `basic.SnackbarHostState` | 2 | 3 | 无 | 缺口 | 同上 |
| `basic.Surface` | 2 | 3 | 无；用宿主 M3 Surface 或 Box + background | 缺口 | core 源码树无 surface 包 |
| `basic.SwipeAction` | 1 | 1 | 无公开 Composable；仅 `swipereveal/CouiSwipeRevealDefaults` | 缺口 | core swipereveal 包仅 1 文件 |
| `basic.SwipeActionItem` | 4 | 4 | 同上 | 缺口 | 同上 |
| `basic.TagView` | 2 | 2 | 无 | 缺口 | code search: TagView = 0 |
| `basic.Text` | 5 | 8 | `com.itos.coui.text.Text` + `kind = CouiTextKind.*` | 改写 | text/Text.kt；item.md |
| `basic.TextButton` | 1 | 1 | `com.itos.coui.button.Button` + `CouiButtonStyle.Transparent/Secondary` | 改写 | docs/components/button.md |
| `basic.TextField` | 5 | 6 | `com.itos.coui.textfield.TextField`（另有 TextFieldSelector / UnderlinedTextField） | 直映 | docs/components/text-field.md |
| `basic.ToolbarPosition` | 1 | 1 | 无同名枚举；`FloatingToolbar` / Scaffold 位置参数需核对 | 缺口 | scaffold.md / floating-toolbar.md |
| `basic.TopAppBar` | 1 | 1 | `TopAppBar`（需 backdrop）+ `TopAppBarSurface` | 直映 | docs/components/top-app-bar.md |
| `basic.TopAppBarDefaults` | 1 | 2 | `CouiTopAppBarDefaults`（无 ExpandedHeight / largeTitleFontSize） | 改写 | topappbar/CouiTopAppBarDefaults.kt |
| `basic.TopAppBarSearchBar` | 1 | 1 | `TopAppBarSearch` + `TopAppBarSearchButton`（API 34+） | 改写 | docs/components/search.md |
| `basic.TopAppBarSearchState` | 1 | 2 | `CouiTopAppBarSearchState` | 改写 | search.md；topappbar/CouiTopAppBarSearchState.kt |
| `basic.TopTips` | 1 | 1 | 无 | 缺口 | code search: TopTips = 0 |
| `basic.VerticalScrollBar` | 1 | 1 | 无（仅菜单内部 CouiMenuScrollBar） | 缺口 | code search: VerticalScrollBar = 0 |
| `basic.expandableGroup` | 2 | 4 | 无（Group/Item 未提供展开分组 API） | 缺口 | group.md / item.md 参数表 |
| `basic.glowScrollOffsetPx` | 1 | 0 | 无 | 缺口 | code search: VerticalScrollBar = 0 |
| `basic.rememberScrollBarAdapter` | 1 | 1 | 无 | 缺口 | code search: VerticalScrollBar = 0 |
| `basic.rememberSwipeActionItemState` | 4 | 4 | 同上 | 缺口 | 同上 |
| `basic.rememberTopAppBarSearchState` | 1 | 1 | `rememberCouiTopAppBarSearchState()` | 直映 | search.md |
| `basic.topAppBarSearchContent` | 1 | 0 | 无；用 `SearchBar`（常驻）或宿主自建 | 缺口 | search.md / search-bar.md |
| `basic.topAppBarSearchResults` | 1 | 0 | 无；同上 | 缺口 | search.md / search-bar.md |
| `blur.Backdrop` | 1 | 2 | `CouiBackdrop` | 改写 | docs/effects/backdrop.md |
| `blur.LayerBackdrop` | 2 | 4 | `CouiBackdrop`（`rememberCouiBackdrop()` / `rememberCouiWindowBackdrop()`） | 改写 | backdrop.md |
| `blur.MaterialBlendMode` | 1 | 4 | `CouiMaterialBlendMode`（Overlay / ColorDodge） | 改写 | blur-material.md |
| `blur.MaterialBlurDefaults` | 7 | 14 | 无同名默认集；用 `CouiDialogDefaults.material` / `CouiBackdropEffectScope.blur` / `rememberCouiMaterialEffect` | 缺口 | effects/blur-material.md |
| `blur.MaterialBlurStyle` | 1 | 2 | 无；改用 backdrop 效果 API + `CouiMaterialBlendMode` | 缺口 | blur-material.md |
| `blur.TopAppBarGlow` | 1 | 1 | 无独立 glow；`TopAppBarSurface` 渐进模糊 | 缺口 | top-app-bar.md |
| `blur.ViewBlurStyle` | 1 | 1 | 无 | 缺口 | blur-material.md |
| `blur.couiMaterialBlur` | 1 | 0 | `Modifier.couiBackdrop` / `drawCouiBackdrop` / `drawCouiGradientBackdrop` | 改写 | backdrop.md / blur-material.md |
| `blur.couiViewBlur` | 1 | 0 | 同上 | 改写 | backdrop.md |
| `blur.isRuntimeShaderSupported` | 1 | 4 | 宿主判断 `Build.VERSION.SDK_INT >= 33` | 改写 | compatibility.md「效果门槛」 |
| `blur.layerBackdrop` | 2 | 0 | `Modifier.couiBackdrop(backdrop)` | 改写 | backdrop.md |
| `blur.rememberLayerBackdrop` | 1 | 1 | `rememberCouiBackdrop()` | 改写 | backdrop.md；effects/README.md |
| `effect.LocalMaterialBackdrop` | 2 | 7 | `LocalCouiBackdrop.current`（`ProvideCouiBackdrop`） | 改写 | backdrop.md |
| `effect.LocalPopupMaterialBlur` | 1 | 1 | 窗口源 `ProvideCouiMenuBackdrop`（禁止自采样） | 改写 | backdrop.md |
| `effect.MaterialBackdropProvider` | 1 | 2 | 无 provider 桥接；组件直接接收 `backdrop` 参数 | 缺口 | effects/README.md |
| `effect.MaterialBackdropSpec` | 1 | 1 | 无；由组件 `material` 参数替代 | 缺口 | dialog.md / button.md |
| `effect.MaterialBlurBlendMode` | 1 | 4 | `CouiMaterialBlendMode` | 改写 | blur-material.md |
| `effect.MaterialBlurProvider` | 1 | 2 | 无 provider 桥接；窗口源在根部挂 `ProvideCouiMenuBackdrop` | 缺口 | backdrop.md；skill 全局红线第 2 条 |
| `effect.MaterialBlurSpec` | 1 | 1 | 无 | 缺口 | blur-material.md |
| `icon.COUIIcons` | 14 | 31 | `com.itos.coui.icon.Icon` + Lucide（captain 裁定 2026-12-15：18 个符号全部走 Lucide）；`coui-icons` 仅留给底栏状态与 ColorOS 特有图形 | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Add` | 4 | 0 | Lucide `plus`（captain 裁定 2026-12-15） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Back` | 1 | 0 | Lucide `arrow-left`（RTL 镜像需自行处理） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Copy` | 1 | 0 | Lucide `copy`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Delete` | 3 | 1 | Lucide `trash`（备选 `delete`） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Edit` | 3 | 0 | Lucide `pencil`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.ExpandLess` | 1 | 0 | Lucide `chevron-up`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.ExpandMore` | 1 | 0 | Lucide `chevron-down`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.GridView` | 2 | 0 | Lucide `layout-grid`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Home` | 1 | 1 | Lucide `house`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Info` | 2 | 0 | Lucide `info`（captain 裁定 2026-12-15） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.More` | 1 | 0 | Lucide `ellipsis`（captain 裁定 2026-12-15） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Notes` | 1 | 0 | Lucide `notebook-pen`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Ok` | 5 | 0 | Lucide `check`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Paste` | 1 | 0 | Lucide `clipboard-paste`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Pause` | 1 | 2 | Lucide `pause`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Play` | 1 | 2 | Lucide `play`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Refresh` | 1 | 0 | Lucide `refresh-cw`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `icon.extended.Settings` | 1 | 1 | Lucide `settings`（已核对 lucide-static tags.json） | 改写 | docs/components/icons.md；CouiIcons.kt |
| `interfaces.ExperimentalScrollBarApi` | 1 | 1 | 无（滚动条整体缺失） | 缺口 | code search: VerticalScrollBar = 0 |
| `layout.DialogButtonBar` | 6 | 12 | `Dialog` 的 neutralAction / confirmAction / dismissAction | 改写 | dialog/Dialog.kt |
| `layout.DialogButtonBarAction` | 7 | 25 | `CouiDialogAction(text, style, colors, onClick)` | 改写 | dialog/Dialog.kt；dialog.md |
| `layout.DialogDefaults` | 7 | 14 | `CouiDialogDefaults` | 改写 | dialog/CouiDialogDefaults.kt |
| `layout.ListDialogItem` | 1 | 1 | `SingleChoiceDialog` 条目或 Dialog 自定义内容 | 改写 | dialog.md |
| `nav.core.NavDisplay` | 1 | 1 | `PredictiveBackNavDisplay`（navigation3）+ 宿主 Nav3 条目 | 改写 | docs/components/predictive-back.md |
| `nav.core.NavKey` | 1 | 1 | 库不提供 NavKey；用 AndroidX Navigation 3 类型 | 缺口 | compatibility.md「Navigation 3」 |
| `nav.core.rememberNavController` | 1 | 1 | 无；用 AndroidX Navigation 3 控制器 | 缺口 | navigation3 包文件清单 |
| `overlay.OverlayDialog` | 6 | 11 | `Dialog`（`CouiDialogDefaults.material` + backdrop，窗口源） | 改写 | docs/components/dialog.md |
| `overlay.OverlayInputDialog` | 1 | 1 | `InputDialog` | 改写 | dialog.md |
| `overlay.OverlayListDialog` | 1 | 1 | `SingleChoiceDialog` | 改写 | dialog.md |
| `overlay.OverlaySecurityDialog` | 1 | 1 | 无；用 `Dialog` + 自定义内容（声明 + Checkbox） | 缺口 | dialog.md；core 无 security dialog |
| `preference.ActivityDialogPreference` | 1 | 1 | `Item` + `Dialog` | 缺口 | dialog.md |
| `preference.AppInfoPreference` | 1 | 1 | `Item` 自定义内容 | 缺口 | item.md |
| `preference.ArrowPreference` | 8 | 12 | `Item(onClick=…)` + trailing 箭头 | 缺口 | item.md |
| `preference.ButtonPreference` | 1 | 11 | `Item` + `Button` | 缺口 | button.md |
| `preference.CheckboxPreference` | 3 | 3 | `Item` + `Checkbox` | 缺口 | docs/components/checkbox.md |
| `preference.InputPreference` | 3 | 12 | `Item` + `TextField` / `UnderlinedTextField` 或 `InputDialog` | 缺口 | text-field.md |
| `preference.ListPreferenceEntry` | 3 | 5 | `SingleChoiceDialog` 条目或 Dialog 自定义内容 | 缺口 | dialog.md |
| `preference.LoadInstallProgressPreference` | 3 | 4 | `Item` + `ProgressBar` | 缺口 | progress-bar.md |
| `preference.MultiSelectListPreference` | 3 | 3 | `Dialog` + 自定义多选内容 / `Menu` | 缺口 | dialog.md / menu.md |
| `preference.PreferenceCategory` | 22 | 35 | 无 preference 包；用 `Group(title=…)` 重建 | 缺口 | core 无 preference 包；components/README.md 无 Preference |
| `preference.RadioButtonPreference` | 3 | 3 | `Item` + `RadioButton` | 缺口 | checkbox.md |
| `preference.SlideSelectPreference` | 2 | 3 | `Slider`（连续/分段/步进） | 缺口 | docs/components/slider.md |
| `preference.StatusSwitchingPreference` | 1 | 2 | `Item` + `Switch`（加载态） | 缺口 | switch.md |
| `preference.SwitchPreference` | 8 | 14 | `Item` + `Switch` | 缺口 | docs/components/switch.md |
| `preference.SwitchWithDividerPreference` | 1 | 1 | `Item` + `Divider` + `Switch` | 缺口 | divider.md / switch.md |
| `theme.COUITheme` | 16 | 25 | `CouiTheme` + `Coui.initialize(defaultStyle=…)`；colorScheme 字段名不同 | 改写 | theme/Coui.kt；appearance.md |
| `theme.ColorSchemeMode` | 1 | 8 | 无 Monet/System 枚举；`CouiMaterial3Style`（coui-material3）+ 宿主深浅色 | 缺口 | coui-material3/CouiMaterial3Style.kt |
| `theme.ThemeController` | 1 | 1 | 无 controller；改为 Application 级 `Coui.initialize` + `LocalCouiDarkTheme` | 缺口 | theme/Coui.kt；skill 全局红线第 3 条 |
| `utils.overScrollVertical` | 1 | 0 | `Modifier.couiVerticalScroll` / `rememberCouiOverscrollEffect` | 改写 | docs/effects/overscroll.md |
| `utils.rememberCOUIFlingBehavior` | 1 | 1 | `CouiScrollFlingBehavior`（公开入口需核对） | 改写 | scroll/CouiScrollFlingBehavior.kt |
| `utils.scrollEndHaptic` | 1 | 0 | 无同名单例；仅 `View.performCouiHapticFeedback` | 缺口 | input/CouiHaptics.kt |

## 3. 图标现状

### 3.1 suqi8 COUIIcons（18 个符号 / 32 处使用）

扩展 import（`io.github.suqi8.coui.kmp.icon.extended.*`，31 行）只为启用 `COUIIcons.X` 访问；实际使用点：

| suqi8 符号 | 使用处 | COUI-Kit CouiIcons | Lucide 候选 | 使用点 |
| --- | ---: | --- | --- | --- |
| `COUIIcons.Ok` | 6 | — | `check` | `main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:494`、`main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:288`、`main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:313`、`main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:133`、`main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:448`、`main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:934` |
| `COUIIcons.Add` | 4 | —（不采用） | `plus` | `main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:65`、`main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:117`、`main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:59`、`main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:80` |
| `COUIIcons.Delete` | 3 | —（不采用） | `trash`（备选 `delete`） | `main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:487`、`main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:299`、`main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:668` |
| `COUIIcons.Edit` | 3 | — | `pencil` | `main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:252`、`main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:663`、`main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:101` |
| `COUIIcons.GridView` | 2 | — | `layout-grid` | `main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:195`、`main/java/io/nekohasekai/sagernet/coui/MainShell.kt:61` |
| `COUIIcons.Info` | 2 | —（不采用） | `info` | `main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:196`、`main/java/io/nekohasekai/sagernet/coui/HomePage.kt:102` |
| `COUIIcons.Back` | 1 | —（不采用） | `arrow-left`（RTL 镜像需自行处理） | `main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:335` |
| `COUIIcons.Pause` | 1 | — | `pause` | `main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:178` |
| `COUIIcons.Play` | 1 | — | `play` | `main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:178` |
| `COUIIcons.Notes` | 1 | — | `notebook-pen` | `main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:194` |
| `COUIIcons.Home` | 1 | — | `house` | `main/java/io/nekohasekai/sagernet/coui/MainShell.kt:60` |
| `COUIIcons.Refresh` | 1 | — | `refresh-cw` | `main/java/io/nekohasekai/sagernet/coui/MainShell.kt:62` |
| `COUIIcons.Settings` | 1 | — | `settings` | `main/java/io/nekohasekai/sagernet/coui/MainShell.kt:63` |
| `COUIIcons.Paste` | 1 | — | `clipboard-paste` | `main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:78` |
| `COUIIcons.Copy` | 1 | — | `copy` | `main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:95` |
| `COUIIcons.More` | 1 | —（不采用） | `ellipsis` | `main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:307` |
| `COUIIcons.ExpandLess` | 1 | — | `chevron-up` | `main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:641` |
| `COUIIcons.ExpandMore` | 1 | — | `chevron-down` | `main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:652` |

- `CouiIcons` 虽有 5 个同名图标（Add / Delete / Info / Back / More），但按 captain 裁定（2026-12-15）与用户决定「通用图标优先 Lucide、缺的才用 `coui-icons`」，18 个符号全部走 Lucide；`coui-icons` 只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形。
- Lucide 名称已对照 `lucide-static` 的 `tags.json`（2197 个图标）核对：17 个名称存在；`Delete` 取 `trash`（备选 `delete`）。
- `CouiIcons` 在 Composable 中提供 `ImageVector`/`Painter`；单色槽位省略 `tint` 继承 `CouiTheme.contentColor`，`tint = Color.Unspecified` 保留原厂日夜配色。

### 3.2 androidx material icons

**全仓 0 处**：无 `androidx.compose.material.icons.*` import，无 `Icons.Filled/Outlined/Rounded/Sharp/TwoTone/Default.*` 使用。迁移不涉及 Material 图标。

### 3.3 drawable / 位图

- `app/src/main/res/drawable` 共 **159** 个 XML；`coui` 包内仅 **1** 处 `R.drawable` 引用：`coui/ProfileActions.kt:29` → `ic_qu_shadowsocks_launcher`。
- `coui/AboutPage.kt:29-44` 用 `ContextCompat.getDrawable(context, R.mipmap.ic_launcher)?.toBitmap(192,192)` 位图做头部图标（非图标体系）。
- 其余 drawable 属于传统 XML 界面、通知、桌面小部件与启动图标，与 COUI 迁移无直接关系。

## 4. 封装层

口径：本表「N 行」为非空行数（与 §1.4 的总行数口径不同）。

| 文件 | 用到的 suqi8 API | COUI-Kit 对应 | 判定 / 风险 |
| --- | --- | --- | --- |
| `coui/CouiBlur.kt`（111 行，15 个 import） | `Backdrop`/`LayerBackdrop`/`rememberLayerBackdrop`/`layerBackdrop`、`MaterialBackdropProvider`/`MaterialBlurProvider`/`MaterialBackdropSpec`/`MaterialBlurSpec`/`MaterialBlurBlendMode`/`MaterialBlendMode`、`MaterialBlurStyle`/`ViewBlurStyle`、`couiMaterialBlur`/`couiViewBlur`、`isRuntimeShaderSupported`、`COUITheme.colorScheme.backgroundWithCard/isDark` | `rememberCouiBackdrop()`/`rememberCouiWindowBackdrop()`、`Modifier.couiBackdrop` / `drawCouiBackdrop` / `drawCouiGradientBackdrop`、`CouiMaterialBlendMode`、`rememberCouiMaterialEffect`；正文源由 `Scaffold` 自动提供，窗口源在根部 `ProvideCouiMenuBackdrop` | **整体重写**：suqi8 的 provider 桥接在 COUI-Kit 不存在，必须改为显式 backdrop 参数传递；禁止自采样 |
| `coui/CouiAppearance.kt`（79 行，1 个 import） | `ColorSchemeMode`（MonetDark/MonetLight/MonetSystem/Dark/Light/System） | 无枚举；`Coui.initialize(defaultStyle = CouiMaterial3Style())`（Application 级）+ `LocalCouiDarkTheme` | **缺口**：Monet 动态色与 System 模式无对应；`KEY_BLUR = "couiMaterialBlur"` 等备份键须保持兼容 |
| `coui/CouiDialogs.kt`（97 行，8 个 import） | `OverlayDialog`/`OverlayListDialog`/`OverlaySecurityDialog`、`DialogButtonBar`/`DialogButtonBarAction`、`DialogDefaults`、`ListDialogItem`、`MaterialBlurDefaults::dialog` | `Dialog` / `SingleChoiceDialog` / `InputDialog`（+`CouiDialogDefaults.material`、窗口源 `ProvideCouiMenuBackdrop`）；动作模型改为 `CouiDialogAction`（neutral/confirm/dismiss） | **改写**；`OverlaySecurityDialog`（首次连接知情同意）无对应，需 `Dialog` + 自定义内容 + Checkbox |
| `coui/CouiButtons.kt`（46 行，3 个 import） | `IconButton`（40dp 圆）、`Icon`、`COUITheme.colorScheme.primary/onPrimary/disable/labelPrimary` | `com.itos.coui.icon.Icon` ✅；通用 `IconButton` **缺失**（顶栏用 `TopAppBarButton`，API 34+） | **缺口**：编辑器顶栏圆形按钮需自建或改用 `TopAppBarButton`（API 34+ 门槛，minSdk 33 需分支） |
| `coui/SettingRowWidgets.kt`（418 行，12 个 import） | `BasicComponent`、`TextField`、`ArrowPreference`/`SwitchPreference`/`InputPreference`/`MultiSelectListPreference`/`ListPreferenceEntry`、`OverlayDialog`/`DialogButtonBar`/`DialogButtonBarAction`/`DialogDefaults`、`MaterialBlurDefaults`、`COUITheme.textStyles.caption` | `Item` / `TextField` / `Dialog` + `CouiDialogAction` / `CouiDialogDefaults`；preference 全部需自建 | **缺口为主**：全仓最大单文件改写面（45 处使用点） |
| `coui/CouiPage.kt`（358 行，29 个 import） | `Scaffold`、`TopAppBar`/`SmallTopAppBar`/`TopAppBarDefaults`、`ScrollBehavior`/`COUIScrollBehavior`、`TopAppBarSearchState`、`SnackbarHost(State)`、`PullToRefresh`、`VerticalScrollBar`/`rememberScrollBarAdapter`/`glowScrollOffsetPx`、`FabPosition`/`ToolbarPosition`、`IconButton`/`Icon`/`COUIIcons.Back`、`TopAppBarGlow`、`LocalMaterialBackdrop`/`LocalPopupMaterialBlur`、`overScrollVertical`/`rememberCOUIFlingBehavior`/`scrollEndHaptic` | `Scaffold` ✅、`TopAppBar`+`TopAppBarSurface` ✅、`CouiTopAppBarScrollBehavior`、`TopAppBarSearch`、`Modifier.couiVerticalScroll`、`rememberCouiOverscrollEffect`；**PullToRefresh / Snackbar / VerticalScrollBar / SmallTopAppBar / glow / haptics 缺失** | **改写 + 多处缺口**（36 处使用点） |
| `coui/MainShell.kt`（214 行，13 个 import） | `FloatingNavigationBar`/`FloatingNavigationBarItem`、`Surface`、`Icon`/`Text`、`COUIIcons.Home/GridView/Refresh/Settings`、`layerBackdrop`、`LocalMaterialBackdrop`、`COUITheme.colorScheme` | `NavigationBar` + `CouiNavigationItem` + `CouiNavigationBarAction`（API 34+，需 backdrop）；`Surface` 缺失 | **改写**：底栏换成 COUI-Kit `NavigationBar`，API 33 设备需降级分支 |
| `coui/MainActivity.kt`（687 行，7 个 import） | `COUITheme(controller = ThemeController(mode))`（:124）、`rememberCouiSchemeMode()`、`NavDisplay`/`rememberNavController`/`NavController`（:23-24、:143、:636） | `CouiTheme` + Application 级 `Coui.initialize`；导航改 `PredictiveBackNavDisplay` + AndroidX Navigation 3 | **改写**：主题根从 `ThemeController` 迁到 Application 初始化（现有 `io.nekohasekai.sagernet.SagerNet`）；导航栈整体迁移 |

### 4.1 主题字段重映射（实际用到 10 个 `COUITheme.*` 字段）

| suqi8 字段 | 使用处 | COUI-Kit 侧 |
| --- | --- | --- |
| `colorScheme.cardBackground`（5） | GroupsPage.kt:146、ProfileSelectPage.kt:74、ProfilesPage.kt:221 等 | `CouiTheme.colorScheme.surface` / `CouiPageDefaults.themeColors()`（需核对） |
| `colorScheme.primary`（2） | GraphsPage.kt:141、ProfilesPage.kt:226 | `CouiTheme.colorScheme.accent` / `primary`（需核对） |
| `colorScheme.orange`（2） | GraphsPage.kt:142、LogsPage.kt:97 | 无同名；需自定义色 |
| `colorScheme.error`（1） | LogsPage.kt:96 | `CouiTheme.colorScheme.error`（需核对） |
| `colorScheme.labelSecondary`（1） | LogsPage.kt:98 | `onSurfaceVariant` |
| `colorScheme.backgroundWithCard`（1） | CouiBlur.kt:38 | 无同名；用 `CouiTheme.colorScheme.background` |
| `colorScheme.isDark`（1） | CouiBlur.kt:97 | `CouiTheme.isDark` ✅ |
| `textStyles.caption`（2） | SettingRowWidgets.kt:204 等 | `rememberCouiTextStyle(CouiTextKind.*)` / `CouiTheme.typography` |
| `textStyles.bodyS`（1） | HomeCards.kt:160 | 同上 |
| `primary`/`onPrimary`/`disable`/`labelPrimary` | CouiButtons.kt:30,36,42-44 | 无 `disable`/`labelPrimary`；需映射到 `contentColor`/`onSurfaceVariant` 等 |

## 5. 工具链差异与影响面

| 项 | 本仓库 | COUI-Kit 要求 | 结论 |
| --- | --- | --- | --- |
| compileSdk | `37`（buildSrc/src/main/kotlin/Helpers.kt:51） | `aarMetadata.minCompileSdk = 37.1`（docs/guide/compatibility.md） | **不满足**，需抬到 37.1 |
| buildToolsVersion | `37.0.0`（Helpers.kt:49） | 未声明 | 随 compileSdk 核对 |
| minSdk | `33`（Helpers.kt:52） | 库 `minSdk 31` | 满足 |
| targetSdk | `37`（Helpers.kt:53） | — | — |
| AGP | `9.4.0`（buildSrc/build.gradle.kts:10） | `minAgpVersion 9.1.0` | 满足 |
| Kotlin | `2.3.20`（buildSrc/build.gradle.kts:11） | 未声明最低版本 | 需 CI 验证 |
| Gradle | `9.6.0`（gradle/wrapper/gradle-wrapper.properties） | 宿主无需照搬库基线 | 满足 |
| Java 字节码目标 | `VERSION_21`（Helpers.kt:62-63） | 库编译目标 Java 17 | 满足 |
| Compose BOM | `2026.02.01`（app/build.gradle.kts:102） | 库在 gradle/libs.versions.toml 显式声明，宿主可用自己的 BOM | 需 CI 验证解析结果 |
| lint | `warningsAsErrors = true`、`checkAllWarnings = true`（Helpers.kt:65-69） | 大量 `@RequiresApi(34)` 组件 | **高风险**：补齐版本分支前可能直接使 lint 失败 |

影响面：
- `compileSdk` 是 **buildSrc 单点**（Helpers.kt:51），改一处即影响所有模块。
- 不能用 `overrideLibrary` 绕过库元数据检查（compatibility.md 明确禁止）。
- 核心库通过 API 依赖引入 `navigation3-ui`，导航迁移会连带引入该依赖。
- **待 CI 验证（本地不可验证）**：AGP 9.4.0 是否接受非整数 compileSdk `37.1`、对应 SDK 平台是否已安装、Compose BOM 与库版本目录的解析结果。

## 6. 风险与未决项

1. **preference 层整体缺失**（15 符号 / 63 条 import / 110 处使用点）：需先设计基于 `Group`/`Item` 的行组件再逐页替换，`SettingRowWidgets.kt` 是集中改写点。
2. **模糊/材质模型不同**：provider 注入 → 显式 backdrop + 正文源/窗口源分流；`CouiBlur.kt`、`CouiPage.kt`、`MainShell.kt` 必须协同改写，否则菜单/弹窗材质失效。
3. **API 34+ 门槛**：`NavigationBar`、`Fab`、`TopAppBarButton`、`TopAppBarSearch`、`ChipTab`、浮动表面均需 API 34+；仓库 `minSdk = 33`，必须补版本分支与 renderer 创建失败降级。
4. **主题模型缺口**：无 `ThemeController`、无 `ColorSchemeMode`（Monet/System）；10 个字段需逐一重映射，其中 `orange`/`disable`/`labelPrimary`/`backgroundWithCard` 无同名。
5. **图标**：18 个符号全部改用 Lucide（captain 裁定 2026-12-15）；`coui-icons`（与核心同版本）只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形，若无此类需求则在清理批次移除。
6. **导航**：`NavDisplay`/`NavKey`/`rememberNavController`/`NavController` 无对应，需迁到 AndroidX Navigation 3 + `PredictiveBackNavDisplay`。
7. **未使用依赖**：`coui-squircle-android` 全仓 0 引用，可直接移除（COUI-Kit 侧对应 `shape` 包）。
8. **本地不可验证**：所有编译/运行结论须由 GitHub Actions（aar.yml / preview.yml / release.yml）与真机验证；本审计只做静态取证。

## 附录 A：suqi8 import 全量清单（338 行）

```
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:18 basic.Card
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:19 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:20 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:21 preference.AppInfoPreference
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:22 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:17 basic.TextField
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:18 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:19 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:20 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:21 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:22 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:23 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:17 basic.Card
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:18 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:19 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:20 preference.SlideSelectPreference
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:21 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:22 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:16 basic.Card
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:17 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:18 basic.TextButton
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:19 basic.TextField
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:20 preference.CheckboxPreference
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:21 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:22 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:9 basic.Card
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:10 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:11 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:12 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:13 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:11 theme.ColorSchemeMode
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:9 blur.Backdrop
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:10 blur.LayerBackdrop
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:11 blur.MaterialBlendMode
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:12 blur.MaterialBlurStyle
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:13 blur.ViewBlurStyle
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:14 blur.couiMaterialBlur
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:15 blur.couiViewBlur
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:16 blur.isRuntimeShaderSupported
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:17 blur.rememberLayerBackdrop
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:18 effect.MaterialBackdropProvider
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:19 effect.MaterialBackdropSpec
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:20 effect.MaterialBlurBlendMode
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:21 effect.MaterialBlurProvider
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:22 effect.MaterialBlurSpec
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:23 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:7 basic.Icon
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:8 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:9 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:6 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:7 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:8 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:9 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:10 layout.ListDialogItem
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:11 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:12 overlay.OverlayListDialog
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:13 overlay.OverlaySecurityDialog
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:36 basic.COUIScrollBehavior
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:37 basic.FabPosition
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:38 basic.Icon
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:39 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:40 basic.PullToRefresh
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:41 basic.Scaffold
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:42 basic.ScrollBehavior
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:43 basic.SmallTopAppBar
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:44 basic.SnackbarHost
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:45 basic.SnackbarHostState
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:46 basic.ToolbarPosition
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:47 basic.TopAppBar
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:48 basic.TopAppBarDefaults
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:49 basic.TopAppBarSearchState
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:50 basic.VerticalScrollBar
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:51 basic.glowScrollOffsetPx
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:52 basic.rememberScrollBarAdapter
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:53 blur.LayerBackdrop
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:54 blur.TopAppBarGlow
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:55 blur.layerBackdrop
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:56 effect.LocalMaterialBackdrop
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:57 effect.LocalPopupMaterialBlur
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:58 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:59 icon.extended.Back
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:60 interfaces.ExperimentalScrollBarApi
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:61 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:62 utils.overScrollVertical
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:63 utils.rememberCOUIFlingBehavior
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:64 utils.scrollEndHaptic
main/java/io/nekohasekai/sagernet/coui/DashboardPage.kt:27 basic.EmptyState
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:27 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:28 basic.Card
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:29 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:30 basic.LinearProgressIndicator
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:31 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:32 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:10 basic.InstallLoadState
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:11 preference.LoadInstallProgressPreference
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:25 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:26 basic.Card
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:27 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:28 basic.Text
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:29 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:30 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:19 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:20 basic.Card
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:21 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:22 basic.expandableGroup
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:23 basic.Icon
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:24 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:25 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:26 icon.extended.Delete
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:27 icon.extended.Ok
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:28 preference.ActivityDialogPreference
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:29 preference.ListPreferenceEntry
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:30 preference.MultiSelectListPreference
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:31 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:32 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:21 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:22 basic.Card
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:23 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:24 basic.FloatingActionButton
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:25 basic.Icon
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:26 basic.SwipeActionItem
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:27 basic.rememberSwipeActionItemState
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:28 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:29 icon.extended.Add
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:30 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:31 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:32 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:30 basic.Card
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:31 basic.CardListPosition
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:32 basic.Icon
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:33 basic.MarqueeText
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:34 basic.Surface
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:35 basic.Text
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:36 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:37 icon.extended.GridView
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:38 icon.extended.Info
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:39 icon.extended.Notes
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:40 icon.extended.Pause
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:41 icon.extended.Play
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:42 preference.StatusSwitchingPreference
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:43 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:25 basic.CompleteState
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:26 basic.CompleteStateType
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:27 basic.Icon
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:28 basic.ListDetailLayout
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:29 basic.TopTips
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:30 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:31 icon.extended.Info
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:32 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:13 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:14 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:15 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:16 overlay.OverlayInputDialog
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:22 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:23 basic.Card
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:24 basic.TextField
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:25 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:26 icon.extended.Ok
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:18 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:19 basic.Card
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:20 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:21 basic.Chip
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:22 basic.Text
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:23 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:22 basic.Scaffold
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:23 nav.core.NavDisplay
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:24 nav.core.rememberNavController
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:25 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:26 theme.ThemeController
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:32 basic.FloatingNavigationBar
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:33 basic.FloatingNavigationBarItem
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:34 basic.Icon
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:35 basic.Surface
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:36 basic.Text
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:37 blur.layerBackdrop
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:38 effect.LocalMaterialBackdrop
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:39 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:40 icon.extended.GridView
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:41 icon.extended.Home
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:42 icon.extended.Refresh
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:43 icon.extended.Settings
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:44 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:17 basic.Card
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:18 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:19 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:20 icon.extended.Copy
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:21 icon.extended.Paste
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:22 preference.CheckboxPreference
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:23 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:24 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:16 basic.Card
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:17 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:18 basic.ChipTabRow
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:19 basic.TagView
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:20 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:21 preference.RadioButtonPreference
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:22 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:32 basic.Card
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:33 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:34 basic.ChipTabRow
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:35 basic.Icon
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:36 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:37 basic.SwipeAction
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:38 basic.SwipeActionItem
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:39 basic.TagView
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:40 basic.rememberSwipeActionItemState
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:41 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:42 icon.extended.Add
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:43 icon.extended.Edit
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:44 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:45 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:46 preference.RadioButtonPreference
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:47 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:20 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:21 basic.Card
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:22 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:23 basic.Icon
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:24 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:25 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:26 icon.extended.Delete
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:27 icon.extended.More
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:28 icon.extended.Ok
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:29 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:30 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:31 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:16 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:17 basic.Card
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:18 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:19 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:20 icon.extended.Ok
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:21 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/Route.kt:3 nav.core.NavKey
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:21 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:22 basic.Card
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:23 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:24 basic.SnackbarHostState
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:25 basic.expandableGroup
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:26 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:27 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:28 icon.extended.Delete
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:29 icon.extended.Edit
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:30 icon.extended.ExpandLess
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:31 icon.extended.ExpandMore
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:32 icon.extended.Ok
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:33 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:34 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:35 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:36 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:37 preference.ListPreferenceEntry
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:38 preference.MultiSelectListPreference
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:39 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:21 basic.Card
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:22 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:23 basic.FloatingActionButton
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:24 basic.Icon
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:25 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:26 icon.extended.Add
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:27 icon.extended.Edit
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:28 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:29 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:30 preference.RadioButtonPreference
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:19 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:20 basic.InstallLoadState
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:21 basic.Text
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:22 basic.TextField
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:23 preference.LoadInstallProgressPreference
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:24 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:25 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:26 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:27 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:28 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:29 preference.CheckboxPreference
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:30 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:18 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:19 basic.TextField
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:20 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:21 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:22 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:23 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:24 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:25 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:26 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:27 preference.InputPreference
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:28 preference.ListPreferenceEntry
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:29 preference.MultiSelectListPreference
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:20 basic.Card
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:21 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:22 basic.SearchHistory
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:23 basic.TopAppBarSearchBar
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:24 basic.rememberTopAppBarSearchState
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:25 basic.topAppBarSearchContent
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:26 basic.topAppBarSearchResults
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:27 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:28 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:13 basic.InstallLoadState
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:14 basic.SwipeActionItem
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:15 basic.rememberSwipeActionItemState
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:16 preference.LoadInstallProgressPreference
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:17 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:18 basic.Card
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:19 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:20 basic.Icon
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:21 basic.IconButton
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:22 basic.SwipeActionItem
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:23 basic.rememberSwipeActionItemState
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:24 icon.COUIIcons
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:25 icon.extended.Add
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:26 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:27 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:28 theme.COUITheme
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:15 basic.Card
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:16 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:17 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:18 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:24 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:25 basic.Card
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:26 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:27 preference.ButtonPreference
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:28 preference.InputPreference
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:29 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:22 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:23 basic.Card
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:24 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:25 blur.MaterialBlurDefaults
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:26 layout.DialogButtonBar
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:27 layout.DialogButtonBarAction
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:28 layout.DialogDefaults
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:29 overlay.OverlayDialog
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:30 preference.InputPreference
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:31 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:14 basic.BasicComponent
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:15 basic.Card
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:16 basic.CardListGroup
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:17 preference.ArrowPreference
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:18 preference.PreferenceCategory
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:19 preference.SlideSelectPreference
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:20 preference.SwitchPreference
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:21 preference.SwitchWithDividerPreference
```

## 附录 B：使用点全量清单（583 条，不含 import 行）

口径：每条为「file:line [符号]」，共 583 条、去重后 567 个 file:line；按导入符号在非 import 行出现次数的粗算为 639（含同行多次出现与宿主同名类型误计）；t17 复核按其口径复算为 590。各口径差异不影响结论，核验与实施以本清单逐条为准，计数应视为上界。

```
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:58 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:64 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:110 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:162 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:38 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:41 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:75 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:104 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:129 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:154 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:168 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:64 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:605 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:694 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:121 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:340 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:454 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:495 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:516 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:531 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:172 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:179 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:185 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:191 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:563 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:570 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:578 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:590 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:620 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:684 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1017 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:174 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:361 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:366 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:381 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:45 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:60 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:64 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:72 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:258 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:260 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:287 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:290 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:293 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:302 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:354 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:388 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:276 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:283 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:290 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:301 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:308 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:317 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:332 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:342 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:349 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:358 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:365 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:372 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:386 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:232 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:249 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:258 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:267 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:277 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:286 [basic.BasicComponent]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:130 [basic.COUIScrollBehavior]
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:55 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:82 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:127 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:112 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:124 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:143 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:35 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:48 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:72 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:127 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:151 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:53 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:61 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:613 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:646 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:90 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:139 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:176 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:61 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:135 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:198 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:349 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:151 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:183 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:214 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:229 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:69 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:204 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:217 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:461 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:176 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:567 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:615 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:681 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1029 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1066 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:83 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:114 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:155 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:184 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:124 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:160 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:42 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:255 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:284 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:394 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:273 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:329 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:383 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:138 [basic.Card]
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:56 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:83 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:128 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:125 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:144 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:36 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:49 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:73 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:152 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:62 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:614 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:647 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:91 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:140 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:177 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:152 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:184 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:230 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:70 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:205 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:218 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:462 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:177 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:568 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:616 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:682 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1030 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1067 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:84 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:115 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:156 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:185 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:125 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:161 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:43 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:256 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:285 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:395 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:274 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:330 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:384 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:139 [basic.CardListGroup]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:153 [basic.CardListPosition]
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:89 [basic.Chip]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:56 [basic.ChipTabRow]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:188 [basic.ChipTabRow]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:114 [basic.CompleteState]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:61 [basic.CompleteStateType]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:70 [basic.CompleteStateType]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:78 [basic.CompleteStateType]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:116 [basic.CompleteStateType]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:119 [basic.CompleteStateType]
main/java/io/nekohasekai/sagernet/coui/DashboardPage.kt:338 [basic.EmptyState]
main/java/io/nekohasekai/sagernet/coui/DashboardPage.kt:345 [basic.EmptyState]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:124 [basic.FabPosition]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:244 [basic.FabPosition]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:64 [basic.FloatingActionButton]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:58 [basic.FloatingActionButton]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:159 [basic.FloatingNavigationBar]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:164 [basic.FloatingNavigationBarItem]
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:38 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:334 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:486 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:65 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:177 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:223 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:102 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:206 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:117 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:251 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:298 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:306 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:59 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:100 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:80 [basic.Icon]
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:14 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:18 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:32 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:333 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:479 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:116 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:250 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:297 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:305 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:79 [basic.IconButton]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:27 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:34 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:35 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:44 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:47 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:63 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:139 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:140 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:141 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:35 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:36 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:37 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:38 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:39 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:85 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:86 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:87 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:88 [basic.InstallLoadState]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:139 [basic.LinearProgressIndicator]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:128 [basic.ListDetailLayout]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:158 [basic.MarqueeText]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:228 [basic.PullToRefresh]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:276 [basic.PullToRefresh]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:133 [basic.Scaffold]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:163 [basic.Scaffold]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:83 [basic.ScrollBehavior]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:305 [basic.ScrollBehavior]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:140 [basic.SearchHistory]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:343 [basic.SmallTopAppBar]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:183 [basic.SnackbarHost]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:121 [basic.SnackbarHostState]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:241 [basic.SnackbarHostState]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:332 [basic.SnackbarHostState]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:169 [basic.Surface]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:212 [basic.Surface]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:195 [basic.Surface]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:226 [basic.SwipeAction]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:148 [basic.SwipeActionItem]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:224 [basic.SwipeActionItem]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:93 [basic.SwipeActionItem]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:169 [basic.SwipeActionItem]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:82 [basic.TagView]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:247 [basic.TagView]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:109 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:117 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:127 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:225 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:100 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:212 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:117 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:120 [basic.Text]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:108 [basic.TextButton]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:92 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:114 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:350 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:108 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:42 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:54 [basic.TextField]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:126 [basic.ToolbarPosition]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:356 [basic.TopAppBar]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:362 [basic.TopAppBarDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:363 [basic.TopAppBarDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:102 [basic.TopAppBarSearchBar]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:120 [basic.TopAppBarSearchState]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:313 [basic.TopAppBarSearchState]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:98 [basic.TopTips]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:291 [basic.VerticalScrollBar]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:414 [basic.expandableGroup]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:635 [basic.expandableGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:918 [basic.expandableGroup]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1059 [basic.expandableGroup]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:292 [basic.rememberScrollBarAdapter]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:147 [basic.rememberSwipeActionItemState]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:222 [basic.rememberSwipeActionItemState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:92 [basic.rememberSwipeActionItemState]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:168 [basic.rememberSwipeActionItemState]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:49 [basic.rememberTopAppBarSearchState]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:50 [blur.Backdrop]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:65 [blur.Backdrop]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:32 [blur.LayerBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:36 [blur.LayerBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:84 [blur.LayerBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:306 [blur.LayerBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:116 [blur.MaterialBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:117 [blur.MaterialBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:118 [blur.MaterialBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:119 [blur.MaterialBlendMode]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:37 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:28 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:64 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:86 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:22 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1134 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1154 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:90 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:85 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:187 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:232 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:281 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:399 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:437 [blur.MaterialBlurDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:91 [blur.MaterialBlurStyle]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:111 [blur.MaterialBlurStyle]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:320 [blur.TopAppBarGlow]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:103 [blur.ViewBlurStyle]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:37 [blur.isRuntimeShaderSupported]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:51 [blur.isRuntimeShaderSupported]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:66 [blur.isRuntimeShaderSupported]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:93 [blur.isRuntimeShaderSupported]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:39 [blur.rememberLayerBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:140 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:161 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:167 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:174 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:182 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:200 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:104 [effect.LocalMaterialBackdrop]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:195 [effect.LocalPopupMaterialBlur]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:50 [effect.MaterialBackdropProvider]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:54 [effect.MaterialBackdropProvider]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:103 [effect.MaterialBackdropSpec]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:116 [effect.MaterialBlurBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:117 [effect.MaterialBlurBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:118 [effect.MaterialBlurBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:119 [effect.MaterialBlurBlendMode]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:65 [effect.MaterialBlurProvider]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:69 [effect.MaterialBlurProvider]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:111 [effect.MaterialBlurSpec]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:335 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:487 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:494 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:65 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:178 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:194 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:195 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:196 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:102 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt:288 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:60 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:61 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:62 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:63 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:78 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:95 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:117 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:252 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:299 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:307 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:313 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:133 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:448 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:641 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:652 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:663 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:668 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:934 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:59 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:101 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:80 [icon.COUIIcons]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:53 [icon.extended.Delete]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:53 [icon.extended.Home]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:77 [icon.extended.Pause]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:143 [icon.extended.Pause]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:77 [icon.extended.Play]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:143 [icon.extended.Play]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:56 [icon.extended.Settings]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:1 [interfaces.ExperimentalScrollBarApi]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:69 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:40 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:46 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1143 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1164 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:185 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:113 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:210 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:256 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:311 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:420 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:464 [layout.DialogButtonBar]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:70 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:71 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:38 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:43 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:48 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:33 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:34 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1144 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1145 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1146 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1166 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:186 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:187 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:114 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:115 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:211 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:212 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:257 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:258 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:312 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:313 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:421 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:422 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:465 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:466 [layout.DialogButtonBarAction]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:41 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:32 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:68 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:90 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:28 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1138 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1158 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:101 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:93 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:194 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:239 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:290 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:405 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:443 [layout.DialogDefaults]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:71 [layout.ListDialogItem]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:261 [nav.core.NavDisplay]
main/java/io/nekohasekai/sagernet/coui/Route.kt:8 [nav.core.NavKey]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:149 [nav.core.rememberNavController]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:38 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:29 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1135 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1155 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:98 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:90 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:191 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:236 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:287 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:402 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:440 [overlay.OverlayDialog]
main/java/io/nekohasekai/sagernet/coui/ImportUrlDialog.kt:23 [overlay.OverlayInputDialog]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:65 [overlay.OverlayListDialog]
main/java/io/nekohasekai/sagernet/coui/CouiDialogs.kt:87 [overlay.OverlaySecurityDialog]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:679 [preference.ActivityDialogPreference]
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:40 [preference.AppInfoPreference]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:51 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:127 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:155 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:165 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:179 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:207 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:117 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:374 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:158 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:188 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:176 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:298 [preference.ArrowPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:262 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:272 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:398 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:408 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:425 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:432 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:441 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:450 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:458 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:467 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:477 [preference.ButtonPreference]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:146 [preference.CheckboxPreference]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:232 [preference.CheckboxPreference]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:158 [preference.CheckboxPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:43 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:103 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:297 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:298 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:303 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:415 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:307 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:315 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:324 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:335 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:374 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:449 [preference.InputPreference]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:676 [preference.ListPreferenceEntry]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:677 [preference.ListPreferenceEntry]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:710 [preference.ListPreferenceEntry]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1114 [preference.ListPreferenceEntry]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:155 [preference.ListPreferenceEntry]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:38 [preference.LoadInstallProgressPreference]
main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt:46 [preference.LoadInstallProgressPreference]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:128 [preference.LoadInstallProgressPreference]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:100 [preference.LoadInstallProgressPreference]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:708 [preference.MultiSelectListPreference]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1113 [preference.MultiSelectListPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:163 [preference.MultiSelectListPreference]
main/java/io/nekohasekai/sagernet/coui/AboutPage.kt:53 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:80 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:124 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:137 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:33 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/BackupPage.kt:46 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:70 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:51 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:611 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:644 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:88 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:137 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:138 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/HomePage.kt:164 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:181 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:212 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:225 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:67 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:200 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:458 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RawJsonEditorPage.kt:174 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:565 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:600 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RouteEditPage.kt:1027 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:81 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:112 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:119 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/SettingsTabPage.kt:125 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:122 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:158 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/UpdatePage.kt:40 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/VpnAuthPage.kt:282 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:271 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/WebDavPage.kt:327 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:135 [preference.PreferenceCategory]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:73 [preference.RadioButtonPreference]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:236 [preference.RadioButtonPreference]
main/java/io/nekohasekai/sagernet/coui/RouteProfilesPage.kt:87 [preference.RadioButtonPreference]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:86 [preference.SlideSelectPreference]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:222 [preference.SlideSelectPreference]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:227 [preference.SlideSelectPreference]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:75 [preference.StatusSwitchingPreference]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:148 [preference.StatusSwitchingPreference]
main/java/io/nekohasekai/sagernet/coui/AddSubscriptionDialog.kt:61 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:94 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:102 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/AppearancePage.kt:154 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/AppPickerPage.kt:127 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:78 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:87 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/DiagnosticsPage.kt:95 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:154 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:166 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/PerAppPage.kt:186 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:483 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/SettingRowWidgets.kt:348 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:200 [preference.SwitchPreference]
main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt:186 [preference.SwitchWithDividerPreference]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:38 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/CouiBlur.kt:97 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/CouiButtons.kt:30 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:316 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:106 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:141 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/GraphsPage.kt:142 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/GroupEditPage.kt:476 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/GroupsPage.kt:146 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:127 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:160 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/HomeCards.kt:211 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:96 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:97 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/LogsPage.kt:98 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:47 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:124 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/MainShell.kt:181 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/ProfileSelectPage.kt:74 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:221 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/ProfilesPage.kt:226 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/ProtocolEditorPage.kt:292 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/RuleSetPicker.kt:122 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/SubscriptionQueueRow.kt:91 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/SubscriptionsPage.kt:167 [theme.COUITheme]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:68 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:69 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:70 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:71 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:72 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:73 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:74 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/CouiAppearance.kt:80 [theme.ColorSchemeMode]
main/java/io/nekohasekai/sagernet/coui/MainActivity.kt:123 [theme.ThemeController]
main/java/io/nekohasekai/sagernet/coui/CouiPage.kt:269 [utils.rememberCOUIFlingBehavior]
```

说明：使用点按「该文件 import 了该符号」的范围统计，同名标识符可能与宿主自有类型重名（如 `Card`、`Text`、`Icon`），计数应视为上界。

## 附：下游文档（t28 集成）

- 上游取证：`docs/design/coui-kit-evidence.md`（t9）
- 方案与决策：`docs/design/coui-kit-decision.md`（t10 起）
- 核验：`docs/design/coui-kit-verification-report.md`（t17）
- OpenSpec 变更：`openspec/changes/coui-kit-migration/`（proposal / design / tasks / 3 个 delta spec）
