# 换核 + COUI-Kit 同一发布：核验报告（t32）

- 任务：t32（plan-verifier）｜日期：2026-12-15
- 仓库：ThroneForAndroid，分支 coui-ui（HEAD c64a73bb）
- 核验对象：`openspec/changes/michongs-core-migration/`（t29 修订）、`openspec/changes/coui-kit-migration/`（t30 修订）、`docs/design/michongs-coui-release-orchestration.md`（t31），以及两份决策稿的相关章节
- 判定依据：任务合同 1–4 项 + t29/t30/t31 的自报结论 + captain 裁定（不提供回退包、升级前自动全量备份、同一发布、图标全部走 Lucide）

## 0. 结论

**通过（无阻塞项）**。两个变更与发布编排在「不提供回退包 / 升级前自动备份 / 同一发布串行」上口径一致；delta requirement 全部有 WHEN/THEN；静态复跑与 git 范围通过。遗留 1 项中优（H1：设计稿 §0.0 仍是 flavor 时代的旧状态）与 4 项低优（H2–H5），均不影响实施链成立，建议在归档前处理。

## 1. 换核变更（M）

### 1.1 flavor / legacy 残留（通过）

对 proposal / design / tasks / 4 个相关 delta / decision 全文扫描 `flavor|legacy|newcore|build-legacy-aar|libs-legacy|sing-box-legacy`：

| 文件 | 命中 | 性质 |
| --- | --- | --- |
| proposal.md:23 | 1 | 「不保留任何回退包（无 core flavor、无 app/src/{legacy,newcore}…）」——否定性说明 |
| design.md:27,74 | 2 | Non-Goals 与决策 12「不保留任何回退包」——否定性说明 |
| design.md:53 | 1 | 「全部在 main 源集内完成，不拆源集、无 legacy 副本」——否定性说明 |
| tasks.md:5 | 1 | 头部「不提供任何回退包」——否定性说明 |
| decision.md:12,167,345,426 | 4 | §0 共识摘要、§5 Helpers.kt「不新增 core flavor 维度」、§7.3、§10.6——均为否定性说明 |
| specs/proxy-connection/spec.md | 0 | 「核心 flavor 与回退」需求已删除，仅剩「核心接驳面」1 条需求 + 2 场景 |
| specs/profile-management、backup-restore、repository-governance | 0 | — |

`tasks.md` 批次结构为 1–5（原批次 5「core flavor 与回退」已整段删除，原批次 6 重编号为批次 5）；无 `build-legacy-aar` / `libs-legacy` / `sing-box-legacy` 引用。

### 1.2 存量处置：先自动备份再删除（通过）

- `tasks.md:31-36`（2.6）五步齐备：① 扫描后**先自动导出全量 `.thrbackup`**（profiles + routes + settings + OTP + icons），WebDAV 已配置优先直传（复用 `database/backup/WebDavBackup.kt` 与 `ui/BackupFragment.kt` 的 `uploadToWebDav`），否则弹一次 SAF（复用 `ui/SaveDocument.kt`）；② 失败或取消 → 不删除、可重试，仅二次确认「跳过备份并删除」才继续；③ 成功后提示一次 → 确认 → 删除 → 清理 10 个 xray 设置键 → 写日志 + 一次性标记；④ 能力缺口注明；⑤ 恢复/导入仍直接丢弃。
- `specs/profile-management/spec.md:19-36`：ADDED「升级后清理不再支持的内核配置」改为备份先行，含「首次启动存在存量不支持配置」「备份导出失败或用户取消」「再次启动不再提示」3 个场景。
- `specs/backup-restore/spec.md:19-35`：ADDED「升级前自动全量备份」+ 3 个场景（WebDAV 已配置 / 未配置 WebDAV / 导出失败或取消）。
- `decision.md:309`（§6.2）、`:343`（§7.3）、`:391`（§9 真机行）、`:424`（§10.6）同步。
- `tasks.md:41`（2.11）与 `:66`（5.1）的真机验证均含自动备份项。
- 能力缺口断言复核成立：`database/backup/BackupExport.kt:40-44` 的 `Selection` 只有 `profiles/routes/settings/ipLists`；`:35` 注释明确「an empty otp_profiles」；`ThrBackup.kt:47-52` 的 `Parts` 已有 `otp`/`icons` 字段；`WebDavBackup.kt`、`SaveDocument.kt`、`BackupFragment.kt`（含 `uploadToWebDav`）、`BackupRestore.kt` 均存在。

