package com.dani.twradio;

import android.content.Context;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * Radio logic on top of RadioCore: precise tuning with verification, playing a
 * merged station on its best frequency, smart scan, background learning of
 * stations, automatic frequency following and steering-wheel keys.
 * Everything runs on the main thread via posted callbacks.
 */
public final class Controller implements RadioCore.Listener {

    public interface Callback { void done(boolean ok); }

    public interface UiListener {
        void onStateChanged();
        void onStatus(String text);
    }

    private static Controller instance;

    public static synchronized Controller get(Context c) {
        if (instance == null) instance = new Controller(c.getApplicationContext());
        return instance;
    }

    public final RadioCore core = RadioCore.get();
    public Store store;
    private final List<UiListener> ui = new ArrayList<>();

    private int gen = 0;            // bumps to cancel any running operation
    public boolean busy = false;
    public boolean scanning = false;
    public String status = "";

    private Controller(Context c) {
        store = Store.get(c);
        core.addListener(this);
        core.post(followTick, 3000);
        // Import the radio's own stored stations (with PI) into the merged station list.
        core.presetSink = (idx, freq, pi, name) -> {
            String key = freq + ":" + pi + ":" + name;
            if (!importedPresets.add(key)) return;
            if (pi == 0 && name.isEmpty()) return;
            boolean am = !RadioCore.isFmRaw(freq);
            if (name.matches("[0-9.]+")) name = ""; // a bare frequency is not a station name
            store.observe(freq, name, pi, am);
            changed();
        };
    }

    /**
     * One step of 0.1 MHz on FM. The radio's own step is 50 kHz (log 2026-12-09),
     * but stations here sit on a 100 kHz grid, so we tune directly to the next one.
     */
    public void stepTenth(boolean up) {
        int f = core.freq;
        if (f <= 0 || !RadioCore.isFmRaw(f)) { core.step(up); return; }
        int target = up ? (f / 10 + 1) * 10 : ((f + 9) / 10 - 1) * 10;
        int lo = core.fmMin > 0 ? core.fmMin : 8750, hi = core.fmMax > 0 ? core.fmMax : 10800;
        if (target > hi) target = lo;
        if (target < lo) target = hi;
        core.directTune(target);
    }

    private final java.util.Set<String> importedPresets = new java.util.HashSet<>();

    public void addUi(UiListener l) { if (!ui.contains(l)) ui.add(l); }
    public void removeUi(UiListener l) { ui.remove(l); }

    private void changed() { for (UiListener l : new ArrayList<>(ui)) l.onStateChanged(); }

    private void setStatus(String s) {
        status = s;
        for (UiListener l : new ArrayList<>(ui)) l.onStatus(s);
    }

    public void cancelAll() {
        gen++;
        busy = false;
        scanning = false;
        setStatus("");
    }

    // ================= tuning =================

    /** Tunes to a raw frequency and reports whether the radio actually reached it. */
    public void tuneTo(final int raw, final Callback cb) {
        final int g = ++gen;
        busy = true;
        final boolean needAm = !RadioCore.isFmRaw(raw);
        if (needAm != core.isAm()) {
            core.setBand(needAm ? 2 : 0);
            core.post(() -> { if (g == gen) directThenStep(raw, g, cb); }, 800);
        } else {
            directThenStep(raw, g, cb);
        }
    }

    private void directThenStep(final int raw, final int g, final Callback cb) {
        if (core.freq == raw) { finishTune(g, true, cb); return; }
        if (store.directTuneWorks == 0) { stepTo(raw, g, 0, 0, cb); return; }
        final int before = core.freq;
        core.directTune(raw);
        waitFor(() -> core.freq == raw, 1000, g, ok -> {
            if (ok) {
                if (store.directTuneWorks != 1) { store.directTuneWorks = 1; store.save(); }
                finishTune(g, true, cb);
            } else {
                if (store.directTuneWorks == -1 && core.freq == before) {
                    store.directTuneWorks = 0;
                    store.save();
                    core.log("direct tune not supported, using steps");
                }
                stepTo(raw, g, 0, 0, cb);
            }
        });
    }

