# MiChongs/sing-box 内核迁移设计（v1.15.0-beta.1-xiaobaf14g.1）

状态：**设计/评估稿，未开工**。目标读者：ThroneForAndroid（coui-ui 分支）维护者。
基线：ThroneCore AAR `THRONE_CORE_REF=8255e92e`（libthrone.so，sing-box v1.15.0-beta.1 + xray-core 26.11.9，go1.27.5）。
迁移对象：MiChongs/sing-box `v1.15.0-beta.1-xiaobaf14g.1`（2026-12-12，prerelease；谱系 SagerNet → reF1nd → MiChongs，`xiaobaf14g-testing` 分支；与上游 beta.1 ahead 1551 / behind 0）。
取证方式：GitHub API（tag 源码/workflow/文档）+ 下载 android-arm64 产物做 SHA256/ELF/依赖/字符串实测 + 本仓库调用点 grep。未真机运行 fork 产物（仅 arm64，模拟器 x86_64）。

## 0. 结论先行

- **不建议直接换核**。fork 的移动面是上游 libbox（gRPC daemon + CommandServer/CommandClient），与 ThroneCore 的 `io.throneproj.mobile` JNI 面**不兼容**；且 fork android 产物**无 xray-core、无 mieru/测速/Lua/scan/warp/诊断 JNI**，OpenVPN/OpenConnect 在 android tags 下是 stub，ABI 仅 arm64-v8a。
- **推荐路径 C（ shim 重基）**：fork sing-box 源码 + 自维护一层 Throne 兼容 JNI（把 ThroneCore 的移动层移植到 fork 基线），保留 Throne 全部 UI/测试/备份语义；xray 相关能力要么自补 xray-core 依赖、要么产品侧降级。
- 路径 A（直接换 AAR）不可行；路径 B（双核共存）只做过渡验证；路径 D（root CLI 旁路）不进主链路。
- 若目标只是"节点自动选优/按地区分摊"，**优先移植 Smart 引擎思想到现有 AutoSelector**，不换核（见 §6.4）。

## 1. 两侧 API 面盘点

### 1.1 Throne 现用面（本仓库 grep 实测）

`Mobile.*` 39 个符号、62 个调用点；`io.throneproj.mobile.*` 31 个类型。按功能分组：

| 组 | 符号 | 调用点文件 |
|---|---|---|
| 生命周期 | setup / setLogSink / newInstance / version / goVersion / xrayVersion | CoreRuntime、BoxInstance |
| 实例操作 | Instance.start / pause / wake / resetNetwork / updateRuleSets / updateWIFIState / needWIFIState / watchVPNStatus / newTrafficReader / localDNSFailure / queryAutoSelectors / autoSelectorAction / query / startServiceTest / testRoute | BoxInstance、TrafficUpdater、AutoSelectorCore、CoreService |
| 延迟/测试 | startURLTest（4 处：批量探针 box、当前连接、链步、scan）/ stopTests / startIPTest / startServiceTest / startSpeedTest / querySpeedTest / parseServiceChecks | UrlTestRunner、CoreUrlTest、ChainStepRunner、IpTestRunner、ServiceTestRunner、SpeedTestRunner、ServiceDefinitions |
| 配置校验 | checkConfig / checkXrayConfig | ProfileValidator、SettingsMapper |
| 路由测试 | testRoute + RouteTestRequest | RouteTester、RouteTesterActivity |
| 扫描 | scanProbe / scanURLTest / scanCheckNetwork / queryScan / stopScan | ScanBinding |
| WARP/签名 | warpRegister + WarpRegisterRequest / genQuicSignature | WarpRegistration、QuicSignature |
| 诊断 | captureDiagnostics + DiagnosticsRequest / stopDiagnostics | CoreDiagnostics、DiagnosticsCapture |
| 平台 | PlatformInterface / LocalDNSTransport / ExchangeContext / InterfaceUpdateListener / NetworkInterface(Iterator) / WIFIState / ConnectionOwner / Notification / TunOptions / RoutePrefix(Iterator) / StringIterator / LogSink / SetupOptions / StartOptions / VPNStatusListener | NativeInterface、LocalResolverImpl、VpnService、ServiceNotification |
| 杂项 | setScreenOff / resolveDomains / LogLevel* / InterfaceType* / DNSModeDisabled | ServiceNotification、SubscriptionFilters |

