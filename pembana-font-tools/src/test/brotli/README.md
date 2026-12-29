# Brotli decoder tools

Use `compare.sh` to check decoded bytes and `benchmark.sh` to measure the cost
of decoding. Both scripts test the **packaged Font Tools JAR**. Rebuild it after
changing the decoder.

| File | What it does |
| --- | --- |
| [compare.sh](compare.sh) | Checks the Google Brotli revision, builds the upstream C encoder and compiles Google's Java decoder with the comparison driver. |
| [CompareBrotli.java](com/pembana/tools/font/internal/brotli/CompareBrotli.java) | Generates samples, invokes the encoder and checks each Java decoder against the original bytes. |
| [benchmark.sh](benchmark.sh) | Resolves JMH through the [`brotli-benchmark` Maven profile](../../../pom.xml), compiles the benchmark and passes extra arguments to JMH. |
| [BrotliBenchmark.java](com/pembana/tools/font/internal/brotli/BrotliBenchmark.java) | Loads and validates each input before timing a single Pembana decode into a fresh byte array. |

The scripts compile these Java files in temporary directories so the upstream
decoder and benchmark harness stay out of the library. During a regular Maven
build, [BrotliCompatibilityTests](../java/com/pembana/tools/font/internal/brotli/BrotliCompatibilityTests.java)
runs [97 offline reference cases](../resources/fixtures/brotli/README.md).
[CI](../../../../.github/workflows/maven.yml) also runs the comparison.
Timing runs are optional.

## Compare decoded bytes

Start at the repository root with Bash, Git, a C compiler (`cc`) and JDK 21 or 25.
Clone the reference sources after building because `clean` removes `target/`.
If you already have a checkout of v1.2.1, pass its path as the first argument.

```sh
./mvnw clean verify
git clone --depth 1 --branch v1.2.1 https://github.com/google/brotli.git target/google-brotli
bash pembana-font-tools/src/test/brotli/compare.sh target/google-brotli \
    pembana-font-tools/target/pembana-font-tools-1.0.0-SNAPSHOT.jar
```

Four samples (empty, multilingual, pseudorandom and repetitive) × 12 quality
levels (0–11) × five window settings (10, 16, 17, 22 and 24) give 240 streams.
Pembana decodes each stream at offsets 0, 1, 3 and 7 in a larger buffer to check
that surrounding bytes do not affect the result.

A successful run prints `Both decoders matched the original bytes for 240 streams.`
An output mismatch identifies the decoder, sample size, quality and window.
Pembana mismatches also report the buffer offset.

## Measure time and allocation

After building, start at the repository root and switch to the module directory.
The Java Microbenchmark Harness (JMH) runs two JVMs per input. Each uses
four warmup iterations and five measurement iterations of 250 ms each.

The benchmark uses the compressed table streams in the bundled upright and
italic Figtree WOFF2 files. It checks each decoded length and SHA-256 digest
before measurement. For full font conversion, see
[MeasureFigtree](../../../README.md#measure-repeated-conversion).

```sh
cd pembana-font-tools
jar=target/pembana-font-tools-1.0.0-SNAPSHOT.jar
bash src/test/brotli/benchmark.sh "$jar" -rf json -rff target/after.json
```

To test a different stream, supply a `.br` file and put the expected decoded bytes
in a sibling `.raw` file with the same stem. For example, the following command
reads both `example.br` and `example.raw`.

```sh
bash src/test/brotli/benchmark.sh "$jar" -p input=/path/to/example.br
```

Read `BrotliBenchmark.decode` as average microseconds per decode and
`gc.alloc.rate.norm` as bytes allocated per decode. For a before-and-after
comparison, save the original JAR outside `target/` before rebuilding. Run the
same command with each JAR and a separate JSON output file. Repeat in reverse
order on the same JDK and otherwise idle hardware to gauge run-to-run variation.
