#!/bin/bash
# Regenerates the sing-box schema from the fork pinned in core/go.mod using the Android build tags.
set -e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
TAGS=$(sed -n 's/^TAGS="\(.*\)"$/\1/p' "$SCRIPT_DIR/build_android.sh")
test -n "$TAGS"
[[ "$(go env GOOS)" == "windows" ]] && TAGS+=",with_purego"

cd "$SCRIPT_DIR/.."
OUT="${1:-$PWD/res/schema/sing-box.json}"
mkdir -p "$(dirname "$OUT")"

pushd core
CGO_ENABLED=0 go run -trimpath -ldflags=-checklinkname=0 -tags "$TAGS" ./cmd/schemagen -o "$OUT"
popd

echo "wrote $OUT"
