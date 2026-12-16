package dev.pixelmods.tweaks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;


/** Fixed keyguard surface. The native shelf takes over during expansion. */
final class SingleNotice extends Drawable {
    private View background;
    private int surface;

    void setSurface(int color) {
        if (surface == color) return;
        surface = color;
        invalidateSelf();
    }

    static int widthDp(int icons) {
        return 24 + 22 * Math.max(1, icons);
    }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ViewOutlineProvider previous;
    private boolean wasClipped;
    private final ViewOutlineProvider outline = new ViewOutlineProvider() {
        @Override public void getOutline(View view, android.graphics.Outline target) {
            target.setRoundRect(getBounds(), getBounds().height() / 2f);
        }
    };

    int update(View bg, boolean right, int widthDp) {
        int width = Math.min(bg.getWidth(), Math.round(widthDp * bg.getResources().getDisplayMetrics().density));
        int left = right ? bg.getWidth() - width : 0;
        if (background == bg && getBounds().left == left && getBounds().width() == width
                && getBounds().height() == bg.getHeight()) return width;
        clear();
        background = bg;
        previous = bg.getOutlineProvider();
        wasClipped = bg.getClipToOutline();
        setBounds(left, 0, left + width, bg.getHeight());
        bg.setOutlineProvider(outline);
        bg.setClipToOutline(true);
        bg.getOverlay().add(this);
        return width;
    }

    void clear() {
        if (background == null) return;
        background.getOverlay().remove(this);
        if (background.getOutlineProvider() == outline) {
            background.setOutlineProvider(previous);
            background.setClipToOutline(wasClipped);
        }
        background.invalidate();
        background = null;
        previous = null;
    }

    @Override public void draw(Canvas c) {
        float cy = getBounds().centerY();
        paint.setColor(surface != 0 ? surface : 0xff14201e);
        c.drawRoundRect(getBounds().left, 0, getBounds().right, cy * 2, cy, cy, paint);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
