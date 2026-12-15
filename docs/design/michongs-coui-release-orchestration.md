# 发布编排：换核 + COUI-Kit 同一发布

- 状态：**编排稿，待评审**（依据 t29 / t30 定稿后的两边 `tasks.md`；用户已确认换核与 COUI-Kit 同一次发布）
- 涉及变更：`openspec/changes/michongs-core-migration/`（下称 **M**，5 个批次）、`openspec/changes/coui-kit-migration/`（下称 **C**，9 个批次）
- 治理约束：**本地不执行任何 Go / Gradle 编译**；本地只做静态校验（文本扫描、`git diff --stat`、`uv run tools/diagnostics/…`），构建与运行时结论一律由 GitHub Actions 与真机给出。
- **2026-12-15 实施共识（覆盖上一条）**：允许本地 Go + Gradle 全套验证（Go 1.27.5 装在 `E:\hu\toolchain`）；M1 构建链修复 amend 进 M1，M2 / M3 / M4 分 3 个 commit 后一起 push，再统一触发 CI（`aar.yml` + `preview.yml` 默认 + `verify_abi=x86_64`）；备份范围以 Android 实际为准，不扩展 OTP/icons（全量 = profiles + routes + settings + ipLists）；只保留 MiChongs 内核有的功能、不引入 xray 与新功能；COUI 不引入其他 UI 库（ItosEO/COUI-Kit + Lucide）。
- 标记约定：【实测】= 直读两边 tasks / 仓库文件；【CI 验证】= 本地不可验证，须由 workflow 给出结论。

## 1. 原则

1. **同一发布、两个变更**：M 与 C 在同一次发布中合并，但**批次不合并**——每个编号批次仍是最小自洽单元，各自提交、各自触发 CI/真机、各自回传证据。
2. **独立审查与回退**：两变更的 OpenSpec delta 分别归档；回退按各自批次依赖逆序进行（先下游后上游），不得单独回退仍被下游依赖的批次。跨变更回退时，先回退依赖对方产物的批次（例如 C 的 x86_64 验证依赖 M 批次 1 的 `verify_abi`）。
3. **共享文件串行**：见 §3。冲突时以先落地的一方为准，后落地方 rebase 后重做该步骤并重新触发该批 CI。
4. **不提供回退包**：本次发布不保留旧核行为副本，也不提供可安装的旧版本包；升级首次启动自动导出全量备份（见 §5）。

## 2. 合并批次顺序

### 2.1 批次清单【实测】

| 变更 | 批次 | 内容 | 关键产物 |
| --- | --- | --- | --- |
| M | 1 | core-shim 骨架与核心构建链改造（CI 执行） | `core-shim/**`、`throne-core/action.yml`、`nb4a.properties`、`preview.yml` + `android-build` 的 `verify_abi` 输入 |
| M | 2 | App 侧 xray 整族删除 + connect-only 移除 + 存量处置（先自动备份再删除） | xray 代码/资源/设置键清零、一次性迁移与自动全量备份 |
| M | 3 | F 组 + B 协议 + C AutoSelector + E 测速下线并移除入口 | 扫描/WARP/域名解析/OpenVPN/OpenConnect/Mieru/TrustTunnel/Dnstt/MasterDns/AutoSelector/测速下线 |
| M | 4 | 发布面与 ABI（仅 arm64-v8a） | `release_assets.py` ABIS、README/CHANGELOG、升级说明 |
| M | 5 | 整体回归、规范同步与发布验证 | 真机回归矩阵、delta 合入主规范（删除 `auto-selector`）、`release.yml` 发布验证 |
| C | 1 | 工具链与依赖基线 | `compileSdk 37.1`、Kotlin 2.4.20 / KSP 可用最新版 / Compose 对齐、itoseo + Lucide 依赖 |
| C | 2 | 主题初始化与外观（M3 根主题，保留 Monet） | `Coui.initialize(CouiMaterial3Style())`、`MaterialTheme` 根、`LocalCouiDarkTheme` |
| C | 3 | 图标体系 | 18 个符号全部走 Lucide；设计确认闭环 |
| C | 4 | 基础控件与文本 | Text/Icon/Button/TextField/ProgressBar；新增 `coui/kit/ApiGate.kt` |
| C | 5 | 列表容器、设置行与表单控件 | `SettingRowWidgets` 重建、Group/Divider、expandableGroup |
| C | 6 | 对话框与浮层 | Dialog 系列、首启知情同意、窗口源材质 |
| C | 7 | 其余缺口组件 | Snackbar/PullToRefresh/滚动条/标签/跑马灯/提示条/空态等宿主替代 |
| C | 8 | 页面骨架、背景源与导航 | Scaffold/TopAppBar/底栏/Fab、显式 backdrop、AndroidX Navigation 3 |
| C | 9 | 清理 suqi8、移除过渡桥接、规范同步、全量回归与发布 | suqi8 六件套移除、双主题嵌套移除、delta 合入主规范 |

