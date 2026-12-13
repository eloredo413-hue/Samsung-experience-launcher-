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
        EmuSession s = EmuSession.current;
        if (s == null) { stopSelf(); return START_NOT_STICKY; }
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
                .setContentTitle("Android " + s.version.name + " is running")
                .setContentText("Tap to return to it")
                .setContentIntent(open)
                .setOngoing(true);
        startForeground(1, b.build());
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
