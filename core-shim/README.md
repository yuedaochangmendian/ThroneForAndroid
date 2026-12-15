# core-shim

Throne 移动层兼容 shim：保留 `io.throneproj.mobile.*` JNI 面，底层换用 MiChongs/sing-box fork。

## 来源

- 上游基线：`throneproj/Throne@8255e92e`（`core/mobile` 26 个 Go 文件）
- 目标 fork：`MiChongs/sing-box` 分支 `xiaobaf14g-testing`
- 本目录保留 19 个 mobile 文件（其中 5 个改写去 xray），不移植 7 个：
  `xray.go`、`scan.go`、`warp.go`、`resolve.go`、`amnezia.go`、`vpnauth.go`、`autoselector.go`

## 叠加规则

CI 检出 fork 后执行 `bash core-shim/apply.sh "$THRONE_DIR"`：
- `mobile/`、`internal/`、`cmd/` → `$THRONE_DIR/core/`
- `script/` → `$THRONE_DIR/script/`
- `go.mod` → `$THRONE_DIR/core/go.mod`（嵌套 module，`replace github.com/sagernet/sing-box => ../`）

本变更不含 fork 树覆盖文件（overlay）。若后续引入，须同样置于 `core-shim/` 下。

## 构建

- `script/build_android.sh`：gomobile bind，默认 `-target android/arm64`；
  `THRONE_VERIFY_ABI=x86_64` 时同一 AAR 用 `-target android/arm64,android/amd64`
- TAGS：去掉 `with_openvpn`/`with_openconnect`，加入 `with_xhttp`
- `script/gen_schema.sh`：schema 生成

## 已删除的能力

- xray 整族（xrayVersion、checkXrayConfig、XrayConfig 字段等）
- scan / WARP 注册 / QUIC 签名 / resolveDomains
- OpenVPN / OpenConnect / Mieru / TrustTunnel / Dnstt / MasterDns
- AutoSelector / setScreenOff
- 测速（startSpeedTest / querySpeedTest）
- connect-only（AddVPNEndpointTag / OnVPNStatus）
