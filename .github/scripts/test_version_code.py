"""Guard the release version: one source of truth, deterministic versionCode.

versionCode used to be GITHUB_RUN_NUMBER, so a local build got 1 (could not be
installed over a release) and recreating the workflow could lower it. It is now
a literal appVersionCode in app/build.gradle.kts, checked at build time against
versionCodeOf(appVersionName) — F-Droid reads the literal with a regex instead
of running Gradle. This test fails if the literal and the name drift apart.
"""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
CHANGELOG = (ROOT / "CHANGELOG.md").read_text()


class VersionCodeTest(unittest.TestCase):
    def version_name(self):
        m = re.search(r'val appVersionName = "([^"]+)"', GRADLE)
        self.assertIsNotNone(m, "appVersionName is missing from app/build.gradle.kts")
        return m.group(1)

    def version_code_literal(self):
        m = re.search(r"val appVersionCode = (\d+)", GRADLE)
        self.assertIsNotNone(m, "appVersionCode literal is missing from app/build.gradle.kts")
        return int(m.group(1))

    def test_version_code_is_a_literal_matching_version_name(self):
        name = self.version_name()
        major, minor, patch = (int(p) for p in name.split("."))
        self.assertEqual(self.version_code_literal(), major * 10000 + minor * 100 + patch)
        self.assertIn("versionCode = appVersionCode", GRADLE)
        self.assertIn("versionName = appVersionName", GRADLE)
        self.assertIn("require(appVersionCode == versionCodeOf(appVersionName))", GRADLE)

    def test_no_environment_dependent_version_code(self):
        self.assertNotIn("GITHUB_RUN_NUMBER", GRADLE)

    def test_formula_is_major_minor_patch(self):
        body = GRADLE.split("fun versionCodeOf(", 1)[1].split("android {", 1)[0]
        self.assertRegex(body, r"numbers\[0\] \* 10000")
        self.assertRegex(body, r"numbers\[1\] \* 100")
        self.assertRegex(body, r"\+ numbers\[2\]")
        self.assertIn("require(parts.size == 3)", body)

    def test_version_name_has_a_changelog_section(self):
        name = self.version_name()
        self.assertRegex(name, r"^\d+\.\d+\.\d+$")
        self.assertIn(f"## {name} — ", CHANGELOG)

    def test_version_code_is_above_the_last_run_number_release(self):
        major, minor, patch = (int(p) for p in self.version_name().split("."))
        code = major * 10000 + minor * 100 + patch
        # 0.4.7 shipped with a run-number versionCode of 354; 0.4.8 is the
        # first deterministic one (408), so every later release must stay above.
        self.assertGreaterEqual(code, 408)


if __name__ == "__main__":
    unittest.main()
