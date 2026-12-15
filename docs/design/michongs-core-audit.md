# MiChongs 换核：Throne 调用面审计与 xray 删除清单

- 任务：t1（call-site-auditor）
- 日期：2026-12-15
- 仓库：ThroneForAndroid，分支 coui-ui（HEAD c64a73bb）
- 依据：docs/design/michongs-core-migration.md（设计稿 v1）+ 2026-12-15 已确认共识
- 复跑：`uv run tools/diagnostics/michongs_core_audit.py`（`--json-out PATH` 可落 JSON）。本报告所有计数来自该脚本。

## 0. 摘要

1. **设计稿 §1.1 的「`Mobile.*` 39 个符号、62 个调用点」成立**；「31 个类型」不成立：实测 **30 个**不同的 `io.throneproj.mobile.*` 导入类型名（3 个 `as` 别名），**31 是 import 的 .kt 文件数**；import 语句共 **74 行**。
2. **xray 匹配 app/src 共 2606 行 / 94 文件**（与设计稿一致）。只能以 app/src 为准：整个 app/（含 app/build 生成物）是 14412 行 / 843 文件，生成物不算源。
3. 94 个文件按删除风险分四层：**A 纯 xray 候选 9 文件 / 1050 行**；**D 共享边界 1 文件 / 32 行（不能直接删）**；**B 混合代码 77 文件 / 1063 行**；**C 资源与字符串 7 文件 / 461 行**。
4. **共享边界（必读）**：`XrayOnlyLinkKeys.kt` 被 6 个非 xray 协议（Hysteria/Masque/Shadowsocks/Trojan/Vmess/WireGuard）的链接解析器引用 → 不能整删。`XrayStreamSetting` / `XrayMultiplex` 没有非 xray 协议实现使用，但挂在 `Outbound` 基类的 `getXrayStream()/getXrayMultiplex()` 默认钩子上（Outbound.kt:245-246），删它们必须同批摘掉基类钩子。
5. **xray JNI 面**：`StartOptions` 的 xray 字段在 BoxInstance.kt:149-158；`ensureXrayAssets` 在 BoxInstance.kt:94-110；`Mobile.checkXrayConfig` 4 处（ProfileValidator.kt:147,156；SettingsMapper.kt:243,254）；`Mobile.xrayVersion` 1 处（CoreRuntime.kt:64）。
6. **存量数据**：`type='xrayvless'` 的 ProfileEntity 与 `type='custom'` 且 `outbound_json.subtype ∈ {xrayoutbound,xrayfullconfig}` 的 Custom 行。删 xray 注册后 `OutboundFactory.newByType` 返回 `InvalidOutbound(invalid=true)`（不崩：ProxyEntity.parseOutbound/ProfileValidator/ConfigGenerator 有 invalid 守卫），但会显示「this build cannot use」，——所以要按共识在首次启动提示后自动删除，而不是留成 InvalidOutbound。

## 1. 口径与复跑

- 范围：`app/src`（`app/build` 的 build/intermediates 生成文件不算）。
- xray 行：`re.IGNORECASE` 的 `xray` 对每一行做 search，一行算一次 → 2606 行 / 94 文件（与设计稿一致）。
- mobile import：`^import\s+io\.throneproj\.mobile\.(\w+)(?:\s+as\s+(\w+))?` → 74 行 / 31 个 .kt 文件 / 30 个不同导入类型名（3 个别名）。
- Mobile.*：`\bMobile\.(\w+)` → 39 个不同符号 / 62 次出现 / 59 个不同 file:line；有 2 行多处出现（CoreRuntime.kt:64 ×3、ProfileValidator.kt:156 ×2）。
- 静态校验：`uv run tools/diagnostics/py_syntax_check.py tools/diagnostics/michongs_core_audit.py` → OK；审计脚本 exit 0。

## 2. 设计稿 §1.1 数字核对

