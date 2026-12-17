package com.dani.twradio;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

/**
 * Jancar units (AutoChips AC8227L "alps 8227L_demo" and relatives): the radio through the
 * system service com.jancar.services ("IVI services"), bound with the action
 * com.jancar.services.action.radio. Its Binder interface (com.jancar.services.radio.IRadio)
 * is spoken here directly, method by transaction number, as publicly described:
 *
 *   IRadio   1 open(callback, package)   2 close   3 setFreq(f)   4 getFreq   5 setBand(b)
 *            6 getBand   8 scanUp(n)   9 scanDown(n)   12 step(dir)   15 selectRdsAf(on)
 *            28 mute   29 unMute   32 isStereo   33 setDistanceMode(on)   34 getDistanceMode
 *   callback (com.jancar.services.radio.IRadioCallback)
 *            1 onSetFreq(f)   2 onPowerOn   3 onPowerOff   4 onFreqChanged(f)   6/7/8 scan start/end/abort
 *            9 onSignalUpdate(f, s)   21 onRdsPsChanged(pi, f, text)   22 onRdsRtChanged(pi, f, text)
 *            29 onStereo(f, on)
 *
 * Frequencies there are in kHz (97.5 MHz = 97500); ours are 10 kHz for FM, so ×10 / ÷10.
 * Band: FM 1, AM 0. On some firmwares setFreq does not move the real tuner; the stock app's
 * own service (com.jancar.radio.FmService, extra "fmradio.freq.valid" in 10 kHz) is told too.
 * What the friend's unit taught us (its own radio app read, 2026-12-17): there the FM chip
 * is driven only by the stock radio app (com.jancar.radio, a system app: it alone may open
 * /dev/fm and route the sound). com.jancar.services is a hub: setFreq is passed on to the
 * apps registered with it, and the stock app registers only once its screen has been open.
 * IRadio.close removes EVERY registered app, the stock radio too; so it is never sent, nor
 * mute. scanUp/scanDown do nothing real there (no tuner of its own): seeking goes to the
 * stock app's service ("fmradio.seek.next/previous"), and its RDS is off by the maker.
 * So: on connecting, the stock radio is opened for a moment (it registers and plays), then
 * this app comes back to the front; from then on the stock app is our engine.
 */
final class JancarLink implements RadioLink {
    static final String PKG = "com.jancar.services";
    private static final String ACTION_RADIO = "com.jancar.services.action.radio";
    private static final String ACTION_MAIN = "com.jancar.services.action.main";
    private static final String T_RADIO = "com.jancar.services.radio.IRadio";
    private static final String T_CB = "com.jancar.services.radio.IRadioCallback";
    private static final int J_FM = 1, J_AM = 0;

    private final RadioCore core;
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IBinder radio;
    private boolean bound, binding, opened;

    JancarLink(RadioCore core, Context app) {
        this.core = core;
        this.app = app;
    }

    @Override public String name() { return Platform.JANCAR; }

    @Override public boolean directTrusted() { return true; }
    /** "scan start" / "scan end" (callbacks 6 and 7) bracket every seek. */
    @Override public boolean reportsSeeking() { return true; }

