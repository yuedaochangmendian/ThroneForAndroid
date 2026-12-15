# MiChongs/sing-box fork 取证报告（t2）

> 取证日期：2026-12-15（Asia/Hong_Kong）。
> 取证对象：MiChongs/sing-box 分支 `xiaobaf14g-testing`，tag `v1.15.0-beta.1-xiaobaf14g.1`，commit `2941ca39a0feb18290d9215ca9f216e7b7bf557b`。
> 方法：GitHub REST API（gh api）＋该 commit 的源码归档本地静态 grep（2,632 个文件）。未运行 Go/Android 编译，未下载/执行二进制。
> 判定图例：✅ 证实 ／ ❌ 证伪 ／ ⚠️ 无法核实。下列 GitHub 链接均为该 commit 的永久链接，2026-12-15 查阅。

## 0. 结论摘要

1. ✅ **自建 AAR 可行**：`cmd/internal/build_libbox/main.go` 的 `-target android` 走 `gomobile bind`，产出 `libbox.aar` 与 `libbox-legacy.aar`。`-javapkg=io.nekohasekai -libname=box` → Java 包 `io.nekohasekai.libbox`（SFA 的 Kotlin import 实测）。
2. ✅ **与 Throne 现用 `io.throneproj.mobile.*` 不是同一 JNI 面**：fork 无任何 `io.throneproj` 符号；Throne 侧 39 个 `Mobile.*` 符号 / 62 次出现（31 个文件 import）全部要经 Go shim 兼容层。
3. ✅ **androidArchList 4 架构**（arm64/arm/amd64/386），`getAndroidBindTarget()` 默认 `android` → gomobile 多 ABI；`-platform android/<goarch>` 可单架构。⚠️ **fork Release 只有 android-arm64-v8a 的 CLI tar.gz，无 .aar**；设计稿「ABI 仅 arm64-v8a」只对 Release CLI 成立，不适用于自建 AAR（且 sfa_library job 实际按 4 架构 4 份 libbox.aar 合并）。
4. ✅ **fork 无 xtls/xray-core**：go.mod/go.sum 零 xray 记录。删 xray 后可等价：VLESS 原生、REALITY、VLESS encryption(Vision)、XHTTP；无 XDRIVE / XUDP / finalmask。
5. ✅ `with_openvpn` / `with_openconnect` 不在 sharedTags；未开 tag 时为 include stub，报 `not included in this build`。
6. ✅ **分叉数据**：tag 落后分支头 1 个 commit（`09839630`）；相对 upstream `SagerNet/sing-box` 的 `v1.15.0-beta.1`：tag commit ahead 1551 / behind 0；相对 `reF1nd/sing-box:reF1nd-testing` 的 behind 74。
7. ❌ **设计稿有 3 处要订正**：`experimental/libbox` 是 **90 个 blob** 不是 94；`fork android 仅 arm64-v8a` 只指 Release CLI 产物（源码 4 ABI、workflow 4 份 AAR）；Hysteria1 源码仍有实现（`protocol/hysteria/quic.go` 用 `github.com/sagernet/sing-quic`，非 apernet/quic-go）——不能笼统说「无依赖或 stub」。

## 1. 基线、分叉与 Release 实测

