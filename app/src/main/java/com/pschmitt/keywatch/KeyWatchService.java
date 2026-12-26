// SPDX-License-Identifier: GPL-3.0-or-later
package com.pschmitt.keywatch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.SystemClock;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keeps the key watcher running on the TV: connects to the TV's own adb, installs the script, starts it, and
 * checks every minute that it is still there and alive. A foreground service so it is not cut short after boot.
 */
public class KeyWatchService extends Service {
    private static final String CHANNEL = "keywatch";
    private static final long CHECK_MS = 60_000;
    private static final long RETRY_MS = 15_000;
    static final Health HEALTH = new Health();
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "KeyWatch", NotificationManager.IMPORTANCE_MIN));
        showState();
        if (RUNNING.compareAndSet(false, true)) {
            Thread loop = new Thread(this::loop, "keywatch");
            loop.setDaemon(true);
            loop.start();
        }
        return START_STICKY;
    }

    /** Starts in the foreground, or updates the notification when it already is. */
    private void showState() {
        String text = HEALTH.state().text;
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_keywatch)
                .setContentTitle("KeyWatch")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build();
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
    }

    private void loop() {
        KeyLog log = new KeyLog(this);
        // During an outage only Health decides what is logged.
        Shell shell = new Shell(this, line -> {
            if (!HEALTH.failing()) log.add(line);
        });
        log.add("service started");
        while (true) {
            long wait = CHECK_MS;
            Health.State before = HEALTH.state();
            String line;
            try {
                String watcher = check(shell, log);
                if ("alive".equals(watcher) || "started".equals(watcher) || "unstuck".equals(watcher)) {
                    line = HEALTH.ok(SystemClock.elapsedRealtime());
                    if ("started".equals(watcher)) log.add("watcher started");
                    if ("unstuck".equals(watcher)) log.add("watcher read a remote that was gone, reconnected it");
                } else if ("no remote".equals(watcher)) {
                    line = HEALTH.failed(Health.State.NO_REMOTE, "remote not found", SystemClock.elapsedRealtime());
                    wait = RETRY_MS;
                } else {
                    line = HEALTH.failed(Health.State.NO_WATCHER, "watcher: " + watcher, SystemClock.elapsedRealtime());
                    wait = RETRY_MS;
                }
            } catch (Exception e) {
                line = HEALTH.failed(Health.State.NO_ADB, "adb: " + e, SystemClock.elapsedRealtime());
                shell.close();
                wait = RETRY_MS;
            }
            if (line != null) log.add(line);
            if (HEALTH.state() != before) showState();
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** Makes sure the current script runs. The script itself is only sent when the TV has none or another one. */
    private String check(Shell shell, KeyLog log) throws Exception {
        String script = Script.build(this);
        String check = Script.checkCommand(script);
        String result = shell.run(check);
        if (!"outdated".equals(result)) return result;
        shell.run(Script.installCommand(script));
        result = shell.run(check);
        if (!"outdated".equals(result)) log.add("script updated");
        return result;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
