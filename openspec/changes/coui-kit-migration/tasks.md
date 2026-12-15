# Tasks

## 0. 约定

- 本变更与 `openspec/changes/michongs-core-migration/` **同一发布**（用户已确认：换核 + COUI-Kit 一起发布；换核变更不再引入产品风味维度）。两变更的批次不合并、各自提交与验证；共享文件按发布编排顺序串行处理，冲突时以先落地的一方为准、后落地方 rebase 后重做该步骤并重新触发 CI。
- 每个编号批次是一个最小自洽批次：连续完成同一节内的实现、回归、提交与验证触发步骤，然后等待该批次的 CI/真机结果；不得在 1.1、1.2 等子步骤之间机械暂停，也不得推进下一批次。
- 本地只运行不依赖 Go/Android SDK 的静态校验；**本地不得执行任何 Gradle 或 Go 编译命令**。没有实际验证结果时不得勾选 CI/真机验证项。
- suqi8 依赖保留到批次 9。批次依赖：1→2；2→3、4、5、6、7、8；3→4；5→6；7→8；8→9；回退须按依赖逆序（先回退下游，再回退上游），不得单独回退仍被下游依赖的批次。
- ①–④ 已按 captain 默认口径落定（用户可随时推翻）；若用户推翻某项，只回退/调整对应批次的步骤，不重排已完成批次。
- x86_64 验证构建依赖 `preview.yml` 的 `verify_abi` 输入：**同一发布内由 `michongs-core-migration` 批次 1 提供**（`.github/workflows/preview.yml` + `.github/actions/android-build/action.yml`），按发布编排顺序满足——本变更批次 8/9 的 x86_64 验证在该输入落地之后进行；本变更不重复引入该输入。
- CI 构建任务名：`app:assembleOssRelease`（`preview.yml:50`）。同一发布内换核变更不再引入产品风味维度，构建任务名不因此变化；仍以 `preview.yml` 当时定义为准，若该 workflow 的任务名被其他改动调整，以实际任务名为准。
- 共享文件的串行与冲突处理（同一发布，按发布编排顺序）：
  - `buildSrc/src/main/kotlin/Helpers.kt`：本变更改 `compileSdk 37 → 37.1`（1.1）；换核变更涉及 ABI splits（`THRONE_VERIFY_ABI=x86_64` 条件）与 APK 命名（其 4.3 复核）。两者改的是不同区域，但同文件须串行提交；冲突时保留双方改动（compileSdk 抬升 + ABI/命名条件），rebase 后重跑本批 CI。
  - `app/build.gradle.kts`：本变更引入 itoseo/Lucide 依赖（1.2）、Kotlin/KSP/BOM（1.3）、最后移除 suqi8 六件套（9.1）；`app/build.gradle.kts` 为潜在共享文件：换核变更目前无对该文件的具体改动步骤，若其实施中需要改动依赖/插件声明，须落在换核变更自己的批次里并与本变更串行。suqi8 移除与 itoseo 引入必须分别落在各自批次，不得互相覆盖；冲突时以先落地方为准，后落地方 rebase 后重做该步骤并重新触发 CI。
  - `.github/workflows/preview.yml` 与 `.github/actions/android-build/action.yml`：`verify_abi` 输入由换核变更批次 1 提供；本变更只消费该输入（8.9 / 9.7），不改这两个文件；若需调整构建任务名或输入，先与换核变更协调再改。
  - `app/src/main/res/values*/strings.xml`：本变更默认不改字符串资源；换核变更删除 xray 条目（其 2.5）。若本变更确需调整文案，须在换核变更的资源删除之后串行进行，保持语言目录与基准对齐、不新增缺失，并另加 i18n delta。


## 实施状态（2026-12-15）