    // ---------- connection ----------

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            binding = false;
            radio = b;
            core.log("Jancar: connected to " + n.flattenToShortString());
            openRadio();
            core.linkUp();
            requestState();
            if (RadioCore.isFmRaw(core.freq)) stockService(null, core.freq);   // opens the sound
            wakeStockOnce();
        }

        @Override public void onServiceDisconnected(ComponentName n) {
            radio = null;
            opened = false;
            core.log("Jancar: service disconnected");
            core.linkDown("com.jancar.services disconnected");
        }
    };

    @Override public synchronized boolean open() {
        if (radio != null || binding) return true;
        try {
            try {
                Intent boot = new Intent(ACTION_MAIN).setPackage(PKG);
                app.startService(boot);
            } catch (Throwable t) {
                core.log("Jancar: main service " + t.getClass().getSimpleName());
            }
            Intent i = new Intent(ACTION_RADIO).setPackage(PKG);
            binding = bound = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            core.log("Jancar: binding radio service … " + (bound ? "ok" : "refused"));
            if (!bound) core.linkDown("com.jancar.services radio not reachable");
            return bound;
        } catch (Throwable t) {
            binding = false;
            core.log("Jancar: bind error " + t);
            core.linkDown(String.valueOf(t));
            return false;
        }
    }

    @Override public synchronized void close() {
        // never IRadio.close (2): it unregisters every app, the stock radio (our engine) too
        try { if (bound) app.unbindService(conn); } catch (Throwable ignored) { }
        bound = binding = opened = false;
        radio = null;
    }

    /** Once per run of this app: the stock radio opened for a moment, then we come back. */
    private static boolean stockWoken;

    private void wakeStockOnce() {
        if (stockWoken || !MainActivity.shown) return;
        Intent go = app.getPackageManager().getLaunchIntentForPackage("com.jancar.radio");
        if (go == null) { core.log("Jancar: stock radio has no screen to open"); stockWoken = true; return; }
        stockWoken = true;
        try {
            go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            app.startActivity(go);
            core.log("Jancar: stock radio opened for a moment (it registers and plays)");
        } catch (Throwable t) {
            core.log("Jancar: stock radio did not open " + t.getClass().getSimpleName());
            return;
        }
        main.postDelayed(() -> {
            try {
                Intent back = new Intent(app, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                app.startActivity(back);
            } catch (Throwable ignored) { }
            // the stock app now listens: put it on our frequency
            if (RadioCore.isFmRaw(core.freq)) { call(3, toJancar(core.freq)); stockService(null, core.freq); }
            call(29);
        }, 1800);
    }

    /** open(callback, our package): the service starts the tuner and reports to us. */
    private void openRadio() {
        if (radio == null) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(T_RADIO);
            d.writeStrongBinder(cb);
            d.writeString(app.getPackageName());
            radio.transact(1, d, r, 0);
            r.readException();
            opened = true;
            core.log("> jancar open");
            call(29);   // unMute
        } catch (Throwable t) {
            core.log("Jancar: open failed " + t);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    // ---------- calls ----------

    /** A call with int arguments (or none); returns the int reply, or -1. */
    private int call(int code, int... ints) {
        if (radio == null) { core.log("Jancar: not connected, dropped call " + code); return -1; }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(T_RADIO);
            for (int v : ints) d.writeInt(v);
            radio.transact(code, d, r, 0);
            r.readException();
            int out = r.dataAvail() >= 4 ? r.readInt() : -1;
            core.log("> jancar " + code + (ints.length > 0 ? " " + java.util.Arrays.toString(ints) : "") + (out != -1 ? " → " + out : ""));
            return out;
        } catch (Throwable t) {
            core.log("Jancar: call " + code + " failed " + t);
            if (t instanceof android.os.DeadObjectException) { close(); core.linkDown("dead"); }
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private void callBool(int code, boolean on) { call(code, on ? 1 : 0); }

    private static int toJancar(int raw) { return RadioCore.isFmRaw(raw) ? raw * 10 : raw; }

    /** Their frequency to ours, whatever unit a firmware happens to use. */
    private static int fromJancar(int f) {
        if (f >= 60000) return f / 10;                // kHz: 97500 → 9750
        if (f >= 6000 && f <= 11000) return f;        // already 10 kHz
        if (f >= 600 && f <= 1100) return f * 10;     // 100 kHz: 975 → 9750
        return f;                                     // AM in kHz
    }

    /** The stock radio's own service: on some firmwares it alone moves the tuner. */
    private void stockService(String action, int freq10k) {
        try {
            Intent i = action == null ? new Intent() : new Intent(action);
            i.setComponent(new ComponentName("com.jancar.radio", "com.jancar.radio.FmService"));
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            if (freq10k > 0) i.putExtra("fmradio.freq.valid", freq10k);
            app.startService(i);
            core.log("> jancar FmService " + (action == null ? "freq " + freq10k : action));
        } catch (Throwable t) {
            core.log("Jancar: FmService " + t.getClass().getSimpleName());
        }
    }

    @Override public void requestState() {
        int f = call(4);
        if (f > 0) core.onFrequency(fromJancar(f));
        int b = call(6);
        if (b >= 0) core.band = b == J_AM ? 2 : 0;
        int st = call(32);
        if (st >= 0) flag(0x10, st != 0);
        int dm = call(34);
        if (dm >= 0) flag(0x08, dm == 0);
        core.changed();
    }

    private int tuneGen;

    /**
     * IRadio.setFreq moves the tuner at once, and the stock app's service is told the same
     * frequency right after. On the friend's unit (AC8227L, 2026-12-16) the sound comes only
     * through that service: build 48 always told it and played; from build 52 it was told only
     * when setFreq failed, the tuner moved but nothing was heard. A burst of presses tells it
     * once, the last frequency, so the buttons stay quick.
     */
    @Override public void tune(final int raw) {
        final int g = ++tuneGen;
        call(3, toJancar(raw));
        if (RadioCore.isFmRaw(raw)) main.postDelayed(() -> { if (g == tuneGen) stockService(null, raw); }, 150);
        main.postDelayed(() -> {
            if (g != tuneGen) return;
            int f = call(4);
            core.onFrequency(f > 0 ? fromJancar(f) : raw);
            core.changed();
        }, 500);
    }

    private int seekFrom, seekGen;

    /**
     * The stock radio's own seek ("fmradio.seek.next/previous"): on these units IRadio.scanUp
     * has no tuner behind it. While it runs, "seeking" is shown; the stop is known when the
     * frequency reported by the hub moves and then stays (polled too, in case no report comes).
     */
    @Override public void seek(boolean up) {
        tuneGen++;                     // a stock-service tune still on its way must not undo the seek
        final int g = ++seekGen;
        seekFrom = core.freq;
        flag(0x80, true);
        core.changed();
        stockService(up ? "fmradio.seek.next" : "fmradio.seek.previous", 0);
        pollSeek(g, 0, seekFrom, 0);
    }

    /** Every 400 ms: has the hub's frequency moved and settled? Gives up after 8 s. */
    private void pollSeek(final int g, final int tries, final int last, final int still) {
        main.postDelayed(() -> {
            if (g != seekGen || (core.statusFlags & 0x80) == 0) return;
            int f = call(4);
            int now = f > 0 ? fromJancar(f) : core.freq;
            if (now != core.freq && now > 0) core.onFrequency(now);
            boolean moved = now != seekFrom;
            int st = now == last ? still + 1 : 0;
            if ((moved && st >= 2) || tries >= 20) {
                flag(0x80, false);
                core.log("< jancar seek stopped at " + RadioCore.formatFreq(now) + (moved ? "" : " (did not move)"));
                core.changed();
                return;
            }
            core.changed();
            pollSeek(g, tries + 1, now, st);
        }, 400);
    }

    /** After a seek has stopped and stayed: the stock service is told where, so the sound follows. */
    private void soundAfterSeek() {
        final int at = core.freq;
        main.postDelayed(() -> {
            if ((core.statusFlags & 0x80) == 0 && core.freq == at && RadioCore.isFmRaw(at)) stockService(null, at);
        }, 1200);
    }

    private long lastProgressDraw;

    /** A tenth up or down, through tune (the hub's own step has no tuner behind it here). */
    @Override public void step(boolean up) {
        if (core.isAm() || core.freq <= 0) { call(12, up ? 1 : -1); return; }
        int f = core.freq + (up ? 10 : -10);
        if (f > 10800) f = 8750;
        if (f < 8750) f = 10800;
        tune(f);
    }
    @Override public void browseScan() { core.log("Jancar: browse scan not offered"); }
    @Override public void setBand(int band) { call(5, band == 2 ? J_AM : J_FM); }
    @Override public void gotoPreset(int index) { core.log("Jancar: presets are the app's own"); }
    @Override public void setAf(boolean on) { callBool(15, on); if (on) core.rdsFlags |= 0x40; else core.rdsFlags &= ~0x40; core.changed(); }
    @Override public void setReg(boolean on) { core.log("Jancar: REG is not offered"); }

    /** Distance mode true = far stations (DX), so LOC on = distance mode off. */
    @Override public void setLoc(boolean on) { callBool(33, !on); flag(0x08, on); core.changed(); }

    /** Open, unmute, and wake the stock service on the current frequency: it opens the sound. */
    @Override public void takeAudio() {
        if (!opened) openRadio(); else call(29);
        if (RadioCore.isFmRaw(core.freq)) stockService(null, core.freq);
    }

    /** Nothing is sent: IRadio.close would cut off the stock radio, our engine (see the top). */
    @Override public void radioOff() {
        core.log("Jancar: radio off asked, the stock radio keeps the hub (nothing sent)");
    }

    @Override public void setForeground(boolean fg) { }

    @Override public void raw(int what, int a1, int a2, int argc) {
        core.log("Jancar: raw TopWay message " + what + " ignored");
    }

    private void flag(int bit, boolean on) {
        core.statusFlags = on ? core.statusFlags | bit : core.statusFlags & ~bit;
    }

    // ---------- callbacks ----------

    private final Binder cb = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(T_CB);
                return true;
            }
            try {
                data.enforceInterface(T_CB);
                final int c = code;
                int a = 0, b = 0, p3 = 0;
                String s = null;
                switch (code) {
                    case 1: case 4: a = data.readInt(); break;                       // freq
                    case 5: case 9: a = data.readInt(); b = data.readInt(); break;   // freq, strength (5: while scanning)
                    case 23: a = data.readInt(); b = data.readInt(); break;          // pi, freq (+ pty, tp, ta)
                    case 21: case 22: a = data.readInt(); b = data.readInt(); s = data.readString(); break; // pi, freq, text
                    case 29: a = data.readInt(); b = data.readInt(); break;          // freq, stereo
                    case 6: case 7: case 8: a = data.readInt(); break;               // scanAll flag
                    default: break;
                }
                if (reply != null) reply.writeNoException();
                final int fa = a, fb = b;
                final String fs = s;
                main.post(() -> onCallback(c, fa, fb, fs));
            } catch (Throwable t) {
                core.log("Jancar: bad callback " + code + " " + t);
                if (reply != null) reply.writeNoException();
            }
            return true;
        }
    };

    private void onCallback(int code, int a, int b, String s) {
        core.count(9800 + code);
        switch (code) {
            case 1: case 4:
                if (a > 0) {
                    int f = fromJancar(a);
                    core.onFrequency(f);
                    core.band = RadioCore.isFmRaw(f) ? 0 : 2;
                }
                core.log("< jancar freq " + a);
                break;
            case 2: core.radioOn = true; core.log("< jancar power on"); break;
            case 3: core.radioOn = false; core.log("< jancar power off"); break;
            case 5: {
                // the tuner passing a frequency while it seeks: follow it, quietly
                int f = fromJancar(a);
                if (f > 0) core.onFrequency(f);
                long now = android.os.SystemClock.elapsedRealtime();
                if (now - lastProgressDraw < 150) return;
                lastProgressDraw = now;
                break;
            }
            case 6: core.log("< jancar scan start"); break;
            case 7: case 8: {
                // the hub's own scan (no tuner on some units): our seek is followed by polling
                int f = call(4);
                if (f > 0) core.onFrequency(fromJancar(f));
                core.log("< jancar scan end at " + (f > 0 ? RadioCore.formatFreq(fromJancar(f)) : "?"));
                soundAfterSeek();
                break;
            }
            case 23:
                if (a != 0 && (a & 0xFFFF) != core.pi) {
                    core.onPi(a & 0xFFFF);
                    core.log("< jancar PI " + Integer.toHexString(a & 0xFFFF));
                }
                break;
            case 9: break;   // signal strength, very frequent: not logged
            case 21:
                if (a != 0) core.onPi(a & 0xFFFF);
                core.onPs(s);
                core.log("< jancar PS \"" + s + "\" pi=" + Integer.toHexString(a));
                break;
            case 22: core.rt = s == null ? "" : s.trim(); if (!core.rt.isEmpty()) core.rdsAlive(); break;
            case 29: flag(0x10, b != 0); break;
            default: core.log("< jancar callback " + code);
        }
        core.changed();
    }
}
