# COUI-Kit 替换与 Lucide 图标：最终核验报告（t17）

- 任务：t17（plan-verifier）｜日期：2026-12-15｜**取代 t11 预核结论**（t11 报告内容已并入本报告）
- 仓库：ThroneForAndroid，分支 coui-ui（HEAD c64a73bb）
- 核验对象：`openspec/changes/coui-kit-migration/`（proposal.md / design.md / tasks.md / 3 个 delta spec）、`docs/design/coui-kit-migration-audit.md`（t8）、`docs/design/coui-kit-evidence.md`（t9）、`docs/design/coui-kit-decision.md`（t10/t16）
- 判定依据：用户三项决定（先方案后实施 / Lucide 优先 + coui-icons 兜底 / compileSdk 抬 37.1）+ captain 默认口径落定的 ①–④ + 任务合同 1–4 项

## 0. 结论

**通过（无阻塞项）**：①–④ 已在 proposal / design / tasks / delta / 决策稿五处一致落定，7 份文档中「待定 / 待 ①②③④ / 待 CI / 待确认 / 两方案并列 / 待用户 / 拍板 / 需产品决定 / 批次 10」命中 **0**；取证与锚点复核全部成立；治理合规与 git 范围通过。

遗留 3 项中优、5 项低优、1 项待用户确认（§6），均为文档一致性或跨变更依赖，不影响方案成立，建议在评审/归档前处理。

## 1. 锚点与取证复核（通过）

### 1.1 审计报告锚点

`docs/design/coui-kit-migration-audit.md` 全部 `文件:行号` 引用 981 处（去重 **932**），本次重跑 **全部可定位且行号在范围内，0 处越界/缺失**（t11 结论复现）。抽样语义相符：`buildSrc/src/main/kotlin/Helpers.kt:51` → `compileSdk = 37`；`app/build.gradle.kts:112-117` → suqi8 六件套；`coui/GroupEditPage.kt:494` 等 → `COUIIcons.Ok`；`coui/GroupsPage.kt:65` 等 → `COUIIcons.Add`。

### 1.2 计数复算

| 指标 | 文档值 | 独立复算 | 判定 |
| --- | --- | --- | --- |
| suqi8 import 行 / 不同符号 | 338 / 119 | 338 / 119 | 一致 |
| `coui` 包 .kt 文件 | 47 | 47 | 一致 |
| 含 suqi8 引用的文件 | **43**（proposal:5,47；decision §0.3） | **40**（audit §1.4 表也只有 40 行） | **不一致，见 G1** |
| 使用点 | 583（27+338+218） | 按附录 B 口径实现得 590 | 上界口径，见 t11 F5（未修） |
| `COUIIcons` 符号 / 使用处 | 18 / 32 | 18 / 32 | 一致 |
| `icon.extended.*` import | 31 | 31 行 / 18 个图标 | 一致 |
| `R.drawable.*`（coui 包） / material icons / squircle | 1 / 0 / 0 | 1 / 0 / 0 | 一致 |

### 1.3 上游取证复核（`gh api` + Maven/Google 直读）

| 断言 | 复核 | 结果 |
| --- | --- | --- |
| `io.github.itoseo:coui` / `coui-icons` / `coui-material3` 最新同版本 **17.0.1** | Maven Central `maven-metadata.xml`（release=latest=17.0.1）+ 三个 POM | 证实 |
| 许可证 MPL-2.0；`coui` 传递依赖 `ui/animation/foundation/runtime 1.13.0`、`navigation3-ui 1.2.1`、`kotlin-stdlib 2.4.20`、`lifecycle-runtime-compose 2.10.0`、`dynamicanimation 1.1.0`、`core-ktx 1.19.1`；`coui-material3` → `material3 1.5.0`、`material-color-utilities 5.0.1` | 三个 POM | 证实 |
| `minSdk 31` / `minCompileSdk 37.1` / `minAgpVersion 9.1.0` / Java 17 / 禁止 `overrideLibrary` | `docs/guide/compatibility.md` | 证实 |
| tag `v17.0.1` → `1b5b6d8a527b56f1f3928f7c78db0d60d36622df`；main HEAD `9356b7483601e8d20795a1a06da1c11a7e709e7e` | `gh api repos/ItosEO/COUI-Kit/commits/…` | 证实 |
| API 门槛（底栏/Fab/浮动工具栏/顶栏按钮/顶栏搜索/ChipTab/输入栏 34+；ProgressBar 与 RuntimeShader 33+；BottomSheet 基础 31+/材质 33+/顶部按钮浮动材质 34+；Button/SegmentedControl 传 `backdrop` 需 34+ 且低版本抛 `IllegalStateException`；Menu Fast Kawase 33+） | `docs/guide/compatibility.md` | 证实 |
| 图标策略原文：「底栏导航 / ColorOS 特有图形 / 组件操作图标」推荐 COUI 图标，「其他通用图标建议优先考虑 Lucide Icons」 | `docs/components/icons.md` | 证实（原文为「可选用」，见 G5） |
| Lucide 接入 `com.composables:icons-lucide-cmp:2.2.1` / `-android:2.2.1`，POM `kotlin-stdlib 2.2.21` + `foundation 1.9.3`，MIT | Maven Central metadata（release=latest=2.2.1）+ POM | 证实 |
| 13 个 Lucide 图标名 | `gh api repos/lucide-icons/lucide/contents/icons/<name>.svg` | 13/13 存在 |
| Compose BOM `2026.02.01` → `ui/foundation/runtime 1.10.4`、`material3 1.4.0` | Google Maven BOM POM | 证实 |

