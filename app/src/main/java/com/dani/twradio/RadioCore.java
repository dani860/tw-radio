package com.dani.twradio;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The radio as the rest of the app sees it: its state (frequency, RDS, flags) and what
 * can be asked of it (tune, seek, AF …). How that is said to the hardware is the job of
 * a {@link RadioLink}, chosen by the kind of unit: {@link TopWayLink}, {@link FytLink},
 * {@link JancarLink}, or the developer's pretend radio {@link SimLink}.
 */
public final class RadioCore {

    // ---- TopWay message ids, still used by the diagnostics and the log ----
    static final int MSG_STATUS = TopWayLink.MSG_STATUS;
    static final int MSG_PRESET = TopWayLink.MSG_PRESET;
    static final int MSG_RDS = TopWayLink.MSG_RDS;
    static final int MSG_RT_TEXT = TopWayLink.MSG_RT_TEXT;
    static final int MSG_RT = TopWayLink.MSG_RT;
    static final int MSG_SOURCE = TopWayLink.MSG_SOURCE;
    static final int MSG_KEY = TopWayLink.MSG_KEY;
    static final int MSG_ACTIVITY = TopWayLink.MSG_ACTIVITY;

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
    public int band = 0;          // 0=FM1 1=FM2 2=AM
    public int freq = 0;          // FM: 10 kHz, e.g. 10230 = 102.30 MHz; AM: kHz
    public int preset = -1;
    public String ps = "";        // RDS station name (PS)
    public String rt = "";        // RDS radiotext (changing text)
    public int pi = 0;            // RDS PI code (0 = none)
    public long lastFreqChange = 0;
    public long lastRdsTime = 0;  // last time PS/PI arrived for the current frequency
    public int rdsUpdates = 0;
    public int statusFlags = 0;   // 0x8 LOC/DX, 0x10 stereo, 0x80 scanning (TopWay's bits; other links map to them)
    public boolean rdsSeen = false;   // got the radio's RDS settings at least once
    public int rdsFlags = 0;      // 0x2 TA on, 0x4 REG, 0x20 TA, 0x40 AF, 0x80 TP
    public String rangeInfo = null;
    public int fmMin = 0, fmMax = 0;
    public int amMin = 0, amMax = 0, fmStep = 0, amStep = 0, region = -1;

    /** Called for each preset the radio itself has stored (index, freq, PI, name). */
    public interface PresetSink { void onPreset(int index, int freq, int pi, String name); }
    public PresetSink presetSink;
    /** Two numbers the TopWay radio sends that may be the signal level (18.12: being checked in the logs). */
    public volatile int levelA = -1, levelB = -1;

    public int userCommands = 0;

    public final Map<Integer, Integer> msgCount = new TreeMap<>();
    public boolean connected = false;
    public String error = null;

    // background guard state (filled by the link)
    public boolean radioOn = false;
    public boolean sourceIsRadio = false;
    public boolean keepPlaying = false;    // user wants radio until another source is chosen
    public int restores = 0;

    private RadioLink link;
    private Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final StringBuilder log = new StringBuilder();

    private RadioCore() { }

    /** Needed once, before connect(), to recognise the kind of unit. */
    public void setContext(Context c) { if (app == null && c != null) app = c.getApplicationContext(); }

    public String linkName() { return link == null ? "-" : link.name(); }

    // ---------- connection ----------

    public synchronized void connect() {
        if (link == null) link = chooseLink();
        if (connected) return;
        error = null;
        if (!link.open()) {
            connected = false;
            notifyChanged();
        }
    }

    // ---------- developer simulation ----------

    private static final String DEV_PREFS = "twradio_dev";

    /** True when the pretend radio ({@link SimLink}) is on. Remembered between starts. */
    public boolean simulation() {
        return app != null && app.getSharedPreferences(DEV_PREFS, Context.MODE_PRIVATE).getBoolean("simulate", false);
    }

    /** Turns the pretend radio on or off, and reconnects through the right link at once. */
    public synchronized void setSimulation(boolean on) {
        if (app == null || on == simulation()) return;
        app.getSharedPreferences(DEV_PREFS, Context.MODE_PRIVATE).edit().putBoolean("simulate", on).apply();
        log("simulation " + (on ? "on" : "off"));
        if (link != null) link.close();
        link = null;
        connected = false;
        radioOn = sourceIsRadio = false;
        statusFlags = 0;
        rdsFlags = 0;
        onFrequency(0);
        notifyChanged();
        connect();
    }

    private RadioLink chooseLink() {
        if (simulation()) {
            log("radio link: SIMULATION (developer mode)");
            return new SimLink(this);
        }
        String kind = app == null ? Platform.TOPWAY : Platform.kind(app);
        if (Platform.JANCAR.equals(kind) && app != null) {
            log("radio link: Jancar");
            return new JancarLink(this, app);
        }
        if (kind.startsWith(Platform.FYT) && app != null) {
            log("radio link: FYT (" + kind + ")");
            return new FytLink(this, app);
        }
        log("radio link: TopWay" + (Platform.TOPWAY.equals(kind) ? "" : " (unit looks like " + kind + ")"));
        return new TopWayLink(this);
    }

    public synchronized void disconnect() {
        if (link != null) link.close();
        connected = false;
    }

    /** The link is up and answering. */
    void linkUp() {
        connected = true;
        error = null;
        notifyChanged();
    }

