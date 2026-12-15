package dev.pixelmods.tweaks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import static de.robv.android.xposed.XposedHelpers.*;

/** Keep SystemUI's original icon and capsule paint, with a compact minimum width. */
final class SingleNotice extends Drawable {
    private View background;
    private int surface;

    void setSurface(int color) {
        if (surface == color) return;
        surface = color;
        invalidateSelf();
    }

    private int original, expanded, foreground;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    int update(ViewGroup shelf, View bg, int width, boolean right) {
        float dp = bg.getResources().getDisplayMetrics().density;
        ViewGroup icons = null;
        for (int i = 0; i < shelf.getChildCount(); i++) {
            View v = shelf.getChildAt(i);
            if (v instanceof ViewGroup && v.getClass().getName().endsWith("NotificationShelfIconContainer"))
                icons = (ViewGroup)v;
        }
        int visible = 0;
        if (icons != null) for (int i = 0; i < icons.getChildCount(); i++) {
            View icon = icons.getChildAt(i);
            if (icon.getVisibility() == View.VISIBLE && icon.getAlpha() > .5f) visible++;
        }
        if (visible != 1 || Math.abs(width - bg.getHeight()) > 2 * dp || right) {
            clear();
            return 0;
        }
        int extra = Math.round(46 * dp);
        if (background != bg || width != original) {
            clear();
            original = width;
            expanded = width + extra;
            background = bg;
            int color = 0xffeeeeee;
            try { color = getIntField(icons, "mThemedTextColorPrimary"); }
            catch (Throwable ignored) {}
            foreground = color | 0xff000000;
            setBounds(0, 0, expanded, bg.getHeight());
            bg.getOverlay().add(this);
        }
        return extra;
    }

    void clear() {
        if (background == null) return;
        background.getOverlay().remove(this);
        background.invalidate();
        background = null;
    }

    @Override public void draw(Canvas c) {
        float cy = getBounds().centerY();
        paint.setColor(surface != 0 ? surface : android.graphics.Color.red(foreground) > 128 ? 0xff14201e : 0xffe6efec);
        c.drawRoundRect(0, 0, expanded, cy * 2, cy, cy, paint);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
