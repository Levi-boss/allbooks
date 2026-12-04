"""Regression tests for the release APK checks (synthetic APKs, no keys)."""
import io
import struct
import tempfile
import unittest
import zipfile
from contextlib import redirect_stdout
from pathlib import Path

from fdroid_checks import (
    DEPENDENCY_METADATA_ID,
    apk_content,
    check_release,
    compare_apks,
    signing_block_ids,
)


class FdroidChecksTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)

    def apk(self, name="test.apk", entries=None, block_ids=()):
        path = Path(self.temp.name) / name
        with zipfile.ZipFile(path, "w") as archive:
            for key, value in (entries or {"classes.dex": b"same dex"}).items():
                archive.writestr(key, value)
        if block_ids:
            data = path.read_bytes()
            eocd = data.rfind(b"PK\x05\x06")
            central = struct.unpack_from("<I", data, eocd + 16)[0]
            pairs = b"".join(struct.pack("<QI", 8, key) + b"data" for key in block_ids)
            size = len(pairs) + 24
            block = struct.pack("<Q", size) + pairs + struct.pack("<Q", size) + b"APK Sig Block 42"
            data = bytearray(data[:central] + block + data[central:])
            struct.pack_into("<I", data, eocd + len(block) + 16, central + len(block))
            path.write_bytes(data)
        return path

    def test_unsigned_apk_has_no_signing_block(self):
        self.assertEqual(signing_block_ids(self.apk()), set())

    def test_normal_signature_blocks_are_allowed(self):
        apk = self.apk(block_ids=(0x7109871A, 0xF05368C0))
        self.assertEqual(signing_block_ids(apk), {0x7109871A, 0xF05368C0})
        with redirect_stdout(io.StringIO()):
            check_release(apk)

    def test_dependency_metadata_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "Dependency metadata"):
            check_release(self.apk(block_ids=(0x7109871A, DEPENDENCY_METADATA_ID)))

    def test_each_art_profile_is_rejected(self):
        for name in ("assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, "ART profiles"):
                check_release(self.apk(entries={name: b"profile"}))

    def test_comparison_ignores_meta_inf_and_signatures(self):
        a = self.apk("a.apk", {"classes.dex": b"same", "META-INF/CERT.SF": b"a"})
        b = self.apk("b.apk", {"classes.dex": b"same", "META-INF/CERT.SF": b"b"},
                     block_ids=(0x7109871A,))
        with redirect_stdout(io.StringIO()):
            compare_apks(a, b)

    def test_comparison_detects_changed_and_missing_entries(self):
        a = self.apk("a.apk", {"classes.dex": b"same"})
        for entries in ({"classes.dex": b"changed"}, {"resources.arsc": b"added"}):
            with self.subTest(entries=entries), self.assertRaisesRegex(ValueError, "content differs"):
                compare_apks(a, self.apk("b.apk", entries))

    def test_invalid_signing_block_size_is_rejected(self):
        apk = self.apk(block_ids=(0x7109871A,))
        data = bytearray(apk.read_bytes())
        footer = data.index(b"APK Sig Block 42") - 8
        struct.pack_into("<Q", data, footer, len(data) + 1)
        apk.write_bytes(data)
        with self.assertRaisesRegex(ValueError, "size"):
            signing_block_ids(apk)

    def test_apk_content_is_hashed(self):
        self.assertEqual(len(apk_content(self.apk())["classes.dex"]), 64)


if __name__ == "__main__":
    unittest.main()
