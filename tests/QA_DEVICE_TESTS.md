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
