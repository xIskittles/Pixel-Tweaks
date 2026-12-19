package dev.pixelmods.tweaks;

import android.app.BroadcastOptions;
import android.app.WallpaperManager;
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

    private static Context launcherContext;
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final Runnable publish=()->{if(launcherContext!=null) refresh(launcherContext);};

    private static Class<?> sampler;
    private static volatile RectF crop;
    private static boolean shared;
    private static final Runnable sampleCrop=()->{
        try {
            int[] size=(int[])getStaticObjectField(sampler,"o0");
            RectF rect=(RectF)getStaticObjectField(sampler,"q0");
            if(size==null || size.length<4 || size[2]<=0 || size[3]<=size[2] || rect==null || rect.isEmpty()) return;
            // The wallpaper picker also renders a small launcher preview using this class.
            // Ignore its aspect ratio and zoom so it cannot replace the workspace crop.
            if(launcherContext==null) return;
            android.util.DisplayMetrics screen=launcherContext.getResources().getDisplayMetrics();
            if(Math.abs((float)size[2]/size[3]-(float)screen.widthPixels/screen.heightPixels)>.025f) return;
            RectF next=new RectF(rect.left/size[2],rect.top/size[3],rect.right/size[2],rect.bottom/size[3]);
            if(!next.equals(crop)){
                crop=next;
                main.removeCallbacks(publish);
                main.postDelayed(publish,160);
            }
        } catch(RuntimeException | LinkageError ignored) {}
    };
    static void scheduleCrop(){
        if(sampler==null) return;
        main.removeCallbacks(sampleCrop);
        main.postDelayed(sampleCrop,80);
    }
    private static volatile int cardColor, widgetColor;
    private static int[] colors=new int[2];
    // The launcher resolves each panel tint at draw time, including provider-specific colors.
    static void watchPaint(ClassLoader loader) {
        sampler=findClassIfExists("n51",loader);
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
                send(c, new Intent(STYLE).setPackage(UI).putExtra("crop",crop).putExtra("glass",values).putExtra("tints",new int[]{cardColor,widgetColor}));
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
                c.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent i) {
                        if (!HOME.equals(getSentFromPackage())) return;
                        int[] next = i.getIntArrayExtra("glass");
                        if (next == null || next.length != 12) return;
                        for (int j=0; j<12; j++) {
                            if (j%6 != 5 && (next[j] < (j%6 == 4 ? -100 : -1) || next[j] > 100)) return;
                        }
                        RectF nextCrop=i.getParcelableExtra("crop",RectF.class);
                        if(nextCrop!=null && nextCrop.width()>=.99f && nextCrop.width()<5
                                && nextCrop.height()>=.99f && nextCrop.height()<5 && !nextCrop.equals(crop)){
                            crop=nextCrop;
                            invalidateSurfaces();
                            android.util.Log.i("PixelGlass","Wallpaper bounds "+crop);
                        }
                        int[] tints=i.getIntArrayExtra("tints");
                        if(tints==null || tints.length!=2) return;
                        if (!java.util.Arrays.equals(style,next) || !java.util.Arrays.equals(colors,tints)) {
                            colors=tints;
                            style = next;
                            reload(c);
                            for(ViewGroup host:new java.util.ArrayList<>(widgets.keySet()))
                                if(host.isAttachedToWindow()) host.requestLayout();
                            android.util.Log.i("PixelGlass","Style " + java.util.Arrays.toString(next));
                        }
                    }
                },new IntentFilter(STYLE),Context.RECEIVER_EXPORTED);
                registered = true;
                WallpaperSoftener.start(c);
                c.registerReceiver(new BroadcastReceiver(){
                    public void onReceive(Context ctx,Intent i){reload(c);}
                },new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),Context.RECEIVER_NOT_EXPORTED);
                c.getContentResolver().registerContentObserver(android.provider.Settings.Secure.getUriFor(HomeBlur.LOCK),
                        false,new android.database.ContentObserver(main){
                            public void onChange(boolean self){reload(c);}
                        });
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

    // A window blur region punches through the existing keyguard blur. Use only a
    // clipped wallpaper sample, local to SystemUI, never the underlying app window.
    private static Bitmap[] textures=new Bitmap[2];
    private static int generation;
    private static void reload(Context c) {
        int token=++generation;
        int[] config=style;
        textures=new Bitmap[2];
        invalidateSurfaces();
        new Thread(()->{
            Bitmap[] result=new Bitmap[2];
            boolean common;
            try {
                WallpaperManager wm=WallpaperManager.getInstance(c);
                int which=wm.getWallpaperId(WallpaperManager.FLAG_LOCK)>0
                        ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
                common=which==WallpaperManager.FLAG_SYSTEM;
                if(common && wm.getWallpaperInfo()!=null) return;
                int level=android.provider.Settings.Secure.getInt(c.getContentResolver(),HomeBlur.LOCK,HomeBlur.LIGHT);
                int previous=-1;
                for(int i=0;i<2;i++) {
                    if(config[6*i]<0) continue;
                    int strength=Math.min(100,Math.max(level,config[6*i+1]));
                    if(strength<=0) continue;
                    result[i]=strength==previous ? result[0] : WallpaperSoftener.render(wm,strength,which);
                    previous=strength;
                }
            } catch(Exception ignored) { return; }
            main.post(()->{
                if(token!=generation) return;
                shared=common;
                textures=result;
                invalidateSurfaces();
            });
        },"LockWallpaper").start();
    }

    private static void invalidateSurfaces(){
        for(View v:surfaces.keySet()) v.invalidate();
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
        final Matrix transform=new Matrix();
        final RectF rect=new RectF();
        final int[] pos=new int[2];
        final float corner;
        final int tint;
        final ColorMatrixColorFilter filter;
        Bitmap image;
        BitmapShader shader;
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
            tint=(config[index]*255/100<<24)|(color&0xffffff);
            float k=Color.alpha(tint)/255f, f=1-k;
            ColorMatrix matrix=new ColorMatrix();
            matrix.setSaturation(1+config[index+4]/100f);
            matrix.postConcat(new ColorMatrix(new float[]{
                f,0,0,0,k*Color.red(tint), 0,f,0,0,k*Color.green(tint),
                0,0,f,0,k*Color.blue(tint), 0,0,0,1,0}));
            filter=new ColorMatrixColorFilter(matrix);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(config[index+2]*dp);
            border.setColor(config[index+5]);
        }

        @Override public void draw(Canvas canvas) {
            if(!(index==0?active:hubActive) || alpha==0 || !(getCallback() instanceof View v)) return;
            Bitmap next=textures[index/6];
            if(next!=image){
                image=next;
                shader=image==null?null:new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                fill.setShader(shader);
                fill.setColorFilter(shader==null?null:filter);
            }
            if(shader!=null){
                View root=v.getRootView();
                v.getLocationInWindow(pos);
                float scale=Math.max((float)root.getWidth()/image.getWidth(),(float)root.getHeight()/image.getHeight());
                transform.setScale(scale,scale);
                transform.postTranslate((root.getWidth()-image.getWidth()*scale)/2-pos[0],
                        (root.getHeight()-image.getHeight()*scale)/2-pos[1]);
                RectF bounds=crop;
                if(shared && bounds!=null && root.getHeight()>root.getWidth()){
                    transform.setScale(root.getWidth()*bounds.width()/image.getWidth(),
                            root.getHeight()*bounds.height()/image.getHeight());
                    transform.postTranslate(root.getWidth()*bounds.left-pos[0],root.getHeight()*bounds.top-pos[1]);
                }
                shader.setLocalMatrix(transform);
                fill.setAlpha(alpha);
            } else {
                fill.setColor(tint);
                fill.setAlpha(Color.alpha(tint)*alpha/255);
            }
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
        public void setColorFilter(ColorFilter f){}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }

    private static void apply(View v,int index,float doze) {
        Drawable old=v.getBackground();
        if(style[index]<0 || doze>=.99f) {
            if(old instanceof Surface s) v.setBackground(s.original);
            return;
        }
        if(!v.isAttachedToWindow() || v.getHeight()==0) return;
        if(!(old instanceof Surface current) || current.config!=style) {
            old=new Surface(v,old instanceof Surface s?s.original:old,index);
            surfaces.put(v,true);
            v.setBackground(old);
        }
        old.setAlpha(Math.round(255*(1-doze)));
    }
}
