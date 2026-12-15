# MiChongs/sing-box 内核迁移设计（v1.15.0-beta.1-xiaobaf14g.1）

状态：**设计/评估稿，未开工**（2026-12-14 原状态）→ **2026-12-15 已定稿待实施，见 §0.0**。目标读者：ThroneForAndroid（coui-ui 分支）维护者。
基线：ThroneCore AAR `THRONE_CORE_REF=8255e92e`（libthrone.so，sing-box v1.15.0-beta.1 + xray-core 26.11.9，go1.27.5）。
迁移对象：MiChongs/sing-box `v1.15.0-beta.1-xiaobaf14g.1`（2026-12-12，prerelease；谱系 SagerNet → reF1nd → MiChongs，`xiaobaf14g-testing` 分支；与上游 beta.1 ahead 1551 / behind 0）。
取证方式：GitHub API（tag 源码/workflow/文档）+ 下载 android-arm64 产物做 SHA256/ELF/依赖/字符串实测 + 本仓库调用点 grep。未真机运行 fork 产物（仅 arm64，模拟器 x86_64）。

## 0.0 交付状态、共识与订正（2026-12-15）

> 本节由集成（t7）回写，2026-12-15 经 t34 最终集成更新至最新（t29/t31 定稿见「后续定稿（t29/t31）」段）。本稿其余章节保留 2026-12-14 评估原貌，**不再作为实施依据**；落地以 `openspec/changes/michongs-core-migration/` 为准。

### 状态

**已定稿待实施（最终，2026-12-15）**：换核变更 `openspec/changes/michongs-core-migration/`（5 个批次、10 个 delta spec）与 COUI-Kit 变更 `openspec/changes/coui-kit-migration/`（9 个批次）**同一发布**、共享文件串行（见 `docs/design/michongs-coui-release-orchestration.md`）。换核变更已按 t29 定稿：**不提供回退包**、删除存量前**自动导出全量备份**；已通过 t32 核验（`docs/design/michongs-coui-release-verification-report.md`）与 t33 评审 pass（早前 t5 第 2 轮 / t6 第 3 轮见 `docs/design/michongs-verification-report.md`）。尚未改动任何代码：工作树只有文档与诊断脚本，无 `app/` 与构建文件改动，未 commit/push。

### 交叉链接

| 文档 | 内容 |
|---|---|
| `docs/design/michongs-core-audit.md` | Throne JNI 调用面与 xray 删除面审计（t1），配 `tools/diagnostics/michongs_core_audit.py` |
| `docs/design/michongs-fork-evidence.md` | fork 移动面 / 构建 tags / ABI / URLTest 语义取证（t2） |
| `docs/design/michongs-core-decision.md` | 落地方案与下线清单（t3；§9 为 CI/真机矩阵，§10 为已落定冲突） |
| `docs/design/michongs-verification-report.md` | 静态校验与证据核验（t5） |
| `docs/design/michongs-coui-release-orchestration.md` | 换核 + COUI-Kit 同一发布：合并批次顺序、共享文件冲突处理、合并验证矩阵（t31） |
| `docs/design/michongs-coui-release-verification-report.md` | t29/t30/t31 修订后的统一核验报告（t32） |
| `openspec/changes/coui-kit-migration/` | COUI-Kit 变更（t30 修订）：proposal / design / tasks / 3 个 delta spec |
| `openspec/changes/michongs-core-migration/` | 提案（t4）：proposal / design / tasks / `specs/*` |

### 用户已确认共识（2026-12-15 逐题确认，10 条）

