# MiChongs 换核 + 删 xray：实施方案与下线清单（t3）

- 任务：t3（decision-author）
- 日期：2026-12-15（Asia/Hong_Kong）
- 仓库：ThroneForAndroid，分支 coui-ui（HEAD c64a73bb）
- 输入：`docs/design/michongs-core-audit.md`（t1）、`docs/design/michongs-fork-evidence.md`（t2）、2026-12-15 用户逐题确认的 10 条共识
- 证据标记：【t1 §x】【t2 §x】= 引用两份报告；【t3 实测】= 本任务新查证的仓库/上游事实；【待 CI】= 本地不可验证、必须由 GitHub Actions 或真机确认
- 边界：本稿只做落地方案，不改任何 `app/` 代码，不做本地 Go/Android 编译（`openspec/specs/repository-governance/spec.md:39-47`）

## 0. 摘要

用户已拍板：换核、删 xray 整族、不新增功能、shim 补齐 A/B/D 与 E 中的路由/IP/服务检查、F 组下线、换核与删 xray 合并同一批、发布仅 arm64-v8a（保留 x86_64 验证构建）、基线跟踪 `xiaobaf14g-testing` 分支头、存量不再支持的配置在升级后首次启动**先自动导出全量备份再删除**、备份/订阅导入直接丢弃、**不提供任何回退包**（无 `core` flavor / 无旧核 AAR）、shim 源码进本仓库顶层 `core-shim/`、与 `coui-kit-migration` 同一发布。本稿不再论证是否换核。

**实现路线的三个硬事实（决定 shim 规模）：**

1. Throne 的移动层是一个**独立 Go module**（`core/go.mod`：`module ThroneCore`，go 1.27），不是 sing-box 的一部分；它用 `replace` 指向自家 `throneproj/sing-box` 与 `throneproj/xray-core`【t3 实测】。所以 shim 不是「在 fork 里加几个文件」，而是「把 `core/mobile` + `core/internal` + `core/cmd/schemagen` 整体搬进 `core-shim/`，并把 sing-box 依赖改指 MiChongs fork」。
2. **AutoSelector 不在 mobile 层**：`mobile/autoselector.go` 只是把 `github.com/sagernet/sing-box/protocol/group` 的 `AutoSelectorGroup`/`group.SetScreenOff` 包装成 JNI；该实现只在 `throneproj/sing-box` 里（`protocol/group/autoselector.go` 48,374 B、`autoselector_health.go` 9,802 B，另有 `constant/proxy.go` 的 `TypeAutoSelector = "auto-selector"` 与 `option/group.go` 的 `AutoSelectorOutboundOptions`）。MiChongs fork 全树 0 命中【t3 实测】【t2 §4-C】。**2026-12-15 用户拍板：AutoSelector 下线，`core-shim` 不携带 overlay（§10.3）。**
3. **协议面缺口已定**：fork 无 `mieru` / `trusttunnel` / `dnstt` / `masterdns` 实现（`masterdns` 0 命中；`mieru`/`trusttunnel` 只有 `provider/parser/clash.go` 的 `not implemented`；`dnstt` 0 真实命中），App 仍注册这 4 类（`OutboundFactory.kt:39-43`）【t3 实测】【t2 §3.2】。**2026-12-15 用户拍板：4 类与 F 组一起下线（§10.2）。**

**原上报的 4 个冲突/缺口已全部落定（2026-12-15，详见 §10）**：connect-only 移除；4 个协议下线；AutoSelector 下线；`upgradeXrayFinalmask` 先迁出再删 `XrayStreamSetting.kt`。另有 E 组测速（`startSpeedTest`/`querySpeedTest`）下线。

---

## 1. Go shim 架构

### 1.1 现状事实（Throne 核心侧，THRONE_CORE_REF=8255e92e）【t3 实测】

| 项 | 实测 |
|---|---|
| module | `core/go.mod`：`module ThroneCore`，`go 1.27` |
| 关键 require | `github.com/sagernet/sing-box v1.15.0-beta.1`、`github.com/xtls/xray-core v1.260327.1-…`、`github.com/Mahdi-zarei/speedtest-go v1.7.13-…`、`github.com/sagernet/gomobile v0.1.13`、`github.com/sagernet/sing-tun`、`github.com/sagernet/nftables`、`google.golang.org/grpc` |
| replace | `sing-box => throneproj/sing-box v1.11.16-0.20261212171357-a024399f6d4e`、`xray-core => throneproj/xray-core`、`sing => throneproj/sing`、`wireguard-go => throneproj/wireguard-go`、`sing-openvpn => throneproj/sing-openvpn`、`utls => throneproj/utls` |
| 构建脚本 | `script/build_android.sh`：`TAGS="with_gvisor,with_quic,with_wireguard,with_utls,with_clash_api,with_openvpn,with_openconnect,with_naive_outbound,badlinkname,tfogo_checklinkname0"`；`TARGET="android/arm64,android/arm,android/amd64"`；`gomobile bind -o ThroneCore.aar -target $TARGET -androidapi 24 -javapkg=io.throneproj -libname=throne … -tags $TAGS ./mobile` |
| JNI 包名 | gomobile 的 Java 包 = `-javapkg` + Go 包名（`mobile`）→ `io.throneproj.mobile.*`，`-libname=throne` 决定 `jni/<abi>/libthrone.so`（CI 断言 `io/throneproj/mobile/Mobile.class`） |
| 移动层规模 | `core/mobile/` 26 个 `.go`（含 `xray.go` 1,525 B） |
| 内部包 | `core/internal/` 31 个包：`amnezia boxmain capcheck diagnostics distro elevation guard invoker ipc netmon parentcheck pfctl probe process proclist resolve routetest rpc rulematch rulesets scan servicecheck sysdns testenv vpnauth warp warpprobe winipcfg xray xraydns` |
| schema | `core/cmd/schemagen`（action 第 77-87 行用它生成 `app/src/main/assets/schema/sing-box.json`） |

### 1.2 `core-shim/` 顶层目录布局（共识 10）

```
core-shim/
  README.md                  # 叠加规则、来源版本、与 fork 的 import 映射说明
  go.mod                     # module ThroneCore；require fork 的 sing-box；replace github.com/sagernet/sing-box => ../ （指向 CI 检出的 fork 根）
  go.sum
  apply.sh                   # CI 用：把下列目录叠加到检出的 fork 树（core/），并校验来源
  mobile/                    # Go package mobile —— gomobile bind 目标，导出 io.throneproj.mobile.*
  internal/                  # ThroneCore/internal 中被 mobile 依赖的包（见 1.4）
  cmd/schemagen/             # schema 生成（保持 action 的 Generate sing-box schema 步骤可用）
  script/build_android.sh    # gomobile bind：-javapkg=io.throneproj -libname=throne；默认 -target android/arm64，验证构建（THRONE_VERIFY_ABI=x86_64）同一 AAR 用 -target android/arm64,android/amd64
  script/gen_schema.sh
```

要点：

- fork 根模块是 `github.com/sagernet/sing-box`（go 1.26.11）【t2 §1】。把 shim 作为**嵌套 module** 放在 `<fork>/core/`，用 `replace … => ../` 指向 fork 根，即可在不改 fork `go.mod` 的前提下让 `core/mobile` 的 `github.com/sagernet/sing-box/...` import 直接落到 MiChongs 源码【t3 推断，待 CI】。
- **不 fork fork**：本变更不需要 fork 树覆盖文件（AutoSelector 与 4 个协议均已下线，见 §10.2/§10.3），全部走 `replace`；这样每次跟随分支头重基时冲突面最小（共识 7）。
- `-javapkg=io.throneproj -libname=throne` 与 Go 包名 `mobile` 保持不变 → Kotlin 侧 `io.throneproj.mobile.*` 零改动（共识 1）。

### 1.3 `core/mobile` 逐文件处置（26 个文件）【t3 实测】

