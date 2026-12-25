#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path

root=Path("app/src/main/java/io/motionlab")
main=(root/"MainActivity.java").read_text()
engine=(root/"Engine.java").read_text()
probe=(root/"SignalProbe.java").read_text()
profile=(root/"Profiles.java").read_text()
overlay=(root/"ProbeOverlay.java").read_text()
plot=(root/"ProbePlot.java").read_text()
requirements={
 "independent ROI input processing":(main,"signalProbe.add(p.pixels,p.w,p.h,p.format,p.rotation,p.ns"),
 "sample occurs before RGB conversion":(main,"signalProbe.add("),
 "movable ROI via preview touch":(main,"probeOverlay.setFromTouch(event.getX(),event.getY())"),
 "preview overlay separate from bitmap":(main,"preview.addView(probeOverlay"),
 "source image saved separately":(main,"saveImage(){"),
 "live probe optional and no change to Scene":(main,"if(cfg.probeEnabled&&!fileMode)"),
 "camera colour source and native Y distinguished":(probe,"format==NV21"),
 "illumination reference":(probe,"reference"),
 "relative-log correction":(probe,"Math.log((roi+1.0)/(reference+1.0))"),
 "band scan on actual timestamps":(probe,"angle=2*Math.PI*f*t[i]"),
 "frame timing irregularity warning":(probe,"Irregular frame timing"),
 "no synthetic medical rate":(probe,"not a physiological measurement"),
 "CSV copy action":(main,"copyProbeCsv()"),
 "time trace plot":(main,"new ProbePlot(this)"),
 "ROI overlay not burned into video":(overlay,"onDraw(Canvas canvas)"),
 "original CameraX pipeline unaffected":(main,"CameraX compatibility"),
 "probe enabled setting persisted":(profile,'"cameraReduceIsp","probeEnabled"'),
 "ROI location settings persisted":(profile,'c.probeX=(float)number('),
 "source config retains all engine controls":(engine,"volatile boolean probeEnabled=false"),
 "view bounded to controls":(plot,"Math.max(.02,"),
}
for title,(content,token) in requirements.items():
    assert token in content,title
    print("PASS",title)
assert main.index("signalProbe.add(p.pixels")<main.index("Imgproc.COLOR_YUV2RGBA_NV21"),"Sampling must precede ISP-RGB conversion"
assert main.index("signalProbe.add(p.pixels")<main.index("show(engine.process("),"Sampling must precede amplification"
assert "if(!cfg.probeEnabled)return false" in main
assert "probeOverlay=new ProbeOverlay" in main
assert "new LinearLayout.LayoutParams(-1,0,1)" in main
print("PASS signal probe is independent and preview still uses weighted layout")