### 1.3 delta requirement 结构（通过）

程序化检查 10 个 delta 共 **20 条 requirement**：MODIFIED/ADDED 全部 ≥1 个 `#### Scenario` 且含 `- **WHEN**` / `- **THEN**`；auto-selector 4 条 REMOVED 均含 Reason/Migration。分布：auto-selector 4、backup-restore 2、connectivity-testing 3、diagnostics-logging 1、i18n 1、outbound-protocols 2、profile-management 2、proxy-connection 1、repository-governance 3、settings-storage 1。

### 1.4 锚点与白名单复核（通过）

- `tasks.md` 54 处 `文件:行号`（去重 42）**全部可定位且在范围内**。抽样语义相符：`XrayStreamSetting.kt:740`（`fun upgradeXrayFinalmask`）、`:2263`/`:2308`（调用）、`XrayOnlyLinkKeys.kt:5,16,59`、`ScanProfiles.kt:17,222,246`、`XrayVlessSettingsActivity.kt:17,111,112,214`、`CoreUrlTest.kt:32,50,77`、`ChainStepRunner.kt:95,129,152`、`UrlTestRunner.kt:30,50,93`、`ProxyEntity.kt:245,255,188`、`BaseService.kt:23,253`、`ExitIp.kt:5,149`、`VpnAuthRuntime.kt:45`、`TestSession.kt:597`、`SpeedTestRunner.kt:102,106,158`。
- 2.8 白名单 A 的 5 个附加注释文件逐行核对为纯注释：`SubscriptionRoute.kt:159`、`QtStrings.kt:81`、`JsonWriter.kt:129`、`Hosts.kt:87`、`LinkBuilder.kt:15`；白名单 C 的 6 个文件逐行核对为描述已删 xray 子类型/类/行为的注释：`CustomSettingsActivity.kt:11,26,48`、`StandardV2RaySettingsActivity.kt:15-16`、`ServiceNotification.kt:136`、`JsonEditPage.kt:108`、`LocalPorts.kt:12`、`ProfileProvider.kt:8`。
- 白名单 B 的 7 个文件与审计 JSON 的 mixed 集合一致（`AutoSelectorPlan.kt`、`scan/EndpointSource.kt`、`scan/ScanProfiles.kt`、`SpeedTestRunner.kt`、`bg/scan/ScanTestConfig.kt`、`AutoSelectorSettingsActivity.kt`、`DnsTunnel.kt`）；3.10 的最终门禁已把 `DnsTunnel.kt` 从白名单 A 去掉（16 → 15）。
- 非白名单 mixed 文件抽查（PreferenceBlocks / ChainSettingsActivity / CoreSettingsScreens / BuildContext / ProfileConfigExport / Validation / MainActivity×2 / ProxyInstance / GeoDownloadRow / GeneratorSettings / RouteRule / ProfileJson / XmlSettingsPage / HomePage / Route / ProfileTextImport / RouteTesterActivity / TestNotification / LogExport）均为真实 xray import/分支/字段，属「删除分支」类；其中 `Validation.kt` 的 `xrayId`/`xrayUuid` 仅被 `XrayVless.kt:352`（本批删除）引用，删除安全。

## 2. COUI-Kit 变更（C）

### 2.1 core flavor 依赖残留（通过）

proposal / design / tasks / 3 个 delta / decision 全文扫描 `flavor|legacy|newcore`：仅 `specs/settings-storage/spec.md:7` 的 “legacy value”（指迁移前旧设置值，非产品风味）1 处；其余 0。`tasks.md:11` 明确 CI 任务名固定为 `app:assembleOssRelease`（`preview.yml:50`），同一发布内不因产品风味维度变化。

### 2.2 verify_abi 依赖表述（通过）