    private void stepTo(final int raw, final int g, final int count, final int lastDir, final Callback cb) {
        if (g != gen) return;
        if (core.freq == raw) { finishTune(g, true, cb); return; }
        final int dir = raw > core.freq ? 1 : -1;
        if ((lastDir != 0 && dir != lastDir && count > 2) || count > 320) {
            finishTune(g, false, cb); // overshot / off grid
            return;
        }
        final int before = core.freq;
        core.step(dir > 0);
        waitFor(() -> core.freq != before, 700, g, ok -> stepTo(raw, g, count + 1, dir, cb));
    }

    private void finishTune(int g, boolean ok, Callback cb) {
        if (g != gen) return;
        busy = false;
        changed();
        if (cb != null) cb.done(ok);
    }

    interface Cond { boolean test(); }

    /** Polls a condition every 100 ms until true or timeout. */
    private void waitFor(final Cond c, final long timeout, final int g, final Callback cb) {
        final long end = SystemClock.elapsedRealtime() + timeout;
        Runnable r = new Runnable() {
            @Override public void run() {
                if (g != gen) return;
                if (c.test()) { cb.done(true); return; }
                if (SystemClock.elapsedRealtime() >= end) { cb.done(false); return; }
                core.post(this, 100);
            }
        };
        core.post(r, 100);
    }

    // ================= playing merged stations =================

    public Store.Station currentStation() {
        Store.Station s = store.byFreq(core.freq);
        return s;
    }

    /** Plays a station, trying its frequencies best-first and confirming each with RDS. */
    public void play(final Store.Station st) {
        if (st == null || st.freqs.isEmpty()) return;
        store.currentStationId = st.id;
        store.save();
        core.takeAudio();
        final List<Store.Freq> cands = st.ranked();
        setStatus("מכוון ל-" + st.label() + "…");
        tryCandidate(st, cands, 0);
    }

    private void tryCandidate(final Store.Station st, final List<Store.Freq> cands, final int i) {
        if (i >= cands.size()) {
            // nothing confirmed: fall back to the best known frequency
            tuneTo(cands.get(0).raw, ok -> setStatus(""));
            return;
        }
        final int raw = cands.get(i).raw;
        tuneTo(raw, ok -> {
            if (!st.hasRds() || cands.size() == 1) { setStatus(""); return; }
            final int g = gen;
            busy = true;
            waitFor(() -> matches(st), 3500, g, confirmed -> {
                busy = false;
                if (confirmed) {
                    store.markGood(st, raw);
                    setStatus("");
                    changed();
                } else {
                    store.markBad(st, raw);
                    core.log("no RDS match on " + raw + ", trying next");
                    tryCandidate(st, cands, i + 1);
                }
            });
        });
    }

    private boolean matches(Store.Station st) {
        if (st.pi != 0 && core.pi == st.pi) return true;
        return !st.name.isEmpty() && Store.normalize(core.ps).equals(st.name);
    }

    /** Switch the current station to its next-best frequency. */
    public void nextFrequencyOfCurrent() {
        Store.Station st = currentStation();
        if (st == null || st.freqs.size() < 2) return;
        List<Store.Freq> r = st.ranked();
        int idx = 0;
        for (int i = 0; i < r.size(); i++) if (r.get(i).raw == core.freq) idx = i;
        final int to = r.get((idx + 1) % r.size()).raw;
        setStatus("עובר ל-" + RadioCore.formatFreq(to));
        tuneTo(to, ok -> core.post(() -> { if (!scanning) setStatus(""); }, 2500));
    }

    // ================= preset lists =================

    public void playSlot(int slot) {
        String id = store.active().slots[slot];
        if (id == null) return;
        play(store.stations.get(id));
    }

