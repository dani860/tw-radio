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

import java.util.Arrays;

/**
 * FYT / SYU units: the radio through the system service com.syu.ms (app.ToolkitService),
 * written from the public descriptions of its Binder interface (no FYT code):
 *
 *   IRemoteToolkit  "com.syu.ipc.IRemoteToolkit"  1 getRemoteModule(int) → IRemoteModule
 *   IRemoteModule   "com.syu.ipc.IRemoteModule"   1 cmd(code, int[], float[], String[])  one-way
 *                                                  3 register(callback, code, flag)        one-way
 *                                                  4 unregister(callback, code)            one-way
 *   IModuleCallback "com.syu.ipc.IModuleCallback" 1 update(code, int[], float[], String[]) one-way
 *
 *   module 0 main: cmd 0 [1] = radio is the sound source, [0] = leave; update 0 = source
 *   module 1 radio: cmd 3/4 step, 5/6 seek, 7 preset, 9 scan, 11 band (-3 FM, -2 AM),
 *                   13 [3, freq] tune, 18 [2] LOC toggle, 20 [2] AF toggle
 *                   update 0 band, 1 frequency, 6 AF, 13 radiotext, 16 range [min,max,step,n],
 *                   20 scanning, 21 stereo, 22 seek state, 23 local, 26 PS name
 *
 * FM is in 10 kHz units like ours, AM in kHz. On radio types 3 and 4 the FM chip is run by
 * the stock radio app, so it has to be open for commands to work; that is noted in the log.
 * Untested on a real FYT unit: every call and every update is logged for the first trial.
 */
final class FytLink implements RadioLink {
    private static final String T_TOOLKIT = "com.syu.ipc.IRemoteToolkit";
    private static final String T_MODULE = "com.syu.ipc.IRemoteModule";
    private static final String T_CALLBACK = "com.syu.ipc.IModuleCallback";
    private static final int M_MAIN = 0, M_RADIO = 1;
    private static final int[] RADIO_UPDATES = {0, 1, 2, 3, 6, 13, 15, 16, 20, 21, 22, 23, 26, 27, 28};

    private final RadioCore core;
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IBinder radio, mainModule;
    private boolean bound, binding;
    private int source = -1;

    FytLink(RadioCore core, Context app) {
        this.core = core;
        this.app = app;
    }

    @Override public String name() { return Platform.FYT; }

    @Override public boolean directTrusted() { return true; }

