#!/usr/bin/env bash
set -euo pipefail
# Launch under the shared benchmark lock; the calling shell supplies verified Maven settings.
: "${DYNAMISGPU_BENCHMARK_LOCK_FD:?run under the shared benchmark lock}"
if (( $# < 2 )); then echo 'usage: benchmark.sh CORPUS_DIRECTORY OUTPUT.csv [JMH options...]' >&2; exit 2; fi
corpus=$(cd "$1" && pwd)
result=$2
shift 2
tool=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$tool/../.." && pwd)
mvn -q -f "$root/pom.xml" -pl dynamis-meshopt-codec -Pcodec-benchmark test-compile dependency:build-classpath \
    -Dmdep.outputFile=target/benchmark.classpath
target="$root/dynamis-meshopt-codec/target"
cp="$target/classes:$(cat "$target/benchmark.classpath")"
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
javac -cp "$cp" -processorpath "$cp" -processor org.openjdk.jmh.generators.BenchmarkProcessor \
    -d "$build" "$tool/CodecBenchmark.java"
java -cp "$build:$cp" org.openjdk.jmh.Main CodecBenchmark -t 1 -f 2 -wi 5 -i 10 -w 1s -r 1s \
    -jvmArgsAppend "-Dcodec.corpus=$corpus" -rf csv -rff "$result" "$@"
python3 "$tool/check-throughput.py" "$corpus" "$result"
