package dev.pixelmods.tweaks;

import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Match the two rounded bands of Pixel's 16.21 x 12 Wi-Fi glyph. */
final class WifiOutline {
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
            canvas.scale(w/16.21f,h/12f);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            band(canvas,paint,1.26f,3.54f,1.26f,6.85f);
            band(canvas,paint,3.87f,6.82f,5.75f,4.23f);
            canvas.drawCircle(8.105f,10.5f,1.5f,paint);
            cached=image;
        }
        return new BitmapDrawable(res,cached);
    }

    private static void band(Canvas canvas, Paint p, float x, float y, float top, float halfWidth) {
        Path center=new Path();
        center.moveTo(x,y);
        float controlY=y+(top-y)*4f/3f;
        center.cubicTo(x+halfWidth*.58f,controlY,16.21f-x-halfWidth*.58f,controlY,16.21f-x,y);
        Path ring=new Path(), inner=new Path();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.52f);
        p.getFillPath(center,ring);
        p.setStrokeWidth(.99f);
        p.getFillPath(center,inner);
        ring.addPath(inner);
        ring.setFillType(Path.FillType.EVEN_ODD);
        p.setStyle(Paint.Style.FILL);
        canvas.drawPath(ring,p);
    }
}