| 设计稿 / 队长初测声称 | 实测 | 判定 |
|---|---|---|
| `Mobile.*` 39 个符号 | 39 个不同符号 | 成立 |
| 62 个调用点 | 62 次出现（59 个不同 file:line） | 成立（按出现次数；2 行多值见上） |
| `io.throneproj.mobile.*` 31 个类型 | 30 个不同 import 类型名（3 个别名） | **不成立** — 31 是 import 的 .kt 文件数 |
| （队长初测）31 个 import 文件 / 74 处 import | 31 文件 / 74 行 | 成立 |

39 个 Mobile.* 符号里有 12 个是常量（7 个 LogLevel*、4 个 InterfaceType*、DNSModeDisabled=1），其余 27 个是方法符号。以下按设计稿 §1.1 的分组列出全部 39 个符号。

### 2.1 分组汇总

| 组 | 符号 | 出现 |
|---|---:|---:|
| 生命周期 | 6 | 6 |
| 延迟/测试 | 7 | 15 |
| 配置校验 | 2 | 6 |
| 路由测试 | 1 | 1 |
| 扫描 | 5 | 5 |
| WARP/签名 | 2 | 2 |
| 诊断 | 2 | 2 |
| 日志级别常量 | 7 | 16 |
| 接口类型常量 | 4 | 4 |
| 杂项 | 3 | 5 |

### 2.2 逐符号 file:line（全量）

#### 生命周期（6 符号 / 6 次）
- **setup** ×1 — bg/CoreRuntime.kt:57
- **setLogSink** ×1 — bg/CoreRuntime.kt:65
- **newInstance** ×1 — bg/proto/BoxInstance.kt:68
- **version** ×1 — bg/CoreRuntime.kt:64
- **goVersion** ×1 — bg/CoreRuntime.kt:64
- **xrayVersion** ×1 — bg/CoreRuntime.kt:64

#### 延迟/测试（7 符号 / 15 次）
- **startURLTest** ×4 — bg/proto/CoreUrlTest.kt:40；bg/test/ChainStepRunner.kt:102；bg/test/UrlTestRunner.kt:31；bg/test/UrlTestRunner.kt:58
- **stopTests** ×5 — bg/test/ChainStepRunner.kt:107；bg/test/TestEngine.kt:72；bg/test/TestEngine.kt:80；bg/test/TestProbe.kt:103；bg/test/TestSession.kt:122
- **startIPTest** ×1 — bg/test/IpTestRunner.kt:20
- **startServiceTest** ×1 — bg/test/ServiceTestRunner.kt:142
- **startSpeedTest** ×1 — bg/test/SpeedTestRunner.kt:106
- **querySpeedTest** ×2 — bg/test/SpeedTestRunner.kt:102；bg/test/SpeedTestRunner.kt:158
- **parseServiceChecks** ×1 — bg/test/ServiceDefinitions.kt:60

#### 配置校验（2 符号 / 6 次）
- **checkConfig** ×2 — bg/ProfileValidator.kt:156；database/SettingsMapper.kt:268
- **checkXrayConfig** ×4 — bg/ProfileValidator.kt:147；bg/ProfileValidator.kt:156；database/SettingsMapper.kt:243；database/SettingsMapper.kt:254

#### 路由测试（1 符号 / 1 次）
- **testRoute** ×1 — bg/RouteTester.kt:79

#### 扫描（5 符号 / 5 次）
- **scanProbe** ×1 — bg/scan/ScanBinding.kt:154
- **scanURLTest** ×1 — bg/scan/ScanBinding.kt:184
- **scanCheckNetwork** ×1 — bg/scan/ScanBinding.kt:206
- **queryScan** ×1 — bg/scan/ScanBinding.kt:162
- **stopScan** ×1 — bg/scan/ScanBinding.kt:170

#### WARP/签名（2 符号 / 2 次）
- **warpRegister** ×1 — bg/WarpRegistration.kt:31
- **genQuicSignature** ×1 — bg/QuicSignature.kt:14

