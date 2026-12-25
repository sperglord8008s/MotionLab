#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path
m=Path("app/src/main/java/io/motionlab/MainActivity.java").read_text(encoding="utf-8")
must={
 "fixed diagnostics height":"root.addView(diagnostics,new LinearLayout.LayoutParams(-1,dp(52)))",
 "maximum two diagnostic lines":"diagnostics.setMaxLines(2)",
 "diagnostic truncation":"diagnostics.setEllipsize(TextUtils.TruncateAt.END)",
 "fixed selected profile height":"root.addView(selectionLabel,new LinearLayout.LayoutParams(-1,dp(28)))",
 "single line profile label":"selectionLabel.setSingleLine(true)",
 "profile truncation":"selectionLabel.setEllipsize(TextUtils.TruncateAt.END)",
 "complete diagnostic storage":"fullDiagnostics=fullText",
 "complete diagnostic details dialog":'.setMessage(fullDiagnostics)',
 "central diagnostic updater":'setDiagnostics(r.diagnostic+report+" • "+cameraLockStatus+exportStatus)',
 "stable video completion notification":'setDiagnostics(fullDiagnostics+" • end of file',
}
for reason,token in must.items():
    assert token in m, f"{reason} missing"
    print(f"PASS {reason}")
assert "diagnostics.append(" not in m, "Uncontrolled growing diagnostic append"
assert m.count("diagnostics.setText(")==1, "Only setDiagnostics may directly update the diagnostic text"
assert "image=new ImageView(this)" in m and "new LinearLayout.LayoutParams(-1,0,1)" in m, "Weighted image layout changed"
print("PASS preview can no longer be resized by unbounded status text")
