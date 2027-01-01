# Pembana™ Tools changelog

## Unreleased

## 1.0.0-M2

M2 brings Apache Commons FileUpload 2 to Spring MVC 7 and Spring Boot 4.2.
You can track how many bytes reach your application and choose where to
store incoming files while keeping your existing `MultipartFile` controllers.
Font Tools moves to the new `org.pembana.tools` namespace.

### ⚠️ Before You Start

- **Breaking change for Font Tools users upgrading from M1.** Change the Maven
  group ID from `com.pembana.tools` to `org.pembana.tools`. Update imports and
  the Java module name from `com.pembana.tools.font` to `org.pembana.tools.font`,
  then recompile. The artifact ID and CLI arguments are unchanged.
  [Module setup](pembana-font-tools/README.md#use-the-java-module)
- Use Java 21 or later. Both upload libraries use Apache Commons FileUpload
  `2.0.0-M5`, itself a milestone. The MVC resolver requires Jakarta Servlet 6.1.
- The Boot starter activates automatically. Review
  [parser ownership](pembana-fileupload-spring-boot/README.md#parser-ownership-and-opting-out)
  if another servlet needs container multipart parsing.

### ⭐ New Features

- **[FileUpload for Spring MVC](pembana-fileupload-spring-mvc/README.md#spring-mvc-setup)**
  adds `pembana-fileupload-spring-mvc`. Register a `CommonsMultipartResolver`
  to parse uploads eagerly or on first access. The default is POST only.
  You can enable other methods and set limits on requests, files and parts.
- **[Server-side progress](pembana-fileupload-spring-mvc/README.md#progress-at-the-server)**
  reports bytes read by the application. This is useful when a proxy buffers
  an upload and the browser reaches 100% before the application starts reading.
- **[Custom storage](pembana-fileupload-spring-mvc/README.md#storage-and-cleanup)**
  lets you supply a `FileItemFactory` to stage parts in your own store or
  compute a checksum while receiving a file.
- **[FileUpload for Spring Boot](pembana-fileupload-spring-boot/README.md#getting-started)**
  adds `pembana-fileupload-spring-boot`. The starter uses
  `spring.servlet.multipart` settings and adds Commons options under
  `pembana.fileupload`. Supply a progress listener, storage factory or
  [resolver customizers](pembana-fileupload-spring-boot/README.md#extension-points)
  as Spring beans.

### 📔 Documentation

- [Migrate from Spring 5.3](pembana-fileupload-spring-mvc/README.md#migrating-from-spring-53)
  and trace the [original Spring Framework 5.3.39 sources and tests](pembana-fileupload-spring-mvc/README.md#project-provenance).
- [Compare multipart resolution and streaming](pembana-fileupload-spring-mvc/README.md#multipart-resolution-and-streaming)
  to decide when to use the resolver or consume parts directly.

### 🔨 Compatibility Checks

- The [consumer tests](pembana-fileupload-spring-mvc/src/it/consumer/pom.xml)
  run the packaged MVC library with Spring MVC 7.0 and with Spring Boot 4.2
  on Spring MVC 7.1. The build runs on JDK 21 and 25.

### ❤️ Contributors

- [Gunnar Hillert](https://github.com/ghillert)

The MVC library adapts code and tests from the Spring Framework contributors.
[Source credits](pembana-fileupload-spring-mvc/src/main/resources/META-INF/notices/CREDITS.txt)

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
