#!/usr/bin/env python3
"""Collects the per-ABI release APKs of one build into a directory ready for a GitHub release: the APKs, SHA256SUMS and
throne-update.json, the manifest the in-app updater reads (io.nekohasekai.sagernet.update.UpdateChecker).

Usage: release_assets.py <apk-dir> <dist-dir> <stable|preview> [requested-verify-abi]

<apk-dir> is AGP's output directory (app/build/outputs/apk/oss/release) with output-metadata.json. Every APK,
including verification-only ABIs such as x86_64, must be signed by exactly one key and must agree with the metadata,
the others and the expected ABI list; only the published ABIs are copied into the dist directory. When
requested-verify-abi is non-empty, an APK for that ABI must be present in the build output.
"""

import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

# Only arm64-v8a is published; x86_64 builds are verification-only and never enter a Release.
ABIS = ["arm64-v8a"]
VERIFY_ABIS = ["x86_64"]
# A preview build's versionName ends in -pre.<build-number> (buildSrc Helpers.kt).
PREVIEW_VERSION = re.compile(r"-pre\.\d+$")
ROOT = Path(__file__).resolve().parent.parent


def fail(message):
    print(f"::error::{message}")
    sys.exit(1)


def pinned_build_tools():
    """The buildToolsVersion the Gradle build uses (buildSrc Helpers.kt): the runner may carry newer ones."""
    found = re.search(r'buildToolsVersion = "([^"]+)"', (ROOT / "buildSrc/src/main/kotlin/Helpers.kt").read_text())
    return found.group(1) if found else None


def build_tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or fail("ANDROID_HOME is not set")
    tools = []
    for d in Path(sdk, "build-tools").iterdir():
        tool = next((d / f for f in (name, name + ".exe", name + ".bat") if (d / f).exists()), None)
        if tool:
            tools.append(([int(n) for n in re.findall(r"\d+", d.name)], d.name, tool))
    if not tools:
        fail(f"{name} not found under {sdk}/build-tools")
    pinned = pinned_build_tools()
    return str(next((t for _, v, t in tools if v == pinned), None) or max(tools)[2])


def run(*args, merge_stderr=False):
    result = subprocess.run(args, capture_output=True, text=True)
    if result.returncode != 0:
        fail(f"{' '.join(args[:3])} ... failed: {result.stderr.strip() or result.stdout.strip()}")
    return result.stdout + result.stderr if merge_stderr else result.stdout


def core_ref():
    for line in (ROOT / "nb4a.properties").read_text().splitlines():
        if line.startswith("THRONE_CORE_REF="):
            return line.split("=", 1)[1].strip()
    fail("THRONE_CORE_REF missing in nb4a.properties")


def signer_sha256(apksigner, apk):
    out = run(apksigner, "verify", "--print-certs", str(apk), merge_stderr=True)
    # "Signer #1 …" (older build-tools), "V2 Signer: …" (build-tools 37+) or, with a v3.1 rotation target,
    # "Signer (minSdkVersion=…) …"; source stamps are not signers.
    digests = {d.lower() for d in re.findall(r"^(?:V\d+ )?Signer\b.*? certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", out, re.M)}
    if len(digests) != 1:
        print(out.strip())
        fail(f"{apk.name}: expected exactly one signer, apksigner printed {len(digests)}")
    return digests.pop()


