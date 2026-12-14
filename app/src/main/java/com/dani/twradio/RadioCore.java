package com.dani.twradio;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.tw.john.TWUtil;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Single connection to the TopWay MCU radio (android.tw.john.TWUtil).
 * Message IDs and command codes were taken from the stock com.tw.radio app.
 */
public final class RadioCore {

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

    public interface Listener {
        void onRadioChanged();
        void onLog(String line);
        /** Steering-wheel / panel key. Return true if handled. */
        boolean onKey(int code);
    }

    private static RadioCore instance;

    public static synchronized RadioCore get() {
        if (instance == null) instance = new RadioCore();
        return instance;
    }

    // ---- state ----
    public int band = 0;          // 0=FM1 1=FM2 2=AM (as reported by MCU)
    public int freq = 0;          // raw unit from MCU (FM: 10 kHz, e.g. 10230 = 102.30 MHz)
    public int preset = -1;
    public String ps = "";        // RDS station name (PS)
    public String rt = "";        // RDS radiotext (changing text, msg 1029)
    public int pi = 0;            // RDS PI code (0 = none)
    public long lastFreqChange = 0;
    public long lastRdsTime = 0;  // last time PS/PI arrived for the current frequency
    /** PS/PI messages received on the current frequency. If the radio repeats them
     *  (3+), their silence means reception was lost; if not, silence means nothing. */
    public int rdsUpdates = 0;
    public int statusFlags = 0;   // 1025/0: 0x8 LOC/DX, 0x10 stereo, 0x80 scanning
    public boolean rdsSeen = false;   // got the radio's RDS settings at least once
    public int rdsFlags = 0;      // 1028 low 16 bits: 0x2 TA on, 0x4 REG, 0x20 TA, 0x40 AF, 0x80 TP
    public String rangeInfo = null; // last 1030 message (region, band limits, step), raw
    public int fmMin = 0, fmMax = 0;
    public int amMin = 0, amMax = 0, fmStep = 0, amStep = 0, region = -1;

    /** Receives the MCU's stored presets (message 1026), which carry PI codes. */
    public interface PresetSink { void onPreset(int index, int freq, int pi, String name); }
    public PresetSink presetSink;
    /** Tuning commands sent so far (auto-resume only acts before the first one). */
    public int userCommands = 0;
    /** How many messages of each id arrived since connect (for diagnostics). */
    public final Map<Integer, Integer> msgCount = new TreeMap<>();
    public boolean connected = false;
    public String error = null;

    private TWUtil tw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final StringBuilder log = new StringBuilder();

