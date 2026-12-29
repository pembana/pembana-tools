#!/usr/bin/env bash
# @author Gunnar Hillert
# Run with a local checkout of google/brotli and the packaged JAR.
set -euo pipefail

google=${1:?Pass the google/brotli v1.2.1 Git checkout}
jar=${2:?Pass the packaged pembana-font-tools JAR}
revision=db24a98aed38a16de78cc05ca15cdd8dc2a0d92d
if [[ $(git -C "$google" rev-parse HEAD) != "$revision" ]]; then
  echo "Expected google/brotli v1.2.1 ($revision)" >&2
  exit 1
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cc -O2 -I"$google/c/include" "$google"/c/{common,dec,enc}/*.c "$google/c/tools/brotli.c" -lm -o "$work/brotli"
sources=()
for source in "$google"/java/org/brotli/dec/*.java; do
  [[ ${source##*/} == *Test*.java ]] || sources+=("$source")
done
javac --release 21 -cp "$jar" -d "$work" "${sources[@]}" \
  "$(dirname "$0")/com/pembana/tools/font/internal/brotli/CompareBrotli.java"
java -cp "$work:$jar" com.pembana.tools.font.internal.brotli.CompareBrotli "$work/brotli" "$work"
