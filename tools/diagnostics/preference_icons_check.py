#!/usr/bin/env python3
"""Preference icon regression check for ThroneForAndroid.

The COUI settings pages no longer show per-row icons. This read-only check guards that:
  - no preference row in the 30 preference XMLs carries an app:icon / android:icon
  - no XML references a @drawable/lucide_* vector
  - no lucide_*.xml drawable files remain under res/drawable

Run from the repository root:
    python3 tools/diagnostics/preference_icons_check.py

Exit code 0 when the preference XMLs are icon-free, 1 when any issue is found.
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
ANDROID_ICON = f"{{{ANDROID_NS}}}icon"

NON_ROW_TAGS = {"PreferenceScreen", "PreferenceCategory"}


def local_name(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def preference_files() -> list[Path]:
    return sorted(
        list(XML_DIR.glob("*preferences.xml")) + list(XML_DIR.glob("settings_*.xml"))
    )


def main() -> int:
    issues: list[str] = []
    files = preference_files()
    if not files:
        print(f"FAIL: no preference XML files under {XML_DIR}")
        return 1

    total_rows = 0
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
            if el.get(APP_ICON) is not None:
                issues.append(f"{rel.name}:{key}: app:icon must be removed ({el.get(APP_ICON)})")
            if el.get(ANDROID_ICON) is not None:
                issues.append(f"{rel.name}:{key}: android:icon must be removed ({el.get(ANDROID_ICON)})")

    for path in sorted(XML_DIR.glob("*.xml")):
        text = path.read_text(encoding="utf-8")
        if "@drawable/lucide_" in text:
            issues.append(f"{path.relative_to(REPO_ROOT)}: still references @drawable/lucide_*")

    lucide_files = sorted(DRAWABLE_DIR.glob("lucide_*.xml"))
    for path in lucide_files:
        issues.append(f"unused Lucide drawable remains: {path.relative_to(REPO_ROOT)}")

    print(
        f"checked {len(files)} preference XMLs, {total_rows} rows, "
        f"{len(lucide_files)} lucide drawables"
    )
    if issues:
        for issue in issues:
            print(f"FAIL: {issue}")
        print(f"{len(issues)} preference icon issue(s) found")
        return 1
    print("OK: preference XMLs carry no row icons")
    return 0


if __name__ == "__main__":
    sys.exit(main())
