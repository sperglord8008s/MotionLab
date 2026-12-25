#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""Static regression checks for v0.3.0 performance and camera controls.
These checks complement (but cannot replace) Android compilation/device tests.
"""
from pathlib import Path
root=Path("app/src/main/java/io/motionlab")
engine=(root/"Engine.java").read_text()
ui=(root/"MainActivity.java").read_text()
renderer=(root/"SceneStyleRenderer.java").read_text()
profiles=(root/"Profiles.java").read_text()
cases={
    "Scene compositor is opt-in": ("engine", "boolean composer=cfg.sceneStyle"),
    "foreground only when needed": ("engine", "if(maskNeeded){"),
    "mask skipped for non-foreground styles": ("engine", "SceneStyleCatalog.needsForeground(style)"),
    "no stale foreground on return": ("engine", "isolator.reset();foregroundActive=false"),
    "motion-trail hold does not rewrite the scene": ("engine", "style==6?Math.max(cfg.isolationHold,.55f):cfg.isolationHold"),
    "only necessary phase output allocated": ("engine", "boolean needsModified="),
    "legacy greyscale buffer bypassed": ("engine", "if(!composer&&mode<DetectionVisual.CHROMA)"),
    "separate mask and style timing": ("engine", "tStyle/1e6,tMask/1e6"),
    "mask bypass explicit diagnostics": ("engine", 'mask bypassed'),
    "raw RGB fast render": ("renderer", "if(style==0||style==9)return 0"),
    "masked RGB direct render": ("renderer", "if(style==3||style==4||style==5||style==7||style==13)"),
    "split original direct render": ("renderer", "if(style==17)"),
    "camera AE lock control": ("ui", 'toggle("Live AE (exposure) lock"'),
    "camera AWB lock control": ("ui", 'toggle("Live AWB (white balance) lock"'),
    "selected camera support query": ("ui", "Camera2CameraInfo.from(boundCamera.getCameraInfo())"),
    "camera supports controlled lock request": ("ui", "Camera2CameraControl.from(active.getCameraControl()).setCaptureRequestOptions"),
    "wait for initial metering on reopen": ("ui", "postDelayed(()->{"),
    "locks only apply to live source": ("ui", "if(fileMode||boundCamera==null)"),
    "status is not invented on request failure": ("ui", "Camera lock request failed: "),
    "camera lock flag loaded with profile": ("profiles", '"cameraAeLock","cameraAwbLock"'),
}
sources={"engine":engine,"ui":ui,"renderer":renderer,"profiles":profiles}
for name,(path,term) in cases.items():
    assert term in sources[path],f"Missing: {name}"
    print("PASS",name)
start=ui.index("    void applyStyle(int id){")
end=ui.index("    void chooseRecipe(){",start)
style=ui[start:end]
assert "cfg.isolationHold=" not in style, "Changing Style must never overwrite Scene hold"
assert "cfg.generation++" not in style and "engine.reset" not in style
print("PASS Changing Style neither resets Scene nor mutates its persistence settings")
assert engine.index("if(maskNeeded){") < engine.index("isolator.detect(original,clean")
assert engine.index("byte[] base=null;") < engine.index("if(!composer&&mode<DetectionVisual.CHROMA)")
print("PASS Mask and buffer optimizations are behind explicit processing guards")
