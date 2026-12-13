# ThroneForAndroid → COUI 17 UI replacement (v2.1.1-coui.1)

Fork: yuedaochangmendian/ThroneForAndroid, branch `coui-ui`, baseline upstream/main 26a8d3d6 (v2.1.1).
Package `com.nb4a.throne.coui` (coexists with upstream), versionName `2.1.1-coui.1`, versionCode 1151 (115*10+1).
minSdk 33 (COUI material blur), targetSdk/compileSdk 37, AGP 9.4.0 / Gradle 9.6.0 / Kotlin 2.3.20, COUI 2.1.0.

## What is Compose + COUI
- Single `coui.MainActivity` + coui-nav; CouiPage/CouiBlur scaffold (collapsing top bar, glow, page backdrop, material blur).
- Home = ColorOS settings-home: search capsule (profiles + settings), connection card (switch/speed), groups 配置/工具/设置.
- Profiles (group tabs, switch-on-tap, latency), Groups/subscriptions (+add-subscription dialog).
- Settings: all 12 sub-screens rendered from the upstream preference XMLs bound to the configuration store (keys/defaults/arrays preserved); menus use COUI list dialogs.
- Appearance: COUI scheme modes / Monet / material blur / language (zh+en only).
- Tools: Logs (live tail + level chips), Graphs (Canvas sparklines), Dashboard (WebView), Diagnostics, Update (against this fork).
- Routing profiles, per-app proxy, Backup & restore (SAF + WebDAV), About.
- Import: clipboard / URL / file; CameraX + zxing QR scanner.

## Kept from upstream (proven logic, COUI-blue theme)
- Protocol editors (29), route editor, per-app picker, WebDAV settings, Sora JSON editor: launched as activities with `Theme.SagerNet.CouiEditor`.
- Core AAR / JNI / VpnService / import parsing / backup format / preference keys unchanged.
- Notification / tile / widget recolored via COUI-blue Material base; COUI splash.

## Deviations / follow-ups
- Protocol editors remain View-based (COUI-themed) rather than rewritten in Compose: rewriting 29 editors' binding/validation logic was judged too risky; equivalent-replacement was approved.
- Old View navigation shells remain in the tree (unreachable from the Compose launcher); physical deletion is a follow-up refactor.
- COUI dropdown popup did not open in the nested-scaffold shell; menus use COUI list dialogs instead.

## Verification
- Emulator (API 35 x86_64): home/search/profiles/groups/settings menus (write path)/appearance/dark mode/logs/import picker/protocol editor all screenshot-verified.
- Release arm64 R8 build signed with the historical debug key; zipalign + apksigner verify pass.
