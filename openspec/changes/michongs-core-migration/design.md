# Design

## Context

App 通过 `io.throneproj.mobile.*`（30 个 import 类型、`Mobile.*` 39 个符号 / 62 次出现 / 31 个 `.kt` 文件）与 `ThroneCore.aar` 通信。现内核的移动层是 `throneproj/Throne@8255e92e` 的 `core/mobile`（26 个 Go 文件，含 `xray.go`），模块为独立的 `module ThroneCore`（go 1.27），通过 `replace` 指向 `throneproj/sing-box` 与 `throneproj/xray-core`；`script/build_android.sh` 用 `gomobile bind -javapkg=io.throneproj -libname=throne … ./mobile` 产出 AAR（Java 包 = `javapkg` + Go 包名 `mobile`）。

MiChongs fork 的 gomobile 面是 `io.nekohasekai.libbox`，与 App 不兼容；fork 无 xray-core、无 `with_openvpn`/`with_openconnect`、无 AutoSelector、无 mieru/trusttunnel/dnstt/masterdns 实现、daemon `URLTest` 语义与 Throne 依赖的探针 box 语义不同。详细取证见 `docs/design/michongs-core-audit.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-core-decision.md`。

约束：本地不安装 Go、不克隆核心仓库、不执行 Android/Go 编译（`openspec/specs/repository-governance/spec.md`）；AAR/APK 与真机行为由 GitHub Actions 与用户真机验证。

## Goals / Non-Goals

**Goals:**

- 内核基线换成 `MiChongs/sing-box` 分支 `xiaobaf14g-testing` 的 head，App 侧 JNI 调用面保持 `io.throneproj.mobile.*`（已删除符号除外）。
- 删除 xray 整族依赖与入口；保留 XHTTP。
- 保持 URL 测试（latency / error / inconclusive、取消、自定义 URL/timeout）、per-tag 流量、诊断采集、路由测试、IP 测试、服务检查的行为。
- 下线并移除入口：scan、WARP 注册与 QUIC 签名、订阅域名解析、OpenVPN/OpenConnect、Mieru/TrustTunnel/Dnstt/MasterDns、AutoSelector、测速。
- 发布仅 arm64-v8a，保留 x86_64 验证构建。
- **不提供任何回退包**；升级后首次启动、删除不再支持的配置之前，**自动导出全量 `.thrbackup`**。
- 与 `coui-kit-migration` 变更**同一发布**；共享文件的改动串行（见 tasks.md 的发布编排）。

**Non-Goals:**

- 不新增任何功能：不引入 fork 的 Smart、eBPF、easytier、Tailscale 等能力；不引入 `Mahdi-zarei/speedtest-go`。
- 不补 xray-core、不开 `with_openvpn`/`with_openconnect`、不移植 AutoSelector overlay。
- **不提供 `core` flavor 回退包**：不新增 `core` flavor 维度、不新增 `app/src/{legacy,newcore}` 源集、不构建旧核 AAR / 旧核 schema、不按 flavor 依赖 AAR。
- 不做 COUI toolkit 切换本身（由 `coui-kit-migration` 变更负责）；本变更删除的 coui 页面只按现状删除。
- 不在本地编译 Go/Android。

## Decisions

1. **shim 归属：顶层 `core-shim/`（Go module + 构建脚本），由 CI 叠加到检出的 fork 工作树；本变更不含 fork 树覆盖文件。**
   - `core-shim/go.mod`：`module ThroneCore`，`replace github.com/sagernet/sing-box => ../` 指向 CI 检出的 fork 根；删除 `xray-core`、`sing-openvpn`、`Mahdi-zarei/speedtest-go` 的 require/replace，不再 replace 到 `throneproj/*`。
   - `core-shim/mobile/` 保留 19 个文件（`mobile.go log.go context.go instance.go test.go command.go diagnostics.go routetest.go servicetest.go service.go platform.go tun.go monitor.go dns.go iterator.go rulesets.go procfs.go sys_linux.go sys_other.go`），其中 5 个改写去 xray；**不移植 7 个**：`xray.go`、`scan.go`、`warp.go`、`resolve.go`、`amnezia.go`、`vpnauth.go`、`autoselector.go`。
   - `core-shim/internal/` 只移植 `probe`、`testenv`、`diagnostics`、`routetest`、`servicecheck`、`rulesets`；其余按 CI 的 `go list -deps` 补齐。
   - 备选：把 shim 放进 fork 仓库或直接改 App Kotlin 调用面——被否，前者与「跟随分支头」冲突，后者要改 31 个文件的调用面且实例模型不匹配。

