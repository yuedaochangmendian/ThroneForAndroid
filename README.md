<div align="center">

<img src=".github/images/logo.png" width="128" alt="Throne logo">

# Throne for Android (COUI)

**Android proxy client for the [MiChongs/sing-box](https://github.com/MiChongs/sing-box) fork, with a COUI (ColorOS 17) Compose UI**

[![Release](https://img.shields.io/github/v/release/yuedaochangmendian/ThroneForAndroid?style=flat-square&label=release&color=2F80ED)](https://github.com/yuedaochangmendian/ThroneForAndroid/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/yuedaochangmendian/ThroneForAndroid/total?style=flat-square&logo=github&label=downloads)](https://github.com/yuedaochangmendian/ThroneForAndroid/releases)
[![Stars](https://img.shields.io/github/stars/yuedaochangmendian/ThroneForAndroid?style=flat-square&logo=github&label=stars)](https://github.com/yuedaochangmendian/ThroneForAndroid/stargazers)
[![License](https://img.shields.io/github/license/yuedaochangmendian/ThroneForAndroid?style=flat-square&color=6E7781)](LICENSE)

</div>

This repository is the COUI fork maintained at
[yuedaochangmendian/ThroneForAndroid](https://github.com/yuedaochangmendian/ThroneForAndroid). The upstream project is
[throneproj/ThroneForAndroid](https://github.com/throneproj/ThroneForAndroid). This fork replaces the core with
MiChongs/sing-box and the UI with Compose + the
[suqi8 COUI 2.2.0 toolkit](https://suqi8.github.io/coui/).

## Installation

- The release package is **`com.nb4a.throne.coui`**, so it installs alongside upstream Throne and keeps its own data.
  Preview builds use the separate package **`com.nb4a.throne.debug`**.
- Release APKs are built for **arm64-v8a only** and are on
  [GitHub Releases](https://github.com/yuedaochangmendian/ThroneForAndroid/releases), together with `SHA256SUMS`.
  x86_64 builds are verification-only and are not published.
- The app requires **Android 13 (API 33) or newer** (`minSdk 33`), including Android TV. Android 7.0 (API 24) is no
  longer supported.
- This fork uses the **`2.1.1-coui.N`** version line (for example `v2.1.1-coui.19`). Stable releases are tagged
  `v<VERSION_NAME>` and carry `throne-update.json` for the in-app updater. Preview builds are named
  `<base>-pre.<build>` and are uploaded as workflow artifacts only; they are not published as Releases.
- Release APKs are signed with the fork's CI release key. A build signed with a different key (upstream, an older
  fork build, or a debug build) cannot be installed over the same package name; export a `.thrbackup` backup,
  uninstall the old app, then install and restore. Debug previews (`com.nb4a.throne.debug`) can coexist with a stable
  release.

## UI

The whole app UI is Compose + COUI 2.2.0 (ColorOS 17 style): a floating COUI navigation capsule with Home / Profiles /
Subscriptions / Settings tabs, a navigation rail on wide windows, COUI cards, dialogs, preference rows and swipe
actions, with light/dark themes that follow the system. The legacy View screens are no longer the main UI.

## Repository and app structure

- `app/`: the single `:app` Android module (Compose + COUI UI, service, database, outbound, routing and root layers).
  Compose sources use one namespace, `io.nekohasekai.sagernet`:
  - `coui/`: entry and navigation (`MainActivity`, `MainShell`, `Route`);
  - `coui/ui/`: shared components, theme, dialogs and list rows;
  - `coui/page/`: navigable pages and page-level dialogs;
  - `coui/state/`: service bridge, UI state, settings and restore coordinators;
  - `matsuri/` and `ui/`: compatibility sources and legacy View layer; `matsuri/` carries the code
    migrated from the upstream `moe.matsuri.nb4a` namespace;
  - components adapted from compose-coui-ui/ColorOS use the `Coui` prefix (for example
    `CouiHomeOutline` in `coui/ui/CouiNavIcons.kt`);
  - `bg/`, `database/`, `outbound/`, `route/`, `root/`, `group/`, `scan/`, `update/`, `utils/`, `ktx/`,
    `validation/`, `widget/`, `appwidget/`, `aidl/`: their named responsibilities.
- `core-shim/`: Go core overlay and root-helper sources applied over the MiChongs/sing-box fork at CI build time.
- `buildScript/`, `buildSrc/`: build helpers, release asset collection and release notes extraction.
- `gradle/`, `*.gradle.kts`: Gradle Wrapper and build configuration.
- `.github/`: CI workflows (`aar.yml`, `preview.yml`, `release.yml`) and composite actions.
- `openspec/`: the single source of current project specifications and change history.
- `tools/diagnostics/`: repository maintenance scripts.
- `docs/design/`: historical design, research and verification evidence (see `docs/README.md`); local `dist/` and
  `verify/` staging/verification output is ignored and not checked in.

## Supported protocols

- SOCKS (SOCKS4/4a/5)
- HTTP(S)
- Shadowsocks
- Trojan
- VMess
- VLESS
- TUIC
- Hysteria / Hysteria2
- AnyTLS
- Snell
- NaiveProxy
- ShadowTLS
- WireGuard / AmneziaWG
- MASQUE
- SSH
- Direct
- Custom Outbound (sing-box outbound JSON)
- Custom Config (sing-box full config JSON)
- Chaining outbounds

Removed with the MiChongs/sing-box core switch (2.1.1-coui.12): the Xray family (Xray VLESS profiles and Custom Xray
outbounds / full configs), OpenVPN, OpenConnect, Mieru, TrustTunnel, DNSTT / VayDNS, MasterDNS, AutoSelector, WARP
registration and endpoint finder, scan tools, subscription domain resolution and the speed test. Existing unsupported
profiles are backed up and removed on the first launch after upgrading; see the `2.1.1-coui.12` entry in
[CHANGELOG.md](CHANGELOG.md) for the upgrade and backup details.

## Root capabilities (experimental)

Settings → **Root capabilities** offers three opt-in, default-off features:

- **Global HTTP proxy**: sets Android's global `http_proxy` to the mixed inbound through root `su` or Shizuku `rish`, and restores the previous value when the connection stops. Because Android's global setting is device-wide, it refuses to start while the Apps VPN mode per-app list, an HTTP proxy bypass list or independent eBPF mode is set (those cannot be scoped globally); its state is written before the system setting so a crash cannot leave an untracked proxy behind. The connection that applied it holds a lock for as long as it owns the setting, so only one connection can use it and a startup recovery restores what a stopped or killed connection left behind (never an active one).
- **TUN auto_redirect**: requires VPN mode and real root (`su`, uid 0); a separate uid 0 helper installs the netfilter redirection rules. The Apps VPN mode include/exclude package lists are resolved to UIDs across Android users and passed to the helper too, so per-app routing works the same as with the VpnService path. A helper that dies without cleaning up (kill, OOM, panic) stops the connection and a short-lived cleanup helper removes the rules it left in the kernel.
- **Independent eBPF mode**: requires real root and a compatible kernel (eBPF/cgroup v2 and SELinux allowance); the normal core stays proxy-only and a uid 0 helper runs the eBPF inbound. It cannot be combined with the global HTTP proxy. A helper that does not exit when its stdin is closed is killed through root by the command-line marker of its start.

`rish`/Shizuku only works for the global HTTP proxy; `auto_redirect` and eBPF require uid 0. These modes are experimental and have not been validated on every device. Independent eBPF mode requires Android's Always-on VPN for Throne to be turned off (the system would otherwise start `VpnService` instead of the proxy-only service). eBPF mode mirrors the **Apps VPN mode** include/exclude package lists into its UID policy (resolved across users; packages sharing a UID are all included/excluded together and logged) and uses `respect_policy` DNS so apps kept outside the proxy retain direct network and DNS access. DNS queries from intercepted apps are forwarded to the core's local `dns-in` listener, so the full DNS policy applies (route-profile DNS, direct/remote servers, hosts/predefined rules, FakeIP, adblock and IPv6 handling); the helper always captures both IPv4 and IPv6 so IPv6 cannot leak around it, and with `vpn_ipv6` off the helper rejects non-DNS IPv6 traffic while the app core drops AAAA answers (DNS over IPv6 is still hijacked to the core); `disable_private_range_bypass` controls `bypass_private_address`, and removed private ranges are passed as `bypass_exclude` (custom ranges outside the built-in eBPF private table are reported rather than silently ignored). Because eBPF traffic reaches the core through SOCKS as one helper connection, route rules that depend on app/process, inbound, or source address/port identity cannot be evaluated for the original app: enabling eBPF mode fails explicitly with the offending rule names instead of routing them silently wrong. Root capabilities are not available with a custom full config (the generated mixed/dns-in inbounds and policies are bypassed there).

The Logs page can share/export the core log, previous session and app logcat; redaction follows the log export setting. The live graphs page shows proxy/direct traffic and the core process's CPU, RAM and connection counts. The chain proxy editor can test each hop without saving, and the profiles/route pages can refresh running rule-sets, clear traffic/test results (a synchronous service call with error reporting and a single database reset) and reset connections. The route tester can also set an inbound tag to exercise inbound-scoped rules. Custom full configs are passed to the core verbatim, so the generator's Apps VPN mode lists, TUN options and system HTTP proxy settings do not modify them; configure those inside the JSON instead.

## Subscription formats

Share links, sing-box JSON configs, v2rayN links, and limited Shadowsocks and Clash formats are supported.
Deeplinks follow the upstream format; see the [upstream documentation](https://throneproj.github.io/advanced/deeplinks/).

## Credits

- [MiChongs/sing-box](https://github.com/MiChongs/sing-box) (core fork)
- [suqi8 COUI](https://suqi8.github.io/coui/)
- [throneproj/ThroneForAndroid](https://github.com/throneproj/ThroneForAndroid) and
  [throneproj/Throne](https://github.com/throneproj/Throne)
- [SagerNet/sing-box](https://github.com/SagerNet/sing-box)
- [SagerNet/sing-box-dashboard](https://github.com/SagerNet/sing-box-dashboard)
- [MatsuriDayo/NekoBoxForAndroid](https://github.com/MatsuriDayo/NekoBoxForAndroid)
- [SagerNet/SagerNet](https://github.com/SagerNet/SagerNet)
- [shadowsocks/shadowsocks-android](https://github.com/shadowsocks/shadowsocks-android)
