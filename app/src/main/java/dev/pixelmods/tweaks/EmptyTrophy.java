package dev.pixelmods.tweaks;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.findClassIfExists;

final class EmptyTrophy extends Drawable {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cup = new Path();

    private EmptyTrophy(TextView label, int side) {
        setBounds(0, 0, side, side);
        ink.setColor(label.getContext().getColor(android.R.color.system_accent1_100));
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        cup.moveTo(11, 7);
        cup.lineTo(37, 7);
        cup.cubicTo(37, 22, 33, 30, 24, 30);
        cup.cubicTo(15, 30, 11, 22, 11, 7);
        cup.close();
    }

    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width()/48f, getBounds().height()/48f);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(3.6f);
        canvas.drawArc(4, -2, 28, 24, 90, 90, false, ink);
        canvas.drawArc(20, -2, 44, 24, 0, 90, false, ink);
        canvas.drawLine(4, 11, 13, 11, ink);
        canvas.drawLine(35, 11, 44, 11, ink);
        canvas.drawLine(24, 29, 24, 39, ink);
        ink.setStyle(Paint.Style.FILL);
        canvas.drawPath(cup, ink);
        canvas.drawRoundRect(14, 38, 34, 43, 2.5f, 2.5f, ink);
        canvas.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha) { ink.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { ink.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    static void install(ClassLoader cl) {
        Class<?> empty = findClassIfExists(
                "com.android.systemui.statusbar.notification.emptyshade.ui.view.EmptyShadeView", cl);
        if (empty == null) return;
        XposedBridge.hookAllConstructors(empty, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                ((View)p.thisObject).addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                    int id = v.getResources().getIdentifier("no_notifications", "id", "com.android.systemui");
                    if (!(v.findViewById(id) instanceof TextView text)) return;
                    Drawable top = text.getCompoundDrawables()[1];
                    String message = text.getText().toString().trim();
                    boolean normal = message.equalsIgnoreCase("Уведомлений нет")
                            || message.equalsIgnoreCase("Нет уведомлений")
                            || message.equalsIgnoreCase("No notifications");
                    if (normal && (top == null || top instanceof EmptyTrophy)) {
                        Matrix lift = new Matrix();
                        lift.setTranslate(0, -16 * v.getResources().getDisplayMetrics().density);
                        v.setAnimationMatrix(lift);
                    } else if (top instanceof EmptyTrophy) v.setAnimationMatrix(null);
                    if (normal && (top == null || top instanceof EmptyTrophy)) {
                        float dp=text.getResources().getDisplayMetrics().density;
                        int lines=text.getLayout()==null ? text.getLineHeight() : text.getLayout().getHeight();
                        int spare=text.getHeight()-text.getPaddingTop()-text.getPaddingBottom()-lines
                                -Math.round(2*dp);
                        int gap=Math.min(Math.round(12*dp),Math.max(0,spare/7));
                        int side=Math.min(Math.round(44*dp),spare-gap);
                        if(side>=Math.round(16*dp)) {
                            if(text.getCompoundDrawablePadding()!=gap) text.setCompoundDrawablePadding(gap);
                            if(top==null || top.getBounds().height()!=side)
                                text.setCompoundDrawables(null,new EmptyTrophy(text,side),null,null);
                        } else if(top!=null) text.setCompoundDrawables(null,null,null,null);
                    } else if (top instanceof EmptyTrophy) {
                        text.setCompoundDrawables(null, null, null, null);
                    }
                });
            }
        });
    }
}
