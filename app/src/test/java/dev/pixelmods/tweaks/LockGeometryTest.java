package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.*;

public class LockGeometryTest {
    @Test public void visibleRowStaysCenteredForEveryCombination() {
        int[] widths = {282, 235, 246};
        for (int mask = 1; mask < 8; mask++) {
            float left = 28, right = 0;
            for (int bit = 0; bit < 3; bit++)
                if ((mask & (1 << bit)) != 0) right += widths[bit] + 28;
            for (float pivot : new float[]{0, 423.5f, 847}) {
                float tx = LockGeometry.translation(720, 297, pivot, (left + right) / 2, 1.3f);
                float start = tx + 297 + pivot + (left - pivot) * 1.3f;
                float end = tx + 297 + pivot + (right - pivot) * 1.3f;
                assertEquals(720, (start + end) / 2, .001f);
            }
        }
    }

    @Test public void dateGapIsStableWithOptionalWeatherAndAlarm() {
        for (int weather : new int[]{0, 235})
        for (int alarm : new int[]{0, 246})
        for (float width : new float[]{720, 1080, 1440}) {
            float content = 282 + weather + alarm + (weather > 0 ? 28 : 0) + (alarm > 0 ? 28 : 0);
            float scale = Math.min((width - 72) / content, 1.3f);
            float x = LockGeometry.translation(width / 2, 0, 0, content / 2, scale);
            assertTrue(x >= 35.99f);
            assertEquals(width - x, x + content * scale, .001f);
            LockGeometry g = new LockGeometry();
            assertTrue(g.fit(3.5f, 144, 2239, 0, 123, 544, 280, 0, 189, 0, 0, 0));
            assertEquals(11 * 3.5f, g.clockTop - g.rowTop - 123 * g.scale, .001f);
        }
    }

    @Test public void largeClockFitsBetweenSmartspaceAndSensor() {
        for (float top : new float[]{252, 592, 680})
        for (float row : new float[]{0, 102, 150}) {
            LockGeometry g = new LockGeometry();
            assertTrue(g.fitLarge(3.5f, top, 2239, row, 1080, 1.28f, 0));
            assertTrue(g.scale > 1);
            assertTrue(g.rowTop >= top - .001f);
            assertEquals(row > 0 ? 38.5f : 0, g.clockTop - g.rowTop - row, .001f);
            assertTrue(g.clockTop + 1080 * g.scale <= 2155.01f);
        }
    }

    @Test public void clockMotionIsBoundedAndReversible() {
        float previous = 35;
        for (int i = 0; i <= 100; i++) {
            float alpha = i / 100f;
            float offset = LockGeometry.faceOffset(3.5f, alpha, false);
            assertTrue(offset <= previous && offset >= 0);
            assertEquals(-offset, LockGeometry.faceOffset(3.5f, alpha, true), .001f);
            previous = offset;
        }
        assertEquals(0, previous, 0);
    }

    @Test public void pixelStackFitsBeforeFingerprint() {
        for (float ratio : new float[]{.75f, 1f})
        for (float row : new float[]{0, 168 * 1.15f})
        for (float card : new float[]{0, 150, 364})
        for (float media : new float[]{0, 560, 740})
        for (float clock : new float[]{399 * 1.95f, 399 * 2.85f})
        for (int offset : new int[]{-400, 0, 400}) {
            LockGeometry g = new LockGeometry();
            float dp = 3.5f * ratio;
            assertTrue(g.fit(dp, 144 * ratio, 2239 * ratio, offset, row * ratio, clock * ratio,
                    card * ratio, media * ratio, 168 * ratio, -20, -50, 0));
            assertTrue(g.rowTop >= 144 * ratio);
            assertTrue(g.clockTop >= g.rowTop + row * ratio * g.scale);
            assertTrue(g.cardTop >= g.clockTop + clock * ratio * g.scale);
            assertTrue(g.stackTop >= g.cardTop + card * ratio * g.scale + 8 * dp);
            assertTrue(g.stackTop + (media + 168) * ratio <= g.bottom + .01f);
            assertEquals(2239 * ratio - 16 * dp, g.bottom, .001f);
        }
    }

    @Test public void dozeTracksOneTimelineWithoutMovingTheMediaSlot() {
        LockGeometry aod = new LockGeometry();
        assertTrue(aod.fit(3.5f, 144, 2239, 0, 123, 544, 280, 0, 189, 0, 0, 0));
        for (int i = 0; i <= 100; i++) {
            LockGeometry g = new LockGeometry();
            assertTrue(g.fit(3.5f, 144, 2239, 0, 123, 544, 311.5f, 644, 189, 0, 0, 0));
            float top = g.clockTop, slot = g.stackTop;
            float f = i / 100f;
            g.blendHeader(aod, f);
            assertEquals(top * (1 - f) + aod.clockTop * f, g.clockTop, .001f);
            assertEquals(49, g.cardTop - g.clockTop - 544 * g.scale, .001f);
            assertEquals(slot, g.stackTop, 0);
        }
    }

    @Test public void noPhantomSpaceForMissingRowOrCard() {
        LockGeometry g = new LockGeometry();
        assertTrue(g.fit(1, 40, 600, 0, 0, 200, 0, 0, 48, 80, 80, 0));
        assertEquals(g.rowTop, g.clockTop, 0);
        assertEquals(g.clockTop + 212, g.stackTop, 0);
        assertFalse(g.fit(1, 40, 100, 0, 0, 200, 0, 200, 48, 0, 0, 0));
    }
}
