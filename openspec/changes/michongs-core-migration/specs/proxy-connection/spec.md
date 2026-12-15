# Spec Delta

## ADDED Requirements

### Requirement: 核心接驳面保持 io.throneproj.mobile

应用与核心之间 MUST 继续通过 `io.throneproj.mobile.*` JNI 面通信；换核 MUST NOT 要求修改 Kotlin 调用面的包名或方法签名，除非该符号在本变更中被明确删除。被删除的符号 MUST 包括：`xrayVersion`、`checkXrayConfig`、`scanProbe`/`scanURLTest`/`scanCheckNetwork`/`queryScan`/`stopScan`、`warpRegister`、`genQuicSignature`、`resolveDomains`、`setScreenOff`、`startSpeedTest`、`querySpeedTest`，以及 VPN 认证相关的实例方法与类型。`StartOptions` MUST 只保留 `CoreConfig`；`TestRequest` MUST NOT 携带 xray 字段与 VPN 端点标签。

#### Scenario: 换核后调用面不变
- **WHEN** 应用在换核后的 AAR 上启动并建立连接
- **THEN** `io.throneproj.mobile.Mobile`、`Instance` 与各 handler 类型的包名与方法签名与换核前一致（已删除符号除外）
- **AND** 未删除符号的调用点无需改动

#### Scenario: 已删除符号不再被调用
- **WHEN** 静态审计运行 `tools/diagnostics/michongs_core_audit.py`
- **THEN** `app/src` 中不再出现已删除的 xray / scan / warp / resolveDomains / setScreenOff / 测速 / VPN 认证符号调用
