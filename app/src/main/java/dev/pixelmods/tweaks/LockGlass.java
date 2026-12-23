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
    private static int hubRadius;

    private static Context launcherContext;
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final Runnable publish=()->{if(launcherContext!=null) refresh(launcherContext);};

    private static volatile int cardColor, widgetColor;
    private static int[] colors=new int[2];
    // The launcher resolves each panel tint at draw time, including provider-specific colors.
    static void watchPaint(ClassLoader loader) {
        Class<?> renderer=findClassIfExists("rb",loader);
        if(renderer==null) return;
        XposedBridge.hookAllMethods(renderer,"a",new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam p){
                if(p.args.length!=10 || !(p.args[5] instanceof Integer tint)
                        || !(p.args[9] instanceof Integer flags)) return;
                if(flags==0xa0 && cardColor!=tint) cardColor=tint;
                else if(flags==0x20 && widgetColor!=tint) widgetColor=tint;
                else return;
                main.removeCallbacks(publish);
                main.postDelayed(publish,200);
            }
        });
    }

    private static int outline(Context c,String key) {
        String role=pref(c,key+"_material");
        if(role.matches("[a-z_]{2,64}")){
            String suffix=c.getResources().getConfiguration().isNightModeActive()?"_dark":"_light";
            int id=c.getResources().getIdentifier("system_"+role+suffix,"color","android");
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
                    values[n++] = ("frosted".equals(mode) || "liquid".equals(mode)) ? slider(c,name+"blurtint",55) : -1;
                    values[n++] = slider(c,name+"blurradius",10);
                    values[n++] = slider(c,name+"glassoutlinewidth",1);
                    values[n++] = slider(c,name+"glassoutlineopacity",15);
                    values[n++] = slider(c,name+"glassvibrancy",0);
                    values[n++] = outline(c,name+"glassoutlinecolor");
                }
                send(c, new Intent(STYLE).setPackage(UI).putExtra("glass",values).putExtra("tints",new int[]{cardColor,widgetColor}));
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
                    launcherContext=c;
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
                // RemoteViews resources belong to the widget provider. Only
                // SystemUI's own context can resolve its shade dimensions.
                int dim=c.getResources().getIdentifier("max_shade_window_blur_radius","dimen",UI);
                if(dim!=0) hubRadius=c.getResources().getDimensionPixelSize(dim);
                c.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent i) {
                        if (!HOME.equals(getSentFromPackage())) return;
                        int[] next = i.getIntArrayExtra("glass");
                        if (next == null || next.length != 12) return;
                        for (int j=0; j<12; j++) {
                            if (j%6 != 5 && (next[j] < (j%6 == 4 ? -100 : -1) || next[j] > 100)) return;
                        }
                        int[] tints=i.getIntArrayExtra("tints");
                        if(tints==null || tints.length!=2) return;
                        if (!java.util.Arrays.equals(style,next) || !java.util.Arrays.equals(colors,tints)) {
                            colors=tints;
                            style = next;
                            // Apply changes even if the host remains at the same size.
                            for(View v:new java.util.ArrayList<>(surfaces.keySet())){
                                if(v.isAttachedToWindow() && v.getBackground() instanceof Surface s)
                                    apply(v,s.index,1-s.alpha/255f);
                            }
                            invalidateSurfaces();
                            for(ViewGroup host:new java.util.ArrayList<>(widgets.keySet()))
                                if(host.isAttachedToWindow()) { widget(host,widgets.get(host)); host.requestLayout(); }
                            android.util.Log.i("PixelGlass","Style " + java.util.Arrays.toString(next)+" tints "+java.util.Arrays.toString(tints)+" hub "+hubRadius);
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

    // Use the actual wallpaper beneath the card. The hub already blurs its
    // entire window. A local region must never replace a stronger window blur.
    private static int wallpaperRadius;
    static void setWallpaperRadius(int radius) {
        if(wallpaperRadius==radius) return;
        wallpaperRadius=radius;
        invalidateSurfaces();
    }

    static void wallpaperChanged(){
        invalidateSurfaces();
        for(ViewGroup host:widgets.keySet()) if(host!=null) host.invalidate();
    }

    private static void invalidateSurfaces(){
        for(View v:surfaces.keySet()) {
            if(v.getBackground() instanceof Surface s) s.updateBlur(v);
            v.invalidate();
        }
    }

    static void setActive(boolean show,boolean hub) {
        if(active==show && hubActive==hub) return;
        active=show;
        hubActive=hub;
        invalidateSurfaces();
    }

    private static final class Surface extends Drawable {
        final Drawable original;
        final int[] config=style;
        final int index;
        final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final Paint border=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF rect=new RectF();
        Drawable blur;
        int localRadius, localVeil;
        final int requested;
        final float corner;
        final int tint;
        int alpha=255;

        Surface(View v,Drawable original,int index){
            this.original=original;
            this.index=index;
            float dp=v.getResources().getDisplayMetrics().density;
            corner=(index==0?28:24)*dp;
            int color=colors[index/6];
            if(color==0) {
                boolean dark=(v.getResources().getConfiguration().uiMode & 48)==32;
                color=v.getContext().getColor(dark?android.R.color.system_accent2_800:android.R.color.system_accent2_100);
            }
            float[] hsv=new float[3];
            Color.colorToHSV(color,hsv);
            hsv[1]=Math.min(1,hsv[1]*(1+config[index+4]/100f));
            tint=Color.HSVToColor(config[index]*255/100,hsv);
            requested=Math.round(dp*config[index+1]);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(config[index+2]*dp);
            border.setColor(config[index+5]);
        }

        void release(){
            if(blur==null) return;
            try { callMethod(blur,"setBlurRadius",0); }
            catch(RuntimeException | LinkageError ignored) {}
            localRadius=0;
        }

        void updateBlur(View v) {
            int radius=(index==0 ? active : hubActive) && alpha==255 && v.isAttachedToWindow()
                    && v.isShown() && v.getAlpha()>.01f && v.getWindowVisibility()==View.VISIBLE
                    && requested>Math.max(wallpaperRadius,index==6 ? hubRadius : 0) ? requested:0;
            int veil=wallpaperRadius>0 && index==0 ? WallpaperSoftener.lockVeil() : 0;
            if(localRadius==radius && localVeil==veil) return;
            try {
                if(blur==null) {
                    if(radius==0) return;
                    blur=(Drawable)callMethod(callMethod(v,"getViewRootImpl"),"createBackgroundBlurDrawable");
                    callMethod(blur,"setCornerRadius",corner);
                }
                if(localVeil!=veil){
                    localVeil=veil;
                    try { callMethod(blur,"setColor",veil); }
                    catch(RuntimeException | LinkageError ignored) {}
                }
                callMethod(blur,"setBlurRadius",radius);
                localRadius=radius;
                invalidateSelf();
            } catch(RuntimeException | LinkageError ignored) { release(); }
        }

        @Override public void draw(Canvas canvas) {
            if(!(index==0?active:hubActive) || alpha==0) return;
            if(localRadius>0 && blur!=null) {
                blur.setBounds(getBounds());
                blur.draw(canvas);
            }
            fill.setColor(tint);
            fill.setAlpha(Color.alpha(tint)*alpha/255);
            rect.set(getBounds());
            float r=Math.min(corner,rect.height()/2);
            canvas.drawRoundRect(rect,r,r,fill);
            float inset=border.getStrokeWidth()/2;
            if(inset>0){
                rect.inset(inset,inset);
                border.setAlpha(Math.round(config[index+3]*alpha/100f));
                canvas.drawRoundRect(rect,Math.max(0,r-inset),Math.max(0,r-inset),border);
            }
        }
        public void setAlpha(int a){if(alpha!=a){alpha=a;invalidateSelf();}}
        public int getAlpha(){return alpha;}
        @Override public boolean setVisible(boolean visible,boolean restart) {
            if(!visible) release();
            return super.setVisible(visible,restart);
        }
        public void setColorFilter(ColorFilter f){}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    private static final View.OnAttachStateChangeListener lifecycle=new View.OnAttachStateChangeListener(){
        public void onViewAttachedToWindow(View v) {}
        public void onViewDetachedFromWindow(View v) {
            if(v.getBackground() instanceof Surface s) {
                s.release();
                s.blur=null;
                s.localVeil=0;
            }
        }
    };

    private static void apply(View v,int index,float doze) {
        Drawable old=v.getBackground();
        if(style[index]<0 || doze>=.99f) {
            if(old instanceof Surface s) { s.release(); v.setBackground(s.original); }
            return;
        }
        if(!v.isAttachedToWindow() || v.getHeight()==0) return;
        if(!(old instanceof Surface current) || current.config!=style) {
            if(old instanceof Surface previous) previous.release();
            old=new Surface(v,old instanceof Surface s?s.original:old,index);
            if(surfaces.put(v,true)==null) v.addOnAttachStateChangeListener(lifecycle);
            v.setBackground(old);
        }
        old.setAlpha(Math.round(255*(1-doze)));
        ((Surface)old).updateBlur(v);
    }
}
