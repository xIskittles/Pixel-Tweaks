package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class ViewedNotice extends Drawable {
    private static Set<?> unseen;
    private final android.text.TextPaint paint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private String label = "Просмотрено", source;
    private float limit, textWidth;

    float fit(String value, float dp, float width) {
        if (!value.equals(source) || width != limit || paint.getTextSize() != 13 * dp) {
            source = value;
            limit = width;
            paint.setTextSize(13 * dp);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label = android.text.TextUtils.ellipsize(
                    value.replace('\n', ' ').replace('\r', ' ').trim(), paint, width,
                    android.text.TextUtils.TruncateAt.END).toString();
            textWidth = paint.measureText(label);
            invalidateSelf();
        }
        return textWidth;
    }
    private View host, hidden;
    private Drawable original, icon;
    private float oldAlpha;

    // A one-item overflow shelf can render its only StatusBarIconView as a dot.
    // Use the very same system-provided drawable without changing its state.
    void replaceDot(View child) {
        Drawable image = child instanceof android.widget.ImageView v ? v.getDrawable() : null;
        if (hidden == child && image == original) return;
        if (hidden != null && hidden.getTransitionAlpha() == 0) hidden.setTransitionAlpha(oldAlpha);
        hidden = null;
        original = icon = null;
        if (image != null && image.getConstantState() != null) {
            icon = image.getConstantState().newDrawable(child.getResources()).mutate();
            icon.setTint(0xffdde8e4);
            original = image;
            hidden = child;
            oldAlpha = child.getTransitionAlpha();
            child.setTransitionAlpha(0);
        }
        invalidateSelf();
    }
    private float baseline, middle;
    private int opacity;

    static void install(ClassLoader cl) {
        Class<?> coordinator = findClassIfExists("com.android.systemui.statusbar.notification.collection.coordinator.LockScreenMinimalismCoordinator", cl);
        if (coordinator == null) return;
        XposedBridge.hookAllMethods(coordinator, "attach", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (getObjectField(param.thisObject, "unseenNotifications") instanceof Set<?> set)
                    unseen = set;
            }
        });
    }

    static boolean seenEntry(Object entry) {
        return entry!=null && unseen!=null && !unseen.contains(entry);
    }

    static boolean seen(View row) {
        if (unseen == null || row == null) return false;
        try {
            Object adapter = getObjectField(row, "mEntryAdapter");
            if (adapter == null || !adapter.getClass().getName().endsWith(".NotificationEntryAdapter")) return false;
            Object entry = getObjectField(adapter, "entry");
            return seenEntry(entry);
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    void update(View parent, float y, float alpha, float dp) {
        update(parent, y, alpha, dp, parent.getWidth() * .5f);
    }

    void update(View parent, float y, float alpha, float dp, float x) {
        int a = Math.round(Math.min(1, alpha) * 182);
        if (a <= 0) { clear(); return; }
        if (host != parent) {
            clear();
            host = parent;
            paint.setTextSize(13 * dp);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            host.getOverlay().add(this);
        }
        setBounds(0, 0, parent.getWidth(), parent.getHeight());
        if (baseline != y || opacity != a || middle != x) {
            middle = x;
            baseline = y;
            opacity = a;
            invalidateSelf();
        }
    }

    void clear() {
        replaceDot(null);
        if (host != null) host.getOverlay().remove(this);
        host = null;
    }

    @Override public void draw(Canvas canvas) {
        paint.setColor(Color.WHITE);
        paint.setAlpha(opacity);
        if (icon != null) {
            float dp = paint.getTextSize() / 13;
            int x = Math.round(middle - textWidth / 2 - 17 * dp);
            int y = Math.round(baseline - 4.5f * dp);
            int half = Math.round(8 * dp);
            icon.setBounds(x - half, y - half, x + half, y + half);
            icon.setAlpha(Math.min(255, Math.round(opacity * 1.4f)));
            icon.draw(canvas);
        }
        canvas.drawText(label, middle, baseline, paint);
    }
    @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
