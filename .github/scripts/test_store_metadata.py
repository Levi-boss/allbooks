"""Keep store claims aligned with subscription and theme behavior."""

import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
METADATA = ROOT / "fastlane/metadata/android"
CLAIMS = {
    "en-US": (
        "unmetered network",
        "5 books per subscription per check",
        "Material You colors on Android 12+",
        "Wi-Fi only",
    ),
    "uk": (
        "нелімітна мережа",
        "5 книг з кожної підписки за перевірку",
        "Кольори Material You на Android 12+",
        "лише Wi-Fi",
    ),
    "ru-RU": (
        "безлимитная сеть",
        "5 книг из каждой подписки за проверку",
        "Цвета Material You на Android 12+",
        "только Wi-Fi",
    ),
}


class StoreMetadataTest(unittest.TestCase):
    def test_all_locales_have_accurate_claims_and_valid_html(self):
        files = sorted(METADATA.glob("*/full_description.txt"))
        self.assertEqual(set(CLAIMS), {p.parent.name for p in files})
        for path in files:
            with self.subTest(locale=path.parent.name):
                text = path.read_text()
                network, limit, colors, obsolete = CLAIMS[path.parent.name]
                self.assertIn(network, text)
                self.assertIn(limit, text)
                self.assertIn(colors, text)
                self.assertNotIn(obsolete, text)
                self.assertNotIn("AMOLED, Material You", text)
                self.assertNotIn("AMOLED black, Material You", text)
                ET.fromstring(f"<description>{text}</description>")

    def test_claims_match_runtime_contract(self):
        source = ROOT / "app/src/main/java/app/allbooks"
        subscriptions = (source / "SubCheck.kt").read_text()
        self.assertRegex(subscriptions, r"AUTO_MAX_PER_SUB\s*=\s*5\b")
        self.assertIn("cm.isActiveNetworkMetered", subscriptions)
        self.assertIn("fresh.take(AUTO_MAX_PER_SUB)", subscriptions)
        # Material You лишається типовим: перемикач «Кольори» за
        # замовчуванням dynamic, а MainActivity вмикає dynamic за ним.
        main = (source / "MainActivity.kt").read_text()
        self.assertIn('dynamic = ThemeChoice.colors == "dynamic"', main)
        net = (source / "net/Net.kt").read_text()
        self.assertIn('val colors: String = "dynamic"', net)
        theme = (source / "Theme.kt").read_text()
        self.assertIn("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S", theme)


if __name__ == "__main__":
    unittest.main()
