# Spec Delta

## MODIFIED Requirements

### Requirement: 基准资源作为翻译唯一来源
基准资源 `app/src/main/res/values/strings.xml` 与 `app/src/main/res/values/arrays.xml` MUST 作为全部翻译的唯一来源；标记 `translatable="false"` 的条目（数量以 `uv run tools/diagnostics/i18n_coverage.py` 的实际统计为准；本变更会再次改变该数字）MUST NOT 出现在任何语言目录中。判定 MUST 按条目类型分别对照：语言目录 `strings.xml` 中的 `<string>`/`<plurals>` 仅与基准 `strings.xml` 的同类型条目比对，语言目录 `arrays.xml` 中的 `<string-array>` 仅与基准 `arrays.xml` 的同类型条目比对（基准中存在 `<string>` 与 `<string-array>` 同名但可翻译性不同的条目，如 `log_level`）。本变更 MUST 同步从基准与全部现有语言目录删除 xray 相关条目，MUST NOT 修改其他基准条目的文案内容，也 MUST NOT 新增或删除任何现有语言目录（`values-*`）。本变更 MUST NOT 新增任何语言目录缺失条目，且本变更删除的条目 MUST 从基准与语言目录同时消失。变更前已存在的缺失（基线 `values-zh-rCN` 缺 21 个 `<string-array>`，本变更删除其中 10 个后剩余 11 个与本变更无关）MUST 记为既有债务并由独立变更处理，不得计为本变更的门禁失败。

#### Scenario: 基准与语言集合保持稳定
- **WHEN** 本变更完成后比对基准与各语言目录的条目集合
- **THEN** 除被删除的 xray 条目外，基准文案未被改动，且 `values-*` 语言目录集合与变更前一致

#### Scenario: 不可翻译条目不泄漏到语言目录
- **WHEN** 检查任一 `values-*/strings.xml` 或 `values-*/arrays.xml` 中的条目，按其类型与基准同类型条目比对
- **THEN** 语言目录不包含基准中标记 `translatable="false"` 的名字

#### Scenario: xray 条目在基准与语言目录同步删除
- **WHEN** 变更完成后检查基准与每个语言目录
- **THEN** 两侧都不再存在 xray 相关的 `<string>`、`<plurals>` 与 `<string-array>` 条目
- **AND** `uv run tools/diagnostics/i18n_coverage.py` 的输出满足：缺失数由基线 21 降为 11、缺失名单与本次删除的 10 项无交集、无新增缺失，且 `extra`、`placeholder`、`plural_qty`、`other` 均为 0（不以退出码 0 为门禁）
