package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;

public class WallpaperSoftenerTest {
    private static final float[] WEIGHTS={.25f,.5f,.25f};

    @Test public void extendsEdgesAndTransposes() {
        int[] out=new int[6];
        WallpaperSoftener.pass(new int[]{0,0xff0000,0,0xffffff,0xffffff,0xffffff},out,3,2,WEIGHTS);
        assertArrayEquals(new int[]{0xff400000,0xffffffff,0xff800000,0xffffffff,0xff400000,0xffffffff},out);
    }

    @Test public void preservesFlatColorAcrossBothAxes() {
        int[] in=new int[15],tmp=new int[15],out=new int[15];
        java.util.Arrays.fill(in,0xff145689);
        WallpaperSoftener.pass(in,tmp,5,3,WEIGHTS);
        WallpaperSoftener.pass(tmp,out,3,5,WEIGHTS);
        assertArrayEquals(in,out);
    }
}