### 2.2 依赖关系

- M 内部：1 → 2 → 3 → 4 → 5（M1 的 `preview.yml` 验证不适用，须等 M2、M3 完成；M4 的 `release.yml` 不适用，发布节点在 M5）。
- C 内部：1 → 2；2 → 3、4、5、6、7、8；3 → 4；5 → 6；7 → 8；8 → 9。
- 跨变更：
  - **C1 排在 M3 之后**：M3.4 删除 `coui/VpnAuthPage.kt`、M3.5 移除 `coui/ProtocolBindings.kt` 的注册分支【实测】；先完成 M3 再进 C1，可让 C 的工具链验证只面对最终页面集合，避免同一编译面同时承受两套改动。
  - **C8 / C9 的 x86_64 验证依赖 M1**：`verify_abi` 输入由 M1 引入（`preview.yml` + `.github/actions/android-build/action.yml`），C 只消费、不重复引入。
  - **C9 的 suqi8 移除依赖 M2 / M3**：M 侧删除的 coui 页面按现状删除，C 不再迁移它们；C9 的全仓 `io.github.suqi8` 归零扫描须在 M 侧删除完成后才有意义。
  - **M5 与 C9 的发布验证互为前置**：两者都要求「本变更全部批次通过」，因此发布验证放在两条链都收敛之后（§2.3 第 14 步）。

### 2.3 执行顺序（推荐串行链）

| 序 | 批次 | 说明 |
| --- | --- | --- |
| 1 | M1 | 核心构建链 + `verify_abi` 输入落地；`aar.yml` / `build-aar` 验证 |
| 2 | M2 | xray 删除 + 存量处置（自动备份先行）；`preview` 默认与 x86_64 两次 |
| 3 | M3 | F/B/C/E 下线；coui 页面删除完成 |
| 4 | C1 | 工具链与依赖基线（此时页面集合已稳定）；**KSP 停止条件**：若 CI 实证 KSP 与 Kotlin 2.4.20 不兼容且使用点不可移除，停在 C1 回报 captain，不得推进（C tasks 1.3） |
| 5 | C2 | 主题初始化与外观 |
| 6 | C3 | 图标体系（含设计确认，未确认不得进入 C4） |
| 7 | C4 | 基础控件与文本 + `ApiGate.kt` |
| 8 | C5 | 列表容器、设置行与表单控件 |
| 9 | C6 | 对话框与浮层 |
| 10 | C7 | 其余缺口组件 |
| 11 | C8 | 页面骨架、背景源与导航（x86_64 验证用 M1 的 `verify_abi`） |
| 12 | M4 | 发布面与 ABI（仅 arm64-v8a）、README/CHANGELOG/升级说明 |
| 13 | C9 | 清理 suqi8、移除过渡桥接、规范同步、全量回归 |
| 14 | M5 | 整体回归 + 规范同步 + `release.yml` / `release` 发布验证（两条链均收敛后执行） |

说明：

- 该顺序把 M 的核心与功能下线放在前面，使 C 的 UI 迁移始终面对最终的功能集合；M4 只改发布面与文档，放在 C8 之后、C9 之前不影响 C 的构建。
- 若实施中需要并行，唯一可并行的区间是 **C2–C7 与 M4**（无共享文件冲突且互不依赖）；其余步骤保持串行。并行时仍不得把两变更的改动混入同一提交。
- 任一批次的 CI/真机未通过时，停在该批次修复，不得推进下一批次；跨变更依赖未满足时（如 `verify_abi` 未落地），依赖它的验证项不得勾选。

## 3. 共享文件冲突处理

