// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.HashSet;
public final class ShowcaseCatalogTest {
    static void check(boolean value,String message){
        if(!value)throw new AssertionError(message);
        System.out.println("PASS "+message);
    }
    public static void main(String[] args){
        check(ShowcaseCatalog.ITEMS.length>=5&&ShowcaseCatalog.ITEMS.length<=9,"curated showcase remains small");
        HashSet<String> names=new HashSet<>();
        HashSet<Integer> outputs=new HashSet<>();
        for(ShowcaseCatalog.Item item:ShowcaseCatalog.ITEMS){
            check(item.title!=null&&!item.title.trim().isEmpty(),"curated preset has title");
            check(names.add(item.title),"curated preset titles are unique");
            check(item.basePreset>=0&&item.basePreset<19,"curated preset resolves to existing original profile");
            check(item.view>=0&&item.view<=14,"curated preset uses supported display mode");
            check(item.description!=null&&item.description.length()>24,"curated preset describes intended result");
            check(item.caution!=null&&item.caution.length()>12,"curated preset explains its interpretation limits");
            if(item.detectionHold>=0)check(item.detectionHold<=1.5f,"trail override within controls range");
            if(item.detectionGain>=0)check(item.detectionGain<=20,"overlay gain within controls range");
            if(item.backgroundDim>=0)check(item.backgroundDim<=1,"background dim within controls range");
            if(item.isolationThreshold>=0)check(item.isolationThreshold>=1&&item.isolationThreshold<=35,"mask threshold within controls range");
            outputs.add(item.view);
        }
        check(outputs.size()>=5,"showcase spans at least five distinct display styles");
        for(int mode=0;mode<=14;mode++)check(!ShowcaseCatalog.outputName(mode).equals("Custom display"),"all existing output modes remain named");
        boolean invalid=false;try{ShowcaseCatalog.get(-1);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"bad showcase selection fails safely");
    }
}