1. 接驳：Go shim 兼容层——把 ThroneCore 移动层移植到 fork 基线，对外仍导出 `io.throneproj.mobile.Mobile` 原签名，App Kotlin 调用面基本不动。
2. 删 xray：整族全删（xrayvless 类型/设置页/链接键/导入、custom Xray 全配置、StartOptions xray 字段与侧车生命周期、checkXrayConfig/xrayVersion、XrayGeoAssets/geo 设置页、xray mux 设置键、相关字符串）。XHTTP 保留（sing-box 原生 `with_xhttp`，非 xray 依赖）。
3. 需补 shim 的能力组：A URL 测试语义组（批量探针 box、per-node error/inconclusive、stopTests 取消、自定义 URL/timeout）；B per-tag traffic reader；C AutoSelector；D captureDiagnostics；E testRoute + startIPTest + startServiceTest + startSpeedTest。**（C 与 E 中的测速已被同日补充决议改为下线，见下）**
4. 明确下线（不补 shim、移除入口）：scan*、warpRegister/genQuicSignature、resolveDomains、OpenVPN/OpenConnect 挑战应答。
5. 换核与删 xray 合并为同一批次（无中间版）。
6. ABI：发布仅 arm64-v8a；保留 `THRONE_VERIFY_ABI=x86_64` 验证构建；同步 Helpers.kt、release_assets.py、README 与 throne-core 的 ABI 断言。
7. 基线跟踪：`THRONE_CORE_REF=refs/heads/xiaobaf14g-testing`，CI 每次构建解析分支 head SHA 写入 `THRONE_CORE_SHA`/缓存键/构建元数据；repository-governance 同步允许分支引用。
8. 存量 xray 配置（t29 定稿）：升级后首次启动、删除不再支持的配置前**先自动导出全量 `.thrbackup`**（WebDAV 已配置优先直传，否则一次 SAF；失败或取消不删除，二次确认可跳过）；备份成功后提示一次并确认后删除并清理相关设置键、写日志；备份恢复/订阅导入遇到 xrayvless 或 custom-Xray 直接丢弃。
9. 回退：**不保留任何回退包**（无 `core` flavor、无 `app/src/{legacy,newcore}` 源集、无旧核 AAR/schema、无按 flavor 依赖）；升级后首次启动、删除不再支持的配置之前**自动导出全量 `.thrbackup`**（WebDAV 优先 / SAF 一次选择 / 失败或取消不删除 / 二次确认可跳过）。**（t29 定稿，覆盖本条原 flavor 表述）**
10. shim 源码：新增顶层 `core-shim/`（Go module + 构建脚本；AutoSelector 下线后不含 fork 树覆盖文件）；CI checkout 上游 @THRONE_CORE_REF 后叠 shim 再 build；缓存键 = 上游 SHA + shim 内容哈希 + 构建脚本哈希；repository-governance 同步修订。

### 同日补充决议（覆盖共识 3 / 9 的部分条目）

- **AutoSelector 下线**（覆盖共识 3 的 C 组）：移除 App 侧类型/UI/数据与 `openspec/specs/auto-selector/` 主规范；不引入 fork smart 组；`core-shim` 不带 autoselector overlay。
- **测速下线**（覆盖共识 3 的 E 组测速）：`startSpeedTest` / `querySpeedTest` 移除，不引入 `Mahdi-zarei/speedtest-go`；E 组只保留 testRoute / startIPTest / startServiceTest / parseServiceChecks。
- **协议缺口**：`mieru` / `trusttunnel` / `dnstt` / `masterdns` 与 F 组一起下线；存量按 t29 定稿（先自动备份再删除）、导入直接丢弃；修订 outbound-protocols。
- **connect-only**：只移除产生路径（App 侧 `addVPNEndpointTag`/`onVPNStatus` 用法删除，Go 侧 `TestRequest.AddVPNEndpointTag`/`URLTestHandler.OnVPNStatus` 不移植）；`exitsThroughVpn()` 保留并迁移为恒 false（仍被 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用）；`ProxyEntity.LATENCY_CONNECT_ONLY = -2` 保留常量与全部读取/渲染分支，存量 -2 行继续按 connect-only 渲染、本批不迁移。
- **删除顺序**：先迁出 `upgradeXrayFinalmask`（`outbound/common/XrayStreamSetting.kt:740,2263,2308`），再删 `XrayStreamSetting.kt`。

### 订正对照（原断言 → 订正 → 依据）

