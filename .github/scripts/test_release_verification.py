import hashlib
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import release_verification as rv


VALID = (
    "Verifies\n"
    "Verified using v1 scheme (JAR signing): false\n"
    "Verified using v2 scheme (APK Signature Scheme v2): true\n"
    "Verified using v3 scheme (APK Signature Scheme v3): true\n"
    f"Signer #1 certificate SHA-256 digest: {rv.RELEASE_CERT}\n"
)


class SignatureTest(unittest.TestCase):
    def test_v2_v3_existing_cert(self):
        self.assertEqual(rv.validate_signature(VALID), rv.RELEASE_CERT)

    def test_new_apksigner_scheme_label_from_ci(self):
        # New build-tools label v3 certificate output differently from 35.0.0.
        output = VALID.replace("Signer #1 certificate", "V3.0 Signer: certificate")
        self.assertEqual(rv.validate_signature(output), rv.RELEASE_CERT)
        with self.assertRaises(ValueError):
            rv.validate_signature(output.replace(rv.RELEASE_CERT, "0" * 64))

    def test_missing_or_false_scheme(self):
        for scheme in (2, 3):
            line = next(l for l in VALID.splitlines() if f"v{scheme} scheme" in l)
            for invalid in (VALID.replace(line, ""), VALID.replace(line, line[:-4] + "false")):
                with self.subTest(scheme=scheme), self.assertRaises(ValueError):
                    rv.validate_signature(invalid)

    def test_wrong_missing_extra_certificate(self):
        for invalid in (
            VALID.replace(rv.RELEASE_CERT, "0" * 64),
            VALID.replace(f"Signer #1 certificate SHA-256 digest: {rv.RELEASE_CERT}\n", ""),
            VALID + f"Signer #2 certificate SHA-256 digest: {rv.RELEASE_CERT}\n",
        ):
            with self.assertRaises(ValueError):
                rv.validate_signature(invalid)

    @patch.object(rv.subprocess, "run")
    def test_hash_actual_bytes_and_match_existing_release_format(self, run):
        run.return_value.stdout = VALID
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "BookMriya-0.4.4.apk"
            apk.write_bytes(b"fixture APK bytes")
            section = rv.verification_section(apk, "apksigner")
            self.assertIn(f"| SHA-256 | `{hashlib.sha256(apk.read_bytes()).hexdigest()}` |", section)
            self.assertIn(f"| Signing certificate SHA-256 | `{rv.RELEASE_CERT}` |", section)
            self.assertTrue(section.startswith("## Verify the APK\n\n| | |\n|---|---|\n"))
            self.assertTrue(section.endswith(
                "```\nsha256sum BookMriya-0.4.4.apk\n"
                "apksigner verify --print-certs BookMriya-0.4.4.apk\n```\n"
            ))
            self.assertEqual(run.call_args.args[0][1:4],
                             ["verify", "--verbose", "--print-certs"])

    @patch.object(rv.subprocess, "run", side_effect=subprocess.CalledProcessError(1, "apksigner"))
    def test_invalid_apk_fails_closed(self, _):
        with self.assertRaises(subprocess.CalledProcessError):
            rv.verification_section(Path("BookMriya-0.4.4.apk"), "apksigner")

    def test_unsafe_filename_rejected(self):
        with self.assertRaises(ValueError):
            rv.verification_section(Path("BookMriya-$(evil).apk"), "apksigner")


