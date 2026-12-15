# Spec Delta

## MODIFIED Requirements

### Requirement: 仓库目录职责明确

仓库 MUST 按以下边界组织：`app/` 承载 Android 应用，`buildScript/` 与 `buildSrc/` 承载构建辅助逻辑，`gradle/` 承载 Gradle Wrapper，`.github/` 承载 GitHub 自动化（可复用的构建步骤以 `actions/` 下的复合动作组织），`openspec/` 仅承载 OpenSpec 配置、规范、变更和历史资料，`tools/diagnostics/` 承载仓库维护用诊断脚本，`core-shim/` 承载 Throne 移动层兼容 shim 的 Go 源码与核心构建脚本（本变更不携带 fork 树覆盖文件；若后续引入 overlay，须同样置于 `core-shim/` 下）。OpenSpec 运行目录中 MUST NOT 放置项目诊断程序或其运行产物。

#### Scenario: 添加维护工具
- **WHEN** 一次性调研、格式解析或静态校验程序需要纳入仓库供后续复用
- **THEN** 程序被放入 `tools/diagnostics/`
- **AND** `.roo/` 与 `openspec/` 中没有新增该程序

#### Scenario: 添加核心兼容层源码
- **WHEN** 需要新增或修改 Throne 移动层（Go）源码、fork 树覆盖文件或核心构建脚本
- **THEN** 这些文件被放入顶层 `core-shim/`
- **AND** `app/` 与 `openspec/` 中没有新增 Go 源码

### Requirement: 核心由 CI 按 THRONE_CORE_REF 构建并缓存

throne 核心 MUST 以 `nb4a.properties` 的 `THRONE_CORE_REF` 为唯一真实来源，且该值 MUST 指向 `MiChongs/sing-box` 的 `refs/heads/xiaobaf14g-testing` 分支引用。CI MUST 从该 ref 检出上游工作树，把本仓库 `core-shim/` 叠加到该工作树（`core/mobile`、`core/internal`、`core/cmd/schemagen`；本变更无 fork 树覆盖文件）后构建 `ThroneCore.aar`，并生成与 Android 构建标签一致的 sing-box 选项 schema。CI MUST 在每次构建时解析该分支 head 的 commit SHA，并把它与 `core-shim/` 内容哈希、核心构建脚本哈希一起作为缓存键。核心 ref、解析出的 commit、shim 内容或构建脚本变化 MUST 使缓存失效。CI MUST NOT 在本地开发环境中执行 Go 或 Android 编译。

#### Scenario: 升级核心 ref
- **WHEN** 维护者修改 `nb4a.properties` 的 `THRONE_CORE_REF` 并触发构建
- **THEN** CI 检出并构建对应上游 commit，叠加当前 `core-shim/` 后重新生成 AAR 与 schema
- **AND** 旧缓存不再被复用

#### Scenario: 上游分支头前进
- **WHEN** 上游 `xiaobaf14g-testing` 的 head 前进而本仓库未改动
- **THEN** CI 解析到新的 commit SHA，缓存键随之变化并重新构建
- **AND** 构建元数据记录本次实际使用的 commit SHA

#### Scenario: 只修改 shim 源码
- **WHEN** 维护者只修改 `core-shim/` 下的文件
- **THEN** 缓存键因 shim 内容哈希变化而失效，AAR 与 schema 重新生成

## ADDED Requirements

### Requirement: 核心产物的 JNI 面与 ABI

`ThroneCore.aar` MUST 仍导出 `io.throneproj.mobile.*` JNI 面（Go 包名 `mobile`，`-javapkg=io.throneproj -libname=throne`）。默认构建的 `app/libs/ThroneCore.aar` MUST 只包含 `jni/arm64-v8a/libthrone.so`；当 `THRONE_VERIFY_ABI=x86_64` 时，CI MUST 在**同一个** AAR 内额外包含并校验 `jni/x86_64/libthrone.so`（gomobile `-target android/arm64,android/amd64`），MUST NOT 产出第二个 AAR，且该验证产物 MUST NOT 进入 Release。CI MUST NOT 再校验 `jni/armeabi-v7a/libthrone.so`。CI MUST 提供触发 x86_64 验证构建的入口：`preview.yml` MUST 暴露 `workflow_dispatch` 输入 `verify_abi`（取值 `x86_64` 或空），并经 `.github/actions/android-build` 透传为 `THRONE_VERIFY_ABI` 环境变量给 `throne-core` action 与 Gradle 构建步骤。

#### Scenario: AAR 校验通过
- **WHEN** `aar.yml` 的 `build-aar` 完成构建与校验
- **THEN** AAR 含 `io/throneproj/mobile/Mobile.class` 与 `go/Seq.class`，且发布构建含 `jni/arm64-v8a/libthrone.so`
- **AND** 校验步骤不再要求 `jni/armeabi-v7a/libthrone.so`

#### Scenario: x86_64 验证构建
- **WHEN** 维护者在 `preview.yml` 手动触发并选择 `verify_abi=x86_64`
- **THEN** 同一个 `ThroneCore.aar` 同时包含 `jni/arm64-v8a/libthrone.so` 与 `jni/x86_64/libthrone.so` 并通过校验
- **AND** 不存在第二个 AAR 产物，且该验证产物不进入 Release 资产
