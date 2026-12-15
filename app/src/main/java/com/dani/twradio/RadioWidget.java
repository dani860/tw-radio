package com.dani.twradio;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen widget: station name, frequency, previous / next button. */
public class RadioWidget extends AppWidgetProvider {

    static final String NEXT = "com.dani.twradio.NEXT";
    static final String PREV = "com.dani.twradio.PREV";

    private static String lastTitle = "רדיו", lastSub = "";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        push(c, m, ids, lastTitle, lastSub);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
        if (!NEXT.equals(a) && !PREV.equals(a)) return;
        try {
            c.startForegroundService(new Intent(c, RadioService.class));
        } catch (Exception ignored) { }
        RadioCore.get().connect();
        Controller ctl = Controller.get(c);
        ctl.core.takeAudio();
        ctl.stepList(NEXT.equals(a));
    }

    static void updateAll(Context c, String title, String sub) {
        lastTitle = title;
        lastSub = sub;
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, RadioWidget.class));
        if (ids.length > 0) push(c, m, ids, title, sub);
    }

    private static void push(Context c, AppWidgetManager m, int[] ids, String title, String sub) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_radio);
        try {
            v.setImageViewBitmap(R.id.w_art, WidgetArt.draw(c, title, RadioCore.get().freq, sub));
        } catch (Throwable e) {
            RadioCore.get().log("widget art: " + e);
        }
        v.setOnClickPendingIntent(R.id.w_next, action(c, NEXT, 1));
        v.setOnClickPendingIntent(R.id.w_prev, action(c, PREV, 2));
        v.setOnClickPendingIntent(R.id.w_body, PendingIntent.getActivity(c, 3,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        m.updateAppWidget(ids, v);
    }

    private static PendingIntent action(Context c, String a, int code) {
        Intent i = new Intent(c, RadioWidget.class).setAction(a);
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