| 项 | 实测 | 判定 | 证据 |
|---|---|---|---|
| 仓库 | `fork=true`，`parent=reF1nd/sing-box`，`source=SagerNet/sing-box`，`default_branch=xiaobaf14g-testing`，created `2026-04-13T17:29:38Z`，pushed `2026-12-14T05:07:45Z`，stars 133 / forks 11 | ✅ | [GET repos/MiChongs/sing-box](https://api.github.com/repos/MiChongs/sing-box) |
| Release | `v1.15.0-beta.1-xiaobaf14g.1`：`prerelease=true`，`published_at=2026-12-12T15:44:56Z`，`target_commitish=xiaobaf14g-testing`，40 个 asset，**`.aar` = 0**；4 个 android asset 全是 `android-arm64-v8a` CLI tar.gz（普通/-ebpf/-easytier/-ebpf-easytier） | ✅ | [release tag API](https://api.github.com/repos/MiChongs/sing-box/releases/tags/v1.15.0-beta.1-xiaobaf14g.1) |
| tag commit | `2941ca39a0feb18290d9215ca9f216e7b7bf557b`（type commit） | ✅ | [git/ref/tags](https://api.github.com/repos/MiChongs/sing-box/git/ref/tags/v1.15.0-beta.1-xiaobaf14g.1) |
| 分支头 | `098396306fd30242996374ee422810f5a9303430`，`2026-12-14T05:07:45Z` | ✅ | [branch xiaobaf14g-testing](https://api.github.com/repos/MiChongs/sing-box/branches/xiaobaf14g-testing) |
| tag→分支头 | `ahead_by=1, behind_by=0`，唯一 commit：`09839630 refactor(ebpf): ebpfguard 不再派生守护进程，改为以内核为准的进程内对账 (#4)` | ✅ 设计稿「tag 落后分支头」成立 | [compare](https://api.github.com/repos/MiChongs/sing-box/compare/v1.15.0-beta.1-xiaobaf14g.1...xiaobaf14g-testing) |
| 对 upstream | `SagerNet/sing-box: v1.15.0-beta.1 ... MiChongs:xiaobaf14g-testing` → ahead_by 1552, behind_by 0；**tag commit 直接比 → ahead 1551 / behind 0**（设计稿 1551 对应 tag） | ✅ | [compare](https://api.github.com/repos/SagerNet/sing-box/compare/v1.15.0-beta.1...MiChongs:xiaobaf14g-testing) |
| 对 reF1nd | `reF1nd/sing-box: reF1nd-testing ... MiChongs:xiaobaf14g-testing` → ahead_by 1552, **behind_by 74**（reF1nd-testing-next behind 76；testing behind 0） | ✅ 设计稿「分叉 74」成立 | [compare](https://api.github.com/repos/reF1nd/sing-box/compare/reF1nd-testing...MiChongs:xiaobaf14g-testing) |
| Smart 重写 | `protocol/group/smart.go` 最近提交 `a0b9d9b09f300c28096bad2a9a1c85e81b434dcc`（2026-10-29）：`feat(smart): 重写 Smart 策略组，合并 honk 综合评分与 mihomo Smart` | ✅ | [commits?path=protocol/group/smart.go](https://api.github.com/repos/MiChongs/sing-box/commits?path=protocol/group/smart.go) |
| 文件规模 | 该 commit 的 git tree：2,937 个 blob（未 truncated）；`experimental/libbox/*` **90 个 blob**、`daemon/*` 23 个 blob。**设计稿称 libbox 94 个文件 → ❌ 实测 90** | ✅ 实测 / ❌ 证伪 94 | git tree API（截断为 false） |
| Go 版本 | go.mod `module github.com/sagernet/sing-box`，`go 1.26.11`（go.mod:1,3）。Throne 的 CI action 设 `go-version: 1.27.5`（.github/actions/throne-core/action.yml:39）——需按 fork go directive 核（1.27.5 可编 1.26 module，未编译实测） | ⚠️ 未编译 | go.mod:1-3 |

## 2. 移动面盘点和 Throne Mobile.* 对照

### 2.1 fork 的 gomobile 面（experimental/libbox，90 blob）

- 顶层入口：`Setup(*SetupOptions) error`（setup.go:115）、`ReloadSetupOptions`(90)、`SetLocale`(124)、`Version()`(131)、`GoVersion()`(135)、`FormatBytes/FormatMemoryBytes/FormatDuration/FormatBitrate/FormatNATMapping/FormatNATFiltering/FormatFQDN/ProxyDisplayType`(139-205)。
- `SetupOptions`（setup.go:49-66）字段：BasePath, WorkingPath, TempPath, FixAndroidStack, CommandServerListenPort int32, CommandServerSecret, LogMaxLines, Debug, CrashReportSource, AppVersion, AppMarketingVersion, OomKillerEnabled, OomKillerDisabled, OomMemoryLimit, PowerReportEnabled, PlatformMetadata。**没有 Throne 的 xray 字段**。
- `CommandServer`（command_server.go:32）：`NewCommandServer(handler, platformInterface)`(55)、`Start`(140)、`Close`(185)、**`StartOrReloadService(configContent, options *OverrideOptions)`(201)**、`CloseService`(217)、`WriteMessage`(221)、`SetError`(225)、`NeedWIFIState`(229)、`NeedFindProcess`(237)、`Pause`(247)、`Wake`(263)、`WakeNow`(278)、`RecordScreenState`(286)、`ResetNetwork`(293)、`UpdateWIFIState`(301)、`NewHTTPClient`(309)。
- `CommandClient`（command_client.go，44 个导出方法）：`Connect`(260)、`ConnectWithFD`(264)、`Disconnect`(343)、`SelectOutbound`(586)、**`URLTest(outboundTag)`(599)**、`SetClashMode`(611)、`CloseConnection(s)`(623/635)、`ServiceReload`(645)、`ServiceClose`(655)、`ClearLogs`(665)、`GetSystemProxyStatus`(675)、`SetSystemProxyEnabled`(685)、`TriggerGoCrash`(697)、`TriggerNativeCrash`(709)、`TriggerOOMReport`(721)、`GetDeprecatedNotes`(731)、`GetStartedAt`(750)、`GetAPIVersion`(760)、`SetGroupExpand`(770)、`StartNetworkQualityTest`(783)、`StartSTUNTest`(859)、订阅/端点类：`SubscribeTailscaleStatus`(976)、`SubscribeOpenConnectStatus`(1002)、`SubscribeOpenVPNStatus`(1058)、`SubscribeIKEv2Status`(1071)、`SubscribeUSBIPServerStatus`(989)、`SubscribeTaildropInbox`(1381)、`StartTailscalePing`(1152)、`StartTailscaleSSHSession`(1207)、`ProvideUSBDevices`(1325)、`SendTaildropFiles`(1394) 等。
- `CommandClientHandler`（command_client.go:48-60）：Connected, Disconnected, SetDefaultLogLevel, ClearLogs, WriteLogs, WriteStatus, WriteGroups, WriteOutbounds, InitializeClashMode, UpdateClashMode, WriteConnectionEvents。`CommandClientOptions`: StatusInterval、AddCommand（39-46）。
- 配置：`ParseConfig`(config.go:51)、`CheckConfig`(56)、`GenerateConfigSchema`(270)、`FormatConfig`(278)、`HasTunInbound`(293)。
- 平台层：`PlatformInterface`（platform.go:5 起，30+ 方法左右，如 Initialize/OpenInterface/ProcessPlatformOptions/CreateDefaultInterfaceMonitor/NetworkInterfaces/FindConnectionOwner/SendNotification/ReadWIFIState/LocalDNSTransport 等）、`PlatformUser`(67)、`ConnectionOwner`(89)、`NetworkInterface`(125)、`WIFIState`(139)、`Notification`(153)、`InterfaceUpdateListener`(113)；`TunOptions`（tun.go:18）、`RoutePrefix`(42)；`monitor.go` 的 `platformDefaultInterfaceMonitor` 等。
- 其它：`NewPProfServer`（pprof.go:14）、`NetworkQualityTest`（networkquality.go:10，Start:20）、`OOMRecorderOptions`（oom_report.go:40）、`PromoteOOMDraft`(249)、`ProfileEncoder/Decoder`（profile_import.go）、`Panic`/`power_report` 等。
- daemon：`daemon/started_service.proto` 共 **45 个 rpc**。关键：`URLTest`(21)、`SelectOutbound`(22)、`SubscribeStatus`(14)、`SubscribeGroups`(15)、`SubscribeOutbounds`(32)、`SubscribeConnections`(25)、`GetEBPFDiagnostics`(30)、`StartNetworkQualityTest`(33)、`StartSTUNTest`(34)、`SubscribeOpenVPNStatus`(53)、`SubscribeOpenConnectStatus`(50)、`SubscribeIKEv2Status`(56)、Tailscale/Taildrop/USBIP 系列。完整的 45 个 rpc 见 proto 9-57 行。**没有** AutoSelector / tests / diagnostics 的对应 rpc。

### 2.2 Throne 现用 `Mobile.*` 39 符号 / 62 次的逐项对照

（计数：对 `app/src/main/**/*.kt` 正则 `Mobile\.([A-Za-z_][A-Za-z0-9_]*)` 统计，2026-12-15；31 个文件出现 `io.throneproj.mobile` import。与设计稿 §1.1 的 39/62/31 一致 ✅）

| Mobile 符号 | 次数 | fork 对应 | 判定 |
|---|---:|---|---|
| setup | 1 | libbox.Setup(*SetupOptions) setup.go:115 | 可直映（字段要改） |
| setLogSink | 1 | CommandClientHandler.WriteLogs / handleLogStream command_client.go:435 | 需 shim 适配（流式） |
| newInstance | 1 | CommandServer.StartOrReloadService command_server.go:201 | 需 shim 适配 |
| version | 1 | libbox.Version setup.go:131 | 可直映 |
| goVersion | 1 | libbox.GoVersion setup.go:135 | 可直映 |
| xrayVersion | 1 | 无（xray 删除） | fork 完全没有 |
| checkConfig | 2 | libbox.CheckConfig config.go:56 | 可直映 |
| checkXrayConfig | 4 | 无（xray 删除） | fork 完全没有 |
| startURLTest | 4 | CommandClient.URLTest(outboundTag) command_client.go:599 → StartedService.URLTest started_service.go:718 | 需 shim 适配（见 2.3） |
| stopTests | 5 | 无 rpc / 无 cancel API | fork 完全没有 |
| startIPTest | 1 | 无 | fork 完全没有 |
| startServiceTest | 1 | 无 | fork 完全没有 |
| parseServiceChecks | 1 | 无 | fork 完全没有 |
| startSpeedTest | 1 | StartNetworkQualityTest command_client.go:783（语义不同，Apple networkQuality 式） | 需 shim 适配 |
| querySpeedTest | 2 | 无 | fork 完全没有 |
| testRoute | 1 | 无 | fork 完全没有 |
| scanProbe / queryScan / stopScan / scanURLTest / scanCheckNetwork | 各 1 | 无 | fork 完全没有 |
| warpRegister | 1 | 无 | fork 完全没有 |
| genQuicSignature | 1 | 无 | fork 完全没有 |
| captureDiagnostics | 1 | 无直接；NewPProfServer pprof.go:14、GetEBPFDiagnostics proto:30、OOMRecorderOptions oom_report.go:40 | 需 shim 适配 |
| stopDiagnostics | 1 | 无 | fork 完全没有 |
| setScreenOff | 3 | CommandServer.RecordScreenState command_server.go:286 | 可直映 |
| resolveDomains | 1 | 无 | fork 完全没有 |
| LogLevelTrace/Warn/Panic/Fatal/Error/Info/Debug（7 个） | 3/3/2/2/2/2/2 | 无 libbox 同名常量；daemon.LogLevel enum 0..6（started_service.pb.go）＋SetDefaultLogLevel int32 | 需 shim 适配（常量映射） |
| InterfaceTypeWIFI/Cellular/Ethernet/Other（4 个） | 各 1 | constant/network.go:13-16 | 可直映 |
| DNSModeDisabled | 1 | experimental/libbox/tun.go:13 | 可直映 |

另：设计稿 §1.1 的 Instance.* 方法（start/pause/wake/resetNetwork/updateRuleSets/updateWIFIState/needWIFIState/watchVPNStatus/newTrafficReader/localDNSFailure/queryAutoSelectors/autoSelectorAction/query/startServiceTest/testRoute）中：pause/wake/resetNetwork/updateWIFIState/needWIFIState 有 CommandServer 同名（247/263/293/301/229）；updateRuleSets/watchVPNStatus/localDNSFailure/queryAutoSelectors/autoSelectorAction/query 等无对应。`queryAutoSelectors`/`autoSelectorAction`：fork 的全部组类型只有 selector/urltest/loadbalance/smart（constant/proxy.go:61-66），**无 AutoSelector 类型**。

### 2.3 URLTest 语义核验（重点）

- ✅ **仅 STARTED 服务**：started_service.go:718-725 开头 `if s.serviceStatus.Status != ServiceStatus_STARTED { return nil, os.ErrInvalid }`（720-723）；outbound 不存在时 NotFound 728-730。
- ✅ **分支**：`*group.URLTest` → `go urlTest.CheckOutbounds()` 735-736；`adapter.LoadBalanceGroup` → `go loadBalance.URLTest(ctx)` 737-738；其他 `adapter.OutboundGroup`（选择器）→ `group.URLTestOutbounds(ctx, outboundManager, historyStorage, logger, outbounds, "", 0, true)` 739-744；**单个出站** → `historyStorage.Prober().Probe(...)` 745-763，成功 `StoreURLTestHistory{Time, Delay}`、失败 `DeleteURLTestHistory(outboundTag)`（755/758-762）。
- ✅ **无 per-node error / inconclusive / connect-only 文本**：`GroupItem` 只有 `tag,type,urlTestTime,urlTestDelay`（started_service.proto:129-134）；失败表现为 history 被删 / delay 0。`ProbeResult.Err`（common/urltest/prober.go:35）在 daemon 路径只 logger.Debug 后被丢掉（urltest_batch.go 里日志）。
- ✅ **无自定义 URL / timeout 入参**：`URLTestRequest{ outboundTag = 1 }` 只有一个字段（proto:136-138）；URL 用组配置 `URLTestOutboundOptions.URL` 或默认 `DefaultLink`（common/urltest/urltest.go:26）；timeout 固定 `C.TCPTimeout`（started_service.go:750）。
- ✅ **无 stopTests 取消**：45 个 rpc 里没有任何 URL test cancel；`URLTest` 是 fire-and-forget goroutine（go 关键字 736/738/744/746）。
- ✅ 可复用的批量探针：`protocol/group/urltest_batch.go:93` `URLTestOutbounds(ctx, outboundManager, history, logger, outbounds []adapter.Outbound, link string, interval time.Duration, force bool) map[string]uint16`（并发 batch，10 并发 `batch.WithConcurrencyNum[any](10)`）；`common/urltest/prober.go:17/23/35/62` 的 Prober/ProbeRequest/ProbeResult（有 `Link`, `Timeout`, `Since`, `Status *StatusMatcher`）——**shim 重建「批量探针 box」和 per-node error 的原料**。

## 3. AAR 可行性（-target android → gomobile bind）

- ✅ `cmd/internal/build_libbox/main.go:41-50`：switch target 的 `android` 分支 → `buildAndroid()`；`-target` 默认值本身就是 android（`:31`）。
- ✅ `getAndroidBindTarget()`（main.go:134-141）：有 `-platform` 用 platform；debug 用 android/arm64；否则 `"android"`。`androidArchList`（main.go:278-283）四项：arm64→arm64-v8a、arm→armeabi-v7a、amd64→x86_64、386→x86。
- ✅ `buildAndroidVariant`（main.go:143-161）的 gomobile 参数：`bind -v -o <OutputName> -target <bindTarget> -androidapi <API> -javapkg=io.nekohasekai -libname=box -tags ... ./experimental/libbox`（:150-151 明确 javapkg/libname；:161 包）。产出：主 `libbox.aar`（SDK24, mainTags: sharedTags；:194-198）、legacy `libbox-legacy.aar`（SDK21，filter with_naive_outbound；:206-210）；有目录就 copy 到 `../sing-box-for-android/app/libs`（:171-179）。
- ✅ **sfa_library job** 在 workflow `.github/workflows/xiaobaf14g-release.yml`：:638 matrix `go_arch: ['386', amd64, arm, arm64]`；:699 `go run ./cmd/internal/build_libbox -target android -platform "android/${GO_ARCH}"`；:701 产出 libbox.aar/libbox-legacy.aar；:705 upload `libbox-android-<go_arch>`。SFA job :785-806 下载 4 份，必须 4 份都齐（:798-801），`cmd/internal/merge_aar` 合并、copy 到 clients/android/app/libs（:805）。→ fork 的 gomobile 绑定库本身就是 4 ABI。**CLI Release 的 android-arm64-v8a only 不是 AAR 的限制**。
- ✅ 生成的 Java 包名：SFA `app/src/main/java/io/nekohasekai/sfa/bg/BoxService.kt` 里有 `import io.nekohasekai.libbox.CommandServer` 等 → 包 `io.nekohasekai.libbox`，`Libbox` 顶级类。
- ⚠️ 叠加 Throne 移动层所需改动（判断）：Throne 的核心移动层在 `throneproj/Throne@8255e92e.../core/mobile/*.go`（26 个文件，含 xray.go），package 名 `mobile`，`mobile.go:1-16` 的 import 里既有 `github.com/sagernet/sing-box/...` 也有 `github.com/xtls/xray-core/core`、blank import `github.com/xtls/xray-core/main/distro/all`。fork 的 module 也叫 `github.com/sagernet/sing-box`（go.mod:1），所以 core/mobile 的 sing-box import 可直接指向 fork；需要删 xray 相关文件/import（xray.go 等）。要把导出包名回到 `io.throneproj.mobile`，需要把 build_libbox 的 `-javapkg=io.nekohasekai -libname=box` 改为 `-javapkg=io.throneproj -libname=mobile`（gomobile 包名规则），并在 shim 里补齐原 39 个 Mobile.* 签名（以及 Instance.* 等）。以上为代码阅读推断，未做编译。

### 3.1 构建 tags 缺口（sharedTags 行 main.go:73）

`sharedTags`（main.go:73）实际：`with_quic, with_wireguard, with_utls, with_naive_outbound, with_clash_api, with_xhttp, with_ikev2, badlinkname, tfogo_checklinkname0`；:76 再加 `with_tailscale, ts_omit_logtail, ...`。**没有 with_openvpn / with_openconnect**（全文只出现在 `include/openvpn*.go` / `include/openconnect*.go`）。`include/openvpn_stub.go:1` 是 `//go:build !with_openvpn`，:19 返回 `OpenVPN is not included in this build, rebuild with -tags with_openvpn`；openconnect_stub.go 同（:1 / :19）。→ 设计稿「android tags 下是 stub」✅。

### 3.2 依赖/协议存在性实测（对源码全树 + go.mod）

| 设计稿断言 | 实测 | 判定 |
|---|---|---|
| 无 xray-core | go.mod / go.sum 零 xray / xtls/xray-core 记录（go.sum 627 行，xray 0 行）；源码仅 provider/parser 等 7 个 go 文件提到 xray 的字样 | ✅ |
| 无 speedtest-go | 全树 go 文件 `speedtest` 0 命中 | ✅ |
| 无 mieru | 仅 provider/parser/clash.go:63 `mieru is not implemented`（其它 2 处测试） | ✅ |
| 无 Lua | 全树无 `\blua\b` 命中 | ✅ |
| 无 kcp | 仅 parser 将 kcp 标 unknown / 测试；无实现 | ✅ |
| 无 apernet/quic-go（Hysteria1） | go.mod 无 apernet；但 fork 有 `protocol/hysteria/*` 且 `protocol/hysteria/quic.go` 用 `github.com/sagernet/sing-quic`（非 apernet） | ❌ 表述不准：Hysteria1 有实现 |
| pion(DTLS/STUN) 缺 | go.mod 有 `github.com/pion/dtls/v3 v3.1.5 // indirect`、pion/logging、pion/transport v4；无 `stun` 包记录 | ⚠️ 部分：dtls 间接存在，支持面未核 |
| with_xhttp 不算 xray-core | sharedTags main.go:73 含 with_xhttp；有 transport/v2rayxhttp/*（39 个 path，含 reality.go）；无 xtls import | ✅ 原生传输 |

删 xray 后的等价边界（读源）：fork 有 `protocol/vless/outbound.go`、`common/tls/reality_client.go`、`protocol/vless/encryption/vision.go`（xtls-rprx-vision 相关）、`transport/v2rayxhttp`。全树无 `xdrive` / `xudp` / `finalmask` path → XDRIVE/XUDP/finalmask 等 Xray 专有扩展无对应。custom Xray 全配置是 Xray JSON 模型，sing-box 只有自己的 config schema → 不能等价，删 xray 必须按共识整族下线（用户已确认）。

## 4. 5 组 shim 能力可复用实现定位（按共识）

### A · URL 测试语义组（批量探针 box + error/inconclusive + stopTests + 自定义 URL/timeout）
- `common/urltest/prober.go:17` `type Prober`；`:23` `ProbeRequest{Tag, Link, Status *StatusMatcher, Dialer, Timeout, Since}`；`:35` `ProbeResult{Delay, Err, Time}`；`:62` `Probe(ctx, request)`：跨一切共享同一 box 的去重（注释：same outbound/URL/status 正在跑/已跑在 horizon 后则复用）。——把 `Err` 收起来就重建 per-node error 文本；`Link`/`Timeout` 就是自定义 URL/timeout。
- `common/urltest/urltest.go:179` `URLTestWithStatus(ctx, link, detour, matcher)`；`:26` `DefaultLink`；期望状态 matcher `common/urltest/expected_status.go`。
- `protocol/group/urltest_batch.go:93` `URLTestOutbounds(ctx, outboundManager, history, logger, outbounds []adapter.Outbound, link string, interval time.Duration, force bool) map[string]uint16`（并发 `batch.WithConcurrencyNum[any](10)`）——可作批量探针 box 内核。注意它只返回 map[string]uint16，error 在内部丢弃（logger.Debug）；要 error 就改成直接调 Prober 逐节点。
- `protocol/group/urltest.go:315` `(*URLTest).CheckOutbounds()`、`:880` `(*URLTestGroup).CheckOutbounds(ctx, force)`。
### B · per-tag traffic reader（TrafficUpdater）
- 现状：`Status`（daemon/started_service.proto:104-114）只有 `memory, goroutines, connectionsIn, connectionsOut, trafficAvailable, uplink, downlink, uplinkTotal, downlinkTotal`；`StatusMessage`（experimental/libbox/command_types.go:29-39）同构 → **只有总量，无 per-tag 增量**。`SubscribeStatus` (proto:14) 只给总量。
- 可复用：`SubscribeConnections`（proto:25）、`ConnectionEvent`（command_types.go:92 起）有 `UplinkDelta, DownlinkDelta`、`Connection` 有 `FromOutbound, Outbound, Chain()`（command_types.go:270-297）→ 可按 FromOutbound 聚合出 per-tag 增量；`Connection.Uplink/ Downlink` 也有累计。另有 `SubscribeOutbounds`（proto:32）。
### C · AutoSelector（Throne 自有 autoselector）
- fork 的组类型仅有 `TypeSelector/TypeURLTest/TypeLoadBalance/TypeSmart/TypeSmartLoadBalance/TypeSmartRegion`（constant/proxy.go:61-66），全树 grep `AutoSelector` / `autoselector` = 0；libbox CommandClient 也无 queryAutoSelectors/autoSelectorAction 方法。
- 可借：`SelectOutbound`(command_client.go:586)、`SetClashMode`(611)、`SubscribeGroups`/`SubscribeOutbounds`（handler `WriteGroups`/`WriteOutbounds` command_client.go:54-56）以及 `protocol/group/smart*.go`/`common/smart`（smart 组）。但 AutoSelector 语义与 Throne 自有类型不同 → 按共识 C，要 shim 自己实现原 AutoSelector 语义 + queryAutoSelectors/autoSelectorAction。
### D · captureDiagnostics
- 无 captureDiagnostics/stopDiagnostics RPC。可复用：`experimental/libbox/pprof.go:14` `NewPProfServer(port int)`；`daemon/started_service_ebpf.go:11` `GetEBPFDiagnostics`（proto:30）；`experimental/libbox/oom_report.go:40` `OOMRecorderOptions`、:249 `PromoteOOMDraft`；`experimental/libbox/networkquality.go` 等。`NewPProfServer.Start`(22)/Close(31) `pprof.go`。
### E · testRoute / startIPTest / startServiceTest / startSpeedTest
- testRoute: 无 rpc/无类型（45 rpc 无 test route）→ 必须 shim 自建。
- startIPTest: 无。
- startServiceTest / parseServiceChecks: 无。
- startSpeedTest/querySpeedTest: fork 只有 `CommandClient.StartNetworkQualityTest`（command_client.go:783；proto:33；`experimental/libbox/networkquality.go:10` `NetworkQualityTest`，:20 `Start(configURL, serial, maxRuntimeSeconds, http3, handler)`）与 `StartSTUNTest`（859；proto:34）——语义是 Apple networkQuality 式 RPM/容量/空闲延迟，**不是** Throne 的 SpeedTest 语义；shim 需按 Throne 语义重建。

## 5. 与设计稿的事实差异汇总（建议在决策稿/主文档订正）

| 设计稿原文 | 复核 |
|---|---|
| §1.2 experimental/libbox 94 文件 | ❌ 实测 90 blob（git tree @2941ca，未 truncated） |
| §3.2「fork android 仅 arm64-v8a」 | ⚠️ 仅 Release CLI。源码 androidArchList 4 架构 + sfa_library 4 ABI AAR 实测 |
| §3.4「pion(DTLS/STUN) / apernet/quic-go(Hysteria1) 缺」 | ⚠️ pion dtls 是 indirect 依赖；Hysteria1 有 `protocol/hysteria` 实现（sagernet/sing-quic） |
| §1.2「URLTest 仅 STARTED / 单出站 Prober / 无 per-node error / 无 URL timeout 入参 / 无 stopTests」 | ✅ 全部 code-level 证实（见 §2.3 行号） |
| §1.2 with_openvpn/with_openconnect 未在 android tags | ✅ sharedTags(main.go:73) 不含；stub 行 19 报错文案 |
| §3.1 xray-core 全链路缺 | ✅ go.mod/go.sum 零 xtls；fork 无 xray JNI |
| §3.8 维护面 tag 落后分支头、prerelease、Smart 10-29 重写 | ✅ 分别见 §1 表（1 commit / prerelease / a0b9d9b） |
| §3.4 mieru / speedtest-go / Lua / kcp | ✅ 无实现（mieru 仅 parser 报 not implemented; kcp 仅 unknown） |

## 6. 取证方法与复现

- GitHub API 一律 `gh api`（web_fetch 本机 401 不可用）。重试 5 次、每次间隔约 0.8s（GitHub TLS 偶发超时）。
- tag 源码归档：codeload zip → `E:\dsh\fork-analyst-files\src\sing-box-2941ca39a0feb18290d9215ca9f216e7b7bf557b`（本地 grep 2,632 文件）；归档大小 5,560,326 bytes。
- 查阅日期 2026-12-15；本文件所有行号以 commit 2941ca 为准（`raw` 与 zip 同源）。
- 未做：编译/运行/二进制反编译；未访问用户其他目录。

（完）