### 1.4 仓库侧引用

`Helpers.kt:50-54,62-63,65-69`、根 `build.gradle.kts:11-13`、`buildSrc/build.gradle.kts:10-11`、`app/build.gradle.kts:101-117`、`DataStore.kt:79-82`、`CouiAppearance.kt:25`、`SagerNet.kt:45,55,58,63-79,90-92`（`AndroidManifest.xml` 注册）、`coui/MainActivity.kt:23-24,120-128,143,149,636`、`coui/Route.kt:3`、`coui/ProfileActions.kt:29` 全部命中；`CouiBlur.kt` 122 行 / 15 import、`CouiPage.kt` 总 374（非空 358）/ 29 import、`SettingRowWidgets.kt` 总 429（非空 418）/ 12 import 与文档各自口径一致（行数口径混用未标注，见 t11 F6）。

## 2. 决策一致性（通过）

### 2.1 用户三项决定

| 决定 | 落实位置 | 判定 |
| --- | --- | --- |
| 先出方案，评审后再实施 | 仅产出文档与变更目录，未改 `app/` 与构建文件；decision §0「方案稿，待评审」 | 通过 |
| 通用图标优先 Lucide，缺的用 `coui-icons` | `specs/ui-toolkit/spec.md` R6（图标策略 MUST + 3 场景）；design:60-63；decision §10.1；tasks 3.2/3.3（5 → `CouiIcons`，13 → Lucide） | 通过（5 个组件操作图标的取舍见 G5） |
| 允许 compileSdk 抬 37.1 | proposal:18；design:29；decision §3；tasks 1.1 | 通过 |

### 2.2 ①–④ 按 captain 默认口径落定（通过）

| 项 | 落定口径 | 落点 | 判定 |
| --- | --- | --- | --- |
| ① 工具链 | Kotlin 插件与 KSP 升 2.4.20；调整/移除覆盖传递版本的 Compose BOM，使 Compose 1.13.0 / material3 1.5.0 生效；与 compileSdk 37.1 同批 | proposal:10,18,65；design:31；tasks 1.3；decision §3/§13；ui-toolkit R2（:23,40-44）；repository-governance delta:7,21-25 | 通过 |
| ② 主题 | 引入 `coui-material3` + `MaterialTheme` 根；`SagerNet.onCreate()` 仅主进程调用一次 `Coui.initialize(defaultStyle = CouiMaterial3Style())`；提供 `LocalCouiDarkTheme`；保留 Monet | proposal:20,66；design:19,35,40；tasks 1.2,2.1,2.2,2.9；decision §6/§13；ui-toolkit R3（:48） | 通过 |
| ③ 导航 | 迁 AndroidX Navigation 3（`navigation3-ui 1.2.1` + `PredictiveBackNavDisplay` / `CouiBackPreset`），彻底移除 suqi8 `coui-nav` | proposal:24,67；design:82-87；tasks 8.5；decision §9/§13；ui-toolkit R8（:139,151-155） | 通过 |
| ④ 缺口组件 | COUI-Kit 基础组件 + Material 3 / AndroidX 重建，不保留任何 suqi8 artifact；行为差异须实施前回报确认 | proposal:21,68；design:77-80；tasks 5.1-5.3,6.1-6.2,7.1-7.4；decision §5/§13；ui-toolkit R7（:118-135） | 通过 |

五处表述一致，且均注明「captain 默认口径，用户可推翻」；7 份文档的待定类标记命中 0。

