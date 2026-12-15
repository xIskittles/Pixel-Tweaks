package dev.pixelmods.dexflow;

import android.app.*;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class CompilerService extends Service {
    static volatile boolean running, cancel;
    static volatile int total, done, speed, skipped, errors;
    static volatile String status = "Готов к работе", current = "";
    static final List<String> report = Collections.synchronizedList(new ArrayList<>());
    private static final String CHANNEL = "compiler";
    private NotificationManager manager;
    private volatile java.lang.Process process;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if ("cancel".equals(intent.getAction())) {
            cancel = true;
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        ArrayList<String> queue = intent.getStringArrayListExtra("packages");
        if (queue == null || queue.isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        cancel = false;
        report.clear();
        done = speed = errors = skipped = 0;
        total = queue.size();
        status = "Проверка root";
        running = true;
        manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Компиляция", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, notification());
        new Thread(() -> run(queue), "dexflow").start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CompilerService.class)
                .setAction("cancel"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("DexFlow  ·  " + done + " / " + total)
                .setContentText(current.isEmpty() ? status : current).setContentIntent(open)
                .setProgress(total, done, false).setOnlyAlertOnce(true).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Остановить", stop).build()).build();
    }

    private void run(List<String> queue) {
        PowerManager power = getSystemService(PowerManager.class);
        PowerManager.WakeLock lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DexFlow:compile");
        try {
            lock.acquire(TimeUnit.HOURS.toMillis(5));
            process = new ProcessBuilder("su").redirectErrorStream(true).start();
            try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream()));
                 PrintWriter in = new PrintWriter(process.getOutputStream(), true)) {
                in.println("id -u");
                if (!"0".equals(out.readLine())) throw new IOException("root");
                status = "Компиляция";
                for (String pkg : queue) {
                    if (cancel) break;
                    if (new StatFs(Environment.getDataDirectory().getPath()).getAvailableBytes() < 2L * 1024 * 1024 * 1024) {
                        status = "Остановлено · свободно менее 2 ГБ";
                        return;
                    }
                    if (power.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE) {
                        status = "Остановлено · перегрев";
                        return;
                    }
                    if (!pkg.matches("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)*")) {
                        report.add(pkg + " · недопустимое имя");
                        errors++; done++; continue;
                    }
                    current = pkg;
                    manager.notify(1, notification());
                    in.println("cmd package compile -f -m speed --primary-dex -v " + pkg + " 2>&1; echo __DEXFLOW__$?");
                    String line, result = "";
                    boolean compiled = false;
                    while ((line = out.readLine()) != null && !line.startsWith("__DEXFLOW__")) {
                        if (line.contains("actualCompilerFilter=speed, status=PERFORMED")) compiled = true;
                        if (line.startsWith("Final Status: ")) result = line.substring(14).trim();
                    }
                    if (line == null) throw new IOException("root");
                    if (!line.equals("__DEXFLOW__0") || !(result.equals("PERFORMED") || result.equals("SKIPPED"))) {
                        errors++;
                        report.add(pkg + " · ошибка " + result);
                    } else if (compiled) {
                        speed++;
                        report.add(pkg + " · speed");
                    } else {
                        skipped++;
                        report.add(pkg + " · " + (result.equals("SKIPPED") ? "пропущено" : "другой фильтр ART"));
                    }
                    done++;
                }
                in.println("exit");
                status = done == total ? "Готово" : "Остановлено";
            }
        } catch (IOException | RuntimeException e) {
            status = "Нет доступа root или прервана сессия";
        } finally {
            if (process != null) process.destroy();
            if (lock.isHeld()) lock.release();
            current = "";
            running = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    @Override public void onTimeout(int startId, int fgsType) {
        cancel = true;
        if (process != null) process.destroy();
        stopSelf();
    }
}
