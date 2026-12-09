package com.dani.twradio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Keeps the radio connection, steering-wheel keys and station learning alive
 * while the screen shows other apps (navigation etc.).
 */
public class RadioService extends Service {

    private static final String CH = "radio";

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "רדיו", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("רדיו פעיל")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        startForeground(1, n);
        RadioCore core = RadioCore.get();
        core.connect();
        core.startWatchdog();
        Controller ctl = Controller.get(this);
        core.post(ctl::resumeLast, 4000);
        LocationTracker.get().start(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
