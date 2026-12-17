package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.*;

public class ClockOpticsTest {
    @Test public void narrowAndWidePairsStayBalancedAndSeparate() {
        for (int width : new int[]{620, 724, 812})
        for (int a = 140; a <= width/2; a += 2)
        for (int b = 140; b <= width/2; b += 2) {
            float l = width/4f-a/2f, r = width*.75f-b/2f;
            float x = ClockOptics.shift(width,l,l+a,r,r+b,false);
            float y = ClockOptics.shift(width,l,l+a,r,r+b,true);
            assertTrue(l+a+x <= r+y+.001f);
            assertTrue(l+x >= -.001f && r+b+y <= width+.001f);
            assertTrue(Math.abs(l+x + r+b+y - width) < width*.08f);
            if (a == b) assertEquals(x,-y,.001f);
        }
    }

    @Test public void leadingOnePullsWideDigitTowardCenter() {
        float x = ClockOptics.shift(724,60,302,362,724,false);
        float y = ClockOptics.shift(724,60,302,362,724,true);
        assertTrue(y < x && x < 0);
        assertTrue(362+y-302-x >= 30);
    }
}
