# Spec Delta

## MODIFIED Requirements

### Requirement: Import and share
The app SHALL import profiles from share links and raw configs (URL schemes, clipboard, QR scan, file), and SHALL export a profile as a share link or config text. The app MUST silently discard any imported or subscription-provided entry whose type is no longer supported by the core — `xrayvless`, `custom` with an Xray outbound / Xray full-config sub-type, `mieru`, `trusttunnel`, `dnstt`, `masterdns`, `openvpn`, `openconnect`, `autoselector`; the remaining entries MUST still be imported.

#### Scenario: Import a share link
- **WHEN** the user imports a supported share link
- **THEN** a profile is created with the decoded parameters and placed in the chosen group

#### Scenario: 导入含已下线类型
- **WHEN** 用户导入的订阅或链接中包含已下线类型
- **THEN** 这些条目被直接丢弃，不生成配置也不留不可用占位
- **AND** 同一批中的其他条目正常导入

## ADDED Requirements

### Requirement: 升级后清理不再支持的内核配置

升级到本变更后的版本时，应用 MUST 在首次启动扫描数据库中内核不再支持的配置（`xrayvless`；`custom` 且子类型为 Xray outbound / Xray full config；`mieru`；`trusttunnel`；`dnstt`；`masterdns`；`openvpn`；`openconnect`；`autoselector`）；若存在，应用 MUST 在删除任何配置之前先自动导出全量 `.thrbackup`（profiles、routes、settings、OTP secrets、icons）；已配置 WebDAV 时 MUST 优先直接上传，否则 MUST 弹出一次 SAF 选择器让用户选择保存位置。导出失败或用户取消时，应用 MUST NOT 删除任何配置，并 MUST 允许重试；只有用户在二次确认中明确选择「跳过备份并删除」时才可继续。备份成功（或二次确认跳过）后，应用 MUST 提示用户一次，并在用户确认后删除这些配置、清理相关的 xray 设置键并写入日志。该清理 MUST 只执行一次，且 MUST NOT 删除其他任何配置。

#### Scenario: 首次启动存在存量不支持配置
- **WHEN** 升级后首次启动且数据库中存在上述任一类型的配置
- **THEN** 应用先自动导出全量备份（WebDAV 已配置则直接上传，否则弹一次 SAF 选择器），备份成功后提示一次并列出将被删除的配置
- **AND** 用户确认后这些配置与相关 xray 设置键被删除，日志记录删除数量与备份文件位置

#### Scenario: 备份导出失败或用户取消
- **WHEN** 全量备份导出失败，或用户在 SAF 选择器中取消
- **THEN** 应用不删除任何配置并提示可重试
- **AND** 只有用户在二次确认中明确选择「跳过备份并删除」后才继续删除

#### Scenario: 再次启动不再提示
- **WHEN** 清理完成后再次启动应用
- **THEN** 不再弹出该提示
- **AND** 其他配置未被改动
