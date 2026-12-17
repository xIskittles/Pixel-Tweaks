package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.app.KeyguardManager;
import android.view.View;
import android.view.ViewGroup;
import java.util.WeakHashMap;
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
        Class<?> stack = findClassIfExists("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout", cl);
        if (coordinator == null || stack == null) return;
        XposedBridge.hookAllMethods(stack, "dispatchDraw", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try { observe((ViewGroup)p.thisObject); }
                catch (RuntimeException | LinkageError unavailable) { /* Preserve native cards. */ }
            }
        });
        XposedBridge.hookAllMethods(coordinator, "attach", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (getObjectField(param.thisObject, "unseenNotifications") instanceof Set<?> set)
                    unseen = set;
            }
        });
    }

    // Scope the confirmation to this posted version. SystemUI can reuse the
    // entry and its row for a new message with the same notification key.
    private static final WeakHashMap<Object, Boolean> confirmed = new WeakHashMap<>();
    private static final Rect visible = new Rect();

    private static Object entry(View row) {
        Object adapter = getObjectField(row, "mEntryAdapter");
        return adapter != null && adapter.getClass().getName().endsWith(".NotificationEntryAdapter")
                ? getObjectField(adapter, "entry") : null;
    }

    private static boolean open(ViewGroup stack) {
        return getIntField(stack, "mStatusBarState") == 0 && getBooleanField(stack, "mIsExpanded")
                && getFloatField(stack, "mQsExpansionFraction") < .01f
                && stack.isShown() && stack.getAlpha() > .9f && stack.getTransitionAlpha() > .9f
                && SplitShade.notificationListOpen();
    }

    private static boolean showing(View row) {
        if (!row.isShown() || row.getAlpha() < .9f || row.getTransitionAlpha() < .9f
                || getBooleanField(row, "mInShelf") || !row.getLocalVisibleRect(visible)) return false;
        int height = getIntField(row, "mActualHeight");
        return height > 0 && Math.min(height, visible.bottom) - visible.top >= height / 2;
    }

    private static void observe(ViewGroup stack) {
        if (unseen == null || !open(stack)) return;
        for (int i = 0; i < stack.getChildCount(); i++) {
            View row = stack.getChildAt(i);
            if (!row.getClass().getName().endsWith(".ExpandableNotificationRow")) continue;
            Object item = entry(row);
            if (item == null) continue;
            Object post = getObjectField(item, "mSbn");
            if (post == null || confirmed.containsKey(post) || !showing(row)) continue;
            KeyguardManager keyguard = stack.getContext().getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked() || keyguard.isDeviceLocked()) return;
            confirmed.put(post, false);
            stack.postDelayed(() -> {
                confirmed.remove(post);
                try {
                    if (row.getParent() == stack && stack.isAttachedToWindow() && open(stack)
                            && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked()
                            && showing(row) && entry(row) == item && getObjectField(item, "mSbn") == post)
                        confirmed.put(post, true);
                } catch (RuntimeException | LinkageError unavailable) { /* Leave unconfirmed. */ }
            }, 200);
        }
    }

    static boolean seen(View row) {
        if (unseen == null || row == null) return false;
        try {
            Object item = entry(row);
            return item != null && !unseen.contains(item)
                    && Boolean.TRUE.equals(confirmed.get(getObjectField(item, "mSbn")));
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
