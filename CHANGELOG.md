# Changelog

## Unreleased

### Added

- [Offline FontTools comparisons](pembana-font-tools/src/test/resources/fixtures/instances/README.md)
  check glyph mappings, outline bounds and horizontal metrics for TrueType and
  CFF2 sources, including simultaneous changes in weight and width.
- Pembana Font Tools now ships as the [Java module](pembana-font-tools/README.md#use-the-java-module)
  `com.pembana.tools.font`. It keeps the existing module name and exports only
  the public font package.
- [`StaticFont.prepare`](pembana-font-tools/README.md#load-a-file-or-classpath-resource)
  accepts a `Path` or `InputStream` with default or custom byte limits. It closes
  files it opens and leaves caller-provided streams open.
- [`FontFormatException`](pembana-font-tools/README.md#handle-invalid-fonts)
  reports malformed or unsupported fonts with the failing stage and any known
  table or byte offset. Existing `IllegalArgumentException` handlers still work.
- Pembana Font Tools converts trusted variable WOFF2, TTF and OTF fonts to
  static TTF or OTF faces. The Java API and command line require Java 21 or later.
- A prepared font can be reused across threads to generate multiple styles.
- Font loading now defaults to 64 MiB of input and 128 MiB of decoded data.
  [Configure the limits](pembana-font-tools/README.md#limit-font-loading)
  for one-shot conversion, reusable preparation or the command line.
- The Brotli decoder runs against 97 offline reference cases. CI also compares
  generated streams with Google's Java decoder.

### Fixed

- WOFF2 fonts with transformed horizontal metrics now load when glyph outlines
  and offsets are stored in their original form.
- The WOFF2 reader rejects unsupported transform versions, inconsistent glyph
  offset tables and malformed transformed horizontal metrics.
- Brotli decoding rejects redundant length encodings and trailing bytes inside
  the declared compressed stream. Bytes outside that range remain unaffected.