    /** The link broke or could not start; the watchdog tries again. */
    void linkDown(String why) {
        connected = false;
        error = why;
        notifyChanged();
    }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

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

    // ---------- commands ----------

    /** A raw TopWay message (diagnostics). Other units ignore it. */
    public void write(int what, int a1, int a2) { if (link != null) link.raw(what, a1, a2, 3); }
    public void write(int what, int a1) { if (link != null) link.raw(what, a1, 0, 2); }

    public boolean isTopWay() { return link instanceof TopWayLink; }
    public boolean directTrusted() { return link != null && link.directTrusted(); }
    public boolean reportsSeeking() { return link != null && link.reportsSeeking(); }

    public void requestState() { if (link != null) link.requestState(); }
    public void takeAudio() { keepPlaying = true; if (link != null) link.takeAudio(); }

    /** Like Back in the stock radio: stop guarding and let the radio go silent. */
    public void radioOff() {
        keepPlaying = false;
        log("radio off (back / closed)");
        if (link != null) link.radioOff();
    }

    public void setForeground(boolean fg) { if (link != null) link.setForeground(fg); }
    public void seek(boolean up) { userCommands++; if (link != null) link.seek(up); }
    public void step(boolean up) { userCommands++; if (link != null) link.step(up); }
    public void browseScan() { if (link != null) link.browseScan(); }
    public void setBand(int b) { userCommands++; if (link != null) link.setBand(b); }
    public void gotoPreset(int idx) { userCommands++; if (link != null) link.gotoPreset(idx); }
    public void directTune(int raw) { if (link != null) link.tune(raw); }
    public void setAf(boolean on) { if (link != null) link.setAf(on); }
    public void setReg(boolean on) { if (link != null) link.setReg(on); }
    public void setLoc(boolean on) { if (link != null) link.setLoc(on); }

    public boolean isAm() { return band == 2; }
    public boolean afOn() { return (rdsFlags & 0x40) != 0; }
    public boolean regOn() { return (rdsFlags & 0x04) != 0; }
    public boolean locOn() { return (statusFlags & 0x08) != 0; }

    /** Since when the radio says there is no RDS on this frequency (0 = it has not said so). */
    private long rdsGoneSince = 0;

    /**
     * True only when RDS is really gone. The TopWay radio sends the station code once per
     * frequency and does not repeat it (log 2026-12-16: "RDS lost" while the radiotext kept
     * coming every second, and the app jumped to a worse frequency). So: the radio said "no
     * RDS" and nothing came since for {@code ms}, or no RDS sign of any kind for 4 × ms.
     */
    public boolean rdsLostFor(long ms) {
        if (rdsUpdates < 1) return false;
        long now = SystemClock.elapsedRealtime();
        if (rdsGoneSince > 0 && now - rdsGoneSince > ms) return true;
        return now - lastRdsTime > ms * 4;
    }

    /** Any sign of RDS on this frequency: code, name or radiotext. */
    /** RDS came at least once since this app started (some units never pass it on). */
    public volatile boolean rdsEver;

    void rdsAlive() {
        rdsEver = true;
        lastRdsTime = SystemClock.elapsedRealtime();
        rdsGoneSince = 0;
    }

    /** The radio reported no station code here. */
    void rdsGone() {
        if (rdsGoneSince == 0) rdsGoneSince = SystemClock.elapsedRealtime();
    }

    // ---------- reports from the link ----------

    void count(int what) {
        Integer n = msgCount.get(what);
        msgCount.put(what, n == null ? 1 : n + 1);
    }

    /** A new frequency: what we knew about the old one (RDS) is dropped. */
    void onFrequency(int raw) {
        if (raw == freq) return;
        freq = raw;
        lastFreqChange = SystemClock.elapsedRealtime();
        ps = "";
        rt = "";
        pi = 0;
        lastRdsTime = 0;
        rdsUpdates = 0;
        rdsGoneSince = 0;
    }

    void onPs(String s) {
        if (s == null) return;
        String t = s.trim();
        if (t.isEmpty()) return;
        ps = t;
        rdsAlive();
        rdsUpdates++;
    }

    void onPi(int p) {
        pi = p;
        rdsAlive();
        rdsUpdates++;
    }

    void onSource(boolean radio, int which) {
        sourceIsRadio = radio;
        if (!radio) {
            // the user picked music, Bluetooth etc.: stop guarding
            keepPlaying = false;
            log("source changed to " + which + ", radio guard off");
        }
    }

    void onKey(int code) {
        boolean handled = false;
        for (Listener l : new ArrayList<>(listeners)) handled |= l.onKey(code);
        if (!handled) log("key " + code + " not handled");
    }

    void changed() { notifyChanged(); }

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
        if (o instanceof float[]) return "float" + Arrays.toString((float[]) o);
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
        synchronized (log) {
            log.append(line).append('\n');
            if (log.length() > 30000) log.delete(0, log.length() - 20000);
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            for (Listener l : new ArrayList<>(listeners)) l.onLog(line);
        } else {
            main.post(() -> { for (Listener l : new ArrayList<>(listeners)) l.onLog(line); });
        }
    }

    public String getLog() { synchronized (log) { return log.toString(); } }

    public void post(Runnable r, long delay) { main.postDelayed(r, delay); }
    public void cancel(Runnable r) { main.removeCallbacks(r); }
}
