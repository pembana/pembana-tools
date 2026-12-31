# Independent font instance references

[FontReferenceTests](../../../java/org/pembana/tools/font/FontReferenceTests.java)
exports 15 locations with both `STATIC` and `HVAR`. The 30 cases run in the
normal Maven test suite on JDK 21 and 25. They use the committed
[glyph measurements](glyphs.csv) and local fonts. CI needs neither Python nor
network access for these comparisons.

## Sources and coverage

| Variable source | Locations in design space | Sample per location |
| --- | --- | --- |
| [Figtree 2.001](../figtree/Figtree-Variable.woff2), TrueType in WOFF2, [OFL 1.1](../figtree/OFL.txt) | Default weight 300, then 400, 537, 700 and 900 | 18 characters including composite Ú |
| [Test Sans 3.052](../font-engine/postscript-variable.otf), Source Sans 3 CFF2 subset, [OFL 1.1](../font-engine/OFL-postscript-variable.txt) | Default weight 200, then 400, 567.25 and 900 | 19 characters including j, é, Ș, Σ and Щ |
| [Open Sans 3.003 subset](OpenSans-subset.ttf), TrueType, [OFL 1.1](OFL-OpenSans.txt) | Weight and width pairs (400, 100) by default, (300, 100), (400, 75), (537, 87.5), (800, 100) and (800, 75) | All 20 mapped characters |

The [fixture inventory](../README.md) records the source credits. The default
cases omit all coordinates in Java and explicitly pin each axis to its default
in FontTools. The Open Sans cases isolate width and weight changes and then
vary both together. Each font includes a space with an advance and no outline.

## What is compared

The [generator](../../../fonttools/generate.py) reads the variable sources
directly with [FontTools](https://fonttools.readthedocs.io/en/stable/varLib/instancer.html).
It never reads Pembana output. Each CSV row names a font, location, units per
em and hexadecimal Unicode code point. The remaining columns measure the
glyph selected by that mapping. Table order, checksums, names and serialized
font bytes do not affect the comparisons.

- **Mapping and spacing.** Glyph IDs, advances and left side bearings must
  match exactly. Java 2D resolves each character in the exported font. The
  test reads horizontal metrics from its `hmtx` table. It derives the right
  bearing as advance minus left bearing minus outline width.
- **TrueType.** FontTools serializes and reopens the static instance so point
  coordinates have their final integer values. The default advance uses the
  varied phantom points from `gvar`. The alternate advance uses the source
  width plus the mapped `HVAR` delta at the normalized location. For example,
  Figtree Ú at weight 700 measures 709 units with `STATIC` and 704 with `HVAR`.
  These differences are intentional and are checked exactly.
- **CFF2.** Both policies use `HVAR` advances. This source has no `LsbMap`,
  so the generator measures the leftmost point of the interpolated curve
  with `BoundsPen`. Reading the original bearing would give the default
  value. Drawing the variable glyph at the pinned location avoids accumulating
  rounding errors from separately rounded relative charstring operands.
- **Outline bounds.** FontTools uses [ControlBoundsPen](https://fonttools.readthedocs.io/en/stable/pens/boundsPen.html)
  to include off-curve points. Java 2D measures the outline at the font's
  units per em, reversing the y axis. FontTools rounds with `otRound` (nearest
  integer, half toward positive infinity). TrueType bounds and right bearings
  must match exactly. The CFF1 export can retain fractional coordinates that
  Java 2D rounds differently, so each CFF edge and the derived right bearing
  may differ by at most one design unit.

A mismatch reports the source, coordinates, policy, code point, glyph ID,
property and expected and actual measurements. Check the affected glyph and
policy before regenerating the references.

## Regenerate the measurements

Run from the repository root. The recorded versions are CPython 3.9.6,
FontTools 4.60.2 and Brotli 1.2.1. Only the one-time tool installation needs
a package source. The generator reads all three inputs from this checkout.

```sh
work=$(mktemp -d)
python3 -m venv "$work/venv"
python="$work/venv/bin/python"
"$python" -m pip install fonttools==4.60.2 brotli==1.2.1
"$python" pembana-font-tools/src/test/fonttools/generate.py
git diff -- pembana-font-tools/src/test/resources/fixtures/instances/glyphs.csv
./mvnw -o -Djava.awt.headless=true clean verify
```

Maven offline mode assumes the wrapper and build dependencies are cached.
Use a JDK with Java 2D and its native font libraries, including FreeType on Linux.

## Rebuild the Open Sans subset

This optional step is only needed to recreate the small two-axis input.
The original [Google Fonts revision](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/opensans)
supplies both the variable TTF and the unmodified [license](OFL-OpenSans.txt).
Use the same shell and virtual environment as above. Check the source SHA-256
before subsetting.

```sh
fixtures=pembana-font-tools/src/test/resources/fixtures/instances
curl -fsSL 'https://raw.githubusercontent.com/google/fonts/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/opensans/OpenSans%5Bwdth%2Cwght%5D.ttf' -o "$work/OpenSans.ttf"
echo "36643644f318a812aab2d2ed3bb98f8cf0872527f835fe9398d95fe6b9adb878  $work/OpenSans.ttf" | shasum -a 256 -c -
"$python" -m fontTools.subset "$work/OpenSans.ttf" \
    --unicodes=U+0020,U+002C,U+0030,U+0041,U+0048,U+0054,U+0056,U+0057,U+0066,U+0067,U+0069,U+006A,U+006F,U+0078,U+00C5,U+00DA,U+00DF,U+00E9,U+03A9,U+0416 \
    --no-hinting --layout-features= --no-recalc-timestamp --name-IDs='*' \
    --output-file="$work/OpenSans-subset.ttf"
cmp "$work/OpenSans-subset.ttf" "$fixtures/OpenSans-subset.ttf"
```