`StartOptions` 携带 Throne 特有字段：`needXray / xrayConfig / xrayOutboundDNSStrategy / addXrayFullConfig / xrayLazyStart / xrayIdleSeconds / xrayFullIdleSeconds`（BoxInstance.kt:147-160）——**xray 侧车生命周期是 Throne 移动层的一等公民**。

### 1.2 fork 移动面（tag 源码实测）

- `experimental/libbox`（94 文件）：`Setup/SetupOptions`、`NewCommandServer/StartOrReloadService/CloseService/Pause/Wake/WakeNow/RecordScreenState/ResetNetwork/UpdateWIFIState/NeedWIFIState/NeedFindProcess/NewHTTPClient`、`CommandClient`（Connect/ConnectWithFD/SelectOutbound/**URLTest(tag)**/SetClashMode/CloseConnection(s)/ServiceReload/ServiceClose/Subscribe* 流/StartNetworkQualityTest/StartSTUNTest/Tailscale*/OpenVPN/OpenConnect/IKEv2 挑战应答/USBIP/Taildrop）、`CheckConfig/ParseConfig`、`NewPProfServer`、`profile_import/remote_profile`（ProfileEncoder/Decoder、ProfileContent）、`fdroid`（更新源）、`oom_report/power_report/panic/debug`、`tun.go`（TunOptions/RoutePrefix）、`dns.go`（platformTransport/ExchangeContext）、`monitor.go`（DefaultInterfaceMonitor/OverrideAndroidVPN）、`platform.go`（PlatformUser/ConnectionOwner/NewWIFIState）。
- `daemon/*.proto`：StartedService gRPC —— SubscribeStatus/SubscribeGroups/SubscribeOutbounds/SubscribeConnections/SubscribeLog、**URLTest(URLTestRequest{outboundTag})**、SelectOutbound、StartNetworkQualityTest、StartSTUNTest、TailscalePing/SSH、GetEBPFDiagnostics 等。
- **URLTest 语义**（daemon/started_service.go 实测）：仅服务 STARTED 状态；tag 为 urltest 组→`CheckOutbounds()`；loadbalance/smart 组→组内 URLTest；selector→成员批量 `group.URLTestOutbounds`；**单出站→`historyStorage.Prober().Probe(...)`（同 tag 去重/复用）**，成功写 `URLTestHistory{Time,Delay}`、失败删历史；结果经 `SubscribeOutbounds/SubscribeGroups` 流的 `GroupItem.urlTestTime/urlTestDelay` 推送。**无批量探针 box、无 per-node error 文本、无 inconclusive/connect-only 语义、无自定义 URL/timeout 入参**（URL 取组配置/默认）。
- **没有**：startIPTest/startServiceTest/startSpeedTest/querySpeedTest/scan*/warpRegister/genQuicSignature/captureDiagnostics/testRoute/resolveDomains/checkXrayConfig/queryAutoSelectors/autoSelectorAction/newTrafficReader（流量走 SubscribeStatus 总量 + Clash API/observability）。

## 2. 面映射表（Throne → fork）