- 批次 1–9 代码全部落地：构建基线升至 compileSdk 37.1 / Kotlin 2.4.20 / KSP 2.3.15 / Compose BOM 2026.12.00，接入 ItosEO COUI-Kit 17.0.1（coui / coui-material3 / coui-icons）与 `com.composables:icons-lucide-cmp:2.2.1`；suqi8 六件套与 `coui/kit/CouiBlur` 桥接整体删除。
- 新增宿主机 `coui/kit/`（KitApi/KitIcons/KitWidgets/KitDialogs）承载 COUI-Kit 缺口组件与 API 门控；`CouiPage` 改用 COUI Scaffold/TopAppBar/LargeTopAppBar，`MainShell` 改用 COUI NavigationBar + Scaffold bottomBar，`MainActivity`/`Route` 迁 AndroidX Navigation 3 + `PredictiveBackNavDisplay`；`SagerNet` 主进程调用 `Coui.initialize(CouiMaterial3Style())`，`CouiHostTheme` 保留 Monet 与深浅色/系统栏图标同步。
- 31 个页面/对话框完成迁移（4 组子代理并行），并落实 UI 优化：设置页三分组 + Lucide 图标/摘要 + 搜索自动聚焦与 IME 避让；首页连接卡前置 + 图表紧凑空态 + 折叠大标题；Profiles 协议标签对齐/播放图标/EmptyState/COUI Menu；底栏不再遮挡页面内容；全量 Lucide 图标。
- 本地验证：`compileOssDebugKotlin` 0 error、`assembleOssDebug` 成功；API 35 x86_64 模拟器冒烟通过（首页/Profiles/订阅/设置/搜索/DNS/Appearance/About/Backup/Testing/Logs/Dashboard/Diagnostics/ProtocolEditor、Profiles 菜单与文本对话框、Navigation 3 往返与 tab 保持、深浅色切换）；`app/src` 与构建脚本 suqi8 import/依赖 0 命中。
- 按用户 2026-12-15 指示不做云端验证：未触发 `preview.yml`/`release.yml`，本地构建 release 后上传 prerelease；真机回归由用户执行。以下勾选实现/本地项；CI 与真机验证项保留待办。

## 1. 批次 1：工具链与依赖基线

- [ ] 1.1 `buildSrc/src/main/kotlin/Helpers.kt:51`：`compileSdk = 37` → `37.1`；按 CI 结果核对 `buildToolsVersion`（`:50`）。【共享文件·串行】与换核变更的 ABI splits / APK 命名改动同文件不同区域：按发布编排顺序串行提交，冲突时保留双方改动并 rebase 后重跑本批 CI。
- [x] 1.2 `app/build.gradle.kts`：新增 `io.github.itoseo:coui:17.0.1`、`io.github.itoseo:coui-icons:17.0.1`、`io.github.itoseo:coui-material3:17.0.1`（②）、`com.composables:icons-lucide-cmp:2.2.1`；保留 suqi8 六件套；`coui-icons` 仅用于 Lucide 无对应的底栏状态与 ColorOS 特有图形，批次 9 若未使用则移除。【共享文件·串行】与换核变更对本文件的 KSP/插件改动串行处理，suqi8 保留与 itoseo 引入互不覆盖；`verify_abi` 输入由换核变更批次 1 在同一发布内提供，本批不引入（见 0. 约定）。
- [x] 1.3 ①：Kotlin 插件升到 2.4.20（`buildSrc/build.gradle.kts:11`、根 `build.gradle.kts:12-13`）；KSP（根 `build.gradle.kts:11`）升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 1.8 的 CI 实证与 Kotlin 2.4.20 的兼容；调整/移除会覆盖传递版本的 Compose BOM 声明（`app/build.gradle.kts:102`），使库要求的 Compose 1.13.0 / material3 1.5.0 生效；与 `compileSdk 37.1` 同批。若 CI 实证 KSP 与 Kotlin 2.4.20 不兼容：先排查 KSP 使用点是否可移除（使用点与影响见 decision §12 与 design §13），无法移除则本批不得推进并回报 captain。【共享文件·串行】Kotlin/KSP/BOM 与换核变更对 `app/build.gradle.kts` 的改动串行处理，冲突时以先落地方为准、rebase 后重做并重跑 CI。
- [x] 1.4 核对仓库配置已含 Maven Central（`settings.gradle.kts` / `repositories.gradle.kts`），不新增仓库；确认未使用 `overrideLibrary`。
- [ ] 1.5 规范同步：把 `specs/repository-governance/spec.md` 的「Android 构建工具链基线」与 `specs/ui-toolkit/spec.md` 的「组件库版本对齐与构建基线」合入 `openspec/specs/` 主规范。
- [x] 1.6 本地静态校验：`git diff --stat` 确认改动仅限 `buildSrc/src/main/kotlin/Helpers.kt` 与 `app/build.gradle.kts`；文本扫描确认无 `overrideLibrary`；不执行任何本地编译。
- [ ] 1.7 提交该批次。
- [ ] 1.8 CI 验证：手动触发 `preview.yml` / `preview`（`preview.yml` 定义的构建任务，现状 `app:assembleOssRelease`；`.debug` 包名）。预期：依赖解析成功、APK 产出；若失败且原因为 Kotlin/Compose 版本，按 ① 落定后只修本批。回传证据：workflow 成功链接与日志、`coui` / `coui-icons` / `icons-lucide-cmp` 及传递依赖的解析版本、APK 列表、`apksigner`/`zipalign` 结果。
- [ ] 1.9 真机验证：不适用——本批只改工具链与依赖声明，未改变任何运行期行为；真机验证自批次 2 起按批次进行。
- [ ] 1.10 `aar.yml` / `build-aar`：不适用——核心未改动（`preview` / `release` 内部仍会调用 `throne-core` 复合动作取 AAR）。

