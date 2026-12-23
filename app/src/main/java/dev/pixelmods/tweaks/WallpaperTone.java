package dev.pixelmods.tweaks;

/** Signed opacity of a neutral veil. Negative darkens, positive lifts shadows. */
final class WallpaperTone {
    static float amount(int[] pixels,int width) {
        float global=amount(pixels);
        if(width<6 || pixels.length/width<10) return global;
        // Two bright zones are enough to wash out labels even on a dark photo.
        // Average whole tiles so tiny specular highlights cannot drive the veil.
        int height=pixels.length/width;
        float first=0,second=0;
        for(int row=0;row<10;row++) for(int col=0;col<6;col++){
            int l=col*width/6, r=(col+1)*width/6;
            int top=row*height/10,bottom=(row+1)*height/10;
            long sum=0;
            for(int y=top;y<bottom;y++) for(int x=l;x<r;x++)
                sum+=luma(pixels[y*width+x]);
            float level=sum/(float)((r-l)*(bottom-top));
            if(level>first){second=first; first=level;}
            else if(level>second) second=level;
        }
        float local=smooth(((first+second)*.5f-146)/85);
        return local>0 ? Math.min(global,-.18f*local) : global;
    }

    private static int luma(int p){
        return (54*((p>>>16)&255)+183*((p>>>8)&255)+19*(p&255)+128)>>>8;
    }

    static float amount(int[] pixels) {
        if(pixels.length==0) return 0;
        long total=0;
        long highlights=0;
        for(int p:pixels){
            int y=luma(p);
            total+=y;
            highlights+=Math.min(40,Math.max(0,y-190));
        }
        float mean=total/(float)pixels.length;
        float bright=highlights/(40f*pixels.length);
        float shade=Math.max(smooth((mean-146)/94),.65f*smooth((bright-.24f)/.58f));
        float lift=smooth((70-mean)/60)*(1-smooth(bright/.12f));
        return .075f*lift-.30f*shade;
    }

    private static float smooth(float x) {
        x=Math.min(1,Math.max(0,x));
        return x*x*(3-2*x);
    }

    static int veil(float amount) {
        return (Math.round(Math.abs(amount)*255)<<24) | (amount>0?0xffffff:0);
    }
}
