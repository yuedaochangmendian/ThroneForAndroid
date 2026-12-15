# Design

## 1. 背景与目标

把 App 的 Compose UI 组件库从 suqi8 COUI `2.1.0` 换成 ItosEO/COUI-Kit `17.0.1`，图标改为 Lucide 优先、`coui-icons` 兜底。设计目标：

- 迁移按可独立审查与验证的批次推进，回退按批次依赖逆序进行；suqi8 依赖保留到最后一个批次。
- 按已定口径（② 保留 Monet 动态色、④ 保持现有行为），不改变用户可见行为、文案、设置键、路由语义与备份格式。
- 所有编译与运行结论来自 GitHub Actions 与真机；本地只做静态校验。

详细取证见 `docs/design/coui-kit-migration-audit.md`（t8）与 `docs/design/coui-kit-evidence.md`（t9），决策与 ①–④ 落定口径见 `docs/design/coui-kit-decision.md`（t10/t16）。

## 2. 依赖与版本

```kotlin
// app/build.gradle.kts（示意；版本以 17.0.1 为准，三件套同版本）
implementation("io.github.itoseo:coui:17.0.1")
implementation("io.github.itoseo:coui-icons:17.0.1")
implementation("io.github.itoseo:coui-material3:17.0.1") // ② 已定：M3 根主题
implementation("com.composables:icons-lucide-cmp:2.2.1")
```

- 过渡期保留 suqi8 六件套；同名符号（`Icon` / `Text` / `Button` / `Slider` / `Switch` / `Scaffold` / `TextField`）在混用文件里用 import 别名（如 `import com.itos.coui.icon.Icon as CouiIcon`）。
- Lucide 首选 `-cmp`（`ImageVector`，`Lucide.*`）；若其 JetBrains Compose `foundation 1.9.3` 与 androidx Compose 冲突（【CI 验证】），改用 `com.composables:icons-lucide-android:2.2.1`（`painterResource(R.drawable.lucide_*)`）。
- 最后一批移除 suqi8 六件套（`coui-squircle-android` 全仓 0 引用，可最先移除）。

## 3. 工具链

- `buildSrc/src/main/kotlin/Helpers.kt:51`：`compileSdk = 37` → `37.1`（用户已批准）。`buildToolsVersion`（`:50`）随 CI 结果核对。
- 禁止 `overrideLibrary`。
- **① 已定（captain 默认口径，用户可推翻）**：Kotlin 插件（`buildSrc/build.gradle.kts:11`、根 `build.gradle.kts:12-13`）升到 2.4.20；KSP（根 `build.gradle.kts:11`）升到可用最新版（当前 `2.3.15`，Maven Central 无 2.4.x）并由 CI 实证与 Kotlin 2.4.20 的兼容；调整/移除会覆盖传递版本的 Compose BOM 声明（`app/build.gradle.kts:102`），使库要求的 Compose `1.13.0` / `material3 1.5.0` 生效；与 `compileSdk 37.1` 同批，由 CI 实证。

## 4. 初始化与主题

