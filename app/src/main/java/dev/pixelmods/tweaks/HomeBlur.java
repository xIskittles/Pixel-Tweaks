package dev.pixelmods.tweaks;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import de.robv.android.xposed.*;

final class HomeBlur {
    private static final String KEY = "pixel_tweaks_home_blur";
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
                decor.post(() -> updateBackground(a, decor));
            }
        };
        XposedBridge.hookAllMethods(launcher, "onCreate", update);
        XposedBridge.hookAllMethods(launcher, "onResume", update);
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
            if (old instanceof Backdrop b && b.strength == value) return;
            Drawable blur = (Drawable)XposedHelpers.callMethod(
                    XposedHelpers.callMethod(decor,"getViewRootImpl"),"createBackgroundBlurDrawable");
            XposedHelpers.callMethod(blur,"setBlurRadius",Math.round(value * 1.5f));
            decor.setBackground(new Backdrop(old instanceof Backdrop b ? b.original : old,blur,value));
        } catch (RuntimeException | LinkageError unavailable) {
            XposedBridge.log("Pixel Tweaks wallpaper blur: "+unavailable);
        }
    }

    private static final class Backdrop extends android.graphics.drawable.LayerDrawable {
        final Drawable original;
        final int strength;
        Backdrop(Drawable original, Drawable blur, int strength) {
            super(original == null ? new Drawable[]{blur} : new Drawable[]{blur,original});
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
                    int id = a.getResources().getIdentifier("toolbar","id",a.getPackageName());
                    if (!(a.findViewById(id) instanceof Toolbar bar)) return;
                    if (bar.getMenu().findItem(BUTTON) != null) return;
                    bar.setContentInsetsRelative(0,0);
                    bar.setTitleMargin(0,0,0,0);
                    MenuItem item = bar.getMenu().add(0,BUTTON,0,"Размытие обоев главного экрана");
                    item.setIcon(new Dots(a));
                    item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                    item.setOnMenuItemClickListener(i -> { edit(a); return true; });
                });
            }
        });
    }

    private static void edit(Activity a) {
        int pad = Math.round(24*a.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad,pad/2,pad,0);
        Switch toggle = new Switch(a);
        toggle.setText("Размытие");
        toggle.setTextSize(17);
        toggle.setMinHeight(pad*2);
        int current = strength(a);
        toggle.setChecked(current > 0);
        box.addView(toggle);
        TextView label = new TextView(a);
        label.setPadding(0,pad/2,0,0);
        box.addView(label);
        SeekBar slider = new SeekBar(a);
        slider.setMin(1);
        slider.setMax(100);
        slider.setMinimumHeight(2*pad);
        slider.setProgress(current == 0 ? 65 : current);
        slider.setContentDescription("Сила размытия");
        box.addView(slider);
        Runnable refresh = () -> {
            slider.setEnabled(toggle.isChecked());
            label.setText(toggle.isChecked() ? "Сила размытия  ·  "+slider.getProgress()+" %" : "Без размытия");
        };
        toggle.setOnCheckedChangeListener((b,on) -> refresh.run());
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s,int v,boolean user) { refresh.run(); }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        refresh.run();
        TextView note = new TextView(a);
        note.setText("Только на главном экране. Эффект будет виден после возврата домой.");
        box.addView(note);
        new AlertDialog.Builder(a).setTitle("Обои главного экрана").setView(box)
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Применить",(dialog,which) -> {
                    try {
                        if (Settings.Secure.putInt(a.getContentResolver(), KEY,
                                toggle.isChecked() ? slider.getProgress() : 0)) return;
                    } catch (SecurityException ignored) {}
                    Toast.makeText(a,"Не удалось сохранить настройку",Toast.LENGTH_SHORT).show();
                }).show();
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
