package dev.pixelmods.tweaks;

import android.appwidget.AppWidgetHostView;
import android.content.Intent;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.lang.ref.WeakReference;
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

    private static final String SOUND = "com.oceanwing.soundcore";
    private static final String CALENDAR = "com.google.android.calendar";
    private static WeakReference<AppWidgetHostView> soundHost, calendarHost;

    static void install(ClassLoader cl) {
        Class<?> launcher = findClassIfExists("com.android.launcher3.Launcher", cl);
        if (launcher != null) XposedBridge.hookAllMethods(launcher, "getFirstHomeElementForAppClose",
                new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.args.length != 3 || !android.os.Process.myUserHandle().equals(p.args[2])) return;
                WeakReference<AppWidgetHostView> ref = SOUND.equals(p.args[1]) ? soundHost :
                        CALENDAR.equals(p.args[1]) ? calendarHost : null;
                AppWidgetHostView target = ref == null ? null : ref.get();
                if (target == null || !target.isAttachedToWindow() || !target.isShown()) return;
                android.graphics.Rect visible = new android.graphics.Rect();
                if (target.getGlobalVisibleRect(visible) && visible.width() > target.getWidth() / 2)
                    p.setResult(target);
            }
        });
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
        private final AppWidgetHostView widget;
        private AudioDeviceCallback callback;

        private void refreshAudio(AudioManager manager) {
            for (AudioDeviceInfo d : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (d.getType() != AudioDeviceInfo.TYPE_BLUETOOTH_A2DP &&
                        d.getType() != AudioDeviceInfo.TYPE_BLUETOOTH_SCO &&
                        d.getType() != AudioDeviceInfo.TYPE_BLE_HEADSET) continue;
                if (String.valueOf(d.getProductName()).toLowerCase(java.util.Locale.ROOT).contains("liberty 5")) {
                    setVisibility(VISIBLE);
                    return;
                }
            }
            setVisibility(INVISIBLE);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!buds) { calendarHost = new WeakReference<>(widget); return; }
            soundHost = new WeakReference<>(widget);
            AudioManager audio = getContext().getSystemService(AudioManager.class);
            callback = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) { refreshAudio(audio); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) { refreshAudio(audio); }
            };
            audio.registerAudioDeviceCallback(callback, null);
            refreshAudio(audio);
        }

        @Override protected void onDetachedFromWindow() {
            if (callback != null) {
                getContext().getSystemService(AudioManager.class).unregisterAudioDeviceCallback(callback);
                callback = null;
            }
            super.onDetachedFromWindow();
        }

        private android.os.Bundle launchOptions() {
            try {
                Object launcher = getObjectField(widget, "mActivityContext");
                Object wrapper = callMethod(launcher, "getActivityLaunchOptions", widget, widget.getTag());
                return ((android.app.ActivityOptions)getObjectField(wrapper, "options")).toBundle();
            } catch (RuntimeException | LinkageError incompatible) {
                return android.app.ActivityOptions.makeScaleUpAnimation(widget, 0, 0,
                        widget.getWidth(), widget.getHeight()).toBundle();
            }
        }

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private void updatePalette() {
            if (!buds) return;
            boolean night=getResources().getConfiguration().isNightModeActive();
            paint.setColor(getResources().getColor(night ? android.R.color.system_accent1_100
                    : android.R.color.system_accent1_900, null));
            GradientDrawable circle=new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(HomeWidgets.actionColor(this));
            int inset=Math.round(6*getResources().getDisplayMetrics().density);
            setBackground(new android.graphics.drawable.InsetDrawable(
                    new RippleDrawable(ColorStateList.valueOf(night ? 0x33ffffff : 0x22000000),circle,null),inset));
            invalidate();
        }

        @Override protected void onConfigurationChanged(android.content.res.Configuration config) {
            super.onConfigurationChanged(config);
            updatePalette();
        }

        Launch(AppWidgetHostView host, boolean buds) {
            super(host.getContext());
            this.buds = buds;
            widget = host;
            setContentDescription(buds ? "Открыть Soundcore" : "Открыть Календарь");
            if (buds) {
                updatePalette();
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(1.9f * getResources().getDisplayMetrics().density);
            }
            setOnClickListener(v -> {
                String pkg = buds ? SOUND : CALENDAR;
                Intent intent = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
                if (intent == null) { host.getChildAt(0).performClick(); return; }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                try {
                    getContext().startActivity(intent, launchOptions());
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
