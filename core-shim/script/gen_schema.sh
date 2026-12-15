#!/bin/bash
# Regenerates the sing-box schema from the fork pinned in core/go.mod.
set -e

TAGS="with_clash_api,with_quic,with_wireguard,with_utls,with_dhcp,with_tailscale,with_naive_outbound,with_xhttp,badlinkname,tfogo_checklinkname0"
[[ "$(go env GOOS)" == "windows" ]] && TAGS+=",with_purego"

cd "$(dirname "$0")/.."
OUT="${1:-$PWD/res/schema/sing-box.json}"
mkdir -p "$(dirname "$OUT")"

pushd core
CGO_ENABLED=0 go run -trimpath -ldflags=-checklinkname=0 -tags "$TAGS" ./cmd/schemagen -o "$OUT"
popd

echo "wrote $OUT"
