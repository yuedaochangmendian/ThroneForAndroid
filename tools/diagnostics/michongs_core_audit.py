#!/usr/bin/env python3
"""Read-only audit of the Throne io.throneproj.mobile JNI surface and the xray deletion surface.

Usage (from the repository root):
    uv run tools/diagnostics/michongs_core_audit.py
    uv run tools/diagnostics/michongs_core_audit.py --json-out tmp/michongs_core_audit.json

Reads app/src only and never writes inside app/. Output is deterministic.
The repository root is derived from this file (parents[2]).
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP_SRC = ROOT / "app" / "src"

MOBILE_IMPORT = re.compile(r"^import\s+io\.throneproj\.mobile\.(\w+)(?:\s+as\s+(\w+))?")
MOBILE_REF = re.compile(r"\bMobile\.(\w+)")
XRAY = re.compile(r"xray", re.IGNORECASE)

# The 39 Mobile.* symbols, grouped as in docs/design/michongs-core-migration.md section 1.1.
MOBILE_GROUPS = {
    "生命周期": ["setup", "setLogSink", "newInstance", "version", "goVersion", "xrayVersion"],
    "延迟/测试": ["startURLTest", "stopTests", "startIPTest", "startServiceTest",
                  "startSpeedTest", "querySpeedTest", "parseServiceChecks"],
    "配置校验": ["checkConfig", "checkXrayConfig"],
    "路由测试": ["testRoute"],
    "扫描": ["scanProbe", "scanURLTest", "scanCheckNetwork", "queryScan", "stopScan"],
    "WARP/签名": ["warpRegister", "genQuicSignature"],
    "诊断": ["captureDiagnostics", "stopDiagnostics"],
    "日志级别常量": ["LogLevelTrace", "LogLevelWarn", "LogLevelPanic", "LogLevelFatal",
                    "LogLevelError", "LogLevelInfo", "LogLevelDebug"],
    "接口类型常量": ["InterfaceTypeWIFI", "InterfaceTypeCellular", "InterfaceTypeEthernet", "InterfaceTypeOther"],
    "杂项": ["setScreenOff", "resolveDomains", "DNSModeDisabled"],
}

# Candidates whose file name says xray and whose code serves only the xray feature family.
PURE_XRAY_BASENAMES = {
    "XrayStreamSetting.kt", "XrayVless.kt", "XrayVlessSettingsActivity.kt", "XrayUpgrade.kt",
    "XrayMultiplex.kt", "XrayGeoAssets.kt", "XrayGeoSettingsScreen.kt",
    "xray_vless_preferences.xml", "settings_xray_geo.xml",
}
# Xray-named, but referenced by non-xray protocol link parsers -> shared boundary, do not blind-delete.
SHARED_BASENAMES = {"XrayOnlyLinkKeys.kt"}
SHARED_REF = re.compile(r"reportXrayOnlyLinkKeys|XrayOnlyLinkLayer|XrayOnlyLinkResult")


def rel(p: Path) -> str:
    return p.relative_to(ROOT).as_posix()


def read_lines(p: Path) -> list[str]:
    return p.read_text(encoding="utf-8", errors="ignore").splitlines()


def scan_mobile() -> dict:
    kt = sorted(APP_SRC.rglob("*.kt"))
    import_lines = []
    import_files = set()
    distinct_types = set()
    aliased = 0
    for p in kt:
        for i, line in enumerate(read_lines(p), 1):
            m = MOBILE_IMPORT.match(line)
            if m:
                import_lines.append({"location": rel(p) + ":" + str(i), "text": line.strip()})
                import_files.add(rel(p))
                distinct_types.add(m.group(1))
                if m.group(2):
                    aliased += 1

    occurrences = []
    for p in kt:
        for i, line in enumerate(read_lines(p), 1):
            for m in MOBILE_REF.finditer(line):
                occurrences.append({"symbol": m.group(1), "location": rel(p) + ":" + str(i)})

    by_symbol: dict[str, list[str]] = {}
    for o in occurrences:
        by_symbol.setdefault(o["symbol"], []).append(o["location"])

    groups = []
    assigned = set()
    for name, symbols in MOBILE_GROUPS.items():
        rows = []
        for s in symbols:
            locs = by_symbol.get(s, [])
            rows.append({"symbol": s, "count": len(locs), "locations": locs})
            assigned.add(s)
        groups.append({"group": name, "symbols": rows, "occurrences": sum(r["count"] for r in rows)})
    unassigned = sorted(set(by_symbol) - assigned)

    locations = [o["location"] for o in occurrences]
    from collections import Counter
    dup = sorted({loc: n for loc, n in Counter(locations).items() if n > 1}.items())

    return {
        "scope": rel(APP_SRC),
        "import_lines": len(import_lines),
        "import_files": len(import_files),
        "distinct_import_types": len(distinct_types),
        "aliased_imports": aliased,
        "import_types": sorted(distinct_types),
        "mobile_symbols": len(by_symbol),
        "mobile_occurrences": len(occurrences),
        "mobile_distinct_locations": len(set(locations)),
        "duplicate_occurrence_lines": [{"location": k, "count": n} for k, n in dup],
        "groups": groups,
        "unassigned_symbols": unassigned,
    }


def scan_xray() -> dict:
    rows = []
    for p in sorted(APP_SRC.rglob("*")):
        if not p.is_file():
            continue
        n = sum(1 for line in read_lines(p) if XRAY.search(line))
        if n:
            name = p.name
            if name in PURE_XRAY_BASENAMES:
                cat = "pure_xray_candidate"
            elif name in SHARED_BASENAMES:
                cat = "shared_boundary"
            else:
                cat = "mixed"
            rows.append({"path": rel(p), "lines": n, "category": cat})
    rows.sort(key=lambda r: (-r["lines"], r["path"]))
    categories = {}
    for r in rows:
        c = categories.setdefault(r["category"], {"files": 0, "lines": 0})
        c["files"] += 1
        c["lines"] += r["lines"]

    shared_refs = sorted({rel(p) for p in APP_SRC.rglob("*.kt")
                         if p.name != "XrayOnlyLinkKeys.kt" and SHARED_REF.search(p.read_text(encoding="utf-8", errors="ignore"))})
    return {
        "scope": rel(APP_SRC),
        "total_files": len(rows),
        "total_lines": sum(r["lines"] for r in rows),
        "categories": categories,
        "top_files": rows[:30],
        "all_files": rows,
        "shared_boundary_refs": shared_refs,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--json-out", help="optional path to write the JSON result")
    args = parser.parse_args()

    result = {"mobile": scan_mobile(), "xray": scan_xray()}
    m, x = result["mobile"], result["xray"]
    print("michongs_core_audit (read-only, app/src)")
    print(f"mobile: {m['import_lines']} import lines / {m['import_files']} files; "
          f"{m['distinct_import_types']} distinct import types ({m['aliased_imports']} aliased); "
          f"{m['mobile_symbols']} Mobile.* symbols / {m['mobile_occurrences']} occurrences "
          f"({m['mobile_distinct_locations']} distinct file:line)")
    for g in m["groups"]:
        print(f"  {g['group']}: {len(g['symbols'])} symbols, {g['occurrences']} occurrences")
    if m["unassigned_symbols"]:
        print("  unassigned:", ", ".join(m["unassigned_symbols"]))
    print(f"xray: {x['total_lines']} lines / {x['total_files']} files")
    for cat, v in sorted(x["categories"].items()):
        print(f"  {cat}: {v['files']} files, {v['lines']} lines")
    print("  shared boundary refs:", ", ".join(x["shared_boundary_refs"]))
    print("--- JSON ---")
    text = json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True)
    print(text)
    if args.json_out:
        out = Path(args.json_out)
        if not out.is_absolute():
            out = ROOT / out
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(text + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
