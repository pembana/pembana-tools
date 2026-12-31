# Pembana™ Font Tools

Export a fully instantiated font from one trusted variable WOFF2, TTF or OTF file.
The library uses only `java.base` at runtime. TrueType outlines produce a TTF.
CFF2 outlines produce an OTF with static CFF1 outlines.

[Add the Maven dependency](../README.md#use-in-another-maven-project) or
[build from source](../README.md#build). The public API may change before `1.0.0`.

## Export a face

The fluent builder is the recommended way to export one or more faces.
Prepare a trusted variable font with
[`StaticFont.prepare`](src/main/java/org/pembana/tools/font/StaticFont.java).
Call `style()` to choose settings and `build()` to get a new TTF or OTF byte array.

```java
import java.io.IOException;

import org.pembana.tools.font.FontWeight;
import org.pembana.tools.font.StaticFont;

class FontExample {

    byte[][] export(byte[] woff2) throws IOException {
        StaticFont font = StaticFont.prepare(woff2);
        byte[] regular = font.style().weight(FontWeight.REGULAR).build();
        byte[] bold = font.style().weight(FontWeight.BOLD).build();
        return new byte[][] { regular, bold };
    }
}
```

Use `font.style().build()` for the font's default face. Each call to `style()`
creates an independent `StaticFont.StyleBuilder`. You can share a prepared
font across threads. Keep each mutable builder on one thread. A builder retains
its settings after `build()`. If you set an axis more than once, the last value wins.

[`FontWeight`](src/main/java/org/pembana/tools/font/FontWeight.java) names the
nine conventional weights from `THIN` (100) to `BLACK` (900). You can also
specify intermediate weights such as `font.style().weight(537.5).build()`.
Choose a weight in the font's supported range.

### Output format and advance widths

`font.getOutputFormat().getFileExtension()` returns `ttf` or `otf`.
The default `StaticFont.Advances.STATIC` prefers varied TrueType phantom points.
To prefer the horizontal metrics variation table, set the advance policy
on the builder.

```java
byte[] bold = font.style()
    .weight(FontWeight.BOLD)
    .advances(StaticFont.Advances.HVAR)
    .build();
```

For example, Figtree's upright Ú has an advance of 709 units at both
weights 400 and 700 with the default policy. HVAR gives 707 and 704 units,
respectively.

## Variation axes

OpenType defines five
[standard variation axes](https://learn.microsoft.com/en-us/typography/opentype/spec/dvaraxisreg).
Each font defines its own axes and ranges. Use `.axis(tag, value)` for a
custom axis such as `.axis("ROTA", 130)` in the bundled color test font.

| Builder example | Tag | Constant | Meaning |
| --- | --- | --- | --- |
| `.weight(FontWeight.BOLD)` | `wght` | `AxisTags.WEIGHT` | Weight, e.g. 400 regular or 700 bold |
| `.width(75)` | `wdth` | `AxisTags.WIDTH` | Width as a percentage of normal (100) |
| `.italic(true)` | `ital` | `AxisTags.ITALIC` | Upright (false, 0) or italic (true, 1) |
| `.slant(-12)` | `slnt` | `AxisTags.SLANT` | Slant in degrees, negative for a rightward lean |
| `.opticalSize(12)` | `opsz` | `AxisTags.OPTICAL_SIZE` | Intended text size in points |

Pass a font file path to this example to print its supported axes.
`getAxes()` returns an unmodifiable map in font order. Each
[`Axis`](src/main/java/org/pembana/tools/font/Axis.java) gives the minimum,
default and maximum values.

```java
import java.io.IOException;
import java.nio.file.Path;

import org.pembana.tools.font.StaticFont;

class FontAxes {

    public static void main(String[] args) throws IOException {
        StaticFont font = StaticFont.prepare(Path.of(args[0]));
        font.getAxes().forEach((tag, axis) ->
            System.out.printf("%s  min=%s  default=%s  max=%s%n",
                tag, axis.min(), axis.defaultValue(), axis.max()));
    }
}
```

The bundled [Open Sans subset](src/test/resources/fixtures/instances/OpenSans-subset.ttf)
supports both weight and width.

```text
wght  min=300.0  default=400.0  max=800.0
wdth  min=75.0  default=100.0  max=100.0
```

To export a condensed bold face from that font, combine both settings.

```java
byte[] condensedBold = font.style().weight(FontWeight.BOLD).width(75).build();
```

The bundled Figtree fonts expose only `wght`. Both `italic(true)` and
`italic(false)` require an `ital` axis. For bold italic Figtree, prepare
`Figtree-Italic-Variable.woff2` and call `font.style().weight(FontWeight.BOLD).build()`.

Omitted axes use the font's defaults. When you call `build()`, unknown
tags, out-of-range values and nonfinite numbers cause an `IllegalArgumentException`.

## Load a file or classpath resource

Use `StaticFont.prepare(path)` for a local file or `StaticFont.prepare(input)`
for an open stream. Both return a reusable font that owns its data. You can
close the stream or delete the file before exporting the first face.

```java
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

import org.pembana.tools.font.FontWeight;
import org.pembana.tools.font.StaticFont;

class FontSources {

    byte[] boldFromFile(Path path) throws IOException {
        StaticFont font = StaticFont.prepare(path);
        return font.style().weight(FontWeight.BOLD).build();
    }

    StaticFont fromClasspath() throws IOException {
        String name = "/fonts/Figtree-Variable.woff2";
        try (InputStream input = FontSources.class.getResourceAsStream(name)) {
            if (input == null) {
                throw new FileNotFoundException(name);
            }
            return StaticFont.prepare(input);
        }
    }
}
```

The path overload opens and closes the file. The stream overload reads from
the current position to the end and leaves the stream open, even on failure.
The caller closes it. Both overloads propagate `IOException` for I/O failures
and reject a null source or null limits with `IllegalArgumentException`.
With multiple overloads, a bare `prepare(null)` is ambiguous at compile time.

Both use the [default byte limits](#limit-font-loading). To supply your own,
call `StaticFont.prepare(path, limits)` or `StaticFont.prepare(input, limits)`.
An oversized stream consumes at most one byte beyond the input limit.

## Handle invalid fonts

[`FontFormatException`](src/main/java/org/pembana/tools/font/FontFormatException.java)
identifies malformed or unsupported font data. It extends `IllegalArgumentException`,
so existing handlers still catch it. Catch the more specific exception first to
distinguish a bad font from an unknown axis, an invalid value or a size limit.
Check both `StaticFont.prepare` and `build()`. A valid directory can point to malformed
glyphs that the converter reads only when exporting a face.

```java
import java.io.IOException;

import org.pembana.tools.font.FontFormatException;
import org.pembana.tools.font.FontWeight;
import org.pembana.tools.font.StaticFont;

class FontCheck {

    String check(byte[] source) throws IOException {
        try {
            StaticFont font = StaticFont.prepare(source);
            font.style().weight(FontWeight.BOLD).build();
            return "Converted";
        }
        catch (FontFormatException ex) {
            return ex.getMessage();
        }
        catch (IllegalArgumentException ex) {
            return "Check the arguments and loading limits";
        }
    }
}
```

Use `getStage()` to distinguish WOFF2 decoding (`WOFF2`), OpenType loading
(`SFNT`), axis definitions (`VARIATIONS`) and face export (`INSTANTIATION`).
`getTableTag()` returns the four-character table identifier or `null`.
`getByteOffset()` returns a zero-based byte position within that table, or
within the source file when there is no tag. A value of `-1` means the
position is unknown. For a compressed stream the position identifies its
start. The original exception is available through `getCause()`. I/O errors
continue to propagate as `IOException`.

## Limit font loading

[FontLimits](src/main/java/org/pembana/tools/font/FontLimits.java) sets two
inclusive limits per source. The Java API and CLI use `FontLimits.DEFAULT`
unless you supply other limits. Both values must be positive byte counts.

| Limit | Default | What counts |
| --- | --- | --- |
| `maxInputBytes` | 64 MiB (67,108,864 bytes) | The complete file, byte array or remaining stream contents. |
| `maxDecodedBytes` | 128 MiB (134,217,728 bytes) | For TTF and OTF, both the file size and the sum of table lengths. For WOFF2, each of the sizes below. |

For WOFF2, the decoder checks the declared SFNT size and independently
computes the size of the SFNT header, directory and padded original tables.
It also limits the exact Brotli output and the sum of the restored table
lengths. Each must fit separately. Rebuilding outlines and using four-byte
glyph offsets can produce more data than the
[WOFF2 header](https://www.w3.org/TR/WOFF2/#woff20Header) declares.
The Brotli buffer also has a maximum length of `Integer.MAX_VALUE - 8` bytes.

To allow 2 MiB of input and 8 MiB of decoded data, supply `FontLimits`
when preparing the font.

```java
FontLimits limits = new FontLimits(2 * 1024 * 1024, 8 * 1024 * 1024);
StaticFont font = StaticFont.prepare(woff2, limits);
byte[] bold = font.style().weight(FontWeight.BOLD).build();
```

Loading fails with `IllegalArgumentException` if a limit is exceeded. A prepared
font passes these checks once. For larger trusted assets, increase the limits
for that call. The path and stream overloads bound the read for you.

**Use trusted fonts.** The limits do not cap total heap, CPU time, temporary
buffers, simultaneous conversions or the exported face size. Compressed,
decoded and restored data can coexist in memory. Malformed fonts may still
exhaust resources, and the converter does not sanitize embedded content.

## Use a coordinate map

If your application already stores coordinates in a map, pass it directly
to `instantiate`. The [`AxisTags`](src/main/java/org/pembana/tools/font/AxisTags.java)
constants work as keys in both coordinate maps and `font.getAxes()`.

```java
var axes = Map.of(AxisTags.WEIGHT, FontWeight.BOLD.getValue());
byte[] fromPrepared = font.instantiate(axes);
byte[] fromSource = StaticFont.instantiate(woff2, axes);
```

Both calls apply the same defaults and validation as `build()`. Pass an
optional `StaticFont.Advances` policy after the map. The overload that
accepts source bytes also accepts `FontLimits` after the policy.

## Use the Java module

On the module path, add this directive to your application's `module-info.java`.

```java
requires org.pembana.tools.font;
```

The [module descriptor](src/main/java/module-info.java) exports only
`org.pembana.tools.font`. The Brotli decoder stays internal. JSpecify is
optional at runtime. Applications using the classpath can use the same JAR
without any module configuration.

If you used the standalone prototype, change imports from `fontinstance` to
`org.pembana.tools.font`.

## Command line

From the module directory after a build, supply an unused output path.
The examples below use the snapshot JAR from `main`. If you built the M1
tag, replace `1.0.0-SNAPSHOT` with `1.0.0-M1` in the JAR name.

The CLI accepts `tag=value` pairs, `--hvar` and optional byte limits.
It checks the file size before reading and bounds the read itself.
For malformed fonts it prints the input path and format diagnostic to
standard error and exits with status 1 before creating the output file.

```sh
java -jar target/pembana-font-tools-1.0.0-SNAPSHOT.jar \
    src/test/resources/fixtures/figtree/Figtree-Italic-Variable.woff2 \
    target/Figtree-BoldItalic.ttf wght=700 \
    --max-input-bytes=2097152 --max-decoded-bytes=8388608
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

The [benchmark](examples/org/pembana/tools/font/example/MeasureFigtree.java)
uses a full JDK to measure elapsed time and thread allocation for four styles.
Run from this module after building.
Both modes include the work of decoding the input fonts in each batch.

```sh
jar=target/pembana-font-tools-1.0.0-SNAPSHOT.jar
mkdir -p target/bench
javac --release 21 -cp "$jar" -d target/bench \
    examples/org/pembana/tools/font/example/MeasureFigtree.java
for mode in single reuse; do
    java -Xms256m -Xmx256m -XX:ActiveProcessorCount=2 -cp "target/bench:$jar" \
        org.pembana.tools.font.example.MeasureFigtree "$mode" src/test/resources/fixtures/figtree
done
```

<details>
<summary>Throughput and allocation with the default loading limits</summary>

Compared with commit `24e0675` on macOS arm64 using Temurin 21.0.10 and
25.0.3. Each pair ran in alternating order with a 256 MiB heap and two
active processors. Rates are the reciprocals of the measured times.

For `MeasureFigtree`, one batch produces four faces. Results are medians
of four runs per JAR and mode using the command above.

| JDK | Mode | Batches/s before | Batches/s after | MiB/batch before | MiB/batch after |
| --- | --- | ---: | ---: | ---: | ---: |
| 21 | Single | 229.8 | 237.4 | 7.073 | 7.089 |
| 21 | Reuse | 291.7 | 301.9 | 6.593 | 6.587 |
| 25 | Single | 215.2 | 234.0 | 6.622 | 6.636 |
| 25 | Reuse | 271.5 | 288.4 | 6.145 | 6.143 |

For [BrotliBenchmark](src/test/brotli/README.md#measure-time-and-allocation),
one operation decodes the table stream of one face. Results use the mean
of two JMH runs per JAR with the script's default settings.

| JDK | Figtree | Decodes/s before | Decodes/s after | KiB/decode before | KiB/decode after |
| --- | --- | ---: | ---: | ---: | ---: |
| 21 | Upright | 2,911 | 2,917 | 94.23 | 94.23 |
| 21 | Italic | 2,787 | 2,767 | 98.31 | 98.31 |
| 25 | Upright | 2,868 | 2,819 | 93.68 | 93.68 |
| 25 | Italic | 2,757 | 2,734 | 97.42 | 97.42 |

Allocation changed by less than 0.3% in every case. Full conversion was
faster in these runs. Decoder throughput varied by less than 2% between
builds, comparable to the variation between repeated runs.

</details>

## Author and source origins

Gunnar Hillert is the author of Pembana™ Font Tools.

The WOFF2 and Brotli readers, variation data, outline readers and parts of the
color handling derive from [Calpano/font-engine](https://github.com/Calpano/font-engine/tree/e4ee0022ce7b4ff0bed58d8826c2c30843e64890).
The adapted files retain their upstream notices. The public API and static
export code handle instancing, rebuilding the font tables and writing checksums.
Keep the [notices](src/main/resources/META-INF/notices) and the runtime resource
`org/pembana/tools/font/internal/brotli/brotli-dictionary.bin` with the compiled library.