| 文件 | 处置 | 依据 |
|---|---|---|
| `mobile.go` | **改写** | 删 `XrayVersion()`、`xray-core` import 与 `_ "github.com/xtls/xray-core/main/distro/all"`、`Setup` 里的 `XRAY_LOCATION_ASSET`；保留 `SetupOptions`/`Setup`/`Version`/`GoVersion` |
| `log.go` | **改写** | 删 `xrayLogHandler`、`xray-core/app/log`、`xray-core/common/log` import；保留 `LogSink`/`SetLogSink`/`LogLevel*` 常量 |
| `context.go` | **改写** | 删 `CheckXrayConfig`、`ThroneCore/internal/xray` import；平台 stub 保留 |
| `instance.go` | **改写** | `StartOptions` 只留 `CoreConfig`（删 6 个 xray 字段 + `AddXrayFullConfig`）；删 `xray *xray.Stack` 与 `internal/xray` import；`NewInstance/Start/Close/Pause/Wake/NeedWIFIState/UpdateWIFIState/ResetNetwork/LocalDNSFailure` 保留 |
| `test.go` | **改写** | `TestRequest` 删 xray 字段、`AddVPNEndpointTag`、`TestDownload/TestUpload/SimpleDownload/SimpleDownloadAddr`（测速）、`TraceColo`（扫描）；`URLTestHandler` 删 `OnVPNStatus`；删 `StartSpeedTest`/`QuerySpeedTest`/`SpeedTestResult`/`SpeedTestHandler`；保留 `StartURLTest/StartIPTest/StopTests`（§10.1/§10.5） |
| `command.go` | 保留（核对 API） | `NewTrafficReader`/`TrafficReader.Read`/`QueryOutboundStats`/`Status`/`Groups`/`SelectOutbound`/`URLTestGroup`/`ClashMode*`（共识 B） |
| `autoselector.go` | **不移植** | AutoSelector 下线（§10.3）；`SetScreenOff` 随之失去消费者 |
| `diagnostics.go` | 保留 | 共识 D；`internal/diagnostics` 为 Throne 自有代码 |
| `routetest.go` | 保留 | 共识 E；`internal/routetest` 为 Throne 自有代码 |
| `servicetest.go` | 保留 | 共识 E；`internal/servicecheck` 为 Throne 自有代码 |
| `service.go` `platform.go` `tun.go` `monitor.go` `dns.go` `iterator.go` `rulesets.go` `procfs.go` `sys_linux.go` `sys_other.go` | 保留（核对 API） | 平台层/直映面；`sing-tun`、`sing-box/option` 在 fork 中存在【t3 实测】 |
| `xray.go` | **不移植** | xray 侧车（共识 2） |
| `scan.go` | **不移植** | F 组：`ScanProbe/QueryScan/StopScan/ScanURLTest/ScanCheckNetwork`（共识 4） |
| `warp.go` | **不移植** | F 组：`WarpRegister/WarpRegisterRequest/GenerateWireGuardKeyPair`（共识 4） |
| `amnezia.go` | **不移植** | F 组：`GenQuicSignature`（共识 4） |
| `resolve.go` | **不移植** | F 组：`ResolveDomains/ResolveRequest`（共识 4） |
| `vpnauth.go` | **不移植** | F 组：`VPNStatusListener/VPNStatus/SubmitVPNChallenge/CancelVPNChallenge/WatchVPNStatus`（OpenVPN/OpenConnect 挑战应答，共识 4） |

### 1.4 `core/internal` 处置【t3 实测：按 `core/mobile` 的 import 反推】

- **需要移植**：`probe`、`testenv`、`diagnostics`、`routetest`、`servicecheck`、`rulesets`。
- **不移植**：`xray`、`xraydns`（xray 整族）、`scan`、`warp`、`warpprobe`、`resolve`、`vpnauth`、`amnezia`（F 组）。
- **待 CI 核对**：`boxmain capcheck distro elevation guard invoker ipc netmon parentcheck pfctl process proclist rpc rulematch sysdns winipcfg` 未被 `core/mobile` 直接 import，但可能被上述 6 个包间接依赖；移植时按 `go list -deps` 结果补齐，不预先搬运【待 CI】。

### 1.5 fork 树覆盖文件：本变更不需要

AutoSelector 与 4 个协议均已由用户拍板下线（§10.2/§10.3），`core-shim/` 不携带任何 fork 树覆盖文件，`core/mobile/autoselector.go` 亦不移植。

### 1.6 对外导出的 `io.throneproj.mobile.*` 签名清单（2026-12-15 决议后最终集合）

App 当前 import 30 个类型（74 行 import / 31 个 `.kt`）【t1 §2】【t3 实测 `michongs_core_audit.py` JSON】。换核后：

| 变化 | 类型 |
|---|---|
| **删除（6）** | `ResolveRequest`（F）、`VPNStatusListener`（F）、`WarpRegisterRequest`（F）、`AutoSelectorStatus`（C 下线）、`SpeedTestHandler`、`SpeedTestResult`（E 测速下线） |
| **保留但删字段（2）** | `StartOptions`（只剩 `CoreConfig`）、`TestRequest`（见下） |
| **保留（22）** | `ConnectionOwner DiagnosticsRequest ExchangeContext IPTestHandler Instance InterfaceUpdateListener LocalDNSTransport LogSink Mobile NetworkInterface NetworkInterfaceIterator Notification PlatformInterface RoutePrefix RoutePrefixIterator RouteTestRequest ServiceTestHandler SetupOptions StringIterator TunOptions URLTestHandler WIFIState` |

`Mobile.*` 39 个符号 → **保留 26、删除 13**：

- 删除：`xrayVersion`、`checkXrayConfig`（xray）；`scanProbe`、`scanURLTest`、`scanCheckNetwork`、`queryScan`、`stopScan`（F）；`warpRegister`、`genQuicSignature`（F）；`resolveDomains`（F）；`setScreenOff`（随 AutoSelector 下线）；`startSpeedTest`、`querySpeedTest`（E 测速下线）。
- 保留：生命周期 `setup setLogSink newInstance version goVersion`；测试 `startURLTest stopTests startIPTest startServiceTest parseServiceChecks`；校验 `checkConfig`；路由 `testRoute`；诊断 `captureDiagnostics stopDiagnostics`；常量 `LogLevel*`(7) `InterfaceType*`(4) `DNSModeDisabled`。
- `TestRequest` 最终字段：`CoreConfig URL MaxConcurrency TimeoutMs UseDefaultOutbound TestCurrent IPProvider ServiceChecks` + `AddOutboundTag`/`AddServiceCheck`；删除 `XrayConfig NeedXray XrayOutboundDNSStrategy AddXrayFullConfig AddVPNEndpointTag TestDownload TestUpload SimpleDownload SimpleDownloadAddr TraceColo`（`OnlyCountry`/`CountryConcurrency`/`SkipIPInfo` 在 `app/src` 无调用点，shim 保持原样、不作为验收项）。
- `URLTestHandler`：只剩 `OnResult(tag, latencyMs, err, inconclusive)` 与 `OnDone()`。
- `Instance` 方法：保留 `start close pause wake needWIFIState updateWIFIState resetNetwork localDNSFailure newTrafficReader updateRuleSets testRoute startServiceTest` 等；**删除** `queryAutoSelectors`、`autoSelectorAction`（C）、`watchVPNStatus`/`VPNStatus`/`SubmitVPNChallenge`/`CancelVPNChallenge`（F）。设计稿 §1.1 列的 `Instance.query` 在 `app/src` 无调用点【t1 §2.3】，不作为导出面。

### 1.7 明确不做

- 不移植 Smart（fork 的 `smart`/`smart_lb` 组）与 eBPF/easytier 等 fork 私有能力（共识 3 只补 5 组，不新增功能）。
- 不补 xray-core、不补 `with_openvpn`/`with_openconnect` tags（共识 2/4；fork 未开 tag 时是 `not included in this build` stub【t2 §3.1】）。
- 不在 shim 里新增任何 App 侧没有入口的能力。

