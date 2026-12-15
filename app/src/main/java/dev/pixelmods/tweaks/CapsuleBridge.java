package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

/** Cover the short interval when SystemUI fades the shelf before attaching AOD icons.
 * Use only live system icon views, never copies of notification contents. */
final class CapsuleBridge extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final View[] items = new View[3];
    private View host, hiddenShelf;
    private float originalAlpha;
    private float dp, progress;
    private int count, opacity;

    void clear() {
        if (host != null) host.getOverlay().remove(this);
        host = null;
        if (hiddenShelf != null && hiddenShelf.getTransitionAlpha() == 0)
            hiddenShelf.setTransitionAlpha(originalAlpha);
        hiddenShelf = null;
        java.util.Arrays.fill(items, null);
        count = 0;
    }

    private void collect(ViewGroup group) {
        if (group == null) return;
        for (int i = 0; i < group.getChildCount() && count < items.length; i++) {
            View icon = group.getChildAt(i);
            if (icon.getVisibility() == View.VISIBLE && icon.getWidth() > 0 && icon.getHeight() > 0
                    && icon.getAlpha() > .01f) items[count++] = icon;
        }
    }

    void update(View root, View pill, ViewGroup shelf, ViewGroup ambient, float top, float doze, float missing) {
        if (host != root || hiddenShelf != pill) clear();
        count = 0;
        collect(ambient);
        if (count == 0) collect(shelf);
        if (count == 0) { clear(); return; }
        if (hiddenShelf == null) {
            hiddenShelf = pill;
            originalAlpha = pill.getTransitionAlpha();
        }
        if (pill.getTransitionAlpha() != 0) pill.setTransitionAlpha(0);
        dp = root.getResources().getDisplayMetrics().density;
        progress = doze;
        opacity = Math.round(255 * missing);
        float x = root.getWidth() * .5f + ambient.getTranslationX();
        float y = top + (24 - 2 * doze) * dp + ambient.getTranslationY();
        float w = (count == 1 ? 47 - 3 * doze : 11 + 12 * count) * dp;
        float h = (24 - 5 * doze) * dp;
        setBounds(Math.round(x-w), Math.round(y-h), Math.round(x+w), Math.round(y+h));
        if (host == null) {
            host = root;
            root.getOverlay().add(this);
        }
        invalidateSelf();
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        float r = b.height() / 2f;
        int layer = c.saveLayerAlpha(b.left, b.top, b.right, b.bottom, opacity);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff14201e);
        paint.setAlpha(Math.round(255 * (1 - progress)));
        c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp);
        paint.setColor(Color.WHITE);
        paint.setAlpha(Math.round(85 * progress));
        c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, paint);
        for (int i = 0; i < count; i++) {
            View v = items[i];
            int save = c.save();
            c.translate(b.exactCenterX() + (i - (count - 1) * .5f) * 24 * dp - v.getWidth() * .5f,
                    b.exactCenterY() - v.getHeight() * .5f);
            v.draw(c);
            c.restoreToCount(save);
        }
        c.restoreToCount(layer);
    }
    @Override public void setAlpha(int value) { opacity = value; }
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