| 文件 | M 侧改动 | C 侧改动 | 串行与冲突处理 |
| --- | --- | --- | --- |
| `buildSrc/src/main/kotlin/Helpers.kt` | ABI splits（`arm64-v8a` + `THRONE_VERIFY_ABI=x86_64` 条件）与 APK 命名复核（M4.3） | `compileSdk 37 → 37.1`（C1.1），按 CI 结果核对 `buildToolsVersion` | 不同区域但同文件：按 §2.3 顺序串行提交；冲突时**保留双方改动**（compileSdk 抬升 + ABI/命名条件），rebase 后重跑该批 CI |
| `app/build.gradle.kts` | M 的 tasks 未列出对本文件的具体改动，但其「发布编排」段落把本文件列为共享文件【实测】；实施中若 M 需改依赖/插件声明，须落在 M 自己的批次里 | 引入 itoseo/Lucide（C1.2）、Kotlin/KSP/BOM（C1.3）、移除 suqi8 六件套（C9.1） | suqi8 移除与 itoseo 引入分别落在各自批次，**不得互相覆盖**；冲突以先落地方为准，后落地方 rebase 后重做该步骤并重新触发 CI |
| `.github/workflows/preview.yml`、`.github/actions/android-build/action.yml` | 新增 `verify_abi` 输入与透传（M1.2） | 只消费该输入（C8.9 / C9.7），不改这两个文件 | C 侧如需调整构建任务名或输入，先与 M 协调再改；构建任务名为 `app:assembleOssRelease`（`preview.yml:50`），同一发布内不因产品风味维度变化 |
| `app/src/main/res/values*/strings.xml`（及对应语言目录） | 删除 xray 条目与数组（M2.5） | 默认不改字符串资源；若确需调整文案，另加 i18n delta | C 侧文案调整须在 M 的资源删除**之后**串行进行；保持语言目录与基准对齐、不新增缺失（`uv run tools/diagnostics/i18n_coverage.py` 相对基线不得新增缺失项） |
| `README.md`、`CHANGELOG.md` | 三 ABI 说明改为「发布 arm64-v8a；x86_64 仅验证构建」、换核与下线记录（M4.2 / M4.4） | 组件库替换说明（C9 归档时同步） | 两变更的 CHANGELOG 条目合并为**一次发布说明**；升级说明同时声明「本版本不提供回退包；升级会自动导出备份」 |

通用规则：共享文件的每次改动都必须落在其所属变更的批次提交里；`git show --stat` 复核改动范围；出现冲突时不手工合并两侧语义，而是 rebase 后重做该步骤并重跑该批 CI。

## 4. 合并验证矩阵

### 4.1 CI（每批后触发）

| 批次 | workflow / job | 预期 | 需回传证据 |
| --- | --- | --- | --- |
| M1 | `aar.yml` / `build-aar` | shim AAR 与 `sing-box.json` 产出；`io/throneproj/mobile/Mobile.class` 与 `go/Seq.class` 断言通过；`jni/arm64-v8a/libthrone.so` 存在 | workflow 链接、`unzip -l` 清单、schema 校验输出、`THRONE_CORE_SHA` / `THRONE_SHIM_SHA` |
| M1 | `preview.yml` / `preview` | **不适用**：App 仍引用已删除符号，须等 M2、M3 | — |
| M2 | `preview.yml` / `preview` ×2（默认 arm64；`verify_abi=x86_64`） | 两次均构建与 lint 通过；验证构建的 AAR 同时含 arm64 与 x86_64 `libthrone.so`，APK 产出 x86_64 split 且不进 Release | 两个 workflow 链接、APK 列表、`apksigner`/`zipalign` |
| M3 | `preview.yml` / `preview` | 构建通过 | workflow 链接与日志、APK 列表 |
| M4 | `preview.yml` / `preview` | 产物仅含 `arm64-v8a` APK + `SHA256SUMS`；`release.yml` 本批**不适用**（发布节点在 M5） | artifact 文件列表 |
| M5 | `release.yml` / `release` | 仅产出 `arm64-v8a` APK + `SHA256SUMS` + `throne-update.json` | Release 页面与校验和 |
| C1 | `preview.yml` / `preview`（`app:assembleOssRelease`，`.debug` 包名） | 依赖解析成功、APK 产出；若因 Kotlin/Compose/KSP 失败只修本批 | workflow 链接与日志、`coui` / `coui-icons` / `icons-lucide-cmp` 及传递依赖解析版本、APK 列表、`apksigner`/`zipalign` |
| C1 | `aar.yml` / `build-aar` | **不适用**：核心未改动（`preview` / `release` 内部仍调用 `throne-core` 取 AAR） | — |
| C2–C7 | `preview.yml` / `preview` | 各批构建通过 | workflow 链接与日志、APK 列表 |
| C8 | `preview.yml` / `preview` ×2（默认 arm64；`verify_abi=x86_64` 输入） | 构建通过；x86_64 验证包产出且不进 Release | 两个 workflow 链接、两次 APK 列表、`apksigner`/`zipalign` |
| C9 | `preview.yml` / `preview`（含 x86_64）+ `release.yml` / `release`（`publish=false`，仅 artifact） | 构建通过；suqi8 归零后仍可构建 | workflow 链接与日志、APK 列表、`SHA256SUMS`、`apksigner`/`zipalign` |