| Throne 调用 | fork 对应 | 差距/改造 |
|---|---|---|
| Mobile.setup + setLogSink | libbox.Setup + CommandServer 日志流 | 日志改流式订阅；LogLevel 常量同名可映 |
| Mobile.newInstance(platform, StartOptions) | CommandServer.StartOrReloadService(config) | **StartOptions 的 xray 字段无对应**；平台接口改 libbox PlatformInterface（方法集不同：OpenInterface/ProcessPlatformOptions/UnderAppStore/…） |
| Instance.start/pause/wake/resetNetwork | CommandServer 同名 | 语义接近，可直映 |
| Instance.newTrafficReader(tags) | SubscribeStatus（总量）/ Clash API /connections / observability | **per-tag 增量读取无对应**；TrafficUpdater 需重写为订阅+差分，或自补 JNI |
| Instance.queryAutoSelectors/autoSelectorAction | SubscribeGroups + SelectOutbound；Smart 走 Clash API `/smart/*` | AutoSelector 语义不同（fork 无 Throne 的 autoselector 类型）；需产品决策 |
| Mobile.startURLTest(null,…) 批量探针 | daemon URLTest(组 tag) → 组内批量 | **探针 box 模式消失**：fork 只对"已加载配置内的出站"测；Throne 的"未连接也测全组"需改为加载临时配置或逐 tag |
| Mobile.startURLTest(instance,…) 当前连接 | daemon URLTest("proxy") | 可映；但 error/inconclusive/connect-only 文本丢失 |
| URLTestHandler.onResult(tag,ms,error,inconclusive) | SubscribeOutbounds 流 GroupItem{urlTestTime,urlTestDelay} | **无 error 字段**：失败=历史被删/延迟 0；TestUiState 的 failed/error 列需改判定来源 |
| Mobile.stopTests | 无（组测试自行结束）/ CloseService | 取消语义缺失；需自补或接受"测完即止" |
| startIPTest / startServiceTest / parseServiceChecks | 无 | 功能下线或自补 JNI（fork 有 service/oomkiller 等但无 IP/服务检查移动面） |
| startSpeedTest / querySpeedTest | StartNetworkQualityTest（RPM/容量/空闲延迟） | 语义不同（Apple networkQuality 式）；SpeedTestRunner 重写或下线 |
| checkConfig | libbox.CheckConfig | 可映 |
| checkXrayConfig | 无 | xray 校验下线或自补 |
| testRoute / RouteTestRequest | 无 | 路由测试器下线或自补 |
| scan* / queryScan / stopScan | 无 | 扫描功能下线或自补 |
| warpRegister / genQuicSignature | 无 | WARP 注册/QUIC 签名下线或自补 |
| captureDiagnostics / stopDiagnostics | NewPProfServer + GetEBPFDiagnostics + oom_report | 诊断包格式完全不同；DiagnosticsCapture/分享链路重写 |
| setScreenOff | CommandServer.RecordScreenState | 可映 |
| resolveDomains | 无直接对应（dns.go platformTransport 为平台侧实现） | 订阅过滤的域名解析改平台侧自实现 |
| PlatformInterface（findConnectionOwner/getInterfaces/openTun/…） | libbox PlatformInterface + TunOptions + monitor | 方法签名/所有权模型不同；NativeInterface 重写 |
| LocalDNSTransport/ExchangeContext | libbox dns.go platformTransport/ExchangeContext | 结构接近，可移植 |
| VPNStatusListener/watchVPNStatus | SubscribeOpenVPNStatus/SubscribeIKEv2…（按端点类型分流） | 统一 watcher 拆成按类型订阅 |

## 3. 硬缺口（换核即坏的功能）

1. **xray-core 全链路**：`xrayvless` 出站、Xray 全配置（custom）、xray 侧车懒启动/空闲回收、checkXrayConfig。fork 无 xray-core 依赖（buildinfo 114 deps 无 xray）；XHTTP 虽原生对齐 Xray v26.9.30 但只覆盖传输层。**你设备当前 running_profile_type 正是 xrayvless**。
2. **ABI**：fork android 仅 arm64-v8a；Throne 发 arm64+armv7+x86_64 三包。armv7 真机与 x86_64 模拟器无核可用。
3. **OpenVPN/OpenConnect**：源码在但 android-bin tags 未含 with_openvpn/with_openconnect → 二进制内为 "not included in this build" stub；Throne 的 VpnAuthPage/端点编辑/挑战应答全链路失效。
4. **mieru / speedtest-go / Lua / kcp / pion(DTLS/STUN) / apernet/quic-go(Hysteria1)**：fork 无依赖或 stub；对应协议/测速/脚本能力退化。
5. **测试语义**：批量探针 box、per-node error/inconclusive/connect-only、stopTests 取消、自定义 URL/timeout 入参——fork daemon URLTest 均无；TestSession/TestUiState/通知/自动清除Unavailable 全链路需重设计。
6. **AutoSelector**：Throne 自有类型 + queryAutoSelectors/autoSelectorAction；fork 用 smart/urltest/loadbalance 组 + Clash API。数据模型与 UI 不互通。
7. **诊断/扫描/WARP/路由测试/服务检查/IP 测试**：移动面缺失（见 §2）。
8. **维护面**：单人 fork、全 prerelease、Smart 曾不兼容重写（2026-10-29）、与 reF1nd 分叉 74 提交、GUI 从不发 APK、tag 落后分支头（ebpfguard 进程内对账 `0983963` 未进 beta 产物）。

