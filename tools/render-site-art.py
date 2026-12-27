#!/usr/bin/env python3
"""Render the GitHub Pages icons and share card from the Android icon."""

import base64
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

from PIL import Image

root = Path(__file__).resolve().parents[1]
site = root / "site"
res = root / "app/src/main/res"
android = "{http://schemas.android.com/apk/res/android}"


def icon_paths():
    vector = ElementTree.parse(res / "drawable/ic_launcher_foreground.xml").getroot()
    attribute_names = {
        "pathData": "d",
        "fillColor": "fill",
        "fillType": "fill-rule",
        "strokeColor": "stroke",
        "strokeWidth": "stroke-width",
        "strokeLineCap": "stroke-linecap",
    }
    for path in vector.findall("path"):
        attrs = {"fill": "none"}
        for android_name, svg_name in attribute_names.items():
            value = path.get(android + android_name)
            if value is not None:
                attrs[svg_name] = "evenodd" if value == "evenOdd" else value
        yield "<path " + " ".join(f'{name}="{value}"' for name, value in attrs.items()) + "/>"


def svg(width, height, contents, view_box=None):
    view_box = view_box or f"0 0 {width} {height}"
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" '
        f'width="{width}" height="{height}" viewBox="{view_box}">{contents}</svg>'
    )


def render(source, destination, size, temp):
    source_path = temp / "art.svg"
    png_path = temp / "art.png"
    source_path.write_text(source, encoding="utf-8")
    subprocess.run(["gdk-pixbuf-thumbnailer", "-s", str(size), source_path, png_path], check=True)
    with Image.open(png_path) as image:
        if destination.suffix == ".webp":
            image.save(destination, lossless=True, method=6)
        else:
            image.save(destination, optimize=True)


background = ElementTree.parse(res / "values/icon_colors.xml").find(
    "./color[@name='geoshift_icon_background']"
).text
mark = "".join(icon_paths())
badge = f'<rect x="18" y="18" width="72" height="72" rx="16.56" fill="{background}"/>{mark}'
city = base64.b64encode((site / "city.webp").read_bytes()).decode("ascii")
card = f"""
<rect width="1200" height="630" fill="#ffffff"/>
<image y="230" width="1200" height="400" xlink:href="data:image/webp;base64,{city}"/>
<g text-anchor="middle" fill="#141416" font-family="Liberation Sans, WenQuanYi Zen Hei, sans-serif">
  <text x="600" y="134" font-size="108" font-weight="700" letter-spacing="-5">Geoshift</text>
  <text x="600" y="200" font-size="38" font-weight="600">Android 虚拟定位与路线模拟</text>
</g>
"""

with TemporaryDirectory() as directory:
    temp = Path(directory)
    for filename, size in (("favicon.png", 64), ("apple-touch-icon.png", 180), ("icon.webp", 384)):
        artwork = badge if filename != "apple-touch-icon.png" else (
            f'<rect x="18" y="18" width="72" height="72" fill="{background}"/>{mark}'
        )
        render(svg(size, size, artwork, "18 18 72 72"), site / filename, size, temp)
    render(svg(1200, 630, card), site / "og.png", 1200, temp)