**x86_64 说明**：`verify_abi` 输入由 **M1** 引入（`preview.yml` + `.github/actions/android-build/action.yml`）；M2、C8、C9 的 x86_64 验证构建都消费该输入。该输入未落地前，依赖它的验证项不得勾选。x86_64 包仅用于验证，不进 Release。

### 4.2 真机场景（每批后执行）

| 批次 | 设备 | 场景 | 需回传证据 |
| --- | --- | --- | --- |
| M1 | — | **不适用**（只改构建链） | — |
| M2 | arm64 真机 | 主链路（起停/暂停/唤醒/网络切换/分应用/VPN 授权）；URL 测试全组/单节点/当前连接（含 error/inconclusive、取消、自定义 URL/timeout，不再产生新的 connect-only，存量 -2 行仍正常渲染）；IP 测试、服务检查、路由测试；**升级后首次启动自动全量备份**（WebDAV 直传 / SAF 一次选择）、备份成功后才提示并删除、导出失败或取消时不删除 | 截图、logcat、测试结果、备份文件、提示截图、迁移日志 |
| M3 | arm64 真机 | 已下线功能入口不可见且无残留崩溃（新增配置菜单、测试面板、设置页、路由页） | 菜单与测试面板截图 |
| M4 | — | 发布面改动，随 M5 回归覆盖 | — |
| M5 | arm64 真机 | 完整回归矩阵（`michongs-core-decision.md` §9）：主链路、测试面、per-tag 流量与诊断、升级前自动全量备份（WebDAV / SAF / 失败或取消不删除 / 二次确认跳过）、存量清理、数据无损 | 逐项截图与日志 |
| C1 | — | **不适用**（只改工具链与依赖声明） | — |
| C2 | API 33 与 API 34+ 各一 | 冷启动初始化无崩溃、`:bg` 正常；深/浅/跟随系统/跟随省电即时生效；Monet 动态色；材质模糊开关；备份恢复后主题保持；旋转与进程重建后主题不丢 | 截图、logcat、变更前后设置值 |
| C3 | API 33 与 API 34+ | 各页面图标显示、`arrow-left` 的 RTL 镜像、深浅色与动态色 tint；与迁移前同页截图对比；**视觉等价性经设计确认**（未确认不得进入 C4） | 截图、设计确认记录与对比截图 |
| C4 | API 33 与 API 34+ | 协议编辑器、JSON 编辑器、日志页、诊断页的文本/输入/进度场景 | 截图与 logcat |
| C5 | API 33 与 API 34+ | 12 个设置子页读/写路径、开关即时生效、重启后保持、备份恢复后设置一致 | 截图、设置值对比 |
| C6 | API 33 与 API 34+ | 菜单列表对话框、输入对话框、确认/取消、首启知情同意、API 33 无材质降级 | 截图与 logcat |
| C7 | API 33 与 API 34+ | 逐组件：Snackbar、PullToRefresh、滚动条、标签、跑马灯、提示条、列表详情、搜索历史、空态/完成态、滑动操作、展开分组、圆形图标按钮 | 截图与 logcat |
| C8 | API 33、API 34+、x86_64 模拟器 | 主链路页面导航、返回手势与预测返回、顶栏/底栏材质、弹窗材质、API 33 降级入口 | 截图、录屏、logcat |
| C9 | API 33、API 34+、x86_64 模拟器 | 全量回归：主链路、全部 coui 页面、设置写路径、订阅更新/导入/备份/恢复/自动清除 Unavailable、深浅色/动态色/模糊、图标、返回手势 | 截图、logcat、回归清单 |