    public void stepList(boolean forward) {
        Store.PresetList l = store.active();
        int cur = -1;
        Store.Station now = currentStation();
        int count = store.slotCount;
        for (int i = 0; i < count; i++)
            if (now != null && now.id.equals(l.slots[i])) cur = i;
        for (int n = 1; n <= count; n++) {
            int i = ((cur + (forward ? n : -n)) % count + count) % count;
            if (l.slots[i] != null && store.stations.containsKey(l.slots[i])) {
                playSlot(i);
                return;
            }
        }
        core.seek(forward); // empty list: behave like seek
    }

    /** Saves whatever is playing now into a slot of the active list. */
    public Store.Station saveCurrentTo(int slot) {
        if (core.freq <= 0) return null;
        Store.Station st = currentStation();
        if (st == null) st = store.observe(core.freq, core.ps, core.pi, core.isAm());
        store.active().slots[slot] = st.id;
        store.save();
        changed();
        return st;
    }

    // ================= background learning =================

    private int learnFreq = 0;
    private String learnPs = "";
    private int learnPi = 0;

    private final Runnable learn = () -> {
        if (scanning || core.freq != learnFreq) return;
        if (!Store.normalize(core.ps).equals(Store.normalize(learnPs)) || core.pi != learnPi) return;
        if (learnPi == 0 && learnPs.isEmpty()) return;
        Store.Station st = store.observe(learnFreq, learnPs, learnPi, core.isAm());
        if (!st.id.equals(store.currentStationId)) { store.currentStationId = st.id; store.save(); }
        changed();
    };

    @Override
    public void onRadioChanged() {
        if (!scanning && core.freq > 0 && (core.pi != 0 || !core.ps.isEmpty())) {
            if (core.freq != learnFreq || core.pi != learnPi
                    || !Store.normalize(core.ps).equals(Store.normalize(learnPs))) {
                learnFreq = core.freq;
                learnPs = core.ps;
                learnPi = core.pi;
                core.cancel(learn);
                // PS must stay the same for 4 s (ignores scrolling / dynamic PS text)
                core.post(learn, learnPi != 0 ? 1500 : 4000);
            }
        }
        changed();
    }

    @Override
    public void onLog(String line) { }

    // ================= auto-resume =================

    /**
     * After start-up: if nothing has been tuned yet and the radio is not on the
     * last station that was playing, tune back to it (without taking the audio
     * from whatever source is active).
     */
    public void resumeLast() {
        if (!store.autoResume || gen != 0 || core.userCommands != 0 || !core.connected) return;
        Store.Station st = store.currentStationId == null ? null : store.stations.get(store.currentStationId);
        if (st == null || st.freqs.isEmpty() || core.freq <= 0) return;
        if (st.find(core.freq) != null) { core.log("resume: already on " + st.label()); return; }
        core.log("resume: back to " + st.label());
        tuneTo(st.bestFreq(), null);
    }

    // ================= steering wheel =================

    /** Actions a steering-wheel key can be given: id and Hebrew label. */
    public static final String[][] ACTIONS = {
            {"next", "הכפתור הבא ברשימה"},
            {"prev", "הכפתור הקודם ברשימה"},
            {"seek_up", "חיפוש תחנה למעלה"},
            {"seek_down", "חיפוש תחנה למטה"},
            {"step_up", "צעד תדר למעלה"},
            {"step_down", "צעד תדר למטה"},
            {"next_freq", "תדר אחר של אותה תחנה"},
            {"next_list", "הרשימה הבאה"},
            {"none", "בלי פעולה (המקש לא יגיב)"},
    };

    /** Returns true when it took the key. */
    public interface KeyLearner { boolean pressed(int code); }

    /** While the key-mapping screen listens, every key goes to it instead. */
    public KeyLearner keyLearner;

    public static String defaultAction(int code) {
        switch (code) {
            case 3: return "next";
            case 4: return "prev";
            case 9: return "seek_up";    // as the stock app
            case 10: return "seek_down";
        }
        return null;
    }

