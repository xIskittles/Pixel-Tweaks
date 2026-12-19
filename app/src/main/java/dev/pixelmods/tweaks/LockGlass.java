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
        if (!reading.compareAndSet(false,true)) return;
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
                    Object color = value(c,name+"glassoutlinecolor");
                    values[n++] = color instanceof Integer i ? i : 0xff0c5c50;
                }
                send(c, new Intent(STYLE).setPackage(UI).putExtra("glass",values));
            } catch (RuntimeException ignored) {
                // A missing or disabled provider leaves the stock surfaces intact.
            } finally { reading.set(false); }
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
                    registered = true;
                }
                long now = SystemClock.elapsedRealtime();
                if (lastRead == 0 || now - lastRead > 30000) {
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

    private static final class Surface extends LayerDrawable {
        final Drawable original;
        final int[] config;
        Surface(Drawable original, Drawable[] layers) {
            super(layers);
            this.original = original;
            config = style;
        }
    }

    private static void apply(View v, int index, float doze) {
        Drawable old = v.getBackground();
        if (style[index] < 0 || doze >= .99f) {
            if (old instanceof Surface s) v.setBackground(s.original);
            return;
        }
        if (!v.isAttachedToWindow() || v.getHeight() == 0) return;
        if (old instanceof Surface s && s.config == style) {
            int alpha = Math.round(255*(1-doze));
            if (s.getAlpha()!=alpha) s.setAlpha(alpha);
            return;
        }
        float dp = v.getResources().getDisplayMetrics().density;
        float radius = Math.min(v.getHeight()/2f, 27*dp);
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
            callMethod(blur,"setBlurRadius",Math.round(style[index+1]*dp));
            layers = new Drawable[]{blur,tint};
        } catch (RuntimeException | LinkageError unavailable) { /* Tint-only fallback. */ }
        Surface surface = new Surface(old instanceof Surface s ? s.original : old,layers);
        surface.setAlpha(Math.round(255*(1-doze)));
        v.setBackground(surface);
        android.util.Log.i("PixelGlass","Applied " + index + " layers=" + layers.length);
    }
}