2. **JNI 面最终集合**（按 t1 清单同步）：
   - `Mobile.*` 39 → **26**：保留 `setup setLogSink newInstance version goVersion`（5）、`startURLTest stopTests startIPTest startServiceTest parseServiceChecks`（5）、`checkConfig`（1）、`testRoute`（1）、`captureDiagnostics stopDiagnostics`（2）、`LogLevel*`（7）、`InterfaceType*`（4）、`DNSModeDisabled`（1）。删除 13 个：`xrayVersion checkXrayConfig`（xray）、`scanProbe scanURLTest scanCheckNetwork queryScan stopScan`（F）、`warpRegister genQuicSignature`（F）、`resolveDomains`（F）、`setScreenOff`（随 AutoSelector 下线，其唯一用途是自动选优的探测节流）、`startSpeedTest querySpeedTest`（E）。
   - import 类型 30 → **24**：删除 `ResolveRequest`、`VPNStatusListener`、`WarpRegisterRequest`、`AutoSelectorStatus`、`SpeedTestHandler`、`SpeedTestResult`。
   - `StartOptions`：只剩 `CoreConfig`。
   - `TestRequest`：保留 `CoreConfig URL MaxConcurrency TimeoutMs UseDefaultOutbound TestCurrent IPProvider ServiceChecks` 与 `AddOutboundTag`/`AddServiceCheck`；删除 `XrayConfig NeedXray XrayOutboundDNSStrategy AddXrayFullConfig`（xray）、`AddVPNEndpointTag`（connect-only）、`TestDownload TestUpload SimpleDownload SimpleDownloadAddr`（仅 `SpeedTestRunner.kt` 使用）、`TraceColo`（仅 `WarpFinderRun.kt` 使用）。`OnlyCountry`/`CountryConcurrency`/`SkipIPInfo` 在 `app/src` 无调用点，shim 侧保持原样、不作为验收项。
   - `URLTestHandler`：只剩 `OnResult(tag, latencyMs, err, inconclusive)` 与 `OnDone()`。
   - `Instance`：删除 `queryAutoSelectors`、`autoSelectorAction`、`watchVPNStatus`、`VPNStatus`、`SubmitVPNChallenge`、`CancelVPNChallenge`。

3. **CI 改造**：origin 改 `https://github.com/MiChongs/sing-box`，`fetch --depth 1 origin refs/heads/xiaobaf14g-testing`，解析 head SHA 写入 `THRONE_CORE_SHA`；`bash core-shim/apply.sh "$THRONE_DIR"` 叠加；缓存键 = `$REF-$THRONE_CORE_SHA-$THRONE_SHIM_SHA-${{ hashFiles('.github/actions/throne-core/action.yml','core-shim/**') }}`；`Mobile.class`/`go/Seq.class` 断言保留；ABI 断言改为 `jni/arm64-v8a/libthrone.so` 必检、`jni/x86_64/libthrone.so` 仅在 `THRONE_VERIFY_ABI=x86_64` 时校验、删除 `armeabi-v7a` 断言；**构建形态统一为单 AAR 双 ABI**：默认 `-target android/arm64`；`THRONE_VERIFY_ABI=x86_64` 时**同一个** AAR 用 `-target android/arm64,android/amd64`（gomobile 支持逗号多目标，现内核脚本即 `android/arm64,android/arm,android/amd64`），不产出第二个 AAR，arm64 必检与 x86_64 条件校验作用在同一个 `app/libs/ThroneCore.aar` 上。**并新增 x86_64 验证构建的 CI 入口**：`preview.yml` 的 `workflow_dispatch` 输入 `verify_abi`（`x86_64` 或空）经 `.github/actions/android-build` 透传为 `THRONE_VERIFY_ABI`，同时注入 `throne-core` action 步骤与 Gradle 步骤（现状：`preview.yml` 无任何输入、`android-build` 只有 `tasks/channel/build-number/sign` 且直接 `uses: ./.github/actions/throne-core`，不传该变量）。

