# Pembana™ Font Tools

Export a fully instantiated font from one trusted variable WOFF2, TTF or OTF file.
The library uses only `java.base` at runtime. TrueType outlines produce a TTF.
CFF2 outlines produce an OTF with static CFF1 outlines.

[Build and install the library](../README.md#use-in-another-maven-project) from the repository root.
If you used the standalone prototype, change imports from `fontinstance` to
`com.pembana.tools.font`. The [public entry point](src/main/java/com/pembana/tools/font/StaticFont.java)
is `StaticFont`.

## Export a face

For a single style, call `StaticFont.instantiate(woff2, Map.of("wght", 700f))`.
To reuse decoded tables for multiple styles, prepare a font once.

```java
import java.io.IOException;
import java.util.Map;

import com.pembana.tools.font.StaticFont;

class FontExample {

    byte[][] export(byte[] woff2) throws IOException {
        StaticFont font = StaticFont.prepare(woff2);
        byte[] regular = font.instantiate(Map.of("wght", 400));
        byte[] bold = font.instantiate(Map.of("wght", 700));
        return new byte[][] { regular, bold };
    }
}
```

A prepared font owns its data and can be shared across threads. Each call creates
a fresh output array and uses independent coordinates and glyph caches. For fixed
report styles, prepare each source at startup and retain the resulting faces.
Prepare a separate italic source when the font supplies one.

- `font.getAxes()` returns an unmodifiable map in font order. Each
  [Axis](src/main/java/com/pembana/tools/font/Axis.java) describes a tag, minimum,
  default and maximum.
- Omitted axes use their defaults on every call. Use `Map.of()` for the default
  instance. Unknown tags, out-of-range values and nonfinite numbers are rejected.
- `font.getOutputFormat().getFileExtension()` returns `ttf` or `otf`.
- The default `StaticFont.Advances.STATIC` prefers varied TrueType phantom points.
  Pass `StaticFont.Advances.HVAR` as the last argument to prefer the horizontal
  metrics variation table. Figtree's upright Ú has an advance of 709 units in both
  static faces at weights 400 and 700. HVAR gives 707 and 704 units, respectively.

## Command line

From the module directory after a build, supply an unused output path.
The CLI accepts `tag=value` pairs and an optional `--hvar` flag.

```sh
java -jar target/pembana-font-tools-1.0.0-SNAPSHOT.jar \
    src/test/resources/fixtures/figtree/Figtree-Italic-Variable.woff2 \
    target/Figtree-BoldItalic.ttf wght=700
```

## Supported data and limitations

- TrueType output preserves composite glyphs, point indices and bytecode and
  applies `cvar`. The fixed `GETVARIATION` definition takes effect at the end of
  `prep`. Fonts using it earlier during initialization need separate evaluation.
- The CFF2 writer produces CID-keyed CFF1 with stem hints, hint masks and flex
  operators. CFF1 limits on operands, stems, dictionaries and charstring length apply.
- The converter resolves supported horizontal and vertical metrics, mark positioning
  and conditional layout. Very large positioning arrays can exhaust 16-bit offsets.
  Unknown custom tables are omitted. Keep the original font for editing.
- COLR v0/v1 and CPAL are retained. Variable paints and clip boxes are resolved.
  SVG, sbix and CBDT/CBLC payloads pass through. Displaying color emoji requires a
  font with the artwork and a renderer that supports the font's color format.
- The input must be a trusted single-face variable font. The converter does not
  support WOFF1, collections, arbitrary uploads, partial instancing or subsetting.

## Measure repeated conversion

The [benchmark](examples/com/pembana/tools/font/example/MeasureFigtree.java)
uses a full JDK to measure elapsed time and thread allocation for four styles.
Run from this module after building.
Both modes include the work of decoding the input fonts in each batch.

```sh
jar=target/pembana-font-tools-1.0.0-SNAPSHOT.jar
mkdir -p target/bench
javac --release 21 -cp "$jar" -d target/bench \
    examples/com/pembana/tools/font/example/MeasureFigtree.java
for mode in single reuse; do
    java -Xms256m -Xmx256m -XX:ActiveProcessorCount=2 -cp "target/bench:$jar" \
        com.pembana.tools.font.example.MeasureFigtree "$mode" src/test/resources/fixtures/figtree
done
```

## Author and source origins

Gunnar Hillert is the author of Pembana™ Font Tools.

The WOFF2 and Brotli readers, variation data, outline readers and parts of the
color handling derive from [Calpano/font-engine](https://github.com/Calpano/font-engine/tree/e4ee0022ce7b4ff0bed58d8826c2c30843e64890).
The adapted files retain their upstream notices. The public API and static
export code handle instancing, rebuilding the font tables and writing checksums.
Keep the [notices](src/main/resources/META-INF/notices) and the runtime resource
`com/pembana/tools/font/internal/brotli/brotli-dictionary.bin` with the compiled library.
