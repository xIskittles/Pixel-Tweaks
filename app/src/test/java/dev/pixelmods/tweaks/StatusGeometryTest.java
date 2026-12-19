package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.*;

public class StatusGeometryTest {
    @Test public void fitsCombinationsWithAndWithoutBatteryEstimate() {
        // Bounds collected from Pixel 7 Pro plus narrower indicators and overflow dot.
        int[] widths={46,44,41,60,57,14,32,49,103,84};
        for(int mask=1;mask<(1<<widths.length);mask++) {
            int sum=0,count=Integer.bitCount(mask);
            for(int i=0;i<widths.length;i++) if((mask&(1<<i))!=0) sum+=widths[i];
            for(int available:new int[]{316,416,512,768}) {
                if(sum>available) continue;
                int gap=StatusGeometry.gap(available,sum,count,3.5f);
                assertTrue(gap>=0 && sum+gap*count<=available);
                if(available>=sum+22*count) assertEquals(22,gap);
            }
        }
    }
}
