package dev.pixelmods.tweaks;

import android.content.Context;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.view.ViewOutlineProvider;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.TextView;
import android.widget.LinearLayout;
import java.util.function.Consumer;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import static dev.pixelmods.tweaks.LockGeometry.*;
import static dev.pixelmods.tweaks.MainHook.*;

final class PixelLockscreen implements ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnDrawListener {
    private static final String KEY = "pixeltweaks.lockscreen";
    private static final String STACK = "com.android.systemui.statusbar.notification.stack.";
    private final ViewGroup root;
    private final NoticeDigest digest=new NoticeDigest();
    private boolean summarizing;
    private final LockGeometry geometry = new LockGeometry();
    private final LockGeometry ambient = new LockGeometry();
    private float awakeMediaHeight, pulseOffset, lastLargeRow, lastSmallRow;
    private View clippedStack;
    private final android.graphics.Rect safeClip = new android.graphics.Rect();
    private android.graphics.Rect priorClip;
    private View fadingCard;
    private void fadeCard(View card, float value) {
        if (fadingCard != null && fadingCard != card) fadingCard.setTransitionAlpha(1);
        fadingCard = value < 1 ? card : null;
        if (card != null && card.getTransitionAlpha() != value) card.setTransitionAlpha(value);
    }

    private View currentMedia;
    private long attachedAt;
    private boolean ambientPlayer, pulsing;
    private final android.util.ArrayMap<View, Float> covered = new android.util.ArrayMap<>();

    private void cover(View view) {
        float alpha = view.getTransitionAlpha();
        if (alpha == 0) return;
        covered.put(view, alpha);
        view.setTransitionAlpha(0);
    }

    private void reveal(int index) {
        View view = covered.keyAt(index);
        float alpha = covered.removeAt(index);
        if (view.getTransitionAlpha() == 0) view.setTransitionAlpha(alpha);
    }

    // Only mask overlapping surfaces while the native stack catches up with the
    // media host. Keep SystemUI's own alpha, entry lifetime and shelf icons intact.
    private void guardSurfaces() {
        boolean player = shown(currentMedia) && currentMedia.getParent() == stack;
        float bottom = player ? currentMedia.getY() + currentMedia.getHeight() : 0;
        for (int i = covered.size() - 1; i >= 0; i--) {
            View v = covered.keyAt(i);
            if (v.getParent() != stack || !(v == currentMedia ? ambientPlayer :
                    v == shelf ? pulsing || summarizing : player && v.getClass().getName().endsWith(".ExpandableNotificationRow")
                    && v.getY() < bottom)) reveal(i);
        }
        if ((pulsing || summarizing) && shelf != null) cover(shelf);
        if (!player) return;
        if (ambientPlayer) cover(currentMedia);
        for (int i = 0; i < stack.getChildCount(); i++) {
            View child = stack.getChildAt(i);
            if (shown(child) && child.getY() < bottom &&
                    child.getClass().getName().endsWith(".ExpandableNotificationRow")) cover(child);
        }
    }
    private float lastDoze;
    private long wakeStart;
    private boolean guardPulse, holdingList;
    private long listStart;
    private float listAlpha = 1;

    private void updateListFade(boolean largeFace, boolean ready) {
        if (largeFace) {
            holdingList = true;
            listStart = 0;
        }
        if (!holdingList) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (!largeFace && ready && listStart == 0) listStart = now;
        float f = listStart == 0 ? 0 : clamp((now - listStart - 35) / 160f, 0, 1);
        listAlpha = f * f * (3 - 2 * f);
        stack.setTransitionAlpha(listAlpha);
        if (f >= 1) holdingList = false;
        else if (listStart != 0) root.postInvalidateOnAnimation();
    }

    private void endListFade(float alpha) {
        fadeCard(null, 1);
        if (holdingList && stack != null) stack.setTransitionAlpha(alpha);
        listAlpha = 1;
        listStart = 0;
        holdingList = false;
    }
    private View suppressedIcons;
    private float originalIconAlpha;
    private final Budget budget = new Budget();
    private final Transform clock = new Transform(), date = new Transform(), dots = new Transform();
    private View smartspace;
    private int originalCardTop, placedCardTop;
    private final int dotsId;
    private float pageSpace = -1;
    private boolean hasPages;
    private ValueAnimator pageMotion;
    private final int sensorBackgroundId;
    private View pageDots;
    private final Transform large = new Transform(), largeDate = new Transform(), aod = new Transform();
    private final int startId, endId, aodId, indicationId;
    private final Transform shelfIcons = new Transform();
    private final Transform shelfGap = new Transform();
    private final Transform[] labels = {new Transform(), new Transform()};
    private static final float MAX_PRESS = 1.10f;
    private static final ViewOutlineProvider CIRCLE = new ViewOutlineProvider() {
        @Override public void getOutline(View view, Outline outline) {
            int side = Math.min(view.getWidth(), view.getHeight());
            int x = (view.getWidth() - side) / 2, y = (view.getHeight() - side) / 2;
            outline.setOval(x, y, x + side, y + side);
        }
    };
    private ViewGroup stack;
    private View placeholder, shelf;
    private int originalTop, originalBottom, appliedTop = -1, appliedBottom;
    private float oldShelfX, appliedShelfX;
    private boolean movedShelf, failed;
    private float oldStackY, appliedStackY;
    private boolean movedStack, fading;
    private final int slotId, sensorId, stackId, mediaId, dateId, largeDateId;
    private final float[] bounds = new float[2];

    private static final class Budget {
        int height, cardLimit=-1;
        boolean player, mediaCard, solo;
    }