- 初始化：`SagerNet.onCreate()` 中、**仅主进程**（`isMainProcess`，`SagerNet.kt:55,90`）且在创建任何 Compose UI 之前调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；库内部 `check(!initialized)`，重复调用会抛异常；`:bg` 进程不调用。
- 深浅模式：Throne 有独立夜间开关（`DataStore.nightTheme`、`NIGHT_AUTO_BATTERY`），必须在宿主主题 Provider 的 `@Composable` 作用域边界 `CompositionLocalProvider(LocalCouiDarkTheme provides darkTheme)`；未提供时库回退 `isSystemInDarkTheme()`。
- 主题根：把 `MainActivity.kt:120-128` 的 `COUITheme(controller = ThemeController(mode))` 换成 `CouiTheme`；过渡期采用**双主题嵌套** `CouiTheme { COUITheme(controller) { … } }`，未迁移组件继续读 suqi8 主题，最后一批移除 suqi8 主题。
- 颜色字段：10 个 `COUITheme.*` 字段按 t8 §4.1 重映射；`orange` / `disable` / `labelPrimary` / `backgroundWithCard` 无同名，需自定义或映射到 `contentColor` / `onSurfaceVariant` / `background`。
- 外观设置键保持：`appTheme` / `useSystemTheme` / `nightTheme` / `amoledTheme`（`DataStore.kt:79-82`）与 `couiMaterialBlur`（`CouiAppearance.kt:25`）。`CouiAppearance` 的三个 `StateFlow` 与 `install()` 监听保持不变，只替换 `schemeMode()` 的映射目标。
- **② 已定（captain 默认口径，用户可推翻）**：M3 路径——引入 `coui-material3`，新增 `MaterialTheme` 根，Monet 动态色经 `dynamicLightColorScheme` 保留；`CouiMaterial3Style()` 默认基于宿主 `primary` 生成 HCT 强调色。原生路径不采用（不读壁纸动态色，会使现有开关失效）。

## 5. 背景源与材质

- 正文源：顶栏、底栏、Fab、浮动工具栏、搜索、输入栏——COUI `Scaffold` 自动提供；第三方容器显式挂 `.couiBackdrop(backdrop)`。
- 窗口源：`Menu`、`Dialog`、`BottomSheet`——在根部挂 `ProvideCouiMenuBackdrop`。
- 禁止自采样。
- `coui/CouiBlur.kt` 整体重写：suqi8 的 `MaterialBackdropProvider` / `MaterialBlurProvider` / `LocalMaterialBackdrop` / `LocalPopupMaterialBlur` / `MaterialBlurSpec` 等 provider 桥接改为显式 `backdrop` 参数 + `rememberCouiBackdrop()` / `rememberCouiWindowBackdrop()` / `Modifier.couiBackdrop`；`CouiPage.kt`、`MainShell.kt` 协同改写。
- 材质门槛：`Dialog` / `BottomSheet` 材质需 API 33+ 且有窗口源；`RuntimeShader` 渐进模糊/轮廓光/融球 33+；浮动表面/玻璃面板 34+；显式传非空 `material` 而无窗口源会抛异常。
- 独立 renderer（`CouiFloatingRenderer` / `CouiMetaballRenderer` / `CouiShadowRenderer` / `CouiConicProgressRenderer`）不得跨节点共享；创建失败由宿主降级。

## 6. API 门槛与降级

- 仓库 `minSdk = 33`。API 34+ 组件：`NavigationBar`、`Fab`、`FloatingToolbar`、`TopAppBarButton` / `TopAppBarSearch`、`ChipTab` / `ChipTabRow`、`MessageInputBar`、带 `backdrop` 的 `Button` / `SegmentedControl`、浮动表面与玻璃面板；API 33+：`ProgressBar`、`RuntimeShader` 效果、弹窗与面板材质。
- 统一版本分支：在批次 4 新增 `coui/kit/ApiGate.kt`（tasks 4.5），封装 API 门槛判断与 renderer 创建失败降级；批次 4、6、7、8 的所有 34+/33+ 调用点经它分支；低版本提供宿主等价入口（普通底栏、非浮动顶栏按钮、非材质弹窗等）。
- `lint { checkAllWarnings = true; warningsAsErrors = true }`（`Helpers.kt:65-69`）下，版本分支未补齐可能直接失败【CI 验证】；不得用 suppress 掩盖真实门槛问题。
- 验证需 API 33 与 API 34+ 两类设备/模拟器；x86_64 模拟器包需 `THRONE_VERIFY_ABI=x86_64`。（`THRONE_VERIFY_ABI=x86_64` 依赖 `preview.yml` 的 `verify_abi` 输入：同一发布内由 `michongs-core-migration` 批次 1 提供，按发布编排顺序满足；本变更不重复引入）

## 7. 图标

