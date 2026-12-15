package dev.pixelmods.tweaks;

import java.util.ArrayList;
import java.util.Locale;
import android.content.ComponentName;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import static de.robv.android.xposed.XposedHelpers.*;

final class SearchAliases {
    static void install(ClassLoader cl) {
        String prefix = "com.google.android.apps.nexuslauncher.allapps.";
        Class<?> results = findClassIfExists(prefix + "m2", cl);
        Class<?> factory = findClassIfExists(prefix + "u3", cl);
        if (results == null || factory == null) return;
        // The merger recalculates quick_launch after local and web results are combined.
        XposedBridge.hookAllMethods(results, "removeDupTextHeaderForQL", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (!(p.args[0] instanceof ArrayList<?> list) || list.isEmpty()) return;
                android.os.Bundle first = (android.os.Bundle)callMethod(list.get(0), "getExtras");
                if (first == null || !first.getBoolean("dev.pixelmods.alias")) return;
                for (Object hit : list) {
                    android.os.Bundle extras = (android.os.Bundle)callMethod(hit, "getExtras");
                    if (extras != null && extras.getBoolean("quick_launch")) extras.remove("quick_launch");
                }
                first.putBoolean("quick_launch", true);
            }
        });
        XposedBridge.hookAllMethods(results, "h", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try { addMatches(param.thisObject, factory); }
                catch (RuntimeException | LinkageError unavailable) { /* Launcher version mismatch */ }
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void addMatches(Object result, Class<?> factory) {
        String query = ((String)getObjectField(result, "o")).trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return;
        Object[] apps = (Object[])getObjectField(getObjectField(result,"h"),"mApps");
        ArrayList<Object> hits = (ArrayList<Object>)getObjectField(result,"j");
        int count = 0;
        for (Object app : apps) {
            if (!android.os.Process.myUserHandle().equals(getObjectField(app,"user"))) continue;
            String label = String.valueOf(getObjectField(app,"title")).trim().toLowerCase(Locale.ROOT);
            if (!label.startsWith(query) && !label.contains(" " + query)) continue;
            ComponentName name = (ComponentName)callMethod(app, "getTargetComponent");
            if (name == null) continue;
            Object target = callStaticMethod(factory,"d",app);
            Object id = callMethod(target,"getId");
            boolean duplicate = false;
            for (Object hit : hits) if (id.equals(callMethod(hit,"getId"))) { duplicate = true; break; }
            if (!duplicate) {
                if (count == 0 && label.startsWith(query)) {
                    // Let the launcher drive highlighting, inline completion and Enter together.
                    android.os.Bundle extras = (android.os.Bundle)callMethod(target, "getExtras");
                    extras.putBoolean("dev.pixelmods.alias", true);
                }
                hits.add(count++, target);
            }
            if (count >= 4) break;
        }
    }
}
