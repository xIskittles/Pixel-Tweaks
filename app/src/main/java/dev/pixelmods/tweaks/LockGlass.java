package dev.pixelmods.tweaks;

import android.app.BroadcastOptions;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;
import de.robv.android.xposed.*;
import static de.robv.android.xposed.XposedHelpers.*;

/** PL Enhanced exposes its preferences to Launcher. Relay only the two frosted surface styles. */
final class LockGlass {
    private static final String HOME = "com.google.android.apps.nexuslauncher";
    private static final String UI = "com.android.systemui";
    private static final String STYLE = "dev.pixelmods.tweaks.GLASS";
    private static final String REQUEST = STYLE + ".REQUEST";
    private static final Uri PREFS = Uri.parse("content://com.drdisagree.pixellauncherenhanced.prefs");
    private static final AtomicBoolean reading = new AtomicBoolean();
    private static boolean registered;
    private static int[] style = new int[12];
    static { style[0] = style[6] = -1; }
    private static long lastRead;
    private static final java.util.WeakHashMap<ViewGroup,String> widgets=new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View,Boolean> surfaces=new java.util.WeakHashMap<>();
    private static final AtomicBoolean pending=new AtomicBoolean();
    private static boolean active,hubActive;

    private static int outline(Context c,String key) {
        String token=pref(c,key+"_material");
        if(token.matches("[a-z_]{1,60}")) {
            boolean dark=(c.getResources().getConfiguration().uiMode & 48)==32;
            int id=c.getResources().getIdentifier("system_"+token+(dark?"_dark":"_light"),"color","android");
            if(id!=0) return c.getColor(id);
        }
        Object raw=value(c,key);
        return raw instanceof Integer i ? i : c.getColor(android.R.color.system_accent1_100);
    }

