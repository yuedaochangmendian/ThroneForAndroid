# MiChongs 换核变更：静态校验与证据核验报告（t5）

- 任务：t5（plan-verifier）｜第 1 轮 2026-12-15（判定不通过）｜**第 2 轮重跑 2026-12-15（t14 + t15 修复后）**
- 仓库：ThroneForAndroid，分支 coui-ui（HEAD c64a73bb）
- 核验对象：`openspec/changes/michongs-core-migration/`（proposal.md / design.md / tasks.md / 10 个 delta spec）、`docs/design/michongs-core-audit.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-core-decision.md`、`tools/diagnostics/michongs_core_audit.py`
- 判定依据：任务合同 1–5 项 + 已确认共识 1–10 条 + captain 2026-12-15 新增 5 项结论（后者优先）

## 0. 第 2 轮结论

**通过（无阻塞项）。** 第 1 轮的 9 项 findings 中 **7 项已修复**（F1、F3、F4、F6、F7、F8、F9），**2 项部分修复**（F2、F5，残留见 R1、R2）；本轮另记 3 项低优（R3–R5）。

- 规范链（delta spec → design → tasks）现已自洽且可满足：connect-only 口径统一为「新测试不产生 connect-only、存量 -2 继续渲染且不迁移」，i18n 门禁改为按脚本输出判定（不要求退出码 0），x86_64 验证构建补了 CI 入口。
- 静态复跑、file:line 锚点、外部取证、治理合规、git 范围全部通过（§1–§5）。
- 残留项均为文档一致性与门禁可执行性问题，不影响规范链成立，修复建议见 §6.2。

## 1. 静态复跑（两轮均通过）

工作目录为仓库根；`uv` 绝对路径 `C:\Users\ljlgg\.astrbot_launcher\components\uv\uv.exe`（0.11.19）；先设 `[Console]::OutputEncoding=[Text.Encoding]::UTF8` 与 `$env:PYTHONIOENCODING='utf-8'`；退出码须先整体捕获再截取（`| Select-Object -First N` 会让 `$LASTEXITCODE` 为空）。

| # | 命令 | 第 1 轮 | 第 2 轮 | 结果 |
| --- | --- | --- | --- | --- |
| CMD1 | `uv run tools/diagnostics/py_syntax_check.py <tools/diagnostics/*.py 全部 6 个文件>` | exit 0 | exit 0 | 6 个脚本全部 `OK`（含 `michongs_core_audit.py`） |
| CMD2 | `uv run tools/diagnostics/michongs_core_audit.py` | exit 0 | exit 0 | 1082 行；计数与 t1 报告一致 |
| CMD3 | `uv run tools/diagnostics/michongs_core_audit.py --json-out <tmp>` | exit 0 | — | JSON 33,605 B（供 §3/§4 逐项核对） |
| CMD4 | `uv run tools/diagnostics/i18n_coverage.py` | exit 1 | exit 1 | `values-zh-rCN: missing=21 extra=0 placeholder=0 plural_qty=0 other=0`；第 2 轮起**不再以退出码 0 为门禁**（见 §6.1 F3） |

CMD2 计数（两轮一致）：mobile 74 行 import / 31 文件 / 30 个不同类型（3 别名）/ `Mobile.*` 39 符号 / 62 次出现（59 个 file:line）；xray 2606 行 / 94 文件 = pure 9 文件 1050 行 + shared_boundary 1 文件 32 行 + mixed 84 文件 1524 行（代码 77/1063 + 资源 7/461）。第 1 轮 CMD2 输出 SHA256：`DE47154FC24B25DF7FF69F3BEA8B21E6FAA8A3E8EA7CE4CDC619973088F7BCFA`。

审计脚本与 `michongs-core-audit.md` 在两轮之间未变更（mtime 仍为 2026-12-15T05:16Z / 05:18Z；脚本 SHA256 `A2439023…F2764`）。

## 2. file:line 与外部取证抽样（第 1 轮完成，源文件未变更）

### 2.1 审计报告与 tasks 锚点