- `tasks.md:10`（0. 约定）：「x86_64 验证构建依赖 preview.yml 的 verify_abi 输入：**同一发布内由 michongs-core-migration 批次 1 提供**…本变更不重复引入该输入」。
- `tasks.md:15`：preview.yml 与 android-build「verify_abi 输入由换核变更批次 1 提供；本变更只消费该输入（8.9 / 9.7），不改这两个文件」。
- `tasks.md:21`（1.2）：「verify_abi 输入由换核变更批次 1 在同一发布内提供，本批不引入」。
- `tasks.md:115`（8.9）、`:126`（9.7）带【跨变更依赖】标注。
- 「本变更先于换核变更实施/尚未落地则同步加入」等条件句已删除（全文 0 命中）。

### 2.3 共享文件串行标注（通过）

- `tasks.md:12-16`（0. 约定）四条明细：Helpers.kt（compileSdk vs ABI splits/APK 命名）、app/build.gradle.kts（suqi8 移除 vs itoseo 引入/KSP/BOM）、preview.yml 与 android-build（只消费 verify_abi）、values*/strings.xml（换核资源删除之后串行、不新增缺失）。
- 【共享文件·串行】标注落在 1.1（:20）、1.2（:21）、1.3（:22）、9.1（:120）四处。

### 2.4 其他一致性（通过）

- 图标：captain 裁定后 18 个符号全部走 Lucide（tasks 3.2、design:60、proposal:25、decision:225,301、ui-toolkit R6:101「通用图标（含组件操作图标）MUST 优先使用 Lucide…coui-icons 仅限底栏导航状态与 ColorOS 特有图形」）；19 个候选名（含 `trash`/`delete`）经 `gh api repos/lucide-icons/lucide/contents/icons/<name>.svg` 全部存在。
- 计数订正：proposal:5 与 :47 已改为 40/47 与 40（t17 G1 已修）；proposal:26 已改为 9 个批次（t17 G2 已修）；tasks 3.10 新增设计确认步骤（t17 G7 已修）。
- KSP 断言复核：Maven Central `com.google.devtools.ksp:symbol-processing-api` 与 gradle plugin 的 metadata 最新均为 `2.3.15`，无 2.4.x——tasks 1.3「升到可用最新版（当前 2.3.15，Maven Central 无 2.4.x）」成立；其「若 CI 实证不兼容则排查可否移除 KSP，否则停止并回报」是合理的停止条件。
- delta 结构：3 个 delta 共 11 条 requirement（ui-toolkit 9、repository-governance 1、settings-storage 1）全部有 WHEN/THEN；场景数 25/4/2。
- tasks 12 处 file:line 全部在范围内；9 个批次各有 CI 步骤（:27,40,52,66,78,90,102,115,126）与真机验证（批次 1 不适用并注明原因）；无本地编译步骤（仅 :7 禁止性表述与 :27 的 CI 任务名）。

## 3. 发布编排（通过）

- 批次清单与两边 tasks 一致：M 5 批（1 core-shim/构建链、2 xray 删除+存量备份、3 F/B/C/E 下线、4 发布面、5 回归与发布验证）、C 9 批（工具链→主题→图标→基础控件→列表/表单→对话框→缺口→骨架/导航→清理）。
- 执行顺序 14 步覆盖 M1–M5 与 C1–C9 无遗漏：M1→M2→M3→C1→C2→C3→C4→C5→C6→C7→C8→M4→C9→M5；唯一可并行区间 C2–C7 与 M4，且「并行时仍不得把两变更的改动混入同一提交」。
- 跨变更依赖 4 条与两边 tasks 一致：C1 排在 M3 之后（M3.4 删 `coui/VpnAuthPage.kt`、M3.5 移除 `ProtocolBindings.kt` 注册分支）；C8/C9 的 x86_64 依赖 M1 的 `verify_abi`；C9 的 suqi8 归零依赖 M2/M3；M5 与 C9 的发布验证互为前置。
- 共享文件冲突表 5 行全覆盖：Helpers.kt、app/build.gradle.kts、preview.yml + android-build、values*/strings.xml、README/CHANGELOG；每行给出两侧改动与冲突处理（先落地方为准、rebase 重做、重跑该批 CI）。
- 验证矩阵可执行：CI 11 行（M1 aar + preview 不适用、M2 ×2、M3、M4、M5 release、C1 preview + aar 不适用、C2–C7、C8 ×2、C9 preview+release publish=false），每行有 workflow/job、预期、回传证据；真机 14 行（M1/M4/C1 不适用并注明原因）；本地静态校验清单与治理约束一致（无 gradlew/go build）。
- 发布说明要点 6 条与两边 tasks 一致（不提供回退包、自动全量备份 WebDAV 优先否则一次 SAF、失败/取消不删除、删除不可逆、BackupExport 能力缺口、仅 arm64-v8a、CHANGELOG 合并）。

