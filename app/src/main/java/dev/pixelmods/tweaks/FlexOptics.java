package dev.pixelmods.tweaks;

import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class FlexOptics {
    private static final String KEY = "pixeltweaks.flexOptics";
    private final float[] current = new float[4], start = new float[4];
    private int digits = -1;
    private long started, last;

    static void install(ClassLoader cl) {
        Class<?> group = findClassIfExists("com.android.systemui.shared.clocks.view.FlexClockViewGroup", cl);
        Class<?> digit = findClassIfExists("com.android.systemui.customization.clocks.view.DigitalClockTextView", cl);
        if (group == null || digit == null) return;
        XposedBridge.hookAllMethods(digit, "onDraw", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                TextView v = (TextView)p.thisObject;
                if (!(v.getParent() instanceof ViewGroup face) || !group.isInstance(face)
                        || face.getChildCount() != 4 || !(p.args[0] instanceof Canvas canvas)) return;
                Object state = getAdditionalInstanceField(face, KEY);
                if (!(state instanceof FlexOptics optics)) return;
                int index = face.indexOfChild(v);
                if (index >= 0) {
                    int save = canvas.save();
                    p.setObjectExtra(KEY, save);
                    canvas.translate(optics.current[index], 0);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra(KEY) instanceof Integer count)
                    ((Canvas)p.args[0]).restoreToCount(count);
            }
        });
    }

    static void place(View view, FlexOptics state) {
        if (!(view instanceof ViewGroup face) || face.getChildCount() != 4) return;
        if (getAdditionalInstanceField(face, KEY) != state) {
            setAdditionalInstanceField(face, KEY, state);
            state.digits = -1;
        }
        state.update(face);
    }

    private void update(ViewGroup face) {
        int value = 0;
        for (int i = 0; i < 4; i++) {
            if (!(face.getChildAt(i) instanceof TextView v) || v.getWidth() == 0
                    || v.getVisibility() != View.VISIBLE || v.length() != 1
                    || !Character.isDigit(v.getText().charAt(0))) {
                java.util.Arrays.fill(current, 0);
                digits = -1;
                return;
            }
            value = value * 10 + Character.digit(v.getText().charAt(0), 10);
        }
        long now = SystemClock.uptimeMillis();
        if (digits != value) {
            System.arraycopy(current, 0, start, 0, 4);
            started = digits < 0 || now - last > 90000 ? now - 190 : now;
            digits = value;
        }
        last = now;
        float t = Math.min(1, (now - started) / 190f);
        t = t * t * (3 - 2 * t);
        boolean changed = false;
        for (int i = 0; i < 4; i += 2) {
            // Flex measures each child against the interpolated glyph bounds.
            View a = face.getChildAt(i), b = face.getChildAt(i + 1);
            float maxClose = Math.max(0, b.getLeft() - a.getRight() - .025f * face.getWidth());
            for (int j = i; j < i + 2; j++) {
                float target = ClockOptics.shift(face.getWidth(), a.getLeft(), a.getRight(),
                        b.getLeft(), b.getRight(), j != i);
                float next = t == 1 ? target : start[j] + (target - start[j]) * t;
                // Release old tracking immediately if the new digits need the room.
                if (j == i + 1 && current[i] - next > maxClose) {
                    float excess = (current[i] - next - maxClose) * .5f;
                    current[i] -= excess;
                    next += excess;
                    changed = true;
                }
                changed |= current[j] != next;
                current[j] = next;
            }
        }
        if (changed) face.invalidate();
        if (t < 1) face.postInvalidateOnAnimation();
    }
}