#### 诊断（2 符号 / 2 次）
- **captureDiagnostics** ×1 — bg/CoreDiagnostics.kt:40
- **stopDiagnostics** ×1 — bg/CoreDiagnostics.kt:50

#### 日志级别常量（7 符号 / 16 次）
- **LogLevelTrace** ×3 — bg/CoreRuntime.kt:51；bg/CoreRuntime.kt:116；bg/CoreRuntime.kt:132
- **LogLevelWarn** ×3 — bg/CoreRuntime.kt:56；bg/CoreRuntime.kt:113；bg/CoreRuntime.kt:129
- **LogLevelPanic** ×2 — bg/CoreRuntime.kt:110；bg/CoreRuntime.kt:126
- **LogLevelFatal** ×2 — bg/CoreRuntime.kt:111；bg/CoreRuntime.kt:127
- **LogLevelError** ×2 — bg/CoreRuntime.kt:112；bg/CoreRuntime.kt:128
- **LogLevelInfo** ×2 — bg/CoreRuntime.kt:114；bg/CoreRuntime.kt:130
- **LogLevelDebug** ×2 — bg/CoreRuntime.kt:115；bg/CoreRuntime.kt:131

#### 接口类型常量（4 符号 / 4 次）
- **InterfaceTypeWIFI** ×1 — java/moe/matsuri/nb4a/NativeInterface.kt:210
- **InterfaceTypeCellular** ×1 — java/moe/matsuri/nb4a/NativeInterface.kt:211
- **InterfaceTypeEthernet** ×1 — java/moe/matsuri/nb4a/NativeInterface.kt:212
- **InterfaceTypeOther** ×1 — java/moe/matsuri/nb4a/NativeInterface.kt:213

#### 杂项（3 符号 / 5 次）
- **setScreenOff** ×3 — bg/ServiceNotification.kt:225；bg/ServiceNotification.kt:300；bg/ServiceNotification.kt:339
- **resolveDomains** ×1 — group/SubscriptionFilters.kt:276
- **DNSModeDisabled** ×1 — bg/VpnService.kt:195

### 2.3 设计稿「实例操作」组的 Instance 实例方法（不属于 Mobile.* 39）

设计稿 §1.1 的「实例操作」是 `Instance` 对象上的方法（`box.xxx()`），不在 `Mobile.*` 的 39 个静态符号里。已定位的调用点（对象为 `box` 或 `running.instance`）：

| 方法 | 已定位调用点（抽样，非穷举） |
|---|---|
| start | BoxInstance.kt:114 `box.start()`；ProxyInstance.kt:70 |
| pause | BaseService.kt:159 `box.pause()` |
| wake | BaseService.kt:164 |
| resetNetwork | BaseService.kt:166、100 |
| updateWIFIState | BaseService.kt:175、654 |
| needWIFIState | BaseService.kt:174、650 |
| updateRuleSets | BaseService.kt:270；DeferredRuleSets.kt:108 |
| watchVPNStatus | VpnAuthRuntime.kt:68 `started.box.watchVPNStatus(started)` |
| newTrafficReader | TrafficUpdater.kt:21 `box.newTrafficReader(...)` |
| localDNSFailure | BoxInstance.kt:117 |
| queryAutoSelectors | AutoSelectorCore.kt:14 |
| autoSelectorAction | AutoSelectorCore.kt:23、26 |
| testRoute | RouteTester.kt:60 `running.instance.testRoute(...)` |
| startServiceTest | ServiceTestRunner.kt:80 `running.instance.startServiceTest(...)`；ServiceTestRunner.kt:142 `Mobile.startServiceTest(...)` |

缺口：设计稿列出的 `Instance.query` 未在 app/src 找到 `box.query(...)` 调用（全仓 `.query(` 只命中 SQLite / ScanBinding.query / ContentResolver），疑为遗留名或已无调用点，需设计稿订正。

## 3. xray 删除面分类

### 3.1 四层汇总

