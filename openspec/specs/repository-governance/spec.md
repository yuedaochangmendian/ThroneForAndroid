# Repository Governance Specification

## Purpose

定义 ThroneForAndroid 的仓库边界、规范来源、构建协作方式、版本与核心来源以及发布工作流，避免项目知识和维护约定随人员或大版本更替再次散落。

## Requirements

### Requirement: OpenSpec 是当前规范的唯一入口

仓库当前有效的架构、功能约束和协作规则 MUST 维护在 `openspec/specs/` 的主规范中。新增或修改项目结构、关键模块、协议、配置、构建流程或维护工具布局时，实施改动 MUST 同步更新受影响的主规范。已完成的大型迁移记录 MAY 保存在 `openspec/history/`，但 MUST NOT 被当作尚待执行的 change。

#### Scenario: 架构改动同步规范

- **WHEN** 一次实现改变了核心接驳、Android 关键模块、构建链或工具目录
- **THEN** 对应的 `openspec/specs/` 主规范已同步反映新状态
- **AND** 历史记录仅承担背景和决策追溯职责

### Requirement: 仓库目录职责明确

仓库 MUST 按以下边界组织：`app/` 承载 Android 应用（单模块 `:app`）；`core-shim/` 承载核心构建叠加与 root helper Go 源码；`buildScript/` 与 `buildSrc/` 承载构建辅助逻辑；`gradle/` 承载 Gradle Wrapper；`.github/` 承载 GitHub 自动化（可复用的构建步骤以 `actions/` 下的复合动作组织）；`openspec/` 仅承载 OpenSpec 配置、规范、变更和历史资料；`tools/diagnostics/` 承载仓库维护用诊断脚本；`docs/` 仅承载历史设计、调研与验证证据索引（现行规范仍以 `openspec/specs/` 为唯一入口）。`dist/`、`verify/`、`build/`、`.gradle/`、`__pycache__/` 及 CI 生成的 `app/src/main/assets/{routeprofiles,schema,sb-dashboard}/` MUST NOT 入库，其中 `dist/` 与 `verify/` MUST 在 `.gitignore` 中忽略。OpenSpec 运行目录中 MUST NOT 放置项目诊断程序或其运行产物。

#### Scenario: 添加维护工具

- **WHEN** 一次性调研、格式解析或静态校验程序需要纳入仓库供后续复用
- **THEN** 程序被放入 `tools/diagnostics/`
- **AND** `.roo/` 与 `openspec/` 中没有新增该程序

### Requirement: App 模块与包结构规范

App MUST 保持单模块 `:app`，源码位于 `app/src/main/java/` 且统一使用 `io.nekohasekai.sagernet` 根命名空间，不得新增第二个根命名空间。Compose UI 的 `coui/` MUST 按职责分层：`coui/` 根部仅放入口与导航（`MainActivity`、`MainShell`、`Route`）；`coui/ui/` 放共享组件、主题、对话框与通用列表行；`coui/page/` 放可导航页面及页面级对话框；`coui/state/` 放跨页面状态、服务桥接、设置读写与后台协调器，不得新增页面 composable。传统 View/Fragment 兼容代码保留在 `ui/` 与 `matsuri/`（`matsuri/` 承载原 `moe.matsuri.nb4a` 命名空间的兼容代码），新页面 MUST NOT 加入遗留 View 层。业务层按职责置于 `bg/`、`database/`、`outbound/`、`route/`、`root/`、`group/`、`scan/`、`update/`、`utils/`、`ktx/`、`validation/`、`widget/`、`appwidget/`、`aidl/`。包的命名 MUST 对应其来源：继承自 SagerNet/Throne 的层保持根命名空间，COUI 组件位于 `coui/`，从 compose-coui-ui/ColorOS 移植的图标与组件 MUST 使用 `Coui` 前缀（如 `CouiHomeOutline`）。资源 MUST 使用 `app/src/main/res/` 标准目录，`values` 仅保留 `en` 与 `zh-rCN` 两套；`assets` 仅源资产入库，CI 生成的目录不入库。

#### Scenario: 新增 COUI 页面或组件

- **WHEN** 新增可导航页面或对话框
- **THEN** 文件位于 `coui/page/` 并使用 `io.nekohasekai.sagernet.coui.page` 包
- **AND** 复用组件放在 `coui/ui/`，跨页面状态/服务调用放在 `coui/state/`
- **AND** 不向 `moe.matsuri.nb4a` 或其它根命名空间添加代码

#### Scenario: 目录与包一致性

- **WHEN** 移动源文件到新的包
- **THEN** 文件路径与 `package` 声明一致，并同步更新 XML、ProGuard 与跨包引用


### Requirement: Python 工具使用 uv 文件工作流

仓库维护用 Python 代码 MUST 先写入 `tools/diagnostics/` 下的 `.py` 文件，再从仓库根目录使用 `uv run tools/diagnostics/<script>.py [arguments]` 执行。维护流程 MUST NOT 使用 `python`、`python3` 或 `python -c` 直接执行项目辅助代码。脚本若需要定位仓库根目录，MUST 从脚本路径推导（例如 `Path(__file__).resolve().parents[2]`）。

