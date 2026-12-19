#### 2.1.1-coui.34

* Subscriptions: the current group's row now shows the same selected look as the plain groups' rows (COUI keeps the press layer on) instead of a leading check icon that shifted the row content
* Root auto_redirect: a helper that exits with status 0 before connecting no longer aborts the core process — `exceptions.Cause` panics on a nil cause ("cause on an nil error"), so the pre-connect exit now returns a clear start error instead of putting `:bg` into a crash loop when the VPN + auto_redirect switch is toggled; the helper's stdout/stderr are drained to EOF before `Wait` so its failure output is not lost, and the helper socket dial timeout always carries an error; ThroneCore is rebuilt with the fix
* Build: VERSION_CODE moves to 130

#### 2.1.1-coui.33

* Navigation crash: the protocol and JSON editor routes (`ProtocolEditCompose`, `RawJsonEdit`, `JsonEdit`) no longer name their protocol-type property `type`, which collided with kotlinx.serialization's class discriminator for the `Route` sealed interface; saving the activity state while the protocol editor was open (leaving the app or switching to the browser) crashed the UI process on every backgrounding
* Root eBPF helper logs: the helper process installs a stdout log sink so its sing-box lines reach the app log through the helper reader, its log level follows the app's log level instead of staying fixed at warn, and helper warnings and errors are forwarded at warn level so they survive the default log level; ThroneCore is rebuilt with the log sink
* FakeIP store: the fakeip server now keeps both address ranges (`198.18.0.0/15` and `2001:db8::/32`) whatever `fakeip_disable_ipv6` says, with that option enforced by an empty AAAA rule in front of the fakeip rule; switching route profiles or toggling the option no longer changes the fakeip metadata, which made the core reset the persisted store and reject apps' still-cached fake addresses with "missing fakeip record"
* Build: VERSION_CODE moves to 129

#### 2.1.1-coui.32

* Input methods: COUI pages keep the IME inset in the layout phase instead of reading `WindowInsets.ime` in composition, drop the page/shell backdrop recording and RuntimeShader material blur while the keyboard is visible, stop applying `imePadding()` to the always-present root snackbar host, and declare `adjustResize` on MainActivity; this removes the per-frame recomposition/relayout and full-screen blur re-recording that made keyboard animations stutter
* Apps VPN mode: selected apps are ordered first when the list loads (without re-sorting under the user on every toggle), auto-select includes installed OEM and third-party browsers plus the browser handlers resolved from the device, the bypass switch summary reflects the active mode, and `bypass_mode`'s default flips to "only the selected apps use the VPN" with a one-time migration keeping the old default for installs that had Apps VPN mode on without touching the switch
* Routing: removed the Apps VPN mode entry from the routing profiles page (it remains under TUN settings)
* Root global HTTP proxy: the connection that applies the proxy holds an exclusive file lease until it restores the setting or exits; startup recovery in both processes skips a live connection and restores only stale proxies left by a stop/crash/force-stop; a timed-out put that has not landed keeps its write-ahead state and lease so a late landing is still undone by the connection's own restore; an unreadable state file is quarantined instead of being treated as no state; a value already equal to the target is not recorded as the value to restore; preflight re-probes a cached none result and distinguishes probe timeouts
* Root helpers: eBPF helper starts use a unique config path per start with atomic owner-only writes and stale config cleanup; a helper that ignores closed stdin is killed through root by its command-line marker; stop interrupts the 30 s readiness wait and root probe via `runInterruptible`; helper errors are localized; the auto_redirect helper supervises unexpected exits and runs a short-lived crash-cleanup helper to remove iptables/nfqueue/ip-rule leftovers, including failed starts and unacknowledged closes; the helper's interface flags now translate Go `net.Flags` to Linux `IFF_*` bits
* Root eBPF and settings: eBPF mode captures both IPv4 and IPv6 so IPv6 cannot leak with `vpn_ipv6` off (DNS stays hijacked, other IPv6 is rejected) and the AAAA guard is prepended to custom `dns_object` rules as well; eBPF and the global HTTP proxy are mutually exclusive; an unreadable route profile fails closed; root probes carry timeouts with positive TTLs and localized errors; multi-profile `AppUidResolver` adds `LauncherApps` UIDs for packages installed in more than one profile
* Build: VERSION_CODE moves to 128

#### 2.1.1-coui.31

* COUI dialogs: the URL import choice, the subscription-link confirmation (with its auto-update switch), the local/remote route import confirmations, the Wi-Fi permission explanation, the generic alert and the VPN consent-unavailable dialog now render as COUI overlays in MainActivity; `SubscribeFlows` and `WifiPermissionFlow` no longer depend on `MaterialAlertDialogBuilder` or view binding and expose a UI callback instead
* Browser links: `launchCustomTab` sets the URI on the intent before resolving it and falls back to `ACTION_VIEW`, so update, release and dontkillmyapp links actually open; a toast is shown when no app can open the link
* Settings rows: the 30 preference XMLs no longer carry row icons (566 rows) and the 117 Lucide drawables, the shared row icon and the search-result icons are removed; `tools/diagnostics/preference_icons_check.py` now guards that no row icons are added back
* DNS settings: removed the route configuration entry (it stays on the Routing page)
* Root global HTTP proxy: a timed-out `settings put` is verified with `settings get` before the write-ahead state is rolled back (a landed value is kept, an unverifiable one stays tracked for a later restore), a failed restore keeps its state for a retry, an external clear of `http_proxy` is no longer mistaken for this app's own write, and a fresh :bg process restores a proxy left behind by a crash or force-stop; the transaction is unit-tested
* Root auto_redirect: the helper process is supervised for the whole session, so an unexpected exit stops the service with the exit code and output tail instead of leaving it Connected with leftover netfilter rules; a panic in the flow judge fails open, helper cleanup errors are logged and the close path is serialized with route-address-set updates; ThroneCore rebuilt
* Root eBPF and probe fixes: eBPF mode without IPv6 now drops AAAA answers for the app inbounds, a concrete LAN mixed-inbound address is excluded from the tun for the root global proxy, the root switches and the rish path are device-local in backups, a timed-out root probe no longer disables enabled root features, `requireRootSu` re-probes a cached rish/none result, the root backend is checked before the core starts, enabling eBPF re-checks the mixed inbound port, and packages installed only in another user/profile resolve to their UID
* Build: VERSION_CODE moves to 127

#### 2.1.1-coui.30

* Settings search: the 设置 tab now indexes every row of the 12 settings sub-pages (142 preference XML rows) plus the five Appearance theme controls, matching page/section titles, row titles, summaries, keys, dropdown entries and dialog descriptions with punctuation/case-insensitive tokens; results show the row icon and its page › section path, and tapping one opens the page at that row with a brief highlight (including rows in the inactive WARP section)
* Settings icon rendering: the 117 Lucide setting drawables and the shared row icon no longer apply the COUI primary tint; icons now render with their own `?attr/colorControlNormal` stroke/fill colour so light and dark themes keep the neutral icon colour
* CI checks: added `tools/diagnostics/preference_icons_check.py`, which verifies all 30 preference XMLs (567 rows) reference existing untinted Lucide drawables with no orphaned vectors, wired into a new push/pull-request Check workflow and the shared Android build action
* Resource cleanup: removed 126 unused resources (legacy Material colour palette, unused theme/dialog styles and strings, old drawables and toggle colour selectors, retired v31 Monet colour files); lint reports no issues
* Build: VERSION_CODE moves to 126

