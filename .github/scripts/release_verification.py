#!/usr/bin/env python3
"""Verify the actual APK, then generate (or update) release verification text."""

import argparse
import hashlib
import json
import re
import subprocess
import tempfile
from pathlib import Path
from urllib.parse import quote


RELEASE_CERT = "fd849d9ddaafc62d989dd63d286504e93acbe69b3558b4af4b7d7fe7985757be"
HEADING = "## Verify the APK"


def validate_signature(output):
    for scheme in (2, 3):
        if not re.search(
            rf"^Verified using v{scheme} scheme \([^\n]*\): true$", output, re.M
        ):
            raise ValueError(f"Release APK must verify with signature scheme v{scheme}")
    certs = re.findall(
        r"^(?:Signer #\d+|V\d+(?:\.\d+)? Signer):? certificate SHA-256 digest: ([0-9a-fA-F]{64})$",
        output, re.M,
    )
    if [cert.lower() for cert in certs] != [RELEASE_CERT]:
        raise ValueError("Release APK must use only the existing release certificate")
    return RELEASE_CERT


def verification_section(apk, apksigner):
    if not re.fullmatch(r"[A-Za-z0-9_.-]+\.apk", apk.name):
        raise ValueError("APK filename must be safe in Markdown and shell commands")
    result = subprocess.run(
        [apksigner, "verify", "--verbose", "--print-certs", str(apk)],
        check=True, text=True, capture_output=True,
    )
    # Retain apksigner evidence in the CI log, even if a policy check below fails.
    print(result.stdout, end="", flush=True)
    cert = validate_signature(result.stdout)
    with apk.open("rb") as stream:
        checksum = hashlib.file_digest(stream, "sha256").hexdigest()
    return (
        f"{HEADING}\n\n"
        "| | |\n|---|---|\n"
        f"| File | `{apk.name}` |\n"
        f"| SHA-256 | `{checksum}` |\n"
        f"| Signing certificate SHA-256 | `{cert}` |\n\n"
        "```\n"
        f"sha256sum {apk.name}\n"
        f"apksigner verify --print-certs {apk.name}\n"
        "```\n"
    )


def update_body(body, section):
    """Replace our section only; preserve release notes and following headings."""
    body = (body or "").replace("\r\n", "\n")
    pattern = r"^## Verify the APK[ \t]*\n.*?(?=^#{1,6} |\Z)"
    if re.search(pattern, body, re.M | re.S):
        return re.sub(pattern, lambda _: section.rstrip() + "\n\n", body,
                      flags=re.M | re.S).rstrip() + "\n"
    return (body.rstrip() + "\n\n" + section).lstrip("\n")


def gh(*args, payload=None):
    result = subprocess.run(
        ["gh", *args], input=payload, text=True, capture_output=True, check=True,
    )
    return result.stdout


def update_release(repo, tag, apksigner, output, dry_run=False):
    endpoint = f"repos/{repo}/releases/tags/{quote(tag, safe='')}"
    release = json.loads(gh("api", endpoint))
    if release.get("draft"):
        raise ValueError("Publish the release with its APK attached first")
    apks = [a for a in release["assets"] if a["name"].lower().endswith(".apk")]
    if len(apks) != 1 or not re.fullmatch(
        r"BookMriya-[A-Za-z0-9_.-]+\.apk", apks[0]["name"]
    ) or apks[0].get("state") != "uploaded":
        raise ValueError(
            "Attach exactly one uploaded BookMriya-<version>.apk, then rerun "
            "the Release APK verification workflow with the release tag"
        )
    with tempfile.TemporaryDirectory() as directory:
        apk = Path(directory) / apks[0]["name"]
        gh("release", "download", "--repo", repo, "--pattern", apk.name,
           "--dir", directory, "--", tag)
        section = verification_section(apk, apksigner)
    output.write_text(section)
    print(section)
    # Read the current notes after the download/verification, not the event snapshot.
    endpoint = f"repos/{repo}/releases/{release['id']}"
    current = json.loads(gh("api", endpoint))
    asset_fields = ("id", "name", "size", "updated_at", "state")
    snapshots = [
        [tuple(asset.get(field) for field in asset_fields) for asset in data["assets"]]
        for data in (release, current)
    ]
    if snapshots[0] != snapshots[1]:
        raise ValueError("Release assets changed during verification; rerun the workflow")
    body = update_body(current.get("body"), section)
    if not dry_run and body != (current.get("body") or ""):
        gh("api", "--method", "PATCH", endpoint, "--input", "-",
           payload=json.dumps({"body": body}))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--apk", type=Path)
    mode.add_argument("--release-tag")
    parser.add_argument("--repo")
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--output", type=Path, default=Path("release-verification.md"))
    parser.add_argument("--dry-run", action="store_true",
                        help="Download and verify a release but never edit its body")
    args = parser.parse_args()
    if args.release_tag:
        if not args.repo:
            parser.error("--repo is required with --release-tag")
        update_release(args.repo, args.release_tag, args.apksigner,
                       args.output, args.dry_run)
    else:
        section = verification_section(args.apk, args.apksigner)
        args.output.write_text(section)
        print(section)


if __name__ == "__main__":
    main()
