# Pembana™ Tools

[![Maven CI](https://github.com/pembana/pembana-tools/actions/workflows/maven.yml/badge.svg?branch=main)](https://github.com/pembana/pembana-tools/actions/workflows/maven.yml)

Independent Java libraries for Pembana and other applications. The root
[`pembana-tools` POM](pom.xml) manages the build and module versions.
Each library has its own JAR.

| Artifact in `com.pembana.tools` | Purpose |
| --- | --- |
| [`pembana-font-tools`](pembana-font-tools/README.md) | Convert variable WOFF2, TTF and OTF fonts to static TTF or OTF faces in pure Java. |

## Build

Use a current JDK 21 or 25. The Maven wrapper uses Maven 3.10.0.
The build targets Java 21 and includes all test fonts.

```sh
./mvnw clean verify
```

A successful build creates the binary, sources and Javadoc JARs in
`pembana-font-tools/target/`. To try a conversion from the repository root,
choose an unused output filename.

```sh
java -jar pembana-font-tools/target/pembana-font-tools-1.0.0-SNAPSHOT.jar \
    pembana-font-tools/src/test/resources/fixtures/figtree/Figtree-Variable.woff2 \
    pembana-font-tools/target/Figtree-Bold.ttf wght=700
```

## Use in another Maven project

Run `./mvnw clean install` at the root to install the parent and library in
your local Maven repository. The current version is a development snapshot.

```xml
<dependency>
    <groupId>com.pembana.tools</groupId>
    <artifactId>pembana-font-tools</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

See the [font API and examples](pembana-font-tools/README.md),
[build and contribution guide](CONTRIBUTING.md), [release guide](docs/releasing.md)
and [changelog](CHANGELOG.md).

## Author and license

Gunnar Hillert is the author of Pembana™ Tools.

New contributions use the [Apache License 2.0](LICENSE). Font Tools includes
MIT-licensed code adapted from Calpano/font-engine. See [NOTICE](NOTICE),
[third-party credits](pembana-font-tools/src/main/resources/META-INF/notices/CREDITS.txt)
and [test font provenance](pembana-font-tools/src/test/resources/fixtures/README.md).
