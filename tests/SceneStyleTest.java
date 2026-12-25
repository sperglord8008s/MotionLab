// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.HashSet;
import java.util.Arrays;

public final class SceneStyleTest {
    static void check(boolean b,String description){
        if(!b)throw new AssertionError(description);
        System.out.println("PASS "+description);
    }
    static byte[] rgba(int w,int h,int value){
        byte[] a=new byte[w*h*4];
        for(int i=0;i<w*h;i++){
            a[i*4]=(byte)value;a[i*4+1]=(byte)value;
            a[i*4+2]=(byte)value;a[i*4+3]=(byte)255;
        }
        return a;
    }
    static int u(byte a){return a&255;}
    public static void main(String[] args){
        check(SceneStyleCatalog.SCENES.length>=10,"at least ten independent Scenes");
        check(SceneStyleCatalog.STYLES.length>=15,"style catalogue covers multiple looks");
        boolean[] engines=new boolean[3];
        int[] groups=new int[3];
        HashSet<String> names=new HashSet<>();
        for(SceneStyleCatalog.Scene s:SceneStyleCatalog.SCENES){
            check(s.profile>=0&&s.profile<23,"Scene uses an existing technical processing preset");
            check(s.engine>=0&&s.engine<3,"Scene uses valid processing engine");
            check(!s.name.isEmpty()&&!s.description.isEmpty()&&!s.note.isEmpty(),"Scene documents purpose and limitations");
            check(names.add(s.name),"Scene name is unique");
            engines[s.engine]=true;
        }
        check(engines[0]&&engines[1]&&engines[2],"phase, Eulerian and MEMAD Scenes represented");
        names.clear();
        for(int i=0;i<SceneStyleCatalog.STYLES.length;i++){
            SceneStyleCatalog.Style s=SceneStyleCatalog.style(i);
            check(s.group>=0&&s.group<3,"Style belongs to Motion, Colour or Combined");
            check(names.add(s.name),"Style name unique");
            check(!s.description.isEmpty()&&!s.note.isEmpty(),"Style description and limitation documented");
            groups[s.group]++;
        }
        check(groups[0]>=6&&groups[1]>=4&&groups[2]>=4,"all three Style families have substantial choice");
        for(SceneStyleCatalog.Recipe recipe:SceneStyleCatalog.RECIPES){
            check(recipe.scene>=0&&recipe.scene<SceneStyleCatalog.SCENES.length,"pairing has valid Scene");
            check(recipe.style>=0&&recipe.style<SceneStyleCatalog.STYLES.length,"pairing has valid Style");
        }
        int w=8,h=8,n=w*h;float[] clean=new float[n];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)clean[y*w+x]=x<4?24:200;
        byte[] base=rgba(w,h,85),change=base.clone();
        change[4*(h/2*w+3)]=(byte)139;
        change[4*(h/2*w+4)+2]=(byte)170;
        float[] mask=new float[n];Arrays.fill(mask,0);
        mask[h/2*w+3]=1;mask[h/2*w+4]=1;
        byte[] orig=base.clone();
        for(int style=0;style<SceneStyleCatalog.STYLES.length;style++){
            byte[] a=change.clone();
            SceneStyleRenderer.render(base,a,clean,w,h,style,mask,8,1.5f,4,.95f,.45f);
            check(a.length==change.length,"Style preserves frame dimensions");
            for(int k=3;k<a.length;k+=4)if(u(a[k])!=255)throw new AssertionError("Style damaged alpha "+style);
        }
        check(Arrays.equals(orig,base),"Style processing does not modify scene source");
        byte[] flatChange=rgba(w,h,100);
        flatChange[4*(w*2+2)]=(byte)151;
        byte[] flatSource=rgba(w,h,100);
        float[] flat=new float[n];Arrays.fill(flat,100);
        SceneStyleRenderer.render(flatSource,flatChange,flat,w,h,18,null,12,.5f,12,1,.5f);
        check(u(flatChange[4*(w*2+2)+2])!=100,
            "edge-free reflectance heat detects temporal luminance change on flat region");
        byte[] rawNatural=change.clone();
        int originalCount=SceneStyleRenderer.render(base,rawNatural,clean,w,h,0,null,8,1,4,1,.3f);
        check(originalCount==0&&Arrays.equals(rawNatural,change),
            "raw enhanced Style skips all unnecessary mask and pixel processing");
        byte[] rawColour=change.clone();
        int colourCount=SceneStyleRenderer.render(base,rawColour,clean,w,h,9,null,8,1,4,1,.3f);
        check(colourCount==0&&Arrays.equals(rawColour,change),
            "RGB colour Style is a no-copy processed Scene fast path");
        byte[] natural=change.clone();SceneStyleRenderer.render(base,natural,clean,w,h,0,mask,8,1,4,1,.3f);
        check(Arrays.equals(natural,change),"natural enhancement leaves the selected Scene's processed pixels intact");
        byte[] naturalCutout=change.clone();
        SceneStyleRenderer.render(base,naturalCutout,clean,w,h,3,mask,8,1,4,1,.3f);
        check(u(naturalCutout[4*(h/2*w+3)])==85,
            "original motion cutout uses source RGB, not processed RGB");
        byte[] black=change.clone();SceneStyleRenderer.render(base,black,clean,w,h,4,mask,8,1,4,1,.3f);
        check(u(black[0])==0&&u(black[1])==0&&u(black[2])==0,"moving-only style blacks background exactly");
        check(u(black[4*(h/2*w+3)])>0,"moving-only style retains active foreground");
        byte[] visual=change.clone();SceneStyleRenderer.render(base,visual,clean,w,h,5,mask,8,1,4,1,.3f);
        check(u(visual[0])==0&&u(visual[4*(h/2*w+3)])==255,"motion mask is white on black");
        byte[] learnedBG=change.clone();
        SceneStyleRenderer.render(base,learnedBG,clean,w,h,7,mask,8,1,4,1,.3f);
        check(u(learnedBG[0])==0&&u(learnedBG[4*(h/2*w+3)])==85,
            "background subtraction uses the independent foreground mask");
        byte[] split=change.clone();SceneStyleRenderer.render(base,split,clean,w,h,17,mask,8,1,4,1,.3f);
        check(u(split[4*(h/2*w+3)])==85,"before/after style shows unprocessed left side");
        check(u(split[4*(h/2*w+4)+2])==170,"before/after style shows enhanced right side");
        byte[] negative=change.clone();SceneStyleRenderer.render(base,negative,clean,w,h,10,null,8,1,4,1,.3f);
        check(u(negative[4*(h/2*w+3)])==182,"signed colour residual is centred on grey");
        byte[] diff=change.clone();SceneStyleRenderer.render(base,diff,clean,w,h,10,mask,8,1,4,1,.3f);
        check(u(diff[0])==128,"unchanged pixel in signed colour residual is neutral grey");
        // Distinguish the illustrative Edge Vision from the actual motion mask:
        byte[] illustrative=base.clone();SceneStyleRenderer.render(base,illustrative,clean,w,h,8,mask,8,1,2,1,.5f);
        check(!Arrays.equals(illustrative,base),"illustrative static contours can appear without movement");
        boolean rejected=false;
        try{SceneStyleCatalog.style(-1);}catch(IllegalArgumentException ok){rejected=true;}
        check(rejected,"invalid Style index rejected");
        System.out.println("Validated "+SceneStyleCatalog.SCENES.length+" scenes, "+
            SceneStyleCatalog.STYLES.length+" styles and "+SceneStyleCatalog.RECIPES.length+" pairings.");
    }
}
