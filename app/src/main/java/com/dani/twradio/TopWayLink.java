package com.dani.twradio;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.tw.john.TWUtil;

import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * TopWay units (TS9, TS10, TS18 …): the MCU radio through android.tw.john.TWUtil.
 * Message ids and command codes were taken from the stock com.tw.radio app and checked
 * on a TS10 (UIS7862) with the app's diagnostics.
 */
final class TopWayLink implements RadioLink {

    // ---- message ids ----
    static final int MSG_STATUS = 1025;   // 0x0401
    static final int MSG_PRESET = 1026;   // 0x0402
    static final int MSG_RDS = 1028;      // 0x0404 (flags, PI in high 16 bits of arg1)
    static final int MSG_RT_TEXT = 1029;  // 0x0405 RDS radiotext (NOT the station name)
    static final int MSG_RT = 1030;       // 0x0406
    static final int MSG_SOURCE = 40448;  // 0x9E00
    static final int MSG_KEY = 40449;     // 0x9E01 steering / panel keys
    static final int MSG_ACTIVITY = 40465;// 0x9E11

    private static final short[] IDS = {
            265, 266, 274, 513, 515, 769,
            1025, 1026, 1028, 1029, 1030,
            (short) 40448, (short) 40449
    };

    private final RadioCore core;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TWUtil tw;