---

## 2. CI 构建链改造

### 2.1 现状（`.github/actions/throne-core/action.yml`）【t3 实测】

| 行 | 现状 |
|---|---|
| 13 | `REF=$(sed -n 's/^THRONE_CORE_REF=//p' nb4a.properties …)` |
| 18-20 | `git remote add origin https://github.com/throneproj/Throne` → `fetch --depth 1 origin $REF` → `checkout --detach FETCH_HEAD` |
| 21-26 | 写 `THRONE_CORE_REF / THRONE_DIR / THRONE_CORE_SHA / THRONE_CORE_SCRIPT_SHA`（后者取自 `$THRONE_DIR/script/build_android.sh`） |
| 27-34 | cache key：`throne-core-$REF-$SHA-$SCRIPT_SHA-${{ hashFiles('.github/actions/throne-core/action.yml') }}` |
| 39 | `go-version: '1.27.5'` |
| 60 | NDK `28.2.13676358` |
| 67-68 | `gomobile@v0.1.13`、`gobind@v0.1.13` |
| 74 | `DEST=$GITHUB_WORKSPACE/app/libs bash script/build_android.sh` |
| 77-87 | `Generate sing-box schema`：从 `../script/build_android.sh` 读 `TAGS`，在 `core/` 跑 `go run … ./cmd/schemagen` |
| 96-97 | 断言 `io/throneproj/mobile/Mobile.class`、`go/Seq.class` |
| 99-102 | 断言 `jni/{arm64-v8a,armeabi-v7a,x86_64}/libthrone.so` |
| 103 | `sing-box.json` 可被 `json.load` |

### 2.2 改造后的流程（共识 7/10）

1. **取基线**：`THRONE_CORE_REF=refs/heads/xiaobaf14g-testing`；`git init` + `remote add origin https://github.com/MiChongs/sing-box` + `fetch --depth 1 origin $REF` + `checkout --detach FETCH_HEAD`；解析并导出 `THRONE_CORE_SHA`（分支 head）。
2. **叠 shim**：`bash core-shim/apply.sh "$THRONE_DIR"` —— 把 `core-shim/{mobile,internal,cmd}` 放到 `$THRONE_DIR/core/`（本变更无 `core-shim/overlay/`；若后续引入 overlay，再覆盖到 `$THRONE_DIR/` 对应路径）；导出 `THRONE_SHIM_SHA=$(git -C $GITHUB_WORKSPACE ls-tree -r HEAD core-shim | sha256sum)`（或等价的 `hashFiles('core-shim/**')`）。
3. **缓存键**：`throne-core-$REF-$THRONE_CORE_SHA-$THRONE_SHIM_SHA-${{ hashFiles('.github/actions/throne-core/action.yml', 'core-shim/**') }}`（共识 10：上游 SHA + shim 内容哈希 + 构建脚本哈希）。
4. **构建 AAR**：`DEST=… bash $THRONE_DIR/core/script/build_android.sh`；默认 `-target android/arm64`；当 `THRONE_VERIFY_ABI=x86_64` 时**同一个 AAR** 用 `-target android/arm64,android/amd64`（gomobile 支持逗号多目标，现内核脚本即 `android/arm64,android/arm,android/amd64`），不产出第二个 AAR。
5. **schema**：继续用 `core/cmd/schemagen`，TAGS 取自 shim 的 `script/build_android.sh`（去掉 `with_openvpn`/`with_openconnect`，保留 `with_xhttp`）。
6. **Verify**：
   - 第 96-97 行断言**保持不变**（`io/throneproj/mobile/Mobile.class`、`go/Seq.class`）——JNI 面不变是共识 1 的验收锚点。
   - 第 99-102 行三 ABI 循环改为：`jni/arm64-v8a/libthrone.so` 必须存在；`jni/x86_64/libthrone.so` 仅在 `THRONE_VERIFY_ABI=x86_64` 时断言；**删除 armeabi-v7a 断言**（共识 6）。
7. **构建元数据**：把 `THRONE_CORE_SHA`（分支 head 的实际 commit）写入产物元数据/构建日志，满足「基线可追溯」（共识 7）。

### 2.3 版本与依赖差异核对表

| 项 | Throne 现状 | fork / shim 目标 | 结论 |
|---|---|---|---|
| Go 指令 | `core/go.mod` `go 1.27`；action `1.27.5` | fork `go 1.26.11`【t2 §1】 | shim `go.mod` 取 `go 1.27`（可编 1.26 module），CI 用 1.27.5 实测【待 CI】 |
| sing-box 源 | `replace … => throneproj/sing-box v1.11.16-0.2026…` | `replace … => ../`（fork 工作树） | 必须改；`xray-core`、`sing-openvpn` 两条 require/replace 删除 |
| sing / sing-tun / wireguard-go / utls / quic-go | `throneproj/*` replace | fork 自带 `reF1nd/sing`、`reF1nd/sing-tun`、`reF1nd/wireguard-go`、`MiChongs/utls`、`MiChongs/quic-go`【t3 实测 fork go.mod】 | shim **不得**再 replace 到 `throneproj/*`，否则与 fork 自带 replace 冲突【待 CI】 |
| speedtest-go | `Mahdi-zarei/speedtest-go`（`startSpeedTest` 用） | fork 无 speedtest【t2 §3.2】 | **不引入**（测速下线，§10.5）：shim `go.mod` 删除该 require |
| gomobile | `sagernet/gomobile v0.1.13` | 不变 | 保持 |
| NDK | `28.2.13676358` | 不变 | 保持（fork 用 `build_libbox` 自带 SDK 探测，shim 走 action 既有 NDK）【待 CI】 |
| build tags | `with_gvisor,with_quic,with_wireguard,with_utls,with_clash_api,with_openvpn,with_openconnect,with_naive_outbound,badlinkname,tfogo_checklinkname0` | fork sharedTags：`with_quic,with_wireguard,with_utls,with_naive_outbound,with_clash_api,with_xhttp,with_ikev2,badlinkname,tfogo_checklinkname0`（+ tailscale 一组）【t2 §3.1】 | 删 `with_openvpn`/`with_openconnect`（共识 4）；**加 `with_xhttp`**（共识 2：XHTTP 保留）；`with_gvisor` 是否保留待 CI |

### 2.4 同批要改的仓库文件

| 文件 | 改动 |
|---|---|
| `nb4a.properties` | `THRONE_CORE_REF=refs/heads/xiaobaf14g-testing`（共识 7） |
| `.github/actions/throne-core/action.yml` | 2.2 全部 |
| `buildSrc/src/main/kotlin/Helpers.kt` | `splits.abi`（167-174 行）保持 `arm64-v8a` + `THRONE_VERIFY_ABI=x86_64` 条件分支（共识 6）；**不新增 `core` flavor 维度**；与 `coui-kit-migration` 串行 |
| `buildScript/release_assets.py:20` | `ABIS` 改为仅发布 `arm64-v8a`（x86_64 验证包不进 Release） |
| `README.md:26` | 「arm64-v8a、armeabi-v7a 和 x86_64 三个 APK」改为「发布 arm64-v8a；x86_64 仅验证构建」 |
| `CHANGELOG.md` | 记录换核、删 xray、下线清单、存量配置清理 |

---

## 3. xray 整族删除清单与批次组织

### 3.1 四层处理（共识 2）【t1 §3】