### 2.3 与换核变更不混批（通过）

proposal:52、design:94、decision §1.3/§11、tasks:5 均写明与 `openspec/changes/michongs-core-migration/` 严格分开、共享文件（`Helpers.kt`、`app/build.gradle.kts`、`README.md`）并行时串行；`git status` 显示两个变更目录各自独立。

### 2.4 覆盖度

- 组件：119 个符号的逐项映射在 audit §2（直映 6 / 改写 56 / 缺口 57，合计 119，与 decision §4.1 一致）；实施文档按类别与共享封装层覆盖，并以批次门禁（4.6 / 5.6 / 6.6 / 7.6 / 8.7 文本扫描 0 命中）与最终门禁（9.3 全仓 `io.github.suqi8` 0 命中）兜底。**18 个符号仍未在 tasks/design/decision/proposal 中点名**（见 G4）。
- 图标：18 个 `COUIIcons` 符号全覆盖——tasks 3.2 的 5 个（`Add`/`Delete`/`Info`/`Back`/`More` → `CouiIcons`）+ tasks 3.3 的 13 个（→ Lucide）= 18，与复算集合逐一对应；1 处 `R.drawable` 与 `AboutPage` 的 mipmap 位图保持不变（tasks 3.4）。

## 3. 治理合规（通过）

| 检查项 | 结果 | 证据 |
| --- | --- | --- |
| tasks.md 无本地编译步骤 | 通过 | 仅 tasks:7 的禁止性表述与 1.8 的 CI 任务名（`app:assembleOssRelease`） |
| 每个实现批次后紧跟 CI/真机验证 | 通过 | 9 个批次各有 CI 步骤（tasks:20,33,45,57,69,81,93,106,117）；真机验证批次 2–9 齐备（:34,46,58,70,82,94,107,118），批次 1 的真机与 `aar.yml` 标注不适用并给出原因（:21-22） |
| delta spec 每条 requirement 有 WHEN/THEN | 通过 | 程序化检查：ui-toolkit 9 条 / 25 场景、repository-governance 1 条 / 4 场景、settings-storage 1 条 / 2 场景，全部含 `- **WHEN**` / `- **THEN**` |
| 无 `app/` 与构建文件改动 | 通过 | `git status --porcelain` 仅未跟踪新增；`git diff --stat` 为空 |
| 规范同步与本地静态校验纳入批次 | 通过 | tasks 1.5/2.5/3.5/4.5/5.5/6.5/7.5/8.6/9.4（同步规范）、1.6/2.6/3.6/4.6/5.6/6.6/7.6/8.7/9.5（本地静态校验） |

## 4. git 改动范围（通过）

`git status --porcelain`（全部为未跟踪新增，已跟踪文件零修改）：`docs/design/coui-kit-decision.md`、`docs/design/coui-kit-evidence.md`、`docs/design/coui-kit-migration-audit.md`、`docs/design/coui-kit-verification-report.md`、`openspec/changes/coui-kit-migration/`；另有换核线产物（`docs/design/michongs-*.md`、`openspec/changes/michongs-core-migration/`、`tools/diagnostics/michongs_core_audit.py`）属另一变更，提交时须分开。

## 5. t11 预核 findings 的状态

| # | 级别 | 问题 | t17 状态 | 证据 |
| --- | --- | --- | --- | --- |
| F1 | 中 | 含 suqi8 引用的文件数写成 43（实测 40） | **未修** | proposal:5、:47 与 decision §0.3 仍为 43 → G1 |
| F2 | 中 | 批次数量 10 vs 9 | **部分修复** | design:113 与 decision §0.6/§11/§12 已统一为 9；proposal:26 仍写「10 个最小自洽批次」→ G2 |
| F3 | 中 | x86_64 验证构建无 CI 入口 | **未修（本变更内）** | tasks 8.9/9.7、design:56,99 仍直接依赖 `THRONE_VERIFY_ABI=x86_64`，本变更未新增 `verify_abi` 输入（该输入由换核变更 tasks 1.2 引入）→ G3 |
| F4 | 低 | 18 个符号未点名 | **未修** | 见 §2.4 → G4 |
| F5 | 低 | 583 使用点无法精确复算（复算 590） | 未修 | audit 附录 B 仍只注明「计数应视为上界」 |
| F6 | 低 | 行数口径混用 | 未修 | audit §1.4（总行数）与 §4（非空行） |
| F7 | 低 | evidence 两处行号不准（根 `build.gradle.kts:8-9`、`Helpers.kt:52-53`） | 未修 | evidence §3/§8 |
| F8 | 待确认 | 5 个组件操作图标走 `CouiIcons` | 未变 | tasks 3.2 → G5 |
| F9 | 提示 | t10 自检「无待定残留」与文档不符 | **已解决** | t16 定稿后 7 份文档待定类标记命中 0 |
| F10 | 低 | 条件性 i18n 门禁「退出码 0」基线不可达 | 未修 | proposal:41 → G6 |
| F11 | 提示 | t9 取证用 clone+curl 代替 gh api | 记录 | 证据附 commit/tag，本次复核一致 |

