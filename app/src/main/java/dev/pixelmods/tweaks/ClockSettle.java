package dev.pixelmods.tweaks;

import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Allow SystemUI to replace individual rows with a group before enlarging the clock. */
final class ClockSettle extends XC_MethodHook {
    private static final String PANEL = "com.android.systemui.shade.NotificationPanelViewController";
    private java.lang.ref.WeakReference<View> panel = new java.lang.ref.WeakReference<>(null);
    private Runnable pending;
    private boolean occupied;

    static void install(ClassLoader cl) {
        Class<?> task = XposedHelpers.findClassIfExists(PANEL + "$$ExternalSyntheticLambda0", cl);
        if (task != null && Runnable.class.isAssignableFrom(task))
            XposedBridge.hookAllMethods(task, "run", new ClockSettle());
    }

    private final Runnable recheck = () -> {
        Runnable task = pending;
        pending = null;
        View view = panel.get();
        if (task != null && view != null && view.isAttachedToWindow()) task.run();
    };

    private void cancel() {
        View view = panel.get();
        if (pending != null && view != null) view.removeCallbacks(recheck);
        pending = null;
        occupied = false;
    }

    @Override protected void beforeHookedMethod(MethodHookParam p) {
        try {
            // Pixel Android 16 posts case 1 from positionClockAndNotifications.
            // Other cases perform unrelated shade gestures and must run immediately.
            if (XposedHelpers.getIntField(p.thisObject, "$r8$classId") != 1) return;
            Object owner = XposedHelpers.getObjectField(p.thisObject, "f$0");
            View next = (View) XposedHelpers.getObjectField(owner, "mView");
            if (panel.get() != next) {
                cancel();
                panel = new java.lang.ref.WeakReference<>(next);
            }
            if (!next.isAttachedToWindow() || XposedHelpers.getBooleanField(owner, "mSplitShadeEnabled")
                    || !(boolean) XposedHelpers.callMethod(owner, "isKeyguardShowing$1")) {
                cancel();
                return;
            }
            Object entries = XposedHelpers.getObjectField(owner, "mActiveNotificationsInteractor");
            if ((boolean) XposedHelpers.callMethod(entries, "getAreAnyNotificationsPresentValue")) {
                cancel();
                occupied = true;
                return;
            }
            if (!occupied && pending == null) return;
            if ((boolean) XposedHelpers.callMethod(XposedHelpers.getObjectField(owner, "mMediaDataManager"),
                    "hasActiveMedia")) {
                cancel();
                return;
            }
            occupied = false;
            // Do not extend the deadline on consecutive layout passes.
            if (pending == null && !next.postDelayed(recheck, 420)) return;
            pending = (Runnable) p.thisObject;
            p.setResult(null);
        } catch (Throwable incompatibleBuild) {
            cancel();
        }
    }
}
