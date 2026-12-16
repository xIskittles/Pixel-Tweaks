package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.util.IdentityHashMap;
import static de.robv.android.xposed.XposedHelpers.getObjectField;

/** Keep the system row and its gesture handling. Never copy notification text. */
final class ViewedCard extends Drawable {
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final IdentityHashMap<View, Float> hidden = new IdentityHashMap<>();
    private ViewGroup row;
    private ImageView icon;
    private String name, title;
    private float dp;

    void show(ViewGroup target, int height, float scale) {
        if (row != target) {
            clear();
            row = target;
            row.getOverlay().add(this);
        }
        dp = scale;
        ImageView next = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            String type = child.getClass().getName();
            if (!type.endsWith(".NotificationContentView") && !type.endsWith(".NotificationChildrenContainer")) continue;
            if (child.getVisibility() == View.VISIBLE && next == null)
                next = visibleIcon(child);
            if (!hidden.containsKey(child) || child.getTransitionAlpha() != 0)
                hidden.put(child, child.getTransitionAlpha());
            if (child.getTransitionAlpha() != 0) child.setTransitionAlpha(0);
        }
        String app = (String)getObjectField(row, "mAppName");
        if (app == null) app = "";
        if (next != icon || !app.equals(name) || getBounds().height() != height
                || getBounds().width() != row.getWidth()) {
            icon = next;
            name = app;
            paint.setTextSize(14 * dp);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            title = TextUtils.ellipsize(app, paint, Math.max(0, row.getWidth() - 96 * dp),
                    TextUtils.TruncateAt.END).toString();
            setBounds(0, 0, row.getWidth(), height);
            invalidateSelf();
        }
    }

    private static ImageView visibleIcon(View v) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0) return null;
        if (v.getId() == android.R.id.icon && v instanceof ImageView image) return image;
        if (v instanceof ViewGroup group) for (int i=0; i<group.getChildCount(); i++) {
            ImageView image = visibleIcon(group.getChildAt(i));
            if (image != null) return image;
        }
        return null;
    }

    void clear() {
        if (row == null) return;
        row.getOverlay().remove(this);
        hidden.forEach((v, alpha) -> { if (v.getTransitionAlpha() == 0) v.setTransitionAlpha(alpha); });
        hidden.clear();
        row = null;
        icon = null;
        name = null;
    }

    @Override public void draw(Canvas canvas) {
        float cy = getBounds().exactCenterY();
        float left = 20 * dp;
        if (icon != null && icon.getWidth() > 0 && icon.getHeight() > 0) {
            int save = canvas.save();
            canvas.translate(16 * dp, cy - 20 * dp);
            canvas.scale(40 * dp / icon.getWidth(), 40 * dp / icon.getHeight());
            icon.draw(canvas);
            canvas.restoreToCount(save);
            left = 72 * dp;
        }
        paint.setColor(0xffe6eeeb);
        paint.setTextSize(14 * dp);
        canvas.drawText(title, left, cy - 2 * dp, paint);
        paint.setColor(0xffb5c5c0);
        paint.setTextSize(13 * dp);
        canvas.drawText("Просмотрено", left, cy + 16 * dp, paint);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
