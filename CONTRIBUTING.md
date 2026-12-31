# Contributing to Pembana™ Tools

Run the Maven wrapper from the repository root with a current JDK 21 or 25.
The standalone [parent POM](pom.xml) manages Java settings, Maven plugin
versions and shared test dependencies. Each module declares its own runtime
dependencies.

```sh
./mvnw clean verify
./mvnw -pl pembana-font-tools -am clean verify
./mvnw -pl pembana-fileupload-spring-mvc -am clean verify
./mvnw -pl pembana-fileupload-spring-boot -am clean verify
```

Maven checks Spring Java style and runs the standard Error Prone checks on both
main and test sources. NullAway checks JSpecify nullability in both source sets.
Compiler warnings fail the build locally and in CI on JDK 21 and 25.

JaCoCo requires at least 80% line and instruction coverage and 75% branch
coverage per module. Test successful conversion and rejection of malformed inputs.
Use a full suite for coverage. The font tests include all required fixtures.
To exercise another copy of the same Figtree files, set `-Dfigtree.dir` to their
absolute directory.

The [OpenPDF tests](pembana-font-tools/src/test/java/org/pembana/tools/font/OpenPdfFigtreeTests.java)
generate regular, bold, italic and bold italic Figtree faces from the bundled
WOFF2 files. They reopen each PDF to check the embedded TrueType font, Unicode
text and glyph widths. OpenPDF is a test dependency only.

The [FontTools reference comparisons](pembana-font-tools/src/test/resources/fixtures/instances/README.md)
check exported glyph mappings, bounds and horizontal metrics offline. Python is
needed only to regenerate the reference data when the fixtures change.

The [Brotli compatibility suite](pembana-font-tools/src/test/resources/fixtures/brotli/README.md)
runs 97 reference cases offline. See the [Brotli decoder tools](pembana-font-tools/src/test/brotli/README.md)
to reproduce the CI comparison with Google's Java decoder or measure decoding
time and allocation locally.

Each module writes test reports under `target/surefire-reports`, coverage under
`target/test-results/coverage/jacoco` and the dependency tree to
`target/dependencies.txt`. CI checks the packaged artifacts, including the CLI,
runtime dependency boundary and license notices.

The [FileUpload consumer](pembana-fileupload-spring-mvc/src/it/consumer) tests
the packaged JAR twice during `verify`. It starts a server on a random loopback
port with Spring MVC 7.0, then with Spring Boot 4.2 and Spring MVC 7.1. See
`pembana-fileupload-spring-mvc/target/it/consumer/build.log` for both runs.

The [starter tests](pembana-fileupload-spring-boot/src/test/java/org/pembana/tools/multipart/autoconfigure)
use Boot's auto-configuration discovery and an embedded server on a random
loopback port. They check parser selection, property binding, progress and
upload limits, including an early servlet parameter lookup.

Use the [header](src/checkstyle/header.txt) on new sources. Mark packages
`@NullMarked`, declare intentional nulls with JSpecify and document public APIs
and tests.

Use `@author Gunnar Hillert` in type and package Javadoc for Gunnar Hillert’s
work on Pembana Tools. Credit other authors by name for their contributions.
Preserve upstream attribution when adapting code and include the origin and
license for new test fixtures.

Keep the parent POM focused on shared settings. Add libraries under their
own Maven artifact and Java package. Keep application-specific services, PDF
renderers and tenant rules in applications that consume these libraries.

The optional `versions` and `security` profiles run the update report and
dependency scan. The security scan uses the configured Maven NVD server or
`NVD_API_KEY` environment variable. Keep credentials outside the checkout.
Deployment is disabled by default. See the [release guide](docs/releasing.md)
for local staging, signed dry runs and Maven Central publication.