    static void install(ClassLoader cl, Consumer<Context> setup) {
        Class<?> keyguard = XposedHelpers.findClassIfExists(
                "com.android.systemui.keyguard.ui.view.KeyguardRootView", cl);
        if (keyguard == null) return;
        ViewedNotice.install(cl);
        ClockSettle.install(cl);
        FlexOptics.install(cl);
        installPaging(cl);
        // Pixel chooses the vertical layout when there is no next alarm.
        // Keep the small clock row horizontal before it measures its children.
        Class<?> dateView = XposedHelpers.findClassIfExists(
                "com.google.android.systemui.smartspace.DateSmartspaceView", cl);
        if (dateView != null) XposedBridge.hookAllMethods(dateView, "setOrientation", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View v = (View)p.thisObject;
                if ((int)p.args[0] != LinearLayout.VERTICAL || !(v.getParent() instanceof View parent)) return;
                Object owner = XposedHelpers.getAdditionalInstanceField(parent, KEY);
                if (owner instanceof PixelLockscreen layout && (v.getId() == layout.dateId || v.getId() == layout.largeDateId))
                    p.args[0] = LinearLayout.HORIZONTAL;
            }
        });
        Class<?> calculator = XposedHelpers.findClass(STACK + "NotificationStackSizeCalculator", cl);
        Class<?> scroller = XposedHelpers.findClass(STACK + "NotificationStackScrollLayout", cl);
        // Keep the native shelf, grouping, icons, privacy decisions and expansion gestures.
        XposedHelpers.findAndHookMethod(calculator, "computeHeight", scroller, int.class,
                float.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) throws Throwable {
                if (p.hasThrowable()) return;
                Object list = p.args[0];
                Budget b = (Budget) XposedHelpers.getAdditionalInstanceField(list, KEY);
                if (b == null || b.height <= 0 || !locked(list)
                        || !(boolean) XposedHelpers.callMethod(p.thisObject, "onLockscreen")) return;
                int count = (int) p.args[1];
                float height = (float) p.getResult();
                // Index zero is shelf-only. The first entry on Pixel is the media host.
                if (b.player || b.mediaCard) {
                    count = b.player ? 1 : 0;
                    if (count != (int) p.args[1]) height = measure(p, count);
                } else if (b.cardLimit>=0) {
                    int limit=b.cardLimit;
                    if(count>=0) limit=Math.min(limit,Math.max(count,b.solo?1:0));
                    height=measure(p,limit);
                    while(limit>0 && height>b.height) height=measure(p,--limit);
                } else if (b.solo && count == 0) {
                    float card = measure(p, 1);
                    if (card <= b.height) height = card;
                } else if (height > b.height) {
                    int low = 0, high = count < 0 ? ((ViewGroup) list).getChildCount() : count;
                    height = measure(p, 0);
                    while (low + 1 < high) {
                        int mid = low + (high - low) / 2;
                        float candidate = measure(p, mid);
                        if (candidate <= b.height) {
                            low = mid;
                            height = candidate;
                        } else high = mid;
                    }
                }
                p.setResult(Math.min(height, (float) b.height));
            }

            private float measure(MethodHookParam p, int count) throws Throwable {
                return (float) XposedBridge.invokeOriginalMethod(p.method, p.thisObject,
                        new Object[]{p.args[0], count, p.args[2]});
            }
        });
        XposedBridge.hookAllConstructors(keyguard, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                ViewGroup v = (ViewGroup) p.thisObject;
                if (XposedHelpers.getAdditionalInstanceField(v, KEY) != null) return;
                setup.accept(v.getContext());
                PixelLockscreen layout = new PixelLockscreen(v);
                XposedHelpers.setAdditionalInstanceField(v, KEY, layout);
                v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    public void onViewAttachedToWindow(View view) {
                        view.getViewTreeObserver().addOnPreDrawListener(layout);
                        view.getViewTreeObserver().addOnDrawListener(layout);
                    }
                    public void onViewDetachedFromWindow(View view) {
                        view.getViewTreeObserver().removeOnPreDrawListener(layout);
                        view.getViewTreeObserver().removeOnDrawListener(layout);
                        layout.reset();
                        LockGlass.setActive(false,false);
                        layout.stack = null;
                    }
                });
            }
        });
    }

    // Report completed horizontal pager drags just like the native media
    // carousel. Taps still go through Smartspace's own listener and checks.
    private static void installPaging(ClassLoader cl) {
        Class<?> recycler = XposedHelpers.findClassIfExists("androidx.recyclerview.widget.RecyclerView", cl);
        Class<?> util = XposedHelpers.findClassIfExists("com.google.android.systemui.smartspace.BcSmartSpaceUtil", cl);
        if (recycler == null || util == null) return;
        XC_MethodHook paging = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                MotionEvent e = (MotionEvent)p.args[0];
                boolean down = p.method.getName().equals("onInterceptTouchEvent");
                if (e.getActionMasked() != (down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP)
                        || e.getPointerCount() != 1) return;
                View list = (View)p.thisObject;
                if (!(list.getParent() instanceof View pager) ||
                        !(pager.getParent() instanceof View card) ||
                        !(card.getParent() instanceof View parent)) return;
                Object owner = XposedHelpers.getAdditionalInstanceField(parent, KEY);
                if (!(owner instanceof PixelLockscreen layout) || layout.smartspace != card) return;
                int state = XposedHelpers.getIntField(list, "mScrollState");
                if (down) {
                    if (state == 2) finishPaging((ViewGroup)list, pager, e.getX());
                    return;
                }
                if (state != 1) return;
                Object manager = XposedHelpers.getStaticObjectField(util, "sFalsingManager");
                if (manager != null) XposedHelpers.callMethod(manager, "isFalseTouch", 21);
            }
        };
        XposedBridge.hookAllMethods(recycler, "onTouchEvent", paging);
        XposedBridge.hookAllMethods(recycler, "onInterceptTouchEvent", paging);
    }

    // RecyclerView otherwise consumes the next DOWN to brake the settling
    // animation. Only complete a nearly landed page under the actual pointer.
    private static void finishPaging(ViewGroup list, View pager, float x) {
        int selected = XposedHelpers.getIntField(pager, "mCurrentItem");
        for (int i = 0; i < list.getChildCount(); i++) {
            View page = list.getChildAt(i);
            int dx = page.getLeft() - list.getPaddingLeft();
            if (Math.abs(dx) > list.getWidth() / 4 || x < page.getLeft() || x >= page.getRight()) continue;
            if ((int)XposedHelpers.callMethod(list, "getChildAdapterPosition", page) != selected) return;
            if (dx != 0) list.scrollBy(dx, 0);
            XposedHelpers.callMethod(list, "stopScroll");
            return;
        }
    }

    private void centerDots(View indicator) {
        if (indicator == null || indicator.getWidth() == 0 || !(indicator.getParent() instanceof View parent)) {
            dots.restore();
            return;
        }
        float middle = (indicator.getWidth() + indicator.getPaddingLeft() - indicator.getPaddingRight()) / 2f;
        dots.place(indicator, parent.getWidth() / 2f - indicator.getTranslationX(),
                indicator.getTop(), middle, 1, 1);
    }

    private float pageSpacing(View indicator, float doze) {
        // PagerDots becomes INVISIBLE in doze even when the pages still exist.
        // Do not start a second layout animation at the end of the AOD fade.
        boolean visible = doze > 0 && pageSpace >= 0 ? hasPages :
                indicator != null && indicator.getVisibility() != View.GONE && indicator.getWidth() > 0;
        if (pageDots != indicator) {
            if (pageDots != null) pageDots.setTransitionAlpha(1);
            pageDots = indicator;
        }
        if (pageSpace < 0) {
            hasPages = visible;
            pageSpace = visible ? 1 : 0;
        } else if (hasPages != visible) {
            hasPages = visible;
            if (pageMotion != null) pageMotion.cancel();
            float target = visible ? 1 : 0;
            pageMotion = ValueAnimator.ofFloat(pageSpace, target);
            pageMotion.setDuration(Math.max(80, Math.round(260 * Math.abs(target - pageSpace))));
            pageMotion.setInterpolator(new android.view.animation.PathInterpolator(.22f, 0, .2f, 1));
            pageMotion.addUpdateListener(a -> {
                pageSpace = (float)a.getAnimatedValue();
                root.postInvalidateOnAnimation();
            });
            pageMotion.start();
        }
        float alpha = (visible ? pageSpace : 1) * (1 - doze);
        if (indicator != null && indicator.getTransitionAlpha() != alpha)
            indicator.setTransitionAlpha(alpha);
        return pageSpace;
    }

    private PixelLockscreen(ViewGroup root) {
        this.root = root;
        indicationId = id("keyguard_indication_area");
        startId = id("start_button");
        endId = id("end_button");
        aodId = id("aod_notification_icon_container");
        slotId = id("nssl_placeholder");
        sensorBackgroundId = id("device_entry_icon_bg");
        sensorId = id("device_entry_icon_view");
        stackId = id("notification_stack_scroller");
        mediaId = id("media_controls");
        dotsId = id("smartspace_page_indicator");
        dateId = id("date_smartspace_view");
        largeDateId = id("date_smartspace_view_large");
    }

    private int id(String name) {
        return root.getResources().getIdentifier(name, "id", "com.android.systemui");
    }

    private static boolean locked(Object stack) {
        if (SplitShade.quickProgress() > .001f || XposedHelpers.getIntField(stack, "mStatusBarState") != 1
                || XposedHelpers.getFloatField(stack, "mQsExpansionFraction") > .001f) return false;
        Object state = XposedHelpers.getObjectField(stack, "mAmbientState");
        return state != null
                && XposedHelpers.getFloatField(state, "mFractionToShade") <= .001f;
    }

    private static boolean shown(View v) {
        return v != null && v.getVisibility() == View.VISIBLE && v.getAlpha() > .05f
                && v.getWidth() > 0 && v.getHeight() > 0;
    }

    private View blurHost;
    private android.graphics.drawable.Drawable lockBlur;
    private int lockLevel=-1, lastRadius=-1, lastVeil;

    private void updateLockBlur(int status) {
        if (lockLevel==-2) return;
        try {
            // The status changes before the lockscreen has actually faded out.
            // Keep the full-window blur through that overlap, never the card regions.
            if (lastRadius>0 && status!=2 && shown(root) && SplitShade.keyguardExiting()
                    && root.getWidth()<root.getHeight()) return;
            if (status!=1 || !shown(root) || root.getWidth()>=root.getHeight()) {
                if(lockBlur!=null && lastRadius!=0) { XposedHelpers.callMethod(lockBlur,"setBlurRadius",0); lastRadius=0; }
                if (blurHost!=null && blurHost.getBackground()==lockBlur) blurHost.setBackground(null);
                lockLevel=-1;
                return;
            }
            if (lockLevel<0) {
                lockLevel=Math.min(100,android.provider.Settings.Secure.getInt(
                        root.getContext().getContentResolver(),HomeBlur.LOCK,HomeBlur.LIGHT));
            }
            if (lockLevel<=0) return;
            if (blurHost==null) {
                int id=root.getResources().getIdentifier("scrim_behind","id","com.android.systemui");
                if(id==0) return;
                blurHost=root.getRootView().findViewById(id);
                if (blurHost==null) return;
            }
            if (blurHost.getBackground()!=null && blurHost.getBackground()!=lockBlur) return;
            float doze=clamp(XposedHelpers.getFloatField(XposedHelpers.getObjectField(stack,"mAmbientState"),"mDozeAmount"),0f,1f);
            int radius=Math.round(lockLevel*root.getWidth()/960f*(1-doze));
            if(radius==0) {
                if(lockBlur!=null && lastRadius!=0) { XposedHelpers.callMethod(lockBlur,"setBlurRadius",0); lastRadius=0; }
                if(lockBlur!=null && blurHost.getBackground()==lockBlur) blurHost.setBackground(null);
                return;
            }
            if(lockBlur==null) lockBlur=(android.graphics.drawable.Drawable)XposedHelpers.callMethod(
                    XposedHelpers.callMethod(root,"getViewRootImpl"),"createBackgroundBlurDrawable");
            int veil=WallpaperSoftener.lockVeil();
            int color=(veil & 0xffffff) | (Math.round((veil>>>24)*(1-doze))<<24);
            if(lastVeil!=color){
                lastVeil=color;
                try { XposedHelpers.callMethod(lockBlur,"setColor",color); }
                catch(RuntimeException | LinkageError e) { android.util.Log.w("PixelSoft","Lock tint unavailable",e); }
            }
            if(radius!=lastRadius) {
                XposedHelpers.callMethod(lockBlur,"setBlurRadius",radius);
                lastRadius=radius;
            }
            if(blurHost.getBackground()!=lockBlur) {
                blurHost.setBackground(lockBlur);
                android.util.Log.i("PtGlass","Keyguard blur "+lockLevel);
            }
        } catch(RuntimeException | LinkageError e) { lockLevel=-2; }
    }

    @Override public boolean onPreDraw() {
        if (failed) return true;
        try {
            SplitShade.guardFrame();
            if (stack == null || !stack.isAttachedToWindow())
                stack = root.getRootView().findViewById(stackId);
            // The widget hub occludes KeyguardRootView while the device remains locked.
            boolean keyguard=stack!=null && XposedHelpers.getIntField(stack,"mStatusBarState")==1
                    && !SplitShade.keyguardExiting();
            LockGlass.setActive(keyguard && shown(root) && locked(stack),keyguard);
            if (stack == null || root.getWidth() >= root.getHeight()) {
                reset();
                return true;
            }
            float qsProgress = SplitShade.quickProgress();
            float fade = Math.max(0, 1 - qsProgress * 5);
            if (fade < 1 || fading) {
                stack.setTransitionAlpha(fade * fade);
                fading = fade < 1;
            }
            // The status bar becomes SHADE before the final fingerprint fade.
            // Keep the last placed views until the keyguard stops drawing.
            int status = XposedHelpers.getIntField(stack, "mStatusBarState");
            updateLockBlur(status);
            LockGlass.setWallpaperRadius(Math.max(0,lastRadius));
            if (shown(root) && (clock.visible() || date.visible() || aod.visible() || large.visible())
                    && (SplitShade.keyguardExiting() || status == 0)) {
                // ConstraintLayout repositions Smartspace at the stock clock
                // baseline during wake-and-unlock. Keep its actual touch bounds
                // aligned to the last custom layout until the fade is over.
                digest.clear();
                holdCard();
                if (pageDots != null && !pageDots.isShown()) dots.restore();
                if (rimHost != null && !aod.visible()) clearRim();
                return true;
            }
            if (!locked(stack) || !shown(root)) {
                endListFade(fade * fade);
                int bar = XposedHelpers.getIntField(stack, "mStatusBarState");
                if (bar == 1 || bar == 2) {
                    // The shelf keeps its own width animation. Recompute its center
                    // until it fills the stack instead of snapping to the start edge.
                    releaseList();
                    centerShelf((View)XposedHelpers.getObjectField(stack, "mShelf"));
                } else reset();

                return true;
            }
            layout();
        } catch (Throwable t) {
            failed = true;
            XposedBridge.log("Pixel-Tweaks keyguard disabled for this view: " + t);
            try { reset(); } catch (Throwable ignored) {}
        }
        return true;
    }

    @Override public void onDraw() {
        if (failed) return;
        if (holdingList && stack != null && stack.getTransitionAlpha() != listAlpha)
            stack.setTransitionAlpha(listAlpha);
        try {
            // The shelf width animator can run after our pre-draw callback.
            // Re-read the width before the first expanded frame is submitted.
            if (placeholder == null) {
                if (movedShelf && shelf != null && stack != null && !locked(stack)) centerShelf(shelf);
                return;
            }
            Object state = XposedHelpers.getObjectField(stack, "mAmbientState");
            guardSurfaces();
            int padding = XposedHelpers.getIntField(state, "mTopPadding");
            if (!movedStack || stack.getTranslationY() != appliedStackY)
                oldStackY = stack.getTranslationY();
            movedStack = true;
            // During the native clock change the top padding and the first visible
            // child can update on different frames. Anchor to the actual child.
            float anchor = padding;
            if (guardPulse || android.os.SystemClock.uptimeMillis() - attachedAt < 450 || (listStart != 0 && android.os.SystemClock.uptimeMillis() - listStart < 850)) {
                float pulseTop = Float.MAX_VALUE;
                for (int i = 0; i < stack.getChildCount(); i++) {
                    View child = stack.getChildAt(i);
                    if (!shown(child)) continue;
                    String type = child.getClass().getName();
                    boolean row = type.endsWith(".ExpandableNotificationRow");
                    if (guardPulse && row && !XposedHelpers.getBooleanField(child, "mInShelf"))
                        pulseTop = Math.min(pulseTop, child.getY());
                    if (type.endsWith(".MediaContainerView") || row)
                        anchor = Math.min(anchor, child.getY());
                }
                // During a pulse the row can move either side of the padding.
                // Keep its top aligned to the same point as the compact icons.
                if (pulseTop != Float.MAX_VALUE) anchor = pulseTop;
            }
            long elapsed = android.os.SystemClock.uptimeMillis() - wakeStart;
            if (currentMedia != null && elapsed < 1100 && currentMedia.getParent() == stack) {
                float follow = clamp((1100 - elapsed) / 250f, 0, 1);
                anchor += (currentMedia.getY() - anchor) * follow;
            }
            appliedStackY = appliedTop - anchor + pulseOffset;
            if (stack.getTranslationY() != appliedStackY) stack.setTranslationY(appliedStackY);
            if (guardPulse) {
                // A pulsing row can temporarily translate above mTopPadding.
                // Bound just this stack, in its own local coordinate space.
                if (clippedStack != stack) {
                    restoreClip();
                    clippedStack = stack;
                    priorClip = stack.getClipBounds();
                }
                int bottom = Math.max(padding, (int)(geometry.bottom - appliedStackY));
                safeClip.set(0, (int)anchor, stack.getWidth(), bottom);
                if (priorClip != null && !safeClip.intersect(priorClip)) safeClip.setEmpty();
                stack.setClipBounds(safeClip);
            } else restoreClip();
        } catch (Throwable t) {
            XposedBridge.log("PT draw failed: " + t);
            failed = true;
            root.post(this::reset);
        }
    }

    private static void matchSurface(View button, android.content.res.ColorStateList tint) {
        if (button != null && !button.isActivated() && !tint.equals(button.getBackgroundTintList()))
            button.setBackgroundTintList(tint);
    }

    private void sizeShortcut(View button) {
        // Enlarge the actual touch target. SystemUI retains long press, haptics
        // and its own scale animation. Keep the outside margins unchanged.
        if (button.getOutlineProvider() != CIRCLE) button.setOutlineProvider(CIRCLE);
        if (!button.getClipToOutline()) button.setClipToOutline(true);
        float zoom = Math.min(MAX_PRESS, Math.max(button.getScaleX(), button.getScaleY()));
        if (button.getScaleX() != zoom) button.setScaleX(zoom);
        if (button.getScaleY() != zoom) button.setScaleY(zoom);
        int side = Math.round(55 * root.getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams lp = button.getLayoutParams();
        if (lp != null && (lp.width != side || lp.height != side)) {
            lp.width = lp.height = side;
            button.setLayoutParams(lp);
        }
    }

    private void positionLabel(ViewGroup area, View start, View end) {
        if (!shown(area) || (!shown(start) && !shown(end))) {
            endListFade(1);
        lastSmallRow = lastLargeRow = 0;
        for (Transform label : labels) label.restore();
            return;
        }
        float center = root.getWidth() / 2f;
        float radius = center;
        float cy = 0;
        for (int i = 0; i < 2; i++) {
            View button = i == 0 ? start : end;
            if (!shown(button)) continue;
            float half = button.getWidth() / 2f;
            float distance = Math.abs(button.getLeft() + half - center);
            radius = Math.min(radius, distance - half * MAX_PRESS);
            cy = button.getTop() + button.getHeight() / 2f;
        }
        // Reserve the entire pressed state so the caption stays still during a hold.
        float gap = 12 * root.getResources().getDisplayMetrics().density;
        float width = 2 * (radius - gap);
        for (int i = 0; i < labels.length; i++) {
            View child = i < area.getChildCount() ? area.getChildAt(i) : null;
            if (child == null || child.getWidth() == 0 || child.getVisibility() != View.VISIBLE) {
                labels[i].restore();
                continue;
            }
            float scale = Math.min(1, width / child.getWidth());
            float y = cy - area.getTop() + (child.getTop() - area.getHeight() / 2f) * scale;
            labels[i].place(child, center - area.getLeft(), y, child.getWidth() / 2f, scale, scale);
        }
    }

    private void layout() {
        View start = null, end = null;
        ViewGroup area = null;
        ViewGroup icons = null;
        View time = null, big = null, bigRow = null, row = null, glance = null, sensor = null, slot = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v.getId() == startId) sizeShortcut(start = v);
            if (v.getId() == endId) sizeShortcut(end = v);
            if (v.getId() == indicationId && v instanceof ViewGroup) area = (ViewGroup) v;
            if (v.getId() == aodId && v instanceof ViewGroup) icons = (ViewGroup) v;
            if (v.getId() == sensorId) sensor = v;
            if (v.getId() == slotId) slot = v;
            if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || v.getHeight() == 0) continue;
            String name = v.getClass().getName();
            if (name.endsWith(".FlexClockTextView")) time = v;
            else if (name.endsWith(".FlexClockViewGroup")) big = v;
            else if (v.getId() == dateId) row = v;
            else if (v.getId() == largeDateId) bigRow = v;
            else if (name.endsWith(".BcSmartspaceView")) glance = v;
        }
        if (sensor != null && sensor.findViewById(sensorBackgroundId) instanceof android.widget.ImageView bg) {
            android.content.res.ColorStateList tint = bg.getImageTintList();
            if (tint != null && android.graphics.Color.alpha(tint.getDefaultColor()) == 255) {
                matchSurface(start, tint);
                matchSurface(end, tint);
                single.setSurface(tint.getDefaultColor());
                digest.surface(tint.getDefaultColor());
            }
        }
        positionLabel(area, start, end);
        if (glance instanceof ViewGroup card) LockGlass.smartspace(card,
                XposedHelpers.getFloatField(XposedHelpers.getObjectField(stack, "mAmbientState"), "mDozeAmount"));
        updateListFade(big != null && (time == null || shown(big)), time != null && slot != null);
        if (holdingList && glance != null && (time != null || glance.getTop() > 90 * root.getResources().getDisplayMetrics().density))
            fadeCard(glance, listAlpha);
        else fadeCard(null, 1);
        if (big != null && sensor != null && sensor.getTop() > 0) {
            if (time == null) resetSmall(false, glance == null);
            layoutLarge(big, bigRow, glance, sensor);
            if (time == null && glance != null) centerDots(glance.findViewById(dotsId));
        }
        if (time == null || slot == null || sensor == null || sensor.getTop() <= 0) {
            if (big == null) resetSmall(false);
            return;
        }
        float dp = root.getResources().getDisplayMetrics().density;
        float center = root.getWidth() / 2f, width = root.getWidth() - 32 * dp;
        WindowInsets insets = root.getRootWindowInsets();
        float inset = insets == null ? 32 * dp : insets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
        View media = null, pill = null, firstRow = null;
        int rows = 0, hidden = 0;
        View inShelf = null;
        digest.begin();
        for (int i = 0; i < stack.getChildCount(); i++) {
            View child = stack.getChildAt(i);
            String n = child.getClass().getName();
            if (n.endsWith(".NotificationShelf")) pill = child;
            if (n.endsWith(".ExpandableNotificationRow") && child.getVisibility() != View.GONE) {
                rows++;
                if (firstRow == null) firstRow = child;
                boolean folded=XposedHelpers.getBooleanField(child,"mInShelf");
                digest.add(child,folded);
                if (folded) {
                    hidden++;
                    inShelf = child;
                }
            }
            if (n.endsWith(".MediaContainerView") && child.getVisibility() == View.VISIBLE
                    && child.getHeight() > 0) media = child;
        }
        boolean noContentAbove = rows > 0 && media == null && glance == null;
        viewed = noContentAbove && ViewedNotice.seen(firstRow);
        shelfName = hidden == 1 && (rows > 1 || !noContentAbove)
                ? (String)XposedHelpers.getObjectField(inShelf, "mAppName") : null;
        if (shelfName != null && shelfName.trim().isEmpty()) shelfName = null;
        ambientName = rows == 1 && !viewed
                ? (String)XposedHelpers.getObjectField(firstRow, "mAppName") : null;
        boolean mediaCard = glance != null && mediaId != 0 && shown(glance.findViewById(mediaId));
        float shelfH = pill != null && pill.getHeight() > 0 ? pill.getHeight() : 48 * dp;
        if(digest.ready()) shelfH=Math.max(shelfH,digest.height(dp));
        float content = measureRow(row);
        if (content <= 0) row = null;
        float sx = Math.min(width / time.getWidth(), clamp(clockScaleX, 1.05f, 3));
        float sy = clamp(clockScaleY, sx * 1.12f, 3);
        float dx = row == null ? 1 : Math.min(width / content, clamp(dateScaleX, .5f, 2.5f));
        float dy = clamp(dateScaleY, .5f, 2.5f);
        // FlexClock and DateSmartspace include generous font padding. Space
        // their optical bounds, keeping the native views and tap handlers.
        // SystemUI fades the date before the digits. Reserve its last measured
        // height until both have finished, so the outgoing clock stays put.
        if (row != null) lastSmallRow = row.getHeight() * dy;
        float rowH = lastSmallRow;
        float clockH = time.getHeight() * sy;
        float cardH = glance == null ? 0 : glance.getHeight();
        boolean insetCard = cardH >= 96 * dp && !mediaCard;
        float inner = insetCard ? 12 * dp : 0;
        View indicator = glance == null ? null : glance.findViewById(dotsId);
        float doze = clamp(XposedHelpers.getFloatField(
                XposedHelpers.getObjectField(stack, "mAmbientState"), "mDozeAmount"), 0, 1);
        if (lastDoze >= .99f && doze < .99f) wakeStart = android.os.SystemClock.uptimeMillis();
        lastDoze = doze;
        currentMedia = media;
        float pages = pageSpacing(indicator, doze) * 9 * dp;
        if (doze == 0 || media != null) awakeMediaHeight = media == null ? 0 : media.getHeight();
        if (!geometry.fit(dp, inset, sensor.getTop(), keyguardTopOffsetPx,
                rowH * .60f, clockH * .58f,
                cardH - 2 * inner + pages, awakeMediaHeight,
                shelfH + 6 * dp, dateExtraGapPx, cardTopMarginPx, notifTopMarginPx)) {
            resetSmall();
            return;
        }
        // Keep the notification slot stable while its media host fades away.
        // The visible header follows the system doze fraction in both directions.
        float iconTop = geometry.stackTop;
        if (doze > 0 && ambient.fit(dp, inset, sensor.getTop(), keyguardTopOffsetPx,
                rowH * .60f, clockH * .58f, cardH - 2 * inner, 0,
                shelfH + 6 * dp, dateExtraGapPx, cardTopMarginPx, notifTopMarginPx)) {
            geometry.blendHeader(ambient, doze);
            iconTop += (ambient.stackTop - iconTop) * doze;
        }
        float k = geometry.scale;
        // A RenderNode animation matrix also scales the native burn-in
        // translations. Keep the system shift exactly once on both axes,
        // so the gaps stay constant as the AOD offset changes each minute.
        float drift = faceOffset(dp, time.getAlpha() * time.getTransitionAlpha(), false);
        if (row != null) date.place(row, center + (1 - dx * k) * row.getTranslationX(),
                geometry.rowTop + drift - rowH * k * .20f + (1 - dy * k) * row.getTranslationY(),
                (bounds[0] + bounds[1]) / 2, dx * k, dy * k);
        clock.place(time, center + (1 - sx * k) * time.getTranslationX(),
                geometry.clockTop + drift - clockH * k * .21f + (1 - sy * k) * time.getTranslationY(),
                time.getWidth() / 2f, sx * k, sy * k);
        // The small face enters from below on AOD. Keep the card below its
        // moving baseline until the native clock translation has settled.
        float entry = listStart == 0 ? 0 : clamp(1 - (android.os.SystemClock.uptimeMillis()
                - listStart) / 260f, 0, 1);
        float clearance = glance == null ? 0 : doze * entry * entry * 48 * dp;
        if (clearance > 0) root.postInvalidateOnAnimation();
        placeCard(glance, geometry.cardTop - inner * k + clearance, width, k);
        centerDots(indicator);
        // The pulse card is drawn in a separate stack, outside the burn-in layer.
        // Match its top to the actual AOD card, and let the compact strip return
        // only after SystemUI finishes fading out the expanded notification.
        Object state = XposedHelpers.getObjectField(stack, "mAmbientState");
        float hide = XposedHelpers.getFloatField(state, "mHideAmount");
        boolean pulse = doze > .95f && (hide < doze - .01f || XposedHelpers.getBooleanField(state, "mPulsing"));
        pulseOffset = doze > .95f ? clearance + iconTop - geometry.stackTop
                + (glance == null ? time.getTranslationY() : glance.getTranslationY()) : 0;
        guardPulse = doze > .95f;
        pulsing = pulse;
        // On Pixel the ambient player is a BcSmartspaceCard, without a
        // media_controls child. The full player otherwise jumps down one slot
        // while Smartspace is fading in above it.
        ambientPlayer = glance != null && doze > .02f;
        boolean mediaWake = currentMedia != null && doze > .01f
                && android.os.SystemClock.uptimeMillis() - wakeStart < 850;
        summarizing=digest.ready();
        if ((pulse || mediaWake || summarizing) && icons != null) {
            if (suppressedIcons != icons) {
                restoreIcons();
                suppressedIcons = icons;
                originalIconAlpha = icons.getTransitionAlpha();
            }
            if (icons.getTransitionAlpha() != 0) icons.setTransitionAlpha(0);
            clearRim();
        } else {
            restoreIcons();
            positionIcons(icons, center, iconTop + clearance);
        }
        positionStack(slot, media != null, mediaCard, noContentAbove && (rows == 1 || viewed));
        if(summarizing){
            caption.clear();
            shelfCaption.clear();
            bridge.clear();
            clearRim();
            centerShelf(pill);
            float top=geometry.stackTop;
            for(int i=0;i<stack.getChildCount();i++){
                View v=stack.getChildAt(i);
                if(!shown(v)) continue;
                if(v==media || (v.getClass().getName().endsWith(".ExpandableNotificationRow")
                        && !XposedHelpers.getBooleanField(v,"mInShelf"))){
                    int h=XposedHelpers.getIntField(v,"mActualHeight");
                    top=Math.max(top,v.getY()+stack.getTranslationY()+h+8*dp);
                }
            }
            float offsetX=icons==null ? time.getTranslationX() : icons.getTranslationX();
            float offsetY=icons==null ? time.getTranslationY() : icons.getTranslationY();
            float shift=clamp(doze/.65f,0,1);
            float target=iconTop+clearance+offsetY*doze;
            float listTop=top+(target-top)*shift;
            digest.show(root,dp,center+offsetX*doze,listTop,geometry.bottom,doze,
                    pulse || mediaWake ? 0 : listAlpha);
            return;
        }
        digest.clear();
        if (viewed && firstRow instanceof ViewGroup card && card.getVisibility() == View.VISIBLE
                && !XposedHelpers.getBooleanField(card, "mInShelf")) {
            int actual = XposedHelpers.getIntField(card, "mActualHeight");
            caption.show(card, actual, dp);
        } else caption.clear();
        centerShelf(pill);
        bridgeCapsule(pill, icons, iconTop + clearance, doze, pulse || mediaWake || noContentAbove || shelfName != null);
        if (movedShelf) {
            float gap = pill.getTranslationY() > geometry.stackTop - appliedStackY + 12 * dp ? 6 * dp : 0;
            shelfGap.place(pill, pill.getLeft(), pill.getTop() + gap, 0, 1, 1);
        }
    }

    private boolean viewed;
    private String shelfName, ambientName;
    private final ViewedNotice shelfCaption = new ViewedNotice();
    private final ViewedCard caption = new ViewedCard();
    private final ViewedNotice ambientCaption = new ViewedNotice();
    private final CapsuleBridge bridge = new CapsuleBridge();

    private void bridgeCapsule(View pill, ViewGroup icons, float top, float doze, boolean pulse) {
        if (pulse || doze <= 0 || pill == null || icons == null || holdingList) {
            bridge.clear();
            return;
        }
        float ambientAlpha = icons.getVisibility() == View.VISIBLE ? icons.getAlpha() : 0;
        float missing = clamp(1 - ambientAlpha, 0, 1);
        if (missing < .015f || doze >= 1 && ambientAlpha == 0) {
            bridge.clear();
            return;
        }
        ViewGroup source = null;
        if (pill instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++)
                if (group.getChildAt(i) instanceof ViewGroup child &&
                        child.getClass().getName().endsWith("NotificationShelfIconContainer")) source = child;
        }
        bridge.update(root, pill, source, icons, top, doze, missing);
    }

    private final android.graphics.drawable.GradientDrawable rim = new android.graphics.drawable.GradientDrawable();
    private View rimHost;

    private void restoreIcons() {
        if (suppressedIcons != null) suppressedIcons.setTransitionAlpha(originalIconAlpha);
        suppressedIcons = null;
    }

    private void clearRim() {
        if (rimHost != null) rimHost.getOverlay().remove(rim);
        rimHost = null;
        ambientCaption.clear();
    }

    private void positionIcons(ViewGroup icons, float center, float iconTop) {
        if (icons == null || icons.getVisibility() != View.VISIBLE) {
            aod.restore();
            clearRim();
            return;
        }
        int count = 0;
        float left = Float.MAX_VALUE, right = -Float.MAX_VALUE;
        for (int i = 0; i < icons.getChildCount(); i++) {
            View icon = icons.getChildAt(i);
            if (!shown(icon)) continue;
            count++;
            left = Math.min(left, icon.getX());
            right = Math.max(right, icon.getX() + icon.getWidth());
        }
        float dp = icons.getResources().getDisplayMetrics().density;
        float middle = (left + right) / 2;
        float cy = iconTop + 22 * dp;
        String label = count == 1 ? (viewed ? "Просмотрено" : ambientName) : null;
        float labelWidth = label == null ? 0 : ambientCaption.fit(label, dp, 115 * dp);
        if (count > 0) {
            float fit = Math.min(1, (SingleNotice.widthDp(count) - 12) * dp / Math.max(1, right - left));
            aod.place(icons, center - (label == null ? 0 : (labelWidth + 8 * dp) / 2) + (1-fit)*icons.getTranslationX(),
                    cy - fit*icons.getHeight()/2f + (1-fit)*icons.getTranslationY(), middle, fit, fit);
        }
        if (count == 0) { aod.restore(); clearRim(); return; }
        float halfWidth = label == null ? SingleNotice.widthDp(count) * dp / 2 : (labelWidth + 62 * dp) / 2;
        if (rimHost != root) {
            clearRim();
            rimHost = root;
            rim.setStroke(Math.max(1, Math.round(dp)), 0x55ffffff);
            rim.setCornerRadius(20 * dp);
            root.getOverlay().add(rim);
        }
        float x = center + icons.getTranslationX(), y = cy + icons.getTranslationY();
        rim.setBounds(Math.round(x - halfWidth), Math.round(y - 19 * dp),
                Math.round(x + halfWidth), Math.round(y + 19 * dp));
        if (label != null)
            ambientCaption.update(root, y + 4.5f * dp, icons.getAlpha(), dp, x + 13 * dp);
        else ambientCaption.clear();
        int alpha = Math.round(255 * icons.getAlpha());
        if (rim.getAlpha() != alpha) rim.setAlpha(alpha);
    }

    private float measureRow(View row) {
        bounds[0] = Float.MAX_VALUE;
        bounds[1] = -Float.MAX_VALUE;
        if (row instanceof LinearLayout line && line.getOrientation() != LinearLayout.HORIZONTAL) {
            line.setOrientation(LinearLayout.HORIZONTAL);
        }
        if (row != null) collect(row, 0);
        return bounds[1] - bounds[0];
    }

    private final LockGeometry largeGeometry = new LockGeometry();

    private final FlexOptics optics = new FlexOptics();

    private void layoutLarge(View big, View row, View glance, View sensor) {
        float dp = root.getResources().getDisplayMetrics().density;
        float center = root.getWidth() * .5f, width = root.getWidth() - 32 * dp;
        float content = measureRow(row);
        if (content <= 0) row = null;
        float dx = row == null ? 1 : Math.min(width / content, clamp(dateScaleX, .5f, 2.5f));
        float dy = clamp(dateScaleY, .5f, 2.5f);
        if (row != null) lastLargeRow = row.getHeight() * dy;
        float rowH = lastLargeRow;
        // Reserve the stock Smartspace slot even while its card is fading.
        float top = 169 * dp;
        if (glance != null && glance.getTop() < 90 * dp) top = Math.max(top, glance.getBottom() + 6 * dp);
        if (!largeGeometry.fitLarge(dp, top, sensor.getTop(), rowH, big.getHeight(),
                clamp(largeClockScaleY, 1, 1.6f), dateExtraGapPx)) {
            large.restore();
            largeDate.restore();
            return;
        }
        FlexOptics.place(big, optics);
        float sy = largeGeometry.scale;
        float sx = Math.min(width / big.getWidth(), Math.min(largeClockScaleX, sy * 1.1f));
        // The thinner AOD digits have a larger optical inset than the bold lock face.
        float doze = clamp(XposedHelpers.getFloatField(
                XposedHelpers.getObjectField(stack, "mAmbientState"), "mDozeAmount"), 0, 1);
        float fontInset = big.getHeight() * sy * (.046f + .006f * doze);
        float drift = faceOffset(dp, big.getAlpha() * big.getTransitionAlpha(), true);
        large.place(big, center + (1 - sx) * big.getTranslationX(),
                largeGeometry.clockTop + drift - fontInset + (1 - sy) * big.getTranslationY(),
                big.getWidth() * .5f, sx, sy);
        if (row != null) largeDate.place(row, center + (1 - dx) * row.getTranslationX(),
                largeGeometry.rowTop + drift + (1 - dy) * row.getTranslationY(),
                (bounds[0] + bounds[1]) * .5f, dx, dy);
    }

    private void collect(View v, float x) {
        // The parent fades before its children during clock changes. Keep measuring
        // the row until it leaves layout, including the final translucent frames.
        if (v.getVisibility() != View.VISIBLE || v.getWidth() <= 0) return;
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.length() == 0 && t.getCompoundPaddingLeft() == t.getPaddingLeft()
                    && t.getCompoundPaddingRight() == t.getPaddingRight()) return;
            bounds[0] = Math.min(bounds[0], x);
            bounds[1] = Math.max(bounds[1], x + v.getWidth());
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                collect(c, x + c.getX());
            }
        }
    }

    private void positionStack(View slot, boolean player, boolean mediaCard, boolean solo) {
        int top = (int) Math.ceil(geometry.stackTop), bottom = (int) geometry.bottom;
        if (placeholder != slot || slot.getTop() != appliedTop || slot.getBottom() != appliedBottom) {
            originalTop = slot.getTop();
            originalBottom = slot.getBottom();
        }
        int limit=summarizing ? digest.cards() : -1;
        if(summarizing) bottom-=Math.max(0,Math.round(digest.height(root.getResources().getDisplayMetrics().density)
                - 44*root.getResources().getDisplayMetrics().density));
        boolean changed = budget.cardLimit!=limit || placeholder != slot || top != appliedTop || bottom != appliedBottom
                || solo != budget.solo || player != budget.player || mediaCard != budget.mediaCard;
        if (placeholder != slot) attachedAt = android.os.SystemClock.uptimeMillis();
        placeholder = slot;
        appliedTop = top;
        appliedBottom = bottom;
        budget.cardLimit=limit;
        budget.height = bottom - top;
        budget.solo = solo;
        budget.player = player;
        budget.mediaCard = mediaCard;
        if (changed) XposedHelpers.setAdditionalInstanceField(stack, KEY, budget);
        // Layout listeners in SystemUI propagate the slot bounds to the separate stack.
        if (slot.getTop() != top || slot.getBottom() != bottom)
            slot.layout(slot.getLeft(), top, slot.getRight(), bottom);
        if (changed) refresh();
    }

    private void refresh() {
        XposedHelpers.callMethod(stack, "updateContentHeight");
        XposedHelpers.callMethod(stack, "requestChildrenUpdate");
    }

    private final SingleNotice single = new SingleNotice();

    private void centerShelf(View pill) {
        if (pill != shelf || !shown(pill)) restoreShelf();
        if (!(pill instanceof ViewGroup) || !shown(pill)) return;
        ViewGroup group = (ViewGroup) pill;
        for (int i = 0; i < group.getChildCount(); i++) {
            View bg = group.getChildAt(i);
            if (!bg.getClass().getName().endsWith("NotificationShelfBackgroundView")) continue;
            int width = XposedHelpers.getIntField(bg, "mActualWidth");
            if (width <= 0 || width > group.getWidth()) width = bg.getWidth();
            if (!movedShelf || group.getTranslationX() != appliedShelfX)
                oldShelfX = group.getTranslationX();
            shelf = group;
            movedShelf = true;
            boolean right = (boolean) XposedHelpers.callMethod(bg, "isAlignedToRight");
            boolean compact = locked(stack);
            float dp = group.getResources().getDisplayMetrics().density;
            boolean named = compact && shelfName != null;
            float textWidth = named ? shelfCaption.fit(shelfName, dp, 115 * dp) : 0;
            int widthDp = named ? Math.round(textWidth / dp + 62) : SingleNotice.widthDp(shelfCount(group));
            if (compact) width = single.update(bg, right, widthDp);
            else single.clear();
            float left = bg.getX() + (right ? bg.getWidth() - width : 0);
            float middle = left + width / 2f;
            if (named) shelfCaption.update(group, bg.getY() + bg.getHeight() / 2f + 4.5f * dp,
                    1 - lastDoze, dp, middle + 13 * dp);
            else shelfCaption.clear();
            centerIcons(group, middle - (named ? (textWidth + 8 * dp) / 2 : 0),
                    compact ? width : group.getWidth());
            appliedShelfX = (stack.getWidth() - width) / 2f - group.getLeft() - left;
            group.setTranslationX(appliedShelfX);
            return;
        }
    }

    private static int shelfCount(ViewGroup shelf) {
        for (int i = 0; i < shelf.getChildCount(); i++) {
            if (!(shelf.getChildAt(i) instanceof ViewGroup icons) ||
                    !icons.getClass().getName().endsWith("NotificationShelfIconContainer")) continue;
            int count = 0;
            for (int j = 0; j < icons.getChildCount(); j++) {
                View icon = icons.getChildAt(j);
                if (icon.getVisibility() == View.VISIBLE && icon.getAlpha() > .01f) count++;
            }
            return count;
        }
        return 0;
    }

    private void centerIcons(ViewGroup group, float center, int width) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (!(v instanceof ViewGroup icons) ||
                    !v.getClass().getName().endsWith("NotificationShelfIconContainer")) continue;
            float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
            View candidate = null;
            int visible = 0;
            for (int j = 0; j < icons.getChildCount(); j++) {
                View icon = icons.getChildAt(j);
                if (icon.getVisibility() != View.VISIBLE || icon.getAlpha() <= .01f) continue;
                candidate = icon;
                visible++;
                min = Math.min(min, icon.getX());
                max = Math.max(max, icon.getX() + icon.getWidth());
            }
            shelfCaption.replaceDot(visible == 1 && shelfName != null && locked(stack) ? candidate : null);
            if (max > min) {
                float fit = Math.min(1, (width - 12 * icons.getResources().getDisplayMetrics().density) / (max-min));
                shelfIcons.place(icons, center - fit * icons.getTranslationX(),
                        icons.getTop() + (1-fit)*icons.getHeight()/2, (min + max) / 2, fit, fit);
                return;
            }
        }
        shelfIcons.restore();
    }

    private void restoreShelf() {
        shelfIcons.restore();
        single.clear();
        shelfCaption.clear();
        shelfGap.restore();
        if (movedShelf && shelf.getTranslationX() == appliedShelfX) shelf.setTranslationX(oldShelfX);
        movedShelf = false;
        shelf = null;
    }

    // A render-only animation matrix leaves the pager hit box at its old Y.
    // Move its actual bounds, preserving SystemUI's translations for burn-in.
    private void placeCard(View v, float top, float width, float scale) {
        if (smartspace != v) restoreCard();
        if (v == null) return;
        if (smartspace == null || v.getTop() != placedCardTop) originalCardTop = v.getTop();
        smartspace = v;
        placedCardTop = Math.round(top - (1 - scale) * v.getHeight() / 2);
        if (v.getTop() != placedCardTop) v.offsetTopAndBottom(placedCardTop - v.getTop());
        v.setScaleX(width / v.getWidth());
        v.setScaleY(scale);
    }

    private void holdCard() {
        if (smartspace == null || smartspace.getParent() != root) return;
        int top = smartspace.getTop();
        if (top == placedCardTop) return;
        originalCardTop = top;
        smartspace.offsetTopAndBottom(placedCardTop - top);
    }

    private void restoreCard() {
        if (smartspace == null) return;
        if (smartspace.getTop() == placedCardTop) smartspace.offsetTopAndBottom(originalCardTop - placedCardTop);
        smartspace.setScaleX(1);
        smartspace.setScaleY(1);
        smartspace = null;
    }

    private void resetSmall() { resetSmall(true); }

    private void resetSmall(boolean clearHeader) { resetSmall(clearHeader, true); }

    private void resetSmall(boolean clearHeader, boolean clearDots) {
        restoreIcons();
        pulseOffset = 0;
        currentMedia = null;
        // Visibility can toggle twice while ConstraintLayout captures transition endpoints.
        // Leave the outgoing face transformed until the keyguard itself is released.
        if (clearHeader) {
            clock.restore();
            date.restore();
        }
        restoreCard();
        if (pageMotion != null) pageMotion.cancel();
        pageMotion = null;
        pageSpace = -1;
        if (pageDots != null) pageDots.setTransitionAlpha(1);
        pageDots = null;
        if (clearDots) dots.restore();
        aod.restore();
        clearRim();
        resetStack();
    }

    private void resetStack() {
        restoreShelf();
        releaseList();
    }

    private void restoreClip() {
        if (clippedStack != null && safeClip.equals(clippedStack.getClipBounds()))
            clippedStack.setClipBounds(priorClip);
        clippedStack = null;
        priorClip = null;
    }

    private void releaseList() {
        summarizing=false;
        digest.clear();
        restoreIcons();
        caption.clear();
        ambientCaption.clear();
        bridge.clear();
        guardPulse = pulsing = ambientPlayer = false;
        while (!covered.isEmpty()) reveal(covered.size() - 1);
        restoreClip();
        if (movedStack && stack != null && stack.getTranslationY() == appliedStackY)
            stack.setTranslationY(oldStackY);
        movedStack = false;
        if (placeholder == null) return;
        View slot = placeholder;
        placeholder = null;
        budget.height = 0;
        if (stack != null) XposedHelpers.removeAdditionalInstanceField(stack, KEY);
        if (slot.getTop() == appliedTop && slot.getBottom() == appliedBottom)
            slot.layout(slot.getLeft(), originalTop, slot.getRight(), originalBottom);
        if (stack != null && stack.isAttachedToWindow()) refresh();
    }

    private void reset() {
        endListFade(1);
        lastSmallRow = lastLargeRow = 0;
        for (Transform label : labels) label.restore();
        resetSmall();
        large.restore();
        largeDate.restore();
    }

    // Burn-in and transition controllers own translation and scale on every frame.
    // Keep our placement in a separate matrix so static content can stop redrawing.
    private static final class Transform {
        private final Matrix matrix = new Matrix();
        private View view;
        private float left, top, sx, sy;
        boolean visible() {
            return view != null && view.isShown() && view.getAlpha() > .001f;
        }
        void scale(View v, float w, float h) {
            place(v, v.getLeft() + v.getWidth() / 2f, v.getTop() + v.getHeight() * (1 - h) / 2,
                    v.getWidth() / 2f, w, h);
        }
        void place(View v, float center, float y, float middle, float w, float h) {
            float x = translation(center, v.getLeft(), 0, middle, w);
            y -= v.getTop();
            if (view == v && left == x && top == y && sx == w && sy == h && matrix.equals(v.getAnimationMatrix())) return;
            if (view != v) restore();
            view = v;
            matrix.setScale(sx = w, sy = h);
            matrix.postTranslate(left = x, top = y);
            v.setAnimationMatrix(matrix);
        }
        void restore() {
            if (view != null) view.setAnimationMatrix(null);
            view = null;
        }
    }
}
