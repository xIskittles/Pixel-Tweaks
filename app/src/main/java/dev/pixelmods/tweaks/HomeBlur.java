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

    static void launcher(ClassLoader cl) {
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
                                    if (decor.getBackground() instanceof Backdrop b && b.image==null
                                            && b.strength>=10) send(a,new Intent(REQUEST).setPackage(UI));
                                    return;
                                }
                                if (!(decor.getBackground() instanceof Backdrop b)
                                        || b.strength!=i.getIntExtra("value",-1)
                                        || b.id!=i.getIntExtra("id",-1)) return;
                                BitmapDrawable layer=new BitmapDrawable(a.getResources(),image);
                                layer.setFilterBitmap(true);
                                b.setDrawable(0,layer);
                                b.image=layer;
                                layer.setAlpha(180);
                                if (!a.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked())
                                    fade(layer);
                            } else if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                                if (decor.getBackground() instanceof Backdrop b && b.image!=null)
                                    b.image.setAlpha(180);
                            } else if (Intent.ACTION_USER_PRESENT.equals(i.getAction())) {
                                if (decor.getBackground() instanceof Backdrop b && b.image!=null)
                                    fade(b.image);
                            } else updateBackground(a,decor);
                        }
                    };
                    IntentFilter filter=new IntentFilter(READY);
                    filter.addAction(Intent.ACTION_WALLPAPER_CHANGED);
                    filter.addAction(Intent.ACTION_USER_PRESENT);
                    filter.addAction(Intent.ACTION_SCREEN_OFF);
                    a.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);
                    XposedHelpers.setAdditionalInstanceField(a,KEY,receiver);
                }
                decor.post(() -> updateBackground(a, decor));
            }
        };
        XposedBridge.hookAllMethods(launcher,"onDestroy",new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Activity a=(Activity)p.thisObject;
                Object receiver=XposedHelpers.removeAdditionalInstanceField(a,KEY);
                if(receiver instanceof BroadcastReceiver r) a.unregisterReceiver(r);
            }
        });
        XposedBridge.hookAllMethods(launcher, "onCreate", update);
        XposedBridge.hookAllMethods(launcher, "onResume", update);
    }

    private static void fade(Drawable d) {
        android.animation.ObjectAnimator.ofInt(d,"alpha",d.getAlpha(),255).setDuration(280).start();
    }

    private static void updateBackground(Activity a, View decor) {
        if (!decor.isAttachedToWindow() || a.isDestroyed()) return;
        int value = strength(a);
        Drawable old = decor.getBackground();
        if (value == 0) {
            if (old instanceof Backdrop b) decor.setBackground(b.original);
            return;
        }
        try {
            int id=WallpaperManager.getInstance(a).getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            if (old instanceof Backdrop b && b.strength == value && b.id==id) return;
            Drawable blur = (Drawable)XposedHelpers.callMethod(
                    XposedHelpers.callMethod(decor,"getViewRootImpl"),"createBackgroundBlurDrawable");
            XposedHelpers.callMethod(blur,"setBlurRadius",Math.min(180, Math.round(value * decor.getResources().getDisplayMetrics().widthPixels / 960f)));
            decor.setBackground(new Backdrop(old instanceof Backdrop b ? b.original : old,blur,value,id));
            if (value>=10) send(a,new Intent(REQUEST).setPackage(UI));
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
                    View root = a.getWindow().getDecorView();
                    if (id == 0 || root.getTag(BUTTON)!=null) return;
                    root.setTag(BUTTON,true);
                    root.getViewTreeObserver().addOnGlobalLayoutListener(() -> insert(a,root,id));
                    insert(a,root,id);
                });
            }
        });
    }

    private static final int DEFAULT = 85;
    private static int dp(Activity a,int n) {
        return Math.round(n*a.getResources().getDisplayMetrics().density);
    }

    private static int tone(Activity a,int dark,int light) {
        return a.getColor((a.getResources().getConfiguration().uiMode & 48)==32 ? dark : light);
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
        t.setTextColor(tone(a,android.R.color.system_neutral1_100,android.R.color.system_neutral1_900));
        return t;
    }

    private static void insert(Activity a,View v,int id) {
        if (!(v instanceof ViewGroup g)) return;
        if (v.getId()!=id || !(g instanceof LinearLayout list)) {
            for(int i=0;i<g.getChildCount();i++) insert(a,g.getChildAt(i),id);
            return;
        }
        if (list.findViewById(BUTTON)!=null || list.getChildCount()<2) return;
        LinearLayout row = new LinearLayout(a);
        row.setId(BUTTON);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad=dp(a,16);
        row.setPadding(pad,0,pad,0);
        Drawable bg=list.getChildAt(1).getBackground();
        if(bg!=null && bg.getConstantState()!=null)
            row.setBackground(bg.getConstantState().newDrawable().mutate());
        else row.setBackground(shape(tone(a,android.R.color.system_neutral1_800,android.R.color.system_neutral1_100),dp(a,4)));
        LinearLayout labels = new LinearLayout(a);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(a,"Размытие обоев",20));
        TextView status=text(a,"",14);
        status.setAlpha(.72f);
        labels.addView(status);
        status.setTag(KEY);
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        ImageView icon=new ImageView(a);
        icon.setImageDrawable(new Dots(a));
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setBackground(shape(tone(a,android.R.color.system_neutral1_900,android.R.color.system_neutral1_50),pad));
        row.addView(icon,dp(a,60),dp(a,60));
        row.setOnClickListener(vv -> edit(a));
        list.addView(row,1,new LinearLayout.LayoutParams(list.getChildAt(1).getLayoutParams()));
        row.setMinimumHeight(dp(a,84));
        refresh(a,status);
    }

    private static void refresh(Activity a,TextView status) {
        int n=strength(a);
        status.setText(n==0 ? "Выключено" : n==DEFAULT ? "Стандартное" : n+" %");
    }

    private static void updateLabels(Activity a,View v) {
        if (v instanceof TextView t && KEY.equals(t.getTag())) refresh(a,t);
        if (v instanceof ViewGroup g)
            for(int i=0;i<g.getChildCount();i++) updateLabels(a,g.getChildAt(i));
    }

    private static void edit(Activity a) {
        android.app.Dialog dialog=new android.app.Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        int pad=dp(a,24);
        int accent=tone(a,android.R.color.system_accent1_200,android.R.color.system_accent1_700);
        int surface=tone(a,android.R.color.system_neutral1_800,android.R.color.system_neutral1_100);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad,pad/2,pad,pad);
        box.setBackground(shape(tone(a,android.R.color.system_neutral1_900,android.R.color.system_neutral1_50),dp(a,32)));
        View handle=new View(a);
        handle.setBackground(shape(accent,pad));
        handle.setAlpha(.5f);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(a,36),dp(a,4));
        hp.gravity=Gravity.CENTER_HORIZONTAL;
        hp.bottomMargin=pad;
        box.addView(handle,hp);
        box.addView(text(a,"Размытие обоев",26));
        TextView hint=text(a,"Только на главном экране",15);
        hint.setPadding(0,pad/4,0,pad);
        hint.setAlpha(.75f);
        box.addView(hint);
        Switch toggle=new Switch(a);
        toggle.setText("Размывать фон");
        toggle.setTextSize(18);
        toggle.setPadding(pad,0,pad,0);
        toggle.setBackground(shape(surface,pad));
        int current=strength(a);
        toggle.setChecked(current>0);
        box.addView(toggle,-1,dp(a,72));
        TextView label=text(a,"",16);
        label.setPadding(0,pad,0,0);
        box.addView(label);
        SeekBar slider=new SeekBar(a);
        slider.setMin(1);
        slider.setMax(100);
        slider.setProgress(current==0 ? DEFAULT : current);
        slider.setContentDescription("Сила размытия");
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        box.addView(slider,-1,dp(a,64));
        Runnable refresh=()->{
            slider.setEnabled(toggle.isChecked());
            slider.setAlpha(toggle.isChecked()?1f:.38f);
            label.setText("Сила размытия  ·  "+slider.getProgress()+" %");
        };
        toggle.setOnCheckedChangeListener((b,on)->refresh.run());
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int v,boolean user) { refresh.run(); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        refresh.run();
        LinearLayout actions=new LinearLayout(a);
        Button reset=new Button(a);
        reset.setAllCaps(false);
        reset.setText("Стандартное");
        reset.setTextColor(accent);
        reset.setBackground(shape(surface,pad));
        reset.setOnClickListener(v->{ toggle.setChecked(true); slider.setProgress(DEFAULT); });
        actions.addView(reset,new LinearLayout.LayoutParams(0,2*pad,1));
        actions.addView(new View(a),pad/2,1);
        Button save=new Button(a);
        save.setAllCaps(false);
        save.setText("Применить");
        save.setTextColor(tone(a,android.R.color.system_accent1_900,android.R.color.system_accent1_0));
        save.setBackground(shape(accent,pad));
        save.setOnClickListener(v->{
            try {
                if(Settings.Secure.putInt(a.getContentResolver(),KEY,toggle.isChecked()?slider.getProgress():0)) {
                    updateLabels(a,a.getWindow().getDecorView());
                    dialog.dismiss();
                    return;
                }
            } catch(SecurityException ignored) {}
            Toast.makeText(a,"Не удалось сохранить настройку",Toast.LENGTH_SHORT).show();
        });
        actions.addView(save,new LinearLayout.LayoutParams(0,2*pad,1));
        box.addView(actions);
        dialog.setContentView(box);
        Window w=dialog.getWindow();
        w.setGravity(Gravity.BOTTOM);
        w.setBackgroundDrawableResource(android.R.color.transparent);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        w.setLayout(-1,-2);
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