## 4. 迁移路径

### 路径 A：直接换 AAR（不可行）
fork 不发 AAR；其 libbox 为 gRPC daemon 形态，与 Throne JNI 面不兼容；§3 缺口全中。**否决**。

### 路径 B：双核共存（仅过渡验证）
保留 ThroneCore 为主核；fork CLI（arm64、root 或 proxy-only）作为实验旁路，验证 Smart/eBPF/IKEv2 行为。不进主链路、不发包给用户。成本最低，收益仅限调研。

### 路径 C：shim 重基（推荐，若必须换核）
fork sing-box 源码为基线，**自维护 Throne 兼容移动层**（把 ThroneCore 的 JNI/移动层移植到 fork 基线），UI/测试/备份语义不变：
1. 建 `throne-mobile-shim` Go module：复用 ThroneCore 移动层源码（JNI 导出、StartOptions/xray 侧车、TestRequest/URLTestHandler、traffic reader、autoselector、scan/warp/diagnostics），import 改指 fork sing-box。
2. xray 决策：自补 `xtls/xray-core` 依赖恢复侧车（体积 +≈7MB raw，参考 Throne .text 差 3.5MB），或产品侧下线 xrayvless/custom-Xray（需迁移存量配置）。
3. 开 tags：with_openvpn/with_openconnect/with_embedded_tor(可选)/with_gvisor(可选回退栈)；ABI 扩 armv7+x86_64（fork workflow 仅 arm64，需自构）。
4. 测试面二选一：shim 内重建批量探针 box（复用 fork `common/urltest.Prober` 做去重）保留 Throne 语义；或改 TestSession 走 daemon URLTest + SubscribeOutbounds（丢 error 文本，需改 UI 判定）。
5. AutoSelector 决策：保留 Throne 类型（shim 自实现）或迁 Smart 组（UI 重做 + Clash API 对接）。
6. 估时：shim 移植 2–3 周 + xray/ABI/tags 1 周 + 测试面重设计 1–2 周 + 回归 1 周 ≈ **5–7 周**，且长期背 fork 分叉债。

### 路径 D：root CLI 旁路（不进主链路）
fork android-bin 作 root 辅助内核（eBPF 分流/Smart proxy-only）。普通用户无 root 不可用，与 Throne VPN 互斥。仅高级用户实验。

### 6.4 替代：不换核，移植 Smart 思想
把 honk 评分（Beta 可靠性下界+半衰期）、服务键/封锁/响应探测、地区分池均衡的设计移植进 Throne AutoSelector（Kotlin 侧或 ThroneCore 内）。收益覆盖"自动选优/按地区分摊"核心诉求，零换核风险。**若诉求仅此，选这条**。

## 5. 阶段计划（路径 C）