| 位置 | 原断言 | 订正 | 依据 |
|---|---|---|---|
| §0 第 1 条、§4 路径 A | fork 不发 AAR；路径 A 不可行 | Release 确无 `.aar`，但源码 `cmd/internal/build_libbox/main.go` 的 `-target android` 走 gomobile bind，可自建 `libbox.aar`；真正障碍是 JNI 面为 `io.nekohasekai.libbox`（`-javapkg=io.nekohasekai -libname=box`）与 `io.throneproj.mobile` 不兼容，仍需 shim | t2 |
| §0、§3.2 | fork android 仅 arm64-v8a | 仅指 Release CLI 产物；源码 `androidArchList` 含 arm64/arm/amd64/386。发布仅 arm64 是产品决定（共识 6），不是能力限制 | t2 |
| §1.2 | `experimental/libbox`（94 文件） | 实测 90 文件 | t2 |
| §1.1 | `io.throneproj.mobile.*` 31 个类型 | 30 个不同 import 类型名（3 个 `as` 别名）；31 是 import 的 `.kt` 文件数；`Mobile.*` 39 符号 / 62 次出现成立 | t1 |
| §1.1 | StartOptions xray 字段 `BoxInstance.kt:147-160` | 实测 `BoxInstance.kt:149-158`（`ensureXrayAssets` 在 `:94-110`） | t1 |
| §3.4 | pion(DTLS/STUN) / apernet/quic-go(Hysteria1) 无依赖或 stub | Hysteria1 有实现（sing-quic，非 apernet）；pion dtls 为 indirect；mieru / speedtest-go / Lua / kcp 确无实现 | t2 |
| §3.8 | tag 落后分支头 | tag commit `2941ca39` 落后分支头 `09839630` 仅 1 个提交；共识 7 改为跟踪分支头 | t2 |
| §0 第 2 条、§4 路径 C 第 2 项、§6.4 | 自补 xray-core / 移植 Smart 思想到 AutoSelector | 已被用户决策否决（删 xray 整族、不新增功能） | 共识 2/3 与补充决议 |
| §4 路径 C 第 6 项、§5、§7 | 估时 5–7 周；P0–P6 阶段；验收清单 | 由 `tasks.md` 批次 1–5 与 `decision.md` §9 取代（t29 撤掉 flavor 批次后为 5 批） | t4 / t3 / t29 |

### 交付清单

- 本文件（状态与订正回写）
- `docs/design/michongs-core-audit.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-core-decision.md`、`docs/design/michongs-verification-report.md`
- `openspec/changes/michongs-core-migration/`：`.openspec.yaml`、`proposal.md`、`design.md`、`tasks.md`，以及 `specs/` 下 10 个 delta（auto-selector、backup-restore、connectivity-testing、diagnostics-logging、i18n、outbound-protocols、profile-management、proxy-connection、repository-governance、settings-storage）
- `tools/diagnostics/michongs_core_audit.py`（可复跑审计脚本）

### 实施追加共识（2026-12-15 grilling）

- 本地 Go + Gradle 全套验证允许；M1 构建链修复 amend 进 M1，M2 / M3 / M4 分 3 个 commit 一起 push，再统一 CI。
- 备份范围以 Android 实际为准：**不扩展 OTP/icons**（Android 无 OTP 数据；icons 是桌面托盘图标且写 false）；全量备份 = profiles + routes + settings + ipLists 等全部 Android 数据。
- 范围：只保留 MiChongs 内核有的功能，不引入 xray / 新功能；文档与 openspec 随 M2 commit 合入。

### 必须由 CI / 真机完成的验证清单（本地不可执行）

| 步骤 | workflow / job | 预期 | 需回传证据 |
|---|---|---|---|
| tasks 1.7 | `aar.yml` / `build-aar` | AAR 与 schema 产出，`Mobile.class` / `go/Seq.class` 断言通过，`jni/arm64-v8a/libthrone.so` 存在 | workflow 链接、`unzip -l` 清单、schema 校验输出、`THRONE_CORE_SHA` / `THRONE_SHIM_SHA` |
| tasks 1.8 | `preview.yml` 不适用 | App 仍引用已删除符号，APK 不可编译（须等批次 2、3） | — |
| tasks 2.10 | `preview.yml` / `preview` ×2（默认；`verify_abi=x86_64`） | 两次构建与 lint 通过；验证构建时同一 AAR 含 arm64+x86_64，x86_64 split 不进 Release | 两个 workflow 链接、APK 列表、apksigner/zipalign |
| tasks 2.11 | 真机 | 主链路；URL 测试（error/inconclusive、取消、自定义 URL/timeout；不产生新 connect-only、存量 -2 仍渲染）；IP/服务/路由测试；升级后首次启动的自动全量备份（WebDAV 直传 / SAF）、备份成功后才提示并删除、导出失败或取消不删除；导入/恢复丢弃 xray；非 xray 数据零丢失 | logcat 片段、截图、迁移日志、清理前后 profile 数量对比 |
| tasks 3.12 | `preview.yml` / `preview` + 真机 | 构建通过；已下线功能入口不可见且无残留崩溃 | workflow 链接、菜单与测试面板截图 |
| tasks 4.7 | `preview.yml` / `preview` | 产物仅 arm64-v8a APK + `SHA256SUMS`（`release.yml` 本批不适用） | artifact 文件列表 |
| tasks 5.1 | 真机完整回归矩阵（`decision.md` §9） | 主链路、测试面、per-tag 流量与诊断、升级前自动全量备份、存量清理、数据无损 | 逐项截图与日志 |
| tasks 5.3 | `release.yml` / `release` | 仅 arm64-v8a APK + `SHA256SUMS` + `throne-update.json` | Release 页面与校验和 |

