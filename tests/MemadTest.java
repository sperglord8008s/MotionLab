// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.Arrays;

public final class MemadTest {
    static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
        System.out.println("PASS "+message);
    }
    static byte[] frame(int r,int g,int b){
        byte[] a=new byte[4*4*4];
        for(int i=0;i<a.length;i+=4){a[i]=(byte)r;a[i+1]=(byte)g;a[i+2]=(byte)b;a[i+3]=(byte)255;}
        return a;
    }
    static int u(byte b){return b&255;}
    public static void main(String[] args) {
        Memad m=new Memad();
        byte[] stable=frame(100,120,80);
        m.process(stable,4,4,5,4.27f,1,Memad.RGB,false,false,0,2,1./30,2);
        check(u(stable[0])==100&&u(stable[1])==120&&u(stable[2])==80,"initial RGB frame is unchanged when beta=1");
        byte[] staticNext=frame(100,120,80);
        m.process(staticNext,4,4,5,4.27f,1,Memad.RGB,false,false,0,2,1./30,2);
        check(u(staticNext[0])==100&&m.lastActive==0,"stable RGB after warmup has no MEMAD signal");
        byte[] bright=frame(110,120,80);
        m.process(bright,4,4,5,4.27f,.54f,Memad.RGB,false,false,0,2,1./30,2);
        check(Math.abs(u(bright[0])-(int)Math.round(.54*110+4.27*10))<=1,"published RGB formula independently amplifies R");
        check(u(bright[1])==65&&u(bright[2])==43,"unchanging G and B receive only background attenuation");
        check(m.lastActive==16,"all pixels report activity on colour change");
        m.reset();
        byte[] prior=frame(100,100,100);
        m.process(prior,4,4,1,10,1,Memad.LUMA,false,false,0,1,1./30,2);
        byte[] change=frame(110,100,100);
        m.process(change,4,4,1,10,1,Memad.LUMA,false,false,0,1,1./30,2);
        check(u(change[0])-110==u(change[1])-100&&u(change[1])-100==u(change[2])-100,"luminance-only difference is equal across channels");
        m.reset();
        prior=frame(100,100,100);m.process(prior,4,4,1,5,1,Memad.CHROMA,false,false,0,1,1./30,2);
        change=frame(110,100,100);m.process(change,4,4,1,5,1,Memad.CHROMA,false,false,0,1,1./30,2);
        float y=.2126f*(u(change[0])-110)+.7152f*(u(change[1])-100)+.0722f*(u(change[2])-100);
        check(Math.abs(y)<1,"chroma-only mode approximately preserves luminance");
        m.reset();
        byte[] diff=frame(10,20,30);m.process(diff,4,4,4,4.27f,.54f,Memad.RGB,true,false,0,2,1./30,2);
        check(u(diff[0])==128&&u(diff[1])==128&&u(diff[2])==128,"signed difference has neutral grey on first frame");
        m.reset();
        for(int k=0;k<9;k++){byte[] repeat=frame(100,100,100);m.process(repeat,4,4,3,5,.5f,Memad.RGB,false,false,0,2,1./30,2);}
        check(m.warmFrames()==3,"moving average ring uses bounded history window");
        m.process(frame(100,100,100),4,4,5,5,.5f,Memad.RGB,false,false,0,2,1./30,2);
        check(m.warmFrames()==1,"changing history length resets stale averages");
        boolean thrown=false;
        try{m.process(frame(100,100,100),4,4,13,5,.5f,Memad.RGB,false,false,0,2,1./30,2);}
        catch(IllegalArgumentException e){thrown=true;}
        check(thrown,"history longer than 12 rejected");
    }
}
