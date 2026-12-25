# MotionLab — free and open-source Android motion inspection

![MotionLab hummingbird icon](branding/motionlab-hummingbird.svg)

**License:** [AGPL-3.0-only](LICENSE). Official releases are intended to remain free of charge, offline and without ads, tracking, subscriptions or paid tiers. See [project principles](PROJECT_PRINCIPLES.md) and [third-party notices](THIRD_PARTY_NOTICES.md).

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

## v0.2.0: hybrid compute, profiles and export
- Actual GLES 3.1 compute shader implementation of the existing phase approximation, with persistent FP32 band history, two passes and a CPU/GPU numerical self-test. Auto falls back to CPU if context/shader initialization, numerical agreement or runtime execution fails. Not a full GPU pipeline: ECC, pyramids, image reconstruction and buffer transfers still run on the CPU. GPU device verification and performance measurements pending.
- CPU fallback uses a selectable 1–16 worker row-parallel phase engine; OpenCV thread count is also configurable. Diagnostics report backend, ECC, MA and total stage timings. No thermal protection overrides.
- Ten editable application presets: general, slow machinery, structural deflection, structural vibration, fine mechanical vibration, pulse, respiration, airflow/flutter, maximum tripod sensitivity, handheld. Preset frequency bounds are requested, not guaranteed sample bandwidth. The effective upper bound is limited by accepted frame timestamps. These are starting settings, not calibrated engineering or clinical measurements.
- Named profiles stored locally; JSON import/export with schema and range validation. Existing controls remain adjustable.
- Processed view MP4 recording and local video export using MediaCodec and an EGL encoder input surface, hardware AVC preferred. Silent output, original capture timestamps or nominal CFR for imports. Live export may drop frames; file export uses backpressure. Video canvas dimensions are fixed by the first frame, odd dimensions adjusted to even, subsequent frames letterboxed. The app provides a completed temporary file for SAF destination selection. Encoder compatibility needs device testing. PNG remains available.
- FastDMM/FrAM, exact Riesz kernels, NPU acceleration, PTS-accurate sequential source decoding, raw/processed synchronized tracks, high-speed camera modes and zero-copy entire GPU pipeline are still future work. The current phase method is the same approximate signal model as v0.1.1, now with alternative compute implementations.

## v0.2.2 — Chroma Detection Views (experimental)
Added four display modes, used identically for camera preview, imported clips, PNG and processed MP4 output:
- **Motion Chroma**: warm-red for positive and cyan for negative band-limited reconstructed-vs-clean luminance residuals. Colours DO NOT encode physical displacement direction, speed, or physiological state.
- **Motion Glow**: coloured motion fringes on a black background.
- **Motion Heatmap**: magnitude-only colour scale (blue/cyan/yellow/red).
- **Edge Vision**: **ILLUSTRATIVE ONLY**, a stylised static gradient/edge enhancement intended to resemble contour/fringing effects. It highlights stationary edges and is not evidence of motion.

Controls: residual threshold, colour visibility gain, temporal peak-hold decay, edge-selectivity, overlay opacity and background darkening. These values save/load with named JSON profiles; two built-in presets demonstrate both detection and illustrative styles. Existing original/amplified/residual modes remain. The detector uses motion-amplification residual and a local luminance-gradient gate; thresholding and pseudo-colour are interpretive and need validation against noise, exposure changes, compression artefacts and rolling shutter. The effective camera sampling rate still limits the temporal band. For rigorous measurements, use the aligned-original and residual views to cross-check. Tests include zero-motion high-contrast scenes, red/cyan signed fringes, thresholding, persistence, black-background glow, and static edge-style separation. No proprietary code/assets were copied.

## v0.2.3 — independent MEMAD RGB temporal amplification