本地只跑静态校验：`py_syntax_check.py`、`michongs_core_audit.py`（按 tasks 2.8 / 3.10 门禁）、`i18n_coverage.py`（按输出口径判定，不以退出码 0 为门禁）。

### 后续定稿（t29/t31，覆盖上文 flavor 时代内容）

- **回退形态已定（t29）**：不保留任何回退包——不新增 `core` flavor 维度、不新增 `app/src/{legacy,newcore}` 源集、不构建旧核 AAR / 旧核 schema、不按 flavor 依赖 AAR、APK 命名不带 core 维度；VPN 端点成员在 `main` 内摘除（删 `onVPNStatus` override、`exitsThroughVpn()` 恒 false、只删 `-2` 写入路径）。
- **存量处置已定（t29）**：升级后首次启动、删除不再支持的配置之前**自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons；WebDAV 已配置优先直传，否则弹一次 SAF；导出失败或用户取消则不删除，除非用户二次确认跳过）；备份成功后提示一次并确认后删除、清理设置键、写日志。`BackupExport` 需扩展 OTP/icons 支持，否则记为已知限制。
- **发布编排已定（t31）**：本变更与 `coui-kit-migration` **同一发布**；共享文件（`Helpers.kt`、`app/build.gradle.kts`、`preview.yml`、`android-build` action、`strings.xml`）串行，见 `docs/design/michongs-coui-release-orchestration.md` 与 `tasks.md` 的「发布编排」。
- **批次组织（t29 后）**：批次 1–4 同一发布批次、发布验证在批次 5；现行 CI/真机清单为 tasks 1.7 / 1.8 / 2.10 / 2.11 / 3.12 / 4.7 / 5.1 / 5.3（上表已按此更新）。
- **升级说明 / CHANGELOG**：声明「本版本不提供回退包；升级会自动导出备份」。
- **最终核验 / 评审（t32 / t33）**：`docs/design/michongs-coui-release-verification-report.md`（t32 通过，无阻塞项）与 t33 评审 pass；t32 的 H1–H5 与 t33 两条非阻塞观察已在 t34 集成中处理；最终 CI/真机清单与 `docs/design/michongs-coui-release-orchestration.md` §4 的合并验证矩阵一致。

### 待决项与已知限制

- 无遗留开放问题（回退形态已由用户确认：不提供回退包 + 升级前自动导出全量备份）。
- 已知限制：`BackupExport` 目前不支持 OTP 与 icons 导出，需扩展，否则至少导出 profiles + routes + settings + ipLists；x86_64 仅验证构建、不进 Release。
- 本变更不涉及 COUI toolkit 切换本身（独立变更 `openspec/changes/coui-kit-migration/`，同一发布）；本变更删除的 coui 页面只按现状删除。

## 0. 结论先行

> 以下为 2026-12-14 评估结论原文。其中「不建议直接换核」「自补 xray-core 依赖」「优先移植 Smart 引擎思想」已被用户决策否决，订正见 §0.0。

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

> 订正：Release 确无 AAR，但源码可用 gomobile bind 自建；否决理由是 JNI 面不兼容与功能缺口，不是 AAR 不可得。见 §0.0。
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

> 已被 `openspec/changes/michongs-core-migration/tasks.md` 的批次 1–5 取代（t29 撤掉 flavor 批次后为 5 批）。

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

> 已被 `tasks.md` 各批次的 CI/真机验证步骤与 `docs/design/michongs-core-decision.md` §9 取代。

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
