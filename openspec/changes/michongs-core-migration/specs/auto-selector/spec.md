# Spec Delta

## REMOVED Requirements

### Requirement: Automatic node selection
**Reason**: 目标内核 `MiChongs/sing-box` 没有 AutoSelector 组类型；该能力实现在 `throneproj/sing-box` 的 `protocol/group/autoselector.go`(48,374 B) + `autoselector_health.go`(9,802 B)，移植需跨 sing-box 版本谱系。用户决定下线自动选优，且不引入 fork 的 smart 组（避免新增功能）。
**Migration**: 删除 App 侧 `autoselector` 类型、设置页、状态展示与数据；存量 `type == "autoselector"` 配置随首次启动迁移一并删除；导入与恢复直接丢弃。归档时删除 `openspec/specs/auto-selector/` 主规范。

### Requirement: Candidate scope
**Reason**: 同上，自动选优整体下线。
**Migration**: 同上。

### Requirement: Manual pinning
**Reason**: 同上，自动选优整体下线；配置页中仅服务于自动选优的 pin 控件一并移除。
**Migration**: 同上。

### Requirement: Selector state visibility
**Reason**: 同上，自动选优状态页与通知中的选优信息一并移除。
**Migration**: 同上。