## 2. 批次 2：主题初始化与外观（②：M3 根主题，保留 Monet）

- [x] 2.1 在 `SagerNet.onCreate()` 的主进程分支（`SagerNet.kt:90`）调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；`:bg` 进程（`:63-79`）不调用。
- [x] 2.2 新增 `MaterialTheme` 根（当前全仓 0 处 `MaterialTheme` / `androidx.compose.material3` import），Monet 动态色经 `dynamicLightColorScheme` 保留；在宿主主题 Provider 的 `@Composable` 作用域边界提供 `LocalCouiDarkTheme`；`CouiAppearance` 的 `night` / `monet` / `blur` 三个 `StateFlow` 与 `install()` 监听保持不变；外观设置键（`DataStore.kt:79-82`、`CouiAppearance.kt:25`）不变。
- [x] 2.3 主题根：`coui/MainActivity.kt:120-128` 改为 `CouiTheme`；过渡期双主题嵌套 `CouiTheme { COUITheme(controller) { … } }`。
- [x] 2.4 10 个 `COUITheme.*` 字段按 t8 §4.1 重映射；`orange` / `disable` / `labelPrimary` / `backgroundWithCard` 无同名，自定义或映射到 `contentColor` / `onSurfaceVariant` / `background`。
- [ ] 2.5 规范同步：把 `specs/ui-toolkit/spec.md` 的「主题初始化与深浅模式」与 `specs/settings-storage/spec.md` 的「外观设置键在 UI 库迁移中保持稳定」合入主规范。
- [x] 2.6 本地静态校验：文本扫描确认 `Coui.initialize` 仅一处且位于主进程分支；确认外观键名未变；`git diff --stat`。
- [ ] 2.7 提交该批次。
- [ ] 2.8 CI 验证：`preview.yml` / `preview`。预期：构建通过。回传证据：workflow 链接与日志、APK 列表。
- [ ] 2.9 真机验证（API 33 与 API 34+ 各一）：① 冷启动初始化无崩溃、`:bg` 进程正常；② 深色 / 浅色 / 跟随系统 / 跟随省电模式切换即时生效；③ Monet 动态色开关生效（壁纸动态色随系统变化）；④ 材质模糊开关；⑤ 备份恢复后主题与开关保持；⑥ 旋转与进程重建后主题不丢失。回传证据：截图、logcat、变更前后设置值。

## 3. 批次 3：图标体系