    public String actionFor(int code) {
        String a = store.keyMap.get(code);
        return a != null ? a : defaultAction(code);
    }

    @Override
    public boolean onKey(int code) {
        if (keyLearner != null && keyLearner.pressed(code)) return true;
        if (!store.wheelControl) return false;
        String a = actionFor(code);
        if (a == null) return false;
        return runAction(a);
    }

    public boolean runAction(String a) {
        switch (a) {
            case "next": stepList(true); return true;
            case "prev": stepList(false); return true;
            case "seek_up": core.seek(true); return true;
            case "seek_down": core.seek(false); return true;
            case "step_up": stepTenth(true); return true;
            case "step_down": stepTenth(false); return true;
            case "next_freq": nextFrequencyOfCurrent(); return true;
            case "next_list":
                store.activeList = (store.activeList + 1) % store.lists.size();
                store.save();
                setStatus("רשימה: " + store.active().name);
                changed();
                core.post(() -> setStatus(""), 3000);
                return true;
            case "none": return true;
        }
        return false;
    }

    // ================= automatic frequency following =================

    private long lastFollow = 0;

    private String lastGoodCell = null;
    private String lastBadCell = null;

    /**
     * While driving: whenever the car enters a new location cell, record whether
     * the current frequency is heard well there (RDS still arriving) or not.
     */
    private void learnLocation() {
        if (busy || scanning || core.freq <= 0) return;
        String cell = LocationTracker.get().cell();
        if (cell == null) return;
        Store.Station st = currentStation();
        if (st == null || !st.hasRds()) return;
        long now = SystemClock.elapsedRealtime();
        if (now - core.lastFreqChange < 8000) return; // just tuned: give RDS time
        boolean hasRds = core.pi != 0 || !core.ps.isEmpty();
        boolean rdsOk = hasRds && (core.rdsUpdates < 3 || now - core.lastRdsTime < 6000);
        String key = cell + "@" + core.freq;
        if (rdsOk && !key.equals(lastGoodCell)) {
            lastGoodCell = key;
            store.markGood(st, core.freq);
        } else if (core.rdsLostFor(12000) && !key.equals(lastBadCell)) {
            lastBadCell = key;
            store.markBad(st, core.freq);
        }
    }

    private final Runnable followTick = new Runnable() {
        @Override public void run() {
            core.post(this, 3000);
            learnLocation();
            if (!store.autoFollow || busy || scanning || core.freq <= 0) return;
            Store.Station st = currentStation();
            if (st == null || st.freqs.size() < 2 || !st.hasRds()) return;
            long now = SystemClock.elapsedRealtime();
            boolean rdsLost = core.rdsLostFor(12000) && now - core.lastFreqChange > 12000;
            if (rdsLost && now - lastFollow > 30000) {
                lastFollow = now;
                if (lastBadCell == null || !lastBadCell.endsWith("@" + core.freq)) store.markBad(st, core.freq);
                core.log("RDS lost on " + core.freq + ", following station");
                setStatus("הקליטה נחלשה – עובר לתדר אחר של " + st.label());
                play(st);
            }
        }
    };

    // ================= scan =================
    //
    // Like any car radio: seek, keep every frequency the radio stops on, move on.
    // No waiting for station names; a PI that is already there is used to merge
    // frequencies of one station, names are learned later while listening.

    private int scanPrev;
    private int scanLastFound;
    private int scanRetries;
    private int scanBackTo;
    private boolean scanAfWasOn;
    /** Station ids found by the scan running now (frequency order). */
    private final List<String> scanFound = new ArrayList<>();
    /** Result of the last finished scan, until the user saves or dismisses it. */
    public List<String> scanResult = null;