| 层 | 文件 | 行 | 占比 | 处理 |
|---|---:|---:|---:|---|
| A 纯 xray 候选 | 9 | 1050 | 40.3% | 整文件候选（引用点同批摘） |
| B 混合代码 | 77 | 1063 | 40.8% | 逐分支摘 |
| C 资源/字符串 | 7 | 461 | 17.7% | 按下方键清单删 |
| D 共享边界 | 1 | 32 | 1.2% | **不可直接删**（见 3.5） |
| **合计** | **94** | **2606** | 100% | |

（审计脚本 categories 中 mixed=84= B 77 + C 7；pure=9；shared=1。）

### 3.2 A 类：xray 专属候选（9 文件 / 1050 行）——逐个核实

| 文件 | xray 行 | 只服务 xray 的核实 |
|---|---:|---|
| app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayStreamSetting.kt | 625 | Xray stream 设置模型（84 个顶层声明）；只被 XrayVless / Custom / ProfileImport 等 xray 路径引用，无其他协议类的字段使用 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/types/XrayVless.kt | 102 | `class XrayVless : Outbound("xrayvless")` @149；类型名注册在 OutboundFactory.kt:58 |
| app/src/main/java/io/nekohasekai/sagernet/ui/profile/XrayVlessSettingsActivity.kt | 78 | `class XrayVlessSettingsActivity : BindingSettingsActivity<XrayVless>()` @31；路由 ProfileSettingsRouter.kt:16 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayUpgrade.kt | 68 | xray 旧配置升级助手；无外部引用 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayMultiplex.kt | 54 | XrayMuxSettings/XrayMultiplex；只被 Outbound.kt:245-246 与 XrayVless.kt:159 引用 |
| app/src/main/java/io/nekohasekai/sagernet/bg/XrayGeoAssets.kt | 29 | xray geo 文件下载；调用方（BaseService/ProfileValidator/BoxInstance 等）都在 xray 配置路径 |
| app/src/main/java/io/nekohasekai/sagernet/ui/settings/XrayGeoSettingsScreen.kt | 30 | xray geo 设置页，无外部引用 |
| app/src/main/res/xml/xray_vless_preferences.xml | 49 | XrayVlessSettingsActivity 的布局（ProtocolBindings.kt:300） |
| app/src/main/res/xml/settings_xray_geo.xml | 15 | xray geo 设置页布局 |

结论：9 个都是真 xray-only（可整文件候选）；但必须先摘引用（Outbound 基类钩子、ProtocolBindings 路由、ProfileSettingsRouter 等）。

### 3.3 B 类：混合代码文件（77 文件 / 1063 行）的前 20 个

| 文件 | xray 行 |
|---|---:|
| app/src/main/java/io/nekohasekai/sagernet/outbound/types/Custom.kt | 137 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/import/ProfileImport.kt | 136 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/config/ChainBuilder.kt | 129 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/config/ConfigGenerator.kt | 129 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/OutboundFactory.kt | 35 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/types/Hysteria.kt | 29 |
| app/src/main/java/io/nekohasekai/sagernet/bg/ProfileValidator.kt | 26 |
| app/src/main/java/io/nekohasekai/sagernet/ui/LogHighlighter.kt | 24 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/import/CoreSupport.kt | 22 |
| app/src/main/java/io/nekohasekai/sagernet/bg/proto/BoxInstance.kt | 20 |
| app/src/main/java/io/nekohasekai/sagernet/ui/profile/PreferenceBlocks.kt | 20 |
| app/src/main/java/io/nekohasekai/sagernet/database/SettingsMapper.kt | 19 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/config/BuildState.kt | 18 |
| app/src/main/java/io/nekohasekai/sagernet/ui/profile/ChainSettingsActivity.kt | 18 |
| app/src/main/java/io/nekohasekai/sagernet/bg/test/TestProbe.kt | 17 |
| app/src/main/java/io/nekohasekai/sagernet/database/SettingsRegistry.kt | 16 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/Outbound.kt | 16 |
| app/src/main/java/io/nekohasekai/sagernet/ui/settings/CoreSettingsScreens.kt | 16 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/config/AutoSelectorPlan.kt | 15 |
| app/src/main/java/io/nekohasekai/sagernet/outbound/config/GeneratedConfig.kt | 15 |