    private static void observe(Context c) {
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable update=()->refresh(c);
        android.database.ContentObserver observer=new android.database.ContentObserver(handler) {
            @Override public void onChange(boolean self, Uri uri) {
                String key=uri==null?null:uri.getLastPathSegment();
                if(key!=null && key.startsWith("xposed_") && !key.startsWith("xposed_smartspace")
                        && !key.startsWith("xposed_widget")) return;
                handler.removeCallbacks(update);
                handler.postDelayed(update,180);
            }
        };
        try { c.getContentResolver().registerContentObserver(PREFS,true,observer); }
        catch(RuntimeException ignored) { /* onResume still refreshes settings */ }
        IntentFilter filter=new IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED);
        filter.addAction(Intent.ACTION_WALLPAPER_CHANGED);
        c.registerReceiver(new BroadcastReceiver(){
            public void onReceive(Context ctx,Intent i){observer.onChange(false,null);}
        },filter,Context.RECEIVER_NOT_EXPORTED);
    }

    private static Object value(Context c, String key) {
        Bundle result = c.getContentResolver().call(PREFS, "read", "xposed_" + key, null);
        Bundle data = result == null ? null : result.getBundle("values");
        return data == null ? null : data.get("xposed_" + key);
    }

    private static String pref(Context c, String key) {
        return String.valueOf(value(c,key));
    }

    private static int slider(Context c, String key, int fallback) {
        try {
            return Math.max(key.endsWith("vibrancy") ? -100 : 0, Math.min(100, new JSONObject(pref(c,key)).getJSONArray("").getInt(0)));
        } catch (Exception e) { return fallback; }
    }

    private static void send(Context c, Intent i) {
        c.sendBroadcast(i, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    private static void refresh(Context c) {
        pending.set(true);
        if (!reading.compareAndSet(false,true)) return;
        pending.set(false);
        new Thread(() -> {
            try {
                int[] values = new int[12];
                int n = 0;
                for (String name : new String[]{"smartspace","widget"}) {
                    String mode = pref(c, name + "background");
                    values[n++] = "frosted".equals(mode) ? slider(c,name+"blurtint",55) : -1;
                    values[n++] = slider(c,name+"blurradius",10);
                    values[n++] = slider(c,name+"glassoutlinewidth",1);
                    values[n++] = slider(c,name+"glassoutlineopacity",15);
                    values[n++] = slider(c,name+"glassvibrancy",0);
                    values[n++] = outline(c,name+"glassoutlinecolor");
                }
                send(c, new Intent(STYLE).setPackage(UI).putExtra("glass",values));
            } catch (RuntimeException ignored) {
                // A missing or disabled provider leaves the stock surfaces intact.
            } finally { reading.set(false); if(pending.getAndSet(false)) refresh(c); }
        }, "PixelGlass").start();
    }

    static void launcher(ClassLoader cl) {
        Class<?> launcher = findClassIfExists("com.android.launcher3.Launcher", cl);
        if (launcher == null) return;
        XC_MethodHook hook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Context c = ((Context)p.thisObject).getApplicationContext();
                if (!registered) {
                    c.registerReceiver(new BroadcastReceiver() {
                        @Override public void onReceive(Context ctx, Intent i) {
                            if (UI.equals(getSentFromPackage())) refresh(c);
                        }
                    }, new IntentFilter(REQUEST), Context.RECEIVER_EXPORTED);
                    observe(c);
                    registered = true;
                }
                long now = SystemClock.elapsedRealtime();
                if (lastRead == 0 || now - lastRead > 3000) {
                    lastRead = now;
                    refresh(c);
                }
            }
        };
        XposedBridge.hookAllMethods(launcher, "onCreate", hook);
        XposedBridge.hookAllMethods(launcher, "onResume", hook);
    }

    static void systemUI(ClassLoader cl) {
        Class<?> root = findClassIfExists("com.android.systemui.keyguard.ui.view.KeyguardRootView", cl);
        if (root == null) return;
        XposedBridge.hookAllConstructors(root, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (registered) return;
                Context c = ((View)p.thisObject).getContext().getApplicationContext();
                if (c == null) return;
                c.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent i) {
                        if (!HOME.equals(getSentFromPackage())) return;
                        int[] next = i.getIntArrayExtra("glass");
                        if (next == null || next.length != 12) return;
                        for (int j=0; j<12; j++) {
                            if (j%6 != 5 && (next[j] < (j%6 == 4 ? -100 : -1) || next[j] > 100)) return;
                        }
                        if (!java.util.Arrays.equals(style,next)) {
                            style = next;
                            for(View v:surfaces.keySet()) v.invalidate();
                            for(ViewGroup host:new java.util.ArrayList<>(widgets.keySet()))
                                if(host.isAttachedToWindow()) host.requestLayout();
                            android.util.Log.i("PixelGlass","Style " + java.util.Arrays.toString(next));
                        }
                    }
                },new IntentFilter(STYLE),Context.RECEIVER_EXPORTED);
                registered = true;
                WallpaperSoftener.start(c);
                send(c, new Intent(REQUEST).setPackage(HOME));
            }
        });
    }

    static void smartspace(ViewGroup card, float doze) {
        if (card.getChildCount() == 0 || !(card.getChildAt(0) instanceof ViewGroup pager)
                || !(pager.getChildAt(0) instanceof ViewGroup pages)) return;
        for (int i=0; i<pages.getChildCount(); i++) {
            if (!(pages.getChildAt(i) instanceof ViewGroup page) || page.getChildCount() < 2) continue;
            View bg = page.getChildAt(0);
            if (bg.getClass() == View.class && bg.getWidth() == page.getWidth())
                apply(bg,0,doze);
        }
    }

    static void widget(ViewGroup host, String pkg) {
        widgets.put(host,pkg);
        if (host.getChildCount() != 1) return;
        View bg = host.findViewById(android.R.id.background);
        if (bg == null && "com.appslab.materialyou.widgetspro".equals(pkg)) bg = host.getChildAt(0);
        if (bg == null || bg.getWidth() != host.getWidth()) return;
        if ("com.google.android.apps.weather".equals(pkg)) {
            if (bg instanceof ViewGroup group) {
                for (int i=0; i<group.getChildCount(); i++) {
                    View layer = group.getChildAt(i);
                    if (layer.getWidth() != host.getWidth() || layer.getHeight() != host.getHeight()) continue;
                    Drawable original = layer.getBackground();
                    if (style[6] >= 0 && original instanceof ColorDrawable && !(original instanceof Clear))
                        layer.setBackground(new Clear(original));
                    else if (style[6] < 0 && original instanceof Clear c) layer.setBackground(c.original);
                }
            }
        }
        apply(bg,6,0);
    }

    private static final class Clear extends ColorDrawable {
        final Drawable original;
        Clear(Drawable original) { super(Color.TRANSPARENT); this.original = original; }
    }

    // BackgroundBlurDrawable registers a compositor region independently of the view.
    // Stop it before the shade or launcher becomes visible, even if the view never draws again.
    static void setActive(boolean show,boolean hub) {
        if(active==show && hubActive==hub) return;
        hubActive=hub;
        active=show;
        for(View v:surfaces.keySet()) {
            if(v.getBackground() instanceof Surface s) { s.sync(v); v.invalidate(); }
        }
    }

    private static final View.OnAttachStateChangeListener lifecycle=new View.OnAttachStateChangeListener(){
        public void onViewAttachedToWindow(View v) {
            if(v.getBackground() instanceof Surface s) s.sync(v);
        }
        public void onViewDetachedFromWindow(View v) {
            if(v.getBackground() instanceof Surface s) s.radius(0);
        }
    };

    private static final class Surface extends LayerDrawable {
        final Drawable original;
        final int[] config;
        final int target;
        final boolean widget;
        int current=-1;
        Surface(Drawable original, Drawable[] layers,int target,boolean widget) {
            super(layers);
            this.target=target;
            this.widget=widget;
            this.original = original;
            config = style;
        }
        void radius(int next) {
            if(current==next || getNumberOfLayers()<2) return;
            try {
                callMethod(getDrawable(0),"setBlurRadius",next);
                current=next;
            } catch(RuntimeException | LinkageError ignored) {}
        }
        void sync(View v) {
            radius((widget?hubActive:active) && v.isAttachedToWindow() && v.isShown() && v.getWindowVisibility()==View.VISIBLE
                    && v.getAlpha()>.01f && getAlpha()>0 ? target:0);
        }
        @Override public void draw(Canvas canvas) {
            if(widget?hubActive:active) super.draw(canvas);
        }
        @Override public boolean setVisible(boolean visible,boolean restart) {
            boolean changed=super.setVisible(visible,restart);
            if(!visible) radius(0);
            else if(getCallback() instanceof View v) sync(v);
            return changed;
        }
    }

    private static void apply(View v, int index, float doze) {
        Drawable old = v.getBackground();
        if (style[index] < 0 || doze >= .99f) {
            if (old instanceof Surface s) { s.radius(0); v.setBackground(s.original); }
            return;
        }
        if (!v.isAttachedToWindow() || v.getHeight() == 0) return;
        if (old instanceof Surface s && s.config == style) {
            int alpha = Math.round(255*(1-doze));
            if (s.getAlpha()!=alpha) s.setAlpha(alpha);
            s.sync(v);
            return;
        }
        float dp = v.getResources().getDisplayMetrics().density;
        float radius = Math.min(v.getHeight()/2f, 24*dp);
        GradientDrawable tint = new GradientDrawable();
        tint.setCornerRadius(radius);
        boolean dark = (v.getResources().getConfiguration().uiMode & 48) == 32;
        int color = v.getContext().getColor(dark ? android.R.color.system_accent2_800 :
                android.R.color.system_accent2_100);
        float[] hsv = new float[3];
        Color.colorToHSV(color,hsv);
        hsv[1] = Math.min(1f, hsv[1]*(1+style[index+4]/100f));
        color = Color.HSVToColor(hsv);
        tint.setColor(Color.argb(Math.round(style[index]*2.55f),Color.red(color),Color.green(color),Color.blue(color)));
        tint.setStroke(Math.round(style[index+2]*dp),
                (Math.round(style[index+3]*2.55f)<<24) | (style[index+5]&0xffffff));
        Drawable[] layers = {tint};
        try {
            Drawable blur = (Drawable)callMethod(callMethod(v,"getViewRootImpl"),"createBackgroundBlurDrawable");
            callMethod(blur,"setCornerRadius",radius);
            callMethod(blur,"setBlurRadius",0);
            layers = new Drawable[]{blur,tint};
        } catch (RuntimeException | LinkageError unavailable) { /* Tint-only fallback. */ }
        if(old instanceof Surface previous) previous.radius(0);
        if(surfaces.put(v,true)==null) v.addOnAttachStateChangeListener(lifecycle);
        Surface surface = new Surface(old instanceof Surface s ? s.original : old,layers,
                Math.round(style[index+1]*dp),index==6);
        surface.setAlpha(Math.round(255*(1-doze)));
        v.setBackground(surface);
        surface.sync(v);
        android.util.Log.i("PixelGlass","Applied " + index + " layers=" + layers.length);
    }
}