#### 2.1.1-coui.29

* Background retention: VPN and proxy services now return `START_STICKY` and persist a device-local desired-running flag, so a system-killed service rebuilds the connection from the saved profile while an explicit stop clears the flag and rejects stale sticky restarts; boot and package-replaced receivers resume a connection the user still wants running and report blocked background starts instead of crashing
* Foreground service hardening: VPN and proxy services moved from `systemExempted` to `specialUse` foreground types with `vpn`/`proxy` subtypes; `startForeground` failures now stop the runner and surface the error instead of showing a Toast; the VPN notification uses a new visible low-importance channel; screen-on/unlock re-promotes the foreground notification; unit tests cover the service lifecycle policy and device-local state keys
* Settings status and appearance: General and Appearance rows now show live battery-optimization, background-restriction and notification-permission state refreshed on resume; the night-mode and dark-style rows use overlay dropdowns instead of tap-to-cycle rows
* Lucide settings icons: all 30 preference XMLs (567 rows) now use 117 locally generated 24dp Lucide VectorDrawables; 478 existing Material icons were replaced with per-row semantic matches, 89 rows that had no icon received one, the Appearance page renders its XML row icons, and 75 unused legacy drawables were removed
* Settings copy: 14 long Chinese and English setting summaries were shortened to fit one or two lines, keeping the key behavior described without changing titles, controls or the COUI row layout
* Build: VERSION_CODE moves to 125

#### 2.1.1-coui.28

* COUI bottom navigation: restored the shell-level page backdrop and fixed the bottom-bar material blur across tabs; the floating bar now samples the current page through the shell recording box, the scrim uses `backgroundWithCard`, tab selection switches immediately without cross-tab ghosting, and tab snackbars are hoisted above the floating dock
* Root theming: root-level dialogs and overlays now receive the page backdrop and popup blur without self-sampling; system-bar icon appearance follows the COUI light/dark scheme (including forced scheme, battery saver and system changes); a dedicated COUI start theme with Android 12+ splash configuration replaces the legacy hardcoded start colours; the 24-colour Material theme matrix and dead `UpdateActivity`/layouts are removed; COUI 2.2 DarkStyle (system/enhanced/medium/gentle) is persisted and exposed in Appearance
* COUI UI alignment: `CouiPage` now includes IME bottom insets and bottom-inset-aware scrollbars/providers; card bottom spacing is unified at 16dp; double-inset cards, hand-drawn card backgrounds and `✓`/`▶` glyphs are replaced with COUI components/icons; empty states, loading/progress indicators and error styling are added across subscriptions, profile picker, logs, diagnostics, route tester, updates, backup and WebDAV; unsaved-changes dialogs are unified; dialog content uses 24dp padding, `CardListGroup` rows and monospace JSON fields; menu rows are converted to `OverlayDropdownPreference`; settings XML icons are rendered, action rows no longer show false chevrons and the duplicate General category is fixed; search focus clears on scroll/navigation and app filters debounce; navigation bridge/dead routes are removed and duplicate deep-link pushes are suppressed
* Build: VERSION_CODE moves to 124

#### 2.1.1-coui.27

* Kernel/runtime hardening: probe dials now honor each request's timeout while keeping batch cancellation; deferred rule-set retries and service actions are cancellable and serialized with box close; `TestEngine` stop races, `RootHelperManager` startup waits, `VpnService` FD leaks and notification destroy/update races are fixed; Go platform state races, stale default-interface cleanup, procfs socket matching and local DNS error context are corrected; ThroneCore rebuilt
* Network and logs: app UID resolution is cached and warnings are deduplicated; default-interface handling no longer blocks network callbacks and clears stale interfaces; network-change resets go through the core dispatcher
* Config generation: positive default outbounds are included in route prerequisites/final tags; custom DNS objects validate their server list and no longer leave dangling resolvers; custom inbounds validate tags, types, ports and duplicate endpoints; chain-building results are cached for batch tests and profile/route lookups are deduplicated
* COUI: off-main-thread database/file loading across home, profiles, routes, protocol editor and service checks; saveable JSON editor/test form state; routing profiles gain independent DNS and remote-route editing; testing settings service-check row works; appearance page no longer shows ineffective switches; route-tester app picker back handling, Wi-Fi dialog overlays, Snackbar migration, dark splash screen, accessibility descriptions, lazy lists, shared bottom spacing, scanner buffer reuse and protocol picker localisation are fixed
* Settings: timeout/mux validation alignment, root eBPF mixed-inbound port conflict detection, structural validation for `custom_inbound`/`dns_object`, hidden preference visibility, password-key and stale-key cleanup, dead setting accessors removed while keeping backup compatibility
* Cleanup: removed the legacy View UI and IP-list/scan dead code, unreachable manifest components, unused dependencies (including Gson), 606 unused strings, 31 plurals and unused layouts/drawables/arrays; lint passes with zero errors; unit tests cover the new config generation and chain-building paths
* Build: VERSION_CODE moves to 123; ThroneCore rebuilt from refs/heads/xiaobaf14g-testing

#### 2.1.1-coui.26

* Home connection card: removed the More button beside the start/stop control; the start/stop control now uses the COUI FloatingActionButton; tapping the card runs a URL latency test in place without navigating to the test panel, and the latency summary is tinted by range (green under 100 ms, orange 100–299 ms, red from 300 ms or failed) using the same palette as node rows
* Routing profiles: each profile row now has a delete action with a confirmation dialog and last-profile protection (removed profiles now actually delete); route path lookup stays only in the top-right app bar and is no longer duplicated on each route card; errors and refresh results are shown via COUI snackbar with CouiCircleAction top-bar buttons
* COUI polish: home list uses the COUI fling behavior, tool-grid corners use the COUI round-corner token, and shared latency-colour logic lives in one helper
* Build: VERSION_CODE moves to 122

#### 2.1.1-coui.25

* Repository and app structure standardized: legacy `moe.matsuri.nb4a` sources moved to `io.nekohasekai.sagernet.matsuri`; the Compose `coui` package is split into entry/navigation, `ui/`, `page/` and `state/`; XML preference class names, ProGuard rules and cross-package imports updated; repository layout and source-based naming documented in README, docs index and OpenSpec governance
* App identity: renamed to **ColorBox**; launcher icon replaced with the Lucide `disc-3` glyph tinted with COUI's default primary blue (`#0080FF`), with updated adaptive background, foreground, monochrome and legacy launcher assets across all densities
* Source-based component naming: `NavIcons.kt` / `NavHomeOutline` renamed to `CouiNavIcons.kt` / `CouiHomeOutline` to reflect its compose-coui-ui/ColorOS origin
* Build: VERSION_CODE moves to 121; no proxy/routing behaviour changes in this release

