package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.widget.*;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** App branding in SystemUI and Pixel Launcher. Conversation photos and titles are independent. */
final class TelegramNotice extends Drawable {
    private static final String PKG = "uz.unnarsx.cherrygram";
    private static final String NAME = "Telegram";
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mark = new Path();
    private final int foreground, background;

    static void installRecents(ClassLoader cl) {
        Class<?> cache = findClassIfExists("com.android.quickstep.TaskIconCache", cl);
        Class<?> utils = findClassIfExists("com.android.quickstep.TaskUtils", cl);
        if (cache != null) XposedBridge.hookAllMethods(cache, "getBitmapInfoCacheEntry", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.getResult() == null || p.args.length != 1) return;
                if (isTelegramTask(p.args[0])) setObjectField(p.getResult(), "title", NAME);
            }
        });
        if (utils != null) XposedBridge.hookAllMethods(utils, "getTitle", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable()) return;
                if (p.args.length == 3 && PKG.equals(p.args[2])
                        || p.args.length == 2 && isTelegramTask(p.args[1])) p.setResult(NAME);
            }
        });
    }

    private static boolean isTelegramTask(Object task) {
        if (task == null) return false;
        try {
            Object component = callMethod(getObjectField(task, "key"), "getComponent");
            return component instanceof android.content.ComponentName c && PKG.equals(c.getPackageName());
        } catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    private TelegramNotice(View v) {
        android.content.res.Resources res = v.getResources();
        foreground = res.getColor(android.R.color.system_accent1_200, null);
        background = res.getColor(android.R.color.system_accent2_800, null);
        mark.moveTo(20, 47);
        mark.cubicTo(32, 41, 58, 30, 70, 26);
        mark.cubicTo(75, 24, 77, 26, 76, 32);
        mark.lineTo(69, 72);
        mark.cubicTo(68, 78, 64, 78, 60, 75);
        mark.lineTo(42, 62);
        mark.cubicTo(39, 60, 40, 58, 42, 56);
        mark.lineTo(63, 36);
        mark.quadTo(65, 33, 61, 35);
        mark.lineTo(33, 53);
        mark.quadTo(30, 55, 25, 53);
        mark.lineTo(19, 51);
        mark.quadTo(15, 49, 20, 47);
        mark.close();
        star(29,31,5); star(48,21,3); star(78,61,4); star(33,71,3); star(46,80,2);
    }

    private void star(float x, float y, float r) {
        mark.moveTo(x, y-r);
        mark.quadTo(x,y,x+r,y); mark.quadTo(x,y,x,y+r);
        mark.quadTo(x,y,x-r,y); mark.quadTo(x,y,x,y-r);
        mark.close();
    }

    @Override public void draw(Canvas c) {
        int saved = c.save();
        Rect b = getBounds();
        c.translate(b.left, b.top);
        c.scale(b.width()/100f, b.height()/100f);
        ink.setColor(background);
        c.drawCircle(50,50,50,ink);
        ink.setColor(foreground);
        c.drawPath(mark,ink);
        c.restoreToCount(saved);
    }
    @Override public int getIntrinsicWidth() { return 144; }
    @Override public int getIntrinsicHeight() { return 144; }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private static void apply(View v, int nameId) {
        if (v instanceof ViewGroup parent) {
            for (int i=0; i<parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (!child.getClass().getName().endsWith(".ExpandableNotificationRow")) apply(child, nameId);
            }
        } else if (v.getId() == android.R.id.icon && v instanceof ImageView icon
                && v.getClass().getName().endsWith(".NotificationRowIconView")
                && !(icon.getDrawable() instanceof TelegramNotice)) {
            icon.setImageDrawable(new TelegramNotice(icon));
        } else if (v.getId() == nameId && v instanceof TextView text
                && "Cherrygram".equalsIgnoreCase(text.getText().toString().trim())) {
            text.setText(NAME);
        }
    }

    static void install(ClassLoader cl) {
        Class<?> row = findClassIfExists("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow", cl);
        if (row == null) return;
        XposedBridge.hookAllMethods(row, "initialize", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.args.length == 0 || p.args[0] == null
                        || !p.args[0].getClass().getName().endsWith(".NotificationEntryAdapter")) return;
                Object entry = getObjectField(p.args[0], "entry");
                if (!(getObjectField(entry, "mSbn") instanceof StatusBarNotification sbn)
                        || !PKG.equals(sbn.getPackageName())) return;
                View target = (View)p.thisObject;
                setObjectField(target, "mAppName", NAME);
                int id = target.getResources().getIdentifier("app_name_text", "id", "android");
                target.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> apply(v,id));
            }
        });
    }
}
