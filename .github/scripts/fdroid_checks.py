"""Check release APK properties needed for F-Droid; no signing keys required.

Usage: python3 .github/scripts/fdroid_checks.py release.apk [--compare other.apk]
Compare decompressed ZIP entries outside META-INF (not APK signatures/ZIP layout).
This is a focused regression check, not the full F-Droid scanner.
"""
import argparse
import hashlib
import struct
import zipfile
from pathlib import Path

DEPENDENCY_METADATA_ID = 0x504B4453
ART_PROFILES = {"assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"}


def signing_block_ids(apk):
    """Return APK Signing Block entry IDs; an unsigned APK has no block."""
    data = Path(apk).read_bytes()
    eocd = data.rfind(b"PK\x05\x06", max(0, len(data) - 65557))
    if eocd < 0:
        raise ValueError("APK has no ZIP end-of-central-directory record")
    central = struct.unpack_from("<I", data, eocd + 16)[0]
    if data[central - 16:central] != b"APK Sig Block 42":
        return set()
    size = struct.unpack_from("<Q", data, central - 24)[0]
    start = central - size - 8
    if start < 0 or struct.unpack_from("<Q", data, start)[0] != size:
        raise ValueError("Invalid APK Signing Block size")
    ids = set()
    pos = start + 8
    end = central - 24
    while pos < end:
        length = struct.unpack_from("<Q", data, pos)[0]
        if length < 4 or pos + 8 + length > end:
            raise ValueError("Invalid APK Signing Block entry")
        ids.add(struct.unpack_from("<I", data, pos + 8)[0])
        pos += 8 + length
    if pos != end:
        raise ValueError("Invalid APK Signing Block boundary")
    return ids


def apk_content(apk):
    with zipfile.ZipFile(apk) as archive:
        return {
            name: hashlib.sha256(archive.read(name)).hexdigest()
            for name in archive.namelist()
            if not name.startswith("META-INF/") and not name.endswith("/")
        }


def check_release(apk):
    if DEPENDENCY_METADATA_ID in signing_block_ids(apk):
        raise ValueError("Dependency metadata present: set android.dependenciesInfo.includeInApk = false")
    profiles = ART_PROFILES.intersection(apk_content(apk))
    if profiles:
        raise ValueError(f"Non-reproducible release ART profiles present: {sorted(profiles)}; disable release ArtProfile tasks")
    print(f"{Path(apk).name}: no dependency metadata or release ART profiles")


def compare_apks(first, second):
    a, b = apk_content(first), apk_content(second)
    changed = sorted(name for name in a.keys() | b.keys() if a.get(name) != b.get(name))
    if changed:
        raise ValueError(f"APK content differs outside META-INF: {changed}; inspect the build inputs")
    print(f"Identical APK content outside META-INF: {len(a)} entries")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--compare", type=Path)
    args = parser.parse_args()
    try:
        check_release(args.apk)
        if args.compare:
            check_release(args.compare)
            compare_apks(args.apk, args.compare)
    except (ValueError, OSError, zipfile.BadZipFile) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
