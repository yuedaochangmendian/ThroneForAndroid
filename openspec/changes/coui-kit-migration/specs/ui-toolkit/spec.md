# Spec Delta

## ADDED Requirements

### Requirement: UI 组件库依赖唯一来源

App 的 Compose UI 组件 MUST 只来自 ItosEO/COUI-Kit（`io.github.itoseo:coui` 及其同版本可选模块）与宿主在 `app/src/main/java/io/nekohasekai/sagernet/coui/` 下的自建封装。迁移完成后，`app/` MUST NOT 依赖 `io.github.suqi8.coui.kmp` 的任何 artifact，源码 MUST NOT 保留 `io.github.suqi8.coui.*` import。过渡期内 suqi8 与 COUI-Kit MAY 共存，但混用文件中的同名符号（`Icon` / `Text` / `Button` / `Slider` / `Switch` / `Scaffold` / `TextField`）MUST 使用 import 别名。

#### Scenario: 迁移完成后的依赖与 import

- **WHEN** 迁移的最后一批完成后解析构建依赖并扫描 `app/src` 源码
- **THEN** 依赖图中不存在 `io.github.suqi8.coui.kmp` 的任何 artifact
- **AND** 源码中不存在 `io.github.suqi8.coui` 的 import

#### Scenario: 过渡期同名符号使用别名

- **GIVEN** 迁移尚未完成，suqi8 与 COUI-Kit 依赖同时存在
- **WHEN** 同一文件同时使用两套库的同名符号
- **THEN** 该文件对其中一侧使用 import 别名，编译不产生符号冲突

### Requirement: 组件库版本对齐与构建基线

`coui`、`coui-material3`、`coui-icons` MUST 使用同一版本。App 的 `compileSdk` MUST 不低于库 `aarMetadata.minCompileSdk` 声明的版本，`minSdk` MUST 不低于库 `minSdk`，AGP MUST 不低于库 `aarMetadata.minAgpVersion`。MUST NOT 使用 `overrideLibrary` 绕过库的元数据检查。Kotlin 与 Compose 的版本 MUST 满足库 POM 声明的传递依赖基线（`kotlin-stdlib 2.4.20`、Compose `1.13.0`、`material3 1.5.0`），MUST NOT 用 platform BOM 把库要求的版本压低。工具链与依赖版本的结论 MUST 由 GitHub Actions 构建给出，本地 MUST NOT 以编译结果作为依据。

#### Scenario: 三件套版本一致

- **WHEN** 解析 `app` 的依赖图
- **THEN** `io.github.itoseo:coui`、`coui-icons` 与（若引入）`coui-material3` 的解析版本相同

#### Scenario: compileSdk 低于库要求

- **WHEN** `compileSdk` 低于库声明的 `aarMetadata.minCompileSdk`
- **THEN** 构建失败并提示所需的 `compileSdk`，且未被 `overrideLibrary` 绕过

#### Scenario: 升级组件库版本

- **WHEN** 维护者升级 COUI-Kit 版本
- **THEN** 依赖解析与 APK 构建由 GitHub Actions 验证，并回传依赖解析版本与构建结果作为证据

#### Scenario: BOM 覆盖库要求的版本

- **WHEN** 宿主声明的 Compose platform BOM 把库要求的 Compose 版本解析为更低版本
- **THEN** 构建配置被调整（升级或移除该 BOM 声明），使库要求的版本生效
- **AND** 以 GitHub Actions 的依赖解析结果作为证据

### Requirement: 主题初始化与深浅模式

