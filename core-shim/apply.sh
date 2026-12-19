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

# Overlay go.mod (nested module). The fork root go.mod carries the full dependency graph and the replace
# directives (sing → reF1nd, cronet-go → MiChongs, ...); derive the nested module from it: module path
# ThroneCore, an explicit sing-box require + local replace, and gomobile v0.1.13 (the version CI installs).
# Go needs all transitively imported modules listed in the main module's go.mod, so a minimal hand-written
# file triggers "updates to go.mod needed" during gomobile bind.
awk '
  /^module / { print "module ThroneCore"; next }
  /^require \(/ && !inserted {
    print
    print "\tgithub.com/sagernet/sing-box v1.15.0-beta.1"
    inserted = 1
    next
  }
  {
    gsub(/github\.com\/sagernet\/gomobile v0\.1\.12/, "github.com/sagernet/gomobile v0.1.13")
    print
  }
' "$THRONE_DIR/go.mod" > "$THRONE_DIR/core/go.mod"
# Newer fork revisions no longer list gomobile in their root go.mod (it was only for mobile builds);
# core/mobile pins it here and gomobile bind needs the package in the nested module's graph.
if ! grep -Eq '^[[:space:]]*github\.com/sagernet/gomobile([[:space:]]|$)' "$THRONE_DIR/core/go.mod"; then
  awk '
    /^require \(/ && !inserted {
      print
      print "\tgithub.com/sagernet/gomobile v0.1.13"
      inserted = 1
      next
    }
    { print }
  ' "$THRONE_DIR/core/go.mod" > "$THRONE_DIR/core/go.mod.tmp"
  mv "$THRONE_DIR/core/go.mod.tmp" "$THRONE_DIR/core/go.mod"
fi
if ! grep -q '^replace github.com/sagernet/sing-box ' "$THRONE_DIR/core/go.mod"; then
  printf '\nreplace github.com/sagernet/sing-box => ../\n' >> "$THRONE_DIR/core/go.mod"
fi
cp "$THRONE_DIR/go.sum" "$THRONE_DIR/core/go.sum"
# gomobile v0.1.13 needs its sums in the main module's go.sum (the fork may still pin v0.1.12).
if ! grep -q '^github.com/sagernet/gomobile v0.1.13 ' "$THRONE_DIR/core/go.sum"; then
  cat >> "$THRONE_DIR/core/go.sum" <<'SUMS'
github.com/sagernet/gomobile v0.1.13 h1:foTOGKJetah9VwaJl1XJx5TswIAVg8NfYmHOhrOc95I=
github.com/sagernet/gomobile v0.1.13/go.mod h1:A8l3FlHi2D/+mfcd4HHvk5DGFPW/ShFb9jHP5VmSiDY=
SUMS
fi

echo "core-shim applied to $THRONE_DIR"
