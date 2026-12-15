# Proposal

## Why

当前内核 `ThroneCore.aar` 来自 `throneproj/Throne`（`THRONE_CORE_REF=8255e92e…`），其移动层把 xray-core 作为一等公民（`StartOptions` 的 7 个 xray 字段、`checkXrayConfig`、`xrayVersion`、xray 侧车懒启动/空闲回收），并依赖自家 `throneproj/sing-box` 分叉上的 AutoSelector 等私有能力。用户已决定把内核换成 `MiChongs/sing-box`（`xiaobaf14g-testing`），**不新增任何功能**，并**删除 xray 相关依赖**。

取证结论（`docs/design/michongs-core-audit.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-core-decision.md`）：

- fork 的 gomobile 面是 `io.nekohasekai.libbox`（`-javapkg=io.nekohasekai -libname=box`），与 App 现用的 `io.throneproj.mobile.*` 不兼容 → 必须由一层 Go shim 保持原 JNI 面。
- fork 无 xray-core（`go.mod`/`go.sum` 零命中）、无 `with_openvpn`/`with_openconnect`（stub）、无 AutoSelector、无 mieru/trusttunnel/dnstt/masterdns 实现。
- fork 的 daemon `URLTest` 只服务 STARTED 状态、无 per-node error/inconclusive、无自定义 URL/timeout、无取消。

## What Changes

- 新增顶层 `core-shim/`：Go module（`module ThroneCore`）+ `mobile/`（Go 包 `mobile`，仍导出 `io.throneproj.mobile.*`）+ `internal/` 子集 + `cmd/schemagen/` + `script/`（gomobile bind 与 schema 脚本）+ `apply.sh`。**不含 fork 树覆盖文件**（AutoSelector 下线后本变更无需 overlay）。
- `.github/actions/throne-core/action.yml` 改为从 `MiChongs/sing-box` 检出 `THRONE_CORE_REF=refs/heads/xiaobaf14g-testing` 分支头、叠加 `core-shim/` 后构建；缓存键 = 上游解析 commit + shim 内容哈希 + 构建脚本哈希；`Mobile.class` 断言保留，三 ABI 断言改为仅 `arm64-v8a`（`THRONE_VERIFY_ABI=x86_64` 时额外校验 `x86_64`）。
- 删除 xray 整族：9 个纯 xray 文件、77 个混合文件的 xray 分支、7 个资源/字符串文件、10 个 xray 设置键、`StartOptions`/`TestRequest` 的 xray 字段、`checkXrayConfig`/`xrayVersion`、`ensureXrayAssets`；**保留** `XrayOnlyLinkKeys.kt` 与非 xray 协议里的 xray 兼容语义；**保留 XHTTP**（sing-box 原生 `with_xhttp`）。
- 移除 connect-only 的**产生路径**（App 侧 `addVPNEndpointTag`/`onVPNStatus` 用法删除，Go 侧 `TestRequest.AddVPNEndpointTag`/`URLTestHandler.OnVPNStatus` 不移植）：新发起的 URL 测试只产生 latency / error / inconclusive 三态；`exitsThroughVpn()` 保留并迁移为恒 false（仍被 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用）；`ProxyEntity.LATENCY_CONNECT_ONLY = -2` 作为 DB 哨兵保留常量与读取/渲染分支（存量 -2 行继续按 connect-only 渲染），只删写入路径，本批不做 -2 存量数据迁移。
- 存量不再支持的配置：升级后首次启动**先自动导出全量备份**，备份成功（或用户二次确认跳过）后提示一次 → 确认后删除 → 清理 xray 设置键并写日志；备份恢复与订阅/链接导入遇同类条目直接丢弃。
- F 组下线并移除入口：`scan*`、`warpRegister`/`genQuicSignature`、`resolveDomains`、OpenVPN/OpenConnect 挑战应答。
- 由 shim 补齐的能力：A URL 测试语义组（批量探针 box、per-node error/inconclusive、`stopTests` 取消、自定义 URL/timeout）、B per-tag traffic reader、D `captureDiagnostics`、E 中的 `testRoute`/`startIPTest`/`startServiceTest`/`parseServiceChecks`。
- 发布面：仅发 `arm64-v8a`，保留 `THRONE_VERIFY_ABI=x86_64` 验证构建；同步 `buildScript/release_assets.py` 的 `ABIS`、`README.md`、`buildSrc/src/main/kotlin/Helpers.kt`。
- 回退：**不保留任何回退包**（无 `core` flavor、无 `app/src/{legacy,newcore}` 源集、无旧核 AAR/schema、无按 flavor 依赖）；升级后首次启动、删除不再支持的配置之前**自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons；已配置 WebDAV 时优先直传，否则弹一次 SAF 选择器；导出失败或用户取消则不删除，除非用户二次确认跳过）。

