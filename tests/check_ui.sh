#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")/.."
main=app/src/main/java/io/motionlab/MainActivity.java
profiles=app/src/main/java/io/motionlab/Profiles.java

# A static regression check: the expert screen must retain EVERY control label
# that existed before the workspace UI redesign. The Android compile is separate.
while IFS= read -r label; do
  [[ -z "$label" ]] && continue
  if ! grep -Fq "$label" "$main"; then
    printf "MISSING ORIGINAL CONTROL: %s\n" "$label" >&2
    exit 1
  fi
done <<'ORIGINAL_CONTROLS'
Compute backend
CPU threads
Registration long edge (px)
ECC iteration limit
Display
Live processing long edge (px)
Detection threshold (luma)
Detection visibility gain
Detection hold / decay (seconds)
Edge selectivity (luma gradient)
Overlay strength (%)
Background darkening (%)
MEMAD motion amplification
MEMAD background attenuation
MEMAD history frames
MEMAD channels
Motion-mask detection method
Motion-mask sensitivity threshold
Mask softness / feather
Background learning time (seconds)
Motion trail half-life (seconds)
Minimum local support (pixels)
Colour-motion sensitivity
Motion mask opacity (%)
Whole-frame rigid stabilization
Crop per edge (%)
Temporal luma denoise
Denoise strength (%)
Noise scale (luma units)
Deblock strength (%)
Deblock grid (pixels)
Deblock threshold
Phase magnification
Additional motion gain
Low cutoff (Hz)
High cutoff (Hz)
Pyramid levels
Maximum added phase (rad)
Phase reliability weighting
Spatial phase smoothing
Monochrome
ORIGINAL_CONTROLS
for text in 'SHOWCASE' 'ALL CONTROLS' 'CAPTURE' 'buildExpertControls' \
  'buildShowcase' 'buildCapture' 'applyShowcase' 'section(' 'showTab(' \
  'Saved profiles' 'Process & export video' 'Save last MP4' 'Save PNG' \
  'Record / Stop' 'Flip camera' '480p / 720p' \
  'Whole-frame rigid stabilization' 'Temporal luma denoise' \
  'QUICK TUNE' 'Search all 41 settings' 'buildQuickTune' 'filterExpertSections' \
  'lastShowcase' 'brandIcon' 'Reapply look' \
  'Eulerian channel selection' 'Eulerian lower frequency (Hz)' \
  'Eulerian upper frequency (Hz)' 'Eulerian luminance gain (Y)' \
  'Eulerian blue-difference gain (U)' 'Eulerian red-difference gain (V)' \
  'Remove motion specks below (pixels)' 'Fill enclosed mask holes up to (pixels)' \
  'Eulerian colour isolated on black' '09  Eulerian colour bandpass' \
  'Scene  +  Style' '1  SCENE' '2  STYLE' 'Motion' 'Colour' 'Combined' \
  'Recommended Scene + Style pairings' 'Quick Tune ▼' 'SIGNAL_KEYS' \
  'chooseClassicLook' 'showcaseCard' 'SCENE  ' 'STYLE  ' \
  'Live AE (exposure) lock' 'Live AWB (white balance) lock' \
  'Camera lock details' 'applyCameraLocks' \
  'Direct Camera2' 'Camera processing source' 'Select camera ID' \
  'Bayer / RAW report' 'Standard camera torch' \
  'Manual camera ISO' 'Manual exposure (milliseconds)' \
  'Request ISP noise reduction / edge OFF' \
  'Explore mono / NIR'; do
  grep -Fq "$text" "$main" || { echo "Missing UI feature $text" >&2; exit 1; }
done
grep -Fq 'static final String[] NAMES' "$profiles"
echo "PASS All 41 original expert controls retained"
echo "PASS All tab, export, camera and profile actions retained"
