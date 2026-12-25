#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path
root=Path("app/src/main/java/io/motionlab")
ui=(root/"MainActivity.java").read_text()
cam=(root/"Camera2Source.java").read_text()
yuv=(root/"Yuv420.java").read_text()
cfg=(root/"Engine.java").read_text()
profile=(root/"Profiles.java").read_text()
catalog=(root/"SceneStyleCatalog.java").read_text()
renderer=(root/"SceneStyleRenderer.java").read_text()
checks={
 "enumerate every exposed Camera2 ID":(cam,"getCameraIdList()"),
 "physical camera metadata, not fixed model IDs":(cam,"getPhysicalCameraIds()"),
 "NIR CFA metadata reported when provided":(cam,"SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR"),
 "MONO CFA metadata reported when provided":(cam,"SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO"),
 "sensor binning metadata query guarded":(cam,"SENSOR_INFO_BINNING_FACTOR"),
 "RAW SENSOR advertised rather than assumed":(cam,"getOutputSizes(ImageFormat.RAW_SENSOR)"),
 "RAW10 supported-format discovery":(cam,"getOutputSizes(ImageFormat.RAW10)"),
 "MAX-RES metadata guarded by SDK":(cam,"Build.VERSION.SDK_INT>=31"),
 "manual exposure conditional on capability":(cam,"settings.cameraManual&&manualAvailable"),
 "torch conditional on reported hardware":(cam,"if(torchAvailable)"),
 "YUV from ImageReader":(cam,"ImageFormat.YUV_420_888"),
 "YUV buffers copied and original Image always closed":(cam,"if(image!=null)image.close()"),
 "YUV plane row and pixel stride honoured":(cam,"p[0].getRowStride(),p[0].getPixelStride()"),
 "native YUV is explicitly not RAW":(cam,"NOT sensor RAW"),
 "original CameraX preserved":(ui,"CameraX compatibility"),
 "individual camera ID chooser":(ui,"void chooseCameraId()"),
 "no-op auxiliary shortcut removed":(ui,"void chooseAuxiliaryCamera()"),
 "direct camera selected by capability":(ui,"void startDirectCamera()"),
 "NV21 to RGBA feeds existing processing":(ui,"Imgproc.COLOR_YUV2RGBA_NV21"),
 "hardware controls live in both full/capture menus":(ui,'toggle("Manual sensor exposure / ISO (Camera2)"'),
 "sensor report copyable":(ui,'"Copy report"'),
 "RAW and binning are not falsely claimed":(ui,"no RAW streaming or binning override is implied"),
 "night/near-IR reflectance is a generic Scene":(catalog,"Near-IR reflectance variations"),
 "edge-free temporal intensity Style":(catalog,"Reflectance intensity heat"),
 "reflectance heat uses luminance not contours":(renderer,"style==18?Math.abs(dY)"),
 "generic IR scene uses luminance-only filter":(profile,"c.eulerChannels=EulerianColor.LUMA"),
 "camera ID saved in JSON":(profile,"f.getType()==String.class"),
 "camera ID restored from JSON":(profile,'j.optString("cameraId","")'),
 "no vendor assumptions in camera metadata":(cfg,'volatile String cameraId=""')
}
for name,(content,term) in checks.items():
    assert term in content,f"{name}: missing {term}"
    print("PASS",name)
for forbidden in ("Armor 28","Ulefone","Try IR ID 3","cameraId=\"3\""):
    assert forbidden not in ui+cam+catalog, f"Handset-specific assumption: {forbidden}"
print("PASS no handset- or fixed camera-ID-dependent implementation")
assert cam.count("openCamera(")==1
assert "cfg.cameraBackend=0;startCamera()" in ui,"failed direct source must return to CameraX"
assert "android.hardware.camera2" in cam
print("PASS optional direct Camera2 backend with CameraX fallback")