4. **基线跟踪分支头**：`THRONE_CORE_REF=refs/heads/xiaobaf14g-testing`；每次构建解析 head SHA 进缓存键与构建元数据。

5. **connect-only 移除（用户已定；按实测爆炸半径收敛）**：URL 测试只保留 latency / error / inconclusive 三态。
   - 删除 App 侧 URL 测试链路的 `addVPNEndpointTag(...)`（`bg/proto/CoreUrlTest.kt:32`、`bg/test/ChainStepRunner.kt:95`、`bg/test/UrlTestRunner.kt:30,50`）与 `override fun onVPNStatus(...)`（`CoreUrlTest.kt:50`、`ChainStepRunner.kt:152`、`UrlTestRunner.kt:93`；第 4 处 `bg/VpnAuthRuntime.kt:45` 属 OpenVPN/OpenConnect 挑战链路，随 F 组移除）。PascalCase 的 `AddVPNEndpointTag`/`OnVPNStatus` 只存在于 Go 侧（`core/mobile/test.go`），shim 不移植。
   - `exitsThroughVpn()`（定义 `bg/proto/CoreUrlTest.kt:77`）**保留并迁移，不删除**：它仍被非测试链路 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用；迁移方式是去掉对已删除 OpenVPN/OpenConnect 类型的依赖，使其恒为 false。`urlTestCurrent(...)` 保留 `vpnExit` 形参（避免改动 `bg/BaseService.kt:251-254` 与 `UrlTestRunner` 调用点），函数体内不再使用它、不再产生 VPN 端点标签与隧道状态。**全部在 `main` 源集内完成，不拆源集、无 legacy 副本。**
   - `ProxyEntity.LATENCY_CONNECT_ONLY = -2`（`database/ProxyEntity.kt:245`）是 DB 持久化哨兵：**保留常量与全部读取/判定/渲染分支**（`isWorking():255` 仍把 -2 视为 working、`recordLatency():188`、9 处 UI 分支 `coui/HomeCards.kt:251`、`ProfileSelectPage:100`、`ProfilesPage:277`、`ProfileRowHolder:176`、`ChainSettingsActivity:276`、`AutoSelectorStatusActivity:460`（随 AutoSelector 下线消失）、`StatsBar:422`、`ReadableColors:77`、`GroupSort:442`），**存量 -2 行继续按 connect-only 渲染**；只删除写入路径（`ProxyEntity.kt:187-190` 的 `connectOnly ->` 分支、`CoreUrlTest.kt` 的返回分支、`bg/test/ChainStepRunner.kt:129`、`bg/test/TestSession.kt:597`），不再产生新的 -2；本批**不做** -2 存量数据迁移。`outbound/config/AutoSelectorPlan.kt:535` 的私有同名常量随 AutoSelector 下线消失。
   - `vpnEndpointTags` 共 12 处 / 5 文件（`outbound/config/ConfigGenerator.kt:481,485,487,1250,1781,1801,1802`、`BuildState.kt:168,214`、`GeneratedConfig.kt:117,125`、`bg/test/ChainStepRunner.kt:95`）与 `VPNStatusListener`/`watchVPNStatus`（`bg/VpnAuthRuntime.kt:16,33,45,68`）随 OpenVPN/OpenConnect 移除。

