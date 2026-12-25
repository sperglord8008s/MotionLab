#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
javac -d "$d" app/src/main/java/io/motionlab/Signal.java tests/SignalTest.java app/src/main/java/io/motionlab/DetectionVisual.java tests/DetectionVisualTest.java app/src/main/java/io/motionlab/Memad.java tests/MemadTest.java app/src/main/java/io/motionlab/MotionIsolation.java tests/MotionIsolationTest.java app/src/main/java/io/motionlab/ShowcaseCatalog.java tests/ShowcaseCatalogTest.java app/src/main/java/io/motionlab/EulerianColor.java tests/EulerianColorTest.java app/src/main/java/io/motionlab/SceneStyleCatalog.java app/src/main/java/io/motionlab/SceneStyleRenderer.java tests/SceneStyleTest.java app/src/main/java/io/motionlab/Yuv420.java tests/Yuv420Test.java app/src/main/java/io/motionlab/SignalProbe.java tests/SignalProbeTest.java
java -cp "$d" io.motionlab.SignalTest
java -cp "$d" io.motionlab.DetectionVisualTest
java -cp "$d" io.motionlab.MemadTest
java -cp "$d" io.motionlab.MotionIsolationTest
java -cp "$d" io.motionlab.ShowcaseCatalogTest
java -cp "$d" io.motionlab.EulerianColorTest
java -cp "$d" io.motionlab.SceneStyleTest
java -cp "$d" io.motionlab.Yuv420Test
java -cp "$d" io.motionlab.SignalProbeTest
bash tests/check_ui.sh
python3 tests/check_assets.py
python3 tests/check_stable_layout.py
python3 tests/check_scene_style.py
python3 tests/check_camera_and_render.py
python3 tests/check_direct_camera.py
python3 tests/check_signal_probe.py
