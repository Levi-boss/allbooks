"""Render the existing adaptive artwork; no hand-maintained duplicate paths/colors.

Run from the repository root:
  uv run --with cairosvg==2.8.2 python .github/scripts/generate_launcher_icons.py
Add --check to verify committed PNGs without writing them.

Adaptive layers are 108dp with a central 72dp masked viewport (18dp inset).
The square/store variants use that viewport, with an opaque background; round
legacy variants apply the circular mask used by round adaptive launchers.
Android 26+ continues to use the unchanged adaptive XML.
"""

import argparse
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "app/src/main/res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def artwork(round_icon=False):
    adaptive = ET.parse(RES / "mipmap-anydpi-v26/ic_launcher.xml").getroot()
    foreground = adaptive.find("foreground").get(ANDROID + "drawable")
    background = adaptive.find("background").get(ANDROID + "drawable")
    vector = ET.parse(RES / (foreground.removeprefix("@") + ".xml")).getroot()
    colors = ET.parse(RES / "values/colors.xml").getroot()
    color = next(c.text for c in colors if c.get("name") == background.split("/")[1])
    assert vector.get(ANDROID + "viewportWidth") == "108"
    assert vector.get(ANDROID + "viewportHeight") == "108"
    attributes = {
        "pathData": "d", "fillColor": "fill", "strokeColor": "stroke",
        "strokeWidth": "stroke-width", "strokeLineCap": "stroke-linecap",
        "strokeLineJoin": "stroke-linejoin",
    }
    svg = ET.Element("svg", xmlns="http://www.w3.org/2000/svg", viewBox="18 18 72 72")
    parent = svg
    if round_icon:
        defs = ET.SubElement(svg, "defs")
        clip = ET.SubElement(defs, "clipPath", id="round")
        ET.SubElement(clip, "circle", cx="54", cy="54", r="36")
        parent = ET.SubElement(svg, "g", {"clip-path": "url(#round)"})
    ET.SubElement(parent, "rect", x="18", y="18", width="72", height="72", fill=color)
    for source in vector:
        if source.tag != "path":
            raise ValueError(f"Unsupported vector element: {source.tag}")
        path = ET.SubElement(parent, "path", fill="none")
        for name, value in source.attrib.items():
            key = name.removeprefix(ANDROID)
            if key not in attributes:
                raise ValueError(f"Unsupported path attribute: {key}")
            # Android colors are #AARRGGBB. Use SVG 1.1 opacity, not the
            # SVG 2 eight-digit hex syntax (unsupported by CairoSVG).
            if key.endswith("Color") and len(value) == 9:
                path.set(attributes[key] + "-opacity", str(int(value[1:3], 16) / 255))
                value = "#" + value[3:]
            path.set(attributes[key], value)
    return ET.tostring(svg)


def main():
    import cairosvg

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    images = []
    for density, size in DENSITIES.items():
        for name, circular in (("ic_launcher", False), ("ic_launcher_round", True)):
            images.append((RES / f"mipmap-{density}/{name}.png", size, circular))
    for locale in sorted((ROOT / "fastlane/metadata/android").iterdir()):
        if locale.is_dir():
            images.append((locale / "images/icon.png", 512, False))
    for path, size, circular in images:
        png = cairosvg.svg2png(bytestring=artwork(circular), output_width=size, output_height=size)
        if args.check:
            if not path.exists() or path.read_bytes() != png:
                raise SystemExit(f"Stale or missing {path.relative_to(ROOT)}; rerun without --check")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(png)
        print(f"{'OK' if args.check else 'Wrote'} {path.relative_to(ROOT)} ({size}x{size})")


if __name__ == "__main__":
    main()
