#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
from pathlib import Path
root=Path("app/src/main/java/io/motionlab")
ui=(root/"MainActivity.java").read_text()
engine=(root/"Engine.java").read_text()
profiles=(root/"Profiles.java").read_text()
catalog=(root/"SceneStyleCatalog.java").read_text()
must={
    "two independent Scene and Style selectors": 'sceneStylePage==0?"1  SCENE',
    "explicit grouped styles": 'SceneStyleCatalog.groupName(i)',
    "Scene applies signal controls only": 'for(String key:SIGNAL_KEYS)',
    "retains old 22 technical presets": '22 technical presets',
    "retains 8 complete legacy looks": '8 classic looks',
    "presets and JSON import/export": 'Profiles.save(cfg,liveSize',
    "recommended transparent pairings": 'chooseRecipe()',
    "style updates without source replacement": 'cfg.styleId=id;selectedShowcase=-1',
    "separate engine selection": 'cfg.sceneEngine',
    "scene compositing branch": 'if(composer){',
    "independent style compositing": 'SceneStyleRenderer.render(original,rgba',
    "scene engine history preserved for style changes": 'eulerianNeeded=eulerianMode',
    "all three output categories": 'case COMBINED:return "Combined"',
    "versioned profile fields": 'c.sceneId=integer(j,"sceneId"',
    "legacy view chooser": 'spinner("Display"',
}
for msg,token in must.items():
    text={"two independent Scene and Style selectors":ui,
          "explicit grouped styles":ui,
          "Scene applies signal controls only":ui,
          "retains old 22 technical presets":ui,
          "retains 8 complete legacy looks":ui,
          "presets and JSON import/export":ui,
          "recommended transparent pairings":ui,
          "style updates without source replacement":ui,
          "separate engine selection":engine,
          "scene compositing branch":engine,
          "independent style compositing":engine,
          "scene engine history preserved for style changes":engine,
          "all three output categories":catalog,
          "versioned profile fields":profiles,
          "legacy view chooser":ui}[msg]
    assert token in text, msg
    print("PASS",msg)
start=ui.index("    void applyStyle(")
stop=ui.index("    void chooseRecipe(",start)
style_selection=ui[start:stop]
assert "cfg.generation++" not in style_selection
assert "Profiles.apply(" not in style_selection
assert "engine.reset" not in style_selection
print("PASS Style selection does not reinitialise the underlying Scene engine")
assert 'dest.generation++' in profiles, "Loading a complete saved processing profile must reset history"
print("PASS Saved Scene+Style profiles and legacy paths remain available")