6. **xray 删除顺序（用户已定）**：`upgradeXrayFinalmask` 定义/使用在 `outbound/common/XrayStreamSetting.kt:740,2263,2308`，消费者共三处：`outbound/link/XrayOnlyLinkKeys.kt:5,16,59`（保留）、`scan/ScanProfiles.kt:17,222,246`（随扫描下线删除）、`ui/profile/XrayVlessSettingsActivity.kt:17,111,112,214`（随 xray UI 整删）。同一批次内先把它迁出到 `XrayOnlyLinkKeys.kt`（或独立小文件），再删 `XrayStreamSetting.kt`；`XrayOnlyLinkKeys.kt` 本身保留；`Outbound.kt` 的 xray 基类钩子同批摘除；非 xray 协议里的 xray 兼容语义注释不动。

7. **存量处置（2026-12-15 用户确认：先自动备份，再删除）**：升级后首次启动扫描内核不再支持的配置——`xrayvless`；`custom` 且子类型为 Xray outbound / Xray full config；`mieru`；`trusttunnel`；`dnstt`；`masterdns`；`openvpn`；`openconnect`；`autoselector`。若存在：
   - **先自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons）：已配置 WebDAV 时优先直接上传（复用 `database/backup/WebDavBackup.kt` 与 `ui/BackupFragment.kt` 的 `uploadToWebDav` 路径）；否则弹**一次** SAF 选择器（复用 `ui/SaveDocument.kt`）让用户选位置。
   - **导出失败或用户取消 → 不删除**，提示并允许重试；只有用户**二次确认「跳过备份并删除」**才继续。
   - 备份成功（或二次确认跳过）后提示一次 → 用户确认 → 删除这些配置 → 清理 10 个 xray 设置键 → 写日志并置一次性标记。
   - 备份恢复与订阅/链接导入仍**直接丢弃**同类条目，不留 `InvalidOutbound`。
   - **能力缺口（需在实现时补齐或记为已知限制）**：`database/backup/BackupExport.kt` 的 `Selection` 目前只有 `profiles/routes/settings/ipLists`，`write()` 只写 DATABASE 条目且 `otp_profiles` 为空、没有 icons 条目；要导出 OTP 与 icons 需扩展 `BackupExport`（`ThrBackup.Parts` 已有 `otp`/`icons` 字段）。

8. **B 协议下线（用户已定）**：删除 `outbound/types/{Mieru,TrustTunnel,Dnstt,MasterDns}.kt`、`outbound/common/DnsTunnel.kt` 及 `OutboundFactory`、`coui/ProtocolBindings.kt`、`outbound/import/ProfileImport.kt`、`group/SubscriptionNameFilter.kt` 中的注册/导入/过滤分支与相关字符串。

9. **C AutoSelector 下线（用户已定）**：删除 `outbound/types/AutoSelector.kt`、`bg/autoselector/AutoSelectorCore.kt`、`outbound/config/AutoSelectorPlan.kt`、`ui/profile/AutoSelectorSettingsActivity.kt`，移除 `OutboundFactory` 的 `autoselector` 注册与 `refusedForeignType` 分支、`bg/ServiceNotification.kt:225,300,339` 的 `setScreenOff` 调用；归档时删除 `openspec/specs/auto-selector/` 主规范，并同步处理 `outbound-protocols/spec.md`（1 处）与 `connectivity-testing/spec.md`（1 处）中的 AutoSelector 引用。**不引入 fork 的 smart 组。**

10. **E 测速下线（用户已定）**：删除 `bg/test/SpeedTestRunner.kt`（`startSpeedTest` 1 处、`querySpeedTest` 2 处，均在 `:102,106,158`）及 `TestSession`/`TestNotification`/UI 测试面板中的测速分支；`core-shim/go.mod` 不引入 `Mahdi-zarei/speedtest-go`。E 组保留 `testRoute`/`startIPTest`/`startServiceTest`/`parseServiceChecks`。

