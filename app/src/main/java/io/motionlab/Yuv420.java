// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.nio.ByteBuffer;

/** Stride-correct YUV_420_888 plane packing to NV21 (VU interleaved).
 * YUV input has already passed the ISP; this is NOT a RAW Bayer stream.
 */
final class Yuv420 {
    static byte[] packNv21(ByteBuffer y,int yRow,int yStride,
             ByteBuffer u,int uRow,int uStride,
             ByteBuffer v,int vRow,int vStride,
             int left,int top,int width,int height){
        if(width<2||height<2||(width&1)!=0||(height&1)!=0||
            left<0||top<0||(left&1)!=0||(top&1)!=0||
            yRow<=0||uRow<=0||vRow<=0||yStride<=0||uStride<=0||vStride<=0)
            throw new IllegalArgumentException("Invalid even YUV crop or plane stride");
        long size=(long)width*height*3/2;
        if(size>Integer.MAX_VALUE)throw new IllegalArgumentException("Frame too large");
        ByteBuffer yy=y.duplicate(),uu=u.duplicate(),vv=v.duplicate();
        int yo=yy.position(),uo=uu.position(),vo=vv.position();
        byte[] out=new byte[(int)size];int k=0;
        for(int row=0;row<height;row++){
            long start=(long)yo+(long)(top+row)*yRow+(long)left*yStride;
            for(int col=0;col<width;col++){
                long i=start+(long)col*yStride;
                if(i<0||i>=yy.limit())throw new IllegalArgumentException("Invalid Y plane buffer");
                out[k++]=yy.get((int)i);
            }
        }
        for(int row=0;row<height/2;row++){
            long vb=(long)vo+(long)(top/2+row)*vRow+(long)(left/2)*vStride;
            long ub=(long)uo+(long)(top/2+row)*uRow+(long)(left/2)*uStride;
            for(int col=0;col<width/2;col++){
                long vi=vb+(long)col*vStride,ui=ub+(long)col*uStride;
                if(vi<0||vi>=vv.limit()||ui<0||ui>=uu.limit())
                    throw new IllegalArgumentException("Invalid chroma plane buffer");
                out[k++]=vv.get((int)vi);out[k++]=uu.get((int)ui);
            }
        }
        return out;
    }
}