def badging(aapt2, apk):
    out = run(aapt2, "dump", "badging", str(apk))
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", out, re.M)
    min_sdk = re.search(r"^(?:minSdkVersion|sdkVersion):'(\d+)'", out, re.M)
    native = re.search(r"^native-code: (.*)$", out, re.M)
    if not package or not min_sdk:
        fail(f"{apk.name}: cannot read the package line of aapt2 dump badging")
    return {
        "packageName": package.group(1),
        "versionCode": int(package.group(2)),
        "versionName": package.group(3),
        "minSdk": int(min_sdk.group(1)),
        "abis": re.findall(r"'([^']+)'", native.group(1)) if native else [],
    }


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main():
    if len(sys.argv) not in (4, 5) or sys.argv[3] not in ("stable", "preview"):
        fail("usage: release_assets.py <apk-dir> <dist-dir> <stable|preview> [requested-verify-abi]")
    apk_dir, dist, channel = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3]
    requested_verify = sys.argv[4].strip() if len(sys.argv) == 5 else ""
    if requested_verify and requested_verify not in VERIFY_ABIS:
        fail(f"requested verification-only ABI {requested_verify!r} is not in {VERIFY_ABIS}")
    metadata = json.loads((apk_dir / "output-metadata.json").read_text())
    apksigner, aapt2 = build_tool("apksigner"), build_tool("aapt2")

    by_abi = {}
    for element in metadata["elements"]:
        abi = next((f["value"] for f in element.get("filters", []) if f["filterType"] == "ABI"), None)
        if abi:
            by_abi[abi] = element
    missing = [abi for abi in ABIS if abi not in by_abi]
    if missing:
        fail(f"output-metadata.json is missing published APKs for {missing}; it lists {sorted(by_abi)}")
    if requested_verify and requested_verify not in by_abi:
        fail(f"output-metadata.json is missing the requested verification-only APK for {requested_verify}; it lists {sorted(by_abi)}")
    unexpected = sorted(set(by_abi) - set(ABIS) - set(VERIFY_ABIS))
    if unexpected:
        fail(f"output-metadata.json lists unexpected APKs for {unexpected}; published {ABIS}, verification-only {VERIFY_ABIS}")
    verify_abis = ABIS + sorted(set(by_abi) - set(ABIS))

    dist.mkdir(parents=True, exist_ok=True)
    manifest = None
    assets = {}
    for abi in verify_abis:
        element = by_abi[abi]
        apk = apk_dir / element["outputFile"]
        if apk.name.endswith("-unsigned.apk"):
            fail(f"{apk.name} is unsigned")
        if not apk.exists():
            fail(f"{apk} is missing")

        info = badging(aapt2, apk)
        signer = signer_sha256(apksigner, apk)
        if info["versionCode"] != element["versionCode"] or info["versionName"] != element["versionName"]:
            fail(f"{apk.name}: version {info['versionName']} ({info['versionCode']}) differs from output-metadata.json")
        if info["packageName"] != metadata["applicationId"]:
            fail(f"{apk.name}: package {info['packageName']} differs from {metadata['applicationId']}")
        if info["abis"] != [abi]:
            fail(f"{apk.name}: native code {info['abis']}, expected [{abi}]")
        is_preview = PREVIEW_VERSION.search(info["versionName"]) is not None
        if is_preview != (channel == "preview"):
            fail(f"{apk.name}: versionName {info['versionName']} does not match the {channel} channel")

        common = {
            "packageName": info["packageName"],
            "versionName": info["versionName"],
            "versionCode": info["versionCode"],
            "minSdk": info["minSdk"],
            "signerSha256": signer,
        }
        if manifest is None:
            manifest = common
        elif manifest != common:
            fail(f"{apk.name} differs from the other APKs: {common} != {manifest}")

        if abi not in ABIS:
            print(f"verified verification-only APK {apk.name} ({abi}); not published")
            continue
        shutil.copy2(apk, dist / apk.name)
        assets[abi] = {"name": apk.name, "size": apk.stat().st_size, "sha256": sha256(apk)}

    (dist / "SHA256SUMS").write_text("".join(f"{a['sha256']}  {a['name']}\n" for a in assets.values()), newline="\n")
    # throne-update.json is the in-app updater manifest; only the stable channel publishes the Releases the
    # updater reads, so preview artifacts carry the APKs and SHA256SUMS only.
    if channel != "stable":
        print(f"channel {channel}: skipped throne-update.json")
        return
    update = {
        "schema": 1,
        "packageName": manifest["packageName"],
        "channel": channel,
        "versionName": manifest["versionName"],
        "versionCode": manifest["versionCode"],
        "coreRef": core_ref(),
        "minSdk": manifest["minSdk"],
        "signerSha256": manifest["signerSha256"],
        "assets": assets,
    }
    # Provenance captured by the CI actions (optional; the updater ignores unknown fields).
    core_sha = os.environ.get("THRONE_CORE_SHA", "").strip()
    if core_sha:
        update["coreSha"] = core_sha
    route_profiles = {
        "profile": os.environ.get("THRONE_ROUTEPROFILES_SHA", "").strip(),
        "ruleSet": os.environ.get("THRONE_ROUTEPROFILES_RULESET_SHA", "").strip(),
    }
    route_profiles = {key: value for key, value in route_profiles.items() if value}
    if route_profiles:
        update["routeProfiles"] = route_profiles
    (dist / "throne-update.json").write_text(json.dumps(update, indent=2) + "\n", newline="\n")
    print(json.dumps(update, indent=2))


if __name__ == "__main__":
    main()
