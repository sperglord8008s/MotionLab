// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/**
 * Small, hand-curated entry points into the complete Profiles/Engine feature set.
 * Deliberately pure Java: metadata and index mapping can be tested on the JVM.
 * These are NOT algorithmic performance claims or calibrated measurement presets.
 */
final class ShowcaseCatalog {
    static final class Item {
        final String title, tagline, description, category, caution;
        final int basePreset, view;
        final float detectionHold, detectionGain, backgroundDim, isolationThreshold;
        Item(String title,String tagline,String description,String category,String caution,
             int basePreset,int view,float detectionHold,float detectionGain,
             float backgroundDim,float isolationThreshold){
            this.title=title;this.tagline=tagline;this.description=description;
            this.category=category;this.caution=caution;
            this.basePreset=basePreset;this.view=view;
            this.detectionHold=detectionHold;this.detectionGain=detectionGain;
            this.backgroundDim=backgroundDim;this.isolationThreshold=isolationThreshold;
        }
    }

    // -1 means inherit the underlying comprehensive preset's value.
    static final Item[] ITEMS={
        new Item("Motion Spotlight","MOVING OBJECTS ONLY",
            "MEMAD-enhanced movement isolated against pure black; ideal for showing otherwise subtle motion.",
            "HIGH IMPACT","Shadows and registration errors may also be detected.",
            14,12,-1,-1,-1,6),
        new Item("Electric Contours","NEON RED / CYAN",
            "Bright opposing colour fringes along moving edges, with the background kept visible.",
            "VISUAL","Colours indicate luminance changes, not physical direction.",
            10,5,.22f,9,.54f,-1),
        new Item("Heat Trails","MOTION ENERGY MAP",
            "Longer-lived blue-to-red activity colours for finding regions with repeated micro-movement.",
            "VISUAL + ANALYSIS","The colour scale is relative activity, not temperature or velocity.",
            3,7,.42f,10,.62f,-1),
        new Item("Invisible Vibration","PHASE + BLACKOUT",
            "Emphasise tiny mechanical oscillations and show only regions admitted by the motion mask.",
            "MICRO MOTION","Needs steady lighting and high effective frame rate; inspect the mask.",
            18,14,-1,-1,-1,4),
        new Item("Colour Pulse","BAND-LIMITED CHROMINANCE",
            "True Eulerian temporal filtering of red/blue colour differences, independent of brightness.",
            "COLOUR","Camera auto-exposure, white balance or light flicker can create false colour changes.",
            19,15,-1,-1,-1,-1),
        new Item("MEMAD Classic","ORIGINAL-STYLE RGB",
            "Simple full-frame moving-average differencing with the reference-style amplification controls.",
            "REFERENCE","Bright edges can be caused by camera shake or sensor noise.",
            12,9,-1,-1,-1,-1),
        new Item("Structural Scan","LOW-FREQUENCY DETAIL",
            "Long-period phase magnification for slow deflection, building movement and flexure.",
            "INSPECTION","Slow signals require longer stable captures; not calibrated engineering data.",
            2,0,-1,-1,-1,-1),
        new Item("Spectral Isolation","EULERIAN ON BLACK",
            "Reveal band-limited RGB/luma changes only inside detected moving regions.",
            "COLOUR + MOTION","The mask may omit subtle motion or light up shadows and camera shake.",
            21,17,-1,-1,-1,5)
    };

    static Item get(int index){if(index<0||index>=ITEMS.length)throw new IllegalArgumentException("Unknown showcase item");return ITEMS[index];}
    static String outputName(int view) {
        switch(view){
            case 0:return "Phase magnified";
            case 1:return "Aligned original";
            case 2:return "Denoised";
            case 3:return "Split comparison";
            case 4:return "Signed residual";
            case 5:return "Motion chroma";
            case 6:return "Motion glow";
            case 7:return "Motion heatmap";
            case 8:return "Stylised edge vision";
            case 9:return "MEMAD RGB";
            case 10:return "MEMAD difference";
            case 11:return "Original motion isolation";
            case 12:return "MEMAD motion isolation";
            case 13:return "Motion mask";
            case 14:return "Phase motion isolation";
            case 15:return "Eulerian colour bandpass";
            case 16:return "Eulerian signed colour residual";
            case 17:return "Eulerian colour motion isolation";
            default:return "Custom display";
        }
    }
}
