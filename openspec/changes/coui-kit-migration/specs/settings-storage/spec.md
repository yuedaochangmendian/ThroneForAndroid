# Spec Delta

## ADDED Requirements

### Requirement: Appearance setting keys remain stable across UI library migration

The appearance setting keys (`appTheme`, `useSystemTheme`, `nightTheme`, `amoledTheme` and `couiMaterialBlur`) SHALL keep their names, types and default values when the Compose UI component library changes. When an appearance option no longer has an effect after the migration, the app SHALL keep the key and safely ignore its stored value; it SHALL NOT crash or corrupt settings when reading a legacy value. Backup and restore SHALL continue to work with settings written before the migration.

#### Scenario: Restore a backup written before the migration

- **WHEN** a backup written before the UI library migration is restored
- **THEN** the appearance settings are restored under their original keys and values
- **AND** the app applies them without crashing

#### Scenario: An appearance option no longer has an effect

- **WHEN** a stored appearance option value has no effect after the migration
- **THEN** the app keeps the key and safely ignores the value
- **AND** existing settings are not corrupted and the app does not crash