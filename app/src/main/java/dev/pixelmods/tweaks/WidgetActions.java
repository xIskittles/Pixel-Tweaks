package dev.pixelmods.tweaks;

import android.appwidget.AppWidgetHostView;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.MotionEvent;
import android.view.View;
import android.widget.RelativeLayout;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class WidgetActions {
    private static final String BASE = "com.appslab.materialyou.widgetspro.componants.";
    private static final String MONTH = BASE + "calender.CalendarWidgetProviderR";
    private static final String BUDS = BASE + "earbuds.EarBudsBatteryR";

    static void install(ClassLoader cl) {
        Class<?> host = findClassIfExists("com.android.launcher3.widget.LauncherAppWidgetHostView", cl);
        if (host == null || findFieldIfExists(host, "mIsScrollable") == null) return;
        // The month is a GridView even when the entire month fits. Let Launcher
        // keep its normal gesture arbitration and long-press handling.
        XposedBridge.hookAllMethods(host, "onInterceptTouchEvent", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!(p.args[0] instanceof MotionEvent e) || e.getActionMasked() != MotionEvent.ACTION_DOWN) return;
                AppWidgetHostView v = (AppWidgetHostView)p.thisObject;
                var info = v.getAppWidgetInfo();
                if (info != null && MONTH.equals(info.provider.getClassName()))
                    setBooleanField(v, "mIsScrollable", false);
            }
        });
    }

    static void bind(AppWidgetHostView host, String provider) {
        boolean buds = BUDS.equals(provider);
        if ((!buds && !MONTH.equals(provider)) || host.getChildCount() != 1
                || !(host.getChildAt(0) instanceof RelativeLayout root)) return;
        if (root.getChildAt(root.getChildCount()-1) instanceof Launch) return;
        root.post(() -> {
            if (root.getParent() != host || !root.isAttachedToWindow()) return;
            for (int i=0;i<root.getChildCount();i++) if (root.getChildAt(i) instanceof Launch) return;
            int side = buds ? Math.round(44 * host.getResources().getDisplayMetrics().density) : -1;
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(side, side);
            lp.addRule(RelativeLayout.CENTER_IN_PARENT);
            root.addView(new Launch(host, buds), lp);
        });
    }

    private static final class Launch extends View {
        private final boolean buds;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Launch(AppWidgetHostView host, boolean buds) {
            super(host.getContext());
            this.buds = buds;
            setContentDescription(buds ? "Открыть Soundcore" : "Открыть Календарь");
            if (buds) {
                paint.setColor(getResources().getColor(android.R.color.system_accent1_200, null));
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(1.9f * getResources().getDisplayMetrics().density);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor((paint.getColor() & 0xffffff) | 0x35000000);
                int inset = Math.round(6 * getResources().getDisplayMetrics().density);
                setBackground(new android.graphics.drawable.InsetDrawable(
                        new RippleDrawable(ColorStateList.valueOf(0x44ffffff), circle, null), inset));
            }
            setOnClickListener(v -> {
                String pkg = buds ? "com.oceanwing.soundcore" : "com.google.android.calendar";
                Intent intent = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
                if (intent == null) { host.getChildAt(0).performClick(); return; }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                try {
                    getContext().startActivity(intent, android.app.ActivityOptions.makeScaleUpAnimation(
                            host, 0, 0, host.getWidth(), host.getHeight()).toBundle());
                } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                    host.getChildAt(0).performClick();
                }
            });
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!buds) return;
            float m = getWidth() / 2f, d = m * .23f;
            canvas.drawLine(m-d,m+d,m+d,m-d,paint);
            canvas.drawLine(m-d*.55f,m-d,m+d,m-d,paint);
            canvas.drawLine(m+d,m-d,m+d,m+d*.55f,paint);
        }
    }
}