- `docs/design/michongs-core-audit.md`：125 处 `文件:行号`（去重 107）**全部可定位且行号在范围内**；抽样 14 处语义相符（`Outbound.kt:245-246`、`BoxInstance.kt:94-110,149-158`、`ProfileValidator.kt:147,156`、`SettingsMapper.kt:243,254`、`CoreRuntime.kt:64` 等）。
- `tasks.md` 第 1 轮约 60 个锚点逐条命中；第 2 轮重扫 31 个唯一 `文件:行号` 引用，**全部在范围内**。
- design.md:51 的 9 处 `-2` UI 分支全部命中；design.md:40 的 TestRequest 字段判断成立（`testDownload/testUpload/simpleDownload/simpleDownloadAddr` 仅 `SpeedTestRunner.kt`；`traceColo` 仅 `WarpFinderRun.kt`；`onlyCountry/countryConcurrency/skipIPInfo` 在 app/src 0 命中）。

### 2.2 fork 与现内核基线（`gh api`）

| 断言 | 复核 | 结果 |
| --- | --- | --- |
| tag commit `2941ca39a0feb18290d9215ca9f216e7b7bf557b`、分支头 `098396306fd30242996374ee422810f5a9303430` | `gh api repos/MiChongs/sing-box/commits/…` | 一致 |
| JNI 包名 `io.nekohasekai.libbox` | `cmd/internal/build_libbox/main.go:150-151`（`-javapkg=io.nekohasekai`、`-libname=box`） | 证实 |
| 4 ABI | `main.go:279-282` `androidArchList` | 证实 |
| sharedTags 无 openvpn/openconnect、含 with_xhttp | `main.go:73` | 证实 |
| 无 xray-core / speedtest-go / mieru | `go.mod`（`module github.com/sagernet/sing-box`、`go 1.26.11`）零命中 | 证实 |
| URLTest 仅 STARTED / 分支 / 单出站 Prober | `daemon/started_service.go:720-723,735-748,747-763` | 证实 |
| libbox 90 文件（设计稿 94 为误） | git tree：90 blob + 4 tree | t2 订正成立 |
| 现内核基线 | `throneproj/Throne@8255e92e`：`core/go.mod`（`module ThroneCore`、`go 1.27`、replace 链、xray-core、speedtest-go）、`script/build_android.sh`（TAGS/TARGET/`-javapkg=io.throneproj -libname=throne`）、`core/mobile` 26 个文件 | 证实；design.md:32 的「保留 19 + 不移植 7」= 26 成立 |
| CI 断言行号 | `.github/actions/throne-core/action.yml:96-97,99-102` | 与 tasks 1.2 描述一致 |

## 3. 共识一致性（通过）

| 共识 / 新结论 | 落实位置 | 判定 |
| --- | --- | --- |
| 1 Go shim、保持 `io.throneproj.mobile.*` | proposal:9,15；design:30-34,36-42；tasks:8 | 通过 |
| 2 xray 整族删、保留 XHTTP | proposal:17；tasks:8,20-23 | 通过 |
| 3 补 shim 组 A/B/D/E | proposal:21；design:17,37-41；connectivity-testing / diagnostics-logging delta；tasks:29,66 | 通过 |
| 4 F 组下线 | proposal:20；tasks:33-36 | 通过 |
| 5 换核+删 xray 合并同一批 | tasks:3 | 通过 |
| 6 仅发 arm64 + 保留 x86_64 验证 | proposal:16,22,48；design:44,64；tasks:9,28,48-50,53；repository-governance delta:41,48-51 | 通过（CI 入口已补，F4 修复） |
| 7 跟踪 `refs/heads/xiaobaf14g-testing` | proposal:16,56；design:44,46；tasks:9-10；repository-governance delta:21,28-31 | 通过 |
| 8 存量首次启动提示后删、导入丢弃 | proposal:19；design:56；tasks:24,40；profile-management / backup-restore delta | 通过 |
| 9 flavor 回退 | proposal:23；design:66；tasks:57-62；proxy-connection delta:18-29 | 通过 |
| 10 顶层 `core-shim/`、缓存键含 shim 哈希 | proposal:15-16；design:30-33,44；tasks:8-9；repository-governance delta:7,14-17,21,33-35 | 通过 |
| 新1 connect-only | connectivity-testing delta:6,21-24；proposal:18；design:48-52；tasks:22 | **规范链已一致**（F1 修复）；proposal 3 处摘要行残留（R1） |
| 新2 四协议下线 | proposal:34,63；design:58；tasks:37,40；outbound-protocols delta:6,12-18 | 通过 |
| 新3 AutoSelector 下线 | proposal:40,64；design:60；tasks:38,41；auto-selector delta（REMOVED 4 条，名称与主规范逐一对应） | 通过 |
| 新4 测速下线 | proposal:65；design:62；tasks:39；decision:156,259,418-421 | 通过 |
| 新5 先迁出 `upgradeXrayFinalmask` 再删 | tasks:19 在 20 之前；design:54（消费者三处已列全，F8 修复） | 通过 |
| 不新增功能 | design:21-26；tasks 无新能力 | 通过 |

