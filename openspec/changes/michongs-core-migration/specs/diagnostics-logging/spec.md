# Spec Delta

## ADDED Requirements

### Requirement: 诊断采集由 core-shim 提供且格式不变

诊断采集（`captureDiagnostics` / `stopDiagnostics`）MUST 由换核后的 `core-shim` 提供，且 MUST 保持换核前的 `DiagnosticsRequest` 字段与诊断包格式，使应用内采集与分享链路无需改动。shim MUST NOT 引入 fork 的 pprof、eBPF 诊断或 OOM 报告等新能力。

#### Scenario: 采集诊断包
- **WHEN** 用户在应用内发起诊断采集并分享
- **THEN** 采集成功且诊断包格式与换核前一致
- **AND** 采集内容不含 fork 特有的 pprof/eBPF/OOM 数据

#### Scenario: 停止采集
- **WHEN** 用户在采集窗口内停止采集
- **THEN** 采集被停止且应用回到非采集中状态
