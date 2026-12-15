# Spec Delta

## ADDED Requirements

### Requirement: Android 构建工具链基线

仓库 MUST 在 `buildSrc` 单点维护 Android 工具链基线（`compileSdk`、`minSdk`、`targetSdk`、`buildToolsVersion`、Java 字节码目标）。`compileSdk` MUST 不低于任一 Android 依赖声明的 `aarMetadata.minCompileSdk`，AGP MUST 不低于依赖声明的 `minAgpVersion`，`minSdk` MUST 不低于依赖声明的 `minSdk`。MUST NOT 使用 `overrideLibrary` 绕过依赖的元数据检查。Kotlin、Compose 等语言与框架版本 MUST 不低于依赖 POM 声明的基线，MUST NOT 用 platform BOM 把依赖要求的版本压低。工具链或第三方库版本的升级 MUST 由 GitHub Actions 构建验证并回传证据；本地 MUST NOT 以编译结果作为结论依据。

#### Scenario: 依赖要求更高的 compileSdk

- **WHEN** 引入的 Android 依赖声明的 `aarMetadata.minCompileSdk` 高于仓库当前 `compileSdk`
- **THEN** 维护者先在 `buildSrc` 抬高 `compileSdk` 并由 GitHub Actions 构建验证
- **AND** 未使用 `overrideLibrary` 绕过该检查

#### Scenario: 升级工具链或第三方库版本

- **WHEN** 维护者升级 Kotlin、AGP、Compose 或第三方 Android 库版本
- **THEN** 依赖解析与 APK 构建由 GitHub Actions 完成
- **AND** 回传依赖解析版本与构建结果作为证据

#### Scenario: BOM 压低依赖要求的版本

- **WHEN** 宿主声明的 platform BOM 把依赖 POM 要求的版本解析为更低版本
- **THEN** 维护者调整或移除该 BOM 声明，使依赖要求的版本生效
- **AND** 以 GitHub Actions 的依赖解析结果作为证据

#### Scenario: 本地不编译

- **WHEN** 开发者或 AI 在本地评估工具链或依赖改动
- **THEN** 本地只运行静态校验，不以本地编译结果替代 CI 证据