独立推算仍成立：design.md:37-38 的 JNI 最终集合「39 → 26 符号、30 → 24 类型」可由审计符号表验证（删除 13 个符号、6 个类型）；tasks 3.10 的 `mobile.mobile_symbols == 26`、`mobile.distinct_import_types == 24` 与 JSON 键名一致、可机械判定。

## 4. 治理合规（通过）

| 检查项 | 结果 | 证据 |
| --- | --- | --- |
| tasks.md 无本地 Go/Android 编译步骤 | 通过 | 仅 tasks:4、:60 两处禁止性表述 |
| 每个实现批次后紧跟 CI/真机验证 | 通过 | 批次1 → 1.7 + 1.8（preview 不适用，注明原因）；批次2 → 2.10 + 2.11；批次3 → 3.12；批次4 → 4.6（release 不适用，注明原因）；批次5 → 5.6；批次6 → 6.1 + 6.3 |
| 验证阶段写明 workflow/job、场景、预期、回传证据 | 通过 | tasks:14,28,29,44,53,62,66,68 |
| Python 脚本位于 `tools/diagnostics/` 且用 `uv run` | 通过 | `tools/diagnostics/michongs_core_audit.py`；无其他新增脚本 |
| 无 `app/` 与构建文件改动 | 通过 | `git status --porcelain` 仅未跟踪新增；`git diff --stat` 为空 |
| delta spec 每条 requirement 有 WHEN/THEN | 通过 | 程序化检查 10 个文件 20 条 requirement：MODIFIED/ADDED 全部 ≥1 个 `#### Scenario` 且含 WHEN/THEN；auto-selector 4 条 REMOVED 均含 Reason/Migration |
| repository-governance 修订包含 | 通过 | delta:7（目录职责 + `core-shim/`）、:19-35（核心来源、分支引用、缓存键）、:39-51（JNI 面、ABI 断言、x86_64 验证构建 CI 入口） |
| i18n 门禁可执行 | 通过 | tasks:23,26,37,42 与 i18n delta:6,19 改为按输出判定（missing 21→11、无新增缺失、与本次删除的 10 项无交集、`extra/placeholder/plural_qty/other` 为 0；不以退出码 0 为门禁） |

## 5. git 改动范围（通过）

`git status --porcelain`（全部为未跟踪新增，已跟踪文件零修改）：

- 本变更：`docs/design/michongs-core-audit.md`、`docs/design/michongs-core-decision.md`、`docs/design/michongs-fork-evidence.md`、`docs/design/michongs-verification-report.md`、`openspec/changes/michongs-core-migration/`、`tools/diagnostics/michongs_core_audit.py`
- 另一变更（COUI-Kit 线）：`docs/design/coui-kit-*.md`、`openspec/changes/coui-kit-migration/`——提交时须与本变更分开（F10）

## 6. findings 状态

### 6.1 第 1 轮 findings 的修复状态

