package com.justinelouise.krypton;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** A foreground service, so Android leaves the sessions running after the app is closed. */
public final class Keep extends Service {
    private static final int FLAG_IMMUTABLE = 0x04000000;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        if (i != null && "exit".equals(i.getAction())) {
            MainActivity.exitAll(this);
            return START_NOT_STICKY;
        }
        Notification.Builder b = new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 26) {
            try {   // by reflection so that an older android.jar still compiles
                Class<?> channel = Class.forName("android.app.NotificationChannel");
                Object c = channel.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance("sessions", "Sessions", 2);   // 2 = low importance, silent
                NotificationManager.class.getMethod("createNotificationChannel", channel)
                        .invoke(getSystemService(NOTIFICATION_SERVICE), c);
                Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, "sessions");
            } catch (Exception ignored) {
            }
        }
        int n = MainActivity.tabs.size();
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), FLAG_IMMUTABLE);
        PendingIntent exit = PendingIntent.getService(this, 1, new Intent(this, Keep.class).setAction("exit"), FLAG_IMMUTABLE);
        startForeground(1, b.setSmallIcon(R.drawable.ic_terminal).setContentTitle("Krypton")
                .setContentText(n + (n == 1 ? " session running" : " sessions running"))
                .setContentIntent(open).setOngoing(true)
                .addAction(R.drawable.ic_terminal, "Exit", exit).build());
        return START_NOT_STICKY;
    }
}