    // ---------- connection ----------

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder toolkit) {
            binding = false;
            try {
                mainModule = module(toolkit, M_MAIN);
                radio = module(toolkit, M_RADIO);
                if (radio == null) throw new IllegalStateException("no radio module");
                for (int u : RADIO_UPDATES) register(radio, radioCb, u);
                if (mainModule != null) register(mainModule, mainCb, 0);
                String type = prop("sys.fyt.radio_type");
                core.log("FYT: connected to com.syu.ms, radio module ready (radio_type=" + type + ")");
                if ("3".equals(type) || "4".equals(type))
                    core.log("FYT: radio_type " + type + ": the stock radio app runs the FM chip; commands may need it open");
                core.linkUp();
            } catch (Throwable t) {
                core.log("FYT: module error " + t);
                core.linkDown(String.valueOf(t));
            }
        }

        @Override public void onServiceDisconnected(ComponentName n) {
            radio = mainModule = null;
            core.log("FYT: com.syu.ms disconnected");
            core.linkDown("com.syu.ms disconnected");
        }
    };

    @Override public synchronized boolean open() {
        if (radio != null) return true;
        if (binding) return true;
        try {
            Intent i = new Intent("com.syu.ms.toolkit");
            i.setPackage("com.syu.ms");
            binding = bound = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            if (!bound) {
                i = new Intent().setClassName("com.syu.ms", "app.ToolkitService");
                binding = bound = app.bindService(i, conn, Context.BIND_AUTO_CREATE);
            }
            core.log("FYT: binding com.syu.ms … " + (bound ? "ok" : "refused"));
            if (!bound) core.linkDown("com.syu.ms not reachable");
            return bound;
        } catch (Throwable t) {
            binding = false;
            core.log("FYT: bind error " + t);
            core.linkDown(String.valueOf(t));
            return false;
        }
    }

    @Override public synchronized void close() {
        try { if (bound) app.unbindService(conn); } catch (Throwable ignored) { }
        bound = binding = false;
        radio = mainModule = null;
    }

    private static IBinder module(IBinder toolkit, int id) throws Exception {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(T_TOOLKIT);
            d.writeInt(id);
            toolkit.transact(1, d, r, 0);
            r.readException();
            return r.readStrongBinder();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private void register(IBinder module, Binder cb, int code) {
        Parcel d = Parcel.obtain();
        try {
            d.writeInterfaceToken(T_MODULE);
            d.writeStrongBinder(cb);
            d.writeInt(code);
            d.writeInt(1);
            module.transact(3, d, null, IBinder.FLAG_ONEWAY);
        } catch (Throwable t) {
            core.log("FYT: register " + code + " failed " + t);
        } finally {
            d.recycle();
        }
    }

    private void cmd(IBinder module, int code, int... ints) {
        if (module == null) { core.log("FYT: not connected, dropped cmd " + code); return; }
        Parcel d = Parcel.obtain();
        try {
            d.writeInterfaceToken(T_MODULE);
            d.writeInt(code);
            d.writeIntArray(ints);
            d.writeFloatArray(null);
            d.writeStringArray(null);
            module.transact(1, d, null, IBinder.FLAG_ONEWAY);
            core.log("> fyt " + (module == radio ? "radio" : "main") + " cmd " + code + " " + Arrays.toString(ints));
        } catch (Throwable t) {
            core.log("FYT: cmd " + code + " failed " + t + " – reconnecting");
            close();
            core.linkDown(String.valueOf(t));
        } finally {
            d.recycle();
        }
    }

    // ---------- commands ----------

    @Override public void requestState() {
        // registering again makes the service send the current values
        if (radio != null) for (int u : RADIO_UPDATES) register(radio, radioCb, u);
    }

    @Override public void tune(int raw) { cmd(radio, 13, 3, raw); }
    @Override public void seek(boolean up) { cmd(radio, up ? 5 : 6); }
    @Override public void step(boolean up) { cmd(radio, up ? 3 : 4); }
    @Override public void browseScan() { cmd(radio, 9); }
    @Override public void setBand(int band) { cmd(radio, 11, band == 2 ? -2 : -3); }
    @Override public void gotoPreset(int index) { cmd(radio, 7, core.isAm() ? index : 65536 + index); }

    /** AF and LOC only toggle (value 2), so send it only when the state differs. */
    @Override public void setAf(boolean on) { if (core.afOn() != on) cmd(radio, 20, 2); }
    @Override public void setLoc(boolean on) { if (core.locOn() != on) cmd(radio, 18, 2); }
    @Override public void setReg(boolean on) { core.log("FYT: REG is not offered"); }

    private int audioTries = 0;

    @Override public void takeAudio() {
        audioTries = 0;
        main.removeCallbacks(audioRetry);
        cmd(mainModule, 0, 1);
        main.postDelayed(audioRetry, 300);
    }

    /** Like the stock app: ask again until the service reports the radio as the source. */
    private final Runnable audioRetry = new Runnable() {
        @Override public void run() {
            if (source == 1 || ++audioTries > 6) return;
            cmd(mainModule, 0, 1);
            main.postDelayed(this, 1000);
        }
    };

    @Override public void radioOff() {
        main.removeCallbacks(audioRetry);
        if (source == 1) cmd(mainModule, 0, 0);
    }

    @Override public void setForeground(boolean fg) { }

    @Override public void raw(int what, int a1, int a2, int argc) {
        core.log("FYT: raw TopWay message " + what + " ignored");
    }

    // ---------- updates ----------

    /** One callback object per module; update() arrives on a Binder thread. */
    private final Binder radioCb = new Callback(true), mainCb = new Callback(false);

    private final class Callback extends Binder {
        private final boolean isRadio;
        Callback(boolean isRadio) { this.isRadio = isRadio; }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) {
                if (reply != null) reply.writeString(T_CALLBACK);
                return true;
            }
            if (code != 1) return false;
            try {
                data.enforceInterface(T_CALLBACK);
                final int u = data.readInt();
                final int[] ints = data.createIntArray();
                final float[] flts = data.createFloatArray();
                final String[] strs = data.createStringArray();
                main.post(() -> { if (isRadio) onRadio(u, ints, strs); else onMain(u, ints); });
            } catch (Throwable t) {
                core.log("FYT: bad update " + t);
            }
            return true;
        }
    }

    private static int i0(int[] a) { return a != null && a.length > 0 ? a[0] : 0; }
    private static String s0(String[] a) { return a != null && a.length > 0 && a[0] != null ? a[0] : ""; }

    private void onMain(int u, int[] ints) {
        core.log("< fyt main u=" + u + " " + Arrays.toString(ints));
        core.count(9500 + u);
        if (u == 0) {
            source = i0(ints);
            core.radioOn = source == 1;
            core.onSource(source == 1 || source == 11, source);
            core.changed();
        }
    }

    private void onRadio(int u, int[] ints, String[] strs) {
        core.log("< fyt radio u=" + u + " " + Arrays.toString(ints) + (strs == null ? "" : " " + Arrays.toString(strs)));
        core.count(9000 + u);
        int v = i0(ints);
        switch (u) {
            case 1:
                if (v > 0) {
                    core.onFrequency(v);
                    core.band = RadioCore.isFmRaw(v) ? 0 : 2;
                }
                break;
            case 6: core.rdsFlags = v != 0 ? core.rdsFlags | 0x40 : core.rdsFlags & ~0x40; core.rdsSeen = true; break;
            case 13: core.rt = s0(strs).trim(); if (!core.rt.isEmpty()) core.rdsAlive(); break;
            case 16:
                if (ints != null && ints.length >= 3) {
                    core.rangeInfo = "fyt " + Arrays.toString(ints);
                    if (RadioCore.isFmRaw(ints[1])) { core.fmMin = ints[0]; core.fmMax = ints[1]; core.fmStep = ints[2]; }
                    else { core.amMin = ints[0]; core.amMax = ints[1]; core.amStep = ints[2]; }
                }
                break;
            case 20:
            case 22: flag(0x80, v != 0); break;
            case 21: flag(0x10, v != 0); break;
            case 23: flag(0x08, v != 0); break;
            case 26: core.onPs(s0(strs)); break;
            case 28: core.log("FYT: command forwarded to the stock radio app (radio_type 3/4)"); break;
        }
        core.changed();
    }

    private void flag(int bit, boolean on) {
        core.statusFlags = on ? core.statusFlags | bit : core.statusFlags & ~bit;
    }

    private static String prop(String k) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class).invoke(null, k);
            return v == null ? "" : v.toString().trim();
        } catch (Throwable e) {
            return "";
        }
    }
}