| # | 级别 | 问题 | 第 2 轮状态 | 证据 |
| --- | --- | --- | --- | --- |
| F1 | blocker | connectivity-testing delta「MUST NOT report a connect-only outcome」与 design/tasks 保留存量 -2 渲染矛盾 | **已修复** | delta:6 改为「MUST NOT produce a new connect-only outcome；升级前已存的 -2 MAY 继续按 connect-only 渲染，且 MUST NOT 迁移或改写」；新增场景 :21-24 |
| F2 | high | proposal 与 design/tasks 对 exitsThroughVpn / LATENCY_CONNECT_ONLY 去留表述相反 | **部分修复** | proposal:18 已与 design:50-51 / tasks:22 一致；但 proposal:36、:51、:66 仍为旧口径 → R1 |
| F3 | high | i18n 门禁（退出码 0）在基线不可达 | **已修复** | tasks:23,26,37,42 与 i18n delta:6,19、decision:218,362,375 改为输出口径 |
| F4 | medium | x86_64 验证构建无 CI 入口 | **已修复** | tasks:9（1.2 新增 `preview.yml` 输入 `verify_abi` + `android-build` 同名 input + 注入 `THRONE_VERIFY_ABI`）、tasks:28（2.10 用该输入触发两次）、design:44、proposal:48、repository-governance delta:41,48-51 |
| F5 | medium | mixed 文件覆盖与验收口径不可机械判定 | **部分修复** | tasks:20（pure=0 / shared=1 的 JSON 判定）、:21（其余 mixed 以 audit §6 附录与 JSON `all_files` 为准并逐文件标注）、:26（基线 JSON + 白名单 + 行数不高于基线）、:42（26/24 机械条件）；残留见 R2 |
| F6 | low | proposal 把 GeneratedConfig.kt 写成 `bg/proto/` | **已修复** | proposal:47 改为 `outbound/config/GeneratedConfig.kt` |
| F7 | low | i18n delta 的 24/52 计数陈旧 | **已修复** | i18n delta:6 改为「以 `i18n_coverage.py` 实际统计为准」 |
| F8 | low | design 漏列 2 个 `upgradeXrayFinalmask` 消费者 | **已修复** | design:54 列出三处消费者（含 `ScanProfiles.kt:17,222,246`、`XrayVlessSettingsActivity.kt:17,111,112,214`） |
| F9 | low | 决策稿与 governance delta 残留 overlay 措辞 | **已修复** | decision:140「本变更无 `core-shim/overlay/`」；repository-governance delta:7,21 同步 |
| F10 | info | 工作树混有 COUI-Kit 线产物 | 仍适用 | 集成/提交时分开 |

### 6.2 第 2 轮残留与新增（均非阻塞）

#### R1（中）proposal 仍有 3 处摘要行与规范链相反

- 证据：proposal:18 / design:50-51 / tasks:22 / connectivity-testing delta:6 已统一为「移除产生路径、保留 `exitsThroughVpn()`（迁移为恒 false）、保留 -2 常量与读取/渲染、本批不迁移」；但 proposal:36 仍写「URL 测试只保留三态（移除 connect-only）」、:51 仍写「URL 测试不再有 connect-only 态」、:66 仍写「移除 `TestRequest.AddVPNEndpointTag`、`URLTestHandler.OnVPNStatus`、`exitsThroughVpn`、`LATENCY_CONNECT_ONLY` 分支」。
- 风险：按 :66 实施会删除 `exitsThroughVpn()`（`bg/BaseService.kt:23,253` 与 `widget/ExitIp.kt:5,149` 仍引用）与 -2 渲染分支，破坏非测试链路与存量数据展示。
- 修复：把 proposal:36、:51、:66 改为与 :18 一致的口径（只移除产生路径与 JNI 入口；存量 -2 继续渲染且不迁移）。

#### R2（中）批次 2 的 mixed 白名单门禁在 2.8 处可能不可满足，且白名单引用不够闭合