| 层 | 规模 | 处理 |
|---|---|---|
| A 纯 xray 候选 | 9 文件 / 1,050 行 | 整文件删除，但**先摘引用**（`Outbound.kt` 基类钩子、`ProtocolBindings`、`ProfileSettingsRouter`、`OutboundFactory` 注册） |
| B 混合代码 | 77 文件 / 1,063 行 | 逐分支摘除（`Custom.kt`、`ProfileImport.kt`、`ConfigGenerator.kt`、`ChainBuilder.kt`、`BoxInstance.kt`、`SettingsMapper.kt`、`ProfileValidator.kt`、`TestProbe.kt` 等） |
| C 资源/字符串 | 7 文件 / 461 行 | 按键删除；**只有 `values/` 与 `values-zh-rCN/` 两个目录含 strings/arrays**【t3 实测】，i18n 覆盖率脚本可校验 |
| D 共享边界 | 1 文件 / 32 行 | `XrayOnlyLinkKeys.kt` **保留**（见 3.2） |

### 3.2 共享边界：两处不能盲删【t1 §3.5】

1. **`XrayOnlyLinkKeys.kt` 被 6 个非 xray 协议引用**（`Hysteria.kt:22-23,461,464`、`Masque.kt:22-23,233`、`Shadowsocks.kt:21-22,296,299`、`Trojan.kt:18-19,66-67`、`Vmess.kt:31-32,141,200`、`WireGuard.kt:23-24,542`）。它不是 xray-core 依赖，而是「sing-box 协议解析 Xray 风格链接时丢弃 xray-only 字段」的兼容告警。**保留**。
2. **但它 import 了 `XrayStreamSetting.kt` 的 `upgradeXrayFinalmask`** —— 而 `XrayStreamSetting.kt`（625 行）是 A 类整删候选。**直接删 `XrayStreamSetting.kt` 会让 6 个非 xray 协议的 parser 无法编译。** 处置：同批先把 `upgradeXrayFinalmask` 迁出（内联到 `XrayOnlyLinkKeys.kt` 或独立小文件），再删 `XrayStreamSetting.kt`；这是 §10.4 的上报项。
3. `XrayStreamSetting` / `XrayMultiplex` 还挂在 `Outbound` 基类默认钩子（`Outbound.kt:245-246` `getXrayStream()/getXrayMultiplex()`，另有 `:179,198,232-246,250,253,298,403-405`），删文件必须同批摘钩子【t1 §3.5】。
4. **非 xray 协议文件里的 `xray` 兼容语义注释/映射不动**（`Hysteria.kt` 29、`Tls.kt` 12、`WireGuard.kt` 11、`Shadowsocks.kt` 9、`Vmess.kt` 8、`Transport.kt` 6、`Trojan.kt` 4、`Masque.kt` 4、`DnsTunnel.kt` 4、`ResolverSource.kt` 2、`common/Multiplex.kt` 1）——它们不是 xray-core 依赖，删了会改变非 xray 协议的链接导入行为【t1 §3.5】。

### 3.3 JNI / 配置字段删除清单【t1 §4】【t3 实测】

| 位置 | 删除内容 |
|---|---|
| `bg/proto/BoxInstance.kt:149-158` | `needXray`、`xrayConfig`、`xrayOutboundDNSStrategy`、`addXrayFullConfig` 循环、`xrayLazyStart`、`xrayIdleSeconds`、`xrayFullIdleSeconds` |
| `bg/proto/BoxInstance.kt:94-110` | `ensureXrayAssets()` 及其 `XrayGeoAssets` 调用（`:75`） |
| `bg/proto/CoreConfig.kt:8-11,23-26`、`GeneratedConfig.kt:27-30,50-53` | `xrayConfig / needXray / xrayDnsStrategy / xrayFullConfigs` |
| `bg/proto/CoreUrlTest.kt:87-94` | `applyTo(request)` 里的 `needXray / xrayConfig / xrayOutboundDNSStrategy / addXrayFullConfig`（**t1 摘要未点明，本稿补充**） |
| `bg/ProfileValidator.kt:147,156`、`database/SettingsMapper.kt:243,254` | `Mobile.checkXrayConfig` 4 处（`Mobile.checkConfig` 保留） |
| `bg/CoreRuntime.kt:64` | `Mobile.xrayVersion`（`version`/`goVersion` 保留） |
| `bg/test/TestProbe.kt` | `screenXrayFullConfigs`（134 行起）与 `XrayGeoAssets` import |

### 3.4 设置键与字符串【t1 §3.4/§5】

- 设置键 10 个（`SettingsRegistry.kt:249-254,398,430-437` + `DataStore.kt:249-253,412,435-437,440`）：`XRAY_MUX_CONCURRENCY`、`XRAY_MUX_MAX_CONNECTIONS`、`XRAY_MUX_XUDP_CONCURRENCY`、`XRAY_MUX_XUDP_PROXY_UDP443`、`XRAY_MUX_DEFAULT_ON`、`XRAY_LOG_LEVEL`、`XRAY_VLESS_PREFERENCE`、`XRAY_GEOIP_URL`、`XRAY_GEOSITE_URL`、`XRAY_USE_SYSTEM_CA`。
- 字符串：`values/strings.xml` 与 `values-zh-rCN/strings.xml` 各 270 处 `xray` 字样（t1 口径 203 行命中），`values/arrays.xml` 20、`values-zh-rCN/arrays.xml` 4；`res/xml/settings_core.xml`、`settings_presets.xml`、`res/menu/add_profile_menu.xml`。删除后跑 i18n 门禁（不新增缺失且本次删除项清零）：基线 `uv run tools/diagnostics/i18n_coverage.py` 记录 `values-zh-rCN: missing=21 extra=0 placeholder=0 plural_qty=0 other=0`（2026-12-15 实测，退出码 1）；本变更删除其中 10 个 string-array（`dnstt_backend_entry` `dnstt_mode_entry` `dnstt_record_type_entry` `dnstt_strategy_entry` `masterdns_compression_entry` `masterdns_mode_entry` `masterdns_strategy_entry` `mieru_handshake_entry` `trusttunnel_congestion_control_entry` `xray_mux_udp443_entry`）后应得到 `missing=11`，missing 集合与这 10 项无交集，且 `extra/placeholder/plural_qty/other` 仍为 0；**不以退出码 0 为门禁**（11 项既有债务清偿前脚本仍返回 1），以输出行与 missing 名单判定；剩余 11 项（`exit_lookup_provider_entries` `hysteria_obfs_type_entry` `language_entries` `language_values` `mux_mode_entry` `mux_state_entry` `route_rule_network_type_entries` `route_rule_protocol_entries` `route_rule_tls_fragment_entries` `utls_fingerprint_entry` `utls_fingerprint_preset_entries`）与本变更无关，记为既有债务、由独立变更处理。
- 菜单/路由：`res/menu/add_profile_menu.xml` 的 `action_new_xray_vless`、`ProtocolBindings.kt`、`ProfileSettingsRouter.kt:16`、`OutboundFactory.kt:58`（`xrayvless`→`XrayVless`）、`SubscriptionNameFilter.kt:27`。

### 3.5 批次组织：换核 + 删 xray 合并为同一批（共识 5）

单批内部顺序（同一批次内连续完成，不在子步骤间暂停）：

1. `core-shim/` 骨架 + `apply.sh` + CI action 改造 → 先让 AAR 能产出（此时 App 仍用旧签名，xray 字段已在 shim 侧去掉）。
2. App 侧删 xray：JNI 字段 → 类型/路由/注册 → 设置键 → 字符串/资源 → 3.2 的边界解耦。
3. 存量清理与导入丢弃（§6）。
4. F 组入口移除（§5）。
5. 规范同步 + 静态校验（`michongs_core_audit.py --json-out` 按 tasks 2.8 / 3.10 的白名单门禁判定：`pure_xray_candidate` 0 文件、`shared_boundary` 仅 `XrayOnlyLinkKeys.kt`、`mixed` 仅剩 `docs/design/michongs-core-audit.md` §3.5 第 3 点的保留注释文件（批次 3 后去掉 `DnsTunnel.kt`），并非「0 命中」；`py_syntax_check.py`；`i18n_coverage.py` 按 §3.4 的门禁口径判定，不以退出码 0 为门禁）。
6. 触发 CI + 真机验证（§9），收到结果前不进入下一批（`openspec/config.yaml` 的 apply 规则）。