#### 2.1.1-coui.24

* Root eBPF overhaul: DNS from intercepted apps is now forwarded to the app core's local `dns-in` listener, so the full DNS policy applies (route-profile DNS, direct/remote servers, predefined hosts, FakeIP, adblock and IPv6 handling) with no silent `8.8.8.8` fallback; `vpn_ipv6` maps to `local.ipv6`, `disable_private_range_bypass` maps to `bypass_private_address`, removed private ranges become `bypass_exclude`, and custom ranges outside the built-in eBPF private table are reported; package lists resolve to UIDs across Android users and log shared-UID packages; an unexpected helper exit now stops the service with the exit code/output instead of leaving it Connected; eBPF mode refuses active route rules that depend on app/process, inbound or source identity with an explicit startup error, and root capabilities refuse custom full configs
* TUN auto_redirect per-app policy: the Apps VPN mode include/exclude packages are resolved to UIDs across users and emitted as `include_uid`/`exclude_uid` for the uid 0 helper (the VpnService path still uses package names); core-shim now permits UID options on the auto_redirect path while still rejecting them for a regular TUN
* Root stability: the global HTTP proxy writes its restoration state before `settings put` (write-ahead), recognizes a previously applied value after a crash, and refuses to start while a per-app list or HTTP proxy bypass list is set because Android's global proxy is device-wide; RootPage blocks enabling while probing, rolls back persisted root features when the probe lacks the required backend, and no longer swallows cancellation; root shell output is drained before its pipe is closed; the global root proxy state is unit-tested
* Traffic reset is now a synchronous AIDL call returning an error string: the running looper resets live counters and the database rows in one serialized step, `ServiceBridge`/COUI pages and the legacy View screens no longer reset the database twice, and failures are surfaced instead of swallowed
* Other audit fixes: `ChainStepClient` stops late-accepted tests after cancel/disconnect/timeout and bounds a hung start; per-app list edits trigger a debounced service reload; mixed-inbound client addresses are derived by one shared helper (wildcard, bracketed IPv6 and LAN addresses); the route tester accepts an optional inbound tag end-to-end
* Tests: added unit tests for the eBPF helper config/UID policy, eBPF route compatibility checks, root proxy state transitions, mixed inbound endpoint mapping, and a Go test for route-test inbound parsing
* Build: VERSION_CODE moves to 120; ThroneCore rebuilt with the route-test inbound field and auto_redirect UID allowance for arm64-v8a and x86_64 verification builds

#### 2.1.1-coui.23

* Kernel interface coverage in COUI: Route profiles now have a running-core remote rule-set refresh action (`updateRuleSets`); the home connection card has a More menu to run a service check on the live connection (with stored results) and to reset upstream connections; profiles/groups can clear traffic statistics and test results (group and per-node menus); the chain editor can test each hop against the unsaved hop list with progress, per-hop verdicts and the group landing proxy; live graphs now render direct traffic plus core CPU, RAM and connection-count histories alongside proxy traffic
* Experimental root stability: shell commands have bounded timeouts with forcible termination and an 8-second negative probe cache; judge-flow RPCs time out and are bounded in flight; root helpers are placed in their own process group and killed as a group, with `exec` replacing the su shell; stale global HTTP proxy state is cleaned up independently of eBPF mode; `ebpf.json` is owner-only and removed on every path; proxy state writes roll back on failure and use a cross-process file lock; the eBPF helper exit is supervised; RootPage gates switches on the probed backend and serializes probes; auto_redirect helper output is forwarded to the app log
* Independent eBPF mode now mirrors the Apps VPN mode include/exclude package lists into the eBPF UID policy and uses `respect_policy` DNS so bypassed/direct apps keep direct network and DNS instead of being captured through the proxy
* Build: VERSION_CODE moves to 119; ThroneCore rebuilt with the updated root helper process/log handling for arm64-v8a and x86_64 verification builds

#### 2.1.1-coui.22

* Fixed TUN startup failing with `android: no VpnService` when VPN, proxy-only and root service classes overlap: a single `vpnModeActive` check derives the mode from the running service in `:bg`, and stopping one service instance only clears references it owns, so an older ProxyService stop can no longer erase the active VpnService channel; root eBPF mode now fails explicitly if Android starts VpnService (Always-on VPN) instead of silently falling back to TUN
* VPN preflight: detects another active VPN and warns before the system consent prompt, logs why consent is required, and makes `no VpnService` / `missing VPN permission` errors state the mode, running service class and permission/other-VPN conflict
* Root eBPF helper startup fixed for `initialize cache-file: open cache.db: read-only file system`: the helper prepares a writable working/temp directory (app-private helper directory first, `/data/local/tmp` fallback) before creating the core instance, and documents the shared path setup
* Logs page: added the missing Share logs export action (honours the log redaction setting and reports export failures)
* Build: VERSION_CODE moves to 118; ThroneCore rebuilt with the updated root helper path handling

#### 2.1.1-coui.21

* Kernel interface coverage in COUI: outbound-group selector/URL-test management and Clash mode switching, core/service/IP/compound tests in the test panel, service-check definitions, and the route-path tester, backed by new AIDL/ServiceBridge methods and new COUI pages
* Browser and connectivity fixes: local DNS now prefers Android's bound-network resolver (honouring Private DNS) and falls back to the network's listed DNS servers, with a null-underlying-network guard that no longer blocks queries; the dashboard re-reads the API port after connect/retry; IPv6-disabled VPN mode drops AAAA answers and IPv6 route/exclude prefixes consistently; the system HTTP proxy uses the mixed inbound's real listen address and excludes concrete LAN proxy addresses from the tun; custom tun configs with both allowed and disallowed packages no longer crash; the tun DNS mode maps the core default
* Node list stability: selecting a profile no longer bumps the data version or replaces the list with a loading item, so the profiles list keeps its scroll position
* Root capabilities (experimental, off by default in Settings → Root capabilities): global HTTP proxy via root `su` or Shizuku `rish` with previous-value restoration; TUN `auto_redirect` through an independent uid 0 `app_process` helper (Unix-socket FD protocol, judge-flow and route-address-set updates); independent root eBPF mode with `with_ebpf` core build, proxy-only normal core plus uid 0 eBPF helper forwarding via SOCKS to the mixed inbound, proxied DoH DNS, and app/root UID exclusions to avoid loops; root status probe and R8 keep rules for the helper entry
* Build: VERSION_CODE moves to 117; ThroneCore is built with `with_ebpf` and the AAR rebuilt

#### 2.1.1-coui.20

