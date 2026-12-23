package dev.pixelmods.tweaks;

import android.app.Activity;
import android.graphics.*;
import android.content.*;
import android.app.WallpaperManager;
import android.graphics.drawable.BitmapDrawable;
import static dev.pixelmods.tweaks.WallpaperSoftener.*;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import de.robv.android.xposed.*;

final class HomeBlur {

    private static final int BUTTON = 0x5054424c;

    private static int strength(Activity a) {
        return Math.max(0, Math.min(100, Settings.Secure.getInt(a.getContentResolver(), KEY, 0)));
    }

    private static boolean softened;
    private static final java.util.WeakHashMap<Drawable,Integer> suppressed=new java.util.WeakHashMap<>();
    private static void suspendBlur(Drawable layer) {
        try {
            int radius=XposedHelpers.getIntField(layer,"mBlurRadius");
            if(radius>0) {
                suppressed.put(layer,radius);
                XposedHelpers.callMethod(layer,"setBlurRadius",0);
            }
        } catch(RuntimeException | LinkageError ignored) {}
    }
    private static void restoreBlur() {
        suppressed.forEach((layer,radius)->{
            try { XposedHelpers.callMethod(layer,"setBlurRadius",radius); }
            catch(RuntimeException | LinkageError ignored) {}
        });
        suppressed.clear();
    }
    // Feed the installed PL Enhanced glass renderer the same image as the launcher.
    private static volatile Bitmap filtered;
    private static boolean bound;
    private static java.lang.ref.WeakReference<View> wallpaperRoot=new java.lang.ref.WeakReference<>(null);
    private static final android.util.LruCache<Long,Bitmap> panels=new android.util.LruCache<>(12);
    private static final java.util.Set<Long> pending=new java.util.HashSet<>();
    private static final java.util.concurrent.Executor worker=java.util.concurrent.Executors.newSingleThreadExecutor();

    // PL supplies a radius in screen pixels. Apply it to the already softened
    // wallpaper, with independent X/Y sampling for the decor's fill transform.
    private static Bitmap panel(Bitmap base,float radius,int width,int height) {
        View root=wallpaperRoot.get();
        if(root==null || width<=0 || height<=0 || radius<=0 ||
                android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()) return base;
        int px=Math.min(180,Math.round(radius));
        long key=((long)width<<32)|((long)height<<12)|px;
        Bitmap cached=panels.get(key);
        if(cached!=null) return cached;
        if(pending.size()<12 && pending.add(key)){
            worker.execute(()->{
                Bitmap result=null;
                try {
                    if(filtered==base){
                        int w=base.getWidth(),h=base.getHeight();
                        int[] pixels=new int[w*h],temp=new int[w*h];
                        base.getPixels(pixels,0,w,0,0,w,h);
                        WallpaperSoftener.pass(pixels,temp,w,h,kernel((float)px*w/width));
                        WallpaperSoftener.pass(temp,pixels,h,w,kernel((float)px*h/height));
                        result=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
                    }
                } catch(RuntimeException ignored) {}
                Bitmap ready=result;
                root.post(()->{
                    pending.remove(key);
                    if(ready!=null && filtered==base && root==wallpaperRoot.get()){
                        panels.put(key,ready);
                        redrawGlass(root);
                    }
                });
            });
        }
        return base;
    }

