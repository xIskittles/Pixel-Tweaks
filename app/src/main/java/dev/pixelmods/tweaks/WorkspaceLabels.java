package dev.pixelmods.tweaks;

import android.graphics.Point;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

/** Leave Launcher in charge of each cell's origin, the dock and widget spans. */
final class WorkspaceLabels {
    static void install(ClassLoader cl) {
        Class<?> grid = findClassIfExists("com.android.launcher3.ShortcutAndWidgetContainer", cl);
        Class<?> bubble = findClassIfExists("com.android.launcher3.views.DoubleShadowBubbleTextView", cl);
        if (grid == null || bubble == null) return;
        XposedBridge.hookAllMethods(grid, "measureChild", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.args.length != 1 || !(p.args[0] instanceof View cell)) return;
                if (getIntField(p.thisObject, "mContainerType") != 0) return;
                if (cell instanceof android.appwidget.AppWidgetHostView) {
                    int height = getIntField(p.thisObject, "mCellHeight");
                    Point gap = (Point)getObjectField(p.thisObject, "mBorderSpace");
                    Object profile = callMethod(getObjectField(p.thisObject, "mActivity"), "getDeviceProfile");
                    int size = getIntField(getObjectField(profile, "mWorkspaceProfile"), "iconSizePx");
                    float font = getFloatField(getObjectField(profile, "mAllAppsProfile"), "iconTextSizePx");
                    // Match the visible text baseline plus descenders, preserving the row pitch.
                    int extra = Math.min(gap.y, Math.round(size + 1.18f * font) - height);
                    if (extra <= 0 || cell.getMeasuredHeight() <= 0) return;
                    int h = cell.getMeasuredHeight() + extra;
                    cell.getLayoutParams().height = h;
                    cell.measure(View.MeasureSpec.makeMeasureSpec(cell.getMeasuredWidth(), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                    return;
                }
                boolean folder = cell.getClass().getName().endsWith(".folder.FolderIcon");
                TextView label;
                if (folder) {
                    int id = cell.getResources().getIdentifier("folder_icon_name", "id",
                            cell.getContext().getPackageName());
                    label = cell.findViewById(id);
                } else if (bubble.isInstance(cell)) label = (TextView)cell;
                else return;
                if (label == null) return;
                int height = getIntField(p.thisObject, "mCellHeight");
                Point gap = (Point)getObjectField(p.thisObject, "mBorderSpace");
                float dp = label.getResources().getDisplayMetrics().density;
                Object profile = callMethod(getObjectField(p.thisObject, "mActivity"), "getDeviceProfile");
                int size = folder ? getIntField(getObjectField(profile, "mWorkspaceProfile"), "iconSizePx") : getIntField(label, "mIconSize");
                float font = getFloatField(getObjectField(profile, "mAllAppsProfile"), "iconTextSizePx");
                if (size + label.getLineHeight() + Math.round(5 * dp) <= height && !folder) return;
                int budget = height + Math.max(0, gap.y - Math.round(dp));
                label.setIncludeFontPadding(false);
                if (label.getTextSize() != font) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, font);
                if (label.getMaxLines() != 1) label.setMaxLines(1);
                int space = Math.max(0, Math.min(Math.round(dp), budget - size - label.getLineHeight()));
                if (folder && label.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp) {
                    lp.topMargin = size + space;
                    lp.height = label.getLineHeight() + Math.round(dp);
                } else if (label.getCompoundDrawablePadding() != space) label.setCompoundDrawablePadding(space);
                int h = Math.min(budget, size + space + label.getLineHeight() + Math.round(dp));
                cell.getLayoutParams().height = h;
                cell.measure(View.MeasureSpec.makeMeasureSpec(cell.getMeasuredWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            }
        });
    }
}