* Full audit hardening of runtime, backup/restore, security and settings: proxy service bind cleanup and null-binding recovery, foreground-service type handling, KillSwitch allowlist fix; restore now waits for the service to stop and reliably restarts it after timeout/cancel, rejects oversized or malformed backup containers, validates the SQLite header, and keeps results reachable outside the Backup page
* Security and settings parity: external shared text/files/links require confirmation with size/count limits and large payloads move out of saved-state bundles; quick-shortcut tokens are stored cross-process and the exported CREATE_SHORTCUT token leak is closed; WebDAV is HTTPS-only and WebView navigation is origin-restricted; settings validation matches the View screens (DNS, QUIC packet size, Mux Brutal speeds, blank-as-zero numbers, port conflicts, exit lookup cleanup) and search no longer shows stale results
* Stability and performance: background IO for lists/settings/scanner, lifecycle-bound polling, serialized per-app preference writes, subscription refresh reports buffered while the UI is stopped and restored across rotation, load failures show retry states, node rows show test errors, route saves validate a deep-copied snapshot, protocol/JSON/raw-JSON editors guard concurrent work, and invalid outbound JSON is no longer silently defaulted
* Build and release: VERSION_CODE moves to 116, preview stable-tag detection handles `-coui.N`, preview build numbers reject collisions above 998, Semver distinguishes COUI releases from previews for update notes and ordering, release asset verification checks requested extra ABIs, CI build/publish permissions are split with JDK 21, and the release lint gate passes with zero errors

#### 2.1.1-coui.19

* Tab and page switching performance: removed the shell's nested full-page backdrop recording so the floating navigation bar samples the current tab page's own backdrop, cross-tab taps jump directly to far tabs instead of animating through intermediate pages (adjacent tabs still slide), the precomposed Home tab pauses its live graph polling and speed-flow observation while offscreen, and COUI 2.2.0 material shader effects follow the existing blur setting
* Bottom navigation and the wide-window rail use the COUI Folder/FolderFill icon pair for the 订阅 tab instead of Refresh/Update
* Node cards on the configuration and profile-picker pages now show the node name on the first line and the protocol with its latency on the second line; the latency is tinted by range (green under 100 ms, orange 100–299 ms, red from 300 ms or unavailable), with connect-only results in green and unknown/untested results muted, keeping the running marker, radio selection, edit button and swipe actions

#### 2.1.1-coui.18

* Upgraded the COUI UI kit from 2.1.0 to 2.2.0: Android text uses the system font, dark schemes follow the ColorOS 17 dark styles, view shadows and floating-bar materials are drawn like libhwui, top-bar/search/chip-tab geometry and shadows follow COUI 17, and the Monet seed-color fix (material-color-utilities 6.1.0) is included
* Bottom navigation and the wide-window rail now switch between outline and filled icons for the selected tab (Home outline/filled, GridView/GridViewFill, Refresh/Update, Settings/SettingsFill); log filter chips keep the plain COUIChip fill (`materialEffect = false`), matching the post-2.2.0 chip revert

#### 2.1.1-coui.17

* Protocol editor: values set in the COUI editor now reach the generated configuration — Socks 4/4a version selection, Naive extra headers, ECH query target and config normalization, uTLS enabled derived from the selected fingerprint, TLS cipher suites / certificate pins / handshake timeout normalization, WireGuard reserved bytes and address normalization, MASQUE address prefixes, and TLS kept enabled for must-TLS protocols; VMess/VLESS/Trojan default transport shows TCP and Hysteria/TUIC legacy values display normalized
* Protocol editor: saving now runs the upstream View editor's blocking field checks and shows combined non-blocking warnings in a confirmation dialog; header, certificate/PEM, ECH, address and realm list fields use multiline editors
* Removed the unused legacy WARP registration keys from the settings registry and data store

#### 2.1.1-coui.16

* UI code simplified and normalized to the suqi8 COUI 2.1.0 conventions: the app picker and per-app settings use linked top-bar search with separate content and results lists; settings search keeps its list state and shows an empty state; row dialogs moved out of lazy items into page overlays; wide windows use the COUI `NavigationRail`; card spacing, typography tokens and user-facing strings follow one shared pattern
* Package size reduced from 45.9 MB to 32.4 MB (about 29%): dex entries are compressed, R8 shrinking and obfuscation is enabled with targeted keep rules for reflection, JNI callbacks, WorkManager workers and route serializers, resources are limited to English and Simplified Chinese, and unused Material 3 / preview / about-library dependencies and core-library desugaring are removed
* The bundled sing-box dashboard is unchanged, including its emoji/font assets and licenses

#### 2.1.1-coui.15

* UI rolled back to the suqi8 COUI 2.1.0 toolkit (`https://suqi8.github.io/coui/`): reverts the coui.13 COUI-Kit 17.0.1 / Lucide migration and the coui.14 UI review pass, restoring the coui.12 screens, components, colours and navigation behaviour
* Dependencies restored to `io.github.suqi8.coui.kmp` (`coui-ui`, `coui-preference`, `coui-icons`, `coui-blur`, `coui-squircle`, `coui-nav` 2.1.0), the former Kotlin 2.3.20 / Compose BOM 2026.02.01 build baseline and compileSdk 37; the `coui/kit` host layer is removed
* The MiChongs/sing-box core migration from coui.12 is unaffected

#### 2.1.1-coui.12

* Core switched to the MiChongs/sing-box fork (`refs/heads/xiaobaf14g-testing`). The xray family is removed in full: Xray VLESS profiles and Custom Xray outbounds / Xray full configs no longer exist
* Removed features: OpenVPN, OpenConnect, Mieru, TrustTunnel, DNSTT, MasterDNS, AutoSelector, scan (scanner / endpoint finder / resolver scan), WARP (registration and endpoint finder), subscription domain resolution and the speed test
* connect-only: no new connect-only results are produced any more; existing profiles that already store the connect-only latency (-2) still render as connect-only
* Upgrade notes — read before updating:
  - **This release provides no rollback package; upgrading automatically exports a backup.** There is no legacy-core build and no installable previous-core package to roll back to
  - On the first launch after upgrading, if unsupported profiles are found the app first exports a full backup of all Android data as a `.thrbackup`: when WebDAV is configured it uploads there directly, otherwise it asks once for a save location through the system file picker
  - If the export fails or is cancelled, nothing is deleted — the app tells you and lets you retry; only an explicit second confirmation ("skip backup and delete") continues
  - Only after a successful backup (or that explicit skip) does the app ask once more, then delete the unsupported profiles and clean up the removed xray settings. Backup restore and subscription/link imports keep discarding those entries, so deleted configurations cannot be restored from a backup
* Release artifacts: arm64-v8a only; x86_64 builds are verification builds and are not published
* This preview covers michongs-core-migration; the final release note will be merged with coui-kit-migration (same release, per the release orchestration)

#### 2.1.1-coui.11