- 证据：tasks:26 要求「`xray.all_files` 中 `category == "mixed"` 的文件集合 ⊆ §3.5 保留边界白名单（… 等纯注释/兼容语义文件）」；audit §3.5 第 3 项的保留注释文件为 11 个（`Hysteria/Tls/WireGuard/Shadowsocks/Vmess/Transport/Trojan/Masque/DnsTunnel/ResolverSource/common/Multiplex`），与 tasks 举例一致，但 tasks 用「等」使白名单不闭合，且「§3.5」未标明是 audit 的 §3.5（decision 的 §3.5 是「批次组织」）。
- 可行性：批次 3 才删除的 6 个 mixed 文件（`outbound/config/AutoSelectorPlan.kt` 15 行、`scan/EndpointSource.kt` 9、`scan/ScanProfiles.kt` 4、`bg/test/SpeedTestRunner.kt` 2、`bg/scan/ScanTestConfig.kt` 1、`ui/profile/AutoSelectorSettingsActivity.kt` 1）在批次 2 结束时仍存在；若不在批次 2 额外清掉它们的 xray 命中（其中 `ScanProfiles.kt:222` 只是注释），2.8 的「mixed ⊆ 白名单」无法成立。`outbound/common/DnsTunnel.kt` 在白名单内但批次 3 删除，3.10 也未重述 mixed 门禁。
- 修复（二选一）：(a) 把 mixed 白名单门禁从 2.8 移到 3.10（批次 3 删除之后），2.8 只保留 pure=0 / shared=1；(b) 在 2.8 增加第二类白名单「批次 3 待删文件（允许残留 xray 命中）」并显式列出这 6 个文件；同时把「§3.5」写全为「`docs/design/michongs-core-audit.md` §3.5 第 3 项」并去掉「等」，3.10 补上最终白名单（不含 `DnsTunnel.kt`）。

#### R3（低）批次 1 的提交范围未包含 1.2 新增的两个文件

- 证据：tasks:9（1.2）新增修改 `.github/workflows/preview.yml` 与 `.github/actions/android-build/action.yml`；tasks:13（1.6）的提交范围只列 `core-shim/**` + `.github/actions/throne-core/action.yml` + `nb4a.properties`。
- 修复：1.6 的范围补上这两个文件。

#### R4（低）决策稿对审计脚本的期望值与 tasks 不一致

- 证据：decision:218 写「`michongs_core_audit.py` 应回到 0 命中」；tasks:26 的门禁是「mixed ⊆ 保留边界白名单（非 0）」，decision:374 写「0 或仅剩 §3.2 的保留边界」。
- 修复：decision:218 改为「xray 命中仅剩保留边界白名单（audit §3.5 第 3 项的 11 个文件 + `XrayOnlyLinkKeys.kt`）」。

#### R5（低）tasks 3.10 未重述 mixed 白名单门禁

- 证据：tasks:42（3.10）只列 `mobile_symbols == 26`、`distinct_import_types == 24`、pure=0、shared=1。
- 修复：3.10 补「mixed ⊆ 最终白名单（不含批次 3 已删文件）且行数不高于基线」。

## 7. 通过项清单（摘要）

- 静态复跑两轮一致：CMD1/CMD2 exit 0，计数与审计报告一致；CMD4 exit 1 已按新门禁口径处理。
- 审计报告 107 个 file:line、tasks 31 个锚点全部可定位；fork 取证与现内核基线断言全部复核成立；源文件两轮之间未变更。
- 共识 1–10 与新增结论 2/3/4/5 全部落实；connect-only 规范链（delta/design/tasks）已自洽；未夹带新增功能。
- 治理合规：tasks 无本地编译步骤、每批有验证阶段（不适用项注明原因）、脚本位置正确、无 app/改动、20 条 delta requirement 均有 WHEN/THEN 或 REMOVED 的 Reason/Migration、repository-governance 修订齐全、x86_64 验证构建有 CI 入口、i18n 门禁可执行。
- git 范围干净（仅未跟踪新增）。

## 附录：复跑命令原文

```powershell
# 工作目录：E:\hu\work\ThroneForAndroid
[Console]::OutputEncoding=[Text.Encoding]::UTF8
$env:PYTHONIOENCODING='utf-8'
$uv='C:\Users\ljlgg\.astrbot_launcher\components\uv\uv.exe'
$o1 = & $uv run tools/diagnostics/py_syntax_check.py (Get-ChildItem 'tools\diagnostics\*.py' | ForEach-Object { $_.FullName }) 2>&1; $c1 = $LASTEXITCODE
$o2 = & $uv run tools/diagnostics/michongs_core_audit.py 2>&1; $c2 = $LASTEXITCODE
$o3 = & $uv run tools/diagnostics/i18n_coverage.py 2>&1; $c3 = $LASTEXITCODE
```

退出码：CMD1=0，CMD2=0，CMD3（i18n_coverage）=1（按 tasks 2.5 口径判定，不以退出码 0 为门禁）。