## 4. 静态复跑与 git 范围（通过）

工作目录为仓库根；`uv` 绝对路径 `C:\Users\ljlgg\.astrbot_launcher\components\uv\uv.exe`；先设 `[Console]::OutputEncoding=[Text.Encoding]::UTF8` 与 `$env:PYTHONIOENCODING='utf-8'`；退出码先整体捕获再截取。

| # | 命令 | 退出码 | 结果 |
| --- | --- | --- | --- |
| CMD1 | `uv run tools/diagnostics/py_syntax_check.py <tools/diagnostics/*.py 全部 6 个>` | 0 | 6 个脚本全部 OK |
| CMD2 | `uv run tools/diagnostics/michongs_core_audit.py` | 0 | 1082 行；mobile 74 import / 31 文件 / 30 类型（3 别名）/ 39 符号 / 62 次出现（59 file:line）；xray 2606 行 / 94 文件 |
| CMD3 | `uv run tools/diagnostics/i18n_coverage.py` | 1 | `values-zh-rCN: missing=21 extra=0 placeholder=0 plural_qty=0 other=0`；按 tasks 2.5 口径判定（不以退出码 0 为门禁） |

`git status --porcelain`：未跟踪新增为两份变更目录、`docs/design/` 下 8 份文档（含本报告与发布编排）、`tools/diagnostics/michongs_core_audit.py`；**已跟踪修改仅 `docs/design/michongs-core-migration.md`（+94/-2）**，无 `app/` 与构建文件改动（`git diff --stat` 仅该文件）。

## 5. 遗留项与修复建议

### H1（中）设计稿 §0.0 仍是 flavor 时代的旧状态，与定稿后的变更相反

- 证据：`docs/design/michongs-core-migration.md` 的 §0.0（t7 集成回写，本次 git diff 的唯一已跟踪修改）仍写：共识 9「BuildConfig flavor 切换（legacy/newcore），默认 newcore，legacy 留一个版本后删」；「待决项」列回退形态 A/B 待用户选择；CI 清单含 `tasks 5.6 aar.yml（含 build-legacy-aar）+ preview（newcore 与 legacy 各一次）`、`tasks 6.1/6.3`；订正对照写「由 tasks.md 批次 1–6 取代」；交付清单未含发布编排与 COUI-Kit 线。而 t29 已定稿为「不提供回退包 + 升级前自动备份 + 5 个批次」，t31 已定「同一发布」。
- 风险：设计稿是团队目标的入口文档，读者会据 §0.0 认为回退形态仍未定、批次仍有 6 个。
- 修复：在 §0.0 追加一段「2026-12-15 后续定稿」：回退形态已定为不提供回退包（升级前自动全量备份）、批次为 1–5、与 COUI-Kit 同一发布（见 `michongs-coui-release-orchestration.md`），并把 CI 清单中的 5.6/6.1/6.3 行替换为现行 tasks 的 4.6/5.1/5.3；或在 §0.0 顶部加「本节为 t7 时点快照，最新以 openspec 变更与发布编排为准」的醒目提示。

### H2（低）M 的「发布编排」段落声称双方都改 app/build.gradle.kts，但 M 侧无具体改动

- 证据：M `tasks.md:9`「两者都改动以下共享文件…app/build.gradle.kts…」；M 的 tasks/design/proposal 全文无任何对 `app/build.gradle.kts` 的具体改动步骤；编排 §3 该行已如实注明「M 的 tasks 未列出对本文件的具体改动」。C `tasks.md:14` 却写「换核变更在同一文件改 KSP/插件与 CI 相关声明」，同样无 M 侧依据。
- 修复：M tasks:9 改为「潜在共享文件（M 侧暂无具体改动，若实施中需改须落在 M 自己的批次）」；C tasks:14 与 1.3 的对应表述改为「若换核变更需改本文件，须落在其自己的批次并串行」。

### H3（低）x86_64 触发方式在 C 侧与编排中仍写成环境变量名