**COUI 页面说明**：`ui/profile/XrayVlessSettingsActivity.kt`、`ui/settings/XrayGeoSettingsScreen.kt` 等 coui 页面在本批**只按现状删除**，不做 toolkit 迁移；它们同时受「COUI toolkit 换用 ItosEO/COUI-Kit」的**独立变更**影响，由该变更单独处理，不混入本批次。

---

## 4. 由 shim 补齐的能力（共识 3，2026-12-15 决议后）

### A · URL 测试语义组

- **现状签名**：`Mobile.startURLTest(current *Instance, platform PlatformInterface, request *TestRequest, handler URLTestHandler) error`；`URLTestHandler{OnResult(tag, latencyMs, err, inconclusive) / OnVPNStatus(...) / OnDone()}`；`Mobile.stopTests()`【t3 实测 `core/mobile/test.go:70-78`】。
- **App 语义依赖**：`CoreUrlTest.kt:41-57` 用 `error` + `inconclusive` 判定 `LATENCY_INCONCLUSIVE`；`TestProbe.kt:103` 用 `stopTests()` 取消；`TestRequest.URL/TimeoutMs/MaxConcurrency` 自定义入参。
- **fork 现状**：daemon `URLTest` 仅服务 STARTED、分支式、无 per-node error/inconclusive、无自定义 URL/timeout、无取消【t2 §2.3】。
- **shim 做法**：不走 daemon `URLTest`，在 shim 内用 fork 的 `common/urltest.Prober`（`ProbeRequest{Tag,Link,Status,Timeout,Since}`、`ProbeResult{Delay,Err,Time}`）逐节点探测并把 `Err` 映射成 error 文本；批量并发沿用 `batch.WithConcurrencyNum(10)` 思路；`stopTests()` 用 shim 内的测试 context cancel【t2 §4-A】。
- **验收**：全组/单节点/当前连接三类测试与 coui.11 行为一致（error/inconclusive 显示、取消生效、自定义 URL/timeout 生效）。
- **冲突**：`OnVPNStatus` / `AddVPNEndpointTag` 依赖 OpenVPN/OpenConnect 端点状态，而 F 组要下线它们 → 见 §10.1。

### B · per-tag traffic reader

- **现状签名**：`Instance.NewTrafficReader(tags string) *TrafficReader`；`TrafficReader.Read() []byte`（每 tag 16 字节 tx/rx 增量，小端）【t3 实测 `core/mobile/command.go`】【t1 §2.3】。
- **fork 现状**：`SubscribeStatus` 只有总量；per-tag 需从 `SubscribeConnections` 的 `ConnectionEvent.UplinkDelta/DownlinkDelta` 按 `Connection.FromOutbound/Outbound` 聚合【t2 §4-B】。
- **shim 做法**：保留 `command.go` 的 `trafficcontrol.Manager` 路径（fork 有 `common/trafficcontrol`【t3 实测】）；若 fork 的 manager 不再暴露 per-tag 计数，则在 shim 内自行按 `FromOutbound` 聚合增量，维持 `Read()` 的二进制布局不变（App 侧 `TrafficUpdater.kt:21-40` 零改动）。
- **验收**：`TrafficUpdater` 的 per-tag tx/rx 与速率显示与换核前一致。

### C · AutoSelector —— 已下线（§10.3）

用户拍板下线自动选优：`core/mobile/autoselector.go` 不移植、`core-shim` 不携带 overlay、App 侧类型/UI/数据与 `openspec/specs/auto-selector/` 规范一并删除；`Mobile.setScreenOff`、`Instance.queryAutoSelectors`/`autoSelectorAction` 与 `AutoSelectorStatus` 类型从导出面移除。不引入 fork 的 smart 组。

### D · captureDiagnostics

- **现状签名**：`DiagnosticsRequest{DurationMs, Contention, Trace, AddAttachment(name, data)}`；`Mobile.captureDiagnostics(request, outputPath) error`；`Mobile.stopDiagnostics()`【t3 实测 `core/mobile/diagnostics.go`】。
- **fork 现状**：无对应 RPC；有 `NewPProfServer`、`GetEBPFDiagnostics`、`OOMRecorderOptions`【t2 §4-D】。
- **shim 做法**：保留 `core/mobile/diagnostics.go` + `internal/diagnostics`（Throne 自有 profiling/附件逻辑，依赖 `procfs.go`），不引入 fork 的 pprof/eBPF/OOM 能力（不新增功能）。
- **验收**：`CoreDiagnostics.capture/stop` 与 `DiagnosticsCapture` 分享链路可用，诊断包格式与换核前一致（UI/文档无需改）。

### E · testRoute / startIPTest / startServiceTest / parseServiceChecks（测速已下线，§10.5）

- **现状签名**：`Instance.TestRoute(*RouteTestRequest) (string, error)` 与 `Mobile.testRoute(platform, *RouteTestRequest)`；`Mobile.startIPTest(platform, request, IPTestHandler)`；`Mobile.startServiceTest(platform, request, ServiceTestHandler)` 与 `Instance.StartServiceTest`；`Mobile.parseServiceChecks(document)`【t3 实测】。
- **fork 现状**：全部无对应【t2 §4-E】。
- **shim 做法**：这些能力是 Throne 自有的 `core/internal/{routetest,probe,servicecheck,testenv}`，与 fork 无关，**原样移植**。
- **测速下线**：`Mobile.startSpeedTest` / `Mobile.querySpeedTest` / `SpeedTestResult` / `SpeedTestHandler` 删除，`core-shim/go.mod` 不引入 `Mahdi-zarei/speedtest-go`；`TestRequest` 的 `TestDownload/TestUpload/SimpleDownload/SimpleDownloadAddr`（仅 `bg/test/SpeedTestRunner.kt` 使用）一并删除。
- **验收**：路由测试、IP/国家测试、服务检查三条链路与换核前一致。


---

## 5. 明确下线的功能（共识 4 + 2026-12-15 决议 B/C/E）

| 能力 | JNI 符号 / 类型 | App 侧入口（`app/src/main/java/io/nekohasekai/sagernet/`）【t3 实测】 | 用户可见变化 |
|---|---|---|---|
| 扫描 | `scanProbe` `scanURLTest` `scanCheckNetwork` `queryScan` `stopScan` | `bg/scan/{ScanBinding,ScanEngine,ScanTestConfig,ResolverScanRun,WarpFinderRun}.kt`、`scan/{EndpointSource,ScanProfiles,ScannerStartup}.kt`、`ui/scan/{ResolverScanActivity,ScanClient,ScannerUi,WarpFinderActivity}.kt`、`ui/iplist/EndpointSourceSection.kt`、`ui/profiles/ProfileItemMenu.kt` | 扫描/端点发现/WARP 搜索入口消失 |
| WARP 注册与 QUIC 签名 | `warpRegister`（`WarpRegisterRequest`）、`genQuicSignature` | `bg/{WarpRegistration,QuicSignature}.kt`、`ui/warp/WarpClient.kt`、`ui/profile/WireGuardSettingsActivity.kt` | 无法注册 WARP、无 QUIC 签名生成 |
| 域名解析 | `resolveDomains`（`ResolveRequest`） | `group/SubscriptionFilters.kt:276`、`group/SubscriptionQueue.kt`、`ui/profiles/{GroupActions,GroupMenu}.kt` | 订阅过滤里的域名解析改为平台侧自实现或关闭该过滤项 |
| OpenVPN / OpenConnect 挑战应答 | `watchVPNStatus`（`VPNStatusListener`）、`VPNStatus`、`SubmitVPNChallenge`、`CancelVPNChallenge` | `bg/{VpnAuthClient,VpnAuthRuntime,VpnAuthState}.kt`、`ui/VpnAuthActivity.kt`、`coui/VpnAuthPage.kt`、`outbound/types/{OpenVpn,OpenConnect}.kt`、`ui/profile/{OpenVpnSettingsActivity,OpenConnectSettingsActivity}.kt` | OpenVPN/OpenConnect 配置与认证页移除（fork 未开 tag 时本来就是 `not included in this build` stub【t2 §3.1】） |

