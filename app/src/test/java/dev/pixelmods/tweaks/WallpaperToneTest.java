package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.*;

public class WallpaperToneTest {
    @Test public void monotonicAndBounded() {
        float previous=1;
        for(int i=0;i<256;i++){
            float a=WallpaperTone.amount(new int[]{0xff000000|i*0x10101});
            assertTrue(a<=previous && a>=-.30f && a<=.075f);
            if(i>=70 && i<=146) assertEquals(0f,a,0f);
            if(i>0) assertTrue(previous-a<.006f);
            previous=a;
        }
    }

    @Test public void brightRegionsAndSmallHighlights() {
        int[] pixels=new int[120*200];
        java.util.Arrays.fill(pixels,0xff484848);
        pixels[0]=-1;
        assertEquals(0f,WallpaperTone.amount(pixels,120),0f);
        java.util.Arrays.fill(pixels,0,120*20,0xffcccccc);
        assertTrue(WallpaperTone.amount(pixels,120)<-.1f);
        java.util.Arrays.fill(pixels,0xff101010);
        assertTrue(WallpaperTone.amount(pixels,120)>0);
    }

    @Test public void balancedAndExtremeSources() {
        assertEquals(0,WallpaperTone.veil(WallpaperTone.amount(new int[0])));
        assertEquals(0x13ffffff,WallpaperTone.veil(WallpaperTone.amount(new int[]{0xff000000})));
        assertEquals(0x4d000000,WallpaperTone.veil(WallpaperTone.amount(new int[]{-1})));
        assertTrue(WallpaperTone.amount(new int[]{-1,0,0,-1})<0);
        assertEquals(0f,WallpaperTone.amount(new int[]{0,0,0,-1}) , .001f);
    }
}
