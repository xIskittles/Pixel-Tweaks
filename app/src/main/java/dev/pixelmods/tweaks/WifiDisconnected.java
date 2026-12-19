package dev.pixelmods.tweaks;

import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Keep the stock Pixel bands and mark the absence of an access point. */
final class WifiDisconnected {
    private static Bitmap cached;

    static synchronized Drawable create(Resources res, Drawable stock) {
        int w=stock.getIntrinsicWidth(), h=stock.getIntrinsicHeight();
        if (w<=0 || h<=0) return stock;
        // The large QS tile draws at almost twice the intrinsic dimensions.
        w*=3;
        h*=3;
        if (cached==null || cached.getWidth()!=w || cached.getHeight()!=h) {
            Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            image.setDensity(res.getDisplayMetrics().densityDpi*3);
            Canvas canvas=new Canvas(image);
            int full=res.getIdentifier("ic_wifi_3","drawable","com.android.systemui");
            if (full==0) return stock;
            Drawable signal=res.getDrawable(full,null).mutate();
            signal.setBounds(0,0,w,h);
            signal.setTint(Color.WHITE);
            signal.draw(canvas);

            // Match the rounded 1.5-unit stroke of the Pixel connectivity badge.
            canvas.scale(w/16.21f,h/12f);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setBlendMode(BlendMode.CLEAR);
            canvas.drawCircle(13.79f,9.60f,3.54f,paint);
            paint.setBlendMode(BlendMode.SRC_OVER);
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(1.5f);
            canvas.drawLine(12.25f,8.06f,15.33f,11.14f,paint);
            canvas.drawLine(12.25f,11.14f,15.33f,8.06f,paint);
            cached=image;
        }
        return new BitmapDrawable(res,cached);
    }
}