    private final Handler mcuHandler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message m) {
            onMessage(m);
        }
    };

    private RadioCore() { }

    // ---------- connection ----------

    public synchronized void connect() {
        if (tw != null) return;
        try {
            tw = new TWUtil(1);
            int r = tw.open(IDS);
            if (r != 0) log("open() returned " + r);
            tw.start();
            tw.addHandler("TwRadioApp", mcuHandler);
            connected = true;
            error = null;
            log("connected to TWUtil");
            // ask the MCU for the full current state
            tw.write(MSG_STATUS, 255);
            tw.write(MSG_RDS, 255);
            tw.write(1030, 0);
        } catch (Throwable t) {
            tw = null;
            connected = false;
            error = String.valueOf(t);
            log("TWUtil error: " + t);
        }
        notifyChanged();
    }

    public synchronized void disconnect() {
        if (tw == null) return;
        try {
            tw.removeHandler("TwRadioApp");
            tw.stop();
            tw.close();
        } catch (Throwable ignored) { }
        tw = null;
        connected = false;
    }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    // ---------- commands ----------

    /*
     * Command queue: commands go out one at a time with a short gap, so a burst
     * (state query, toggles, tuning) never floods the MCU. A write that throws
     * means the TWUtil link is broken: it is closed and the watchdog reconnects.
     */
    private static final long GAP_MS = 60;
    private final ArrayDeque<int[]> queue = new ArrayDeque<>();
    private boolean pumping = false;

    public void write(int what, int a1, int a2) { enqueue(new int[]{what, a1, a2, 3}); }

    public void write(int what, int a1) { enqueue(new int[]{what, a1, 0, 2}); }

    private void enqueue(int[] cmd) {
        // 1025,0 = the radio's AUTO STORE: it overwrites every preset in the radio. Never sent.
        if (cmd[0] == 1025 && cmd[1] == 0 && cmd[3] >= 2) { log("BLOCKED 1025,0 (auto store would erase presets)"); return; }
        if (tw == null) { log("not connected, dropped " + cmd[0] + "," + cmd[1]); return; }
        if (queue.size() > 50) { log("queue full, dropped " + cmd[0]); return; }
        queue.add(cmd);
        if (!pumping) { pumping = true; main.post(pump); }
    }

    private final Runnable pump = new Runnable() {
        @Override public void run() {
            int[] c = queue.poll();
            if (c == null || tw == null) { pumping = false; queue.clear(); return; }
            try {
                if (c[3] == 3) tw.write(c[0], c[1], c[2]); else tw.write(c[0], c[1]);
                log("> " + c[0] + "," + c[1] + (c[3] == 3 ? "," + c[2] : ""));
            } catch (Throwable t) {
                log("write error " + t + " – reconnecting");
                error = String.valueOf(t);
                disconnect();
                notifyChanged();
            }
            main.postDelayed(this, GAP_MS);
        }
    };

    /** Reconnects every 10 s while the link is down. Started once by the service. */
    private boolean watchdogOn = false;

    public void startWatchdog() {
        if (watchdogOn) return;
        watchdogOn = true;
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (!connected) { log("watchdog: reconnecting"); connect(); }
                main.postDelayed(this, 10000);
            }
        }, 10000);
    }

    public void takeAudio() { keepPlaying = true; write(MSG_SOURCE, 1); }

    /** Like Back in the stock radio: stop guarding and let the MCU switch the radio off. */
    public void radioOff() {
        keepPlaying = false;
        log("radio off (back / closed)");
        write(MSG_ACTIVITY, 192, 129);
    }

    // ---------- background guard ----------
    // Seen on the TS10 (log 2026-12-09): right after the app leaves the screen the MCU
    // reports 769 a1=0 (radio off) although nobody chose another source. When that
    // happens and the radio is still the selected source, switch it straight back on.
    public boolean radioOn = false;        // last 769 report
    public boolean sourceIsRadio = false;  // last 40448 echo: a1 == 1 means radio
    public boolean keepPlaying = false;    // user wants radio until another source is chosen
    private long lastRestore = 0;
    public int restores = 0;

    private void onRadioOff() {
        if (!keepPlaying) return;
        main.postDelayed(() -> {
            long now = SystemClock.elapsedRealtime();
            if (radioOn || !keepPlaying || !sourceIsRadio) return;
            if (now - lastRestore < 8000) { log("guard: radio off again, not fighting it"); return; }
            lastRestore = now;
            restores++;
            log("guard: radio went off without a new source, switching it back on");
            write(MSG_ACTIVITY, 192, 1);
            write(MSG_SOURCE, 1);
        }, 500);
    }
    /**
     * Tells the system whether the radio screen is in front. The stock app sends
     * 1 in front and 129 when it goes to the background; 0 means "radio closed"
     * and made the radio go silent when we left for the home screen.
     */
    /**
     * Log 2026-12-13: every "background" report (40465,192,129) makes the MCU switch the
     * radio off (769 a1=0), and 40448,1 alone does not bring it back; only 40465,192,1
     * does. So while the radio should keep playing we never report "background".
     */
    public void setForeground(boolean fg) {
        if (!fg && keepPlaying) { log("leaving the screen: radio keeps playing"); return; }
        write(MSG_ACTIVITY, 192, fg ? 1 : 129);
    }
    /** Verified: 1025,1,0 = seek up, 1025,1,1 = seek down. */
    public void seek(boolean up) { userCommands++; write(MSG_STATUS, 1, up ? 0 : 1); }
    /** Verified: 1025,2,0 = step up, 1025,2,1 = step down. */
    public void step(boolean up) { userCommands++; write(MSG_STATUS, 2, up ? 0 : 1); }
    /** Scan without storing presets (1025,0,0 would AUTO-STORE and overwrite presets). */
    public void browseScan() { write(MSG_STATUS, 3, 0); }
    public void setBand(int b) { userCommands++; write(MSG_STATUS, 5, b); }
    public void gotoPreset(int idx) { userCommands++; write(MSG_PRESET, idx, band); }
    /** Direct tune (as used by the stock app's frequency bar). Verified by {@link Tuner}. */
    public void directTune(int raw) { write(MSG_PRESET, 255, raw); }

    public boolean isAm() { return band == 2; }

    /** The radio's own AF (switch to an alternative frequency of the same station). */
    public void setAf(boolean on) { write(MSG_RDS, 0, on ? 1 : 0); }
    /** REG: stay on the regional variant of the station. */
    public void setReg(boolean on) { write(MSG_RDS, 3, on ? 1 : 0); }
    public boolean afOn() { return (rdsFlags & 0x40) != 0; }
    public boolean regOn() { return (rdsFlags & 0x04) != 0; }

    /** True when the radio repeats RDS and it has gone silent for {@code ms}. */
    public boolean rdsLostFor(long ms) {
        return rdsUpdates >= 3 && SystemClock.elapsedRealtime() - lastRdsTime > ms;
    }

    // ---------- incoming ----------

    private void onMessage(Message m) {
        String obj = describe(m.obj);
        log("< " + m.what + " a1=" + m.arg1 + " a2=" + m.arg2 + (obj.isEmpty() ? "" : " " + obj));
        Integer n = msgCount.get(m.what);
        msgCount.put(m.what, n == null ? 1 : n + 1);

        switch (m.what) {
            case MSG_STATUS:
                switch (m.arg1) {
                    case 0: statusFlags = m.arg2; break;
                    case 1: band = m.arg2; break;
                    case 2:
                        if (m.arg2 != freq) {
                            freq = m.arg2;
                            lastFreqChange = SystemClock.elapsedRealtime();
                            ps = "";
                            rt = "";
                            pi = 0;
                            lastRdsTime = 0;
                            rdsUpdates = 0;
                        }
                        if (m.obj instanceof String && !((String) m.obj).trim().isEmpty()) {
                            setPs((String) m.obj);
                        }
                        break;
                    case 4: preset = m.arg2; break;
                }
                break;
            case MSG_RT_TEXT:
                if (m.obj instanceof String) rt = ((String) m.obj).trim();
                break;
            case MSG_RT:
                rangeInfo = "a1=" + m.arg1 + " a2=" + m.arg2 + (obj.isEmpty() ? "" : " " + obj);
                // Verified on TS10 (log 2026-12-09): arg1 = field index, arg2 = value.
                // 0 region, 1 FM max, 2 FM min, 3 AM max, 4 AM min, 5 FM step, 6 AM step.
                switch (m.arg1) {
                    case 0: region = m.arg2; break;
                    case 1: if (m.arg2 >= 9000 && m.arg2 <= 11000) fmMax = m.arg2; break;
                    case 2: if (m.arg2 >= 6000 && m.arg2 <= 9500) fmMin = m.arg2; break;
                    case 3: amMax = m.arg2; break;
                    case 4: amMin = m.arg2; break;
                    case 5: fmStep = m.arg2; break;
                    case 6: amStep = m.arg2; break;
                }
                break;
            case 769:
                radioOn = m.arg1 != 0;
                if (!radioOn) onRadioOff();
                break;
            case MSG_SOURCE:
                sourceIsRadio = m.arg1 == 1;
                if (!sourceIsRadio) {
                    // the user picked music, Bluetooth etc.: stop guarding
                    keepPlaying = false;
                    log("source changed to " + m.arg1 + ", radio guard off");
                }
                break;
            case MSG_PRESET: {
                // MCU preset list: arg1 = PI<<16 | (other)<<8 | index, arg2 = freq, obj = PS name
                int idx = m.arg1 & 0xFF;
                int ppi = (m.arg1 >>> 16) & 0xFFFF;
                String name = m.obj instanceof String ? ((String) m.obj).trim() : "";
                if (m.arg2 > 0 && presetSink != null) presetSink.onPreset(idx, m.arg2, ppi, name);
                break;
            }
            case MSG_RDS: {
                rdsFlags = m.arg1 & 0xFFFF;
                rdsSeen = true;
                int p = (m.arg1 >> 16) & 0xFFFF;
                if (p != 0) {
                    pi = p;
                    lastRdsTime = SystemClock.elapsedRealtime();
                    rdsUpdates++;
                }
                // some firmwares send the PS name with this message
                if (m.obj instanceof String && !((String) m.obj).trim().isEmpty()) setPs((String) m.obj);
                break;
            }
            case MSG_KEY: {
                boolean handled = false;
                for (Listener l : new ArrayList<>(listeners)) handled |= l.onKey(m.arg1);
                if (!handled) log("key " + m.arg1 + " not handled");
                break;
            }
        }
        notifyChanged();
    }

    private void setPs(String s) {
        String t = s.trim();
        if (t.isEmpty()) return;
        ps = t;
        lastRdsTime = SystemClock.elapsedRealtime();
        rdsUpdates++;
    }

    private void notifyChanged() {
        for (Listener l : new ArrayList<>(listeners)) l.onRadioChanged();
    }

    // ---------- helpers ----------

    /** Readable form of a message's obj, so unknown payloads show up in the log. */
    static String describe(Object o) {
        if (o == null) return "";
        if (o instanceof String) return "\"" + o + "\"";
        if (o instanceof byte[]) return "bytes" + Arrays.toString((byte[]) o);
        if (o instanceof int[]) return "int" + Arrays.toString((int[]) o);
        if (o instanceof short[]) return "short" + Arrays.toString((short[]) o);
        if (o instanceof long[]) return "long" + Arrays.toString((long[]) o);
        if (o instanceof Object[]) return "obj" + Arrays.deepToString((Object[]) o);
        return o.getClass().getSimpleName() + "(" + o + ")";
    }

    public static boolean isFmRaw(int raw) { return raw >= 6000; }

    public static String formatFreq(int raw) {
        if (raw <= 0) return "---";
        if (isFmRaw(raw)) return String.format(Locale.US, "%.1f", raw / 100.0);
        return String.valueOf(raw);
    }

    public static String unit(int raw) { return isFmRaw(raw) ? "MHz" : "kHz"; }

    public void log(String s) {
        String line = String.format(Locale.US, "%tT %s", System.currentTimeMillis(), s);
        log.append(line).append('\n');
        if (log.length() > 30000) log.delete(0, log.length() - 20000);
        for (Listener l : new ArrayList<>(listeners)) l.onLog(line);
    }

    public String getLog() { return log.toString(); }

    public void post(Runnable r, long delay) { main.postDelayed(r, delay); }
    public void cancel(Runnable r) { main.removeCallbacks(r); }
}