| 阶段 | 内容 | 出口准则 |
|---|---|---|
| P0 冻结基线 | 锁定 fork tag + ThroneCore ref；建 shim 仓库骨架；CI 双矩阵 Go 1.26/1.27 | shim 编译通过（arm64） |
| P1 生命周期 | Setup/newInstance/StartOptions(含 xray 字段)/pause/wake/resetNetwork/日志流 | 主实例起停、日志、流量总量正常 |
| P2 平台层 | NativeInterface→libbox PlatformInterface；TunOptions/monitor/LocalDNS/ConnectionOwner/WIFIState | VPN 起停、分应用、网络切换重置正常 |
| P3 测试面 | 批量探针 box 或 daemon URLTest 二选一落地；TestUiState/通知/自动清除对齐 | 全组/单节点/当前连接测试与 coui.11 行为一致 |
| P4 功能补齐 | xray 侧车或下线迁移；OpenVPN/OpenConnect tags；scan/warp/diagnostics/testRoute/service/IP 测试取舍 | 功能清单逐条勾销或明确下线 |
| P5 ABI/包体 | armv7+x86_64 自构；包体预算（fork 80.4MB raw vs Throne 87.4MB；+xray 后反超） | 三包 CI 产出、体积报告 |
| P6 回归/发布 | 模拟器+真机矩阵；备份/恢复/订阅/导入全回归；prerelease 灰度 | 零崩溃、数据无损、灰度无回退 |

## 6. 风险与回退

- **分叉债**：fork 与 reF1nd/上游持续分叉；shim 需每次同步重基。缓解：锁 tag + 季度重基窗口。
- **不兼容重写**：Smart 已有一次不兼容重写先例；shim 若依赖 Smart 内部 API 需防再次重写。缓解：只依赖 daemon/Clash API 稳定面。
- **xray 存量配置**：下线 xrayvless 需配置迁移器（xray→sing-box 等价映射不完备，REALITY/XTLS 语义差异）。缓解：保留 xray 依赖直至迁移器覆盖率达阈值。
- **包体**：+xray/扩 ABI 后包体反超现状；与"减包"诉求冲突。缓解：按 ABI  split + 按需 xray flavor。
- **回退**：shim 与 ThroneCore 双 AAR 共存开关（BuildConfig flavor），灰度异常一键回 ThroneCore；备份格式不变保证可回退。

## 7. 验收清单

- [ ] 三包（arm64/armv7/x86_64）CI 产出 + apksigner/zipalign 通过
- [ ] 主实例起停/暂停/唤醒/网络切换/分应用/VPN 授权全回归
- [ ] 全组/单节点/当前连接 URL 测试与 coui.11 行为一致（含 error/inconclusive/connect-only 显示）
- [ ] xrayvless 存量配置可起停（或迁移器覆盖率达标后下线）
- [ ] OpenVPN/OpenConnect 挑战应答链路（VpnAuthPage）正常
- [ ] 订阅更新/导入/备份/恢复/自动清除 Unavailable 正常
- [ ] 诊断包可采集可分享（格式变更需同步 UI/文档）
- [ ] 包体报告：raw/下载/装机 三指标 vs 现状
- [ ] 灰度 7 天零崩溃零数据回退

## 8. 取证索引

- fork tag 源码：`experimental/libbox/{command_server,command_client,service,config,tun,dns,monitor,platform,pprof,profile_import}.go`、`daemon/started_service.{go,proto}`、`common/urltest/{urltest,prober}.go`、`include/registry.go`、`cmd/internal/build_libbox/main.go`、`.github/workflows/xiaobaf14g-release.yml`、`release/DEFAULT_BUILD_TAGS_*`。
- 产物实测：Temp/michongs-beta/（SHA256 校验过）、Temp/michongs-deps.txt（114 deps）、Temp/core-deps.txt（Throne 119 deps）、段表/字符串 stub 清单。
- Throne 调用点：本仓库 `bg/CoreRuntime.kt`、`bg/proto/{BoxInstance,CoreConfig,CoreUrlTest,TrafficUpdater}.kt`、`bg/test/*Runner.kt`、`bg/autoselector/AutoSelectorCore.kt`、`bg/scan/ScanBinding.kt`、`bg/{CoreDiagnostics,WarpRegistration,QuicSignature,RouteTester,ProfileValidator}.kt`、`moe/matsuri/nb4a/NativeInterface.kt`。
- 调研全文：见会话报告《MiChongs/sing-box 最新 beta 内核调研报告》（2026-12-14）。