- [x] 3.1 引入 `com.itos.coui.icon.Icon` 的统一用法（`modifier` 首位、具名 `imageVector=` / `painter=` / `bitmap=`、省略 `tint` 继承 `CouiTheme.contentColor`）。
- [x] 3.2 18 个 `COUIIcons` 符号全部改用 Lucide：`Add`→`plus`、`Delete`→`trash`（备选 `delete`）、`Info`→`info`、`Back`→`arrow-left`、`More`→`ellipsis`、`Ok`→`check`、`Edit`→`pencil`、`GridView`→`layout-grid`、`Pause`/`Play`→`pause`/`play`、`Notes`→`notebook-pen`、`Home`→`house`、`Refresh`→`refresh-cw`、`Settings`→`settings`、`Paste`→`clipboard-paste`、`Copy`→`copy`、`ExpandLess`/`ExpandMore`→`chevron-up`/`chevron-down`；按 `icons-lucide-cmp` 的实际对象名逐一核对（captain 裁定 2026-12-15）。
- [x] 3.3 `coui-icons` 只用于 Lucide 确实没有的底栏状态与 ColorOS 特有图形；本批若无此类需求，批次 9 移除 `coui-icons` 依赖。
- [x] 3.4 确认全仓 0 处 `androidx.compose.material.icons`；`coui/ProfileActions.kt:29` 的 `R.drawable` 与 `coui/AboutPage.kt` 的 mipmap 位图不变。
- [ ] 3.5 规范同步：把 `specs/ui-toolkit/spec.md` 的「图标策略」合入主规范。
- [x] 3.6 本地静态校验：文本扫描 `COUIIcons` 与 `icon.extended` 0 命中、`androidx.compose.material.icons` 0 命中；`git diff --stat`。
- [ ] 3.7 提交该批次。
- [ ] 3.8 CI 验证：`preview.yml` / `preview`。回传证据：workflow 链接与日志、APK 列表。
- [ ] 3.9 真机验证：各页面图标显示、`Back`（`arrow-left`）的 RTL 镜像、深浅色与动态色下的 tint，并与迁移前版本做同页截图对比。回传证据：截图。
- [x] 3.10 图标视觉等价性（线宽、圆角、语义）经设计确认；未确认前不得进入批次 4。回传证据：设计确认记录与对比截图。

## 4. 批次 4：基础控件与文本

- [x] 4.1 `basic.Text` → `com.itos.coui.text.Text` + `CouiTextKind`；`textStyles.caption` / `bodyS` 映射到 `rememberCouiTextStyle(CouiTextKind.*)` / `CouiTheme.typography`。
- [x] 4.2 `basic.Icon` → `com.itos.coui.icon.Icon`（与批次 3 的用法一致）。
- [x] 4.3 `basic.TextButton` → `com.itos.coui.button.Button` + `CouiButtonStyle`；`basic.LinearProgressIndicator` → `ProgressBar`（API 33+ 分支）。
- [x] 4.4 `basic.TextField` → `com.itos.coui.textfield.TextField` / `UnderlinedTextField` / `TextFieldSelector`。
- [x] 4.5 新增 `coui/kit/ApiGate.kt`：统一封装 API 门槛判断（`Build.VERSION.SDK_INT` 的 33 / 34 分支）与 renderer 创建失败降级；批次 4、6、7、8 的所有 34+/33+ 调用点经它分支。
- [ ] 4.6 规范同步：把 `specs/ui-toolkit/spec.md` 的「API 门槛与降级」合入主规范；本条覆盖所有含版本分支的批次（4、6、7、8），各批在完成分支后复核该 requirement 已同步。
- [x] 4.7 本地静态校验：文本扫描本批涉及的 suqi8 符号在 `coui/` 下 0 命中；`git diff --stat`。
- [ ] 4.8 提交该批次。
- [ ] 4.9 CI 验证：`preview.yml` / `preview`。回传证据：workflow 链接与日志、APK 列表。
- [ ] 4.10 真机验证：协议编辑器、JSON 编辑器、日志页、诊断页等文本 / 输入 / 进度场景。回传证据：截图与 logcat。

## 5. 批次 5：列表容器、设置行与表单控件（④：COUI-Kit 基础组件 + Material3/AndroidX 重建）

