# Camera capture architecture (v0.3.1)

## Hardware-independent capability discovery

CameraX RGBA is the universal compatibility path. Direct Camera2 YUV_420_888 is optional and enumerates camera IDs using CameraManager; the program never assumes which ID corresponds to a physical lens, night-vision module, or other auxiliary camera. CameraCharacteristics can advertise sensor colour-filter information, including MONO and NIR patterns. These are not independently verified spectral measurements.

## Format boundaries

**CameraX RGBA:** processed 8-bit colour delivered by CameraX.
**Camera2 YUV_420_888:** processed planes with independent row and pixel strides. Yuv420 packs these to NV21; OpenCV converts them to RGBA for the existing motion engines. This is not sensor RAW and may still contain demosaicing, pixel binning, sharpening, spatial/temporal NR, denoising and colour/tonal corrections.
**RAW_SENSOR, RAW10, RAW12:** inspected as output-format capabilities only. No RAW ImageReader, DNG capture, true unbinned remosaic toggle or RAW video encoder has been implemented. Standard Android controls do not guarantee that a phone exposes its native high-resolution Bayer output.

## Illumination

The standard Camera2 `FLASH_MODE_TORCH` uses a camera-reported flash unit and generally produces visible light. Dedicated IR LEDs may use proprietary control interfaces, and are not assumed to work with this option. No proprietary vendor sysfs writes or root privileges are attempted. For near-IR work, validate emitter wavelength and optical safety, especially for invisible IR.

## Failure behavior

When a requested camera is not public, choose an accessible public camera. If opening or configuring a direct YUV session fails, return to CameraX. A malformed or missing YUV frame is dropped and the app continues; all source Images close in finally blocks. An odd crop is rejected rather than silently misaligning 4:2:0 chroma data. Features requiring explicit support (MANUAL_SENSOR, AE/AWB lock, flash, ISP controls) are requested conditionally.

## Signal validation

Monochrome/NIR reflectance scenes use frequency-selective luminance processing, not RGB chroma to detect a non-existent colour distinction. The output is uncalibrated and influenced by camera noise, illumination drift, auto processing, rolling shutter and motion. Medical/vital-sign claims are not justified.
