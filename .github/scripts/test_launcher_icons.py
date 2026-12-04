"""Dependency-free checks run by the existing automation test discovery."""

import binascii
from pathlib import Path
import struct
import unittest
import xml.etree.ElementTree as ET
import zlib

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


class LauncherIconsTest(unittest.TestCase):
    def assert_png(self, path, size, opaque=False):
        data = path.read_bytes()
        self.assertEqual(data[:8], b"\x89PNG\r\n\x1a\n", str(path))
        offset, compressed, chunks = 8, bytearray(), []
        while offset < len(data):
            length = struct.unpack(">I", data[offset:offset + 4])[0]
            kind = data[offset + 4:offset + 8]
            payload = data[offset + 8:offset + 8 + length]
            crc = struct.unpack(">I", data[offset + 8 + length:offset + 12 + length])[0]
            self.assertEqual(crc, binascii.crc32(kind + payload) & 0xffffffff)
            chunks.append(kind)
            if kind == b"IHDR":
                width, height, depth, color, compression, filtering, interlace = struct.unpack(">IIBBBBB", payload)
                self.assertEqual((width, height), (size, size))
                self.assertEqual((depth, compression, filtering, interlace), (8, 0, 0, 0))
                self.assertEqual(color, 2 if opaque else 6)
            elif kind == b"IDAT":
                compressed.extend(payload)
            offset += length + 12
        self.assertEqual(chunks[0], b"IHDR")
        self.assertEqual(chunks[-1], b"IEND")
        channels = 3 if opaque else 4
        raw = zlib.decompress(compressed)
        stride = size * channels
        self.assertEqual(len(raw), size * (1 + stride))
        # Decode PNG row filters to verify pixels too, not just valid headers.
        previous, rows = bytearray(stride), []
        for offset in range(0, len(raw), stride + 1):
            filtering = raw[offset]
            row = bytearray(raw[offset + 1:offset + stride + 1])
            self.assertIn(filtering, range(5))
            for x in range(stride):
                left = row[x - channels] if x >= channels else 0
                above = previous[x]
                upper_left = previous[x - channels] if x >= channels else 0
                if filtering == 1:
                    predictor = left
                elif filtering == 2:
                    predictor = above
                elif filtering == 3:
                    predictor = (left + above) // 2
                elif filtering == 4:
                    p = left + above - upper_left
                    predictor = min((left, above, upper_left), key=lambda v: abs(p - v))
                else:
                    predictor = 0
                row[x] = (row[x] + predictor) & 255
            rows.append(row)
            previous = row
        if opaque:
            background = ET.parse(RES / "values/colors.xml").getroot().find(
                "./color[@name='ic_launcher_background']"
            ).text
            expected = bytes.fromhex(background.removeprefix("#"))
            if size >= 96:  # mdpi's corner includes the antialiased outer frame
                self.assertEqual(rows[0][:3], expected)
            # A transparent foreground path must not paint the background black.
            x, y = int(size * 0.07), size // 2
            self.assertEqual(rows[y][x * channels:x * channels + 3], expected)
        else:
            self.assertEqual(rows[0][3], 0)  # circular mask: transparent corner
            self.assertEqual(rows[size // 2][(size // 2) * channels + 3], 255)

    def test_manifest_icons_have_all_legacy_densities(self):
        application = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot().find("application")
        for attribute in ("icon", "roundIcon"):
            name = application.get(ANDROID + attribute).removeprefix("@mipmap/")
            for density, size in DENSITIES.items():
                with self.subTest(icon=name, density=density):
                    self.assert_png(RES / f"mipmap-{density}/{name}.png", size, attribute == "icon")

    def test_every_store_locale_has_same_opaque_512px_icon(self):
        locales = sorted((ROOT / "fastlane/metadata/android").glob("*/title.txt"))
        self.assertTrue(locales)
        images = []
        for title in locales:
            path = title.parent / "images/icon.png"
            with self.subTest(locale=title.parent.name):
                self.assert_png(path, 512, opaque=True)
                images.append(path.read_bytes())
        self.assertTrue(all(image == images[0] for image in images))

    def test_adaptive_icons_remain_available(self):
        for name in ("ic_launcher", "ic_launcher_round"):
            root = ET.parse(RES / f"mipmap-anydpi-v26/{name}.xml").getroot()
            self.assertEqual(root.tag, "adaptive-icon")
            self.assertEqual(root.find("foreground").get(ANDROID + "drawable"), "@drawable/ic_launcher_foreground")
            self.assertEqual(root.find("background").get(ANDROID + "drawable"), "@color/ic_launcher_background")


if __name__ == "__main__":
    unittest.main()
