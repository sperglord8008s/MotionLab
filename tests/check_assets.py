#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path
import xml.etree.ElementTree as ET

base=Path("app/src/main")
android="{http://schemas.android.com/apk/res/android}"
required=[
  base/"res/drawable/ic_motionlab_foreground.xml",
  base/"res/drawable/ic_motionlab_badge.xml",
  base/"res/mipmap-anydpi-v26/ic_launcher.xml",
  base/"res/values/styles.xml",
  base/"res/values-v31/styles.xml",
  base/"AndroidManifest.xml",
  Path("branding/motionlab-hummingbird.svg"),
  Path("branding/motionlab-mark.svg")
]
for p in required:
    assert p.exists(),f"Missing artwork/theme asset: {p}"
    ET.parse(p)
    print("PASS valid XML/SVG:",p)
manifest=ET.parse(base/"AndroidManifest.xml").getroot()
application=manifest.find("application")
assert application.attrib[android+"theme"]=="@style/MotionLabTheme"
assert application.attrib[android+"icon"]=="@mipmap/ic_launcher"
assert application.attrib[android+"roundIcon"]=="@mipmap/ic_launcher"
adaptive=ET.parse(base/"res/mipmap-anydpi-v26/ic_launcher.xml").getroot()
assert adaptive.tag=="adaptive-icon"
assert adaptive.find("foreground").attrib[android+"drawable"]=="@drawable/ic_motionlab_foreground"
assert adaptive.find("monochrome").attrib[android+"drawable"]=="@drawable/ic_motionlab_badge"
for folder in ("values","values-v31"):
    styles=ET.parse(base/f"res/{folder}/styles.xml").getroot()
    assert any(item.attrib.get("name")=="MotionLabTheme" for item in styles.findall("style"))
print("PASS launcher, themed badge and platform styles")