## Capabilities

### New Capabilities

（无）

### Modified Capabilities

- `repository-governance`：核心来源改为「上游 fork 分支头 + 本仓库 `core-shim/` 叠加层」，允许分支引用并要求缓存键含解析 commit 与 shim 哈希；仓库目录职责新增顶层 `core-shim/`；核心产物 JNI 面与 ABI 断言更新。
- `outbound-protocols`：协议集合移除 Xray VLESS（`xrayvless`）、OpenVPN、OpenConnect、Mieru、TrustTunnel、Dnstt、MasterDns 与 AutoSelector；Custom 移除 Xray outbound / Xray full config 子类型。
- `proxy-connection`：核心接驳面必须保持 `io.throneproj.mobile.*`（除明确删除的符号）。
- `connectivity-testing`：新发起的 URL 测试只产生 latency / error / inconclusive 三态（禁止新增 connect-only；升级前已存的 `LATENCY_CONNECT_ONLY = -2` 行继续按 connect-only 渲染，本批不迁移）；批量测试的取消与自定义 URL/timeout/并发必须由 shim 保持。
- `profile-management`：新增「升级后清理不再支持的内核配置」；导入与订阅遇到 xray 条目直接丢弃。
- `backup-restore`：跨平台恢复后丢弃不再支持的条目，容器格式与校验不变；新增「升级前自动全量备份」要求（WebDAV 优先 / SAF 一次选择 / 导出失败或取消则不删除）。
- `diagnostics-logging`：诊断采集由 shim 提供且诊断包格式不变。
- `auto-selector`：**整体移除**（REMOVED）——App 侧类型/UI/数据与 `openspec/specs/auto-selector/` 主规范一并删除；不引入 fork 的 smart 组。
- `settings-storage`：移除 10 个 xray 设置键。
- `i18n`：基准资源允许（且必须）同步删除 xray 条目，语言目录随之对齐。

## Impact