### 4.3 本地静态校验（不编译）

- M：`uv run tools/diagnostics/py_syntax_check.py tools/diagnostics/michongs_core_audit.py`；`uv run tools/diagnostics/michongs_core_audit.py --json-out <path>` 按白名单门禁机械判定；`uv run tools/diagnostics/i18n_coverage.py`（不新增缺失，不以退出码 0 为门禁）。
- C：文本扫描（suqi8 符号归零、`Coui.initialize` 仅一处且在主进程分支、外观键名未变、`androidx.compose.material.icons` 0 命中）、`git diff --stat`；如新增 Python 脚本，放 `tools/diagnostics/` 并经 `uv run tools/diagnostics/py_syntax_check.py` 校验。
- 两变更都**不得**在本地执行 Gradle / Go 编译；没有实际 CI/真机结果时不得勾选对应验证项。

## 5. 发布说明要点

1. **不提供回退包**：本次发布不保留旧核行为副本，也不提供可安装的旧版本包；换核与功能下线不可通过安装旧包回退。
2. **升级首次启动自动导出全量备份**：扫描到不再支持的配置后，先自动导出全量 `.thrbackup`（profiles + routes + settings + OTP + icons）；**已配置 WebDAV 时优先直接上传**，否则弹**一次** SAF 选择器让用户选位置。导出失败或用户取消 → **不删除**，提示并允许重试；只有用户二次确认「跳过备份并删除」才继续。备份成功（或二次确认跳过）后提示一次 → 用户确认 → 删除配置 → 清理 xray 设置键 → 写日志与一次性标记。
   - 已知能力缺口：`database/backup/BackupExport.kt` 的 `Selection` 目前只有 `profiles/routes/settings/ipLists`，`write()` 只写 DATABASE 条目且 `otp_profiles` 为空、无 icons 条目；导出 OTP 与 icons 需扩展 `BackupExport`，若扩展不可行则记为已知限制并至少导出 profiles + routes + settings + ipLists。
3. **删除 xray 配置不可逆**：被删除的配置无法在应用内恢复；备份恢复与订阅/链接导入遇同类条目仍直接丢弃。发布说明须明确这一点，并列出被移除的功能（xrayvless / custom-Xray / OpenVPN / OpenConnect / Mieru / TrustTunnel / Dnstt / MasterDns / AutoSelector / scan / WARP / 域名解析 / 测速）与 connect-only 变化。
4. **UI 组件库替换**：suqi8 COUI → ItosEO/COUI-Kit 17.0.1，图标改用 Lucide；外观设置键、路由语义与备份格式不变，Monet 动态色保留。
5. **发布产物**：仅 `arm64-v8a` APK + `SHA256SUMS` + `throne-update.json`；x86_64 仅验证构建，不进 Release。
6. **CHANGELOG 合并**：M 与 C 的 CHANGELOG 条目合并为一次发布说明，同时声明「本版本不提供回退包；升级会自动导出备份」。

## 6. 证据索引

- M：`openspec/changes/michongs-core-migration/{proposal,design,tasks}.md`（t29 定稿：撤掉 flavor 回退、升级前自动备份、5 个批次）；`docs/design/michongs-core-decision.md` §9 验证矩阵。
- C：`openspec/changes/coui-kit-migration/{proposal,design,tasks}.md`（t30 定稿：同一发布、去掉 flavor 依赖表述、9 个批次）；`docs/design/coui-kit-decision.md` §11/§15。
- 仓库：`.github/workflows/preview.yml:50`（`tasks: app:assembleOssRelease`）、`.github/workflows/release.yml`、`.github/workflows/aar.yml`、`buildSrc/src/main/kotlin/Helpers.kt`、`app/build.gradle.kts`。
- 核验：`docs/design/michongs-coui-release-verification-report.md`（t32 通过）；前序 `docs/design/michongs-verification-report.md`（t5）、`docs/design/coui-kit-verification-report.md`（t17）。
- 本稿未做：任何 Go / Android 编译、任何 `app/` 或构建文件修改、任何 CI 触发。

（完）