* The profiles node rows are back to the coui.8 layout: radio selection, the protocol as a tag beside it, the address · latency summary line and the inline edit button. The coui.9 reference-layout row (name over protocol · address, latency capsule, chevron, selected outline) is removed — the capsule and its outline helper are deleted, not left behind. The coui.10 test-chain fixes (stock https/10s/5-probe defaults with the one-time migration, home card reading the running connection's verdict) stay

#### 2.1.1-coui.10

* URL test chain investigation (device logs + controlled emulator runs): the probe box itself starts and dials fine — the failures were the probe URL and the budget, not the plumbing. The stock cleartext `http://www.gstatic.com/generate_204` probe is reset (EOF) on restricted networks, and the 5 s budget covers server DNS + dial + TLS + request together, cutting healthy-but-slow nodes off mid-handshake (the device log's 5.0 s direct-dial timeouts). Ten probes at once also starve a phone uplink
* New stock test defaults: `https://cp.cloudflare.com/` (answers 204 over both http and https on restricted networks), a 10 s whole-probe budget, and 5 concurrent probes. A one-time migration moves only the stock values (http/https gstatic, 5 s/8 s, 10 probes); anything the user chose stays
* The home card's latency now shows the running connection's own test verdict (the current-connection test is shown, never stored — the card previously kept the profile's last stored probe result, which could read "Unavailable" right after a successful live test)

#### 2.1.1-coui.9

* The profiles node rows follow the reference layout: the node name as the title (▶ marks the running one), protocol · address as the subtitle, the latency capsule and a chevron on the end, and the selected row outlined in the theme colour instead of a radio. The radio, protocol sticker and inline edit button are gone — editing stays in the swipe menu
* The latency capsule is banded: green under 200 ms, yellow to 499, red from 500; a failed test shows the short unavailable label on a muted red capsule (tapping it toasts the friendly error — 超时 / 拒绝连接 / … — and re-tests the node), untested nodes show a dash and an in-flight test spins. Tapping the capsule re-tests just that node in place
* The URL test defaults are safer for new installs: https://www.gstatic.com/generate_204 (the old http probe gets reset by many nodes' TLS-only ports, which surfaced as failures) and an 8 s timeout instead of 5 s. Saved settings are untouched
* The home connection card and the notification profile picker show the same friendly failure wording as the node rows

#### 2.1.1-coui.8

* Every user-visible screen is native COUI now. The first-start prompts (notification rationale, battery exemption) and the profile-link import confirmation are COUI dialogs instead of Material AlertDialogs
* The notification's "switch profile" action opens a COUI picker page (group chips + radio rows, the same switch path as the profiles tab) instead of the View SwitchActivity; picking a profile leaves the app again, and a cold start from the notification lands on the picker directly
* The VPN sign-in prompt (OpenVPN / OpenConnect challenges: credentials, secret, form, message, open-url, browser, and the refusal screen with restart) is a COUI page; its notification opens it in the shell. The View VpnAuthActivity is no longer reachable
* The update notifications open the COUI update page, the launcher scan shortcut opens the COUI scanner page, and the replaced View activities (Switch / VpnAuth / Update / Scanner) are no longer exported

#### 2.1.1-coui.7

* Fixed the startup crash loop on devices with more than one subscription group: the profiles group tabs (ChipTabRow) sat inside the page's blur recording and sampled that same recording, so their render node drew itself and hwui's tree walk recursed until the RenderThread stack overflowed (native SIGSEGV, no Java stack). Nothing inside a recorded page may sample its backdrop any more — the page content gets no material-backdrop provider, and the top bar / snackbar get the page's own provider explicitly instead of inheriting the shell's
* The diagnostics screen follows the real capture: a running capture shows the countdown with a progress bar and a Stop row, and leaving and re-entering the page keeps showing it (the old screen kept a local flag, so a second tap silently stopped the capture early — the 0.2 s / 6 s profiles). The result card offers sharing the zip
* Fixed the notification accent colour (and Custom Tabs toolbar colour): the COUI themes set colorPrimary to a literal colour, and the attribute reader only handled resource references, so every connection logged Resources$NotFoundException and fell back to no colour
* The home speed card's curve draws again: the graphs loop replaced the whole series with each incremental batch (one point per tick after the first fetch), so the chart never had two points to draw. Batches now append to the running 120-point window; a new service session restarts the line

#### 2.1.1-coui.6

* The connection row is the official StatusSwitchingPreference: the state as the row title, latency as its summary, the selected node as a marquee line under it, the COUI rotating indicator while connecting/stopping, and the same circular start-stop button beside it; a finished connection plays the CompleteState success/failure animation under the card
* Subscription rows (订阅 tab and groups page) are official download-progress rows fed by the :bg queue: Update / Queued / Updating / Retry capsules with the failed state kept until retried; the 订阅 tab shows a red badge while anything is queued or running, and pulling the list down updates every subscription
* Profiles and groups swipe left: nodes reveal Edit + Remove, groups reveal Remove — both through SwipeActionItem with a confirmation dialog (the delete dialogs that were never wired now have their entry); pulling the profiles list down URL-tests the group with the COUI pull indicator wired to the top bar
* The first connect asks for informed consent through OverlaySecurityDialog (what the VPN does, where profiles come from, "don't ask me again"); a denied VPN permission keeps a retryable TopTips notice on the home page instead of only a toast
* URL import is the official OverlayInputDialog with the confirm button live-linked to a non-empty value; the add-subscription dialog uses the same COUI text fields
* Apps VPN mode is the official SwitchWithDividerPreference (row body opens the app list, the switch owns on/off); two- and three-value menus (service mode, DNS final, VLESS preference, MTU…) cycle in place through SlideSelectPreference, and the night mode cycles its four values the same way
* The group editor's front/landing pickers are the official full-page ActivityDialogPreference lists (auto selectors disabled); the advanced options of both the group editor and the route rule editor fold into the official expandableGroup with the animated header
* The profiles group tabs are ChipTabRow capsules; node rows carry the protocol as a TagView; the settings search keeps its committed queries in the official SearchHistory panel (persisted, clearable)
* Wide windows lay the home page out through the official ListDetailLayout (connection column beside the tools) instead of the hand-written two-column row
* About opens with the official AppInfoPreference header (icon, name, version with long-press copy); the per-app page's clipboard import/export are Paste/Copy circular icon buttons like the editors' top bars
#### 2.1.1-coui.5

* Home replicates the reference graph card: a 实时图表 section header, current rates left and Σ session totals right inside a padded 200dp card
* The connection control is a normal card at the bottom of the home list (no longer floating, home only): state / profile / latency on the left, a circular start-stop button on the right; tapping the card body still runs the latency test
* Fixed the sing-box dashboard rendering blank: the panel's html/body/#root height:100% chain resolved to 0 in the WebView, so the whole app had zero height — the page now pins the chain to the real viewport (re-applied on resize). The local API connection (url + secret) is seeded into the panel's own storage so it opens connected, stale service-worker precaches are cleared on open, unpacking moved off the main thread, the page loads once, and load failures show a retryable error instead of a blank page
* Route rule actions are semantic circular icon buttons (move up/down, edit, delete) and every editor's big Save/Apply pill is one unified circular Ok button (filled primary)
#### 2.1.1-coui.4

* Fixed the crash when editing a profile as JSON: the raw-JSON path ran its serialization on an unguarded GlobalScope coroutine, so an unparsable stored outbound threw and killed the process. It is guarded now, and the editor is a Compose in-page multi-line JSON view with schema validation and save-anyway, replacing the View activity jump
* The connection control is a floating capsule above the tab bar on every tab: switch, current profile and latency; tapping outside the switch URL-tests the selected profile (or the running connection when connected), so latency works without connecting first
* Home shows the live graphs directly in a 200dp card (tap for the detail page); the status and upload/download cards and the Disconnect row are gone, and the tools grid is 日志 / 仪表盘 / 诊断
* 配置 and 订阅 move their list actions into the top-right ＋ menu (imports, scan, update subscription, test all / add subscription, new group, update all); the group editor keeps only Delete and Save, with a save/discard/cancel prompt on back
* The rule editor opens a rule-set picker listing the bundled catalog with search and an update action when empty, instead of a plain text field
* List settings accept newlines: the dialogs use a multi-line COUI TextField, and LIST_TEXT rows save through the string-list path so the values round-trip
* Profile rows refresh their latency when a test session reports results (:bg writes the DAO without bumping the Compose data version)
#### 2.1.1-coui.3

* Settings semantics aligned with the upstream screens: a row-type registry drives multi-select (JSON string sets, notification actions capped at three), DNS server lists, the URL-test dialog (url + concurrency + timeout), JSON editors and numeric validation, with dependency gating
* The `persistent="false"` rows now write the settings the core reads: LAN access, private-range bypass, and the sign-encoded auto-update intervals and API ports (negative keeps the magnitude while off). They previously wrote keys nothing read
* Restored the dead action rows (default private ranges / tun addresses, current routing profile) and the notification / profile-list settings that had no COUI entry
* Per-app proxy rewritten in Compose + COUI (search, system apps, proxy/bypass mode, clipboard import/export, auto-select) and reachable from TUN settings
* Group editor, routing profile + full-field rule editor, protocol editor menu actions (remove / move / shortcut / edit as JSON) and WebDAV settings (config, test, cloud backup restore) are Compose + COUI; no View editor is launched
* Fixed the settings XML parser merging a category into the following toggle section, which hid the rule editor's whole Match category and the group editor's advanced rows
* Profile and routing-profile rows gained an edit action; the selected row previously did nothing
* UI structure: four tabs (Home / Profiles / Subscriptions / Settings) in a floating COUI capsule driven by a pager, Mishka-style home card flow, grouped settings with the global search, subscriptions listing all groups in two sections, and a side rail with two-column home on wide screens
* Pruned duplicate and unreachable settings entries and four unreferenced menus; no new UI library was added
#### 2.1.1-coui.2

* Protocol editors rewritten in Compose + COUI for all concrete outbound types (27), reusing the upstream PreferenceBinding definitions and Validate; Shadowsocks and VMess save paths verified on emulator
* Deleted the unreachable View navigation shells (groups / route / settings host / dashboard / tools / logs / graphs / about); the COUI Compose shell owns navigation
* Core snackbar / reload / backup-entry paths simplified for the Compose shell

#### 2.1.1-coui.1

* Whole UI replaced with COUI 17 (ColorOS) Compose: settings-home page with search capsule, connection card, grouped cards
* Profiles / groups / subscriptions pages; import from clipboard / URL / file; CameraX QR scanner
* All settings sub-screens rendered from the upstream preference XMLs bound to the configuration store
* Appearance: COUI scheme modes, Monet, material blur, language (zh/en only)
* Tools: live log tail with level chips, traffic sparklines, sing-box dashboard, diagnostics, update check against this fork
* Routing profiles, per-app proxy, backup & restore (SAF + WebDAV), about
* Protocol editors keep the proven upstream logic with a COUI-blue theme
* minSdk 33 (COUI material blur), arm64 release, package com.nb4a.throne.coui (coexists with upstream)

#### 2.1.1

* Add Use network gateway to SOCKS profiles **1**
* Add Bypass WARP as a routing rule outbound **2**
* Allow Xray configs as routing rule outbounds
* Import several files or zips at once and open .ovpn and .conf files with Throne
* Allow importing and moving profiles into subscription groups
* Accept .json rule-sets
* Add Traffic to Show in rows
* Show the node of WARP endpoints and filter the finder by node
* Retry the WARP endpoint finder with longer timeouts when it finds nothing
* Mark URL tests taken while the network was down as Unknown
* Improve the subscription card and allow hiding it
* Update sing-box
* Fix speed test upload showing -0.01Kbps through Xray profiles
* Fixes and Improvements

**1**:
Connects to the current network's gateway, e.g. a phone sharing its hotspot with Allow connections from the LAN on.

**2**:
Like Proxy, but skips WARP while it is on.

#### 2.1.0

* Add WARP endpoint finder **1**
* Add resolver scan for DNS tunnels **2**
* Add IP lists as a server address source **3**
* Add sign-in prompt for OpenVPN and OpenConnect **4**
* Add country filter to subscriptions **5**
* Rework the subscription card **6**
* Choose which test results a group shows and clear them by kind
* Add a list editor for DNS servers
* Simplify Auto Selector settings
* Reduce battery usage while the screen is off
* Remove Juicity
* Keep only the Persian, Russian and Simplified Chinese translations
* Update sing-box and Go
* Fix Use proxy requests going direct when the mixed inbound is disabled
* Fix WARP through an Xray VLESS profile dropping connections
* Fixes and Improvements

**1**:
In a WARP profile's editor, searches for an endpoint that works on your network.

**2**:
In a DNSTT, MasterDNS or XDNS profile's editor, scans an IP list for resolvers that relay the tunnel.

**3**:
IP lists are managed from the Routing menu. A profile can take its server address from one, e.g. a scan's results.

**4**:
A notification asks for the one-time password or other answer the server requests while connecting.

**5**:
Set Countries in the group's settings, e.g. HK,JP to keep only those or !RU to remove one.

**6**:
The card shows only the group name. Provider info and announcements moved to Subscription details, with a dot for a new announcement.

#### 2.0.7

* Add Service check **1**
* Add Route path lookup to routing profiles **2**
* Add priority tiers and learning from real connections to the Auto Selector **3**
* Add hop-by-hop chain testing and allow an Auto Selector as a chain hop
* Add profile pinning
* Add QR code sharing for multiple profiles
* Add QUIC Opener **4**
* Add TLS fragmentation for WARP registration
* Add basic subscription filters
* Allow multiple DNS servers, queried together
* Use MTU 1280 for WireGuard files without an MTU
* Improve XHTTP and Clash import compatibility
* Update sing-box and Xray
* Fix subscription traffic not showing without a total
* Fixes and Improvements

**1**:
Checks which AI, streaming and social services work through a profile and what kind of IP it exits from.

**2**:
Shows which rule and outbound an app, domain or IP would take.

**3**:
With Choose set to In priority order, the selector stays on the highest tier that has a working profile, e.g. a preferred group first and another as fallback.

**4**:
Helps HTTP/3 profiles (MASQUE, Hysteria2, TUIC) on networks that block QUIC by its first packet.

#### 2.0.6

* Add DNS tunnels: DNSTT/VayDNS, MasterDNS/StormDNS and XDNS **1**
* Add mKCP transport to Xray
* Add S3 storage to XDRIVE
* Improve WARP MASQUE over HTTP/3
* Update sing-box, Xray and Go
* Fix log export crashing in a loop
* Fixes and Improvements

**1**:
Refer to the [documentation](https://throneproj.github.io/advanced/dns_tunnels/) for more details.

#### 2.0.5

* Add per-group routing profiles **1**
* Add routing profile import from subscriptions **2**
* Add AmneziaWG mode to WARP
* Add compact profile rows and compact group cards **3**
* Add Allow apps to bypass VPN **4**
* Allow excluding countries in the Auto Selector **5**
* Start the Auto Selector as soon as enough profiles work
* Reconnect to the replacement when a subscription update removes the running profile **6**
* Add Clear test results and Clear traffic statistics to the profile menu
* Show Xray logs in the app log
* Fix Xray profiles stalling for about a minute after a network change
* Fix Xray XHTTP connection leak
* Fix connections not recovering after a network loss
* Fix AmneziaWG on devices with UDP GSO, again
* Fix the per-app proxy switch not turning off
* Fixes and Improvements

**1**:
A group can connect with its own routing profile instead of the one chosen in the Routing menu. Set it in the group's settings.

**2**:
A subscription that provides a routing profile (Happ format) can save it as its group's own routing profile on every update. Turn it on with Use the subscription's routing profile in the group's settings. DNS settings from the subscription are never used.

**3**:
Turn them on in Settings › Appearance. Compact rows show only the profile's name and latency; compact group cards show a usage bar and the time left instead of the subscription link and details.

**4**:
Off by default, in Settings › General. When on, apps that ask can connect outside the VPN, such as Google push notifications (FCM). An always-on VPN with Block connections without VPN ignores it.

**5**:
Put ! before a country code in Only countries to leave that country out, e.g. !RU uses every country but Russia.

**6**:
When an update replaces the running profile, Throne connects to the single new profile with the same name and type. If there is none, it stays stopped.

#### 2.0.4

* Add DNS settings to routing profiles **1**
* Add enable/disable toggle for route rules
* Extend the Multiplex preset and allow custom per-profile Multiplex settings **2**
* Update Xray and add XDRIVE transport **3**
* Share WebDAV backups with Throne desktop **4**
* Add Resolve domain to the profile menu and resolve through the core
* Improve performance with large profile lists, search, subscriptions and logs
* Make cloning a remote routing profile create a local copy **5**
* Move Speed test current connection to the stats bar's long-press menu
* Update sing-box
* Fix rule-set list crash on older devices
* Fix subscription updates failing while disconnected in Proxy mode
* Fix AmneziaWG on devices with UDP GSO
* Fix status bar exit country differing from the IP & country test
* Fixes and Improvements

**1**:
A routing profile can use its own remote and direct DNS servers instead of the ones in Settings › DNS.

**2**:
Multiplex in a profile is now Keep default, On, Off or Custom. Custom gives the profile its own mode (max streams or max connections), padding and TCP Brutal speeds. Xray Multiplex adds max connections, XUDP concurrency and UDP/443 handling.

**3**:
For security reasons, XDRIVE profiles have no share link; import the server's JSON configuration instead.

**4**:
WebDAV backups now use the same backup list as Throne desktop, so backups from all your devices show up together with their device, platform, app version and contents. Backups can be deleted from the list, downloads are checked against it, and each device can be given a name in WebDAV settings.

**5**:
Every update of a remote routing profile replaces its rules, so edits made to it are lost. Its clone is a local copy that is never updated and keeps your edits.

#### 2.0.3

* Add multi-group Auto Selector **1**
* Add input validation to editors and imports **2**
* Add live graphs
* Add core performance profiling in Settings › Diagnostics
* Add log filter
* Add TLS and HTTP version settings for subscriptions
* Add per-subscription update interval
* Add persistent group sorting
* Add TLS fragment options to route rules
* Add cipher suites and the unsafe fingerprint
* Add AmneziaWG QUIC signature generator
* Allow customizing the exit country lookup **3**
* Keep route rules attached to subscription profiles after updates
* Remove Xray forced deprecations
* Fix Auto Selector with Xray profiles
* Fix subscription auto-update after reboot
* Fix subscription URLs with credentials
* Fix TUIC and Hysteria2 link import
* Fix dashboard on older WebView versions
* Fix WireGuard startup memory usage
* Fixes and Improvements

**1**:
An Auto Selector can now track several groups at once.

**2**:
Editors now point out invalid fields, and imports report what was skipped. Extra Core, Chain and Auto Selector profiles are no longer imported.

**3**:
The exit country lookup can be turned off or switched to another service in Settings › Testing.

#### 2.0.2

* Add sing-box dashboard, bundled and enabled by default **1**
* Add automatic Xray geo asset download (geoip.dat / geosite.dat)
* Add subscription info card to subscription groups
* Add include/exclude name filters to subscriptions
* Add network type (Wi-Fi / mobile data) and metered network conditions to route rules
* Add package name regex and "Unknown apps" to route rules
* Add exit IP and country to the status bar
* Add ECH support for Xray and `ech=` share links
* Add certificate SHA-256 pinning
* Allow connecting without rule-sets that could not be downloaded **2**
* Allow editing the running profile
* Allow changing the DNS inbound port
* Make the system HTTP proxy optional and off by default **3**
* Enforce go Tun stack **4**
* Skip unsupported nodes on import
* Fix URL test with Xray balancer configs
* Fix log level setting being ignored
* Fix ECH DNS loop
* Fix XHTTP/TLS share link import
* Fix IPv6 FakeIP range
* Log URL test errors
* Use a monochrome notification icon
* Fixes and Improvements

**1**:
The in-app Clash panel is replaced by the official sing-box dashboard, served by the core's sing-box API (Settings › Core). It ships with the app and opens from the side menu while connected.

**2**:
When a connection fails because remote rule-sets cannot be downloaded, Throne offers to connect without them. They are then downloaded through the proxy and kept for later connections.

**3**:
The local mixed inbound used to be set as the VPN's system HTTP proxy automatically. It is now a separate switch in Inbound settings, off by default, and unavailable while inbound authorization is on.

**4**:
As on desktop, the go Tun stack of sing-box replaces the system/gVisor stacks, giving better performance and fewer compatibility issues.

#### 2.0.1

* Fixed DNS issues and updated the Throne kernel. (Thanks @Mahdi-zarei)
* Completed i18n.
* Fixed some UI issues.

#### 2.0.0

**ThroneForAndroid v2.0.0 — A New Chapter 🚀**

We are thrilled to announce **v2.0.0**, a milestone release that brings a fundamental architectural shift and deep convergence with the **Throne Desktop** ecosystem.

By transitioning to the unified `throneproj/sing-box` core, this version addresses long-standing legacy limitations, resolves numerous open feature requests, and paves the way for seamless cross-platform feature parity.

**🌟 What's New & Major Highlights**

**1. Architectural Evolution: Core Convergence**
* **Unified Core Logic:** Ported core features directly from Throne Desktop, including embedded Xray support, native speed testing (`urlTest`), and advanced protocol routing.
* **Streamlined Migration:** Re-implemented data nodes and parsing logic to align with Throne Desktop, paving the way for smooth profile import/export between devices.

**2. Cleaner Architecture & Feature Deprecations**
* **Plugin System Removal:** Legacy NekoBox plugins have been officially deprecated and removed. With our comprehensive built-in core capabilities, external plugins are no longer necessary, drastically reducing maintenance overhead and improving security.

**3. Android-Native Enhancements**
* Maintained Android-exclusive workflow essentials such as **Per-App Proxy / Bypass Rules**.
* Preserved the intuitive mobile UI while running a desktop-grade networking engine under the hood.

**⚠️ Important Breaking Changes & Migration Notes**

* **New Signing Key & Package Conflict:** Starting with v2.0.0, release APKs are signed with a new signing key to mark a clean separation from pre-v2 builds. Since the package name remains `com.nb4a.throne`, installing v2.0.0 directly over a pre-v2 release will trigger a signature conflict error. **You must uninstall the older release before installing v2.0.0.**
* **Dual Installation & Migration Tip:** If you need to keep your old configuration accessible side-by-side during the migration, the legacy preview debug builds do **not** conflict with the new release key. You can download the last legacy debug APK from [GitHub Actions Run #34730820603](https://github.com/throneproj/ThroneForAndroid/actions/runs/34730820603) to run both versions simultaneously and export your profile details.
* **Config Reset:** Due to sweeping changes in config parsing and node structures, legacy local configurations will not auto-migrate. Please re-import your subscription/profiles upon upgrading.
* **Network Stack Recommendation:** System stack (LWIP/System) is currently undergoing refinement. We strongly recommend using **`gvisor`** as your primary TUN network stack in this release for optimal stability.

**Acknowledgments**

A massive thank you to all contributors and community members for testing, reporting issues, and helping us shape the future of **ThroneForAndroid**!

#### 1.6.4

* 手动颜色主题加入了纯白/暗夜模式，并兼容OLED开关开启纯黑版本
* 主题修改即时生效
* 支持订阅并发更新
* 合并了Own v2.6.0中IPv6等多项修复性改进

#### 1.6.3

* 增加了`OLED暗色模式`
* **尝试**吸纳了[OwnBox v2.5.0](https://github.com/Own716/OwnBoxForAndroid)中对Snell、TLS分片、Hysteria等多项修复性改进

T4A更新至此，已经积累了大量改动。为了确保不因为配置残留导致的异常，本次更新上移了软件版本号。
这意味着：
* 更新后你的订阅和规则会丢失，请**提前导出备份文件**！
* 退回老版本必须卸载重装。

#### 1.6.2

* 修复了关于页URL问题

#### 1.6.1

* **加入了`XHTTP`支持**
* 加入了`自定义图标`功能 **1**
* 修复了切换UI有概率闪退的bug
* 调整了UI细节
* 调整了副版本命名格式：`pc[当前对齐的Throne版本号]-[基于此第几次修改]`

**1**:
受限于Android应用规范，图标替换以创建快捷方式的方式实现。

#### 1.5.11

* 改进了`授权协议`的UI
* 此release标志着新Action工作流运行成功

#### 1.5.10

* 修复了`链式代理`相关的节点切换导致的闪退问题
* 修复了关于页的UI逻辑问题
* 规范LICENSE为`GPL v3.0`正文本身
* 完善了日志记录

🎉ThroneForAndroid（T4A）已正式转移至 `throneproj` 组织名下！ 🚀

即日起，T4A 将作为 Throne 生态的官方 Android 客户端 开展后续迭代。我们将与桌面端进一步紧密协同，持续推进跨平台功能对齐与优化，为大家带来更加统一、丝滑的使用体验。特别感谢 Throne 开发组与社区每一位小伙伴的支持！

#### 1.5.9

* 同步了Throne v1.2.4的`URL 测速`解决方案
* 移除了TCPing和ICMPing代码残留

#### 1.5.8

* 修复了路由资源更新toast不显示的问题
* 改进了OpenSpec执行效率

#### 1.5.7

* 新增了WireGuard协议支持

#### 1.5.6

* 优化了 `扫描二维码` 页面布局，加入了从相册导入的功能。

#### 1.5.2

* **尝试**修复了数据/WiFi切换导致的界面卡顿问题

#### 1.5.1

* 增强了日志记录，方便后继debug
* 完善了singbox内核CI/CD构建

#### 1.5.0

* 备份工具加入了**从Throne电脑版导入**选项，初步兼容Throne v1.2.3的`.thrbackup`格式
* 优化了默认的`屏蔽 QUIC`规则，使其更精确
* 修复了备份页的文字UI细节

#### 1.4.12

* 更新内核到singbox v1.13.16，对齐Throne v1.2.3

#### 1.4.11

* 优化了代码，缓解了订阅自动更新失败的问题
* 进一步清理了移植官核的残留冲突代码
* **尝试**增强了长时间使用的稳定性

#### 1.4.9

* 重构了`URL Test`相关代码，改善了部分订阅中的异常问题。

#### 1.4.8

* 改进了关于`URL Test`的日志保留
* 进一步优化了`URL Test`实现
* **尝试**修复有些订阅会更新失败问题

#### 1.4.7

优化了HTTP代理逻辑，向Throne对齐：
* `禁用混合入栈`就是纯TUN
* 关闭`禁用混合入栈`时就是`127.0.0.1`可连接的
* 允许用户自行设置账密

#### 1.4.6

* 修复了`日志级别`失控的问题

#### 1.4.5

* 解决了`URL Test`闪退的问题

#### 1.4.3

Throne for Android（T4A）从今日起使用sing-box官方内核！

* **大量重构**了内核接驳代码，切换到了Throne同款的sing-box v1.13.15
* 解决了原neko魔改内核导致的dns路由泄露问题
* **暂时**移除了官核没有的并发拨号功能
* **疑似**加入了双网络加速功能
* sniff方式同步sing-box最新版：`探测结果用于目标地址`已废弃
* 路由规则兼容Throne系命名（如`geosite-cn`）
* 简化版本号命名方式

#### 1.4.2-m20-16

* 为预览版提示加入`不再显示`功能

#### 1.4.2-m20-15

* 重构了订阅解析，支持sing-box系订阅加载 **1**
* 调整了默认UA，默认请求Singbox系订阅

**1**:
由于个人订阅节点种类有限，此次改动在一大半的节点种类上尚未经过测试，有bug请及时反馈！

#### 1.4.2-m20-14

* **加入了`禁用混合入站`功能**，Throne同款
* 修复了版本更新检查异常
* 疑似修复了订阅自动更新失效 **1**
* 修复了按键导航栏在某些取色下会不恰当变黑的问题

**1**:
长期稳定性需要大家众测一下，如果稳定没问题请在下方点点赞，谢谢！

#### 1.4.2-m20-10

* 重构HTTP后端，兼容HTTP/2节点

#### 1.4.2-mod-20

本分支正式以Throne for Android命名！

* 同步了Throne的名字和logo
* 合入上游1.4.2-mod-20的UI改进
* 移除了关于页非必要的内容

#### 1.4.2-m20-9

* 调整版本号格式，方便独立feat迭代
* 修复了“路由”和“规则”页在启用SagerNet底栏时挡住最下方内容的问题

#### 1.4.2-mod-19

* 加入了Android 12+的系统主题色同步功能
* 合并上游rules解决方案（2026.07.26）
