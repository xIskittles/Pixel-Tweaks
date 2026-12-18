package dev.pixelmods.tweaks;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class WeatherWidget {
    static void install() {
        XposedBridge.hookAllMethods(AppWidgetHostView.class, "onLayout", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                AppWidgetHostView host = (AppWidgetHostView)param.thisObject;
                AppWidgetProviderInfo info = host.getAppWidgetInfo();
                if (info == null || info.provider == null) return;
                if (host.getClass().getName().endsWith(".CommunalAppWidgetHostView"))
                    LockGlass.widget(host, info.provider.getPackageName());
                switch (info.provider.getPackageName()) {
                    case "com.google.android.apps.weather" -> fitTemperatures(host);
                    case "com.appslab.materialyou.widgetspro" -> {
                        HomeWidgets.weekdays(host);
                        WidgetActions.bind(host, info.provider.getClassName());
                    }
                    case "com.google.android.calendar" -> HomeWidgets.weekdays(host);
                    case "com.google.android.apps.translate" -> HomeWidgets.actions(host);
                }
            }
        });
    }

    private static void fitTemperatures(View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) fitTemperatures(group.getChildAt(i));
            return;
        }
        if (!(view instanceof TextView text)) return;
        CharSequence value = text.getText();
        if (android.text.TextUtils.indexOf(value, '\u00b0') < 0) return;

        // Preserve the weather provider's typography and the actual temperature.
        if (value.toString().startsWith("Ощущается как ")) {
            android.text.SpannableStringBuilder shortened = new android.text.SpannableStringBuilder(value);
            shortened.delete("Ощущается ".length(), "Ощущается как ".length());
            text.setText(shortened);
        }

        // Let TextView remeasure signed values after RemoteViews updates and resizes.
        if (text.getAutoSizeTextType() != TextView.AUTO_SIZE_TEXT_TYPE_NONE) return;
        int max = Math.round(text.getTextSize());
        int min = Math.round(9 * text.getResources().getDisplayMetrics().density);
        if (max > min)
            text.setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_PX);
    }
}
