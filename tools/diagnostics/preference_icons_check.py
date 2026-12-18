#!/usr/bin/env python3
"""Preference icon regression check for ThroneForAndroid.

Read-only checks against app/src/main/res:
  - every preference row in the 30 preference XMLs has an app:icon
  - every app:icon is a @drawable/lucide_* resource whose drawable file exists
  - every lucide_*.xml under res/drawable is referenced by at least one preference row
  - generated Lucide vectors keep the untinted stroke style (24dp/24 viewport, stroke 2,
    no android:tint, round caps/joins, ?attr/colorControlNormal)

Run from the repository root:
    python3 tools/diagnostics/preference_icons_check.py

Exit code 0 when the icon set is consistent, 1 when any issue is found.
"""

from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
RES_DIR = REPO_ROOT / "app" / "src" / "main" / "res"
XML_DIR = RES_DIR / "xml"
DRAWABLE_DIR = RES_DIR / "drawable"

APP_NS = "http://schemas.android.com/apk/res-auto"
ANDROID_NS = "http://schemas.android.com/apk/res/android"
APP_ICON = f"{{{APP_NS}}}icon"
ANDROID_TINT = f"{{{ANDROID_NS}}}tint"
ANDROID_PATH_DATA = f"{{{ANDROID_NS}}}pathData"
ANDROID_STROKE_COLOR = f"{{{ANDROID_NS}}}strokeColor"
ANDROID_FILL_COLOR = f"{{{ANDROID_NS}}}fillColor"
ANDROID_STROKE_WIDTH = f"{{{ANDROID_NS}}}strokeWidth"
ANDROID_STROKE_CAP = f"{{{ANDROID_NS}}}strokeLineCap"
ANDROID_STROKE_JOIN = f"{{{ANDROID_NS}}}strokeLineJoin"
ANDROID_WIDTH = f"{{{ANDROID_NS}}}width"
ANDROID_HEIGHT = f"{{{ANDROID_NS}}}height"
ANDROID_VIEWPORT_WIDTH = f"{{{ANDROID_NS}}}viewportWidth"
ANDROID_VIEWPORT_HEIGHT = f"{{{ANDROID_NS}}}viewportHeight"

NON_ROW_TAGS = {"PreferenceScreen", "PreferenceCategory"}
EXPECTED_COLOR = "?attr/colorControlNormal"


def local_name(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def preference_files() -> list[Path]:
    return sorted(
        list(XML_DIR.glob("*preferences.xml")) + list(XML_DIR.glob("settings_*.xml"))
    )


def check_lucide_drawable(path: Path, issues: list[str]) -> None:
    rel = path.relative_to(REPO_ROOT)
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as exc:
        issues.append(f"{rel}: XML parse error: {exc}")
        return
    if local_name(root.tag) != "vector":
        issues.append(f"{rel}: root is {local_name(root.tag)}, expected vector")
        return
    if root.get(ANDROID_WIDTH) != "24dp" or root.get(ANDROID_HEIGHT) != "24dp":
        issues.append(f"{rel}: expected 24dp x 24dp")
    if root.get(ANDROID_VIEWPORT_WIDTH) != "24" or root.get(ANDROID_VIEWPORT_HEIGHT) != "24":
        issues.append(f"{rel}: expected viewport 24 x 24")
    if root.get(ANDROID_TINT) is not None:
        issues.append(f"{rel}: android:tint must not be set")
    paths = [el for el in root if local_name(el.tag) == "path"]
    if not paths:
        issues.append(f"{rel}: no <path> elements")
    for index, el in enumerate(paths):
        prefix = f"{rel} path[{index}]"
        if not el.get(ANDROID_PATH_DATA):
            issues.append(f"{prefix}: missing pathData")
        if el.get(ANDROID_STROKE_WIDTH) != "2":
            issues.append(f"{prefix}: expected strokeWidth=2")
        if el.get(ANDROID_STROKE_CAP) != "round":
            issues.append(f"{prefix}: expected strokeLineCap=round")
        if el.get(ANDROID_STROKE_JOIN) != "round":
            issues.append(f"{prefix}: expected strokeLineJoin=round")
        if el.get(ANDROID_STROKE_COLOR) != EXPECTED_COLOR:
            issues.append(f"{prefix}: strokeColor must be {EXPECTED_COLOR}, got {el.get(ANDROID_STROKE_COLOR)!r}")
        fill = el.get(ANDROID_FILL_COLOR)
        if fill not in ("@android:color/transparent", EXPECTED_COLOR):
            issues.append(f"{prefix}: fillColor must be transparent or {EXPECTED_COLOR}, got {fill!r}")


def main() -> int:
    issues: list[str] = []
    files = preference_files()
    if not files:
        print(f"FAIL: no preference XML files under {XML_DIR}")
        return 1

    total_rows = 0
    referenced: set[str] = set()
    rows_without_icon: list[str] = []
    bad_refs: list[str] = []

    for path in files:
        rel = path.relative_to(REPO_ROOT)
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as exc:
            issues.append(f"{rel}: XML parse error: {exc}")
            continue
        for el in root.iter():
            tag = local_name(el.tag)
            if tag in NON_ROW_TAGS:
                continue
            total_rows += 1
            key = el.get(f"{{{APP_NS}}}key") or "(no key)"
            icon = el.get(APP_ICON)
            if not icon:
                rows_without_icon.append(f"{rel.name}:{key}")
                continue
            if not icon.startswith("@drawable/lucide_"):
                bad_refs.append(f"{rel.name}:{key}: {icon} (expected @drawable/lucide_*)")
                continue
            name = icon.split("/", 1)[1]
            referenced.add(name)
            drawable = DRAWABLE_DIR / f"{name}.xml"
            if not drawable.exists():
                bad_refs.append(f"{rel.name}:{key}: missing {drawable.relative_to(REPO_ROOT)}")

    lucide_files = sorted(DRAWABLE_DIR.glob("lucide_*.xml"))
    available = {path.stem for path in lucide_files}
    unused = sorted(available - referenced)

    for item in rows_without_icon:
        issues.append(f"preference row without app:icon: {item}")
    for item in bad_refs:
        issues.append(f"invalid preference icon: {item}")
    for name in unused:
        issues.append(f"unused Lucide drawable: res/drawable/{name}.xml")
    for path in lucide_files:
        check_lucide_drawable(path, issues)

    print(
        f"checked {len(files)} preference XMLs, {total_rows} rows, "
        f"{len(referenced)} referenced Lucide icons, {len(lucide_files)} drawable files"
    )
    if issues:
        for issue in issues:
            print(f"FAIL: {issue}")
        print(f"{len(issues)} icon issue(s) found")
        return 1
    print("OK: preference icons are complete and untinted")
    return 0


if __name__ == "__main__":
    sys.exit(main())
