package dev.pixelmods.tweaks;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    // ======== НАСТРОЙКИ ЭКРАНА БЛОКИРОВКИ ========
    public static volatile float clockScaleX = 1.45f;
    public static volatile float clockScaleY = 2.35f;
    public static volatile int dateExtraGapPx = 0;
    public static volatile float dateScaleX = 1.22f;
    public static volatile float dateScaleY = 1.22f;
    public static volatile float largeClockScaleX = 1.35f;
    public static volatile float largeClockScaleY = 1.28f;
    public static volatile int cardTopMarginPx = 0;
    public static volatile int notifTopMarginPx = 0;
    public static volatile int keyguardTopOffsetPx = 0;
    private static boolean receiverRegistered = false;

    public static void loadConfig(Context context) {
        if (context != null) {
            try {
                String cfg = Settings.Global.getString(context.getContentResolver(), "pixel_tweaks_cfg_v2");
                if (cfg != null && !cfg.isEmpty()) {
                    parseConfig(cfg);
                    return;
                }
            } catch (Throwable ignored) {}
        }

    }

    private static void parseConfig(String cfg) {
        String[] pairs = cfg.contains(",") ? cfg.split(",") : cfg.split(";");
        for (String pair : pairs) {
            String[] kv = pair.split("=");
            if (kv.length == 2) {
                applyKeyValue(kv[0].trim(), kv[1].trim());
            }
        }
    }

    private static void applyKeyValue(String k, String v) {
        try {
            if ("clock_scale_x".equals(k)) clockScaleX = Float.parseFloat(v);
            else if ("clock_scale_y".equals(k)) clockScaleY = Float.parseFloat(v);
            else if ("date_extra_gap_px".equals(k)) dateExtraGapPx = Integer.parseInt(v);
            else if ("date_scale_x".equals(k)) dateScaleX = Float.parseFloat(v);
            else if ("date_scale_y".equals(k)) dateScaleY = Float.parseFloat(v);
            else if ("large_clock_scale_x".equals(k)) largeClockScaleX = Float.parseFloat(v);
            else if ("large_clock_scale_y".equals(k)) largeClockScaleY = Float.parseFloat(v);
            else if ("card_top_margin_px".equals(k)) cardTopMarginPx = Integer.parseInt(v);
            else if ("notif_top_margin_px".equals(k)) notifTopMarginPx = Integer.parseInt(v);
            else if ("keyguard_top_offset_px".equals(k)) keyguardTopOffsetPx = Integer.parseInt(v);
        } catch (Throwable ignored) {}
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if ("com.google.android.apps.wallpaper".equals(lpparam.packageName)) {
            HomeBlur.picker(lpparam.classLoader);
            return;
        }
        if ("com.android.phone".equals(lpparam.packageName)) {
            try {
                initCarrierWfcFix(lpparam);
            } catch (Throwable t) {
                XposedBridge.log("LC wfc ERR " + t);
            }
        }
        if ("com.android.settings".equals(lpparam.packageName)
                || "com.google.android.apps.nbu.files".equals(lpparam.packageName)
                || "com.google.android.documentsui".equals(lpparam.packageName)) {
            try {
                initBrokenIconFix(lpparam);
            } catch (Throwable t) {
                XposedBridge.log("LC iconfix ERR " + t);
            }
        }
        if ("com.android.systemui".equals(lpparam.packageName)) {
            initSystemUI(lpparam);
            WeatherWidget.install();
        }
        if ("com.google.android.apps.nexuslauncher".equals(lpparam.packageName)) {
            try {
                initLauncherQsb(lpparam);
            } catch (Throwable t) {
                XposedBridge.log("PT qsb ERR " + t);
            }
        }
    }

    // =========================================================================
    //                            SYSTEM UI (LOCKSCREEN)
    // =========================================================================

    /** Wi-Fi "off" glyph with a slash as thick as the mobile-data "off" glyph. */
    static final class WifiOffThick extends android.graphics.drawable.Drawable {
        private final android.graphics.drawable.Drawable inner;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        WifiOffThick(android.graphics.drawable.Drawable inner) {
            this.inner = inner;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setColor(0xFFFFFFFF);
        }

        @Override public void draw(android.graphics.Canvas c) {
            inner.draw(c);
            android.graphics.Rect b = getBounds();
            float sc = b.width() / 960f;
            paint.setStrokeWidth(97f * sc);
            c.drawLine(b.left + 112f * sc, b.top + 140f * sc, b.left + 790f * sc, b.top + 818f * sc, paint);
        }
        @Override protected void onBoundsChange(android.graphics.Rect r) { inner.setBounds(r); }
        @Override public int getIntrinsicWidth() { return inner.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return inner.getIntrinsicHeight(); }
        @Override public void setAlpha(int a) { inner.setAlpha(a); paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { inner.setColorFilter(f); paint.setColorFilter(f); }
        @Override public void setTint(int c) { inner.setTint(c); paint.setColor(c); }
        @Override public void setTintList(android.content.res.ColorStateList t) {
            inner.setTintList(t);
            if (t != null) paint.setColor(t.getColorForState(getState(), t.getDefaultColor()));
        }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public android.graphics.drawable.Drawable.ConstantState getConstantState() {
            final android.graphics.drawable.Drawable.ConstantState cs = inner.getConstantState();
            if (cs == null) return null;
            return new android.graphics.drawable.Drawable.ConstantState() {
                @Override public android.graphics.drawable.Drawable newDrawable() {
                    return new WifiOffThick(cs.newDrawable().mutate());
                }
                @Override public int getChangingConfigurations() { return 0; }
            };
        }
    }

    private static void reorderMobileType(View v) {
        try {
            if (!(v instanceof ViewGroup)) return;
            ViewGroup root = (ViewGroup) v;
            int id = root.getResources().getIdentifier(
                    "mobile_type_container", "id", "com.android.systemui");
            if (id == 0) return;
            View typeContainer = root.findViewById(id);
            if (typeContainer == null) return;
            ViewGroup parent = (ViewGroup) typeContainer.getParent();
            if (parent == null) return;
            int before = parent.indexOfChild(typeContainer);
            if (before != parent.getChildCount() - 1) {
                parent.removeView(typeContainer);
                parent.addView(typeContainer);
            }
            float density = root.getResources().getDisplayMetrics().density;
            if (typeContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp =
                        (ViewGroup.MarginLayoutParams) typeContainer.getLayoutParams();
                lp.setMarginStart(Math.round(5.5f * density));
                lp.setMarginEnd(0);
                typeContainer.setLayoutParams(lp);
            }
            typeContainer.setTranslationX(2f);
            if (typeContainer instanceof ViewGroup) {
                ((ViewGroup) typeContainer).setClipChildren(false);
                ((ViewGroup) typeContainer).setClipToPadding(false);
            }
            parent.setClipChildren(false);
            root.setClipChildren(false);
            final View tc = typeContainer;
            parent.postDelayed(new Runnable() {
                @Override public void run() {
                    try {
                        ViewGroup p = (ViewGroup) tc.getParent();
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < p.getChildCount(); i++) {
                            View ch = p.getChildAt(i);
                            sb.append(i).append(':').append(ch.getId() == tc.getId() ? "TYPE" : String.valueOf(ch.getId())).append(' ');
                        }
                        XposedBridge.log("LC typeLater: vis=" + tc.getVisibility()
                                + " w=" + tc.getWidth() + " h=" + tc.getHeight()
                                + " tx=" + tc.getTranslationX() + " order=[" + sb + "]");
                    } catch (Throwable ignored) {}
                }
            }, 10000);
            int typeId = root.getResources().getIdentifier(
                    "mobile_type", "id", "com.android.systemui");
            if (typeId != 0) {
                View typeView = root.findViewById(typeId);
                if (typeView != null) {
                    typeView.setPadding(0, typeView.getPaddingTop(), 0, typeView.getPaddingBottom());
                    ViewGroup.LayoutParams tlp = typeView.getLayoutParams();
                    tlp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    typeView.setLayoutParams(tlp);
                    if (typeView instanceof android.widget.ImageView) {
                        ((android.widget.ImageView) typeView).setAdjustViewBounds(true);
                    }
                }
            }
            XposedBridge.log("LC mobileType: idx " + before + "->" + parent.indexOfChild(typeContainer)
                    + " vis=" + typeContainer.getVisibility()
                    + " w=" + typeContainer.getWidth() + " h=" + typeContainer.getHeight()
                    + " ms=" + (typeContainer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                        ? ((ViewGroup.MarginLayoutParams) typeContainer.getLayoutParams()).getMarginStart() : -1));
        } catch (Throwable t) {
            XposedBridge.log("LC mobileType ERR " + t);
        }
    }

    // The enabled SysUiIcons17 resource overlay supplies all four VPN drawables.
    // Refresh the real connection state after SystemUI starts, including late VPN reconnects.
    private static void hookVpnIconRefresh(ClassLoader cl) {
        Class<?> policy = XposedHelpers.findClassIfExists(
                "com.android.systemui.statusbar.phone.StatusBarSignalPolicy", cl);
        if (policy == null) return;
        XposedBridge.hookAllMethods(policy, "start", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Object controller = XposedHelpers.getObjectField(param.thisObject, "mSecurityController");
                if (controller == null) return;
                android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
                Runnable refresh = () -> {
                    try {
                        XposedHelpers.callStaticMethod(controller.getClass(), "-$$Nest$mupdateState", controller);
                    } catch (Throwable unavailable) {
                        try { XposedHelpers.callMethod(controller, "updateState"); }
                        catch (Throwable ignored) { /* Older builds refresh from callbacks. */ }
                    }
                    try { XposedHelpers.callMethod(controller, "fireCallbacks"); }
                    catch (Throwable error) { XposedBridge.log("PT VPN refresh: " + error); }
                };
                for (long delay : new long[]{4000, 15000, 40000}) ui.postDelayed(refresh, delay);
            }
        });
    }

    private static void hookMobileType(ClassLoader cl) {
        String[] classes = {
                "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView",
                "com.android.systemui.statusbar.StatusBarMobileView"
        };
        for (String name : classes) {
            Class<?> c = XposedHelpers.findClassIfExists(name, cl);
            XposedBridge.log("LC mobileType: " + name + " found=" + (c != null));
            if (c == null) continue;
            XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    reorderMobileType((View) param.thisObject);
                }
            });
            for (String m : new String[]{"configureLayoutForNewStatusBarIcons", "initView", "updateState"}) {
                try {
                    XposedBridge.hookAllMethods(c, m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            reorderMobileType((View) param.thisObject);
                        }
                    });
                } catch (Throwable ignored) {}
            }
        }
    }

    private static void hookSplitTiles(ClassLoader cl) {
        for (String tn : new String[]{
                "com.android.systemui.qs.tiles.WifiTile",
                "com.android.systemui.qs.tiles.MobileDataTile"}) {
            Class<?> tc = XposedHelpers.findClassIfExists(tn, cl);
            XposedBridge.log("LC split: " + tn + " found=" + (tc != null));
            if (tc == null) continue;
            try {
                XposedHelpers.findAndHookMethod(tc, "isAvailable", new XC_MethodReplacement() {
                    @Override protected Object replaceHookedMethod(MethodHookParam p) {
                        return Boolean.TRUE;
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log("LC split isAvailable ERR " + t);
            }
        }

        Class<?> migration = XposedHelpers.findClassIfExists(
                "com.android.systemui.qs.pipeline.shared.InternetTileMigration", cl);
        XposedBridge.log("LC split: migration found=" + (migration != null));
        if (migration != null) {
            for (String m : new String[]{"migrateInternetTile"}) {
                try {
                    XposedBridge.hookAllMethods(migration, m, new XC_MethodReplacement() {
                        @Override protected Object replaceHookedMethod(MethodHookParam p) {
                            return p.args[0];
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log("LC split migration ERR " + t);
                }
            }
        }

        Class<?> secure = XposedHelpers.findClassIfExists(
                "com.android.systemui.util.settings.impl.SecureSettingsImpl", cl);
        if (secure != null) {
            try {
                XposedHelpers.findAndHookMethod(secure, "getStringForUser",
                        int.class, String.class, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam param) {
                                try {
                                    if (!"sysui_qs_tiles".equals(param.args[1])) return;
                                    Object r = param.getResult();
                                    if (!(r instanceof String)) return;
                                    String v = (String) r;
                                    if (v.contains("wifi") && v.contains("cell")) return;
                                    if (v.contains("internet")) {
                                        v = v.replace("internet", "wifi,cell");
                                    } else {
                                        v = "wifi,cell," + v;
                                    }
                                    param.setResult(v);
                                    XposedBridge.log("LC split: tiles patched -> " + v.substring(0, Math.min(60, v.length())));
                                } catch (Throwable ignored) {}
                            }
                        });
            } catch (Throwable t) {
                XposedBridge.log("LC split secure ERR " + t);
            }
        }
    }

    private static android.content.Context tileContext(Object tile) {
        try {
            return (android.content.Context) XposedHelpers.getObjectField(tile, "mContext");
        } catch (Throwable t) {
            return null;
        }
    }

    private static void toggleWifi(Object tile) {
        try {
            android.content.Context ctx = tileContext(tile);
            if (ctx == null) return;
            android.net.wifi.WifiManager wm =
                    (android.net.wifi.WifiManager) ctx.getApplicationContext()
                            .getSystemService(android.content.Context.WIFI_SERVICE);
            boolean target = !wm.isWifiEnabled();
            wm.setWifiEnabled(target);
            XposedBridge.log("LC tile: wifi -> " + target);
        } catch (Throwable t) {
            XposedBridge.log("LC tile wifi ERR " + t);
        }
    }

    private static volatile Object internetDialogManager = null;
    private static volatile Object lastDataTile = null;

    private static Object resolveDialogManager() {
        Object mgr = internetDialogManager;
        if (mgr != null) return mgr;
        Object tile = lastDataTile;
        if (tile == null) return null;
        try {
            Object interactor = XposedHelpers.getObjectField(tile, "userActionInteractor");
            Object m = XposedHelpers.getObjectField(interactor, "internetDialogManager");
            if (m != null) {
                internetDialogManager = m;
                XposedBridge.log("LC tile: dialog manager resolved lazily");
            }
            return m;
        } catch (Throwable t) {
            XposedBridge.log("LC tile manager lazy ERR " + t);
            return null;
        }
    }

    private static void toggleData(Object tile) {
        try {
            android.content.Context ctx = tileContext(tile);
            if (ctx == null) return;
            android.telephony.TelephonyManager tm =
                    (android.telephony.TelephonyManager) ctx.getSystemService(
                            android.content.Context.TELEPHONY_SERVICE);
            Boolean enabled = null;
            try {
                Object r = XposedHelpers.callMethod(tm, "isDataEnabled");
                if (r instanceof Boolean) enabled = (Boolean) r;
            } catch (Throwable ignored) {}
            if (enabled == null) {
                int cur = android.provider.Settings.Global.getInt(
                        ctx.getContentResolver(), "mobile_data", 0);
                enabled = cur != 0;
            }
            boolean target = !enabled;
            try {
                XposedHelpers.callMethod(tm, "setDataEnabled", target);
            } catch (Throwable t1) {
                XposedHelpers.callMethod(tm, "setDataEnabledForReason", 0, target);
            }
            XposedBridge.log("LC tile: data " + enabled + " -> " + target);
            XposedHelpers.callMethod(tile, "refreshState");
        } catch (Throwable t) {
            XposedBridge.log("LC tile data ERR " + t);
        }
    }

    private static void openInternetPanel(Object tile, Object expandable) {
        try {
            final Object mgr = resolveDialogManager();
            if (mgr == null) {
                android.content.Context ctx = tileContext(tile);
                if (ctx == null) return;
                Intent i = new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                XposedBridge.log("LC tile: fallback wifi settings opened");
                return;
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    try {
                        try {
                            XposedHelpers.callMethod(mgr, "destroyDialog");
                        } catch (Throwable ignored) {}
                        XposedHelpers.callMethod(mgr, "create", true, true, expandable);
                        XposedBridge.log("LC tile: internet dialog opened (main) expandable=" + (expandable != null));
                    } catch (Throwable t) {
                        XposedBridge.log("LC tile dialog ERR " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LC tile panel ERR " + t);
        }
    }

    private static void hookInternetDialogManager(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClassIfExists(
                    "com.android.systemui.qs.tiles.dialog.InternetDialogManager", cl);
            XposedBridge.log("LC dialog manager found=" + (c != null));
            if (c == null) return;
            XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    internetDialogManager = param.thisObject;
                    XposedBridge.log("LC dialog manager captured");
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LC dialog manager ERR " + t);
        }
    }

    private static void hookLongClickEntry(ClassLoader cl) {
        try {
            Class<?> base = XposedHelpers.findClassIfExists(
                    "com.android.systemui.qs.tileimpl.QSTileImpl", cl);
            if (base == null) return;
            XposedBridge.hookAllMethods(base, "longClick", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        String name = param.thisObject.getClass().getSimpleName();
                        if (name.contains("WifiTile") || name.contains("MobileDataTile")) {
                            XposedBridge.log("LC tile: LONG entry " + name);
                            openInternetPanel(param.thisObject, param.args.length > 0 ? param.args[0] : null);
                            param.setResult(null);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LC longClick ERR " + t);
        }
    }

    private static final java.util.WeakHashMap<Object, Boolean> confirmDialogs = new java.util.WeakHashMap<>();

    private static void hookDataDialog(ClassLoader cl) {
        try {
            Class<?> dialogCls = android.app.Dialog.class;
            XposedBridge.hookAllMethods(dialogCls, "setTitle", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args.length == 0 || param.args[0] == null) return;
                        android.app.Dialog d = (android.app.Dialog) param.thisObject;
                        android.content.Context c = d.getContext();
                        int id = c.getResources().getIdentifier(
                                "mobile_data_enable_title", "string", "com.android.systemui");
                        if (id == 0) return;
                        String target = c.getString(id);
                        if (target.contentEquals((CharSequence) param.args[0])) {
                            confirmDialogs.put(d, Boolean.TRUE);
                            XposedBridge.log("LC tile: confirm dialog marked");
                        }
                    } catch (Throwable ignored) {}
                }
            });
            XposedBridge.hookAllMethods(dialogCls, "show", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (confirmDialogs.remove(param.thisObject) == null) return;
                        android.app.Dialog d = (android.app.Dialog) param.thisObject;
                        android.content.Context c = d.getContext();
                        android.telephony.TelephonyManager tm =
                                (android.telephony.TelephonyManager) c.getSystemService(
                                        android.content.Context.TELEPHONY_SERVICE);
                        try {
                            XposedHelpers.callMethod(tm, "setDataEnabled", true);
                        } catch (Throwable t1) {
                            XposedHelpers.callMethod(tm, "setDataEnabledForReason", 0, true);
                        }
                        XposedBridge.log("LC tile: confirm dialog auto-accepted");
                        param.setResult(null);
                    } catch (Throwable t) {
                        XposedBridge.log("LC tile auto-confirm ERR " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("LC tile dialog hook ERR " + t);
        }
    }

    private static void hookTileBehavior(ClassLoader cl) {
        Class<?> wifiTile = XposedHelpers.findClassIfExists(
                "com.android.systemui.qs.tiles.WifiTile", cl);
        Class<?> dataTile = XposedHelpers.findClassIfExists(
                "com.android.systemui.qs.tiles.MobileDataTile", cl);

        if (dataTile != null) {
            XposedBridge.log("LC tile hooks: data tile found");
            XposedBridge.hookAllMethods(dataTile, "handleUpdateState", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object st = param.args.length > 0 ? param.args[0] : null;
                    if (st == null) return;
                    lastDataTile = param.thisObject;
                    try { XposedHelpers.setBooleanField(st, "handlesLongClick", true); } catch (Throwable ignored) {}
                    try { XposedHelpers.setBooleanField(st, "handlesSecondaryClick", true); } catch (Throwable ignored) {}
                }
            });
        }

        if (wifiTile != null) {
            XposedBridge.log("LC tile hooks: wifi tile found");
            try {
                Class<?> mapper = XposedHelpers.findClassIfExists(
                        "com.android.systemui.qs.tiles.impl.wifi.ui.mapper.WifiTileMapper", cl);
                XposedBridge.log("LC tile: wifi mapper found=" + (mapper != null));
                if (mapper != null) {
                    XposedBridge.hookAllMethods(mapper, "map", new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object st = param.getResult();
                                if (st == null) return;
                                java.util.Set current = (java.util.Set) XposedHelpers
                                        .getObjectField(st, "supportedActions");
                                Class<?> ua = XposedHelpers.findClass(
                                        "com.android.systemui.qs.tiles.base.shared.model.QSTileState$UserAction",
                                        st.getClass().getClassLoader());
                                Object longClick = XposedHelpers.getStaticObjectField(ua, "LONG_CLICK");
                                java.util.Set<Object> copy = new java.util.HashSet<>(current);
                                copy.add(longClick);
                                XposedHelpers.setObjectField(st, "supportedActions", copy);
                                XposedBridge.log("LC tile: wifi LONG_CLICK added");
                            } catch (Throwable t) {
                                XposedBridge.log("LC tile mapper ERR " + t);
                            }
                        }
                    });
                }
            } catch (Throwable t) {
                XposedBridge.log("LC tile mapper hook ERR " + t);
            }
            XposedBridge.hookAllMethods(wifiTile, "handleSecondaryClick", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    try {
                        android.content.Context ctx = tileContext(param.thisObject);
                        if (ctx == null) return null;
                        android.net.wifi.WifiManager wm =
                                (android.net.wifi.WifiManager) ctx.getApplicationContext()
                                        .getSystemService(android.content.Context.WIFI_SERVICE);
                        boolean target = !wm.isWifiEnabled();
                        boolean ok = wm.setWifiEnabled(target);
                        XposedBridge.log("LC tile: wifi SECONDARY real -> " + target + " ok=" + ok);
                        XposedHelpers.callMethod(param.thisObject, "refreshState");
                    } catch (Throwable t) {
                        XposedBridge.log("LC tile wifi ERR " + t);
                    }
                    return null;
                }
            });
            XposedBridge.hookAllMethods(wifiTile, "handleClick", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    Object exp = param.args.length > 0 ? param.args[0] : null;
                    XposedBridge.log("LC tile: wifi CLICK open panel exp=" + (exp != null));
                    openInternetPanel(param.thisObject, exp);
                    return null;
                }
            });
            XposedBridge.hookAllMethods(wifiTile, "handleLongClick", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam param) {
                    Object exp = param.args.length > 0 ? param.args[0] : null;
                    XposedBridge.log("LC tile: wifi LONG open panel exp=" + (exp != null));
                    openInternetPanel(param.thisObject, exp);
                    return null;
                }
            });
            XposedBridge.hookAllMethods(wifiTile, "handleUpdateState", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object st = param.args.length > 0 ? param.args[0] : null;
                    if (st == null) return;
                    try {
                        XposedHelpers.setBooleanField(st, "handlesLongClick", true);
                    } catch (Throwable ignored) {}
                    try {
                        android.content.Context ctx = tileContext(param.thisObject);
                        if (ctx == null) return;
                        // Inactive covers both radio-off and enabled without an access point.
                        if (XposedHelpers.getIntField(st, "state") != 1) return;
                        Object model = XposedHelpers.getObjectField(param.thisObject, "tileState");
                        if (model == null) return;
                        Object glyph = XposedHelpers.getObjectField(model, "icon");
                        if (glyph == null || !(XposedHelpers.getObjectField(glyph, "resId") instanceof Integer id)
                                || id == 0) return;
                        String name = ctx.getResources().getResourceEntryName(id);
                        boolean idle = "ic_wifi_0".equals(name);
                        if (!idle && !"ic_signal_wifi_off".equals(name)) return;
                        if (idle && ctx.getSystemService(android.net.wifi.WifiManager.class).getWifiState()
                                != android.net.wifi.WifiManager.WIFI_STATE_ENABLED) return;
                        ClassLoader tcl = param.thisObject.getClass().getClassLoader();
                        Object icon;
                        try {
                            Class<?> drIcon = XposedHelpers.findClass(
                                    "com.android.systemui.qs.tileimpl.QSTileImpl$DrawableIcon", tcl);
                            android.graphics.drawable.Drawable base = ctx.getDrawable(id).mutate();
                            icon = XposedHelpers.newInstance(drIcon, idle
                                    ? WifiDisconnected.create(ctx.getResources(), base) : new WifiOffThick(base));
                        } catch (Throwable t) {
                            Class<?> resIcon = XposedHelpers.findClass(
                                    "com.android.systemui.qs.tileimpl.QSTileImpl$ResourceIcon", tcl);
                            icon = XposedHelpers.callStaticMethod(resIcon, "get", id);
                        }
                        XposedHelpers.setObjectField(st, "icon", icon);

                    } catch (Throwable t) {
                        XposedBridge.log("LC tile icon ERR " + t);
                    }
                }
            });
        }

    }

    private static final String BROKEN_ICON_PKG = "com.smoothsaver.xposed";

    private static void initBrokenIconFix(XC_LoadPackage.LoadPackageParam lp) {
        XposedBridge.log("LC iconfix: init in " + lp.packageName);
        XC_MethodHook hook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    String pkg = null;
                    for (Object a : param.args) {
                        if (a instanceof String) { pkg = (String) a; break; }
                        if (a instanceof android.content.pm.PackageItemInfo) {
                            pkg = ((android.content.pm.PackageItemInfo) a).packageName; break;
                        }
                    }
                    if (!BROKEN_ICON_PKG.equals(pkg)) return;
                    android.content.Context ctx = null;
                    try {
                        Class<?> at = Class.forName("android.app.ActivityThread");
                        Object app = at.getMethod("currentApplication").invoke(null);
                        if (app instanceof android.content.Context) ctx = (android.content.Context) app;
                    } catch (Throwable ignored) {}
                    if (ctx == null) return;
                    param.setResult(ctx.getDrawable(android.R.drawable.sym_def_app_icon));
                    XposedBridge.log("LC iconfix: replaced icon for " + pkg);
                } catch (Throwable t) {
                    XposedBridge.log("LC iconfix hook ERR " + t);
                }
            }
        };
        Class<?> apm = XposedHelpers.findClassIfExists(
                "android.app.ApplicationPackageManager", lp.classLoader);
        if (apm != null) {
            XposedBridge.hookAllMethods(apm, "getApplicationIcon", hook);
            XposedBridge.hookAllMethods(apm, "getUserBadgedIcon", hook);
        }
        Class<?> pii = XposedHelpers.findClassIfExists(
                "android.content.pm.PackageItemInfo", lp.classLoader);
        if (pii != null) XposedBridge.hookAllMethods(pii, "loadIcon", hook);
        try {
            Class<?> d = android.graphics.drawable.Drawable.class;
            XC_MethodHook clamp = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (r instanceof Integer && ((Integer) r) < 0) param.setResult(0);
                }
            };
            XposedBridge.hookAllMethods(d, "getIntrinsicWidth", clamp);
            XposedBridge.hookAllMethods(d, "getIntrinsicHeight", clamp);
            XposedBridge.log("LC iconfix: drawable clamp installed");
        } catch (Throwable t) {
            XposedBridge.log("LC iconfix clamp ERR " + t);
        }
        try {
            XC_MethodHook resHook = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        android.content.res.Resources res = (android.content.res.Resources) param.thisObject;
                        int id = (Integer) param.args[0];
                        String pkg = res.getResourcePackageName(id);
                        if (!BROKEN_ICON_PKG.equals(pkg)) return;
                        android.content.Context ctx = null;
                        try {
                            Class<?> at = Class.forName("android.app.ActivityThread");
                            Object app = at.getMethod("currentApplication").invoke(null);
                            if (app instanceof android.content.Context) ctx = (android.content.Context) app;
                        } catch (Throwable ignored) {}
                        if (ctx != null) {
                            param.setResult(ctx.getDrawable(android.R.drawable.sym_def_app_icon));
                            XposedBridge.log("LC iconfix: res drawable replaced " + id);
                        }
                    } catch (Throwable ignored) {}
                }
            };
            Class<?> r = android.content.res.Resources.class;
            XposedBridge.hookAllMethods(r, "getDrawable", resHook);
            XposedBridge.hookAllMethods(r, "getDrawableForDensity", resHook);
            XposedBridge.log("LC iconfix: resources hooked");
        } catch (Throwable t) {
            XposedBridge.log("LC iconfix res ERR " + t);
        }
        XposedBridge.log("LC iconfix: hooks installed");
    }

    private static void initCarrierWfcFix(XC_LoadPackage.LoadPackageParam lp) {
        Class<?> c = XposedHelpers.findClassIfExists("com.android.phone.CarrierConfigLoader", lp.classLoader);
        if (c == null) c = XposedHelpers.findClassIfExists(
                "com.android.internal.telephony.CarrierConfigLoader", lp.classLoader);
        XposedBridge.log("LC wfc: loader=" + (c != null));
        if (c == null) return;
        XC_MethodHook hook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Object r = param.getResult();
                if (!(r instanceof android.os.PersistableBundle)) return;
                android.os.PersistableBundle b = (android.os.PersistableBundle) r;
                try {
                    b.putBoolean("carrier_wfc_ims_available_bool", true);
                    b.putBoolean("carrier_default_wfc_ims_enabled_bool", true);
                    b.putBoolean("carrier_wfc_supports_wifi_only_bool", true);
                    b.putBoolean("carrier_default_wfc_ims_roaming_enabled_bool", true);
                    b.putBoolean("editable_wfc_mode_bool", true);
                    b.putBoolean("editable_wfc_roaming_mode_bool", true);
                    b.putInt("wfc_spn_format_idx_int", 4);
                } catch (Throwable ignored) {}
            }
        };
        XposedBridge.hookAllMethods(c, "getConfigForSubId", hook);
        try {
            Class<?> ccm = android.telephony.CarrierConfigManager.class;
            XposedBridge.hookAllMethods(ccm, "getConfigForSubId", hook);
            XposedBridge.hookAllMethods(ccm, "getConfig", hook);
            XposedBridge.log("LC wfc: ccm hooked");
        } catch (Throwable t) {
            XposedBridge.log("LC wfc ccm ERR " + t);
        }
        XposedBridge.log("LC wfc: hooks installed");
    }

    private static void initQsRowsZero(XC_LoadPackage.LoadPackageParam lp) {
        try {
            android.content.Context ctx = null;
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object app = at.getMethod("currentApplication").invoke(null);
                if (app instanceof android.content.Context) ctx = (android.content.Context) app;
            } catch (Throwable ignored) {}
            if (ctx != null) {
                final int gid = ctx.getResources().getIdentifier(
                        "quick_qs_paginated_grid_num_rows", "integer", ctx.getPackageName());
                XposedBridge.log("LC qsrows: global id=" + gid);
                if (gid != 0) {
                    XposedBridge.hookMethod(
                            android.content.res.Resources.class.getDeclaredMethod("getInteger", int.class),
                            new XC_MethodHook() {
                                @Override protected void beforeHookedMethod(MethodHookParam p) {
                                    if (((Integer) p.args[0]) == gid) p.setResult(0);
                                }
                            });
                    XposedBridge.log("LC qsrows: global override installed");
                }
            }
        } catch (Throwable t) {
            XposedBridge.log("LC qsrows global ERR " + t);
        }
        Class<?> repo = XposedHelpers.findClassIfExists(
                "com.android.systemui.qs.panels.data.repository.QuickQuickSettingsRowRepository",
                lp.classLoader);
        XposedBridge.log("LC qsrows: repo=" + (repo != null));
        if (repo == null) return;
        XposedBridge.hookAllConstructors(repo, new XC_MethodHook() {
            private XC_MethodHook.Unhook resHook;
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    android.content.Context ctx = null;
                    try {
                        Class<?> at = Class.forName("android.app.ActivityThread");
                        Object app = at.getMethod("currentApplication").invoke(null);
                        if (app instanceof android.content.Context) ctx = (android.content.Context) app;
                    } catch (Throwable ignored) {}
                    if (ctx == null) return;
                    final int id = ctx.getResources().getIdentifier(
                            "quick_qs_paginated_grid_num_rows", "integer", ctx.getPackageName());
                    if (id == 0) { XposedBridge.log("LC qsrows: id not found"); return; }
                    resHook = XposedBridge.hookMethod(
                            android.content.res.Resources.class.getDeclaredMethod("getInteger", int.class),
                            new XC_MethodHook() {
                                @Override protected void beforeHookedMethod(MethodHookParam p) {
                                    if (((Integer) p.args[0]) == id) p.setResult(0);
                                }
                            });
                    XposedBridge.log("LC qsrows: forcing 0 rows (id=" + id + ")");
                } catch (Throwable t) {
                    XposedBridge.log("LC qsrows hook ERR " + t);
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try { if (resHook != null) resHook.unhook(); } catch (Throwable ignored) {}
                resHook = null;
            }
        });
    }

    private static volatile boolean lcPartialActive = false;
    private static final java.util.List<View> lcHeaderMotions =
            java.util.Collections.synchronizedList(new java.util.ArrayList<View>());
    private static final java.util.List<View> lcNotifStacks =
            java.util.Collections.synchronizedList(new java.util.ArrayList<View>());

    private static void lcSetClip(View v, boolean clip, int levels) {
        View cur = v;
        for (int i = 0; i < levels && cur != null; i++) {
            ViewParent vp = cur.getParent();
            if (!(vp instanceof ViewGroup)) break;
            ViewGroup g = (ViewGroup) vp;
            try {
                g.setClipChildren(clip);
                g.setClipToPadding(clip);
            } catch (Throwable ignored) {}
            cur = g;
        }
    }

    private static volatile Object lcCtrl = null;
    private static volatile Object lcNpvc = null;
    private static boolean lcStackHooked;
    private static long lcLastDateLog = 0;

    private static final java.util.List<View> lcScrimViews =
            java.util.Collections.synchronizedList(new java.util.ArrayList<View>());

    private static void lcApplyShift(float k) {
        float px = 0f;
        float transition = Math.max(0f, Math.min(1f, SplitShade.lockProgress()));
        k *= transition;
        synchronized (lcNotifStacks) {
            if (!lcNotifStacks.isEmpty())
                px = 72f * lcNotifStacks.get(0).getResources().getDisplayMetrics().density * k;
            // SystemUI keeps the old media slot until the lockscreen drag is released.
            px -= SplitShade.mediaReservation();
            for (View v : lcNotifStacks) {
                if (v.getTranslationY() != px) v.setTranslationY(px);
                float al = SplitShade.quick ? Math.max(0f, 1f - 4f * transition) : 1f; // hide for the whole QS session
                if (v.getAlpha() != al && (SplitShade.quick || v.getAlpha() == 0f)) v.setAlpha(al);
            }
        }
        SplitShade.shiftMedia(px);
        synchronized (lcScrimViews) {
            for (View v : lcScrimViews) {
                boolean plate = false;
                try {
                    plate = "scrim_notifications".equals(v.getResources().getResourceEntryName(v.getId()));
                } catch (Throwable ignored) {}
                float t = plate ? px : 0f;
                if (plate && v.getTranslationY() != t) v.setTranslationY(t);
                if (plate) {
                    float al = SplitShade.quick ? Math.max(0f, 1f - 4f * transition) : 1f;
                    if (v.getAlpha() != al) v.setAlpha(al);
                }
            }
        }
    }

    private static void lcSetPartial(boolean active) {
        if (lcPartialActive == active) return;
        lcPartialActive = active;
        synchronized (lcHeaderMotions) {
            for (View h : lcHeaderMotions) {
                try {
                    java.lang.reflect.Method m = h.getClass().getMethod("setProgress", float.class);
                    m.invoke(h, active ? 1f : 0f);
                } catch (Throwable ignored) {}
                lcSetClip(h, !active, 2);
            }
        }
        XposedBridge.log("LC shade: partial=" + active);
    }

    private static void lcEvaluate(View header) {
        boolean on = false;
        try {
            Object c = lcCtrl;
            boolean collapsed = false;
            try {
                Object n = lcNpvc;
                if (n != null) collapsed = (Boolean) XposedHelpers.callMethod(n, "isFullyCollapsed");
            } catch (Throwable ignored) {}
            if (c != null && header.isShown() && !collapsed) {
                float qs = XposedHelpers.getFloatField(c, "qsExpandedFraction");
                float sh = XposedHelpers.getFloatField(c, "shadeExpandedFraction");
                on = sh > 0.02f;
                lcApplyShift(1f - Math.min(1f, Math.max(0f, qs)));
            } else {
                lcApplyShift(0f);
            }
        } catch (Throwable ignored) {}
        lcSetPartial(on);
        if (on && header instanceof ViewGroup) {
            try {
                int id = header.getResources().getIdentifier("date", "id", "com.android.systemui");
                View d = id != 0 ? header.findViewById(id) : null;
                if (d != null) {
                    if (d.getVisibility() != View.VISIBLE) d.setVisibility(View.VISIBLE);
                    if (d.getAlpha() < 1f) d.setAlpha(1f);
                    if (d instanceof TextView && ((TextView) d).getText().length() == 0) {
                        ((TextView) d).setText(new java.text.SimpleDateFormat("EEE, d MMM",
                                java.util.Locale.getDefault()).format(new java.util.Date()));
                    }
                    if (d.getWidth() == 0 && header.getWidth() > 0) {
                        int mw = View.MeasureSpec.makeMeasureSpec(header.getWidth() / 2, View.MeasureSpec.AT_MOST);
                        int mh = View.MeasureSpec.makeMeasureSpec(d.getHeight() > 0 ? d.getHeight() : 84, View.MeasureSpec.EXACTLY);
                        d.measure(mw, mh);
                        int l = d.getLeft(), tp = d.getTop();
                        d.layout(l, tp, l + d.getMeasuredWidth(), tp + d.getMeasuredHeight());
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void initPartialShadeHeader(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> motion = XposedHelpers.findClassIfExists(
                    "androidx.constraintlayout.motion.widget.MotionLayout", lp.classLoader);
            if (motion != null) {
                XposedBridge.hookAllConstructors(motion, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        final View v = (View) p.thisObject;
                        if (!v.getClass().getName().contains("NoRemeasureMotionLayout")) return;
                        synchronized (lcHeaderMotions) {
                            if (lcHeaderMotions.contains(v)) return;
                            lcHeaderMotions.add(v);
                        }
                        v.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                            @Override public boolean onPreDraw() { lcEvaluate(v); return true; }
                        });
                        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                            @Override public void onViewAttachedToWindow(View x) {}
                            @Override public void onViewDetachedFromWindow(View x) { lcSetPartial(false); }
                        });
                        XposedBridge.log("LC shade: header motion captured");
                    }
                });
                XposedBridge.hookAllMethods(motion, "setProgress", new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (lcPartialActive && p.args.length > 0 && p.args[0] instanceof Float
                                && p.thisObject.getClass().getName().contains("NoRemeasureMotionLayout")) {
                            p.args[0] = 1f;
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log("LC shade header ERR " + t);
        }

        try {
            String[] stackNames = {
                    "com.android.systemui.statusbar.notification.stack.ui.view.SharedNotificationContainer",
                    "com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout"
            };
            for (String name : stackNames) {
                Class<?> c = XposedHelpers.findClassIfExists(name, lp.classLoader);
                if (c == null) continue;
                lcStackHooked = true; // shared container wraps the scroller: shift only one of them
                XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        View v = (View) p.thisObject;
                        synchronized (lcNotifStacks) {
                            if (!lcNotifStacks.contains(v)) lcNotifStacks.add(v);
                        }
                    }
                });
                break;
            }
        } catch (Throwable t) {
            XposedBridge.log("LC shade stack ERR " + t);
        }

        StatusSpacing.install(lp.classLoader);
        TelegramNotice.install(lp.classLoader);
        LockGlass.systemUI(lp.classLoader);
        EmptyTrophy.install(lp.classLoader);
        SplitShade.install(lp.classLoader, controller -> lcNpvc = controller);

        try {
            Class<?> sc = XposedHelpers.findClassIfExists("com.android.systemui.scrim.ScrimView", lp.classLoader);
            if (sc != null) {
                XposedBridge.hookAllConstructors(sc, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        synchronized (lcScrimViews) { lcScrimViews.add((View) p.thisObject); }
                    }
                });
            }
        } catch (Throwable t) { XposedBridge.log("LC shade scrim ERR " + t); }

        try {
            Class<?> hc = XposedHelpers.findClassIfExists(
                    "com.android.systemui.shade.ShadeHeaderController", lp.classLoader);
            if (hc != null) {
                XC_MethodHook h = new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) { lcCtrl = p.thisObject; }
                };
                XposedBridge.hookAllMethods(hc, "updateTransition$1", h);
                XposedBridge.hookAllMethods(hc, "updatePosition", h);
                XposedBridge.hookAllMethods(hc, "onViewAttached", h);
                XposedBridge.log("LC shade: header controller hooked");
            }
        } catch (Throwable t) {
            XposedBridge.log("LC shade expansion ERR " + t);
        }
    }

    // ======== Pixel Launcher: dock search width (only this, nothing else) ========
    private static void initLauncherQsb(XC_LoadPackage.LoadPackageParam lp) {
        LockGlass.launcher(lp.classLoader);
        HomeBlur.launcher(lp.classLoader);
        LauncherDock.install(lp.classLoader);
        TelegramNotice.installRecents(lp.classLoader);
        HomeWidgets.install(lp.classLoader);
        PredictionIcons.install(lp.classLoader);
        WorkspaceLabels.install(lp.classLoader);
        WeatherWidget.install();
        DrawerTabs.install(lp.classLoader);
        SearchAliases.install(lp.classLoader);
    }

    private static void initSystemUI(XC_LoadPackage.LoadPackageParam lpparam) {
        XposedBridge.log("PT 2.0 shade transitions");

        ClassLoader cl = lpparam.classLoader;

        loadConfig(null);

        try {

            {
                initPartialShadeHeader(lpparam);
            }
        } catch (Throwable t) {
            XposedBridge.log("LC shade init ERR " + t);
        }

        try {
            initQsRowsZero(lpparam);
        } catch (Throwable t) {
            XposedBridge.log("LC qsrows init ERR " + t);
        }

        try {
            hookMobileType(cl);
            hookVpnIconRefresh(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            hookSplitTiles(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            hookInternetDialogManager(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            hookDataDialog(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            hookTileBehavior(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        try {
            hookKeyguard(cl);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

    }

    private static void registerReceiverIfNeeded(Context context) {
        if (receiverRegistered || context == null) return;
        try {
            IntentFilter filter = new IntentFilter("dev.pixelmods.tweaks.UPDATE_SETTINGS");
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent != null) {
                        loadConfig(ctx);
                    }
                }
            }, filter, Context.RECEIVER_EXPORTED);
            receiverRegistered = true;
        } catch (Throwable ignored) {}
    }

    private static void hookKeyguard(ClassLoader cl) {
        PixelLockscreen.install(cl, context -> {
            loadConfig(context);
            registerReceiverIfNeeded(context);
        });
    }
}
