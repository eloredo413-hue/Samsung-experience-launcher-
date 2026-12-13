package com.sehome.classic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Keeps the app, and with it the emulator, alive while Android runs in the background. */
public class EmuService extends Service {
    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        // startForegroundService() requires startForeground() every time, even when the
        // emulator has already stopped; otherwise Android kills the whole app.
        EmuSession s = EmuSession.current;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("run", "Running emulator", NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, "run");
        } else {
            b = new Notification.Builder(this);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, EmulatorActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(s != null ? "Android " + s.version.name + " is running" : "Early Android")
                .setContentText("Tap to return to it")
                .setContentIntent(open)
                .setOngoing(true);
        startForeground(1, b.build());
        if (s == null || !s.running()) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