（完整 94 文件见 §6 附录。）典型 xray 分支所在：`Custom.kt`（custom xray outbound/fullconfig 子类型）、`ProfileImport.kt`（useXrayVless 分流与 xrayvless 导入）、`ConfigGenerator.kt`/`ChainBuilder.kt`（xrayFullConfig 分支）、`BoxInstance.kt:149-158`（StartOptions 字段）、`SettingsRegistry.kt`/`DataStore.kt`（xray 设置键）、`ProfileValidator.kt`、`TestProbe.kt`。

### 3.4 C 类：资源与字符串（7 文件 / 461 行）

| 文件 | xray 行 | 备注 |
|---|---:|---|
| app/src/main/res/values/strings.xml | 203 | 其中 193 个 string 资源的 name 含 xray（xray_kcp_*, xray_mux_*, xray_geo_*, xray_vless_*, xray_log_level 等） |
| app/src/main/res/values-zh-rCN/strings.xml | 203 | 193 个 xray 名 key；必须与 default 同步删（i18n 覆盖率） |
| app/src/main/res/values/arrays.xml | 20 | 10 个 xray 数组名（xray_flow_*, xray_network_*, xray_xdrive_service, xray_security_*, xray_mux_udp443_*, xray_log_level, xray_vless_preference_entries） |
| app/src/main/res/xml/settings_core.xml | 15 | xray_log_level / xray_vless_preference / xrayGeoAssets / xray_use_system_ca 首选项 |
| app/src/main/res/xml/settings_presets.xml | 14 | cag_mux_xray 分类与 5 个 xray_mux_* 预设键 |
| app/src/main/res/values-zh-rCN/arrays.xml | 4 | xray_vless_preference_entries |
| app/src/main/res/menu/add_profile_menu.xml | 2 | action_new_xray_vless 菜单项 |

i18n 约束：仓库有 tools/diagnostics/i18n_coverage.py；删 string 时必须默认/zh-rCN 一起删，否则覆盖率检查会报。

### 3.5 D 类：共享传输层边界（不可盲删）

**1) `XrayOnlyLinkKeys.kt`（32 行）——被非 xray 协议的 link parser 引用：**
- 定义 `XrayOnlyLinkLayer` / `XrayOnlyLinkResult` / `reportXrayOnlyLinkKeys`（Xray-only link key 兼容性报告，给 sing-box 协议解析链接时告警）。
- 引用者 6 个非 xray 协议：Hysteria.kt:22-23,461,464；Masque.kt:22-23,233；Shadowsocks.kt:21-22,296,299；Trojan.kt:18-19,66-67；Vmess.kt:31-32,141,200；WireGuard.kt:23-24,542。
- 还 import 了 `upgradeXrayFinalmask`（XrayStreamSetting.kt）。**若删 XrayStreamSetting，这 6 个协议的 parser 都无法编译。**
- 保留边界：这不是 xray-core 的依赖，而是「sing-box 协议解析 Xray 风格链接时丢弃 xray-only 字段的兼容检查」。**本轮不要删**；若产品决定删，要单列并同时改 6 个协议的 link 解析与告警。

**2) XrayStreamSetting / XrayMultiplex 是 Outbound 基类的默认钩子（全协议共享代码路径，但非 xray 协议不实现）：**
- Outbound.kt:232 `isXray(): Boolean = false`；:245-246 `getXrayStream()/getXrayMultiplex()` 默认 new；:250 `buildXray`；:253 `hasXrayStream()`。调用点都在 `if (isXray())` / `if (hasXrayStream())` 保护内（:179,198,298,403）。
- 只有 XrayVless.kt:156-159 覆写 isXray/hasXrayStream/getXrayStream/getXrayMultiplex；Custom.kt:207-232 覆写 isXray/isXrayFullConfig/buildXray（不覆写 getXrayStream）。没有其他协议类覆写 → 无其它协议字段使用。
- 删除方式：连同 Outbound.kt 的 xray 钩子（:179-186,198,232-246,250,253,298,403-405）一起摘，不要只删文件。

