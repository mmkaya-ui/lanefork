#!/usr/bin/env python3
# Copyright 2026 mmkaya-ui
# Lanefork, all rights reserved. Proprietary: no copying, changing or sharing without written
# permission, see LICENSE.
"""Makes the pictures in docs/ from the app's own screens, which ReadmePicturesTest draws.

    ./gradlew :app:testFdroidFullDebugUnitTest --tests '*ReadmePicturesTest'
    python3 scripts/readme_pictures.py [path of Chrome or Edge, for the title picture]

Needs Pillow.
"""
import pathlib
import subprocess
import sys

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
SCREENS = ROOT / "app/build/reports/screens"
DOCS = ROOT / "docs"
NAMES = ("simple", "down", "lines", "app", "layers", "why", "find", "days", "move", "words", "address", "services", "blocklists", "home", "leaks", "share")
WIDTH, CORNER = 720, 44


def rounded(im):
    # drawn four times as large, so that the corners are smooth
    mask = Image.new("L", (im.width * 4, im.height * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, mask.width - 1, mask.height - 1), CORNER * 4, fill=255)
    im.putalpha(mask.resize(im.size, Image.LANCZOS))
    return im


for name in NAMES:
    im = Image.open(SCREENS / f"readme-{name}.png").convert("RGB")
    im = im.resize((WIDTH, round(im.height * WIDTH / im.width)), Image.LANCZOS)
    # 256 colours are plenty for these screens and make the files half as big
    rounded(im).quantize(256, Image.Quantize.FASTOCTREE).save(DOCS / f"{name}.png", optimize=True)

if len(sys.argv) > 1:
    brand = DOCS / "brand"
    subprocess.run([sys.argv[1], "--headless", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files", "--window-size=1280,640",
                    f"--screenshot={brand / 'banner.png'}", (brand / "banner.html").as_uri()], check=True, timeout=60)