- 证据：M `tasks.md:40`（2.10）与编排 §4.1 M2 行用输入名 `verify_abi=x86_64`；C `tasks.md:115`（8.9）、`:126`（9.7）与编排 §4.1 C8 行写 `THRONE_VERIFY_ABI=x86_64`。实际触发是 `workflow_dispatch` 输入 `verify_abi`，`THRONE_VERIFY_ABI` 是 M1.2 注入到 throne-core 与 Gradle 步骤的环境变量。
- 修复：C 8.9/9.7 与编排 C8 行统一为「以 `verify_abi=x86_64` 输入触发（注入 `THRONE_VERIFY_ABI`）」。

### H4（低）白名单 A 与 B 同时包含 DnsTunnel.kt，措辞自相矛盾

- 证据：M `tasks.md:38`（2.8）白名单 A 称「批次 2 不动的 16 个纯注释文件」并含 `outbound/common/DnsTunnel.kt`，白名单 B 又称「批次 3 才删除…7 个文件」并再次含 `DnsTunnel.kt`；3.10 已正确把它从最终白名单去掉。对 `A ∪ B` 的门禁无影响，但分类描述矛盾。
- 修复：把 `DnsTunnel.kt` 只放在白名单 B（批次 3 删除），A 改为 15 个文件；或在 A 中注明「DnsTunnel.kt 的注释本批保留、文件批次 3 删除（同列 B）」。

### H5（低）编排 §2.1 的 C1 关键产物写「KSP 可用最新版」，与 tasks 1.3 的停止条件不完全对齐

- 证据：编排 §2.1 C1 行写「Kotlin 2.4.20 / KSP 可用最新版 / Compose 对齐」；C tasks 1.3 明确「若 CI 实证 KSP 与 Kotlin 2.4.20 不兼容：先排查 KSP 使用点是否可移除，无法移除则本批不得推进并回报 captain」。编排未体现该停止条件。
- 修复：编排 §2.1 C1 行或 §2.3 第 4 步补一句「KSP 兼容性由 C1.8 CI 实证，不兼容且不可移除时停在 C1 回报」。

## 6. 通过项清单（摘要）

- M：flavor/legacy 残留仅在否定性说明中；proxy-connection delta 的 flavor 需求已删；存量处置为「先自动全量备份（WebDAV 优先否则一次 SAF）→ 失败/取消不删除（二次确认跳过除外）→ 成功后提示并删除」；20 条 delta requirement 全部有 WHEN/THEN；42 个锚点全部可定位；白名单 A/B/C 逐行核对成立。
- C：core flavor 依赖残留 0；verify_abi 表述为同一发布内由 M 批次 1 提供；共享文件步骤已标注串行（1.1/1.2/1.3/9.1）；图标裁定后 18 符号全走 Lucide 且 19 个候选名上游存在；11 条 delta requirement 全部有 WHEN/THEN；9 批次各有 CI/真机验证。
- 编排：14 步覆盖 M1–M5 与 C1–C9；共享文件冲突点 5 行全覆盖；验证矩阵 11 行 CI + 14 行真机可执行；未混批（批次不合并、并行不混提交）。
- 静态复跑：CMD1/CMD2 exit 0，CMD3 exit 1 按新口径处理；git 仅 1 个已跟踪文档修改（设计稿 §0.0 回写）+ 未跟踪新增，无 app/与构建文件改动。

## 附录：复跑命令原文

```powershell
# 工作目录：E:\hu\work\ThroneForAndroid
[Console]::OutputEncoding=[Text.Encoding]::UTF8
$env:PYTHONIOENCODING='utf-8'
$uv='C:\Users\ljlgg\.astrbot_launcher\components\uv\uv.exe'
$o1 = & $uv run tools/diagnostics/py_syntax_check.py (Get-ChildItem 'tools\diagnostics\*.py' | ForEach-Object { $_.FullName }) 2>&1; $c1 = $LASTEXITCODE
$o2 = & $uv run tools/diagnostics/michongs_core_audit.py 2>&1; $c2 = $LASTEXITCODE
$o3 = & $uv run tools/diagnostics/i18n_coverage.py 2>&1; $c3 = $LASTEXITCODE
git status --porcelain; git diff --stat
```

退出码：CMD1=0，CMD2=0，CMD3=1（按 tasks 2.5 口径判定）。
