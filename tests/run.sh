#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
javac -d "$d" app/src/main/java/io/motionlab/Signal.java tests/SignalTest.java app/src/main/java/io/motionlab/DetectionVisual.java tests/DetectionVisualTest.java app/src/main/java/io/motionlab/Memad.java tests/MemadTest.java app/src/main/java/io/motionlab/MotionIsolation.java tests/MotionIsolationTest.java
java -cp "$d" io.motionlab.SignalTest
java -cp "$d" io.motionlab.DetectionVisualTest
java -cp "$d" io.motionlab.MemadTest
java -cp "$d" io.motionlab.MotionIsolationTest