App MUST 在 `Application.onCreate()` 中、创建任何 Compose UI 之前调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`，且 MUST NOT 重复调用；仅主进程需要初始化，`bg` 进程 MUST NOT 调用。App MUST 提供 `MaterialTheme` 根主题，使 COUI 的 M3 适配样式生效，动态色 MUST 经该根主题保留。宿主 MUST 在主题 Provider 的 `@Composable` 作用域边界提供 `LocalCouiDarkTheme`，以反映 App 的独立夜间模式。外观设置（夜间模式、动态色、材质模糊）的键名、类型与默认值 MUST 保持不变。

#### Scenario: 冷启动初始化

- **WHEN** 主进程冷启动并创建首个 Compose UI
- **THEN** `Coui.initialize` 已在创建 UI 之前完成调用，且全程只调用一次

#### Scenario: 后台进程不初始化

- **WHEN** `bg` 进程启动
- **THEN** 该进程不调用 `Coui.initialize`，也不创建 Compose UI

#### Scenario: 切换夜间模式

- **WHEN** 用户在外观设置中切换夜间模式
- **THEN** `LocalCouiDarkTheme` 反映新的模式，界面深浅色随之切换，无需重启进程

#### Scenario: Monet 动态色

- **WHEN** 用户开启动态色并更换系统壁纸
- **THEN** 经 `MaterialTheme` 根主题读取的动态色生效，COUI 组件配色随之更新

### Requirement: 背景源分层

顶栏、底栏、Fab、浮动工具栏、搜索与输入栏 MUST 使用正文背景源（COUI `Scaffold` 自动提供；第三方容器 MUST 显式挂 `.couiBackdrop(backdrop)`）。`Menu`、`Dialog`、`BottomSheet` MUST 使用窗口背景源（根部挂 `ProvideCouiMenuBackdrop`）。宿主 MUST NOT 自行采样背景。

#### Scenario: 页面顶栏与底栏的材质

- **WHEN** 页面使用 COUI `Scaffold` 承载顶栏与底栏
- **THEN** 顶栏与底栏从正文源采样背景，不出现宿主自采样

#### Scenario: 弹窗与菜单的材质

- **WHEN** 打开 `Menu`、`Dialog` 或 `BottomSheet`
- **THEN** 其背景来自根部提供的窗口源；缺少窗口源时不得传入非空 `material` 参数

### Requirement: API 门槛与降级

对标注 `@RequiresApi(34)`（或 33）的 COUI-Kit 组件，宿主 MUST 在低于门槛的系统上提供等价入口或显式降级，MUST NOT 在低于门槛的系统上直接调用。`CouiFloatingRenderer`、`CouiMetaballRenderer`、`CouiShadowRenderer`、`CouiConicProgressRenderer` MUST NOT 跨节点共享，其创建失败 MUST 由宿主降级。

#### Scenario: API 33 设备打开主界面

- **GIVEN** 设备系统版本为 API 33
- **WHEN** 用户打开主界面与使用底栏、Fab、顶栏按钮、搜索
- **THEN** 宿主提供等价入口或降级实现，界面可用且不崩溃

#### Scenario: renderer 创建失败

- **WHEN** 浮动 renderer 创建失败
- **THEN** 宿主降级为非浮动实现，页面保持可用

### Requirement: 图标策略

通用图标（含组件操作图标）MUST 优先使用 Lucide，并经 `com.itos.coui.icon.Icon` 渲染；仅当 Lucide 无对应时 MUST 使用 `coui-icons` 的 `CouiIcons`，且仅限底栏导航状态与 ColorOS 特有图形。App MUST NOT 引入 `androidx.compose.material.icons`。图标着色 MUST 遵循 COUI `Icon` 的规则：省略 `tint` 继承 `CouiTheme.contentColor`，`Color.Unspecified` 保留原色；`Icon` 的 `modifier` 为首位参数且图形参数 MUST 具名传入。

#### Scenario: 新增通用图标

- **WHEN** 页面需要一个新的通用图标
- **THEN** 优先选用 Lucide 图标并经 COUI `Icon` 渲染，不新增 `androidx.compose.material.icons` 引用

#### Scenario: Lucide 无对应图标

- **WHEN** 所需图标在 Lucide 中没有对应（如底栏状态或 ColorOS 特有图形）
- **THEN** 仅在该图标属于底栏导航状态或 ColorOS 特有图形时使用 `coui-icons` 的 `CouiIcons`

#### Scenario: 图标着色

- **WHEN** 图标在深浅色或动态色主题下渲染
- **THEN** 省略 `tint` 的图标跟随 `CouiTheme.contentColor`，需要原色时使用 `Color.Unspecified`

### Requirement: 缺失组件的宿主替代

COUI-Kit 无对应的组件（preference 行、Snackbar、PullToRefresh、滚动条、TagView、MarqueeText、TopTips、ListDetailLayout、SearchHistory、空态与完成态、SwipeAction、expandableGroup、通用 IconButton、SmallTopAppBar、Surface、Card、Chip、OverlaySecurityDialog 等）MUST 由宿主基于 COUI-Kit 基础组件与 Material 3 / AndroidX 组件自建或采用等价替代，并 MUST 保持现有用户可见行为与文案不变；MUST NOT 为此保留任何 suqi8 artifact；任何行为差异 MUST 在实施前经用户确认。

#### Scenario: 设置行重建

- **WHEN** 设置子页渲染 preference 行
- **THEN** 行由 `Group` / `Item` 与 COUI-Kit 控件构成，设置键、默认值、数组与文案与迁移前一致

#### Scenario: 替代引入行为差异

- **WHEN** 某个缺失组件的替代方案会改变用户可见行为或文案
- **THEN** 该差异在实施前回报并经用户确认后方可实施

#### Scenario: 替代不保留 suqi8

- **WHEN** 缺失组件的替代实现完成后解析依赖并扫描源码
- **THEN** 不存在为该替代而保留的 `io.github.suqi8.coui.kmp` artifact 或 import

### Requirement: 导航与路由语义

路由集合与参数（`Route`）、push/pop 语义、Activity 级 `pendingNav` 唤醒（首启、导入 Intent、VPN 登录提示）与返回手势行为 MUST 保持不变。导航栈 MUST 由 AndroidX Navigation 3 提供；COUI-Kit 仅提供转场预设（`PredictiveBackNavDisplay` / `CouiBackPreset`），MUST NOT 被当作导航控制器使用；MUST NOT 保留 suqi8 `coui-nav`。

#### Scenario: 页面跳转与返回

- **WHEN** 用户在页面间跳转并返回
- **THEN** 路由目标、参数与返回行为与迁移前一致

#### Scenario: 首启与导入跳转

- **WHEN** 首启流程、导入 Intent 或 VPN 登录提示需要跳转到指定页面
- **THEN** Activity 级 `pendingNav` 唤醒语义与迁移前一致

#### Scenario: 移除 suqi8 导航

- **WHEN** 导航迁移完成后解析依赖并扫描源码
- **THEN** 不存在 suqi8 `coui-nav` 的 artifact 与 import
- **AND** 路由集合、push/pop、`pendingNav` 唤醒与返回手势行为与迁移前一致

### Requirement: 迁移批次与回退顺序

迁移 MUST 按可独立审查与验证的批次推进。在删除 suqi8 依赖的最后一批之前，每个批次结束后 App MUST 仍可构建并保持既有行为。批次之间存在依赖（1→2；2→3、4、5、6、7、8；3→4；5→6；7→8；8→9），回退 MUST 按依赖的逆序进行：先回退依赖该批次的全部下游批次，再回退该批次；MUST NOT 单独回退仍被下游依赖的批次。规范同步与本地静态校验 MUST 纳入对应实现批次。

#### Scenario: 批次结束后的状态

- **WHEN** 任一实现批次完成并通过其 CI/真机验证
- **THEN** App 仍可构建且既有行为保持不变，suqi8 依赖尚未移除

#### Scenario: 回退某一批次

- **WHEN** 维护者需要回退某一批次
- **THEN** 先回退依赖该批次的全部下游批次，再回退该批次
- **AND** 回退完成后仓库仍可构建