**3) 非 xray 协议文件里 `xray` 的「兼容语义」注释/映射（不建议删）：** Hysteria.kt 29、Tls.kt 12、WireGuard.kt 11、Shadowsocks.kt 9、Vmess.kt 8、Transport.kt 6、Trojan.kt 4、Masque.kt 4、DnsTunnel.kt 4、ResolverSource.kt 2、common/Multiplex.kt 1。这些是「Xray 的链接写法/指纹/噪声语义」的兼容启发式（例：Tls.kt:142 xrayFingerprintFamily；Hysteria.kt:478 xray finalmask）；它们不是 xray-core 依赖，删掉会改变非 xray 协议的 link 导入行为。**保留边界：不动。**

## 4. xray JNI 入口与 StartOptions 字段（已核实）

- **StartOptions xray 字段**：BoxInstance.kt:147-159 `CoreConfig.toStartOptions()` → :149 needXray、:150 xrayConfig、:151 xrayOutboundDNSStrategy←xrayDnsStrategy、:152 addXrayFullConfig 循环、:155-158 xrayLazyStart/xrayIdleSeconds/xrayFullIdleSeconds。
- **ensureXrayAssets**：BoxInstance.kt:94-110（由 init() 的 `ensureXrayAssets()` @75 调用）。
- **CoreConfig xray 字段**：bg/proto/CoreConfig.kt:8-11 `xrayConfig, needXray, xrayDnsStrategy, xrayFullConfigs`；映射 :23-26。**GeneratedConfig** 字段 :27-30、默认 :50-53。
- **Mobile.checkXrayConfig** 4 处：ProfileValidator.kt:147、156；SettingsMapper.kt:243、254。**Mobile.xrayVersion** 1 处：CoreRuntime.kt:64。
- `Mobile.checkConfig` 2 处：ProfileValidator.kt:156；SettingsMapper.kt:268（要保留）。
- 其它 xray 专属入口：`XrayGeoAssets.needed/ensure/missing`（BoxInstance 94-110）、`XrayVlessSettingsActivity`、`XrayGeoSettingsScreen`。
- 结论：xray 相关 JNI 仅 `checkXrayConfig`、`xrayVersion` 两个符号，其余 xray 逻辑经 StartOptions 的 7 个字段与 CoreConfig/GeneratedConfig 的 4 个字段下的配置字符串走。删 xray 要删这些字段（它们是 io.throneproj.mobile.StartOptions 的绑定属性，shim 的 StartOptions 也必须去掉）。xrayConfig/fullConfig 字段是 `String`/`List<String>` 的 shim 签名必改项。

## 5. 存量 xray 配置（数据库影响）

- 存储形态：`ProxyEntity.type: String`（ProxyEntity.kt:45）+ `outbound_json`（:59）。
  - **xrayvless**：`type` 列 = `xrayvless`（XrayVless.kt:149 `Outbound("xrayvless")`）。
  - **custom Xray**：`type` 列 = `custom`，`outbound_json.subtype` = `xrayoutbound` 或 `xrayfullconfig`（Custom.kt:238-239；parseFromJson 读 `subtype` @69；字段 @42；isXray @207 / isXrayFullConfig @210）。
  - 其它相关搜索点：OutboundFactory.ALL_TYPES:40 与 CONVENTION_CLASSES:58（`xrayvless`→`XrayVless`）；ProtocolBindings.kt:25,54,201,300；ProfileSettingsRouter.kt:16；Custom.SUBTYPES:241；SubscriptionNameFilter.kt:27 把 `xrayvless` 归到 vless 订阅过滤。
