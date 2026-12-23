package dev.pixelmods.tweaks;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.function.Consumer;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Only observes events already routed to the shade by SystemUI or Launcher. */
final class SplitShade {
    private static final String PKG = "com.android.systemui.shade.";
    static boolean quick;
    private static Object panel, qs;
    private static boolean fromLockedQs;
    private static boolean armed, switching, target, driving, lockedPull;
    private static float x, y, travel, progress;
    private static long downTime = -1;
    private static ValueAnimator animator;
    private static ShadeReveal reveal;

    private static void finishReveal() {
        if (reveal != null) reveal.finish();
        reveal = null;
    }

    private static void drop(float amount) {
        progress = amount;
        if (reveal != null) reveal.move(amount);
    }

    private static void finishDrop(boolean commit) {
        ValueAnimator a = ValueAnimator.ofFloat(progress, commit ? 1f : 0f);
        animator = a;
        a.setDuration(180 + Math.round(130 * Math.abs(progress - (commit ? 1 : 0))));
        a.setInterpolator(new android.view.animation.DecelerateInterpolator());
        a.addUpdateListener(v -> drop((float)v.getAnimatedValue()));
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator v) {
                if (animator != v) return;
                animator = null;
                finishReveal();
                if (!commit) {
                    mode(true);
                    fraction(1);
                    callMethod(panel, "setExpandedFraction", 1f);
                }
            }
        });
        a.start();
    }

    private static boolean collapsed() { return (boolean) callMethod(panel, "isFullyCollapsed"); }
    private static int state() { return getIntField(panel, "mBarState"); }
    private static boolean allowed() { return (boolean) callMethod(qs, "isExpansionEnabled"); }

    private static void mode(boolean value) {
        quick = value;
        driving = true;
        try {
            callMethod(qs, "setExpandImmediate", value);
            callMethod(panel, "setShowShelfOnly", value);
        } finally { driving = false; }
    }

    private static void begin(MotionEvent e) {
        if (e.getDownTime() == downTime) return;
        downTime = e.getDownTime();
        if (animator != null) animator.end();
        finishReveal();
        View view = (View) getObjectField(panel, "mView");
        if (view.getWidth() == 0) return;
        x = e.getRawX();
        y = e.getY();
        target = x >= view.getWidth() / 2f;
        boolean edge = y <= getIntField(panel, "mStatusBarMinHeight");
        travel = view.getHeight();
        armed = switching = false;
        boolean opening = collapsed();
        lockedPull = false;
        // A drag that starts inside open keyguard QS belongs to QS even after
        // its height reaches zero. The next DOWN gets normal keyguard routing.
        fromLockedQs = state()==1 && (boolean)callMethod(qs,"getExpanded") && !keyguardExiting();
        if(fromLockedQs) quick=true;
        if (state() == 1 && !edge && !(boolean)callMethod(qs, "getExpanded")) {
            quick = false;
            target = false;
        }
        if (state() == 1 && edge && !target && (boolean)callMethod(qs, "getExpanded")) {
            armed = lockedPull = true;
            return;
        }
        if (opening || state() == 1) {
            if (state() == 1 && !edge) return;
            if (animator != null) animator.cancel();
            if (state() == 1) quick = target && allowed();
            else mode(target && allowed());
            return;
        }
        armed = edge && target != quick && (!target || allowed());
        if (target) travel = Math.min(view.getHeight() * .28f, 220 * view.getResources().getDisplayMetrics().density);
    }

    private static void fraction(float f) {
        progress = f;
        float min = getIntField(qs, "mMinExpansionHeight");
        float max = getIntField(qs, "mMaxExpansionHeight");
        driving = true;
        try {
            callMethod(qs, "setExpansionHeight", min + (max - min) * f);
            callMethod(panel, "updateExpandedHeightToMaxHeight");
        } finally { driving = false; }
    }

    private static void settle(boolean right) {
        if (animator != null) animator.cancel();
        quick = right;
        float end = right ? 1 : 0;
        ValueAnimator a = ValueAnimator.ofFloat(progress, end);
        animator = a;
        a.setDuration(100 + (long)(180 * Math.abs(end - progress)));
        a.setInterpolator(new android.view.animation.DecelerateInterpolator());
        a.addUpdateListener(v -> fraction((float)v.getAnimatedValue()));
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator v) { animator = null; }
            @Override public void onAnimationEnd(android.animation.Animator v) {
                if (animator != v) return;
                animator = null;
                mode(right);
                fraction(end);
                callMethod(panel, "setExpandedFraction", 1f);
            }
        });
        a.start();
    }

    private static boolean dispatch(View view, MotionEvent e, XC_MethodHook.MethodHookParam p) throws Throwable {
        if (panel == null || qs == null) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) { begin(e); return false; }
        if (!armed && !switching) return false;
        if (action == MotionEvent.ACTION_MOVE) {
            float dy = e.getY() - y;
            if (!switching) {
                float dx = Math.abs(e.getRawX() - x);
                float slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
                if (dy < -slop || dx > Math.max(slop, dy) || e.getPointerCount() != 1) armed = false;
                if (!armed || dy <= slop) return false;
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                try { XposedBridge.invokeOriginalMethod(p.method, view, new Object[]{cancel}); }
                finally { cancel.recycle(); }
                if (animator != null) animator.cancel();
                switching = true;
                if (!target) {
                    reveal = ShadeReveal.start(view, (View)getObjectField(qs, "mQsFrame"));
                    mode(false);
                    if (lockedPull) {
                        callMethod(qs, "closeQs");
                        callMethod(getObjectField(panel, "mLockscreenShadeTransitionController"),
                                "goToLockedShade", (Object)null, false);
                    } else {
                        fraction(0);
                        callMethod(panel, "setExpandedFraction", 1f);
                    }
                } else {
                    mode(false);
                    quick = true;
                }
            }
            float f = Math.max(0, Math.min(1, dy / travel));
            if (target) fraction(f);
            else drop(f);
            return true;
        }
        boolean consume = switching;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            armed = switching = false;
            if (consume) {
                boolean commit = action == MotionEvent.ACTION_UP && e.getY() - y >
                        Math.min(travel * .15f, 36 * view.getResources().getDisplayMetrics().density);
                if (target) settle(commit);
                else finishDrop(commit);
            }
        }
        return consume;
    }

    static boolean keyguardExiting() {
        if (panel == null) return false;
        try {
            Object state = getObjectField(panel, "mKeyguardStateController");
            return state != null && (getBooleanField(state, "mKeyguardGoingAway")
                    || getBooleanField(state, "mKeyguardFadingAway"));
        } catch (RuntimeException | LinkageError unsupported) {
            return false;
        }
    }

    static float quickProgress() {
        if (qs == null || state() != 1) return 0;
        return Math.max(0, Math.min(1, getFloatField(qs, "mExpansionHeight") /
                Math.max(1, getIntField(qs, "mMaxExpansionHeight"))));
    }

    static float mediaReservation() {
        if (qs == null || state() != 1 || quick) return 0;
        float transition = getFloatField(qs, "mTransitioningToFullShadeProgress");
        if (transition <= 0) return 0;
        Object controller = getObjectField(qs, "mNotificationStackScrollLayoutController");
        if (controller == null) return 0;
        ViewGroup list = (ViewGroup)getObjectField(controller, "mView");
        if (list == null) return 0;
        for (int i = 0; i < list.getChildCount(); i++) {
            View media = list.getChildAt(i);
            if (media.getVisibility() == View.VISIBLE && media.getClass().getName().endsWith(".MediaContainerView"))
                return media.getHeight() * transition;
        }
        return 0;
    }

    static float lockProgress() {
        if (qs == null || state() != 1) return 1;
        return Math.max(getFloatField(qs, "mTransitioningToFullShadeProgress"), quickProgress());
    }

    private static View hiddenFrame;
    private static android.graphics.Rect savedClip;
    private static final android.graphics.Rect EMPTY = new android.graphics.Rect();

    // A media host can attach before the first keyguard layout. Never expose
    // the collapsed compose surface during that handoff, even for one frame.
    static void guardFrame() {
        if (qs == null) return;
        View frame = (View)getObjectField(qs, "mQsFrame");
        boolean hide = frame != null && (collapsed() || (state() == 1 && lockProgress() <= .001f));
        if (hiddenFrame != null && (hiddenFrame != frame || !hide)) {
            hiddenFrame.setClipBounds(savedClip);
            hiddenFrame = null;
        }
        if (hide && hiddenFrame == null) {
            savedClip = frame.getClipBounds();
            hiddenFrame = frame;
            frame.setClipBounds(EMPTY);
        }
    }

    static void shiftMedia(float px) {
        if (qs == null) return;
        View frame = (View)getObjectField(qs, "mQsFrame");
        if (frame == null) return;
        float offset = getIntField(qs, "mMinExpansionHeight") > frame.getResources().getDisplayMetrics().density * 120
                && state() != 1 ? px : 0;
        if (state() == 1 && !quick) {
            float transition = getFloatField(qs, "mTransitioningToFullShadeProgress");
            offset = 72 * frame.getResources().getDisplayMetrics().density * transition;
        }
        if (collapsed()) offset = 0;
        if (frame instanceof ViewGroup && ((ViewGroup)frame).getChildCount() > 0) {
            View content = ((ViewGroup)frame).getChildAt(0);
            // Follow panel travel in either direction. ShadeReveal owns the
            // carousel during QS handoff, and keyguard has its own media host.
            float f = quick || reveal != null || switching || animator != null ? 1f
                    : state() == 1 ? lockProgress() : getFloatField(panel, "mExpandedFraction");
            // Fade out before the shade clips the player down to a thin strip.
            f = Math.max(0, Math.min(1, (f - .24f) / .70f));
            float alpha = f * f * (3 - 2 * f);
            if (content.getTransitionAlpha() != alpha) content.setTransitionAlpha(alpha);
            offset -= (1 - alpha) * 22 * frame.getResources().getDisplayMetrics().density;
            if (content.getTranslationY() != offset) content.setTranslationY(offset);
        }
    }

    static void install(ClassLoader cl, Consumer<Object> ready) {
        Class<?> controller = findClassIfExists(PKG + "NotificationPanelViewController", cl);
        if (controller == null) return;
        // SystemUI normally launches every row from the collapsed QS shelf.
        // Apply its destination layout directly while our reveal owns the stack.
        Class<?> rowState = findClassIfExists(
                "com.android.systemui.statusbar.notification.stack.ExpandableViewState", cl);
        if (rowState != null) XposedBridge.hookAllMethods(rowState, "animateTo", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (reveal == null || p.args.length == 0 || !(p.args[0] instanceof View child)
                        || !reveal.owns(child)) return;
                callMethod(p.thisObject, "applyToView", child);
                p.setResult(null);
            }
        });
        // During our reveal the carousel switches hosts underneath the fade.
        // Suppress only the simultaneous stock bounds animator for that handoff.
        Class<?> hierarchy = findClassIfExists(
                "com.android.systemui.media.controls.ui.controller.MediaHierarchyManager", cl);
        if (hierarchy != null) XposedBridge.hookAllMethods(hierarchy, "shouldAnimateTransition", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (reveal != null) p.setResult(false);
            }
        });
        Class<?> host = findClassIfExists("com.android.systemui.media.controls.ui.view.MediaHost", cl);
        if (host != null) XposedBridge.hookAllMethods(host, "updateViewVisibility", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (getIntField(p.thisObject, "location") == 1)
                    setBooleanField(getObjectField(p.thisObject, "state"), "showsOnlyActiveMedia", false);
            }
        });
        Class<?> q = findClass(PKG + "QuickSettingsControllerImpl", cl);
        Class<?> hooked = findClassIfExists("com.android.systemui.qs.composefragment.QSFragmentCompose", cl);
        if (hooked != null) {
            XposedBridge.hookAllMethods(hooked, "setFancyClipping", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam clip) {
                    if (qs == null || clip.args.length != 7) return;
                    View frame = (View)getObjectField(qs, "mQsFrame");
                    if (frame == null) return;
                    float dp = frame.getResources().getDisplayMetrics().density;
                    if (collapsed()) return;
                    if (state() == 1) {
                        if (!quick) clip.args[1] = (int)clip.args[1] + Math.round(72 * dp *
                                getFloatField(qs, "mTransitioningToFullShadeProgress"));
                        return;
                    }
                    int min = getIntField(qs, "mMinExpansionHeight");
                    if (min <= 120 * dp) return;
                    float f = (getFloatField(qs, "mExpansionHeight") - min) /
                            Math.max(1, getIntField(qs, "mMaxExpansionHeight") - min);
                    int extra = Math.round(72 * dp * (1 - f));
                    clip.args[1] = (int)clip.args[1] + extra;
                }
            });
        }
        XposedBridge.hookAllConstructors(controller, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                panel = p.thisObject;
                qs = getObjectField(panel, "mQsController");
                ready.accept(panel);
            }
        });
        XposedBridge.hookAllMethods(findClass(PKG + "NotificationShadeWindowView", cl), "dispatchTouchEvent", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws Throwable {
                if (dispatch((View)p.thisObject, (MotionEvent)p.args[0], p)) p.setResult(true);
            }
        });
        XC_MethodHook touch = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (panel == null || qs == null) return;
                for (Object arg : p.args) if (arg instanceof MotionEvent) {
                    MotionEvent e = (MotionEvent)arg;
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) begin(e);
                }
            }
        };
        Class<?> handler = findClass(PKG + "NotificationPanelViewController$TouchHandler", cl);
        XposedBridge.hookAllMethods(handler, "onTouchEvent", touch);
        XposedBridge.hookAllMethods(handler, "onInterceptTouchEvent", touch);
        XposedBridge.hookAllMethods(q, "shouldQuickSettingsIntercept", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if(p.thisObject!=qs) return;
                if(fromLockedQs && state()==1 && !switching && p.args.length==3
                        && (float)p.args[2]<0 && (boolean)callMethod(qs,"getExpanded")){
                    p.setResult(true);
                } else if(state()!=1 || !quick) p.setResult(false);
            }
        });
        XposedBridge.hookAllMethods(q, "setExpandImmediate", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject != qs || driving) return;
                if (quick && !(boolean)p.args[0] && !collapsed() && state() != 1) p.setResult(null);
            }
        });
        XposedBridge.hookAllMethods(q, "setExpansionHeight", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject != qs || driving) return;
                if (state() == 1) {
                    if (!quick && !lockedPull && !target && (float)p.args[0] > 0) p.args[0] = 0f;
                    return;
                }
                if (switching || animator != null) p.setResult(null);
                else if (!quick && (float)p.args[0] > getIntField(qs, "mMinExpansionHeight"))
                    p.args[0] = (float)getIntField(qs, "mMinExpansionHeight");
            }
        });
        XposedBridge.hookAllMethods(controller, "notifyExpandingFinished", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject == panel && !switching && quick &&
                        (collapsed() || (state() == 1 && !(boolean)callMethod(qs, "getExpanded")))) {
                    mode(false);
                    callMethod(qs, "closeQs");
                }
            }
        });
    }
}
