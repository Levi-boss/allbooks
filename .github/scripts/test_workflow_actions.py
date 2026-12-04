"""Keep workflow actions off Node 20 without changing the build contract."""
import re
import unittest
from pathlib import Path


WORKFLOWS = Path(__file__).resolve().parents[1] / "workflows"
ACTION_MAJORS = {
    "actions/checkout": 7,
    "actions/setup-java": 6,
    "actions/upload-artifact": 7,
    "gradle/actions/wrapper-validation": 6,
    "gradle/actions/setup-gradle": 6,
}


def action_steps(text):
    """Read action blocks only; avoid a YAML dependency in the stdlib CI suite."""
    return re.findall(
        r"^      - uses: ([^\n]+)\n(.*?)(?=^      - |\Z)",
        text, re.MULTILINE | re.DOTALL,
    )


class WorkflowActionsTest(unittest.TestCase):
    def test_every_action_uses_the_node24_major(self):
        seen = set()
        for path in sorted(WORKFLOWS.glob("*.y*ml")):
            for reference in re.findall(r"^\s*(?:- )?uses:\s*(\S+)", path.read_text(),
                                        re.MULTILINE):
                with self.subTest(workflow=path.name, action=reference):
                    action, version = reference.rsplit("@", 1)
                    self.assertIn(action, ACTION_MAJORS)
                    self.assertEqual(version, f"v{ACTION_MAJORS[action]}")
                    seen.add(action)
        self.assertEqual(seen, set(ACTION_MAJORS))

    def test_java_version_and_compiler_annotations_are_preserved(self):
        for path in sorted(WORKFLOWS.glob("*.y*ml")):
            steps = [body for ref, body in action_steps(path.read_text())
                     if ref.startswith("actions/setup-java@")]
            self.assertEqual(len(steps), 1, path.name)
            self.assertIn("distribution: temurin", steps[0])
            self.assertIn("java-version: 17\n", steps[0])
            self.assertIn("problem-matcher: true\n", steps[0])

    def test_gradle_keeps_version_and_open_source_cache(self):
        steps = [body for ref, body in action_steps(
            (WORKFLOWS / "build.yml").read_text())
                 if ref.startswith("gradle/actions/setup-gradle@")]
        self.assertEqual(len(steps), 1)
        self.assertIn("gradle-version: 8.9\n", steps[0])
        self.assertIn("cache-provider: basic\n", steps[0])

    def test_artifact_names_paths_and_default_archiving_are_preserved(self):
        expected = {
            "build.yml": {
                "AllBooks-debug": ["app/build/outputs/apk/debug/app-debug.apk"],
                "AllBooks-release": ["app/build/outputs/apk/release/app-release.apk"],
                "AllBooks-release-verification": [
                    "release-verification.md", "signature-verification.txt"],
            },
            "release-verification.yml": {
                "Release-verification": ["release-verification.md"],
            },
        }
        for filename, artifacts in expected.items():
            actual = {}
            for ref, body in action_steps((WORKFLOWS / filename).read_text()):
                if not ref.startswith("actions/upload-artifact@"):
                    continue
                self.assertNotRegex(body, r"archive:\s*false")
                name = re.search(r"^\s+name: (.+)$", body, re.MULTILINE)[1]
                paths = re.search(r"^\s+path: (.+?)(?:\n|\Z)", body,
                                  re.MULTILINE)[1]
                actual[name] = ([line.strip() for line in body.split("path: |\n", 1)[1]
                                 .splitlines() if line.strip()]
                                if paths == "|" else [paths])
            self.assertEqual(actual, artifacts)


if __name__ == "__main__":
    unittest.main()
