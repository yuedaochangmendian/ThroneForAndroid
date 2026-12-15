# Spec Delta

## MODIFIED Requirements

### Requirement: Single profile URL test
The user SHALL be able to run a URL test for the currently active or any selected profile; for every test the app runs it SHALL report exactly one of three outcomes — measured latency, a failure with an error message, or an inconclusive result (the default interface was gone or replaced while the test ran). The app MUST NOT produce a new connect-only outcome. Latency values of `LATENCY_CONNECT_ONLY` (-2) that were stored before this change MAY continue to be rendered as connect-only, and this change MUST NOT migrate or rewrite those stored values.

#### Scenario: Successful test
- **WHEN** the user runs a URL test on a reachable profile
- **THEN** the measured latency is displayed and stored as the profile's latest result

#### Scenario: Unreachable profile
- **WHEN** the tested profile cannot reach the test URL within the timeout
- **THEN** the profile is shown as unavailable/timeout rather than a latency value

#### Scenario: Inconclusive result
- **WHEN** the core marks a failed test inconclusive because the default interface changed during the test
- **THEN** the profile is shown as inconclusive rather than failed
- **AND** no new connect-only state is produced

#### Scenario: 存量 connect-only 行继续渲染
- **WHEN** 升级前已存 `LATENCY_CONNECT_ONLY` (-2) 的配置被列出或打开
- **THEN** 该行仍按 connect-only 渲染，`isWorking()` 判定不变
- **AND** 新发起的测试不再产生 connect-only 结果，且该存量值不被迁移或改写

### Requirement: Batch testing
The user SHALL be able to trigger URL tests for all profiles in a group; results SHALL update per profile as each test completes, without blocking the UI. A running test session SHALL be cancellable by the user, and cancellation SHALL stop further probes and report remaining profiles as not measured.

#### Scenario: Test a whole group
- **WHEN** the user runs a group test
- **THEN** each profile in the group shows its own result as it arrives

#### Scenario: Cancel a running test
- **WHEN** the user stops a running group test
- **THEN** no further probes start, remaining profiles are reported as not measured, and the UI leaves the testing state

### Requirement: Test configuration
The user SHALL be able to configure test concurrency, timeout, and the test URL in app settings, and tests SHALL respect those values.

#### Scenario: Custom test URL
- **WHEN** the user sets a custom test URL and runs tests
- **THEN** the tests use the configured URL

#### Scenario: 自定义超时与并发生效
- **WHEN** 用户设置自定义超时与并发数后运行测试
- **THEN** 探针按该超时与并发执行
