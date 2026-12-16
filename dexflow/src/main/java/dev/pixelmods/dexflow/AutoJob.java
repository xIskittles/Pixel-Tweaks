package dev.pixelmods.dexflow;

import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static dev.pixelmods.dexflow.CompilerService.*;

public final class AutoJob extends JobService {
    private static final int ID = 731;
    private static final String LIST = "packages";
    private JobParameters active;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("auto", MODE_PRIVATE);
    }

    static Set<String> packages(Context c) {
        return new TreeSet<>(prefs(c).getStringSet(LIST, Collections.emptySet()));
    }

    static boolean schedule(Context c, Set<String> names) {
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (names.isEmpty()) {
            scheduler.cancel(ID);
            prefs(c).edit().clear().apply();
            return true;
        }
        JobInfo job = new JobInfo.Builder(ID, new ComponentName(c, AutoJob.class))
                .setPeriodic(TimeUnit.HOURS.toMillis(6))
                .setRequiresCharging(true).setRequiresStorageNotLow(true)
                .setPersisted(true).build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) return false;
        prefs(c).edit().putStringSet(LIST, new TreeSet<>(names)).apply();
        return true;
    }

    static long version(Context c, String pkg) {
        try { return c.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime; }
        catch (PackageManager.NameNotFoundException e) { return 0; }
    }

    static boolean processed(Context c, String pkg, long stamp) {
        return stamp == 0 || prefs(c).getLong("art." + pkg, -1) == stamp;
    }

    static void mark(Context c, String pkg, long stamp) {
        if (stamp > 0) prefs(c).edit().putLong("art." + pkg, stamp).apply();
    }

    static String last(Context c) { return prefs(c).getString("last", "Проверок пока не было"); }

    @Override public boolean onStartJob(JobParameters params) {
        if (running) return false;
        List<String> queue = new ArrayList<>(packages(this));
        if (queue.isEmpty()) return false;
        active = params;
        begin(queue.size(), true);
        new Thread(() -> {
            // Avoid even starting a root shell when all selected APKs are unchanged.
            queue.removeIf(pkg -> {
                long stamp = version(this, pkg);
                if (!processed(this, pkg, stamp)) return false;
                skipped++;
                done++;
                report.add(pkg + (stamp == 0 ? " · не установлено" : " · без изменений"));
                return true;
            });
            if (queue.isEmpty()) status = "Без изменений";
            else if (!cancel) runQueue(this, queue, () -> {});
            else status = "Остановлено";
            new Handler(Looper.getMainLooper()).post(() -> {
                running = false;
                automatic = false;
                String time = new java.text.SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(new Date());
                if (!packages(this).isEmpty()) prefs(this).edit().putString("last",
                        time + " · " + status + " · " + done + "/" + total + " · Ошибок " + errors).apply();
                if (active == params) {
                    active = null;
                    jobFinished(params, false);
                }
            });
        }, "dexflow-auto").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (active != params) return false;
        active = null;
        cancel = true;
        return true;
    }
}