    private static float[] kernel(float sigma){
        sigma=Math.min(32,Math.max(.1f,sigma));
        int r=(int)Math.ceil(3*sigma);
        float[] weights=new float[2*r+1];
        float total=0;
        for(int i=-r;i<=r;i++) total+=weights[i+r]=(float)Math.exp(-i*i/(2*sigma*sigma));
        for(int i=0;i<weights.length;i++) weights[i]/=total;
        return weights;
    }
    private static void bindGlass(Drawable background) {
        if(bound || background==null || !background.getClass().getName().equals("sb")) return;
        try {
            Class<?> type=XposedHelpers.findClassIfExists("n51",background.getClass().getClassLoader());
            if(type==null) return;
            XposedBridge.hookAllMethods(type,"l",new XC_MethodHook(){
                protected void beforeHookedMethod(MethodHookParam p){
                    if(p.args.length==0 || !(p.args[0] instanceof View v) || filtered==null || workspaceType==null) return;
                    if(!surfaces.containsKey(v)){
                        View ancestor=v;
                        while(ancestor.getParent() instanceof View parent && !workspaceType.isInstance(ancestor))
                            ancestor=parent;
                        surfaces.put(v,workspaceType.isInstance(ancestor));
                    }
                    drawing=Boolean.TRUE.equals(surfaces.get(v)) ? v : null;
                }
                protected void afterHookedMethod(MethodHookParam p){ drawing=null; }
            });
            LockGlass.watchPaint(type.getClassLoader());
            // BitmapDrawable fills the entire decor. PL normally crops and zooms
            // a raw wallpaper here, which would transform our processed image twice.
            XposedBridge.hookAllMethods(type,"D",new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p){
                    Bitmap image=filtered;
                    if(image==null || p.args.length!=5 || !(p.args[4] instanceof RectF dst)
                            || !(p.args[0] instanceof Integer w) || !(p.args[1] instanceof Integer h)
                            || w!=image.getWidth() || h!=image.getHeight()
                            || !(p.args[2] instanceof Integer width) || !(p.args[3] instanceof Integer height)
                            || width<=0 || height<=0) return;
                    dst.set(0,0,width,height);
                    if(drawing!=null && stretch!=0) compensate(dst,drawing);
                }
            });
            for(java.lang.reflect.Method method:type.getDeclaredMethods()){
                if(!method.getName().equals("p") || method.getReturnType()!=Bitmap.class ||
                    !java.util.Arrays.equals(method.getParameterTypes(),new Class<?>[]{float.class,int.class,int.class})) continue;
                XposedBridge.hookMethod(method,new XC_MethodHook(){
                    protected void beforeHookedMethod(MethodHookParam p){
                        Bitmap image=filtered;
                        if(image!=null) p.setResult(panel(image,(float)p.args[0],(int)p.args[1],(int)p.args[2]));
                    }
                });
                bound=true;
                return;
            }
        } catch(RuntimeException | LinkageError ignored) {}
    }

    private static Class<?> workspaceType;
    private static final java.util.WeakHashMap<View,Boolean> surfaces=new java.util.WeakHashMap<>();
    private static View drawing;
    private static final int[] location=new int[2];
    private static float stretch;

    // Approximate the inverse of the RenderNode edge warp at each panel's
    // midpoint. Only change wallpaper sampling, never the card or its contents.
    private static void compensate(RectF dst,View view) {
        view.getLocationInWindow(location);
        float w=dst.width();
        float center=(location[0]+view.getWidth()*.5f)/w;
        float c=Math.max(0,Math.min(1,stretch>0 ? center : 1-center));
        // Fit the local linear approximation to measured Pixel 7 Pro drags.
        float amount=.89f*Math.abs(stretch);
        float slope=2*(1-c)*amount;
        float offset=amount*c*c;
        float start=stretch>0 ? -offset : offset+slope;
        dst.left=start*w;
        dst.right=(start+1-slope)*w;
    }

    private static float edgeDistance(EdgeEffect edge) {
        // The Discover overlay can consume a pull without stretching Workspace.
        if(edge.isFinished() || edge.getClass().getName().endsWith(".OverlayEdgeEffect")) return 0;
        return edge.getDistance();
    }

    private static void anchorEdges(ClassLoader cl) {
        Class<?> pages=XposedHelpers.findClassIfExists("com.android.launcher3.PagedView",cl);
        Class<?> workspace=XposedHelpers.findClassIfExists("com.android.launcher3.Workspace",cl);
        if(pages==null || workspace==null) return;
        try {
            workspaceType=workspace;
            java.lang.reflect.Field left=XposedHelpers.findField(pages,"mEdgeGlowLeft");
            java.lang.reflect.Field right=XposedHelpers.findField(pages,"mEdgeGlowRight");
            XposedHelpers.findAndHookMethod(pages,"drawEdgeEffect",Canvas.class,new XC_MethodHook(){
                protected void afterHookedMethod(MethodHookParam p) throws IllegalAccessException {
                    if(!bound || filtered==null || !workspace.isInstance(p.thisObject)) return;
                    View view=(View)p.thisObject;
                    if(view.getRootView()!=wallpaperRoot.get() || view.getWidth()<=0) return;
                    if(!(left.get(view) instanceof EdgeEffect a) || !(right.get(view) instanceof EdgeEffect b)) return;
                    if(stretch==0 && a.isFinished() && b.isFinished()) return;
                    float distance=edgeDistance(a)-edgeDistance(b);
                    // Android EdgeEffect combines a linear and an exponential response.
                    float d=Math.min(1,Math.abs(distance));
                    float next=Math.copySign(.016f*(d+1-(float)Math.exp(-8.237217f*d)),distance);
                    if(next==stretch) return;
                    stretch=next;
                    for(var entry:surfaces.entrySet()){
                        View panel=entry.getKey();
                        if(panel!=null && entry.getValue() && panel.isShown()){
                            // Always flush the final frame, even when a wrap moved this page away.
                            if(next!=0){
                                panel.getLocationInWindow(location);
                                if(location[0]>=view.getWidth() || location[0]+panel.getWidth()<=0) continue;
                            }
                            Drawable bg=panel.getBackground();
                            if(bg!=null) bg.invalidateSelf();
                            panel.postInvalidateOnAnimation();
                        }
                    }
                }
            });
        } catch(RuntimeException | LinkageError ignored) {}
    }

    static void launcher(ClassLoader cl) {
        anchorEdges(cl);
        XposedBridge.hookAllMethods(android.os.Process.class,"killProcess",new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam p){
                // PixelXpert treats a temporarily unbound recentTasks proxy as fatal.
                if ((int)p.args[0]!=android.os.Process.myPid()) return;
                for (StackTraceElement frame:Thread.currentThread().getStackTrace()) {
                    if (frame.getClassName().equals("sh.siava.pixelxpert.xposed.modpacks.launcher.CustomNavGestures")
                            && frame.getMethodName().equals("saveFocusedTask")) {
                        p.setResult(null);
                        return;
                    }
                }
            }
        });

        // PL Enhanced clears a region to expose the original wallpaper behind its glass.
        // Leave its tint and outline intact when the wallpaper is already filtered.
        Class<?> blurType=XposedHelpers.findClassIfExists("com.android.internal.graphics.drawable.BackgroundBlurDrawable",cl);
        if(blurType!=null) XposedBridge.hookAllMethods(blurType,"draw",new XC_MethodHook(){
            protected void beforeHookedMethod(MethodHookParam p){
                if(!softened) return;
                Object glass=XposedHelpers.getAdditionalInstanceField(p.thisObject,KEY);
                if(glass==null) {
                    glass=false;
                    for(StackTraceElement frame:Thread.currentThread().getStackTrace()) {
                        String name=frame.getClassName();
                        if(name.equals("rb") || name.equals("ew")) {glass=true; break;}
                    }
                    XposedHelpers.setAdditionalInstanceField(p.thisObject,KEY,glass);

                }
                if(Boolean.TRUE.equals(glass)) {
                    suspendBlur((Drawable)p.thisObject);
                    p.setResult(null);
                }
            }
        });
        Class<?> launcher = XposedHelpers.findClassIfExists("com.android.launcher3.Launcher", cl);
        if (launcher == null) return;
        XC_MethodHook update = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Activity a = (Activity)p.thisObject;
                View decor = a.getWindow().getDecorView();
                if (XposedHelpers.getAdditionalInstanceField(a,KEY)==null) {
                    BroadcastReceiver receiver=new BroadcastReceiver() {
                        @Override public void onReceive(Context ctx,Intent i) {
                            if (READY.equals(i.getAction())) {
                                if (!UI.equals(getSentFromPackage())) return;
                                Bitmap image=i.getParcelableExtra("image",Bitmap.class);
                                if (image==null) {
                                    if (decor.getBackground() instanceof Backdrop b && (b.image==null || i.getBooleanExtra("restart",false))){
                                        if(!i.hasExtra("veil")) send(a,new Intent(REQUEST).setPackage(UI));
                                        else if(b.id==i.getIntExtra("id",-1) && b.strength==i.getIntExtra("value",-1)){
                                            try { XposedHelpers.callMethod(b.getDrawable(0),"setColor",i.getIntExtra("veil",0)); }
                                            catch(RuntimeException | LinkageError ignored) {}
                                        }
                                    }
                                    return;
                                }
                                if (!(decor.getBackground() instanceof Backdrop b)
                                        || b.strength!=i.getIntExtra("value",-1)
                                        || b.id!=i.getIntExtra("id",-1)) return;
                                BitmapDrawable layer=new BitmapDrawable(a.getResources(),image);
                                layer.setFilterBitmap(true);
                                softened=true;
                                panels.evictAll();
                                wallpaperRoot=new java.lang.ref.WeakReference<>(decor);
                                filtered=image;
                                // The temporary fullscreen blur must leave the compositor too.
                                suspendBlur(b.getDrawable(0));
                                suppressed.remove(b.getDrawable(0));
                                b.setDrawable(0,layer);
                                redrawGlass(decor);
                                b.image=layer;
                                // Launcher already animates its window opacity during unlock.
                                // Fading the wallpaper again exposes the unfiltered image.
                                layer.setAlpha(255);
                            } else updateBackground(a,decor);
                        }
                    };
                    IntentFilter filter=new IntentFilter(READY);
                    filter.addAction(Intent.ACTION_WALLPAPER_CHANGED);
                    a.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);
                    XposedHelpers.setAdditionalInstanceField(a,KEY,receiver);
                }
                decor.post(() -> {
                    updateBackground(a, decor);
                    if(!bound && decor.isAttachedToWindow()) findGlass(decor);
                });
            }
        };
        XposedBridge.hookAllMethods(launcher,"onDestroy",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity a=(Activity)p.thisObject;
                if(a.getWindow().getDecorView()==wallpaperRoot.get()){
                    stretch=0;
                    surfaces.clear();
                }
                Object receiver=XposedHelpers.removeAdditionalInstanceField(a,KEY);
                if(receiver instanceof BroadcastReceiver r) a.unregisterReceiver(r);
            }
        });
        XposedBridge.hookAllMethods(launcher, "onCreate", update);
        XposedBridge.hookAllMethods(launcher, "onResume", update);
    }

    private static void findGlass(View view){
        bindGlass(view.getBackground());
        if(view instanceof ViewGroup group)
            for(int i=0;!bound && i<group.getChildCount();i++) findGlass(group.getChildAt(i));
    }

    // Previously recorded display lists still contain the cutouts into the sharp wallpaper.
    private static void redrawGlass(View view) {
        bindGlass(view.getBackground());
        view.invalidate();
        if (view instanceof ViewGroup g)
            for (int i=0;i<g.getChildCount();i++) redrawGlass(g.getChildAt(i));
    }

    private static void updateBackground(Activity a, View decor) {
        if (!decor.isAttachedToWindow() || a.isDestroyed()) return;
        int value = strength(a);
        Drawable old = decor.getBackground();
        if (value == 0) {
            panels.evictAll();
            filtered=null;
            stretch=0;
            surfaces.clear();
            softened=false;
            restoreBlur();
            if (old instanceof Backdrop b) {
                suspendBlur(b.getDrawable(0));
                suppressed.remove(b.getDrawable(0));
                decor.setBackground(b.original);
                redrawGlass(decor);
            }
            return;
        }
        try {
            int id=WallpaperManager.getInstance(a).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            if (old instanceof Backdrop b && b.strength == value && b.id==id) return;

            panels.evictAll();
            filtered=null;
            softened=true;
            redrawGlass(decor);
            Drawable blur = (Drawable)XposedHelpers.callMethod(
                    XposedHelpers.callMethod(decor,"getViewRootImpl"),"createBackgroundBlurDrawable");
            XposedHelpers.callMethod(blur,"setBlurRadius",Math.min(180, Math.round(value * decor.getResources().getDisplayMetrics().widthPixels / 960f)));
            if(old instanceof Backdrop previous && previous.image==null){
                suspendBlur(previous.getDrawable(0));
                suppressed.remove(previous.getDrawable(0));
            }
            decor.setBackground(new Backdrop(old instanceof Backdrop b ? b.original : old,blur,value,id));
            send(a,new Intent(REQUEST).setPackage(UI));
        } catch (RuntimeException | LinkageError unavailable) {
            XposedBridge.log("Pixel Tweaks wallpaper blur: "+unavailable);
        }
    }

    private static final class Backdrop extends android.graphics.drawable.LayerDrawable {
        final Drawable original;
        final int strength;
        final int id;
        Drawable image;
        Backdrop(Drawable original, Drawable blur, int strength,int id) {
            super(original == null ? new Drawable[]{blur} : new Drawable[]{blur,original});
            this.id=id;
            this.original = original;
            this.strength = strength;
        }
    }

    static void picker(ClassLoader cl) {
        Class<?> picker = XposedHelpers.findClassIfExists(
                "com.android.wallpaper.picker.customization.ui.CustomizationPickerActivity2", cl);
        if (picker == null) return;
        XposedBridge.hookAllMethods(Activity.class, "onPostResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!picker.isInstance(p.thisObject)) return;
                Activity a = (Activity)p.thisObject;
                a.getWindow().getDecorView().post(() -> {
                    int id = a.getResources().getIdentifier("home_customization_option_container","id",a.getPackageName());
                    int lock=res(a,"id","lock_customization_option_container");
                    View root = a.getWindow().getDecorView();
                    if (id == 0 || root.getTag(BUTTON)!=null) return;
                    root.setTag(BUTTON,true);
                    root.getViewTreeObserver().addOnGlobalLayoutListener(() -> insert(a,root,id,lock));
                    insert(a,root,id,lock);
                });
            }
        });
    }

    static final String LOCK="pixel_tweaks_lock_blur";
    static final int LIGHT=12;
    private static int res(Activity a,String type,String name) {
        return a.getResources().getIdentifier(name,type,a.getPackageName());
    }
    private static int color(Activity a,String name) {
        return a.getColor(res(a,"color","system_"+name));
    }
    private static int level(Activity a,boolean lock) {
        return lock ? Math.max(0,Math.min(100,Settings.Secure.getInt(a.getContentResolver(),LOCK,LIGHT))) : strength(a);
    }
    private static int dp(Activity a,int n) {
        return Math.round(n*a.getResources().getDisplayMetrics().density);
    }

    private static android.graphics.drawable.GradientDrawable shape(int color,int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(radius);
        d.setColor(color);
        return d;
    }

    private static TextView text(Activity a,String label,int size) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextSize(size);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setTextColor(color(a,"on_surface"));
        return t;
    }

    private static void insert(Activity a,View v,int home,int lock) {
        if (!(v instanceof ViewGroup g)) return;
        boolean keyguard=lock!=0 && v.getId()==lock;
        if ((!keyguard && v.getId()!=home) || !(g instanceof LinearLayout list)) {
            for(int i=0;i<g.getChildCount();i++) insert(a,g.getChildAt(i),home,lock);
            return;
        }
        if (list.findViewById(BUTTON)!=null || list.getChildCount()<2) return;
        int layout=res(a,"layout","customization_option_entry_color_contrast");
        if(layout==0) return;
        try {
            View row=a.getLayoutInflater().inflate(layout,list,false);
            TextView title=row.findViewById(res(a,"id","option_entry_title"));
            TextView status=row.findViewById(res(a,"id","option_entry_description"));
            ImageView icon=row.findViewById(res(a,"id","option_entry_icon_inner_part"));
            View outer=row.findViewById(res(a,"id","option_entry_icon_outer_part"));
            if (outer!=null) outer.setVisibility(View.GONE);
            if(title==null || status==null || icon==null) return;
            row.setId(BUTTON);
            row.setBackgroundResource(res(a,"drawable","customization_option_entry_background"));
            title.setText("Размытие обоев");
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageDrawable(new Dots(a));
            icon.setImageTintList(android.content.res.ColorStateList.valueOf(color(a,"primary")));
            status.setTag(keyguard?LOCK:KEY);
            row.setOnClickListener(vv -> edit(a,keyguard));
            View reference=list.getChildAt(1);
            list.addView(row,1);
            bindPalette(a,row,reference,title,icon);
            refresh(a,status);
        } catch(RuntimeException e) { android.util.Log.w("PixelBlur","Picker layout unavailable",e); }
    }

    private static void bindPalette(Activity a,View row,View reference,TextView title,ImageView icon) {
        int iconId=res(a,"id","option_entry_icon_container");
        View src=reference.findViewById(iconId),dst=row.findViewById(iconId);
        TextView heading=reference.findViewById(res(a,"id","option_entry_title"));
        Bitmap sample=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(sample);
        row.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            final ViewTreeObserver.OnPreDrawListener listener=()->{
                if(row.isShown() && reference.getWidth()>0){
                    matchSurface(reference,row,canvas,sample);
                    matchSurface(src,dst,canvas,sample);
                    if(heading!=null && heading.getCurrentTextColor()!=title.getCurrentTextColor())
                        title.setTextColor(heading.getCurrentTextColor());
                    int tint=color(a,"primary");
                    if(icon.getImageTintList()==null || icon.getImageTintList().getDefaultColor()!=tint)
                        icon.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
                }
                return true;
            };
            public void onViewAttachedToWindow(View v){ v.getViewTreeObserver().addOnPreDrawListener(listener); }
            public void onViewDetachedFromWindow(View v){ v.getViewTreeObserver().removeOnPreDrawListener(listener); }
            { if(row.isAttachedToWindow()) onViewAttachedToWindow(row); }
        });
    }

    private static void matchSurface(View source,View target,Canvas canvas,Bitmap pixel) {
        if(source==null || target==null || target.getBackground()==null) return;
        Drawable bg=source.getBackground();
        if(bg==null || bg.getBounds().isEmpty() || source.isPressed()) return;
        pixel.eraseColor(Color.TRANSPARENT);
        canvas.save();
        canvas.translate(-bg.getBounds().centerX(),-bg.getBounds().centerY());
        try {
            bg.draw(canvas);
            int tint=pixel.getPixel(0,0);
            if(Color.alpha(tint)>0 && (!(target.getTag(BUTTON) instanceof Integer old) || old!=tint)) {
                target.setTag(BUTTON,tint);
                target.getBackground().mutate().setColorFilter(new PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN));
                target.invalidate();
            }
        } catch(RuntimeException ignored) {
            // Hardware-only backgrounds retain the picker's resource defaults.
        } finally { canvas.restore(); }
    }

    private static void refresh(Activity a,TextView status) {
        int n=level(a,LOCK.equals(status.getTag()));
        status.setText(n==0 ? "Выключено" : n+" %");
    }

    private static void updateLabels(Activity a,View v) {
        if (v instanceof TextView t && (KEY.equals(t.getTag()) || LOCK.equals(t.getTag()))) refresh(a,t);
        if (v instanceof ViewGroup g)
            for(int i=0;i<g.getChildCount();i++) updateLabels(a,g.getChildAt(i));
    }

    private static void edit(Activity a,boolean lock) {
        try {
            new Editor(a,lock).open();
        } catch(RuntimeException | LinkageError e) {
            android.util.Log.w("WallpaperEditor","Unsupported picker",e);
            Toast.makeText(a,"Не удалось открыть предпросмотр",Toast.LENGTH_SHORT).show();
        }
    }

    private static final class Editor extends LinearLayout {
        final Activity a;
        final boolean lock;
        final int initial,standard,accent,base;
        final ViewGroup host;
        final View preview,other,space,slider;
        float otherX;
        final SurfaceView workspace;
        final TextView apply,percent;
        final CompoundButton toggle;
        final java.util.ArrayList<ViewGroup> clips=new java.util.ArrayList<>();
        final RectF rect=new RectF();
        final Paint mask=new Paint(Paint.ANTI_ALIAS_FLAG);
        final android.window.OnBackInvokedCallback back=this::close;
        float oldX,oldY,oldScaleX,oldScaleY;
        int last=-1,previousAccessibility;
        boolean moved;
        final ViewTreeObserver.OnPreDrawListener draw=()->{render();return true;};

        Editor(Activity activity,boolean keyguard) {
            super(activity);
            a=activity;
            lock=keyguard;
            initial=level(a,lock);
            standard=lock?LIGHT:85;
            accent=color(a,"primary");
            base=color(a,"surface_container");
            host=a.findViewById(android.R.id.content);
            preview=host.findViewById(id(lock?"lock_preview":"home_preview"));
            other=host.findViewById(id(lock?"home_preview":"lock_preview"));
            workspace=preview.findViewById(id("workspace_surface"));
            int pad=d(16);
            setOrientation(VERTICAL);
            setClickable(true);
            setFocusableInTouchMode(true);
            setPadding(pad,0,pad,0);
            setWillNotDraw(false);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            LinearLayout header=line();
            ImageButton cancel=new ImageButton(a);
            cancel.setImageResource(res(a,"drawable","ic_close_24dp"));
            cancel.setColorFilter(color(a,"on_surface"));
            cancel.setBackground(shape(color(a,"surface_container_high"),d(24)));
            cancel.setContentDescription("Закрыть");
            cancel.setOnClickListener(v->close());
            header.addView(cancel,d(40),d(40));
            TextView title=text(a,"Размытие",22);
            title.setPadding(pad,0,0,0);
            header.addView(title,new LayoutParams(0,-2,1));
            apply=action("Применить");
            apply.setOnClickListener(v->save());
            header.addView(apply,d(110),d(48));
            addView(header,-1,d(72));
            space=new View(a);
            addView(space,new LayoutParams(-1,0,1));

            LinearLayout panel=new LinearLayout(a);
            panel.setOrientation(VERTICAL);
            panel.setBackgroundResource(res(a,"drawable","floating_sheet_content_background"));
            panel.setPadding(d(20),pad,d(20),d(12));
            LinearLayout info=line();
            info.addView(text(a,"Сила размытия",16),new LayoutParams(0,-2,1));
            percent=text(a,"",16);
            percent.setTextColor(accent);
            info.addView(percent);
            panel.addView(info,-1,d(36));
            slider=part("floating_sheet_clock_color_content","clock_color_slider");
            slider.setVisibility(VISIBLE);
            slider.setContentDescription("Сила размытия");
            slider.setPadding(0,0,0,0);
            XposedHelpers.setFloatField(slider,"valueFrom",1f);
            XposedHelpers.setFloatField(slider,"valueTo",100f);
            XposedHelpers.setFloatField(slider,"stepSize",0f);
            XposedHelpers.setIntField(slider,"labelBehavior",2);
            setValue(initial==0?standard:initial);
            panel.addView(slider,-1,d(56));
            toggle=(CompoundButton)part("floating_sheet_colors","dark_mode_toggle");
            toggle.setId(View.generateViewId());
            toggle.setText("Размытие обоев");
            toggle.setChecked(initial>0);
            toggle.setOnCheckedChangeListener((v,on)->invalidate());
            panel.addView(toggle,-1,d(60));
            addView(panel,-1,-2);
            LinearLayout footer=line();
            footer.setGravity(Gravity.CENTER);
            TextView reset=action("По умолчанию");
            reset.setBackground(shape(color(a,"secondary_container"),d(26)));
            reset.setTextColor(color(a,"on_secondary_container"));
            reset.setOnClickListener(v->{setValue(standard);toggle.setChecked(true);invalidate();});
            footer.addView(reset,d(176),d(52));
            addView(footer,-1,d(78));
        }

        int d(int n){return dp(a,n);}
        int id(String name){return res(a,"id",name);}
        LinearLayout line(){
            LinearLayout l=new LinearLayout(a);
            l.setGravity(Gravity.CENTER_VERTICAL);
            return l;
        }
        TextView action(String label){
            TextView t=text(a,label,15);
            t.setGravity(Gravity.CENTER);
            t.setClickable(true);
            t.setFocusable(true);
            t.setAccessibilityDelegate(new View.AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo info){
                    super.onInitializeAccessibilityNodeInfo(v,info);
                    info.setClassName(Button.class.getName());
                }
            });
            return t;
        }
        View part(String layout,String name){
            View root=a.getLayoutInflater().inflate(res(a,"layout",layout),this,false);
            View part=root.findViewById(id(name));
            ((ViewGroup)part.getParent()).removeView(part);
            part.setId(View.generateViewId());
            return part;
        }
        void setValue(int n) {
            java.util.ArrayList<Float> values=new java.util.ArrayList<>();
            values.add((float)n);
            XposedHelpers.callMethod(slider,"setValuesInternal",values);
        }
        int value(){
            if(!toggle.isChecked()) return 0;
            return Math.round((Float)((java.util.List<?>)XposedHelpers.callMethod(slider,"getValues")).get(0));
        }

        void open(){
            if(workspace==null || preview.getWidth()==0) throw new IllegalStateException();
            WindowInsets insets=host.getRootWindowInsets();
            Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            setPadding(d(16),bars.top,d(16),bars.bottom);
            previousAccessibility=host.getChildAt(0).getImportantForAccessibility();
            host.getChildAt(0).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            host.addView(this,new FrameLayout.LayoutParams(-1,-1));
            requestFocus();
            getViewTreeObserver().addOnPreDrawListener(draw);
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,back);
        }
        void render(){
            if(!isAttachedToWindow() || space.getHeight()==0) return;
            if(!moved) {
                moved=true;
                if(other!=null){
                    otherX=other.getTranslationX();
                    other.setTranslationX(getWidth()*3f);
                }
                oldX=preview.getTranslationX(); oldY=preview.getTranslationY();
                oldScaleX=preview.getScaleX(); oldScaleY=preview.getScaleY();
                for(ViewParent p=preview.getParent();p instanceof ViewGroup g && g!=host;p=g.getParent()){
                    if(g.getClipChildren()){clips.add(g);g.setClipChildren(false);}
                }
                float scale=Math.min((space.getHeight()-d(24))/(float)preview.getHeight(),
                        space.getWidth()/(float)preview.getWidth());
                preview.setScaleX(scale);preview.setScaleY(scale);
                int[] pos=new int[2],origin=new int[2];
                preview.getLocationInWindow(pos);getLocationInWindow(origin);
                float w=preview.getWidth()*scale,h=preview.getHeight()*scale;
                float x=(getWidth()-w)/2f,y=space.getTop()+(space.getHeight()-h)/2f;
                rect.set(x,y,x+w,y+h);
                preview.setTranslationX(oldX+x+origin[0]-pos[0]);
                preview.setTranslationY(oldY+y+origin[1]-pos[1]);
                invalidate();
            }
            int n=value();
            if(last==n) return;
            last=n;
            slider.setEnabled(n!=0);
            slider.setAlpha(n==0?.38f:1f);
            percent.setText(n==0?"Выкл.":n+" %");
            boolean changed=n!=initial;
            apply.setEnabled(changed);
            apply.setBackground(shape(changed?accent:color(a,"surface_container_high"),d(28)));
            apply.setTextColor(changed?color(a,"on_primary"):color(a,"on_surface_variant"));
            apply.setAlpha(changed?1f:.55f);
            blur(n);
        }

        void blur(int n) {
            try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
                SurfaceControl sc=workspace.getSurfaceControl();
                if(sc==null || !sc.isValid()) return;
                int radius=Math.round(rect.width()*n/(lock?960f:610f));
                XposedHelpers.callMethod(t,"setBackgroundBlurRadius",sc,radius);
                t.apply();
            } catch(RuntimeException e) {android.util.Log.w("WallpaperEditor","Preview blur",e);}
        }

        @Override protected void onDraw(Canvas c) {
            Path hole=new Path();
            hole.addRoundRect(rect,d(10),d(10),Path.Direction.CW);
            c.drawColor(base);
            c.drawPath(hole,mask);
            if (lock) {
                View clock=preview.findViewById(id("clock_host_view"));
                if (clock!=null) {
                    c.save();
                    c.clipPath(hole);
                    c.translate(rect.left,rect.top);
                    c.scale(preview.getScaleX(),preview.getScaleY());
                    c.translate(clock.getLeft(),clock.getTop());
                    c.concat(clock.getMatrix());
                    clock.draw(c);
                    c.restore();
                }
            }
        }

        void save(){
            try {
                if(Settings.Secure.putInt(a.getContentResolver(),lock?LOCK:KEY,value())){
                    close();
                    updateLabels(a,host);
                    return;
                }
            } catch(SecurityException ignored) {}
            Toast.makeText(a,"Не удалось сохранить настройку",Toast.LENGTH_SHORT).show();
        }
        @Override public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getKeyCode()!=KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            if (event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled()) close();
            return true;
        }

        void close(){
            if(getParent()==host) host.removeView(this);
        }
        @Override protected void onDetachedFromWindow(){
            getViewTreeObserver().removeOnPreDrawListener(draw);
            a.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(back);
            if(moved) {
                if(other!=null) other.setTranslationX(otherX);
                blur(0);
                preview.setScaleX(oldScaleX);preview.setScaleY(oldScaleY);
                preview.setTranslationX(oldX);preview.setTranslationY(oldY);
                for(ViewGroup g:clips) g.setClipChildren(true);
            }
            if(host.getChildCount()>0) host.getChildAt(0).setImportantForAccessibility(previousAccessibility);
            super.onDetachedFromWindow();
        }
    }

    private static final class Dots extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int size;
        Dots(Activity a) {
            size = Math.round(24*a.getResources().getDisplayMetrics().density);
            android.util.TypedValue color = new android.util.TypedValue();
            a.getTheme().resolveAttribute(android.R.attr.textColorPrimary,color,true);
            paint.setColor(color.resourceId == 0 ? color.data : a.getColor(color.resourceId));
        }
        public void draw(Canvas c) {
            Rect r = getBounds();
            float unit = r.width()/24f;
            for (int x=-2;x<=2;x++) for (int y=-2;y<=2;y++) {
                int d = x*x+y*y;
                if (d<=5) c.drawCircle(r.exactCenterX()+4*x*unit,r.exactCenterY()+4*y*unit,
                        unit*(1.9f-.21f*d),paint);
            }
        }
        public int getIntrinsicWidth() { return size; }
        public int getIntrinsicHeight() { return size; }
        public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
        public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
