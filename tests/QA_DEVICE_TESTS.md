# MotionLab on-device acceptance checks — v0.3.0

Tests here must be performed on actual devices. GitHub Actions builds the APK and runs synthetic JVM tests but does not measure live FPS, optical stability or vendor camera lock support.

1. **Source and basic preview:** Open back camera, front camera, and a local H.264 clip. Preview remains stable while dynamic diagnostics change. Capture PNG and a short silent MP4.
2. **Scene vs Style independence:** Set Scene to pulse-like colour. Switch Style between Enhanced RGB, Signed Difference, Colour Heat, and Before/After. The reported 0.7–2.5 Hz Scene band and Eulerian engine stay unchanged. Repeat with phase-based machinery Scene; record the effective sampled FPS.
3. **Masks:** Use Moving Subject Only and Spectral Isolation. After switching from a nonmasked Style, one black reference frame is expected; movement should then appear. Change to unmasked and check full diagnostics reads “mask bypassed” and mask time approximately 0 ms.
4. **Motion trails:** Set Manual Motion Trail Half-life to 0.10 seconds. Switch to Motion Trails (temporary min half-life 0.55 seconds), then back to Motion Subject Only. Verify the manual 0.10 s value has not been overwritten.
5. **Camera AE/AWB:** Point at a stationary matte target under steady indoor lighting. Let the camera meter for several seconds, then enable AWB lock; inspect the camera-lock details. Change lighting colour and compare with AWB auto. Repeat AE lock under varying overall brightness. Supported request != verified sensor stability. Try the front camera and inspect unsupported results, if any.
6. **Performance:** At 360px and 480px long-edge, compare live FPS and per-stage times for plain enhanced Style vs spectral blackout. Record thermal status after extended processing. Disable and re-enable GPU if appropriate.
7. **Profile compatibility:** Export custom Scene + Style with both camera lock flags, import it and verify the flags and other parameters. Load a pre-v0.2.9 JSON profile and confirm it remains in legacy mode. Reopen an imported video: camera lock flags must have no effect.
8. **Failure conditions:** Simulate a scene with abrupt exposure change, a single-pixel light artifact, fast handheld pan, and a moving object that stops. Compare temporal-only vs adaptive background. Verify UI never mistakes an illustrative static edge effect for physical motion.

Report any crash with the exact APK version, Scene, Style, source type, last few diagnostics lines, and Android logcat if available. The app is non-clinical and not a calibrated vibration measurement device.

## Generic Camera2 and reflectance regression (v0.3.1)

- On two dissimilar Android devices, check both **CameraX RGBA** and **direct Camera2 YUV** backends, enumerate camera IDs, and select a secondary/tele/macro/monochrome sensor if publicly exposed. Do not assume IDs are numeric or stable across devices/firmware. Confirm the app does not offer RAW recording or binning override when merely displaying support metadata.
- Copy the **sensor capability report**; verify CFA, ISO, manual sensor support, output sizes and physical IDs against the selected camera. If a camera advertises NIR or MONO, treat it as a metadata hint pending optical validation; absence of those flags does not preclude useful sensitivity.
- Compare stabilization/preview FPS for processed CameraX RGBA vs Camera2 YUV. A camera may fail to supply a desired YUV stream; verify fallback to CameraX remains functional.
- In Camera2 mode test standard white torch, AE/AWB locks, manual ISO/exposure and NR/edge OFF requests separately. Request only supported values and observe diagnostics. Dedicated IR emitters may be inaccessible.
- Use a flat, steadily illuminated grayscale patch with subtle modulated intensity, then Scene **Near-IR reflectance variations** and Style **Reflectance intensity heat**. Verify a coherent periodic heat response away from edges. Compare unprocessed view and a uniform lighting flicker control.
- Repeat with a near-IR-sensitive camera under controlled, appropriately safe illumination when available. Do not treat apparent skin pulsation as a clinical rate or vital-sign measurement.

## Signal Inspector acceptance checks — v0.3.2

1. With **CameraX** and then **direct Camera2 YUV**, enable Signal Inspector in Capture. Place ROI over a flat patch by tapping the preview; verify the visual marker and numerical ROI/reference values change appropriately. The marker should NOT appear in exported PNG/MP4.
2. Select a uniform static surface. Toggle an overhead light slowly. The global reference should move alongside the ROI; the normalized trace should be much less affected by uniform intensity changes. Separate local shading is **not** expected to cancel.
3. Use a safe, visible intensity-modulated light source with a known 1–2 Hz frequency. Compare the reported dominant spectral component after ~8–15 seconds to an independently known source frequency. Do not infer physiological measurements from skin without controlled validation.
4. Change camera, source resolution or reopen the source: the probe should reset rather than mixing unrelated sensor histories. Source timestamps and preview rotation must not invert/shift the intended ROI.
5. In Capture, copy CSV trace and check monotonic `t_seconds` and non-empty ROI/reference values. Exported files must remain unaffected by the screen-only marker. Check that imported files still work even with the probe enabled; the probe only analyses live-camera frames.
6. Challenge clipping (near-white saturated patch), a low-light/noisy patch, handheld motion and unstable FPS. Inspect warnings for saturation, weak peaks, aliasing and irregular timing.
