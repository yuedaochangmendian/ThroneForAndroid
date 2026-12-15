#!/bin/bash
# apply.sh — overlay core-shim onto the checked-out fork tree.
# Usage: bash core-shim/apply.sh "$THRONE_DIR"
# Copies mobile/, internal/, cmd/ into $THRONE_DIR/core/ and scripts into $THRONE_DIR/script/.
set -euo pipefail

THRONE_DIR="${1:?usage: apply.sh <throne-dir>}"
SHIM_DIR="$(cd "$(dirname "$0")" && pwd)"

# The fork tree is the sing-box module root and has no core/ directory of its own: create it.
mkdir -p "$THRONE_DIR/core"

# Overlay Go sources
for dir in mobile internal cmd; do
  if [ -d "$SHIM_DIR/$dir" ]; then
    mkdir -p "$THRONE_DIR/core/$dir"
    cp -a "$SHIM_DIR/$dir/." "$THRONE_DIR/core/$dir/"
  fi
done

# Overlay build scripts
if [ -d "$SHIM_DIR/script" ]; then
  mkdir -p "$THRONE_DIR/script"
  cp -a "$SHIM_DIR/script/." "$THRONE_DIR/script/"
fi

# Overlay go.mod (nested module). Replace directives only apply in the main module, so ThroneCore's go.mod
# must carry the fork's own replaces (sing → reF1nd, cronet-go → MiChongs, ...) and the fork's go.sum, or
# the dependencies resolve to versions the fork does not build against.
cp "$SHIM_DIR/go.mod" "$THRONE_DIR/core/go.mod"
if grep -q '^replace' "$THRONE_DIR/go.mod"; then
  {
    echo
    echo "// Copied from ../go.mod at apply time."
    sed -n '/^replace/,$p' "$THRONE_DIR/go.mod"
  } >> "$THRONE_DIR/core/go.mod"
fi
cp "$THRONE_DIR/go.sum" "$THRONE_DIR/core/go.sum"

echo "core-shim applied to $THRONE_DIR"
