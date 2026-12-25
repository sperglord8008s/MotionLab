// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/**
 * The Scene chooses the underlying temporal signal/algorithm and sampling target.
 * The Style independently controls appearance. Neither catalog depends on Android
 * APIs. Legacy technical profiles and display modes remain in the app.
 */
final class SceneStyleCatalog {
    static final int PHASE=0, EULERIAN=1, MEMAD=2;
    static final int MOTION=0, COLOUR=1, COMBINED=2;

    static final class Scene {
        final String name,category,description,note;
        final int profile,engine;
        Scene(String name,String category,String description,String note,int profile,int engine){
            this.name=name;this.category=category;this.description=description;this.note=note;this.profile=profile;this.engine=engine;
        }
    }
    static final class Style {
        final String name,description,note;
        final int group;
        Style(String name,int group,String description,String note){
            this.name=name;this.group=group;this.description=description;this.note=note;
        }
    }
    static final Scene[] SCENES={
        new Scene("General movement","General & mechanical","Wide-band small displacements, suitable for exploring unfamiliar subjects.","Tripod preferred. Captured FPS limits the maximum observable frequency.",0,PHASE),
        new Scene("Rotating machinery","General & mechanical","Phase-amplify periodic movement in operating equipment, shafts and fixtures.","Avoid assuming inferred motion frequency equals RPM; high-speed capture may be necessary.",1,PHASE),
        new Scene("Fine vibration","General & mechanical","Bias towards subtle higher-frequency mechanical oscillations.","3–20 Hz needs sufficient real capture FPS; otherwise the band is restricted.",4,PHASE),
        new Scene("Slow structure","General & mechanical","Long-period flexure and structural displacement.","0.05 Hz requires extended, stable recordings; not a calibrated structural measurement.",2,PHASE),
        new Scene("Airflow & flutter","General & mechanical","Fluttering fabric, foliage and flexible components with visible texture.","This detects visible movement, not air pressure or air velocity.",7,PHASE),
        new Scene("Very small motion / tripod","General & mechanical","Sensitive phase amplification without global stabilization.","Requires rigid mounting; movement of the entire camera may become the dominant signal.",8,PHASE),
        new Scene("Respiration-like motion","Biological patterns","Slow displacement in the 0.1–0.7 Hz range.","Not a respiratory rate monitor or a medical diagnostic tool.",6,PHASE),
        new Scene("Pulse-like colour change","Biological patterns","Frequency-selective chrominance changes in approximately the 0.7–2.5 Hz band.","Auto white balance and room lighting can mimic a pulse. Not a heart-rate monitor.",19,EULERIAN),
        new Scene("Slow chromatic shift","Colour & illumination","Amplify colour changes around 0.1–0.7 Hz, independent of physical displacement.","Requires steady lighting and long temporal history.",20,EULERIAN),
        new Scene("Lighting & colour flicker","Colour & illumination","Analyse faster fluctuations in colour and luminance.","Sensor auto-exposure and lighting flicker can produce false signals.",21,EULERIAN),
        new Scene("Broadband RGB changes","Colour & illumination","Use causal RGB moving-average differencing without a fixed narrow band.","This is MEMAD, not frequency-selective chrominance filtering.",12,MEMAD),
        new Scene("Handheld inspection","General & mechanical","Conservative motion amplification with enhanced temporal noise suppression.","Parallax and rolling shutter cannot be fixed by rigid stabilization.",9,PHASE),
        new Scene("Near-IR reflectance variations","Biological patterns","Band-limited luminance changes around 0.7–3 Hz for monochrome or near-infrared cameras. Does not require moving edges.","Use stable external or built-in near-IR illumination if available. This is NOT a heart-rate or medical instrument; sensor signal may be unreliable.",22,EULERIAN)
    };
    // Existing style indices remain stable when profiles are saved or loaded.
    static final Style[] STYLES={
        // MOTION 0..7
        new Style("Enhanced motion",MOTION,"Amplified movement in the original RGB scene.","Enhances the selected Scene's temporal signal."),
        new Style("Red / cyan moving edges",MOTION,"Opposing coloured contours where the scene's luminance signal changes.","Colours encode signed brightness differences, not movement direction."),
        new Style("Motion heatmap",MOTION,"Colour-map motion activity from blue through yellow to red.","Relative activity, not temperature, displacement or speed."),
        new Style("Moving subject only",MOTION,"Show original moving image regions against pure black.","Uses a temporal motion mask and can suppress very subtle signals."),
        new Style("Amplified on black",MOTION,"Show only the enhanced moving regions; stationary scene stays black.","Exposure jumps or shadows can create false detections."),
        new Style("White motion mask",MOTION,"Inspect exactly which areas have been admitted by segmentation.","Diagnostic foreground mask rather than a visually enhanced image."),
        new Style("Motion trails",MOTION,"Hold detected movement as coloured trailing regions over the scene.","Trails show recent activity; they obscure precise timing."),
        new Style("Background subtraction",MOTION,"Show foreground differences from an adaptive background on black.","A stopped object can remain visible as foreground."),
        new Style("Stylised static edge vision",MOTION,"Draw high-contrast contours even in stationary areas.","Illustrative only: static edges are not proof of movement."),
        // COLOUR 9..13
        new Style("Amplified RGB colour",COLOUR,"Display temporal RGB/chrominance changes in the original scene.","If the Scene is phase-only, RGB chroma is not independently magnified."),
        new Style("Signed colour difference",COLOUR,"Centre temporal colour differences on neutral grey.","Red/blue components are residuals, not physical colour measurements."),
        new Style("Colour change heat",COLOUR,"False-colour intensity of temporally varying RGB channels.","For a pure displacement Scene, the heat is driven by luminance differences."),
        new Style("Chromatic fringe overlay",COLOUR,"Bright cyan and magenta overlays on moving colour/intensity boundaries.","May be produced by camera processing or white-balance drift."),
        new Style("Colour background subtraction",COLOUR,"Show enhanced colour foreground against a learned black background.","Uses an independently learned foreground mask."),
        // COMBINED 14..17
        new Style("Spectral motion overlay",COMBINED,"Mix amplified colour with bright motion contours.","Compounds enhancement and display effects; always compare against original."),
        new Style("Spectral isolation",COMBINED,"Motion-only mask plus amplified colour and spectral contours on black.","Mask selection can exclude real low-level colour changes."),
        new Style("Heat + motion blackout",COMBINED,"Reveal moving areas as an intense coloured heatmap on black.","False colours reflect residual magnitude only."),
        new Style("Before / after split",COMBINED,"Left: original stabilized scene. Right: the enhanced Scene.","Useful for cross-checking artefacts in every Scene."),
        new Style("Reflectance intensity heat",COLOUR,"False-colour intensity of band-limited luminance change over flat surfaces, independent of edge structure or motion masks.","Relative temporal brightness change, NOT a validated circulation or temperature map.")
    };
    static final class Recipe {
        final String name,description;
        final int scene,style;
        Recipe(String name,int scene,int style,String description){
            this.name=name;this.scene=scene;this.style=style;this.description=description;
        }
    }
    // Recommended combinations are transparent (Scene ID + Style ID).
    static final Recipe[] RECIPES={
        new Recipe("Respiration / motion isolation",6,4,"Low-frequency displacement, amplified moving areas on black."),
        new Recipe("Pulse / colour heat",7,11,"Band-limited colour changes shown as a heatmap."),
        new Recipe("Machinery / electric edges",1,1,"Mechanical vibration with red/cyan temporal edge contours."),
        new Recipe("Structure / motion trails",3,6,"Long-period movement with persistence."),
        new Recipe("Chromatic shift / fringe",8,12,"Slow colour differences rendered as spectral contours."),
        new Recipe("Microvibration / spectral blackout",2,15,"Higher-frequency motion with amplified contours and black background."),
        new Recipe("General / before-after",0,17,"An aligned comparison of original and enhanced frames."),
        new Recipe("RGB change / background subtract",10,13,"Moving-average colour differences against a learned stationary scene."),
        new Recipe("Near-IR reflectance / intensity heat",12,18,"Edge-free luminance-bandpass intensity heat using any suitable mono or near-infrared camera; no specific handset is assumed.")
    };
    static Recipe recipe(int id){if(id<0||id>=RECIPES.length)throw new IllegalArgumentException("Invalid Recipe");return RECIPES[id];}
    static Scene scene(int id){if(id<0||id>=SCENES.length)throw new IllegalArgumentException("Invalid Scene");return SCENES[id];}
    static Style style(int id){if(id<0||id>=STYLES.length)throw new IllegalArgumentException("Invalid Style");return STYLES[id];}
    static String groupName(int group){
        switch(group){case MOTION:return "Motion";case COLOUR:return "Colour";case COMBINED:return "Combined";default:throw new IllegalArgumentException("Invalid Style group");}
    }
    static String engineName(int engine){
        switch(engine){case PHASE:return "Phase displacement";case EULERIAN:return "Eulerian YUV colour";case MEMAD:return "MEMAD RGB";default:return "Unknown engine";}
    }
    static boolean needsForeground(int style){
        return style==3||style==4||style==5||style==6||style==7||style==13||style==15||style==16;
    }
    static boolean adaptiveBackground(int style){return style==7||style==13;}
}