## 6. 遗留项与修复建议

### G1（中）含 suqi8 引用的文件数仍写成 43

- 证据：proposal:5「`coui` 包 43/47 个 `.kt`」、proposal:47「下 43 个含 suqi8 引用的 `.kt`」、decision §0.3「分布在 `coui` 包 43/47 个 `.kt`」；实测 40 个文件含 `io.github.suqi8` import，audit §1.4 表也只有 40 行。
- 修复：三处改为 40/47 与 40。

### G2（低）proposal 仍写「10 个最小自洽批次」

- 证据：proposal:26 列出 10 个阶段（把「基础控件」与「表单控件」拆开），而 `tasks.md` 为批次 1–9、decision §0.6 为 9 个批次（批次 4「基础控件与文本」、批次 5「列表/设置行与表单控件」）。
- 修复：proposal:26 改为 9 个批次并与 tasks 的批次名对齐。

### G3（中）x86_64 验证构建依赖另一变更引入的 CI 输入，未声明依赖

- 证据：tasks 8.9「另以 `THRONE_VERIFY_ABI=x86_64` 跑一次验证构建」、tasks 9.7、design:56,99；本变更的 tasks 1.2/1.4 未新增 `verify_abi` 输入，`preview.yml` 与 `android-build` 现状也没有该变量（0 命中）。该输入由换核变更 `michongs-core-migration` 的 tasks 1.2 引入。
- 风险：若本变更先于换核变更实施（或换核变更的 1.2 未落地），批次 8/9 的 x86_64 验证无法从 CI 触发，而本地又禁止 `./gradlew`。
- 修复：在 tasks 0. 约定或 1.2 增加一句「x86_64 验证构建依赖 `preview.yml` 的 `verify_abi` 输入（由 michongs-core-migration 的批次 1 引入）；若本变更先实施，须在本变更批次 1 同步加入该输入」。

### G4（低）18 个 suqi8 符号仍未在实施文档中点名

- 证据：`basic.COUIScrollBehavior`、`basic.FloatingNavigationBarItem`、`basic.ScrollBehavior`、`basic.TopAppBarDefaults`、`basic.TopAppBarSearchBar`、`basic.TopAppBarSearchState`、`basic.rememberTopAppBarSearchState`、`basic.topAppBarSearchContent`、`basic.topAppBarSearchResults`、`blur.Backdrop`、`blur.LayerBackdrop`、`blur.MaterialBlendMode`、`blur.couiViewBlur`、`blur.isRuntimeShaderSupported`、`blur.rememberLayerBackdrop`、`effect.MaterialBlurBlendMode`、`utils.overScrollVertical`、`utils.rememberCOUIFlingBehavior`（audit §2 有映射；部分以变体名出现，如 tasks 8.2 的 `FloatingNavigationBar(Item)`）。
- 修复：在 tasks 7.1 / 8.1 / 8.3 补一句「本批其余符号以 audit §2 与附录 B 为准」，或直接列出这 18 个符号。

### G5（待用户确认）5 个组件操作图标走 `CouiIcons`

- 证据：tasks 3.2 把 `Add`/`Delete`/`Info`/`Back`/`More` 映射到 `CouiIcons`；上游 `icons.md` 原文是「组件操作图标**可选用** `CouiIcons.Filled.Add`…其他通用图标建议优先考虑 Lucide Icons」，且这 5 个在 Lucide 均有常见对应（`plus`、`info`、`arrow-left`、`ellipsis`；`Delete` 的对应名需实现时核对）。
- 建议：请用户确认这 5 个是否按「组件操作图标」保留 `CouiIcons`；若坚持「Lucide 优先」，则改为 Lucide，只把 Lucide 确实没有的（底栏状态、ColorOS 特有图形）留给 `coui-icons`。

### G6（低）条件性 i18n 门禁「退出码为 0」在基线不可达