**B 协议（用户已定，§10.2）**：

| 能力 | JNI 符号 / 类型 | App 侧入口 | 用户可见变化 |
|---|---|---|---|
| Mieru / TrustTunnel / Dnstt / MasterDns | 无 JNI 符号（纯配置类型） | `outbound/types/{Mieru,TrustTunnel,Dnstt,MasterDns}.kt`、`outbound/common/DnsTunnel.kt`、`OutboundFactory.kt:39-43,57-64`、`coui/ProtocolBindings.kt`、`outbound/import/ProfileImport.kt`、`group/SubscriptionNameFilter.kt` | 这 4 类配置与导入入口移除；存量配置按 xray 同样方式处理 |

**C AutoSelector（用户已定，§10.3）**：

| 能力 | JNI 符号 / 类型 | App 侧入口 | 用户可见变化 |
|---|---|---|---|
| 自动选优 | `queryAutoSelectors`、`autoSelectorAction`、`setScreenOff`（`AutoSelectorStatus`） | `outbound/types/AutoSelector.kt`、`bg/autoselector/AutoSelectorCore.kt`、`outbound/config/AutoSelectorPlan.kt`、`ui/profile/AutoSelectorSettingsActivity.kt`、`bg/ServiceNotification.kt:225,300,339` | 自动选优配置、状态页与通知中的选优信息移除 |

**E 测速（用户已定，§10.5）**：

| 能力 | JNI 符号 / 类型 | App 侧入口 | 用户可见变化 |
|---|---|---|---|
| 测速 | `startSpeedTest`、`querySpeedTest`（`SpeedTestHandler`/`SpeedTestResult`） | `bg/test/SpeedTestRunner.kt:102,106,158`、`bg/test/{TestSession,TestNotification}.kt`、`ui/test/**` | 测速入口与结果展示移除 |

**连带影响（connect-only，按实测爆炸半径）**：

- 删除 App 侧 URL 测试链路的 `addVPNEndpointTag(...)`（`bg/proto/CoreUrlTest.kt:32`、`bg/test/ChainStepRunner.kt:95`、`bg/test/UrlTestRunner.kt:30,50`）与 `override fun onVPNStatus(...)`（`CoreUrlTest.kt:50`、`ChainStepRunner.kt:152`、`UrlTestRunner.kt:93`；第 4 处 `bg/VpnAuthRuntime.kt:45` 属 OpenVPN/OpenConnect 挑战链路，随 F 组移除）。Go 侧 `AddVPNEndpointTag`/`OnVPNStatus` 不移植。
- `exitsThroughVpn()`（定义 `bg/proto/CoreUrlTest.kt:77`）**保留并迁移，不删除**：它仍被非测试链路 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用；迁移方式是去掉对已删除 OpenVPN/OpenConnect 类型的依赖，使其在 F 组下线后恒为 false。`urlTestCurrent(...)` 保留 `vpnExit` 形参（避免改动 `BaseService.kt:251-254` 与 `UrlTestRunner` 调用点），函数体内不再使用它。
- `ProxyEntity.LATENCY_CONNECT_ONLY = -2`（`database/ProxyEntity.kt:245`）是 DB 持久化哨兵：**保留常量与全部读取/判定/渲染分支**（`isWorking():255` 仍把 -2 视为 working、`recordLatency():188`、9 处 UI 分支：`coui/HomeCards.kt:251`、`ProfileSelectPage:100`、`ProfilesPage:277`、`ProfileRowHolder:176`、`ChainSettingsActivity:276`、`AutoSelectorStatusActivity:460`（随 AutoSelector 下线消失）、`StatsBar:422`、`ReadableColors:77`、`GroupSort:442`），**存量 -2 行继续按 connect-only 渲染**；只删写入路径（`ProxyEntity.kt:187-190` 的 `connectOnly ->` 分支、`CoreUrlTest.kt` 的返回分支、`bg/test/ChainStepRunner.kt:129`、`bg/test/TestSession.kt:597`），不再产生新的 -2；本批**不做** -2 存量数据迁移（不改写用户历史测试结果）。`outbound/config/AutoSelectorPlan.kt:535` 的私有同名常量随 AutoSelector 下线消失。
- `vpnEndpointTags` 共 12 处 / 5 文件（`outbound/config/ConfigGenerator.kt:481,485,487,1250,1781,1801,1802`、`BuildState.kt:168,214`、`GeneratedConfig.kt:117,125`、`bg/test/ChainStepRunner.kt:95`）与 `VPNStatusListener`/`watchVPNStatus`（`bg/VpnAuthRuntime.kt:16,33,45,68`）随 OpenVPN/OpenConnect 移除。

---

## 6. 存量不再支持配置的处置（共识 8 + 决议 B/C/E）

### 6.1 识别口径【t1 §5】

- `ProxyEntity.type == "xrayvless"`（`XrayVless.kt:149`）。
- `ProxyEntity.type == "custom"` 且 `outbound_json.subtype ∈ {xrayoutbound, xrayfullconfig}`（`Custom.kt:238-239`）。
- 决议 B/C/F 新增：`type ∈ {mieru, trusttunnel, dnstt, masterdns, openvpn, openconnect, autoselector}`。

### 6.2 先自动导出全量备份，再提示并删除（2026-12-15 用户确认）

- 删除 xray 注册后，未清理的行会解析成 `InvalidOutbound(invalid=true)`，UI 显示「this build cannot use / Corrupted data」——不崩但不满足共识，必须在**升级后首次启动**做一次性迁移：
  1. 扫描上述全部类型的行，统计数量与所属分组；
  2. **先自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons）：已配置 WebDAV 时优先直接上传（复用 `database/backup/WebDavBackup.kt` 与 `ui/BackupFragment.kt` 的 `uploadToWebDav` 路径），否则弹**一次** SAF 选择器（复用 `ui/SaveDocument.kt`）让用户选位置；
  3. **导出失败或用户取消 → 不删除**，提示并允许重试；只有用户**二次确认「跳过备份并删除」**才继续；
  4. 备份成功（或二次确认跳过）后弹一次性提示（说明内核已更换、这些配置不再支持、将被删除）；
  5. 用户确认后删除这些 profile 行，并清理 §3.4 的 10 个 xray 设置键；
  6. 写日志（删除数量、profile id、备份文件位置），用一次性标记保证不重复弹。
- **能力缺口**：`database/backup/BackupExport.kt` 的 `Selection` 目前只有 `profiles/routes/settings/ipLists`，`write()` 只写 DATABASE 条目且 `otp_profiles` 为空、无 icons 条目；导出 OTP 与 icons 需扩展 `BackupExport`（`ThrBackup.Parts` 已有 `otp`/`icons` 字段），若扩展不可行则记为已知限制并至少导出 profiles + routes + settings + ipLists。
- 迁移入口建议放在既有的一次性初始化路径（与 `SagerNet` 启动 / 数据库首次访问同处），**不新增设置项**（不新增功能）。

### 6.3 备份恢复 / 订阅导入直接丢弃

- 备份恢复（`database/backup/BackupRestore.kt`）：恢复数据库后，对上述全部类型的行**直接丢弃**（不提示、不留 InvalidOutbound）。
- 订阅更新 / 链接导入（`group/SubscriptionRefresh.kt`、`outbound/import/ProfileImport.kt`）：解析到上述任一类型时**直接跳过该条**。
- 容器格式与「Restore validation」不变（`openspec/specs/backup-restore` 的 magic/version/entry 校验不动）。

---

## 7. ABI / 基线跟踪 / 回退

