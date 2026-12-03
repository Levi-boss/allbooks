"""Guard the start() log wiring, which cannot run against Android JVM stubs."""
import unittest
from pathlib import Path


class DownloadLoggingTest(unittest.TestCase):
    def test_transport_uses_filtered_credentials_before_logging(self):
        source = (Path(__file__).resolve().parents[2] /
                  "app/src/main/java/app/allbooks/Downloads.kt").read_text()
        start = source.split("    fun start(", 1)[1].split("    fun retry(", 1)[0]
        auth = start.index("val (authUser, authPass)")
        via = start.index("val via = when")
        log = start.index('AppLog.d("Download start: $name')
        self.assertLess(auth, via)
        self.assertLess(via, log)
        self.assertRegex(start[via:log], r"useOkHttp\(authUser, settings\)\s*->\s*\"okhttp\"")
        self.assertRegex(start[via:log], r"safFolderUri.isNotBlank\(\)\s*->\s*\"saf\"")