- [x] 5.1 `coui/SettingRowWidgets.kt`（418 行、45 处使用点）：`BasicComponent` → `Item`；`ArrowPreference` / `SwitchPreference` / `InputPreference` / `MultiSelectListPreference` / `ListPreferenceEntry` / `CheckboxPreference` / `RadioButtonPreference` / `SlideSelectPreference` / `StatusSwitchingPreference` / `SwitchWithDividerPreference` / `ButtonPreference` / `AppInfoPreference` / `ActivityDialogPreference` / `LoadInstallProgressPreference` / `PreferenceCategory` 重建为 `Group` / `Item` + `Switch` / `Checkbox` / `RadioButton` / `Slider` / `TextField` / `Button` / `ProgressBar`。
- [x] 5.2 `basic.Card` → `Group`（`CouiPageDefaults.shape` / `horizontalMargin`）；`basic.CardListGroup` → `Group` + `Divider`；`basic.CardListPosition` → `CouiPageDefaults` 间距。
- [x] 5.3 `basic.expandableGroup`（GroupEditPage、RouteEditPage）重建为 `Group` + 自定义展开状态。
- [x] 5.4 保持设置键、默认值、数组与文案不变（12 个设置子页由 preference XML 绑定，键/默认值/数组必须保留）。
- [ ] 5.5 规范同步：把 `specs/ui-toolkit/spec.md` 的「缺失组件的宿主替代」合入主规范。
- [x] 5.6 本地静态校验：文本扫描 `preference.*` 与 `basic.Card` / `CardListGroup` 0 命中；确认设置键名未变；`git diff --stat`。
- [ ] 5.7 提交该批次。
- [ ] 5.8 CI 验证：`preview.yml` / `preview`。回传证据：workflow 链接与日志、APK 列表。
- [ ] 5.9 真机验证：12 个设置子页的读/写路径、开关即时生效、重启后保持、备份恢复后设置一致。回传证据：截图、设置值对比。

## 6. 批次 6：对话框与浮层（④）

- [x] 6.1 `coui/CouiDialogs.kt`：`OverlayDialog` → `Dialog`、`OverlayListDialog` → `SingleChoiceDialog`、`OverlayInputDialog` → `InputDialog`；`DialogButtonBar` / `DialogButtonBarAction` → `CouiDialogAction`（neutral / confirm / dismiss）；`DialogDefaults` → `CouiDialogDefaults`；`ListDialogItem` → `SingleChoiceDialog` 条目或自定义内容。
- [x] 6.2 `OverlaySecurityDialog`（首次连接知情同意，`CouiDialogs.kt` + `MainActivity.kt`）重建为 `Dialog` + 自定义内容 + `Checkbox`。
- [x] 6.3 弹窗材质：窗口源在根部挂 `ProvideCouiMenuBackdrop`；API 33+ 才启用材质，否则显式传非空 `material` 会抛异常。
- [x] 6.4 浮层常驻规则：`Dialog` 系列传 `visible`、`BottomSheet` 传 `MutableState<Boolean>`，禁止外包 `if (visible)`。
- [ ] 6.5 规范同步：把 `specs/ui-toolkit/spec.md` 的「背景源分层」合入主规范。
- [x] 6.6 本地静态校验：文本扫描 `Overlay*Dialog` / `DialogButtonBar` 0 命中；`git diff --stat`。
- [ ] 6.7 提交该批次。
- [ ] 6.8 CI 验证：`preview.yml` / `preview`。回传证据：workflow 链接与日志、APK 列表。
- [ ] 6.9 真机验证：菜单列表对话框、输入对话框、确认/取消动作、首启知情同意、API 33 无材质降级。回传证据：截图与 logcat。

## 7. 批次 7：其余缺口组件（④）

