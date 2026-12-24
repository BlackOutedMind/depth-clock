#!/usr/bin/env python3
"""Cut static weights from the Google Fonts variable files (OFL, see ../licenses).

Usage: make_fonts.py <dir with inter.ttf nunito.ttf oswald.ttf fraunces.ttf>
Needs: pip install fonttools
"""
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/font"
WEIGHTS = (200, 400, 600, 800)
# Latin, Latin-1, Latin Extended-A and punctuation: digits plus localised date names.
UNICODES = list(range(0x20, 0x17F + 1)) + list(range(0x2010, 0x2027))
PINNED = {"inter": {"opsz": 32}, "fraunces": {"opsz": 144, "SOFT": 50, "WONK": 0}}

src = Path(sys.argv[1])
OUT.mkdir(parents=True, exist_ok=True)
for name in ("inter", "nunito", "oswald", "fraunces"):
    for weight in WEIGHTS:
        font = TTFont(src / f"{name}.ttf")
        axis = next(a for a in font["fvar"].axes if a.axisTag == "wght")
        location = dict(PINNED.get(name, {}))
        location["wght"] = min(max(weight, axis.minValue), axis.maxValue)
        static = instancer.instantiateVariableFont(font, location)
        options = subset.Options(layout_features=["kern", "tnum", "lnum", "liga"])
        cutter = subset.Subsetter(options)
        cutter.populate(unicodes=UNICODES)
        cutter.subset(static)
        static.save(OUT / f"{name}_{weight}.ttf")