### 7.1 ABI（共识 6）

- 发布：仅 `arm64-v8a`（`Helpers.kt:168-174` 已经是 `include("arm64-v8a")` + `THRONE_VERIFY_ABI=x86_64` 条件；本次只需保证 AAR 只含 arm64）。
- 验证：`THRONE_VERIFY_ABI=x86_64` 时**同一个 AAR** 额外包含 `jni/x86_64/libthrone.so`（`-target android/arm64,android/amd64`），并由 `Helpers.kt` 条件产出 x86_64 APK split，**不进 Release**；不产出第二个 AAR。
- `release_assets.py:20` 的 `ABIS` 与 `README.md:26` 同步。
- fork 的 `androidArchList` 有 4 架构【t2 §3】，所以「只发 arm64」是**发布策略**而非能力限制。

### 7.2 基线跟踪（共识 7）

- `nb4a.properties`：`THRONE_CORE_REF=refs/heads/xiaobaf14g-testing`；每次构建解析 head SHA 进 `THRONE_CORE_SHA`、缓存键与构建元数据。
- 已知风险：分支头会变（tag `2941ca39` 落后 head `09839630` 一个 commit；Smart 曾在 2026-10-29 不兼容重写）【t2 §1】。缓解：缓存键含 SHA（避免脏缓存）+ 构建元数据记录实际 commit + 每次升级人工看 diff。

### 7.3 回退（2026-12-15 用户确认）：不提供回退包，升级前自动导出全量备份

- **不提供任何回退包**：不新增 `core` flavor 维度、不新增 `app/src/{legacy,newcore}` 源集、不构建旧核 AAR / 旧核 schema、不按 flavor 依赖 AAR（`app/build.gradle.kts:62` 保持 `implementation(fileTree("libs"))`）、APK 命名不带 core 维度。
- VPN 端点相关成员在 `main` 源集内按 §10.1 摘除（删 `onVPNStatus` override、`exitsThroughVpn()` 恒 false、只删 `-2` 写入路径）。
- **唯一回退手段**：升级后首次启动、删除不再支持的配置之前**自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons；已配置 WebDAV 时优先直传，否则弹一次 SAF 选择器；导出失败或用户取消则不删除，除非用户二次确认跳过），见 §6.2。
- 升级说明与 `CHANGELOG.md` MUST 声明「本版本不提供回退包；升级会自动导出备份」。
- 与 `coui-kit-migration` **同一发布**；共享文件（`Helpers.kt`、`app/build.gradle.kts`、`preview.yml`、`android-build` action、`strings.xml`）的改动串行。


---

## 8. 需同步修订的 `openspec/specs` 主规范清单

| 能力 | 需改的 Requirement | 改什么 |
|---|---|---|
| `repository-governance` | 「核心由 CI 按 THRONE_CORE_REF 构建并缓存」 | 核心 = 上游 `MiChongs/sing-box` 分支头 + 本仓库 `core-shim/` 叠加层；允许分支引用；缓存键 = 上游 SHA + shim 哈希 + 构建脚本哈希 |
| `repository-governance` | 「仓库目录职责明确」 | 新增顶层 `core-shim/` 的职责边界 |
| `repository-governance` | 「本地开发不依赖 Go 或 Android 编译环境」 | 不变（作为硬约束复述） |
| `outbound-protocols` | 「Supported protocol set」 | 删 `Xray`（VLESS 仅 standard）、`OpenVPN`/`OpenConnect`、`Mieru`/`TrustTunnel`/`Dnstt`/`MasterDns`、`AutoSelector`（§10.2/§10.3） |
| `outbound-protocols` | 「Custom and raw configs」 | 去掉 Xray 全配置子类型（`xrayoutbound`/`xrayfullconfig`） |
| `connectivity-testing` | 「Single profile URL test」「Batch testing」「Test configuration」 | 保留；注明由 shim 重建；移除 connect-only 产生路径（§10.1），并清理该规范中 1 处 AutoSelector 引用 |
| `profile-management` | 新增 Requirement；「Import and share」 | 升级后首次启动提示并删除全部不再支持的存量配置；导入/订阅遇不再支持类型直接丢弃 |
| `backup-restore` | 「Cross-platform restore」 | 恢复后丢弃不再支持的配置行；容器格式与校验不变 |
| `settings-storage` | 「Settings registry contract」 | 移除 10 个 xray 键；未知键忽略语义已有，无需新增 |
| `i18n` | 「语言目录条目完整覆盖基准」 | 删除默认与 `zh-rCN` 的 xray 字符串/数组后：不新增缺失、本次删除项清零（基线 21 → 11），剩余 11 项记为既有债务另立变更 |
| `auto-selector` | 全部四条 Requirement | **删除整个能力**（§10.3）；归档时移除 `openspec/specs/auto-selector/` |
| `diagnostics-logging` | 「Log export and sharing」 | 不变；`captureDiagnostics` 由 shim 保持格式 |
| `proxy-connection` | 新增 Requirement | 核心接驳面保持 `io.throneproj.mobile.*`（除已删除符号） |

---

## 9. CI / 真机验证矩阵与需回传证据

本地只跑静态校验（不编译 Go/Android）：

- `uv run tools/diagnostics/py_syntax_check.py tools/diagnostics/michongs_core_audit.py`（退出码 0）。
- `uv run tools/diagnostics/michongs_core_audit.py`（xray 命中并非降到 0：按 `tasks.md` 2.8 / 3.10 的白名单门禁判定——`pure_xray_candidate` 0 文件、`shared_boundary` 仅 `XrayOnlyLinkKeys.kt`、`mixed` 仅剩 `docs/design/michongs-core-audit.md` §3.5 第 3 点的保留注释文件，批次 3 后去掉 `DnsTunnel.kt`）。
- `uv run tools/diagnostics/i18n_coverage.py`（门禁口径：基线 `values-zh-rCN missing=21` → 本变更后 `missing=11`、无新增缺失、missing 与本次删除的 10 项无交集、`extra/placeholder/plural_qty/other` 均为 0；**不以退出码 0 为门禁**；剩余 11 项为既有债务，由独立变更处理）。

| 阶段 | workflow / job | 预期 | 需回传证据 |
|---|---|---|---|
| AAR + schema | `aar.yml` / `build-aar` | shim AAR 产出；`io/throneproj/mobile/Mobile.class` 与 `go/Seq.class` 断言通过；`jni/arm64-v8a/libthrone.so` 存在；`sing-box.json` 可解析 | action 日志、`unzip -l` 清单、schema 校验输出、`THRONE_CORE_SHA`/`THRONE_SHIM_SHA` |
| x86_64 验证构建 | `preview.yml` / `preview`（`THRONE_VERIFY_ABI=x86_64`） | 仅验证包产出，不进 Release | APK 列表、apksigner/zipalign 结果 |
| 发布构建 | `release.yml` / `release` | 仅 arm64-v8a | APK + `SHA256SUMS` |
| 真机：主链路 | — | 起停/暂停/唤醒/网络切换/分应用/VPN 授权正常 | logcat 片段、录屏或截图 |
| 真机：测试面 | — | 全组/单节点/当前连接 URL 测试（含 error/inconclusive、取消；不再产生 connect-only）、IP 测试、服务检查、路由测试与 coui.11 一致 | 测试结果截图、取消生效证据 |
| 真机：存量 -2 渲染 | — | 升级前已存 `LATENCY_CONNECT_ONLY = -2` 的行仍按 connect-only 渲染且 `isWorking()` 判定不变 | 列表截图 |
| 真机：流量与诊断 | — | per-tag 流量与速率正确；诊断包可采集可分享 | 流量页截图、诊断包文件 |
| 真机：升级前自动备份 | — | 升级后首次启动先导出全量 `.thrbackup`（WebDAV 直传 / SAF 一次选择），备份成功后才提示并删除；导出失败或取消时不删除，二次确认跳过可继续 | 备份文件、提示截图、迁移日志 |
| 真机：存量清理 | — | 升级后首次启动提示一次并删除全部不再支持的配置（xrayvless / custom-Xray / mieru / trusttunnel / dnstt / masterdns / openvpn / openconnect / autoselector）；导入/恢复丢弃同类条目 | 提示截图、迁移日志 |
| 真机：数据无损 | — | 订阅更新/导入/备份/恢复/自动清除 Unavailable 正常；非 xray 数据零丢失 | 前后 profile 数量对比 |