A 48-second reference capture and the two controls `Background attenuation` and `Motion amplification` suggest the example application is [Motion Camera by Tap Zap App](https://play.google.com/store/apps/details?id=com.anonymous.motioncamera). Its public listing explicitly describes the motion-enhancement by moving-average differencing (MEMAD) model. The underlying open published algorithm is [Henning U. Voss, *Real-time motion amplification on mobile devices*](https://arxiv.org/abs/2206.08422). This is an original clean implementation of the formula, not copied proprietary code, and it remains AGPL-3.0-only.

MEMAD is a separate engine from MotionLab's phase magnification. For each colour channel `k` in gamma-encoded RGB:

`output_k(t) = clamp(beta * input_k(t) + alpha * (input_k(t) - mean(previous_m_frames[k])))`

Default `alpha = 4.27`, `beta = 0.54`, `m = 5` match controls visible in the reference capture. This is a high-pass temporal colour/intensity differencer. It produces edge-colour fringes when objects move because adjacent pixels acquire different temporal histories. Those fringes do not prove a separate Eulerian chrominance algorithm.

Display modes: (9) **MEMAD RGB** as in the reference paper and (10) **MEMAD signed difference** centred on neutral grey (ignores beta). Processing channels: RGB (published reference), luminance-only and chrominance-only (original diagnostic extensions). The latter removes the difference in weighted RGB luma from each per-channel difference but does not compensate camera white-balance drift. Importantly, MEMAD has **no fixed frequency-band cutoff controls**: its window and the effective accepted camera frame rate set a broad temporal high-pass response. In those modes the separate phase magnifier is bypassed.

Order: optional original-grid deblock -> whole-frame rigid registration -> motion-gated RGB temporal denoise (if enabled) -> MEMAD RGB differencing -> preview/PNG/MP4 export. Denoising can suppress true weak motion and is **off** in the two added MEMAD presets. Stabilization is also independent and may suppress global subject movement.

A fixed-size ring of previous frames is maintained; the original diagnostic multiframe reference is not copied. Window sizes 1..12. The source is offline, no telemetry. Tests cover published RGB formula, independent channels, stationary input, chroma-only, signed difference, history-reset and ring bounds. No device performance benchmark yet.

## v0.2.4 — live motion isolation and adaptive background masks

New output modes on both live camera and local file inputs; PNG/MP4 capture the selected view:
- **Motion-only / original** (11): stationary pixels precisely black; detected moving pixels retain their RGB values.
- **Motion-only / MEMAD enhanced** (12): stationary pixels black; detected moving regions receive the independent MEMAD channel amplification.
- **Motion segmentation / mask** (13): black/white diagnostic mask, recommended first when tuning.
- **Motion-only / phase amplified** (14): phase magnifier operates normally, then only locally active pixels are composited over black.

These are genuinely masked outputs, not merely darkened ordinary images. The same detector feeds every mode.

Methods (user selectable):
- **Temporal only (default):** frame-to-frame luminance and RGB chromatic change, with a robust global median-luminance correction. A subject that comes to rest disappears once optional hold time expires.
- **Adaptive background:** a slowly learned per-pixel background model, with foreground learning gated so moving objects do not immediately erase themselves. An object can remain visible after stopping because it still differs from the background.
- **Intersection:** requires both temporal activity and background discrepancy; more selective but can miss weak movement.

The process runs after existing rigid global registration and optional temporal luma denoising. Controls: sensitivity threshold, mask feather, background learning time, trail half-life, chroma sensitivity, 3x3 spatial support, opacity and detection method. Settings are JSON-profile compatible; five presets added. Profiles can be used for both live capture and imported-video processing.

**Limitations:** segmentation is not a calibrated displacement measurement. Rolling shutter, parallax, inaccurate registration, auto-exposure/white-balance shifts, reflections, shadows and low-light sensor noise can create apparent movement. The median brightness correction only compensates near-uniform global intensity change. Very slow motion may be missed by temporal detection; use the background method when relevant. All detection is at the actual processing resolution. The first frame establishes the reference and is normally black. The foreground mask is computed on the CPU, even with the GPU phase backend enabled.

The implementation is original project code under AGPL-3.0-only, with no proprietary code or assets.

## v0.2.5 — workspace redesign and MotionLab spectral identity

Three always-accessible tabs are now placed immediately beneath the persistent preview:
1. **Showcase** (initial tab): seven curated high-impact looks—Motion Spotlight, Electric Contours, Heat Trails, Invisible Vibration, Colour Pulse, MEMAD Classic, Structural Scan. Each card offers Apply look and Apply & fine tune, which opens the relevant expert section.
2. **All Controls:** every previous setting (41 original labelled controls) retained with its full range and explanatory (?) text. Eight expandable groups cover camera/file actions, compute, display, visualisation, MEMAD, motion isolation, stabilisation/denoise/deblock and phase amplification. Expand/Collapse All controls are provided.
3. **Capture:** camera/file source, record/stop, PNG export, file-to-MP4 processing, saving last MP4 and saved JSON profiles, with direct access to the existing preset catalog.

Profiles apply complete parameter sets through the existing `Profiles.preset` / `Profiles.apply` pipeline and retain the ability to modify every parameter. Switching tabs does not reset temporal history or processing parameters. Changes made through a manual control mark the setup "Custom settings"; source frames and exports remain available on every page. We verified labels against the pre-redesign source: **41/41 labels retained**.

**Branding:** a textless temporal light-bulb mark with cyan/magenta phase echoes, a warm-white intensity core and an RGB-spectrum oscillation. See [branding artwork](branding/motionlab-mark.svg), [usage notes](branding/README.md) and Android native vector adaptive launcher icon. A monochrome vector also supplies themed-icon/badge treatment. The art is designed for recognition at small sizes; the complex SVG is for branding, not the mobile drawable. All original project assets are AGPL-3.0-only.

This release changes app organisation, branding and preset selection; the underlying motion-processing algorithms remain unchanged. Actual device layout and icon legibility still require testing.

## v0.2.6 — usable workspace and spectral hummingbird identity

**Workflow:** The persistent preview now sits above three tabs. **Showcase** opens by default with seven distinct visual modes; **All Controls** retains every one of the prior 41 setting labels; **Capture** contains live capture, local input, PNG, processed video, and profile management. Tapping the preview expands it; tap again to restore tabs.

**Quick Tune:** At the top of Showcase, relevant controls are selected according to the active output engine (MEMAD, phase, contour, or motion isolation). These are shortcuts to the existing engine variables, not simplified replacements: changes are synchronized with the complete controls and the saved JSON profile. **Reapply look** restores the last selected showcase preset; **All expert settings** opens its matching group. No setting becomes read-only or hidden from manual editing.

**Expert search:** Type in the new search bar to locate a control or section by its name. Matched groups expand; clearing the search shows all groups. The previous eight groups, full parameter ranges, help buttons, batch/export actions and raw/processed display modes are unchanged.

**Branding:** The launcher, Android 12+ splash, in-app header and themed monochrome badge use a new **spectral hummingbird** motif, reflecting the user-selected neon hummingbird direction. The earlier lightbulb SVG remains in `branding/` as alternative artwork; the new [SVG master](branding/motionlab-hummingbird.svg) is original AGPL-3.0-only art and a simplified safe-area Android vector is included. The launcher mark is symbolic, not a scientific measurement.

**Verification:** The CI pipeline runs JVM signal-processing tests, showcase index tests, a regression guard for 41 original controls, and XML/resource integrity checks prior to building a debug APK. Android emulator and actual Ulefone interactive testing are still pending.

The v0.2.6 release is a UX/identity update, not an announcement of neural or frequency-selective chrominance engines. Those remain subsequent development.

## v0.2.7 — frequency-selective Eulerian chrominance + cleaner motion isolation

**New independent Eulerian engine:** A causal temporal bandpass is applied separately to the per-pixel luminance (Y), blue difference (U=B-Y), and red difference (V=R-Y) histories of the rigid-registered original RGB frame. The implementation subtracts two exponential low-pass responses evaluated with actual accepted frame intervals: `B(t) = LP_high(x,t) - LP_low(x,t)`. The low/high cutoff controls are distinct from those of the phase magnifier and from MEMAD's frame-count differencing. The high cutoff is limited to 45% of observed per-frame sampling rate, with a clear diagnostic when the band cannot be represented. A 3×3 spatial filter acts only on residuals, not on the original image. Optional per-channel motion-gated temporal input denoising and a residual noise gate are provided. The algorithm is original pure-Java source under AGPL-3.0-only, not a copy of proprietary software.

Choose which signal channels to amplify: **chrominance only**, **luminance only**, or **mixed**, with independently adjustable gain for Y, U and V. The output can be a directly enhanced image (mode 15), a signed residual centred at neutral grey (mode 16) or motion-isolated colour enhancement on pure black (mode 17). Outputs pass through the existing live preview, local file input, PNG and silent AVC/MP4 export.

**Motion-isolation cleanup:** Two user-optional 4-connected operations now apply after detection: remove motion islands smaller than a configured area in processed pixels; fill enclosed holes smaller than another configurable area. Zero disables either operation, preserving original behaviour. They are applied only to the mask, not to camera pixels or rigid geometry. Both are shared by the older isolation views and the new Eulerian-isolated mode.

**Profiles:** Three new technical defaults — Eulerian Colour Pulse (0.7–2.5 Hz), Slow Colour Changes (0.1–0.7 Hz) and Colour Motion on Black (0.4–5 Hz) — plus an eighth Showcase look, Spectral Isolation. The previous Colour Pulse Showcase now uses **true frequency-selective colour filtering**, while MEMAD Classic remains available unchanged. Existing JSON profile schema 1 remains readable with defaults for new fields; all new parameters round-trip through named profiles and JSON export.

**Important limitations:** No chroma amplification is clinically or structurally diagnostic. Ambient light flicker, camera automatic white balance and exposure, video compression and rolling shutter can mimic signals. Very slow band limits require long history warm-up; high frequencies require sufficient actual sampling rate. Colour processing currently runs on the CPU in registered RGB space, not as a GPU zero-copy stage. Source-file video decoding remains nominal-CFR, not PTS-exact; high-band interpretations may be inaccurate on variable frame-rate files. The image format is 8-bit sRGB-like gamma RGB, rather than physically linear camera radiance. Spatial colour smoothing and masks can erase real microscopic structure. Validate against the original unprocessed view.

**Tests:** JVM checks of static scenes, grayscale/chroma separation, temporal passband/out-of-band responses, Nyquist guard, residual neutrality, reset, and input validation; mask tests for speck removal, enclosed-hole filling and untouched image borders. Android compilation and device performance are tracked separately.

## v0.2.8 — stable preview layout and full diagnostics

Fixed rapid vertical resizing of the live preview when changing technical diagnostics wrap between different numbers of lines. The camera preview retains its existing weighted area, but its sibling diagnostic panel now has an explicit 52 dp height, limited to two ellipsized lines. The currently selected profile label has a fixed 28 dp height and one ellipsized line. Changes in frequency, FPS, thermal status, or backend can no longer alter these areas' measured heights and move the image.

The complete untruncated real-time diagnostics still exist: tap the compact diagnostics to read the entire message in a scrollable dialog. Tap the current profile label for its full name. Camera/video statuses and processing failures also use the same stable update path. No processing, full expert controls or recording/export options were removed.

Automated checks verify fixed heights, wrapped/ellipsized limits, detailed-diagnostics access and absence of uncontrolled diagnostic updates. On-device resizing and orientation behavior still need verification.

## v0.2.9 — independent Scene and Style workflow

**Scene** is the input/signal axis. It selects *which changes are important*: temporal frequency targets, processing engine (phase displacement, frequency-selective Eulerian YUV, or RGB MEMAD), sensitivity, stabilization, noise suppression and spatial scales. Includes **12** coherent targets across general mechanical movement, slow structural response, fine vibration, airflow/flutter, biological-pattern respiration and pulse-like colour fluctuation, slow chromatic shifts and illumination flicker. Biological scenes are exploratory visual tools, **not medical or physiological instruments**. Actual camera frame rate and the Nyquist limit still govern usable temporal bands.

**Style** is the independent output axis. **18** rendering treatments are grouped under **Motion** (enhanced movement, fringes, heat, subject isolation, mask, trails, background subtraction, illustrative edges), **Colour** (enhanced colour, signed difference, chromatic heat, fringe overlay, colour foreground on black), and **Combined** (spectral overlay, isolated spectral effect, heat isolation, original/result split). Switching Style does not replace the Scene's chosen signal engine or frequency band, and does not reset its temporal histories. Only selecting a new Scene or altering processing/geometry constraints resets the relevant history.

The Scene and Style pages occupy the existing Showcase tab. Quick Tune is collapsed by default to avoid burying the choices. The selected pair appears beneath the preview. Every previous **raw display mode**, the **22 legacy technical presets**, the **8 prior Showcase looks**, every manual setting/help description, and local capture/export remain accessible. Eight recommended Scene+Style pairings are provided as convenient starting points. Old profiles remain readable because the JSON schema stays at version 1 with optional new fields; new saved profiles include `sceneStyle`, `sceneId`, `sceneEngine`, `styleId` and all manual overrides.

The underlying phase, MEMAD and Eulerian algorithms are preserved, but a common independent renderer takes their processed RGB and the original globally registered frame to apply a Style. A shared foreground model is maintained each frame regardless of selected Style, minimizing mask history discontinuity when changing appearance. The detection and rendering remain CPU-side and may reduce live FPS. No neural engine or GPU zero-copy path is claimed.

**Signal interpretation caveats:** biological-pattern amplification is not a validated medical measurement; heat colours are relative effect magnitudes, not temperature, physical displacement, pulse rate or velocity. Scene responses depend on frame timestamps, capture stability, lighting, auto-exposure, rolling shutter and compression. Illustrative static Edge Vision can highlight edges with no motion. Watch actual diagnostics and compare against the original image.

**Verification:** Pure-JVM tests enumerate and validate all scenes, all styles and pairings; exercise output dimensions, alpha, original/processed split, black background compositing, signed difference and illustration behavior. Static regressions ensure the full expert list, old presets and profile access remain intact, and switching Style does not mutate or reset Scene parameters. Android debug compilation remains an independent CI step.
