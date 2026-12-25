// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.nio.ByteBuffer;
import java.util.Arrays;
public final class Yuv420Test {
    static void check(boolean yes,String title){if(!yes)throw new AssertionError(title);System.out.println("PASS "+title);}
    public static void main(String[] args) {
        byte[] yy=new byte[24],uu=new byte[8],vv=new byte[8];
        for(int r=0;r<4;r++)for(int c=0;c<4;c++)yy[r*6+c]=(byte)(r*10+c);
        uu[0]=10;uu[1]=11;uu[4]=12;uu[5]=13;
        vv[0]=20;vv[1]=21;vv[4]=22;vv[5]=23;
        byte[] nv=Yuv420.packNv21(ByteBuffer.wrap(yy),6,1,
            ByteBuffer.wrap(uu),4,1,ByteBuffer.wrap(vv),4,1,0,0,4,4);
        check(nv.length==24,"4x4 NV21 output contains 16Y+8VU bytes");
        check(Arrays.equals(Arrays.copyOfRange(nv,0,16),new byte[]{0,1,2,3,10,11,12,13,20,21,22,23,30,31,32,33}),"padded Y row stride accounted for");
        check(Arrays.equals(Arrays.copyOfRange(nv,16,24),new byte[]{20,10,21,11,22,12,23,13}),"planar UV reordered to NV21 VU");
        byte[] shared=new byte[]{20,10,21,11,22,12,23,13};
        ByteBuffer uv=ByteBuffer.wrap(shared).duplicate();uv.position(1);
        nv=Yuv420.packNv21(ByteBuffer.wrap(yy),6,1,uv,4,2,
            ByteBuffer.wrap(shared),4,2,0,0,4,4);
        check(Arrays.equals(Arrays.copyOfRange(nv,16,24),shared),"interleaved overlapping chroma planes supported");
        byte[] largeY=new byte[8*6],largeU=new byte[12],largeV=new byte[12];
        for(int r=0;r<6;r++)for(int c=0;c<8;c++)largeY[r*8+c]=(byte)(r*10+c);
        for(int i=0;i<12;i++){largeU[i]=(byte)(i+40);largeV[i]=(byte)(i+60);}
        nv=Yuv420.packNv21(ByteBuffer.wrap(largeY),8,1,
            ByteBuffer.wrap(largeU),4,1,ByteBuffer.wrap(largeV),4,1,2,2,4,4);
        check(nv[0]==22&&nv[3]==25&&nv[4]==32,"even crop applies to Y");
        check(nv[16]==65&&nv[17]==45,"crop applies to chroma coordinates");
        boolean rejected=false;
        try{Yuv420.packNv21(ByteBuffer.wrap(yy),6,1,ByteBuffer.wrap(uu),4,1,ByteBuffer.wrap(vv),4,1,1,0,4,4);}
        catch(IllegalArgumentException ok){rejected=true;}
        check(rejected,"odd crop origin is rejected");
        rejected=false;
        try{Yuv420.packNv21(ByteBuffer.wrap(new byte[2]),6,1,ByteBuffer.wrap(uu),4,1,ByteBuffer.wrap(vv),4,1,0,0,4,4);}
        catch(IllegalArgumentException ok){rejected=true;}
        check(rejected,"truncated plane cannot silently corrupt output");
    }
}
