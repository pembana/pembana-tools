# Changelog

## Unreleased

The first milestone of **Pembana Font Tools** converts trusted variable WOFF2,
TTF and OTF fonts into static TTF or OTF files in pure Java. For example, you
can export regular and bold faces from one font for use in a PDF.

Use Java 21 or later and add
[`com.pembana.tools:pembana-font-tools:1.0.0-M1`](https://central.sonatype.com/artifact/com.pembana.tools/pembana-font-tools/1.0.0-M1)
to your project, or try the [command line](pembana-font-tools/README.md#command-line).
The public API may change before `1.0.0`. We welcome
[feedback on M1](https://github.com/pembana/pembana-tools/issues).

### Working with fonts

- [Prepare a font once](pembana-font-tools/README.md#export-a-face) with
  `StaticFont.prepare` and reuse it across threads. Export a bold face with
  `font.style().weight(FontWeight.BOLD).build()` or pass a coordinate map to
  `instantiate`.
- Discover [variation axes](pembana-font-tools/README.md#variation-axes) with
  `getAxes()`. Use `AxisTags` for standard tags and `StyleBuilder.axis` for
  custom settings.
- [Load a font from a `Path` or `InputStream`](pembana-font-tools/README.md#load-a-file-or-classpath-resource).
  Font Tools closes files it opens and leaves caller-provided streams open.
- [Configure loading limits](pembana-font-tools/README.md#limit-font-loading)
  for the Java API or CLI. The defaults allow 64 MiB of input and 128 MiB of
  decoded data.
- [`FontFormatException`](pembana-font-tools/README.md#handle-invalid-fonts)
  identifies the stage that failed and reports the font table and byte offset
  when available. Existing `IllegalArgumentException` handlers still work.
- Use the JAR on the classpath or as the [Java module](pembana-font-tools/README.md#use-the-java-module)
  `com.pembana.tools.font`. Only `java.base` is required at runtime.

### Fixed

- Font preparation rejects duplicate variation axes and incomplete axis or
  named instance records. Export reports inconsistent glyph counts, truncated
  metrics and invalid variation data with the affected table and byte offset.
- The TrueType reader rejects repeated contour endpoints and excess flag,
  point or delta counts that could previously produce an incorrect outline.
- WOFF2 fonts with transformed horizontal metrics now load when glyph outlines
  and offsets are stored in their original form.
- The WOFF2 reader rejects unsupported transform versions, inconsistent glyph
  offset tables and malformed transformed horizontal metrics.
- Brotli decoding rejects redundant length encodings and trailing bytes inside
  the declared compressed stream. Bytes outside that range remain unaffected.

### Compatibility checks

- [Offline FontTools comparisons](pembana-font-tools/src/test/resources/fixtures/instances/README.md)
  check glyph mappings, outline bounds and horizontal metrics for TrueType and
  CFF2 sources, including simultaneous changes in weight and width.
- The Brotli decoder runs against 97 offline reference cases. CI also compares
  generated streams with Google's Java decoder.
