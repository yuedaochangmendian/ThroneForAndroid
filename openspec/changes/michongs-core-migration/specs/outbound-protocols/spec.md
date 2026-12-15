# Spec Delta

## MODIFIED Requirements

### Requirement: Supported protocol set
The app SHALL support configuration profiles for, at minimum: Shadowsocks, VMess, VLESS (standard), Trojan, ShadowTLS, SOCKS, HTTP, SSH, Snell, Hysteria/Hysteria2, TUIC, NaiveProxy, AnyTLS, MASQUE, WireGuard, Direct, Chain, and Custom. The app MUST NOT offer the Xray VLESS (`xrayvless`), OpenVPN, OpenConnect, Mieru, TrustTunnel, Dnstt, MasterDns or AutoSelector profile types.

#### Scenario: Create each protocol profile
- **WHEN** the user creates a profile of each supported protocol type
- **THEN** a type-specific settings editor is shown and the saved profile keeps its type

#### Scenario: 已下线类型不再提供
- **WHEN** 用户打开新增配置菜单、类型选择或配置编辑路由
- **THEN** 不存在 `xrayvless`、OpenVPN、OpenConnect、Mieru、TrustTunnel、Dnstt、MasterDns 与 AutoSelector 的入口

#### Scenario: 导入已下线类型
- **WHEN** 用户导入的订阅或链接中包含已下线类型
- **THEN** 这些条目被直接丢弃，同一批中的其他条目正常导入

### Requirement: Custom and raw configs
The app SHALL support a Custom profile type holding user-provided raw configuration for the core, editable via a JSON editor, without semantic validation of its content beyond core acceptance. The Custom type MUST NOT offer Xray outbound or Xray full-config sub-types (`xrayoutbound` / `xrayfullconfig`).

#### Scenario: Start a custom profile
- **WHEN** the user starts a custom profile with valid raw config
- **THEN** the core runs with that configuration unchanged

#### Scenario: Custom 的 Xray 子类型被移除
- **WHEN** 用户编辑 Custom 配置
- **THEN** 不存在 Xray outbound / Xray full config 子类型选项