- 映射：18 个 `COUIIcons` 符号全部改用 Lucide（`plus`、`trash`、`info`、`arrow-left`、`ellipsis`、`check`、`pencil`、`layout-grid`、`pause`、`play`、`notebook-pen`、`house`、`refresh-cw`、`settings`、`clipboard-paste`、`copy`、`chevron-up`、`chevron-down`）；`Delete` 取 `trash`（备选 `delete`）。`coui-icons` 只留给 Lucide 确实没有的底栏状态与 ColorOS 特有图形（captain 裁定 2026-12-15）。
- 渲染：`com.itos.coui.icon.Icon` 以 `modifier` 为首位参数，必须具名传 `imageVector=` / `painter=` / `bitmap=`；省略 `tint` 继承 `CouiTheme.contentColor`，`Color.Unspecified` 保留原色；位图需配 `Modifier.size`。
- Lucide 名称：17 个已按 `lucide-static` `tags.json` 核对存在（`plus`、`info`、`arrow-left`、`ellipsis`、`check`、`pencil`、`layout-grid`、`pause`、`play`、`notebook-pen`、`house`、`refresh-cw`、`settings`、`clipboard-paste`、`copy`、`chevron-up`、`chevron-down`）；`Delete` 取 `trash`（备选 `delete`）；实现时按 `icons-lucide-cmp` 的实际对象名逐一核对。
- 不引入 `androidx.compose.material.icons`；1 处 `R.drawable`（`ProfileActions.kt:29`）与 `AboutPage.kt` 的 mipmap 位图不变。
- 视觉等价性由批次 3 闭环：真机同页截图与迁移前版本对比，并由设计确认（tasks 3.9 / 3.10）。

## 8. 组件迁移分层

顺序：**叶子 → 容器 → 骨架 → 清理**。

1. 叶子（不依赖 backdrop）：`Text` / `Icon` / `Button` / `TextField` / `ProgressBar`，随后 `Switch` / `Checkbox` / `RadioButton` / `Slider` / `SegmentedControl` / 选择器。可在 suqi8 骨架内先替换。
2. 容器：`Card` → `Group`、`CardListGroup` → `Group` + `Divider`、preference 15 符号 → `Item` + 控件；对话框 `Overlay*Dialog` → `Dialog` 系列、`DialogButtonBar` → `CouiDialogAction`。
3. 骨架：`Scaffold` / `TopAppBar` / `NavigationBar` / `Fab` / 背景源 / 导航。必须在叶子与容器迁移完成后切换，避免「suqi8 `Scaffold` + COUI-Kit 材质组件」错配。
4. 清理：移除 suqi8 依赖、双主题嵌套与过渡桥接。

共享封装（`CouiBlur` / `CouiAppearance` / `CouiDialogs` / `CouiButtons` / `SettingRowWidgets` / `CouiPage` / `MainShell` / `MainActivity`）在各自所属批次重写；`SettingRowWidgets.kt`（418 行、45 处使用点）是最大单文件改写面。

## 9. 缺口组件的宿主替代（④ 已定）

- **已定（captain 默认口径，用户可推翻）**：用 COUI-Kit 基础组件 + Material 3 / AndroidX 重建，宿主在 `coui/kit/` 下自建（设置行、Snackbar、PullToRefresh、滚动条、TagView、MarqueeText、TopTips、ListDetailLayout、SearchHistory、空态/完成态、SwipeAction、expandableGroup、通用 IconButton、SmallTopAppBar、Surface、Chip、OverlaySecurityDialog），不保留任何 suqi8 artifact。
- 替代 MUST 保持现有用户可见行为与文案；任何行为差异 MUST 在实施前回报并经用户确认；`Route` 路由集合、设置键、备份格式不变。

## 10. 导航（③ 已定：AndroidX Navigation 3）

