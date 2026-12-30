# Font test fixtures

These files are used only by the tests and local examples. They are excluded from
the binary, source and Javadoc artifacts.

| File | Origin and use | License |
| --- | --- | --- |
| `figtree/Figtree-Variable.woff2` and `figtree/Figtree-Italic-Variable.woff2` | Figtree Project Authors. The two web fonts used by Pembana test regular, bold and italic output. | [SIL OFL 1.1](figtree/OFL.txt) |
| `font-engine/variable.woff2` | Brygada 1918 subset. Checks intermediate glyph metrics. | [SIL OFL 1.1](font-engine/OFL-variable.txt) |
| `font-engine/postscript-variable.otf` | Source Sans 3 subset named Test Sans. Exercises CFF2 conversion. | [SIL OFL 1.1](font-engine/OFL-postscript-variable.txt) |
| `font-engine/paints.ttf` | Google Fonts color-fonts test glyphs. Exercises COLR v1 and variable clip boxes. | [Apache 2.0](font-engine/APACHE-paints.txt) |
| `instances/OpenSans-subset.ttf` | Open Sans Project Authors. A 20-character subset of Open Sans 3.003 for simultaneous weight and width changes. | [SIL OFL 1.1](instances/OFL-OpenSans.txt) |
| `seedling.woff2` and `vertical-demo-*.ttf` | Synthetic files from the standalone prototype. Exercise color layers, composite glyphs and vertical metrics. | [Project license](../../../../../LICENSE) |
| `vertical-demo-gvar-*.woff2` | Four encodings of the synthetic `vertical-demo-gvar.ttf` to test independent outline and metric transforms. | [Project license](../../../../../LICENSE) |

To regenerate the four WOFF2 files, run the following in this directory with
FontTools 4.60.2 and Brotli 1.2.1. The plain variant provides a reference with
the same WOFF2 header flags as the other variants.

```python
from fontTools.ttLib import woff2

for variant, tables in [
    ("plain", []),
    ("default", ["glyf", "loca"]),
    ("metrics", ["hmtx"]),
    ("both", ["glyf", "loca", "hmtx"]),
]:
    woff2.compress("vertical-demo-gvar.ttf", f"vertical-demo-gvar-{variant}.woff2",
                   transform_tables=tables)
```

The three files under `font-engine` are unmodified copies of the
[upstream fixtures at e4ee0022](https://github.com/Calpano/font-engine/tree/e4ee0022ce7b4ff0bed58d8826c2c30843e64890/font-engine/src/test/resources/fonts).
See the [upstream credits](../../../main/resources/META-INF/notices/CREDITS.txt) for details.

See the [independent instance measurements](instances/README.md) for the Open Sans
source, subset recipe and FontTools reference generator. The
[Brotli decoder fixtures](brotli/README.md) have separate upstream sources and test cases.