11. **发布面**：发布仅 `arm64-v8a`；`THRONE_VERIFY_ABI=x86_64` 仍产出验证包但不进 Release；`release_assets.py` 的 `ABIS`、`README.md` 同步。fork 的 `androidArchList` 有 4 架构，所以这是发布策略而非能力限制。

12. **回退（2026-12-15 用户确认）：不保留任何回退包。** 不新增 `core` flavor 维度、不新增 `app/src/{legacy,newcore}` 源集、不构建旧核 AAR / 旧核 schema、不按 flavor 依赖 AAR、APK 命名不带 core 维度；VPN 端点成员在 `main` 内按决策 5 摘除。升级说明与 `CHANGELOG.md` MUST 声明「本版本不提供回退包；升级会自动导出备份」。

13. **批次组织**：批次 1–4 属于同一个发布批次（换核 + 删 xray 及全部下线项，无中间版），每批后立即做 CI/真机验证但不发版；发布验证只在批次 5。**与 `coui-kit-migration` 同一发布**：涉及**潜在共享文件**（`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`、`.github/workflows/preview.yml`、`.github/actions/android-build`、`res/values*/strings.xml`）的步骤须与该变更串行，见 tasks.md 的「发布编排」。

## Risks / Trade-offs

- [shim 跨 sing-box 版本谱系编译失败：Throne 用 `throneproj/sing-box v1.11.16-…`，fork 是 `v1.15.0-beta.1` 谱系] → 只能由 CI 暴露；批次 1 的 `aar.yml` 验证是早期探针，失败时按 import 逐个对齐而不是扩大改动面。下线 AutoSelector 与测速后 shim 不再依赖 Throne 私有 group 实现与 speedtest-go，风险面显著缩小。
- [跟踪分支头导致构建不可复现] → 缓存键含解析 SHA、构建元数据记录实际 commit；每次升级人工看上游 diff。
- [不提供回退包：新核回归时用户只能回装上一版 APK] → 升级前自动导出全量备份保证数据可回退；升级说明与 CHANGELOG 明确声明。
- [自动备份的 OTP/icons 能力缺口] → `BackupExport` 目前不支持 OTP 与 icons；实现时扩展，否则记为已知限制（至少导出 profiles + routes + settings + ipLists）。
- [自动备份在首次启动时耗时/需要用户交互（SAF）] → WebDAV 已配置时无交互；SAF 只弹一次；导出失败或取消不删除，避免数据丢失。
- [i18n 基准删除条目] → 主规范原本要求「本变更不得修改基准资源文案」，delta 已改为「允许且必须同步删除 xray 条目」，并用 `i18n_coverage.py` 门禁。
- [AutoSelector 下线后 `setScreenOff` 失去意义] → 一并删除符号与 `ServiceNotification` 的 3 处调用，避免留下无消费者的 JNI 符号。

## Migration Plan

1. 批次 1（`core-shim/` + CI）完成后只触发 `aar.yml` 验证 AAR 与 schema；此时 App 仍引用已删除符号，APK 不可构建（`preview.yml` 不适用，原因记录在 tasks.md）。
2. 批次 2（App 侧删 xray + connect-only + 存量处置，含自动备份）完成后触发 `preview.yml` 与真机验证。
3. 批次 3（F 组 + B 协议 + C AutoSelector + E 测速下线）、批次 4（发布面、升级说明、与 coui-kit-migration 串行）逐批验证。
4. 批次 5（整体回归、规范同步、发布验证）全部通过后才允许 `release.yml` 发布；**不提供回退包**，回退手段是回装上一版 APK + 升级前自动导出的备份。

## Open Questions

（无。回退形态已由用户确认：不保留任何回退包，改为升级前自动导出全量备份；B/C/E 已拍板；connect-only 与 `upgradeXrayFinalmask` 迁出顺序先前已定。）

