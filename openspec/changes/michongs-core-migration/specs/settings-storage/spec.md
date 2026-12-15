# Spec Delta

## ADDED Requirements

### Requirement: xray 设置键移除

应用 MUST 从设置注册表与数据存储中移除全部 xray 相关设置键（xray mux 的 5 个键、xray 日志级别、xrayvless 导入偏好、xray geoip/geosite 地址、xray 使用系统 CA），且 MUST NOT 再在任何设置界面暴露它们。升级迁移 MUST 在清理存量 xray 配置时一并清除这些键的已存值。

#### Scenario: 设置界面不再出现 xray 项
- **WHEN** 用户浏览核心与预设设置页
- **THEN** 不存在任何 xray 相关设置项

#### Scenario: 升级后清理已存值
- **WHEN** 升级后的首次启动清理存量 xray 配置
- **THEN** 这些 xray 设置键的已存值被清除，且不影响其他设置