    private final Handler mcuHandler = new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message m) { onMessage(m); }
    };

    TopWayLink(RadioCore core) { this.core = core; }

    @Override public String name() { return Platform.TOPWAY; }

    @Override public boolean reportsSeeking() { return true; }

    @Override public synchronized boolean open() {
        if (tw != null) return true;
        try {
            tw = new TWUtil(1);
            int r = tw.open(IDS);
            if (r != 0) core.log("open() returned " + r);
            tw.start();
            tw.addHandler("TwRadioApp", mcuHandler);
            core.log("connected to TWUtil");
            core.linkUp();
            // ask the MCU for the full current state
            tw.write(MSG_STATUS, 255);
            tw.write(MSG_RDS, 255);
            tw.write(MSG_RT, 0);
            return true;
        } catch (Throwable t) {
            tw = null;
            core.log("TWUtil error: " + t);
            core.linkDown(String.valueOf(t));
            return false;
        }
    }

    @Override public synchronized void close() {
        if (tw == null) return;
        try {
            tw.removeHandler("TwRadioApp");
            tw.stop();
            tw.close();
        } catch (Throwable ignored) { }
        tw = null;
        queue.clear();
    }

    // ---------- commands ----------

    /*
     * Command queue: commands go out one at a time with a short gap, so a burst
     * (state query, toggles, tuning) never floods the MCU. A write that throws
     * means the TWUtil link is broken: it is closed and the watchdog reconnects.
     */
    private static final long GAP_MS = 60;
    private final ArrayDeque<int[]> queue = new ArrayDeque<>();
    private boolean pumping = false;

    private void write(int what, int a1, int a2) { enqueue(new int[]{what, a1, a2, 3}); }

    private void write(int what, int a1) { enqueue(new int[]{what, a1, 0, 2}); }

    @Override public void raw(int what, int a1, int a2, int argc) {
        if (argc >= 3) write(what, a1, a2); else write(what, a1);
    }

    private void enqueue(int[] cmd) {
        // 1025,0 = the radio's AUTO STORE: it overwrites every preset in the radio. Never sent.
        if (cmd[0] == 1025 && cmd[1] == 0 && cmd[3] >= 2) { core.log("BLOCKED 1025,0 (auto store would erase presets)"); return; }
        if (tw == null) { core.log("not connected, dropped " + cmd[0] + "," + cmd[1]); return; }
        if (queue.size() > 50) { core.log("queue full, dropped " + cmd[0]); return; }
        queue.add(cmd);
        if (!pumping) { pumping = true; main.post(pump); }
    }

    private final Runnable pump = new Runnable() {
        @Override public void run() {
            int[] c = queue.poll();
            if (c == null || tw == null) { pumping = false; queue.clear(); return; }
            try {
                if (c[3] == 3) tw.write(c[0], c[1], c[2]); else tw.write(c[0], c[1]);
                core.log("> " + c[0] + "," + c[1] + (c[3] == 3 ? "," + c[2] : ""));
            } catch (Throwable t) {
                core.log("write error " + t + " – reconnecting");
                close();
                core.linkDown(String.valueOf(t));
            }
            main.postDelayed(this, GAP_MS);
        }
    };

    @Override public void requestState() { write(MSG_STATUS, 255); }
    @Override public void tune(int raw) { write(MSG_PRESET, 255, raw); }
    /** Verified: 1025,1,0 = seek up, 1025,1,1 = seek down. */
    @Override public void seek(boolean up) { write(MSG_STATUS, 1, up ? 0 : 1); }
    /** Verified: 1025,2,0 = step up, 1025,2,1 = step down. */
    @Override public void step(boolean up) { write(MSG_STATUS, 2, up ? 0 : 1); }
    /** Scan without storing presets (1025,0,0 would AUTO-STORE and overwrite presets). */
    @Override public void browseScan() { write(MSG_STATUS, 3, 0); }
    @Override public void setBand(int b) { write(MSG_STATUS, 5, b); }
    @Override public void gotoPreset(int idx) { write(MSG_PRESET, idx, core.band); }
    @Override public void setAf(boolean on) { write(MSG_RDS, 0, on ? 1 : 0); }
    @Override public void setReg(boolean on) { write(MSG_RDS, 3, on ? 1 : 0); }
    @Override public void setLoc(boolean on) { write(MSG_STATUS, 4, on ? 1 : 0); }
    @Override public void takeAudio() { write(MSG_SOURCE, 1); }

    /** Like Back in the stock radio: let the MCU switch the radio off. */
    @Override public void radioOff() { write(MSG_ACTIVITY, 192, 129); }

    /**
     * Tells the system whether the radio screen is in front. The stock app sends
     * 1 in front and 129 when it goes to the background.
     * Log 2026-12-13: every "background" report (40465,192,129) makes the MCU switch the
     * radio off (769 a1=0), and 40448,1 alone does not bring it back; only 40465,192,1
     * does. So while the radio should keep playing we never report "background".
     */
    @Override public void setForeground(boolean fg) {
        if (!fg && core.keepPlaying) { core.log("leaving the screen: radio keeps playing"); return; }
        write(MSG_ACTIVITY, 192, fg ? 1 : 129);
    }

    // ---------- background guard ----------
    // Seen on the TS10 (log 2026-12-09): right after the app leaves the screen the MCU
    // reports 769 a1=0 (radio off) although nobody chose another source. When that
    // happens and the radio is still the selected source, switch it straight back on.
    private long lastRestore = 0;

    private void onRadioOff() {
        if (!core.keepPlaying) return;
        main.postDelayed(() -> {
            long now = SystemClock.elapsedRealtime();
            if (core.radioOn || !core.keepPlaying || !core.sourceIsRadio) return;
            if (now - lastRestore < 8000) { core.log("guard: radio off again, not fighting it"); return; }
            lastRestore = now;
            core.restores++;
            core.log("guard: radio went off without a new source, switching it back on");
            write(MSG_ACTIVITY, 192, 1);
            write(MSG_SOURCE, 1);
        }, 500);
    }

    // ---------- incoming ----------

    private String lastRtLine = "";

    private void onMessage(Message m) {
        String obj = RadioCore.describe(m.obj);
        // the log keeps what tells something: 274 (hundreds of times, the same) is only counted,
        // and the radiotext only when it changes
        String line = "< " + m.what + " a1=" + m.arg1 + " a2=" + m.arg2 + (obj.isEmpty() ? "" : " " + obj);
        if (m.what != 274 && !(m.what == MSG_RT_TEXT && line.equals(lastRtLine))) core.log(line);
        if (m.what == MSG_RT_TEXT) lastRtLine = line;
        core.count(m.what);

        switch (m.what) {
            case MSG_STATUS:
                switch (m.arg1) {
                    case 0: core.statusFlags = m.arg2; break;
                    case 1: core.band = m.arg2; break;
                    case 2:
                        core.onFrequency(m.arg2);
                        if (m.obj instanceof String) core.onPs((String) m.obj);
                        break;
                    case 3: core.levelA = m.arg2; break;   // a number after each tune: maybe the signal (checking)
                    case 4: core.preset = m.arg2; break;
                }
                break;
            case MSG_RT_TEXT:
                if (m.obj instanceof String) {
                    core.rt = ((String) m.obj).trim();
                    if (!core.rt.isEmpty()) core.rdsAlive();
                }
                break;
            case MSG_RT:
                core.rangeInfo = "a1=" + m.arg1 + " a2=" + m.arg2 + (obj.isEmpty() ? "" : " " + obj);
                // Verified on TS10 (log 2026-12-09): arg1 = field index, arg2 = value.
                // 0 region, 1 FM max, 2 FM min, 3 AM max, 4 AM min, 5 FM step, 6 AM step.
                switch (m.arg1) {
                    case 0: core.region = m.arg2; break;
                    case 1: if (m.arg2 >= 9000 && m.arg2 <= 11000) core.fmMax = m.arg2; break;
                    case 2: if (m.arg2 >= 6000 && m.arg2 <= 9500) core.fmMin = m.arg2; break;
                    case 3: core.amMax = m.arg2; break;
                    case 4: core.amMin = m.arg2; break;
                    case 5: core.fmStep = m.arg2; break;
                    case 6: core.amStep = m.arg2; break;
                }
                break;
            case 769:
                core.radioOn = m.arg1 != 0;
                if (!core.radioOn) onRadioOff();
                break;
            case MSG_SOURCE:
                core.onSource(m.arg1 == 1, m.arg1);
                break;
            case MSG_PRESET: {
                // MCU preset list: arg1 = PI<<16 | (other)<<8 | index, arg2 = freq, obj = PS name
                int idx = m.arg1 & 0xFF;
                int ppi = (m.arg1 >>> 16) & 0xFFFF;
                String name = m.obj instanceof String ? ((String) m.obj).trim() : "";
                if (m.arg2 > 0 && core.presetSink != null) core.presetSink.onPreset(idx, m.arg2, ppi, name);
                break;
            }
            case MSG_RDS: {
                core.rdsFlags = m.arg1 & 0xFFFF;
                core.levelB = m.arg2;                     // 1028's second number: maybe the signal (checking)
                core.rdsSeen = true;
                int p = (m.arg1 >> 16) & 0xFFFF;
                if (p != 0) core.onPi(p);
                else if (!(m.obj instanceof String)) core.rdsGone();
                // some firmwares send the PS name with this message
                if (m.obj instanceof String) core.onPs((String) m.obj);
                break;
            }
            case MSG_KEY:
                core.onKey(m.arg1);
                break;
        }
        core.changed();
    }
}
