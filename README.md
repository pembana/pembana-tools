# Pembana™ Tools

[![Maven CI](https://github.com/pembana/pembana-tools/actions/workflows/maven.yml/badge.svg?branch=main)](https://github.com/pembana/pembana-tools/actions/workflows/maven.yml)
[![Maven Central](https://img.shields.io/maven-central/v/org.pembana.tools/pembana-tools)](https://central.sonatype.com/artifact/org.pembana.tools/pembana-tools)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-green)](LICENSE)

Independent Java libraries for Pembana and other applications. The root
[`pembana-tools` POM](pom.xml) manages the build and module versions.
Each library has its own JAR.

| Artifact in `org.pembana.tools` | Purpose |
| --- | --- |
| [`pembana-font-tools`](pembana-font-tools/README.md) | Convert variable WOFF2, TTF and OTF fonts to static TTF or OTF faces in pure Java. |
| [`pembana-fileupload-spring-mvc`](pembana-fileupload-spring-mvc/README.md) | Use Apache Commons FileUpload 2 with Spring MVC 7 for server-side progress, custom storage and upload limits. |
| [`pembana-fileupload-spring-boot`](pembana-fileupload-spring-boot/README.md) | Automatically configure Commons FileUpload in a Spring Boot MVC application using its existing multipart limits. |

## Use in another Maven project

The examples use `org.pembana.tools` version `1.0.0-M2` and require Java 21 or later.
To try the development version, run `./mvnw clean install` from the repository
root and use `1.0.0-SNAPSHOT` instead.

For multipart uploads, choose the [Spring Boot starter](pembana-fileupload-spring-boot/README.md)
or [manual Spring MVC setup](pembana-fileupload-spring-mvc/README.md#spring-mvc-setup).
See how [multipart resolution compares with streaming](pembana-fileupload-spring-mvc/README.md#multipart-resolution-and-streaming).

### Font Tools

Add this dependency to your `pom.xml`. The library uses only `java.base` at runtime.

```xml
<dependency>
    <groupId>org.pembana.tools</groupId>
    <artifactId>pembana-font-tools</artifactId>
    <version>1.0.0-M2</version>
</dependency>
```

**Upgrading from M1.** Change the Maven group ID to `org.pembana.tools` and
update imports to `org.pembana.tools.font`. For modular applications, update
the [module declaration](pembana-font-tools/README.md#use-the-java-module) too.
The artifact ID stays `pembana-font-tools`.

Use the [fluent builder](pembana-font-tools/README.md#export-a-face) for most
conversions. Import `StaticFont` and `FontWeight` from `org.pembana.tools.font`.
This example loads a trusted Figtree font once and builds two TTF byte arrays.

```java
StaticFont font = StaticFont.prepare(Path.of("Figtree-Variable.woff2"));
byte[] regular = font.style().weight(FontWeight.REGULAR).build();
byte[] bold = font.style().weight(FontWeight.BOLD).build();
```

Use `font.style().build()` for the default face. Check
[`font.getAxes()`](pembana-font-tools/README.md#variation-axes) before selecting
a weight, width or other setting. If you already have a
[coordinate map](pembana-font-tools/README.md#use-a-coordinate-map),
pass it directly to `font.instantiate(axes)`.

**API stability.** The public API may change between milestones before
`1.0.0`. Please [tell us](https://github.com/pembana/pembana-tools/issues)
which fonts and applications you use and where you run into trouble.

## Build

Use a current JDK 21 or 25. The Maven wrapper uses Maven 3.10.0.
The build targets Java 21 and includes all test fonts.

```sh
./mvnw clean verify
```

A successful build creates the binary, sources and Javadoc JARs in each
module’s `target/` directory. This font example uses the M2 JAR.
If you built `main`, use `1.0.0-SNAPSHOT` in the JAR name.
Choose an unused output filename.

```sh
java -jar pembana-font-tools/target/pembana-font-tools-1.0.0-M2.jar \
    pembana-font-tools/src/test/resources/fixtures/figtree/Figtree-Variable.woff2 \
    pembana-font-tools/target/Figtree-Bold.ttf wght=700
```

See the [build and contribution guide](CONTRIBUTING.md), [release guide](docs/releasing.md)
and [changelog](CHANGELOG.md).

## Author and license

Gunnar Hillert is the author of Pembana™ Tools.

New contributions use the [Apache License 2.0](LICENSE). Font Tools includes
MIT-licensed code adapted from Calpano/font-engine. See [NOTICE](NOTICE),
[third-party credits](pembana-font-tools/src/main/resources/META-INF/notices/CREDITS.txt)
and [test font provenance](pembana-font-tools/src/test/resources/fixtures/README.md).

FileUpload for Spring MVC adapts Spring Framework 5.3.39 under Apache License 2.0.
See the [Spring source credits](pembana-fileupload-spring-mvc/src/main/resources/META-INF/notices/CREDITS.txt).
