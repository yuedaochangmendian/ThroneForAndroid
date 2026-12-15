# Spec Delta

## MODIFIED Requirements

### Requirement: Cross-platform restore
The app SHALL restore databases produced by the desktop client, applying only the database entry and skipping unknown file entries such as desktop icons. After a restore, the app MUST discard any restored profile whose type the core no longer supports (`xrayvless`; `custom` with an Xray outbound / Xray full-config sub-type; `mieru`; `trusttunnel`; `dnstt`; `masterdns`; `openvpn`; `openconnect`; `autoselector`); all other restored profiles, routes and settings MUST be kept, and the backup container format MUST remain unchanged.

#### Scenario: Restore a desktop backup
- **WHEN** the user restores a `.thrbackup` exported on desktop
- **THEN** profiles, routes, and settings from the desktop database appear in the app

#### Scenario: 恢复的备份含不再支持的配置
- **WHEN** 恢复的数据库中包含内核不再支持的配置
- **THEN** 这些配置被直接丢弃，不留不可用占位
- **AND** 其余配置与备份容器格式不受影响

## ADDED Requirements

### Requirement: 升级前自动全量备份
升级到本变更后的版本且数据库中存在内核不再支持的配置时，应用 MUST 在删除任何配置之前自动导出一份全量 `.thrbackup`（profiles、routes、settings、OTP secrets、icons），容器格式与既有备份一致。已配置 WebDAV 时应用 MUST 优先直接上传；否则 MUST 弹出一次 SAF 选择器由用户选择保存位置。导出失败或用户取消时，应用 MUST NOT 删除配置，并 MUST 允许重试；仅当用户在二次确认中明确选择跳过备份时才可继续删除。

#### Scenario: WebDAV 已配置
- **WHEN** 升级后首次启动需要清理不再支持的配置，且 WebDAV 已配置
- **THEN** 应用自动把全量 `.thrbackup` 上传到 WebDAV，无需用户交互
- **AND** 备份成功后才进入删除提示

#### Scenario: 未配置 WebDAV
- **WHEN** 升级后首次启动需要清理不再支持的配置，且未配置 WebDAV
- **THEN** 应用弹出一次 SAF 选择器让用户选择保存位置并写入全量备份
- **AND** 备份成功后才进入删除提示

#### Scenario: 导出失败或用户取消
- **WHEN** 全量备份导出失败或用户在 SAF 选择器中取消
- **THEN** 应用不删除任何配置并允许重试
- **AND** 只有用户二次确认跳过备份后才可继续删除
