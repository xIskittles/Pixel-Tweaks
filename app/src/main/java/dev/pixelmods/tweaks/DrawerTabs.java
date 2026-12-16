package dev.pixelmods.tweaks;

import android.animation.ValueAnimator;
import android.view.*;
import android.widget.*;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class DrawerTabs {
    private static final String KEY = "pt.drawer.categories";
    private final ViewGroup drawer;
    private ViewGroup tabs, pager;
    private float x, y, base;
    private final int slop;
    private View workControls;
    private boolean leavingWork;
    private boolean armed, dragging;
    private int origin;
    private ValueAnimator motion;
    private Runnable unpin;

    private DrawerTabs(ViewGroup view) {
        drawer = view;
        slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
    }

    static void install(ClassLoader cl) {
        Class<?> container = findClassIfExists("com.android.launcher3.allapps.ActivityAllAppsContainerView", cl);
        if (container == null) return;
        Class<?> pages = findClassIfExists("com.android.launcher3.PagedView", cl);
        if (pages != null) XposedBridge.hookAllMethods(pages, "snapToPage", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.args.length == 0 || !Integer.valueOf(1).equals(p.args[0]) ||
                        !(getAdditionalInstanceField(p.thisObject, KEY) instanceof DrawerTabs)) return;
                // Keep the native page-change callbacks, but finish the internal slide immediately.
                if (p.args.length == 4 && p.args[3] instanceof Boolean) p.args[3] = true;
            }
        });
        XC_MethodHook hook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                ViewGroup v = (ViewGroup)p.thisObject;
                DrawerTabs state = (DrawerTabs)getAdditionalInstanceField(v, KEY);
                if (state == null) {
                    state = new DrawerTabs(v);
                    setAdditionalInstanceField(v, KEY, state);
                }
                switch (p.method.getName()) {
                    case "dispatchDraw" -> state.style();
                    case "onInterceptTouchEvent" -> {
                        if (state.intercept((MotionEvent)p.args[0])) p.setResult(true);
                    }
                    case "onTouchEvent" -> {
                        if (state.dragging) {
                            state.touch((MotionEvent)p.args[0]);
                            p.setResult(true);
                        }
                    }
                }
            }
        };
        for (String method : new String[]{"dispatchDraw", "onInterceptTouchEvent", "onTouchEvent"})
            XposedBridge.hookAllMethods(container, method, hook);
    }

    private ViewGroup findStrip(ViewGroup parent, int depth) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (!(child instanceof ViewGroup group) || !child.isShown()) continue;
            if (group instanceof HorizontalScrollView && group.getChildAt(0) instanceof LinearLayout line
                    && line.getChildCount() >= 2 && line.getChildAt(0) instanceof TextView
                    && line.getChildAt(0).isClickable()) return line;
            if (depth > 0) {
                ViewGroup found = findStrip(group, depth - 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void style() {
        if (tabs == null || !tabs.isShown() || !tabs.isAttachedToWindow()) {
            tabs = findStrip(drawer, 2);
            if (tabs == null) return;
            int id = drawer.getResources().getIdentifier("all_apps_tabs_view_pager", "id",
                    drawer.getContext().getPackageName());
            pager = drawer.findViewById(id);
            workControls = drawer.findViewById(drawer.getResources().getIdentifier("work_utility_view",
                    "id", drawer.getContext().getPackageName()));
        }
        if (leavingWork && workControls != null && !workControls.isShown()) {
            workControls.setTransitionAlpha(1);
            leavingWork = false;
        }
        // Keep the original chips and their selection ripple, remove the extra grey capsule.
        if (tabs.getParent() instanceof HorizontalScrollView scroll &&
                scroll.getParent() instanceof FrameLayout frame && frame.getBackground() != null)
            frame.setBackground(null);
    }

    private int selected() {
        for (int i = 0; i < tabs.getChildCount(); i++)
            if (tabs.getChildAt(i).isSelected()) return i;
        return -1;
    }

    private boolean intercept(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (motion != null && motion.isStarted()) motion.end();
            if (unpin != null) unpin.run();
            dragging = false;
            x = e.getX();
            y = e.getY();
            origin = tabs != null && tabs.isShown() ? selected() : -1;
            armed = origin >= 0 && pager != null && pager.isShown() && y >= pager.getY();
            return false;
        }
        if (!armed || action != MotionEvent.ACTION_MOVE) return false;
        float dx = Math.abs(e.getX()-x), dy = Math.abs(e.getY()-y);
        if (e.getPointerCount() != 1 || dy > slop && dy >= dx) armed = false;
        if (armed && dx > slop && dx > 1.25f * dy) {
            base = pager.getTranslationX();
            dragging = true;
            armed = false;
            return true;
        }
        return false;
    }

    private void touch(MotionEvent e) {
        int action = e.getActionMasked();
        float dx = e.getX() - x;
        int direction = dx < 0 ? 1 : -1;
        if (tabs.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) direction *= -1;
        int current = origin;
        int index = current + direction;
        boolean valid = current >= 0 && index >= 0 && index < tabs.getChildCount();
        float width = Math.max(1, pager.getWidth());
        if (action == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1) {
            float amount = Math.min(1, Math.abs(dx) / (width * .5f));
            pager.setTranslationX(base + Math.signum(dx) * amount * width * (valid ? .12f : .03f));
            pager.setTransitionAlpha(valid ? 1 - amount * .65f : 1);
            if (current == 1 && workControls != null) workControls.setTransitionAlpha(pager.getTransitionAlpha());
            return;
        }
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL && e.getPointerCount() == 1) return;
        dragging = false;
        boolean commit = valid && action == MotionEvent.ACTION_UP && Math.abs(dx) > Math.max(3 * slop, width * .09f);
        float start = pager.getTranslationX() - base, alpha = pager.getTransitionAlpha();
        float offset = Math.signum(dx) * width * .14f;
        boolean[] switched = {false};
        motion = ValueAnimator.ofFloat(0, 1);
        motion.setDuration(commit ? 240 : 140);
        motion.setInterpolator(new android.view.animation.LinearInterpolator());
        motion.addUpdateListener(a -> {
            float f = (float)a.getAnimatedValue();
            if (commit && f < .32f) {
                float t = f / .32f;
                pager.setTransitionAlpha(alpha * (1-t));
                pager.setTranslationX(base + start + (offset-start)*t);
                if (current == 1 && workControls != null) workControls.setTransitionAlpha(alpha * (1-t));
            } else {
                if (commit && !switched[0]) {
                    switched[0] = true;
                    if (workControls != null) {
                        leavingWork = current == 1;
                        workControls.setTransitionAlpha(leavingWork ? 0 : 1);
                    }
                    select(index);
                }
                float t = commit ? (1-f)/.68f : 1-f;
                pager.setTransitionAlpha(1 - t * (commit ? 1 : 1-alpha));
                pager.setTranslationX(base + (commit ? -offset : start) * t*t);
                if (!commit && current == 1 && workControls != null)
                    workControls.setTransitionAlpha(pager.getTransitionAlpha());
            }
        });
        motion.start();
    }

    private void select(int index) {
        View target = tabs.getChildAt(index);
        if (target == null) return;
        keepVisibleTabStill(target);
        // Work's own click clears the personal filter and changes profile.
        // Preselecting that page would cause two competing profile updates.
        boolean work = index == 1 && "apps_list_view_work".equals(workPageId());
        if (!work && (int)callMethod(pager, "getCurrentPage") != 0)
            callMethod(pager, "setCurrentPage", 0);
        if (work) setAdditionalInstanceField(pager, KEY, this);
        try { target.performClick(); }
        finally { if (work) removeAdditionalInstanceField(pager, KEY); }

    }

    // PL Enhanced recenters even fully visible chips on a profile change.
    // Hold the original viewport until its smooth scroll finishes.
    private void keepVisibleTabStill(View target) {
        if (!(tabs.getParent() instanceof HorizontalScrollView strip)) return;
        int left = strip.getScrollX();
        if (target.getLeft() < left || target.getRight() > left + strip.getWidth()) return;
        ViewTreeObserver observer = strip.getViewTreeObserver();
        ViewTreeObserver.OnPreDrawListener pin = () -> {
            if (strip.getScrollX() != left) strip.scrollTo(left, 0);
            return true;
        };
        observer.addOnPreDrawListener(pin);
        unpin = () -> {
            if (observer.isAlive()) observer.removeOnPreDrawListener(pin);
            strip.removeCallbacks(unpin);
            unpin = null;
        };
        strip.postDelayed(unpin, 350);
    }

    private String workPageId() {
        View work = pager.getChildAt(1);
        return work == null || work.getId() <= 0 ? "" : work.getResources().getResourceEntryName(work.getId());
    }
}
