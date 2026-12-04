"""Guard deterministic release versions and F-Droid's literal version parsing."""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
CHANGELOG = (ROOT / "CHANGELOG.md").read_text()
# F-Droid's Gradle version search needs a word boundary and a literal value.
VCSEARCH_G = r'\b[Vv]ersionCode\s*=?\s*["\'(]*([0-9][0-9_]*)'
VNSEARCH_G = r'\b[Vv]ersionName\s*=?\s*["\']([^"\']+)["\']'


class VersionCodeTest(unittest.TestCase):
    def version_name(self):
        matches = re.findall(VNSEARCH_G, GRADLE)
        self.assertEqual(len(matches), 1, "Use one literal versionName in defaultConfig so F-Droid can read it")
        return matches[0]

    def version_code_literal(self):
        matches = re.findall(VCSEARCH_G, GRADLE)
        self.assertEqual(len(matches), 1, "Use one literal versionCode in defaultConfig so F-Droid can read it")
        return int(matches[0].replace("_", ""))

    def test_version_code_is_a_literal_matching_version_name(self):
        name = self.version_name()
        major, minor, patch = (int(p) for p in name.split("."))
        self.assertEqual(self.version_code_literal(), major * 10000 + minor * 100 + patch)
        self.assertIn("require(versionCode == versionCodeOf(versionName!!))", GRADLE)

    def test_fdroid_parses_default_config_not_helper_variables(self):
        config = GRADLE.split("defaultConfig {", 1)[1].split("signingConfigs {", 1)[0]
        self.assertEqual(re.findall(VCSEARCH_G, config), [str(self.version_code_literal())])
        self.assertEqual(re.findall(VNSEARCH_G, config), [self.version_name()])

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
        # 0.4.7 shipped with run-number 354; 0.4.8 starts the deterministic scheme.
        self.assertGreaterEqual(self.version_code_literal(), 408)


if __name__ == "__main__":
    unittest.main()
