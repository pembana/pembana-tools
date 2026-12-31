# Pembana™ Tools changelog

## Unreleased

**Breaking change for Font Tools.** The parent POM and libraries now use the
Maven group ID `org.pembana.tools`. When upgrading from M1, change the group ID,
update Java imports and any `requires` directive to `org.pembana.tools.font`,
and recompile. The artifact ID and CLI arguments are unchanged.

**[Pembana FileUpload for Spring MVC](pembana-fileupload-spring-mvc/README.md)** brings the
Spring 5.3.39 Commons multipart resolver to Spring MVC 7 and Apache Commons
FileUpload 2. It supports server-side progress, custom storage and eager or
lazy parsing. The resolver accepts multipart POST by default. Applications
can enable additional methods.

**[Pembana FileUpload for Spring Boot](pembana-fileupload-spring-boot/README.md)**
automatically selects the Commons resolver in Spring MVC applications. It
reuses Boot's multipart settings, adds Commons limits and supports progress
listeners, storage factories and ordered resolver customizers.

## 1.0.0-M1

The first milestone of Pembana™ Tools introduces **Pembana Font Tools**, a pure
Java library and CLI that convert variable WOFF2, TTF and OTF fonts into static
TTF or OTF files. You can export regular and bold faces from one font for a PDF.

### ⚠️ Before You Start

- Use Java 21 or later and add
  [`com.pembana.tools:pembana-font-tools:1.0.0-M1`](https://central.sonatype.com/artifact/com.pembana.tools/pembana-font-tools/1.0.0-M1)
  from Maven Central.
  The JAR works on the classpath and as the Java module `com.pembana.tools.font`.
  Only `java.base` is required at runtime. [Module setup](pembana-font-tools/README.md#use-the-java-module)
- Use trusted, single-face fonts. The default limits allow 64 MiB of input and
  128 MiB of decoded data. [Loading limits](pembana-font-tools/README.md#limit-font-loading)
- The public API may change before `1.0.0`. If you used the standalone prototype,
  change imports from `fontinstance` to `com.pembana.tools.font`.
  [Share feedback on M1](https://github.com/pembana/pembana-tools/issues)

### ⭐ New Features

- Prepare a font once with `StaticFont.prepare` and reuse it across threads.
  Load from a byte array, `Path` or `InputStream`. Font Tools closes files it
  opens and leaves caller-provided streams open.
  [80871b0](https://github.com/pembana/pembana-tools/commit/80871b0)
- Export a bold face with `font.style().weight(FontWeight.BOLD).build()`.
  Discover supported axes with `getAxes()`, use `AxisTags` for standard tags,
  or set a custom axis with `.axis(tag, value)`.
  [dc98516](https://github.com/pembana/pembana-tools/commit/dc98516)
- Set byte limits with `FontLimits` in Java or use `--max-input-bytes` and
  `--max-decoded-bytes` on the command line.
  [209c5d8](https://github.com/pembana/pembana-tools/commit/209c5d8)
- Catch `FontFormatException` to identify the stage that failed and, when
  available, the table and byte offset. Existing `IllegalArgumentException`
  handlers still work. [e143ae3](https://github.com/pembana/pembana-tools/commit/e143ae3)

### 🐞 Bug Fixes

- Reject duplicate axes, incomplete axis and named instance records, inconsistent
  glyph counts and truncated metrics. The TrueType reader also rejects repeated
  contour endpoints and excess flag, point or delta counts.
  [2f53874](https://github.com/pembana/pembana-tools/commit/2f53874)
- Load WOFF2 fonts with transformed horizontal metrics even when the outlines and
  offsets retain their original encoding. Reject unsupported transforms,
  inconsistent glyph offsets and malformed horizontal metrics.
  [WOFF2 tests](https://github.com/pembana/pembana-tools/blob/v1.0.0-M1/pembana-font-tools/src/test/java/com/pembana/tools/font/FontInputTests.java)
- Reject redundant Brotli length encodings and trailing bytes inside the declared
  compressed stream. Bytes outside that range remain unaffected.
  [Brotli tests](https://github.com/pembana/pembana-tools/blob/v1.0.0-M1/pembana-font-tools/src/test/java/com/pembana/tools/font/internal/brotli/BrotliDecoderTests.java)

### 📔 Documentation

- [Export a face](pembana-font-tools/README.md#export-a-face) with the fluent
  builder or [use a coordinate map](pembana-font-tools/README.md#use-a-coordinate-map)
  with `instantiate`. See the [standard variation axes](pembana-font-tools/README.md#variation-axes).
- [Load files and classpath resources](pembana-font-tools/README.md#load-a-file-or-classpath-resource),
  [handle invalid fonts](pembana-font-tools/README.md#handle-invalid-fonts)
  or [run the CLI](pembana-font-tools/README.md#command-line).
- Review [supported formats and limitations](pembana-font-tools/README.md#supported-data-and-limitations)
  and the [release guide](docs/releasing.md).

### 🔨 Compatibility Checks

- Tests on JDK 21 and 25 compare glyph mappings, bounds and horizontal metrics
  against FontTools at 15 positions across three fonts, each with two advance
  width policies.
  [Reference comparisons](pembana-font-tools/src/test/resources/fixtures/instances/README.md)
- The Brotli suite covers 97 offline cases. CI also compares 240 generated
  streams with Google's Java decoder.
  [Decoder comparisons](pembana-font-tools/src/test/brotli/README.md#compare-decoded-bytes)

### ❤️ Contributors

- [Gunnar Hillert](https://github.com/ghillert)

Font Tools includes code adapted from Max Völkel’s Calpano/font-engine.
[Source credits](pembana-font-tools/README.md#author-and-source-origins)