#### Scenario: 执行临时分析

- **WHEN** 需要用 Python 扫描或转换仓库内容
- **THEN** 完整逻辑先保存为 `tools/diagnostics/` 下的脚本并使用 `uv run` 执行
- **AND** 不通过命令行内联 Python 代码

### Requirement: 构建与验证可本地或 CI 执行

仓库 MUST 不要求所有贡献者本地安装 Go 或 Android 工具链：本地工具链可用时，维护者或 AI 可执行 `./gradlew` 编译、单测与模拟器冒烟验证；工具链不可用时，编译与框架层验证由 GitHub Actions 完成，运行时行为由真机或模拟器验证。无论本地还是 CI，核心 AAR 与 sing-box schema MUST 从 `nb4a.properties` 的 `THRONE_CORE_REF` 对应的 MiChongs/sing-box fork 经 `core-shim/` 叠加构建，发布物必须由可追溯的提交构建并校验签名与 ABI。

#### Scenario: 验证跨核心与 Android 的修改

- **WHEN** 一次修改影响核心或 Android 编译
- **THEN** 本地工具链可用时运行 Gradle 编译、单测与必要的模拟器冒烟，或触发 GitHub Actions 并以其结果为证据
- **AND** 未执行验证时明确报告待验证项，不以本地推断替代实际构建结果

### Requirement: 核心由 CI 按 THRONE_CORE_REF 构建并缓存

throne 核心 MUST 以 `nb4a.properties` 的 `THRONE_CORE_REF` 为唯一真实来源。CI MUST 从该 ref 检出 MiChongs/sing-box fork、应用 `core-shim/` 叠加并构建 `ThroneCore.aar` 与 Android 构建标签一致的 sing-box 选项 schema，两者 MUST 以解析后的核心 commit 与 `core-shim/` 构建脚本哈希为缓存键。核心 ref 或构建脚本变化 MUST 使缓存失效。

#### Scenario: 升级核心 ref

- **WHEN** 维护者修改 `nb4a.properties` 的 `THRONE_CORE_REF` 并触发构建
- **THEN** CI 检出并构建对应核心 commit，重新生成 AAR 与 schema
- **AND** 旧缓存不再被复用

### Requirement: 外部仓库由用户提供明确路径

开发过程中若需要参考外部仓库的本地副本，AI/开发者 MUST 先告知用户所需仓库及参考目的，由用户提供具体路径。AI/开发者 MUST NOT 自行遍历、搜索或猜测用户机器上的其他项目目录，也 MUST NOT 将其中未获用户明确指定的项目视为可用参考资料。

#### Scenario: 实现需要参考外部仓库

- **WHEN** 仅凭本仓库内容和官方网络来源无法可靠完成实现
- **THEN** 先向用户说明所需仓库及参考目的并等待其提供具体路径
- **AND** 仅访问用户明确提供的路径

### Requirement: 应用版本来源唯一

应用版本 MUST 以 `nb4a.properties` 的 `VERSION_NAME`（及 `VERSION_CODE`）为唯一真实来源；包名 MUST 以 `PACKAGE_NAME` 为准。发布物（tag、Release 标题、预览版本号）MUST 随该值派生，避免构建与发布版本错位。

#### Scenario: 升级应用版本

- **WHEN** 维护者修改 `nb4a.properties` 的 `VERSION_NAME` 并发布
- **THEN** 构建产物、发布 tag 与标题均使用新版本号

### Requirement: 发布与预览工作流分离

GitHub Actions MUST 通过 `release.yml` 与 `preview.yml` 分离正式发布与预览构建。正式发布 MUST 仅允许手动触发，MUST 从 `nb4a.properties` 的 `VERSION_NAME` 派生 tag `v${VERSION_NAME}`；当该 tag 已存在时 MUST 构建失败并提示提升版本号，而不复用旧 tag。发布入口 MUST 支持仅产出 workflow artifact 不创建 Release 的模式。预览 MUST 在推送到主分支时自动构建，版本号 MUST 为 `v${VERSION_NAME}-pre.${N}`（N 为自最近一个正式 tag 起的提交数，上限 998，保证预览排序低于对应正式版），HEAD 恰为正式 tag 时 MUST 跳过预览，且 MUST 以 pre-release 形式发布。

#### Scenario: 手动发布正式版本

- **WHEN** 维护者手动运行 Release 工作流且允许发布
- **THEN** 工作流构建签名 APK 并创建 `v${VERSION_NAME}` 的 GitHub Release 并附加产物

#### Scenario: 版本号未提升时拒绝发布

- **WHEN** 目标 `v${VERSION_NAME}` tag 已存在于远端
- **THEN** 工作流失败并提示提升 `VERSION_NAME`，不覆盖旧 Release

#### Scenario: 主分支推送触发预览

- **WHEN** 提交推送到主分支且 HEAD 不是正式 tag
- **THEN** 工作流按提交数生成预览版本并发布 pre-release
- **AND** HEAD 为正式 tag 时不发布预览
