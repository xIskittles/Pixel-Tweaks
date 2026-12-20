package dev.pixelmods.tweaks;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Space;
import android.widget.TextView;
import android.graphics.drawable.Drawable;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class LauncherDock {
    // Center the visible dots inside the Smartspace card, including when
    // a change in page count causes the indicator to be measured again.
    private static final View.OnLayoutChangeListener CENTER_DOTS = (v, l, t, r, b, ol, ot, or, ob) -> {
        if (!(v.getParent() instanceof View card) || card.getWidth() == 0 || r <= l) return;
        float middle = (r - l + v.getPaddingLeft() - v.getPaddingRight()) / 2f;
        v.setTranslationX(card.getWidth() / 2f - l - middle);
        float inset = 9 * v.getResources().getDisplayMetrics().density;
        v.setTranslationY(Math.min(0, card.getHeight() - b - inset));
    };

    // The launcher scales the entire Smartspace pager to fit one cell.
    // Only the inset background supplied by PL Enhanced should fill that cell.
    private static void fitPages(ViewGroup card) {
        if (card.getChildCount() == 0 || !(card.getChildAt(0) instanceof ViewGroup pager)
                || pager.getChildCount() == 0 || !(pager.getChildAt(0) instanceof ViewGroup pages)) return;
        for (int i = 0; i < pages.getChildCount(); i++) {
            if (!(pages.getChildAt(i) instanceof ViewGroup page) || page.getChildCount() < 2) continue;
            View bg = page.getChildAt(0);
            if (bg.getClass() != View.class || bg.getWidth() != page.getWidth() || bg.getHeight() == 0) continue;
            int h = page.getHeight();
            if (h > 0 && (bg.getTop() != 0 || bg.getBottom() != h))
                bg.layout(0, 0, page.getWidth(), h);
        }
    }

    private static final String DRAWER="pixelmods.dock.drawer";
    // PL draws the frosted background in a sibling of Hotseat. Give that layer
    // the same soft edge as the icons, leaving its opacity under PL's control.
    private static void followDrawer(ViewGroup dock) {
        if(getAdditionalInstanceField(dock,DRAWER)!=null) return;
        int id=dock.getResources().getIdentifier("apps_view","id",dock.getContext().getPackageName());
        View drawer=dock.getRootView().findViewById(id);
        if(drawer==null) return;
        setAdditionalInstanceField(dock,DRAWER,true);
        android.os.PowerManager power=dock.getContext().getSystemService(android.os.PowerManager.class);
        android.view.WindowManager windows=dock.getContext().getSystemService(android.view.WindowManager.class);
        android.view.ViewTreeObserver.OnPreDrawListener listener=new android.view.ViewTreeObserver.OnPreDrawListener(){
            View layer;
            int last;
            final android.graphics.RenderEffect[] effects=new android.graphics.RenderEffect[13];
            public boolean onPreDraw(){
                if(layer!=null && layer.getParent()!=dock.getParent()){
                    if(last!=0) layer.setRenderEffect(null);
                    layer=null;
                    last=0;
                }
                float progress=drawer.getVisibility()!=View.VISIBLE || drawer.getHeight()==0 ? 0 :
                        Math.max(0,Math.min(1,(1-drawer.getTranslationY()/drawer.getHeight())*5f));
                int step=0;
                if(progress>0 && power!=null && !power.isPowerSaveMode()
                        && windows!=null && windows.isCrossWindowBlurEnabled())
                    step=Math.round(12*progress);
                if(last==step) return true;
                if(layer==null && dock.getParent() instanceof ViewGroup parent && dock.getBackground()!=null){
                    for(int i=0;i<parent.getChildCount();i++){
                        View v=parent.getChildAt(i);
                        if(v.getClass().getName().equals("ic") &&
                                v.getClass().getClassLoader()==dock.getBackground().getClass().getClassLoader()){
                            layer=v;
                            break;
                        }
                    }
                }
                if(layer!=null){
                    if(step>0 && effects[step]==null){
                        float radius=step*dock.getResources().getDisplayMetrics().density;
                        effects[step]=android.graphics.RenderEffect.createBlurEffect(radius,radius,
                                android.graphics.Shader.TileMode.DECAL);
                    }
                    layer.setRenderEffect(effects[step]);
                    last=step;
                }
                return true;
            }
        };
        dock.getViewTreeObserver().addOnPreDrawListener(listener);
        dock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){
                if(v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(listener);
                removeAdditionalInstanceField(v,DRAWER);
                v.removeOnAttachStateChangeListener(this);
            }
        });
    }

    static void install(ClassLoader cl) {
        Class<?> smart = findClassIfExists("com.google.android.systemui.smartspace.BcSmartspaceView", cl);
        if (smart != null) XposedBridge.hookAllMethods(smart, "onAttachedToWindow", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                ViewGroup card = (ViewGroup)param.thisObject;
                if (!(card.getParent() instanceof View parent)
                        || !parent.getClass().getName().endsWith(".qsb.SmartspaceViewContainer")) return;
                android.view.ViewTreeObserver.OnPreDrawListener listener = () -> {
                    if (card.isShown()) fitPages(card);
                    return true;
                };
                card.getViewTreeObserver().addOnPreDrawListener(listener);
                card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    public void onViewAttachedToWindow(View v) {}
                    public void onViewDetachedFromWindow(View v) {
                        if (v.getViewTreeObserver().isAlive())
                            v.getViewTreeObserver().removeOnPreDrawListener(listener);
                        v.removeOnAttachStateChangeListener(this);
                    }
                });
            }
        });
        Class<?> dots = findClassIfExists("com.google.android.systemui.smartspace.PagerDots", cl);
        if (dots != null) XposedBridge.hookAllConstructors(dots, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                ((View)param.thisObject).addOnLayoutChangeListener(CENTER_DOTS);
            }
        });
        Class<?> pages = findClassIfExists("com.android.launcher3.pageindicators.PageIndicatorDots", cl);
        if (pages != null) XposedBridge.hookAllConstructors(pages, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                ((View)param.thisObject).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    if (v.getParent() instanceof View parent
                            && parent.getClass().getName().endsWith(".PageIndicatorDotsWithArrows"))
                        v.setTranslationY(-1.5f * v.getResources().getDisplayMetrics().density);
                });
            }
        });
        Class<?> hotseat = findClass("com.android.launcher3.Hotseat", cl);
        XposedBridge.hookAllMethods(hotseat, "onLayout", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                ViewGroup dock = (ViewGroup)param.thisObject;
                followDrawer(dock);
                View bar = (View)getObjectField(dock, "mQsb");
                if (bar == null || bar.getWidth() == 0 || bar.getParent() != dock) return;
                Space anchor = (Space)getAdditionalInstanceField(dock, "ptAnchor");
                if (bar.getVisibility() == View.GONE || dock.getWidth() < dock.getHeight()) {
                    if (anchor != null) anchor.setVisibility(View.GONE);
                    bar.setScaleX(1);
                    return;
                }
                // A zero-width, non-interactive layout marker keeps the dock extent
                // stable while Launcher hands the widget to the floating animation.
                if (anchor == null) {
                    anchor = new Space(dock.getContext());
                    anchor.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    setAdditionalInstanceField(dock, "ptAnchor", anchor);
                    dock.addView(anchor, 0, 0);
                }
                anchor.setVisibility(View.VISIBLE);
                anchor.layout(0, bar.getTop(), 0, bar.getBottom());
                for (int i = 0; i < dock.getChildCount(); i++) {
                    if (!(dock.getChildAt(i) instanceof ViewGroup row) ||
                            !row.getClass().getName().endsWith("ShortcutAndWidgetContainer")) continue;
                    float radius = 0;
                    for (int j = 0; j < row.getChildCount(); j++) {
                        View v = row.getChildAt(j);
                        if (!(v instanceof TextView icon)) continue;
                        Drawable d = icon.getCompoundDrawables()[1];
                        if (d == null) continue;
                        float x = row.getLeft() + v.getLeft() + v.getWidth() / 2f;
                        // Launcher bitmap icons include a transparent shadow inset.
                        radius = Math.max(radius, Math.abs(x - dock.getWidth()/2f)
                                + d.getBounds().width() * .46f);
                    }
                    float scale = 2 * radius / bar.getWidth();
                    if (scale >= .9f && scale <= 1.2f) bar.setScaleX(scale);
                }
            }
        });
    }
}
