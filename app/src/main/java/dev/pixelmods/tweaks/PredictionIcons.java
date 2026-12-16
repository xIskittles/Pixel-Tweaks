package dev.pixelmods.tweaks;

import android.view.View;
import android.view.ViewGroup;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** All Apps predictions bind WorkspaceItemInfo separately from the app grid. */
final class PredictionIcons {
    private static android.graphics.drawable.Drawable source, replacement;
    private record Key(Object user, Object component, int flags, int config) {}
    private static final android.util.LruCache<Key, android.graphics.drawable.Drawable.ConstantState>
            cache = new android.util.LruCache<>(96);
    private static final java.util.WeakHashMap<Object, Long> waits = new java.util.WeakHashMap<>();

    private static boolean fullColor(Object drawable) {
        if (drawable == null || (getIntField(drawable, "creationFlags") & 1) == 0) return false;
        Object delegate = getObjectField(drawable, "delegate");
        return delegate != null && delegate.getClass().getName().endsWith("$FullBleedDrawableDelegate");
    }

    private static boolean inDrawer(View view, Class<?> row, Class<?> search) {
        return row.isInstance(view.getParent()) || (search != null && search.isInstance(view))
                || getIntField(view, "mDisplay") == 1;
    }

    static void install(ClassLoader cl) {
        Class<?> row = findClassIfExists("com.android.launcher3.appprediction.PredictionRowView", cl);
        Class<?> icon = findClassIfExists("com.android.launcher3.BubbleTextView", cl);
        Class<?> search = findClassIfExists("com.google.android.apps.nexuslauncher.allapps.SearchResultIcon", cl);
        if (row == null || icon == null) return;

        // Draw the themed fallback into the exact destination of the live icon.
        // Rebinding a TextView compound drawable during onDraw resets its bounds.
        Class<?> fast = findClassIfExists("com.android.launcher3.icons.FastBitmapDrawable", cl);
        if (fast == null) return;
        XposedBridge.hookAllMethods(fast, "draw", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject != source || replacement == null) return;
                replacement.setBounds(source.getBounds());
                replacement.draw((android.graphics.Canvas)p.args[0]);
                p.setResult(null);
            }
        });
        // Preserve the last themed rendering during asynchronous search rebinds.
        // Only borrow artwork for the same component, profile, flags and configuration.
        Class<?> info = findClassIfExists("com.android.launcher3.model.data.ItemInfoWithIcon", cl);
        if (info != null) XposedBridge.hookAllMethods(icon, "onDraw", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View v = (View)p.thisObject;
                if (!inDrawer(v, row, search)) return;
                Object item = v.getTag();
                if (!info.isInstance(item)) return;
                Object d = getObjectField(v, "mIcon");
                if (!(d instanceof android.graphics.drawable.Drawable drawable)) return;
                Object component = callMethod(item, "getTargetComponent");
                if (component == null) return;
                Key key = new Key(getObjectField(item, "user"), component,
                        getIntField(d, "creationFlags"), v.getResources().getConfiguration().hashCode());
                Object delegate = getObjectField(d, "delegate");
                if (delegate != null && delegate.getClass().getSimpleName().equals("ThemedIconDelegate")) {
                    if (cache.get(key) == null && drawable.getConstantState() != null)
                        cache.put(key, drawable.getConstantState());
                } else if (fullColor(d)) {
                    long now = android.os.SystemClock.uptimeMillis();
                    Long start = waits.get(d);
                    if (start == null) waits.put(d, now);
                    else if (now - start > 40) return;
                    v.postInvalidateOnAnimation();
                    android.graphics.drawable.Drawable.ConstantState previous = cache.get(key);
                    if (previous == null) {
                        p.setResult(null);
                        return;
                    }
                    android.graphics.drawable.Drawable themed = previous.newDrawable(v.getResources());
                    themed.setBounds(drawable.getBounds());
                    themed.setState(drawable.getState());
                    themed.setAlpha(drawable.getAlpha());
                    source = drawable;
                    replacement = themed;
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                source = replacement = null;
            }
        });

        // Request the themed bitmap in the cache and when creating the drawable.
        // Leave profile badges and the other creation flags intact.
        XC_MethodHook theme = new XC_MethodHook(10000) {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                if (!inDrawer((View)p.thisObject, row, search)) return;
                if (p.getResult() instanceof Integer flags) p.setResult(flags | 1);
                else p.setResult(true);
            }
        };
        if (search != null) XposedBridge.hookAllMethods(search, "shouldUseTheme", theme);
        XposedBridge.hookAllMethods(icon, "shouldUseTheme", theme);
        XposedBridge.hookAllMethods(icon, "getIconCreationFlagsForInfo", theme);
        XposedBridge.hookAllMethods(row, "applyPredictionApps", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                ViewGroup group = (ViewGroup)p.thisObject;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View v = group.getChildAt(i);
                    if (icon.isInstance(v) && v.getTag() != null && v.getVisibility() == View.VISIBLE)
                        callMethod(v, "verifyHighRes");
                }
            }
        });
    }
}