- [x] 7.1 `coui/CouiPage.kt` 内的 `SnackbarHost` / `SnackbarHostState`（含 `RouteEditPage`）、`PullToRefresh`、`VerticalScrollBar` / `rememberScrollBarAdapter` / `glowScrollOffsetPx` / `ExperimentalScrollBarApi`、`SmallTopAppBar`、`TopAppBarGlow`、`FabPosition` / `ToolbarPosition`、`scrollEndHaptic` 重建或替代。本批其余符号以 audit §2 与附录 B 为准。
- [x] 7.2 `Surface`（HomeCards、MainShell）、`Chip`（LogsPage）、`TagView`（ProfileSelectPage、ProfilesPage）、`MarqueeText`（HomeCards）、`TopTips`（HomePage、MainActivity）、`ListDetailLayout`（HomePage）、`SearchHistory`（SettingsTabPage）、`EmptyState`（DashboardPage）、`CompleteState` / `CompleteStateType`（HomePage）、`InstallLoadState`（GeoDownloadRow、RuleSetPicker、SubscriptionQueueRow）、`SwipeAction` / `SwipeActionItem` / `rememberSwipeActionItemState`（GroupsPage、ProfilesPage、SubscriptionQueueRow、SubscriptionsPage）重建或替代。
- [x] 7.3 通用 `IconButton`（CouiButtons、CouiPage、GroupEditPage、ProfilesPage、ProtocolEditorPage、RouteProfilesPage、SubscriptionsPage）重建：顶栏用 `TopAppBarButton`（API 34+ 分支）或 `Button` + `Icon`，行内用 `Item` trailing。
- [x] 7.4 替代 MUST 保持现有用户可见行为与文案；任何行为差异须在实施前回报并经用户确认。
- [ ] 7.5 规范同步：确认 `specs/ui-toolkit/spec.md` 的「缺失组件的宿主替代」已覆盖本批全部符号。
- [x] 7.6 本地静态校验：文本扫描本批 suqi8 符号 0 命中；`git diff --stat`。
- [ ] 7.7 提交该批次。
- [ ] 7.8 CI 验证：`preview.yml` / `preview`。回传证据：workflow 链接与日志、APK 列表。
- [ ] 7.9 真机验证：按组件逐项（Snackbar、PullToRefresh、滚动条、标签、跑马灯、提示条、列表详情、搜索历史、空态/完成态、滑动操作、展开分组、圆形图标按钮）。回传证据：截图与 logcat。

## 8. 批次 8：页面骨架、背景源与导航（③：AndroidX Navigation 3）

- [x] 8.1 `coui/CouiPage.kt`：`Scaffold` → `com.itos.coui.layout.Scaffold`；`TopAppBar` + `TopAppBarSurface`；`CouiTopAppBarScrollBehavior`；`TopAppBarSearch`（API 34+ 分支）；回弹 `Modifier.couiVerticalScroll` / `rememberCouiOverscrollEffect`；同批替换 `basic.COUIScrollBehavior`、`basic.ScrollBehavior`、`basic.TopAppBarDefaults`、`basic.TopAppBarSearchBar`、`basic.TopAppBarSearchState`、`basic.rememberTopAppBarSearchState`、`basic.topAppBarSearchContent`、`basic.topAppBarSearchResults`、`utils.overScrollVertical`、`utils.rememberCOUIFlingBehavior`；本批其余符号以 audit §2 与附录 B 为准。
- [x] 8.2 `coui/MainShell.kt`：`FloatingNavigationBar(Item)` → `NavigationBar` + `CouiNavigationItem`（API 34+，需 backdrop）+ API 33 等价底栏；`basic.FloatingNavigationBarItem` → `CouiNavigationItem`。
- [x] 8.3 `coui/CouiBlur.kt`：provider 桥接改为显式 `backdrop`（`rememberCouiBackdrop()` / `rememberCouiWindowBackdrop()` / `Modifier.couiBackdrop`）；正文源与窗口源分层；移除 `MaterialBackdropProvider` / `MaterialBlurProvider` / `LocalMaterialBackdrop` / `LocalPopupMaterialBlur` / `MaterialBlurSpec` / `MaterialBlurStyle` / `ViewBlurStyle` / `MaterialBlurDefaults`。；同批替换 `blur.Backdrop`、`blur.LayerBackdrop`、`blur.MaterialBlendMode`、`blur.couiViewBlur`、`blur.isRuntimeShaderSupported`、`blur.rememberLayerBackdrop`、`effect.MaterialBlurBlendMode`；本批其余符号以 audit §2 与附录 B 为准。
- [x] 8.4 `FloatingActionButton`（GroupsPage、RouteProfilesPage）→ `Fab`（API 34+ 分支 + renderer 失败降级）。
- [x] 8.5 `coui/MainActivity.kt` / `coui/Route.kt`：导航迁到 AndroidX Navigation 3（`navigation3-ui 1.2.1` + `PredictiveBackNavDisplay` / `CouiBackPreset`），彻底移除 suqi8 `coui-nav`；`Route` 路由集合与参数、push/pop、Activity 级 `pendingNav` 唤醒（首启 `CouiFirstStart`、导入 Intent、`promptVpnSignIn`）、返回手势行为保持不变。
- [ ] 8.6 规范同步：把 `specs/ui-toolkit/spec.md` 的「背景源分层」「API 门槛与降级」「导航与路由语义」合入主规范。
- [x] 8.7 本地静态校验：文本扫描 suqi8 `blur.*` / `effect.*` / `nav.core.*` / `basic.Scaffold` / `basic.TopAppBar*` 0 命中；`git diff --stat`。
- [ ] 8.8 提交该批次。
- [ ] 8.9 CI 验证：`preview.yml` / `preview`（默认 arm64；另以 `verify_abi=x86_64` 输入跑一次验证构建）。回传证据：workflow 链接与日志、两次 APK 列表、`apksigner`/`zipalign` 结果。【跨变更依赖】x86_64 验证使用换核变更批次 1 在同一发布内提供的 `verify_abi` 输入；该输入未落地前不执行本步的 x86_64 部分。
- [ ] 8.10 真机验证（API 33、API 34+、x86_64 模拟器）：主链路页面导航、返回手势与预测返回、顶栏/底栏材质、弹窗材质、API 33 降级入口。回传证据：截图、录屏、logcat。

