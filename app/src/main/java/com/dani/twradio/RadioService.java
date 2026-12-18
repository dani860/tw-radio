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

    private static final String CH = MediaLink.CHANNEL;
    private MediaLink link;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "רדיו", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, MediaLink.notification(this, "רדיו פעיל", ""));
        RadioCore core = RadioCore.get();
        core.setContext(this);
        core.connect();
        core.startWatchdog();
        Controller ctl = Controller.get(this);
        core.post(ctl::resumeLast, 4000);
        LocationTracker.get().start(this);
        link = new MediaLink(this, ctl);
        WakeReturn w = WakeReturn.get(this);
        w.start();
        w.onWake("service start");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    /** Swiped away from the recent-apps list: switch the radio off and stop. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        WakeReturn.get(this).onClosed();   // closed on purpose: no return on the next start
        Store.get(this).saveNow();
        RadioCore.get().radioOff();
        stopForeground(true);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
