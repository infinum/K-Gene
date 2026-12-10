#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 2 ]; then
    echo "usage: [KGENE_GRADLE_COMMAND=<gradle>] $0 <sample> <kotlinVersion>" >&2
    exit 2
fi

sample="$1"
kotlin_version="$2"
tolerance_points=3
root="$(cd "$(dirname "$0")/.." && pwd)"
expected_file="$root/samples/expected-score.properties"
report="$root/samples/$sample/build/kgene/report/kgene-report.json"

expected="$(grep "^$sample.score=" "$expected_file" | cut -d= -f2)"
if [ -z "$expected" ]; then
    echo "no expected score for sample '$sample' in $expected_file" >&2
    exit 2
fi

gradle_command="${KGENE_GRADLE_COMMAND:-$root/gradlew}"

rm -rf "$root/samples/$sample/build/kgene"
"$gradle_command" -p "$root/samples/$sample" kgeneRun -Pkgene -Pkotlin.version="$kotlin_version"

actual="$(python3 -c 'import json,sys; print(round(json.load(open(sys.argv[1]))["score"] * 100, 1))' "$report")"
echo "sample $sample on Kotlin $kotlin_version: score $actual points, expected $expected (tolerance $tolerance_points)"

python3 - "$actual" "$expected" "$tolerance_points" <<'PY'
import sys
actual, expected, tolerance = map(float, sys.argv[1:4])
sys.exit(0 if abs(actual - expected) <= tolerance else 1)
PY