- **删掉 xray 类型后的读取行为（实测路径）**：`ProxyEntity.parseOutbound(type, json)`（ProxyEntity.kt:295-300）→ `OutboundFactory.newByType(type)`（:86-93，未注册的 canonical 返回 `InvalidOutbound(canonical)`）→ `Outbound.kt:448-454` 的 InvalidOutbound `invalid=true`。
  - 不崩：ProfileValidator.kt:75-78 `if (outbound.invalid) return invalid("Corrupted data in isValid: ...")`；ConfigGenerator.kt:70 → `GeneratedConfig.failure("Profile $profileId has a type this build cannot use: ...")`；ChainBuilder.kt:253 同类消息。
  - 但语义是「this build cannot use / Corrupted data」→ 不满足共识第 8 条；必须按共识实现「升级后首次启动提示一次 → 自动删除（并清理相关设置键、写日志）；备份恢复/订阅导入遇 xrayvless/custom-Xray 直接丢弃」。
- 需要清理的相关设置键（10 个，SettingsRegistry.kt:249-254,398,430-437）：XRAY_MUX_CONCURRENCY, XRAY_MUX_MAX_CONNECTIONS, XRAY_MUX_XUDP_CONCURRENCY, XRAY_MUX_XUDP_PROXY_UDP443, XRAY_MUX_DEFAULT_ON, XRAY_LOG_LEVEL, XRAY_VLESS_PREFERENCE, XRAY_GEOIP_URL, XRAY_GEOSITE_URL, XRAY_USE_SYSTEM_CA；DataStore.kt:249-253,412,435-437,440 是对应属性。

## 6. 附录：全部 94 个 xray 命中文件（app/src，按行数降序）