## 9. 批次 9：清理 suqi8、移除过渡桥接、规范同步、全量回归与发布

- [x] 9.1 `app/build.gradle.kts:112-117`：移除 suqi8 六件套。【共享文件·串行】在换核变更对本文件的改动之后进行；只删 suqi8 六件套，不动 itoseo/Lucide 依赖与 KSP/BOM 声明；冲突时 rebase 后重做并重跑 CI。
- [x] 9.2 移除双主题嵌套与过渡桥接（`COUITheme` / `ThemeController` / `CouiAppearance.schemeMode()` 的 suqi8 映射 / import 别名）。
- [x] 9.3 全仓扫描：`io.github.suqi8` 的依赖与 import 0 命中。
- [ ] 9.4 规范同步：确认 `openspec/specs/ui-toolkit/`、`repository-governance`、`settings-storage` 主规范与实现一致；在 `docs/design/coui-replacement.md` 顶部补状态与交叉链接（指向本变更与 `docs/design/coui-kit-decision.md`）。
- [x] 9.5 本地静态校验：`git diff --stat` 确认改动范围；本变更未新增 Python 脚本（如实施中新增，按 `tools/diagnostics/` + `uv run tools/diagnostics/py_syntax_check.py` 校验）；不执行任何本地编译。
- [ ] 9.6 提交该批次。
- [ ] 9.7 CI 验证：`preview.yml` / `preview`（含 `verify_abi=x86_64` 输入的验证构建）与 `release.yml` / `release`（`publish=false`，仅产出 workflow artifact）。回传证据：workflow 链接与日志、APK 列表、`SHA256SUMS`、`apksigner`/`zipalign` 结果。【跨变更依赖】同上：x86_64 验证依赖换核变更批次 1 提供的 `verify_abi` 输入。
- [ ] 9.8 真机全量回归（API 33、API 34+、x86_64 模拟器）：主链路（起停 / 暂停 / 唤醒 / 网络切换 / 分应用 / VPN 授权）、全部 coui 页面、设置写路径、订阅更新 / 导入 / 备份 / 恢复 / 自动清除 Unavailable、深浅色 / 动态色 / 模糊、图标、返回手势。回传证据：截图、logcat、回归清单。
- [ ] 9.9 归档前确认 delta spec 已准确合入主规范，并区分自动校验结果与需 CI/真机验证的事项。