- 证据：proposal:41「…并保持语言目录与基准对齐、`uv run tools/diagnostics/i18n_coverage.py` 退出码为 0」；当前基线该脚本 exit 1（`values-zh-rCN` 缺 21 个 string-array，见换核线 t5 报告）。
- 修复：改为「不新增缺失且与基准对齐」，或把补齐 zh-rCN 数组列为前置。

### G7（低）design.md 仍有一个 ①–④ 之外的开放项且无对应任务步骤

- 证据：design.md:64「视觉等价性需设计确认【需设计确认】」；tasks 3.9 只做真机显示验证，没有「设计确认」步骤。
- 修复：在 tasks 批次 3 增加一个「图标视觉等价性经设计确认」的子步骤，或在 design 中改为由批次 3 真机截图对比闭环。

### G8（低）tasks.md 7 处编号后缺空格

- 证据：tasks:62,63,64,74,75,86,87 形如 `- [ ] 5.1`coui/SettingRowWidgets.kt`…`（t16 去掉「（待 ④）」后遗留）。
- 修复：补回空格。

### G9（提示）行数口径与使用点口径未收敛

- audit §1.4 用总行数（`CouiPage.kt` 374、`SettingRowWidgets.kt` 429），§4 与 decision §4.2 用非空行数（358、418）；583 使用点按附录 B 口径复算为 590。均不影响结论，建议在 audit 中标注口径。

## 7. 通过项清单（摘要）

- ①–④ 在 proposal / design / tasks / delta / 决策稿五处一致落定；7 份文档待定类标记 0。
- 用户三项决定落实；与换核变更不混批；18 个图标符号全覆盖；119 个符号在 audit §2 有逐项映射并由批次门禁与最终门禁兜底。
- 审计报告 932 个 file:line 全部可定位；计数（338 / 119 / 47 / 18 / 32 / 1 / 0 / 0）独立复算一致（除 G1 的 43/40）。
- 上游取证 10 组断言全部复核成立（坐标与版本、POM、基线、API 门槛、图标策略原文、Lucide 坐标与 13 个图标名、Compose BOM 解析、tag/HEAD）。
- 治理合规：tasks 无本地编译步骤、9 个批次各有 CI/真机验证（不适用项注明原因）、11 条 delta requirement 均有 WHEN/THEN、无 `app/` 与构建文件改动、git 范围干净。

## 附录：复核命令

```powershell
# git 范围（仓库根）
git status --porcelain; git diff --stat

# Maven Central / Google Maven
(Invoke-WebRequest -UseBasicParsing 'https://repo1.maven.org/maven2/io/github/itoseo/coui/maven-metadata.xml').Content
(Invoke-WebRequest -UseBasicParsing 'https://repo1.maven.org/maven2/com/composables/icons-lucide-cmp/maven-metadata.xml').Content
# https://repo1.maven.org/maven2/io/github/itoseo/{coui,coui-icons,coui-material3}/17.0.1/*.pom
# https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2026.02.01/compose-bom-2026.02.01.pom

# GitHub
gh api repos/ItosEO/COUI-Kit/commits/v17.0.1 --jq '.sha'
gh api repos/ItosEO/COUI-Kit/commits/main --jq '.sha'
gh api repos/ItosEO/COUI-Kit/contents/docs/guide/compatibility.md --jq '.content'
gh api repos/ItosEO/COUI-Kit/contents/docs/components/icons.md --jq '.content'
gh api repos/lucide-icons/lucide/contents/icons/<name>.svg --jq '.name'
```

## 集成注记（t28，2026-12-15）

本报告为 t17 轮结论；其后轮次：t22 评审判定 needs_revision（T22-F1–F5）→ t26 修复 → t27 复评 pass。§6 的 G1–G9 均已在后续轮次处理，当前状态：proposal/decision 的 40/47 与 40、proposal:26 的 9 个批次、tasks 0. 约定的 `verify_abi` 依赖声明、tasks 7.1/8.1/8.3 的「本批其余符号以 audit §2 与附录 B 为准」、图标全部走 Lucide（tasks 3.2/3.3）、proposal:41 的 i18n 门禁改为「不新增缺失」、design:64 与 tasks 3.10 的设计确认闭环、tasks 编号空格、audit 的行数口径标注。t27 另提一条非阻塞更正（`database` 包 21 个 `.kt`、8 个含 `@Entity`/`@Dao`/`@Database`、11 个 `import androidx.room`），已由 t28 落入 `docs/design/coui-kit-decision.md` §12 与 `openspec/changes/coui-kit-migration/design.md`。交付状态与 CI/真机验证清单见 `docs/design/coui-kit-decision.md` §15。