| # | xray 行 | 分类 | 文件 |
|---:|---:|---|---|
| 1 | 625 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayStreamSetting.kt |
| 2 | 203 | mixed | app/src/main/res/values-zh-rCN/strings.xml |
| 3 | 203 | mixed | app/src/main/res/values/strings.xml |
| 4 | 137 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Custom.kt |
| 5 | 136 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/import/ProfileImport.kt |
| 6 | 129 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/ChainBuilder.kt |
| 7 | 129 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/ConfigGenerator.kt |
| 8 | 102 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/outbound/types/XrayVless.kt |
| 9 | 78 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/ui/profile/XrayVlessSettingsActivity.kt |
| 10 | 68 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayUpgrade.kt |
| 11 | 54 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/outbound/common/XrayMultiplex.kt |
| 12 | 49 | pure_xray_candidate | app/src/main/res/xml/xray_vless_preferences.xml |
| 13 | 35 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/OutboundFactory.kt |
| 14 | 32 | shared_boundary | app/src/main/java/io/nekohasekai/sagernet/outbound/link/XrayOnlyLinkKeys.kt |
| 15 | 30 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/ui/settings/XrayGeoSettingsScreen.kt |
| 16 | 29 | pure_xray_candidate | app/src/main/java/io/nekohasekai/sagernet/bg/XrayGeoAssets.kt |
| 17 | 29 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Hysteria.kt |
| 18 | 26 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/ProfileValidator.kt |
| 19 | 24 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/LogHighlighter.kt |
| 20 | 22 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/import/CoreSupport.kt |
| 21 | 20 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/proto/BoxInstance.kt |
| 22 | 20 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/PreferenceBlocks.kt |
| 23 | 20 | mixed | app/src/main/res/values/arrays.xml |
| 24 | 19 | mixed | app/src/main/java/io/nekohasekai/sagernet/database/SettingsMapper.kt |
| 25 | 18 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/BuildState.kt |
| 26 | 18 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/ChainSettingsActivity.kt |
| 27 | 17 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/test/TestProbe.kt |
| 28 | 16 | mixed | app/src/main/java/io/nekohasekai/sagernet/database/SettingsRegistry.kt |
| 29 | 16 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/Outbound.kt |
| 30 | 16 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/settings/CoreSettingsScreens.kt |
| 31 | 15 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/AutoSelectorPlan.kt |
| 32 | 15 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/GeneratedConfig.kt |
| 33 | 15 | mixed | app/src/main/res/xml/settings_core.xml |
| 34 | 15 | pure_xray_candidate | app/src/main/res/xml/settings_xray_geo.xml |
| 35 | 14 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/BuildContext.kt |
| 36 | 14 | mixed | app/src/main/res/xml/settings_presets.xml |
| 37 | 12 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/common/Tls.kt |
| 38 | 11 | mixed | app/src/main/java/io/nekohasekai/sagernet/database/DataStore.kt |
| 39 | 11 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/WireGuard.kt |
| 40 | 9 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/proto/CoreConfig.kt |
| 41 | 9 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Shadowsocks.kt |
| 42 | 9 | mixed | app/src/main/java/io/nekohasekai/sagernet/scan/EndpointSource.kt |
| 43 | 9 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/ProfileConfigExport.kt |
| 44 | 8 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Vmess.kt |
| 45 | 7 | mixed | app/src/main/java/io/nekohasekai/sagernet/validation/Validation.kt |
| 46 | 6 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/test/TestSession.kt |
| 47 | 6 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/MainActivity.kt |
| 48 | 6 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/common/Transport.kt |
| 49 | 5 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/proto/CoreUrlTest.kt |
| 50 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/BaseService.kt |
| 51 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/proto/ProxyInstance.kt |
| 52 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/GeoDownloadRow.kt |
| 53 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/ProtocolBindings.kt |
| 54 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/common/DnsTunnel.kt |
| 55 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Masque.kt |
| 56 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/types/Trojan.kt |
| 57 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/scan/ScanProfiles.kt |
| 58 | 4 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/MainActivity.kt |
| 59 | 4 | mixed | app/src/main/res/values-zh-rCN/arrays.xml |
| 60 | 3 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/GeneratorSettings.kt |
| 61 | 3 | mixed | app/src/main/java/io/nekohasekai/sagernet/route/RouteRule.kt |
| 62 | 3 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/CustomSettingsActivity.kt |
| 63 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/CoreRuntime.kt |
| 64 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/test/SpeedTestRunner.kt |
| 65 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/XmlSettingsPage.kt |
| 66 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/common/ResolverSource.kt |
| 67 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/json/ProfileJson.kt |
| 68 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/StandardV2RaySettingsActivity.kt |
| 69 | 2 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profiles/ProfileImports.kt |
| 70 | 2 | mixed | app/src/main/java/moe/matsuri/nb4a/utils/LogExport.kt |
| 71 | 2 | mixed | app/src/main/res/menu/add_profile_menu.xml |
| 72 | 1 | mixed | app/src/main/AndroidManifest.xml |
| 73 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/ServiceNotification.kt |
| 74 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/scan/ScanTestConfig.kt |
| 75 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/bg/test/TestNotification.kt |
| 76 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/HomePage.kt |
| 77 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/JsonEditPage.kt |
| 78 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/coui/Route.kt |
| 79 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/database/ProxyEntity.kt |
| 80 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/group/SubscriptionNameFilter.kt |
| 81 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/group/SubscriptionRefresh.kt |
| 82 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/group/SubscriptionRoute.kt |
| 83 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/QtStrings.kt |
| 84 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/common/Multiplex.kt |
| 85 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/LocalPorts.kt |
| 86 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/ProfileProvider.kt |
| 87 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/config/RouteRuleOrigin.kt |
| 88 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/json/JsonWriter.kt |
| 89 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/link/Hosts.kt |
| 90 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/outbound/link/LinkBuilder.kt |
| 91 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/AutoSelectorSettingsActivity.kt |
| 92 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/ProfileSettingsRouter.kt |
| 93 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/profile/ProfileTextImport.kt |
| 94 | 1 | mixed | app/src/main/java/io/nekohasekai/sagernet/ui/route/RouteTesterActivity.kt |

> 分类口径：pure_xray_candidate = 纯 xray 候选；shared_boundary = 共享边界（XrayOnlyLinkKeys.kt，不能直接删）；mixed = 混合（含 res 资源与本表 B/C 两类）。