---

## 10. 冲突与缺口：已全部落定（2026-12-15）

### 10.1 connect-only —— 已定：移除产生路径，保留 DB 哨兵

- **决定**：URL 测试只保留 latency / error / inconclusive 三态。
- **依据**：connect-only 的唯一来源是 OpenVPN/OpenConnect 端点隧道状态，而这两类协议在 F 组下线。
- **范围（按实测爆炸半径）**：
  - 删除 App 侧 URL 测试链路的 `addVPNEndpointTag(...)`（`bg/proto/CoreUrlTest.kt:32`、`bg/test/ChainStepRunner.kt:95`、`bg/test/UrlTestRunner.kt:30,50`）与 `override fun onVPNStatus(...)`（`CoreUrlTest.kt:50`、`ChainStepRunner.kt:152`、`UrlTestRunner.kt:93`；第 4 处 `bg/VpnAuthRuntime.kt:45` 随 OpenVPN/OpenConnect 挑战链路移除）。
  - `exitsThroughVpn()`（`bg/proto/CoreUrlTest.kt:77`）**保留并迁移**：仍被 `bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 引用，迁移后恒为 false；`urlTestCurrent(...)` 保留 `vpnExit` 形参但不再使用。
  - `ProxyEntity.LATENCY_CONNECT_ONLY = -2`（`database/ProxyEntity.kt:245`）：**保留常量与读取/判定/渲染分支**（`isWorking():255`、`recordLatency():188`、9 处 UI 分支），存量 -2 行继续按 connect-only 渲染；只删写入路径（`ProxyEntity.kt:187-190`、`bg/test/ChainStepRunner.kt:129`、`bg/test/TestSession.kt:597`），不再产生新 -2，本批不做 -2 存量数据迁移。

### 10.2 协议缺口 mieru / trusttunnel / dnstt / masterdns —— 已定：与 F 组一起下线

- **决定**：删除 App 侧类型/UI/字符串与注册，修订 `outbound-protocols`；存量配置按 xray 同样方式处理（首次启动提示后自动删除，导入直接丢弃）。
- **依据**：fork 无这 4 类实现（`masterdns` 0 命中；`mieru`/`trusttunnel` 仅 `provider/parser/clash.go` 的 `not implemented`；`dnstt` 无实现）【t2 §3.2】【t3 实测】；用户选择不引入 `throneproj/sing-box` 的覆盖实现。

### 10.3 AutoSelector —— 已定：下线，不携带 overlay

- **决定**：移除 App 侧类型/UI/数据与 `openspec/specs/auto-selector/` 规范；`core-shim` 不携带 `protocol/group/autoselector*.go` 覆盖层；不引入 fork 的 smart 组（避免新增功能）。
- **依据**：实现在 `throneproj/sing-box`（`autoselector.go` 48,374 B + `autoselector_health.go` 9,802 B + option/constant 补丁），跨 v1.11.16 → v1.15.0-beta.1 谱系移植风险高；fork 全树 0 命中【t3 实测】。
- **连带**：`Mobile.setScreenOff`、`Instance.queryAutoSelectors`/`autoSelectorAction`、`AutoSelectorStatus` 从导出面移除；`bg/ServiceNotification.kt:225,300,339` 的 `setScreenOff` 调用删除。

### 10.4 `XrayStreamSetting` 删除顺序 —— 已定：先迁出再删

- **决定**：同一批次内先把 `upgradeXrayFinalmask`（`XrayStreamSetting.kt:740,2263,2308`）迁出，再删 `XrayStreamSetting.kt`。
- **依据**：`outbound/link/XrayOnlyLinkKeys.kt:5,16,59`（保留）依赖它；另一消费者 `scan/ScanProfiles.kt:17,222` 随扫描下线删除。直接删文件会让 Hysteria/Masque/Shadowsocks/Trojan/Vmess/WireGuard 6 个非 xray 协议 parser 无法编译。

### 10.6 回退形态 —— 已定：不提供回退包 + 升级前自动导出全量备份（2026-12-15 用户确认）

- **决定**：不保留任何回退包——不新增 `core` flavor 维度、不新增 `app/src/{legacy,newcore}` 源集、不构建旧核 AAR / 旧核 schema、不按 flavor 依赖 AAR、APK 命名不带 core 维度；VPN 端点成员在 `main` 内按 §10.1 摘除。
- **回退手段**：升级后首次启动、删除不再支持的配置之前自动导出全量 `.thrbackup`（WebDAV 优先 / SAF 一次选择 / 失败或取消不删除 / 二次确认可跳过），见 §6.2；升级说明与 CHANGELOG 声明「本版本不提供回退包；升级会自动导出备份」。
- **发布**：与 `coui-kit-migration` 同一发布，共享文件串行。

### 10.7 x86_64 验证构建形态（t6 评审 T6-F2）—— 已定：单 AAR 双 ABI

- **决定**：`THRONE_VERIFY_ABI=x86_64` 时在**同一个** `app/libs/ThroneCore.aar` 内额外包含 `jni/x86_64/libthrone.so`（gomobile `-target android/arm64,android/amd64`），不产出第二个 AAR；arm64 必检与 x86_64 条件校验作用于同一文件，x86_64 APK split 由 `Helpers.kt` 的条件产出，验证产物不进 Release。

### 10.5 测速 —— 已定：下线，不引入 speedtest-go

- **决定**：`startSpeedTest` / `querySpeedTest` 下线，`core-shim/go.mod` 不引入 `Mahdi-zarei/speedtest-go`；E 组只保留 `testRoute` / `startIPTest` / `startServiceTest` / `parseServiceChecks`。
- **依据**：fork 无 speedtest【t2 §3.2】；`StartNetworkQualityTest` 语义不同，不能顶替【t2 §4-E】。

---

## 附录：证据索引

- t1：`docs/design/michongs-core-audit.md`（§2 计数与逐符号 file:line、§3 四层分类与共享边界、§4 JNI 面、§5 存量数据、§6 94 文件附录）；脚本 `tools/diagnostics/michongs_core_audit.py`。
- t2：`docs/design/michongs-fork-evidence.md`（§1 基线/分叉、§2 移动面与 URLTest 语义、§3 AAR 可行性与 tags/依赖、§4 五组 shim 原料、§5 设计稿订正）。
- t3 新查证：`throneproj/Throne@8255e92e` 的 `core/go.mod`、`script/build_android.sh`、`script/gen_schema.sh`、`core/mobile/*`(26)、`core/internal/*`(31)、`core/cmd/schemagen`；`throneproj/sing-box@a024399f` 的 `protocol/group/autoselector*.go`、`constant/proxy.go`、`option/group.go`；fork 源码树协议目录与 `go.mod` replace；App 侧 `OutboundFactory.kt`、`CoreUrlTest.kt`、`TestProbe.kt`、`CoreDiagnostics.kt`、`TrafficUpdater.kt`、`AutoSelectorCore.kt`、`RouteTester.kt`、`IpTestRunner.kt`、`ServiceTestRunner.kt`、`SpeedTestRunner.kt`、`ScanBinding.kt`、`WarpRegistration.kt`、`QuicSignature.kt`、`SubscriptionFilters.kt`、`VpnAuthRuntime.kt`；`res/values*` 语言目录。
- 本稿未做：任何 Go/Android 编译、任何 `app/` 代码修改、任何 fork 二进制下载或运行。

（完）
