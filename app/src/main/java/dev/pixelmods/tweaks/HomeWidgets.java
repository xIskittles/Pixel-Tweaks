package dev.pixelmods.tweaks;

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

    private static void fitLanguages(ViewGroup search) {
        for (int j = 0; j < search.getChildCount(); j++) {
            if (!(search.getChildAt(j) instanceof TextView text)) continue;
            String id = name(text);
            if (!id.equals("translate_from") && !id.equals("translate_to")) continue;
            float dp = text.getResources().getDisplayMetrics().density;
            if (text.getPaddingLeft() != 0 || text.getPaddingRight() != 0)
                text.setPadding(0, text.getPaddingTop(), 0, text.getPaddingBottom());
            if (text.getTextSize() > 14 * dp)
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 14 * dp);
            String value = text.getText().toString();
            String language = value.toLowerCase(java.util.Locale.ROOT);
            if (language.contains("английск")) text.setText("Англ.");
            else if (language.contains("русск")) text.setText("Рус.");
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

    static void actions(ViewGroup host) {
        ViewGroup row = find(host, "quick_action_single_row");
        if (row == null || row.getWidth() < 310 * host.getResources().getDisplayMetrics().density) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof ViewGroup box) || box.getChildCount() == 0) continue;
            String id = name(box);
            if (i == 0) {
                ViewGroup search = find(box, "button_search");
                if (search != null) {
                    if (box.getOutlineProvider() != PILL) box.setOutlineProvider(PILL);
                    if (!box.getClipToOutline()) box.setClipToOutline(true);
                    fitLanguages(search);
                }
            }
            if (!id.equals("button_mic_container") && !id.equals("button_camera_container")
                    && !id.equals("button_conversation_container")) continue;
            View button = box.getChildAt(0);
            if (box.getOutlineProvider() != CIRCLE) box.setOutlineProvider(CIRCLE);
            if (!box.getClipToOutline()) box.setClipToOutline(true);
            if (box.getVisibility() != View.VISIBLE) box.setVisibility(View.VISIBLE);
            if (button.getOutlineProvider() != CIRCLE) button.setOutlineProvider(CIRCLE);
            if (!button.getClipToOutline()) button.setClipToOutline(true);
        }
    }
}
