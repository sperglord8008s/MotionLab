# MotionLab 0.1 — Android research prototype

Offline local camera and video analysis. No Internet permission, telemetry, account, or Google Play Services integration. Java 17, CameraX 1.4.2, OpenCV Android 4.12.0. Android 9+; compile/target API 35. Android 16 device execution not yet verified.

## Build
Use Android Studio with SDK 35, JDK 17 and Gradle 8.9, or the GitHub Actions Android debug APK workflow. Download the MotionLab-debug artifact. Debug builds may have different signing keys on different CI runners.

## Pipeline
1. Optional conservative grid-edge luma deblock (4/8/16/32 px), before registration to preserve codec grid.
2. Whole-frame ECC registration against a fixed anchor, only X/Y translation and rotation. Fixed crop; no local deformation. Re-anchor/reset on lost fit or crop overflow. Disable if whole-scene motion is the signal of interest.
3. Motion-gated timestamp-adjusted temporal luma IIR denoise after registration.
4. Laplacian pyramid, approximate Riesz quadrature using centered differences, incremental vector phase, causal bandpass, amplitude reliability weighting, optional confidence-weighted 3x3 smoothing, capped phase rotation and reconstruction. Original approximation, not an exact Riesz transform, FrAM or FastDMM.
5. Add luma difference to registered RGB, or monochrome output.

## Usage
Tap Camera or Open video. Adjust each stage independently, tap preview to hide settings, inspect split and residual views, save PNG. Additional phase gain is not a calibrated physical displacement multiplier. Diagnostics show sampling and processing FPS and rigid fit parameters. Imported video uses nominal CFR timestamps and frame-index retrieval, not PTS-accurate sequential decoding. No MP4 output, GPU/neural acceleration, high-speed capture, arbitrary lens selection or manual hardware camera controls yet. CameraX may drop frames; temporal filtering can suppress true motion. No guarantee that reconstructed motion is physical.

## Verification
Run bash tests/run.sh for pure Java signal tests. Android compile/device tests remain outstanding until CI runs. Research references:
- https://people.csail.mit.edu/nwadhwa/phase-video/
- https://people.csail.mit.edu/nwadhwa/riesz-pyramid/
- https://github.com/kaist-ami/Fast-MM
- https://arxiv.org/abs/2609.04502

## v0.1.1 live pipeline revision
Separate acquisition/processing executors with a one-frame latest mailbox. Default 360 px live processing long edge, adjustable 240/360/480/720/native. Sampling rate is calculated from accepted capture timestamps; no nominal 30 Hz indication on reset. History survives gaps up to 2 seconds; explicit reset count and phase warmup indication. Residual is signed difference centered at 128. Low-resolution live mode trades spatial detail for throughput; for codec-aligned deblocking use native resolution on compressed sources. Debug APK signing may differ from previous build; if installation fails with a signature mismatch, uninstall the previous version first. On-device performance remains to be tested.
