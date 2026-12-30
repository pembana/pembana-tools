# Copyright 2026 Pembana Tools contributors
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Regenerate the offline instance measurements using only FontTools and the fixtures."""

import csv
from io import BytesIO
from pathlib import Path

from fontTools.misc.fixedTools import floatToFixedToFloat
from fontTools.misc.roundTools import otRound
from fontTools.pens.boundsPen import BoundsPen, ControlBoundsPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.varLib.varStore import VarStoreInstancer

FIXTURES = Path(__file__).resolve().parents[1] / "resources" / "fixtures"
OUTPUT = FIXTURES / "instances" / "glyphs.csv"

# Each tuple supplies wght, then wdth. An empty tuple uses all design defaults.
CASES = (
    ("figtree/Figtree-Variable.woff2", " ,0AHTVWfgijoxÅÚßé",
     [(), (400,), (537,), (700,), (900,)]),
    ("font-engine/postscript-variable.otf", " ,0ATVWfijoxÁßéȘΣЩд",
     [(), (400,), (567.25,), (900,)]),
    ("instances/OpenSans-subset.ttf", " ,0AHTVWfgijoxÅÚßéΩЖ",
     [(), (300, 100), (400, 75), (537, 87.5), (800, 100), (800, 75)]),
)


def measurements(font, characters, coordinates):
    axes = font["fvar"].axes
    location = {a.axisTag: coordinates.get(a.axisTag, a.defaultValue) for a in axes}
    normalized = {k: floatToFixedToFloat(v, 14)
                  for k, v in font.normalizeLocation(location).items()}
    instance = instantiateVariableFont(font, location)
    hvar = font["HVAR"].table
    store = VarStoreInstancer(hvar.VarStore, axes, normalized)

    if "glyf" in font:
        # Round the varied points to the integers actually stored in a static TTF.
        instance.flavor = None
        buffer = BytesIO()
        instance.save(buffer)
        instance = TTFont(buffer)
        glyphs = instance.getGlyphSet()
    else:
        # Evaluate CFF2 curves directly to avoid rounding each relative operand.
        glyphs = font.getGlyphSet(location=normalized, normalized=True)

    cmap = instance.getBestCmap()
    for char in characters:
        name = cmap[ord(char)]
        gid = instance.getGlyphID(name)
        advance, lsb = instance["hmtx"][name]
        index = hvar.AdvWidthMap.mapping[name] if hvar.AdvWidthMap else gid
        hvar_advance = font["hmtx"][name][0] + otRound(store[index])

        pen = ControlBoundsPen(glyphs)
        glyphs[name].draw(pen)
        bounds = pen.bounds or (0, 0, 0, 0)
        if "CFF2" in font and pen.bounds:
            # This source lacks an HVAR LsbMap, so hmtx still has the default bearing.
            curve = BoundsPen(glyphs)
            glyphs[name].draw(curve)
            lsb = otRound(curve.bounds[0])
        yield (f"{ord(char):04X}", gid, advance, hvar_advance, lsb, *map(otRound, bounds))


def main():
    with OUTPUT.open("w", encoding="utf-8", newline="") as out:
        writer = csv.writer(out, lineterminator="\n")
        writer.writerow(("source", "location", "unitsPerEm", "unicode", "glyphId",
                         "advance", "hvarAdvance", "lsb", "xMin", "yMin", "xMax", "yMax"))
        for path, characters, locations in CASES:
            with TTFont(FIXTURES / path, recalcTimestamp=False) as font:
                for values in locations:
                    coordinates = dict(zip(("wght", "wdth"), values))
                    label = " ".join(f"{k}={v}" for k, v in coordinates.items()) or "default"
                    for glyph in measurements(font, characters, coordinates):
                        writer.writerow((path, label, font["head"].unitsPerEm, *glyph))


if __name__ == "__main__":
    main()
