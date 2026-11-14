#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
javac -d "$d" app/src/main/java/io/motionlab/Signal.java tests/SignalTest.java
java -cp "$d" io.motionlab.SignalTest