    public void startScan() {
        cancelAll();
        final int g = gen;
        scanning = true;
        scanFound.clear();
        scanResult = null;
        scanRetries = 0;
        scanLastFound = 0;
        scanBackTo = core.freq;
        scanAfWasOn = core.afOn();
        if (scanAfWasOn) core.setAf(false); // AF would jump to other frequencies mid-scan
        core.takeAudio();
        setStatus("סריקה: עובר לתחילת התחום…");
        final boolean am = core.isAm();
        int start = am ? 522 : (core.fmMin > 0 ? core.fmMin : 8750);
        core.log("scan: start at " + start + (scanAfWasOn ? " (AF off for the scan)" : ""));
        tuneTo(start, ok -> {
            scanning = true;
            busy = true;
            scanPrev = core.freq;
            seekNext(gen);
        });
    }

    private void seekNext(final int g) {
        if (g != gen || !scanning) return;
        final int before = core.freq;
        core.seek(true);
        waitFor(() -> core.freq != before, 8000, g, moved -> {
            if (!moved) {
                // one silent seek is not the end of the band: try again once
                if (scanRetries++ < 1) { core.log("scan: seek did not move, retrying"); seekNext(g); }
                else endScan(g);
                return;
            }
            scanRetries = 0;
            waitSettled(g, () -> {
                int f = core.freq;
                if (f <= scanPrev) { core.log("scan: wrapped at " + f); endScan(g); return; }
                scanPrev = f;
                if (scanLastFound == 0 || f - scanLastFound >= 10) {
                    scanLastFound = f;
                    Store.Station st = store.byFreq(f);
                    if (st == null || (core.pi != 0 && st.pi != core.pi))
                        st = store.observe(f, "", core.pi, core.isAm());
                    if (!scanFound.contains(st.id)) scanFound.add(st.id);
                    core.log("scan: found " + f + (core.pi != 0 ? " PI " + Integer.toHexString(core.pi) : ""));
                    changed();
                }
                setStatus("סריקה: " + RadioCore.formatFreq(f) + " · נמצאו " + scanFound.size());
                if (scanFound.size() >= 60) { endScan(g); return; }
                core.post(() -> seekNext(g), 300);
            });
        });
    }

    /**
     * The seek has stopped: the radio no longer reports "scanning" and the
     * frequency stayed put a moment, or it has not changed for 1.5 s anyway.
     */
    private void waitSettled(final int g, final Runnable then) {
        Runnable r = new Runnable() {
            @Override public void run() {
                if (g != gen) return;
                long quiet = SystemClock.elapsedRealtime() - core.lastFreqChange;
                boolean seeking = (core.statusFlags & 0x80) != 0;
                if ((!seeking && quiet >= 500) || quiet >= 1500) then.run();
                else core.post(this, 100);
            }
        };
        core.post(r, 200);
    }

    private void endScan(int g) {
        if (g != gen) return;
        scanning = false;
        busy = false;
        if (scanAfWasOn) core.setAf(true);
        scanResult = new ArrayList<>(scanFound);
        core.log("scan: done, " + scanFound.size() + " stations");
        setStatus("הסריקה הסתיימה: נמצאו " + scanFound.size() + " תחנות");
        // back to what was playing before the scan
        if (scanBackTo > 0) tuneTo(scanBackTo, null);
        changed();
        core.post(() -> { if (!scanning) setStatus(""); }, 6000);
    }

    /** Stops a running scan, keeping what it found so far. */
    public void stopScan() {
        if (!scanning) return;
        endScan(gen);
    }

    /** Saves the last scan as new lists (one list per {@code store.slotCount} stations). */
    public int saveScanAsLists(String name) {
        List<String> ids = scanResult;
        scanResult = null;
        if (ids == null || ids.isEmpty()) return 0;
        int per = store.slotCount, made = 0;
        int parts = (ids.size() + per - 1) / per;
        for (int p = 0; p < parts; p++) {
            Store.PresetList l = new Store.PresetList(parts == 1 ? name : name + " " + (p + 1));
            for (int i = 0; i < per && p * per + i < ids.size(); i++) l.slots[i] = ids.get(p * per + i);
            store.lists.add(l);
            made++;
        }
        store.activeList = store.lists.size() - made;
        store.save();
        changed();
        return made;
    }
}
