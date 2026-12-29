# Brotli decoder vectors

The cases come from [Google Brotli v1.2.1](https://github.com/google/brotli/tree/db24a98aed38a16de78cc05ca15cdd8dc2a0d92d).
The [MIT notice](../../../../main/resources/META-INF/notices/brotli.txt) accompanies the upstream material.
The Java examples retain Copyright 2015, 2016 Google Inc. All Rights Reserved.

| Source | Decode | Reject |
| --- | ---: | ---: |
| [Compatibility files](https://github.com/google/brotli/tree/v1.2.1/tests/testdata) | 45 | 0 |
| [SynthTest](https://github.com/google/brotli/blob/v1.2.1/java/org/brotli/dec/SynthTest.java) | 27 | 18 |
| [DecodeTest](https://github.com/google/brotli/blob/v1.2.1/java/org/brotli/dec/DecodeTest.java) | 7 | 0 |

The 97 cases include 89 distinct inputs. Preserve original case names, including
numbered variants of `empty` and `x`. The upstream-disabled `testSimplePrefixPlusExtraData`
and stream API tests are outside the suite.

To update, use a full Git checkout of the tagged release. For each
`tests/testdata/*.compressed*` file remove the `.compressed` suffix and any
following numeric extension to find its reference bytes. For the two Java
classes use the byte arrays and expected strings passed to `checkSynth` and
`checkDecodeResource`, taking the low byte of each character as in `TestUtils.readUniBytes`.

In [valid.csv](valid.csv) record the length and SHA-256 of the **upstream expected
bytes**. In [invalid.csv](invalid.csv) record the rejected streams. Store input bytes
as lowercase hexadecimal or, for streams larger than 1024 bytes, in a sibling
`.br` file. Check success, output and rejection against the upstream decoder
before accepting changes. Keep generated inputs and reference data out of production JARs.

## Differential check

[Compare decoded bytes](../../../brotli/README.md#compare-decoded-bytes) explains
how to reproduce the CI comparison against Google's decoder on 240 generated streams.

## Timing and allocation

[Measure time and allocation](../../../brotli/README.md#measure-time-and-allocation)
covers the JMH benchmark, custom inputs and comparisons between builds.
