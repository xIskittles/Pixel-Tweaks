package dev.pixelmods.tweaks;

import android.appwidget.AppWidgetHostView;
import android.widget.RemoteViews;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.TextView;

final class HomeWidgets {
    private static final String[] DAYS = {"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};
    private static final ViewOutlineProvider PILL = new ViewOutlineProvider() {
        @Override public void getOutline(View v, Outline o) {
            o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f);
        }
    };
    private static final ViewOutlineProvider CIRCLE = new ViewOutlineProvider() {
        @Override public void getOutline(View v, Outline o) {
            int side = Math.min(v.getWidth(), v.getHeight());
            int x = (v.getWidth() - side) / 2, y = (v.getHeight() - side) / 2;
            o.setOval(x, y, x + side, y + side);
        }
    };

    private static String name(View v) {
        if (v.getId() <= 0) return "";
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (android.content.res.Resources.NotFoundException e) { return ""; }
    }

    private static ViewGroup find(ViewGroup group, String key) {
        if (key.equals(name(group))) return group;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!(group.getChildAt(i) instanceof ViewGroup child)) continue;
            ViewGroup match = find(child, key);
            if (match != null) return match;
        }
        return null;
    }

    private static final String PAIR = "pt.translate.pair";

    // The short layout omits the source. Read both labels from the same
    // provider update without changing the displayed layout or its intents.
    private static String[] languages(AppWidgetHostView host, RemoteViews update) {
        if (!(getObjectField(update, "mSizedRemoteViews") instanceof java.util.List<?> sizes)) return null;
        RemoteViews largest = null;
        float area = 0;
        for (Object item : sizes) {
            if (item instanceof RemoteViews rv && getObjectField(rv, "mIdealSize") instanceof android.util.SizeF size
                    && size.getWidth() * size.getHeight() > area) {
                area = size.getWidth() * size.getHeight();
                largest = rv;
            }
        }
        if (largest == null || !(largest.apply(host.getContext(), host) instanceof ViewGroup root)) return null;
        ViewGroup search = find(root, "button_search");
        if (search == null) return null;
        String[] result = {"", ""};
        for (int i = 0; i < search.getChildCount(); i++) {
            if (!(search.getChildAt(i) instanceof TextView t)) continue;
            switch (name(t)) {
                case "translate_from" -> result[0] = t.getText().toString().trim();
                case "translate_to" -> result[1] = t.getText().toString().trim();
            }
        }
        return result[0].isEmpty() || result[1].isEmpty() ? null : result;
    }

    static void install(ClassLoader cl) {
        WidgetActions.install(cl);
        XposedBridge.hookAllMethods(AppWidgetHostView.class, "updateAppWidget", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                AppWidgetHostView host = (AppWidgetHostView)param.thisObject;
                if (host.getAppWidgetInfo() == null || param.args.length == 0
                        || !host.getAppWidgetInfo().provider.getClassName().equals(
                                "com.google.android.apps.translate.appwidget.QuickActionsAppWidgetProvider")) return;
                removeAdditionalInstanceField(host, PAIR);
                if (!(param.args[0] instanceof RemoteViews update)) return;
                try {
                    String[] pair = languages(host, update);
                    if (pair != null) setAdditionalInstanceField(host, PAIR, pair);
                } catch (RuntimeException | LinkageError ignored) {
                    // Android may change the private size list. Retain the native labels.
                }
            }
        });
        Class<?> bg = findClassIfExists(
                "com.android.quickstep.views.FloatingWidgetBackgroundView", cl);
        if (bg == null) return;
        XposedBridge.hookAllMethods(bg, "getOutlineRadius",
                new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!(param.args[0] instanceof AppWidgetHostView host)
                        || host.getAppWidgetInfo() == null || !(param.getResult() instanceof Float radius)
                        || !"com.google.android.apps.translate".equals(
                                host.getAppWidgetInfo().provider.getPackageName())) return;
                param.setResult(Math.max(radius, 24f * host.getResources().getDisplayMetrics().density));
            }
        });
    }

    static void weekdays(ViewGroup host) {
        ViewGroup header = find(host, "week_header");
        if (header == null || header.getChildCount() != 7) return;
        // Calendar reuses the same seven resource IDs for different week starts.
        int monday = -1;
        for (int i = 0; i < 7; i++) {
            if (!(header.getChildAt(i) instanceof TextView text)) return;
            String value = text.getText().toString().trim();
            if (value.equalsIgnoreCase("Пн") || value.equalsIgnoreCase("M") ||
                    value.equalsIgnoreCase("Mon") || value.equalsIgnoreCase("П")) monday = i;
        }
        if (monday < 0) return;
        for (int i = 0; i < 7; i++) {
            TextView label = (TextView)header.getChildAt(i);
            String day = DAYS[(i + 7 - monday) % 7];
            if (!day.contentEquals(label.getText())) label.setText(day);
        }
    }

    private static void fitLanguages(ViewGroup search, ViewGroup host) {
        String[] pair = (String[])getAdditionalInstanceField(host, PAIR);
        for (int j = 0; j < search.getChildCount(); j++) {
            if (!(search.getChildAt(j) instanceof TextView text)) continue;
            String id = name(text);
            if (!id.equals("translate_from") && !id.equals("translate_to")) continue;
            float dp = text.getResources().getDisplayMetrics().density;
            if (text.getPaddingLeft() != 0 || text.getPaddingRight() != 0)
                text.setPadding(0, text.getPaddingTop(), 0, text.getPaddingBottom());
            if (text.getTextSize() > 14 * dp)
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14 * dp);
            String raw = pair == null ? text.getText().toString() : pair[id.equals("translate_from") ? 0 : 1];
            String label = LanguageLabel.compact(raw, pair == null ? raw : pair[id.equals("translate_from") ? 1 : 0]);
            if (!label.contentEquals(text.getText())) text.setText(label);
            if (pair != null && !raw.contentEquals(String.valueOf(text.getContentDescription())))
                text.setContentDescription(raw);
            int room = text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
            float measured = text.getPaint().measureText(label) / text.getTextScaleX();
            float scale = room > 0 && measured > room - 3 ? (room - 3f) / measured : 1f;
            if (scale > 0 && Math.abs(text.getTextScaleX() - scale) > .001f) text.setTextScaleX(scale);
            // The first label includes the Translate logo as a compound drawable.
            float weight = id.equals("translate_from") ? 1.65f : 1f;
            if (text.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams lp
                    && (lp.width != 0 || lp.weight != weight)) {
                lp.width = 0;
                lp.weight = weight;
                text.setLayoutParams(lp);
                text.setGravity(android.view.Gravity.CENTER);
                text.setSingleLine(true);
                text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
        }
    }

    // RemoteViews can leave the action containers transparent. Draw behind
    // the ImageButton so its native ripple and click target stay intact.
    private static final class ActionSurface extends android.graphics.drawable.ColorDrawable {
        ActionSurface(int color) { super(color); }
    }

    static int actionColor(View box) {
        boolean night=box.getResources().getConfiguration().isNightModeActive();
        return box.getResources().getColor(night ? android.R.color.system_accent2_600
                : android.R.color.system_accent2_100, null);
    }

    private static void actionSurface(View box) {
        int color=actionColor(box);
        if (box.getBackground() instanceof ActionSurface surface) {
            if (surface.getColor() != color) surface.setColor(color);
        } else {
            box.setBackground(new ActionSurface(color));
        }
    }

    static void actions(ViewGroup host) {
        ViewGroup row = find(host, "quick_action_single_row");
        if (row == null || row.getWidth() < 310 * host.getResources().getDisplayMetrics().density) return;
        // The compact Translate layout centres a fixed-height background inside the cell.
        // WorkspaceLabels already applies the icon inset to the host.
        float density = host.getResources().getDisplayMetrics().density;
        if (row.getParent() instanceof View background && background.getId() == android.R.id.background
                && background.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams lp
                && host.getHeight() <= 110 * density && host.getHeight() >= 82 * density) {
            if (lp.height != ViewGroup.LayoutParams.MATCH_PARENT || lp.topMargin != 0 || lp.bottomMargin != 0) {
                lp.gravity = android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL;
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.topMargin = 0;
                lp.bottomMargin = 0;
                background.setLayoutParams(lp);
            }
            if (row.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams line
                    && line.gravity != android.view.Gravity.CENTER) {
                line.gravity = android.view.Gravity.CENTER;
                row.setLayoutParams(line);
            }
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof ViewGroup box) || box.getChildCount() == 0) continue;
            String id = name(box);
            if (i == 0) {
                ViewGroup search = find(box, "button_search");
                if (search != null) {
                    if (box.getOutlineProvider() != PILL) box.setOutlineProvider(PILL);
                    if (!box.getClipToOutline()) box.setClipToOutline(true);
                    fitLanguages(search, host);
                }
            }
            if (!id.equals("button_mic_container") && !id.equals("button_camera_container")
                    && !id.equals("button_conversation_container")) continue;
            View button = box.getChildAt(0);
            actionSurface(box);
            if (box.getOutlineProvider() != CIRCLE) box.setOutlineProvider(CIRCLE);
            if (!box.getClipToOutline()) box.setClipToOutline(true);
            if (box.getVisibility() != View.VISIBLE) box.setVisibility(View.VISIBLE);
            if (button.getOutlineProvider() != CIRCLE) button.setOutlineProvider(CIRCLE);
            if (!button.getClipToOutline()) button.setClipToOutline(true);
        }
    }
}