- **已定（captain 默认口径，用户可推翻）**：迁 AndroidX Navigation 3（`navigation3-ui 1.2.1` 已是核心库 API 依赖）+ `PredictiveBackNavDisplay` / `CouiBackPreset`；`Route` 保持 sealed interface，改为 Navigation 3 条目类型；`pendingNav` 语义保持；彻底移除 suqi8 `coui-nav`。
- 不采用：过渡期保留 suqi8 `coui-nav`（与「彻底换掉 suqi8」冲突）。
- 不采用：宿主自建最小栈（工作量与回归风险最高）。
- 不变量：`Route` 路由集合与参数、push/pop、Activity 级 `pendingNav` 唤醒（首启 `CouiFirstStart`、导入 Intent、`promptVpnSignIn`）、返回手势行为。

## 11. 过渡期共存规则

- suqi8 与 COUI-Kit 依赖共存；混用文件用 import 别名。
- 双主题嵌套直到清理批次。
- 每个批次结束后 App 必须仍可构建并保持既有行为。批次间存在依赖（1→2；2→3、4、5、6、7、8；3→4；5→6；7→8；8→9），回退必须按依赖逆序进行（先回退下游批次，再回退上游）；单独回退上游批次会使下游无法编译。
- 与 `openspec/changes/michongs-core-migration/` 同一发布（换核变更不再引入产品风味维度）：批次不合并、各自提交与验证；共享文件（`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`、`.github/workflows/preview.yml` 与 `.github/actions/android-build/action.yml`、`app/src/main/res/values*/strings.xml`、`README.md`）按发布编排顺序串行处理，冲突时以先落地方为准、后落地方 rebase 后重做该步骤并重新触发 CI（明细见 tasks 0. 约定）。

## 12. 验证策略

- CI：`preview.yml` / `preview`（手动触发；`.debug` 包名；构建任务为 `app:assembleOssRelease`（同一发布内换核变更不再引入产品风味维度，任务名不因此变化；仍以 workflow 当时定义为准）；需仓库 `SIGNING_*` secrets）；发布批次用 `release.yml` / `release`。`aar.yml` / `build-aar` 不适用（核心未改动）。
- 真机/模拟器：API 33 与 API 34+ 两类；x86_64 模拟器需 `THRONE_VERIFY_ABI=x86_64` 构建。（`verify_abi` 输入由换核变更批次 1 在同一发布内提供，见 §6 与 tasks 0. 约定）
- 每批回传证据：workflow 成功链接与日志、APK 列表与 `apksigner`/`zipalign` 结果、依赖解析输出（工具链批次）、真机截图/logcat/录屏。
- 本地只做静态校验（文本扫描、`git diff --stat`、必要时 `uv run tools/diagnostics/…`），不得以本地推断替代 CI/真机证据。

## 13. 风险

- 工具链不可本地验证（`compileSdk 37.1`、Kotlin/Compose）：批次 1 单独验证。
- KSP 无 2.4.x（latest `2.3.15`）：升到可用最新版并由 CI 实证与 Kotlin 2.4.20 的兼容；不兼容时先排查 KSP 使用点是否可移除（`app/build.gradle.kts:5,24-28,96`、根 `build.gradle.kts:11`、`gradle.properties:30-31`；承担 Room 注解处理，`database` 包 21 个 `.kt`（8 个使用 `@Entity`/`@Dao`/`@Database`、11 个 `import androidx.room`），移除需改 kapt 或放弃 Room → 实际不可移除），否则批次 1 不得推进并回报 captain。
- API 34 门槛 + `minSdk 33`：统一分支 + 宿主等价入口 + renderer 降级。
- `lint warningsAsErrors`：CI 验证，不得 suppress 掩盖。
- 材质/模糊回归：正文源/窗口源分层 + 真机截图对比。
- 主题/Monet 行为变化：② 落定后实施并真机回归。
- 导航回归：③ 落定后实施，路由与 `pendingNav` 不变量回归。
- 图标视觉差异：设计确认。
- 缺失组件交互差异：④ 落定后逐项真机验证。
- 过渡期双主题/双骨架复杂度：仅存在于批次 2–8，批次 9 清理。