class BodyTest(unittest.TestCase):
    section = "## Verify the APK\n\nnew verification\n"

    def test_append_preserve_notes(self):
        self.assertEqual(rv.update_body("Notes\r\n- Change\r\n", self.section),
                         "Notes\n- Change\n\n" + self.section)

    def test_empty_body(self):
        self.assertEqual(rv.update_body(None, self.section), self.section)

    def test_replace_and_preserve_following_heading(self):
        body = "Notes\n\n## Verify the APK\n\nold\n\n## Credits\n\nThanks\n"
        result = rv.update_body(body, self.section)
        self.assertEqual(result, "Notes\n\n" + self.section + "\n## Credits\n\nThanks\n")
        self.assertEqual(rv.update_body(result, self.section), result)

    def test_preserve_following_headings_at_every_level(self):
        for level in range(1, 7):
            with self.subTest(level=level):
                following = "#" * level + " Manual verification\n\nKeep these instructions\n"
                body = "Notes\n\n## Verify the APK\n\nold checksum\n\n" + following
                expected = "Notes\n\n" + self.section + "\n" + following
                result = rv.update_body(body, self.section)
                self.assertEqual(result, expected)
                self.assertEqual(rv.update_body(result, self.section), expected)

    def test_rerun_does_not_duplicate(self):
        once = rv.update_body("Notes", self.section)
        self.assertEqual(rv.update_body(once, self.section), once)
        self.assertEqual(once.count(rv.HEADING), 1)


class ReleaseTest(unittest.TestCase):
    def run_release(self, assets, *, signature=VALID, dry_run=False, body="Notes",
                    draft=False, current_assets=None):
        self.calls = []
        self.patches = []

        def fake_gh(*args, payload=None):
            self.calls.append(args)
            if "PATCH" in args:
                self.patches.append(json.loads(payload))
                return "{}"
            if args[:2] == ("release", "download"):
                directory = Path(args[args.index("--dir") + 1])
                (directory / assets[0]["name"]).write_bytes(b"downloaded APK")
                return ""
            response_assets = (
                current_assets if args[-1].endswith("/42") and current_assets is not None
                else assets
            )
            return json.dumps({"id": 42, "draft": draft, "assets": response_assets, "body": body})

        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "verify.md"
            with patch.object(rv, "gh", side_effect=fake_gh), patch.object(
                rv.subprocess, "run", return_value=subprocess.CompletedProcess([], 0, signature)
            ):
                rv.update_release("owner/repo", "v0.4.4", "apksigner", output, dry_run)
            return output.read_text()

    def test_patches_only_body_from_actual_download(self):
        section = self.run_release([{"name": "BookMriya-0.4.4.apk", "state": "uploaded"}])
        self.assertIn(hashlib.sha256(b"downloaded APK").hexdigest(), section)
        self.assertEqual(self.patches, [{"body": "Notes\n\n" + section}])
        self.assertIn(("api", "repos/owner/repo/releases/42"), self.calls)

    def test_dry_run_never_patches(self):
        self.run_release([{"name": "BookMriya-0.4.4.apk", "state": "uploaded"}], dry_run=True)
        self.assertEqual(self.patches, [])

    def test_existing_correct_body_not_patched(self):
        assets = [{"name": "BookMriya-0.4.4.apk", "state": "uploaded"}]
        section = self.run_release(assets, dry_run=True)
        self.run_release(assets, body="Notes\n\n" + section)
        self.assertEqual(self.patches, [])

    def test_missing_ambiguous_unfinished_assets_fail(self):
        asset = {"name": "BookMriya-0.4.4.apk", "state": "uploaded"}
        for assets in ([], [asset, asset], [{**asset, "state": "new"}],
                       [{**asset, "name": "other.apk"}]):
            with self.subTest(assets=assets), self.assertRaises(ValueError):
                self.run_release(assets)
            self.assertEqual(self.patches, [])

    def test_wrong_signature_never_patches(self):
        with self.assertRaises(ValueError):
            self.run_release([{"name": "BookMriya-0.4.4.apk", "state": "uploaded"}],
                             signature=VALID.replace(": true", ": false"))
        self.assertEqual(self.patches, [])

    def test_draft_never_patched(self):
        with self.assertRaises(ValueError):
            self.run_release([], draft=True)
        self.assertEqual(self.patches, [])

    def test_asset_replacement_during_verification_never_patched(self):
        with self.assertRaises(ValueError):
            self.run_release([{"name": "BookMriya-0.4.4.apk", "state": "uploaded"}],
                             current_assets=[])
        self.assertEqual(self.patches, [])


if __name__ == "__main__":
    unittest.main()
