#!/usr/bin/env bash
# @author Gunnar Hillert
# Run from pembana-font-tools. Any extra arguments go to JMH.
set -euo pipefail

jar=${1:?Pass the packaged pembana-font-tools JAR}
shift
../mvnw -q -Pbrotli-benchmark dependency:build-classpath -Dmdep.outputFile=target/jmh-classpath.txt
classpath="$jar:$(cat target/jmh-classpath.txt)"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac --release 21 -cp "$classpath" -processor org.openjdk.jmh.generators.BenchmarkProcessor \
  -d "$work" "$(dirname "$0")/com/pembana/tools/font/internal/brotli/BrotliBenchmark.java"
java -cp "$work:$classpath" org.openjdk.jmh.Main 'BrotliBenchmark.decode' \
  -foe true -t 1 -f 2 -wi 4 -i 5 -w 250ms -r 250ms -prof gc \
  -jvmArgs '-Xms256m -Xmx256m -XX:ActiveProcessorCount=2' "$@"
