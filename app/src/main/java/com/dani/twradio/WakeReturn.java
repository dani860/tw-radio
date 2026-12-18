package com.dani.twradio;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Back to this app when the car starts again, if it was on screen when the car stopped.
 *
 * When the car is switched off the unit sleeps, and on waking the system brings back the
 * stock radio app (it owns the "radio" source). We remember whether our screen was in
 * front when the car stopped, and on wake (screen on, or a fresh boot) bring it to the
 * front, a moment after the stock app has come up.
 *
 * Starting a screen from the background needs "display over other apps" on Android 10+;
 * the settings ask for it. Every attempt is logged.
 */
final class WakeReturn {
    private static WakeReturn instance;

    /** True while one of our screens is on top. */
    static volatile boolean resumed;
    private static final java.util.Set<Integer> shown = new java.util.HashSet<>();
    private static long stoppedAt, screenOffAt;

    private final Context app;
    private final Store store;
    private final RadioCore core = RadioCore.get();

    static synchronized WakeReturn get(Context c) {
        if (instance == null) instance = new WakeReturn(c.getApplicationContext());
        return instance;
    }

    private WakeReturn(Context app) {
        this.app = app;
        this.store = Store.get(app);
    }

    /** From RadioService: listen for the screen going off and on. */
    void start() {
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) onSleep();
                else onWake("screen on");
            }
        }, f);
    }

    // ---------- from MainActivity ----------

    void onResume(Object screen) {
        shown.add(System.identityHashCode(screen));
        resumed = true;
        if (!store.inFront) { store.inFront = true; store.save(); }
    }

    /** Left the screen. Whether the user left or the car stopped is decided at sleep / here. */
    void onStop(Object screen, boolean screenOn) {
        shown.remove(System.identityHashCode(screen));
        resumed = !shown.isEmpty();
        if (resumed) return;   // moved to another screen of ours
        stoppedAt = SystemClock.elapsedRealtime();
        if (screenOn) {
            // Maybe the user went to another app, maybe the car is being switched off (on these
            // units the screen can stay on for a while after the key is turned, and the system
            // shows its own screens first). Only a whole minute in another app, with the screen
            // on all along, counts as "the user left the radio".
            final long left = stoppedAt;
            core.post(() -> {
                if (!resumed && stoppedAt == left && screenOffAt < left) {
                    store.inFront = false;
                    store.save();
                    core.log("wake: the user stayed in another app; no return on the next start");
                }
            }, 60000);
        }
    }

    /** Back on the main screen closed the radio: nothing to come back to. */
    void onClosed() {
        store.inFront = false;
        store.save();
    }

    // ---------- sleep / wake ----------

    private void onSleep() {
        screenOffAt = SystemClock.elapsedRealtime();
        // our screen was in front, or left it only moments before the car stopped
        boolean ours = resumed || screenOffAt - stoppedAt < 60000;
        if (ours != store.inFront) { store.inFront = ours; store.save(); }
        core.log("sleep: our screen " + (ours ? "was in front" : "was not in front"));
    }

    /** After wake or boot: bring our screen back, twice (the stock app may come up late). */
    void onWake(String why) {
        if (!store.returnToApp || !store.inFront) return;
        core.log("wake (" + why + "): returning to the radio screen");
        // the stock radio comes up at its own pace: try again a few times, until ours is in front
        for (long ms : new long[]{1200, 2500, 4000, 6000, 9000, 13000, 18000}) core.post(this::bringToFront, ms);
    }

    private long lastBring;

    private void bringToFront() {
        if (resumed) return;
        if (SystemClock.elapsedRealtime() - lastBring < 900) return;
        lastBring = SystemClock.elapsedRealtime();
        boolean overlay = true;
        try { overlay = Settings.canDrawOverlays(app); } catch (Throwable ignored) { }
        try {
            Intent i = new Intent(app, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            app.startActivity(i);
            core.log("wake: opened the radio screen" + (overlay ? "" : " (no 'display over other apps': Android may block it)"));
        } catch (Throwable t) {
            core.log("wake: could not open the radio screen: " + t);
        }
    }

    static boolean canOpenFromBackground(Context c) {
        try { return Settings.canDrawOverlays(c); } catch (Throwable t) { return true; }
    }
}