- **核心**：涉及。新增 `core-shim/`（Go），上游基线改为 `MiChongs/sing-box` 分支 `xiaobaf14g-testing`。
- **Android**：涉及。`app/src/main/java/io/nekohasekai/sagernet/**` 的 xray 类型/设置页/导入/配置生成分支、`bg/proto/{BoxInstance,CoreConfig,CoreUrlTest}.kt`、`outbound/config/GeneratedConfig.kt`、`bg/{CoreRuntime,ProfileValidator,QuicSignature,WarpRegistration}.kt`、`bg/test/TestProbe.kt`、`group/SubscriptionFilters.kt`、F 组入口文件与 `res/` 资源。
- **构建链**：涉及。`.github/actions/throne-core/action.yml`、`.github/actions/android-build/action.yml`（新增 `verify_abi` 透传）、`.github/workflows/preview.yml`（新增 `workflow_dispatch` 输入 `verify_abi`）、`nb4a.properties`、`buildSrc/src/main/kotlin/Helpers.kt`、`buildScript/release_assets.py`、`README.md`、`CHANGELOG.md`。
- **开发工具布局**：不变（诊断脚本仍只在 `tools/diagnostics/`，经 `uv run` 执行）。
- **验证边界**：本地只做静态校验（`uv run tools/diagnostics/…`）；AAR/APK 与运行时行为全部交给 GitHub Actions 与真机。Go 侧移植与编译只发生在 CI。
- **行为兼容性**：**本版本不提供回退包**；xrayvless、custom-Xray、OpenVPN/OpenConnect、Mieru、TrustTunnel、Dnstt、MasterDns、AutoSelector、scan、WARP 注册与 QUIC 签名、订阅域名解析、测速均不可用；新发起的 URL 测试不再产生 connect-only 结果（存量 -2 行仍按 connect-only 渲染）；存量不再支持的配置在首次启动提示后被删除（不可恢复，需在发布说明中告知）。
- **不涉及**：COUI toolkit 切换本身（由 `coui-kit-migration` 变更负责）。本变更删除的 coui 页面（`XrayVlessSettingsActivity` 等）只按现状删除，不做 toolkit 迁移。
- **发布编排**：本变更与 `coui-kit-migration` **同一发布**；潜在共享文件（`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`、`.github/workflows/preview.yml`、`.github/actions/android-build/action.yml`、`res/values*/strings.xml`）必须串行，见 tasks.md 的「发布编排」。
- **升级说明 / CHANGELOG**：声明「本版本不提供回退包；升级会自动导出备份」。

## 来源与目标版本

- 目标内核：`MiChongs/sing-box`，分支 `xiaobaf14g-testing`（跟踪分支头）；参考 tag `v1.15.0-beta.1-xiaobaf14g.1`（commit `2941ca39a0feb18290d9215ca9f216e7b7bf557b`，2026-12-12，prerelease），分支头 `098396306fd30242996374ee422810f5a9303430`。
- 现内核基线：`throneproj/Throne@8255e92e0b702a8c1fef526b17fc63842a3deefa`（`core/go.mod`：`module ThroneCore`、`go 1.27`，`replace sing-box => throneproj/sing-box v1.11.16-0.20261212171357-a024399f6d4e`）。
- AutoSelector 原实现（**已决定下线，不移植**）：`throneproj/sing-box@a024399f6d4ed4e8ae82ba42f49b6028374a697f`（`protocol/group/autoselector.go`、`autoselector_health.go`、`constant/proxy.go`、`option/group.go`）。
- 证据报告：`docs/design/michongs-core-audit.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-core-decision.md`；审计脚本 `tools/diagnostics/michongs_core_audit.py`。

## 补充决议（2026-12-15 用户拍板）

- **B 协议缺口**：`mieru` / `trusttunnel` / `dnstt` / `masterdns` 与 F 组一起下线——删除 App 侧类型/UI/字符串并修订 `outbound-protocols`；存量配置按 xray 同样方式处理（首次启动提示后自动删除，导入直接丢弃）。
- **C AutoSelector**：下线——移除 App 侧类型/UI/数据与 `openspec/specs/auto-selector/` 规范；不引入 fork 的 smart 组（避免新增功能）；`core-shim` 不携带 autoselector overlay。
- **E 测速**：`startSpeedTest` / `querySpeedTest` 下线，不引入 `Mahdi-zarei/speedtest-go`；E 组只保留 `testRoute` / `startIPTest` / `startServiceTest` / `parseServiceChecks`。
- **A connect-only**（先前已定）：只移除**产生路径**——App 侧 `addVPNEndpointTag`/`onVPNStatus` 用法删除，Go 侧 `TestRequest.AddVPNEndpointTag`/`URLTestHandler.OnVPNStatus` 不移植；`exitsThroughVpn()` 保留并迁移为恒 false（仍被 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用）；`LATENCY_CONNECT_ONLY = -2` 保留常量与读取/渲染分支（存量 -2 行继续渲染），只删写入路径，本批不做 -2 存量迁移。
- **D 删除顺序**（先前已定）：先把 `upgradeXrayFinalmask` 从 `XrayStreamSetting.kt` 迁出，再删 `XrayStreamSetting.kt`。
