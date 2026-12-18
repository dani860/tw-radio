package com.dani.twradio;

import android.content.Context;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
        /** A frequency was joined to a station by itself; the screen offers "בטל". */
        default void onAutoJoined(String message, String before) { }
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

    /** Application context, for things like Platform detection. */
    public final Context app;

    private Controller(Context c) {
        app = c.getApplicationContext();
        core.setContext(app);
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
            Store.Station st = store.observe(freq, name, pi, am);
            // the stock radio stored it here, so it is heard here: its first press needs no check
            store.markGood(st, freq);
            core.log("stock preset " + (idx + 1) + ": " + freq + " " + name + " -> " + st.label() + " (heard here)");
            presetIds.put(idx, st.id);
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
    private final java.util.TreeMap<Integer, String> presetIds = new java.util.TreeMap<>();

    /** Makes a list of the stations stored in the original radio, in its order. */
    public void importRadioList(final Runnable done) {
        importedPresets.clear();
        presetIds.clear();
        core.requestState();
        core.post(() -> {
            Store.PresetList l = new Store.PresetList("מהרדיו המקורי");
            for (String id : presetIds.values()) if (store.stations.containsKey(id) && !l.slots.contains(id)) l.slots.add(id);
            if (!l.slots.isEmpty()) {
                store.lists.add(l);
                store.activeList = store.lists.size() - 1;
                store.save();
            }
            changed();
            done.run();
        }, 2000);
    }

    public void addUi(UiListener l) { if (!ui.contains(l)) ui.add(l); }
    public void removeUi(UiListener l) { ui.remove(l); }

    private void changed() { for (UiListener l : new ArrayList<>(ui)) l.onStateChanged(); }

    private void setStatus(String s) {
        status = s;
        for (UiListener l : new ArrayList<>(ui)) l.onStatus(s);
    }

    public void cancelAll() {
        if (scanning) finishScan(false);
        gen++;
        busy = false;
        setStatus("");
    }

    // ================= tuning =================

    /** Tunes to a raw frequency and reports whether the radio actually reached it. */
    public void tuneTo(final int raw, final Callback cb) {
        // Anything that tunes (a station, a list step, a steering key) ends a running scan
        // properly: flags cleared, AF back, what was found kept.
        if (scanning) finishScan(false);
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
        if (core.directTrusted()) {
            // FYT / Jancar: a direct tune lands; never fall back to stepping (that took seconds)
            core.directTune(raw);
            waitFor(() -> core.freq == raw, 1500, g, ok -> finishTune(g, true, cb));
            return;
        }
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

    /**
     * The station playing now. The name comes at once from what we know about this
     * frequency (no waiting for RDS); when the PI arrives (~1 s) it is checked in the
     * background, and a different PI (another area, another station) wins.
     */
    public Store.Station currentStation() {
        // The station the user chose stays the station while it is on one of its frequencies:
        // a code that breaks in (another transmitter in a valley) does not rename it. Only a
        // foreign code heard steadily for 20 s says that this is really someone else.
        Store.Station chosen = store.currentStationId == null ? null : store.stations.get(store.currentStationId);
        if (chosen != null && core.freq > 0 && chosen.findNear(core.freq) != null
                && (core.pi == 0 || core.pi == chosen.pi || matches(chosen) || !foreignSettled()))
            return chosen;
        Store.Station s = store.byFreq(core.freq);
        if (core.pi != 0) {
            Store.Station p = store.byPi(core.pi);
            if (p != null) return p;
            if (s != null && s.pi != 0 && s.pi != core.pi) return null; // not who we thought
            // a station only the map put here, with no code of its own, and a code arrives that
            // no station has: it is someone else (unless the user said yes here)
            if (s != null && s.pi == 0) {
                Store.Freq f = s.find(core.freq);
                if (f != null && f.mapOnly() && !s.yesHere.contains(f.raw + "@" + Store.zone())) return null;
            }
        }
        return s;
    }

    /** "2 of 3": position of the playing frequency among the station's frequencies. */
    public int[] frequencyCounter() {
        Store.Station st = currentStation();
        if (st == null || st.freqs.size() < 2) return null;
        List<Store.Freq> r = st.candidates();
        if (r.size() < 2) return null;
        Store.Freq here = st.findNear(core.freq);
        int idx = here == null ? -1 : r.indexOf(here);
        return new int[]{idx + 1, r.size()};
    }

    /** AF (the radio jumping by itself) is off unless the user asked for it. */
    private boolean afApplied = false;

    public void setAfWanted(boolean on) {
        store.afWanted = on;
        store.save();
        core.setAf(on);
    }

    /** Plays a station, trying its frequencies best-first and confirming each with RDS. */
    public void play(final Store.Station st) {
        if (st == null || st.freqs.isEmpty()) return;
        store.currentStationId = st.id;
        store.save();
        core.takeAudio();
        List<Store.Freq> all = st.candidates();
        // at most three tries: sound comes at once on the first, the rest only if it is wrong
        final List<Store.Freq> cands = new ArrayList<>(all.subList(0, Math.min(3, all.size())));
        setStatus("מכוון ל-" + st.label() + "…");
        tryCandidate(st, cands, 0, new int[]{0});
    }

    /**
     * Plays the station on its i-th frequency. The frequency is left only when the air says
     * clearly that it is another station (a foreign code). Silence from RDS proves nothing
     * (the code can take seconds in a weak spot), so such a frequency is never marked bad,
     * and when nothing confirms, the first one that was not someone else is where it stays.
     */
    private void tryCandidate(final Store.Station st, final List<Store.Freq> cands, final int i, final int[] keep) {
        if (i >= cands.size()) {
            final int back = keep[0] != 0 ? keep[0] : cands.get(0).raw;
            core.log("no confirmation for " + st.label() + ", staying on " + back);
            tuneTo(back, ok -> setStatus(""));
            return;
        }
        final int raw = cands.get(i).raw;
        if (i > 0) setStatus("מכוון ל-" + st.label() + " · תדר " + (i + 1) + " מתוך " + cands.size());
        tuneTo(raw, ok -> {
            // no RDS from this unit at all: nothing could confirm, so never hop to other frequencies
            if (!st.hasRds() && Seed.piOfName(st.customName) == 0 || cands.size() == 1 || !core.rdsEver) { setStatus(""); return; }
            // the user said yes here, or it worked here before: trust it, no checking
            Store.Freq f = st.find(raw);
            if (st.answerHere(raw) == 1 || (f != null && f.localScore() > 0)) { setStatus(""); return; }
            final int g = gen;
            busy = true;
            waitFor(() -> matches(st) || foreign(st), 2500, g, done -> {
                busy = false;
                core.log("on " + raw + ": level? a=" + core.levelA + " b=" + core.levelB + " stereo=" + ((core.statusFlags & 0x10) != 0) + " pi=" + Integer.toHexString(core.pi));
                if (matches(st)) {
                    store.markGood(st, raw);
                    setStatus("");
                    changed();
                } else if (foreign(st)) {
                    store.markBad(st, raw);
                    core.log(raw + " carries another station (PI " + Integer.toHexString(core.pi) + " " + core.ps.trim() + "), not " + st.label() + ": next");
                    tryCandidate(st, cands, i + 1, keep);
                } else {
                    if (keep[0] == 0) keep[0] = raw;
                    core.log("no code yet on " + raw + " for " + st.label() + ": trying the next, will come back");
                    tryCandidate(st, cands, i + 1, keep);
                }
            });
        });
    }

    /** The air says clearly that this is another station (a code that is not this one's). */
    private boolean foreign(Store.Station st) {
        if (core.pi == 0) return false;
        int own = st.pi != 0 ? st.pi : Seed.piOfName(st.customName);
        if (own != 0) return core.pi != own;
        Store.Station o = store.byPi(core.pi);
        return o != null && o != st;
    }

    // a code has to stay for a while before it may rename what the user chose
    private int stablePi = 0;
    private long stablePiSince = 0;

    private boolean foreignSettled() {
        return core.pi != 0 && core.pi == stablePi && SystemClock.elapsedRealtime() - stablePiSince > 20000;
    }

    private boolean matches(Store.Station st) {
        if (st.pi != 0 && core.pi == st.pi) return true;
        if (st.pi == 0 && core.pi != 0 && Seed.piOfName(st.customName) == core.pi) return true;
        String ps = Store.normalize(core.ps);
        return !ps.isEmpty() && (ps.equals(st.name) || st.knowsName(ps));
    }

    /** Switch the current station to its next-best frequency. */
    public void nextFrequencyOfCurrent() {
        nextFrequencyOf(currentStation());
    }

    /** The station's next frequency: those worth trying here first, then all of them. */
    public void nextFrequencyOf(Store.Station st) {
        if (st == null || st.freqs.size() < 2) return;
        List<Store.Freq> r = st.candidates();
        if (r.size() < 2) r = st.ranked();
        core.takeAudio();
        Store.Freq here = st.findNear(core.freq);
        int idx = here == null ? -1 : r.indexOf(here);
        final int next = (idx + 1) % r.size();
        final int to = r.get(next).raw;
        tuneTo(to, null);
    }

    // ================= preset lists =================

    /** A button: plays its station; pressed again while it plays = its next frequency. */
    /** The station last started from a button (the screen lights that button fully). */
    public volatile String slotPlayedId;

    public void playSlot(int slot) {
        String id = store.active().get(slot);
        if (id == null) return;
        slotPlayedId = id;
        Store.Station want = store.stations.get(id);
        if (want == null) return;
        // pressed again while it plays (or while it is still being tuned): its next frequency.
        // Not "currentStation()": a code breaking in, or a check still running, made that miss.
        boolean same = id.equals(store.currentStationId) && core.freq > 0 && want.findNear(core.freq) != null;
        core.log("button " + (slot + 1) + ": " + want.label() + (same ? " (playing: next frequency)" : ""));
        if (same && want.freqs.size() > 1) { nextFrequencyOf(want); return; }
        play(want);
    }

    // ---- seek that also stops at saved frequencies ----
    private int seekStopAt = 0;
    private boolean seekUp;
    private long seekStarted;

    /**
     * Seek to the next station. The radio stops where it hears one; it also stops at a
     * frequency we have saved on the way, even when that one is too weak for the radio.
     */
    public void seekNext(boolean up) {
        if (scanning) finishScan(false);
        core.takeAudio();
        int from = core.freq, best = 0;
        for (Store.Station st : store.stations.values())
            for (Store.Freq f : st.freqs) {
                if (RadioCore.isFmRaw(f.raw) != RadioCore.isFmRaw(from) || f.takenHere()) continue;
                boolean ahead = up ? f.raw > from + 5 : f.raw < from - 5;
                if (ahead && (best == 0 || Math.abs(f.raw - from) < Math.abs(best - from))) best = f.raw;
            }
        seekStopAt = best;
        seekUp = up;
        seekStarted = SystemClock.elapsedRealtime();
        core.seek(up);
    }

    private void watchSeek() {
        if (seekStopAt == 0) return;
        long el = SystemClock.elapsedRealtime() - seekStarted;
        boolean seeking = (core.statusFlags & 0x80) != 0;
        if (el > 1500 && !seeking || el > 20000) { seekStopAt = 0; return; }
        boolean passed = seekUp ? core.freq >= seekStopAt && core.freq - seekStopAt < 1000
                : core.freq <= seekStopAt && seekStopAt - core.freq < 1000;
        if (passed && seeking) {
            int to = seekStopAt;
            seekStopAt = 0;
            core.log("seek: stop at saved " + to);
            tuneTo(to, null);
        } else if (passed) seekStopAt = 0;
    }

    public void stepList(boolean forward) {
        Store.PresetList l = store.active();
        int cur = -1;
        Store.Station now = currentStation();
        int count = l.size();
        for (int i = 0; i < count; i++)
            if (now != null && now.id.equals(l.get(i))) cur = i;
        for (int n = 1; n <= count; n++) {
            int i = ((cur + (forward ? n : -n)) % count + count) % count;
            if (l.get(i) != null && store.stations.containsKey(l.get(i))) {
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
        store.active().set(slot, st.id);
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

    // ---- signal quality, measured while listening (the radio reports no signal level) ----
    private int qualFreq = 0;
    private long lastQualSave = 0;

    private void measureQuality() {
        if (scanning || core.freq <= 0) return;
        Store.Station st = currentStation();
        Store.Freq f = st == null ? null : st.find(core.freq);
        if (f == null) return;
        long now = SystemClock.elapsedRealtime();
        boolean dirty = false;
        if (core.pi != 0 && qualFreq != core.freq) {
            qualFreq = core.freq;
            long ms = now - core.lastFreqChange;
            if (ms > 0 && ms < 20000) { f.piMs = (int) ms; dirty = true; }
        }
        if (core.pi == 0 && qualFreq == core.freq) qualFreq = 0;
        if ((core.statusFlags & 0x10) != 0 && System.currentTimeMillis() - f.stereoAt > 60000) {
            f.stereoAt = System.currentTimeMillis();
            dirty = true;
        }
        if (dirty && now - lastQualSave > 10000) { lastQualSave = now; store.save(); }
    }

    // ---- a frequency with no RDS: offer to say which station it is ----
    private boolean joinShown = false;
    private final java.util.Set<Integer> unnamedDismissed = new java.util.HashSet<>();

    /** True when the playing frequency has sent no name/code for 15 s and is not a known station. */
    /** Frequencies already joined by themselves this session (not joined twice). */
    private final java.util.Set<Integer> autoJoined = new java.util.HashSet<>();

    /**
     * A frequency without RDS that the built-in map knows: joined to that station at once,
     * even when it is only "probably" (by region). The screen shows "בטל" for a mistake.
     */
    private void autoJoin() {
        if (scanning || busy || core.freq <= 0 || core.pi != 0 || !core.ps.isEmpty()) return;
        if (SystemClock.elapsedRealtime() - core.lastFreqChange < 5000) return;
        final int raw = core.freq;
        if (autoJoined.contains(raw) || unnamedDismissed.contains(raw)) return;
        Store.Station cur = currentStation();
        if (cur != null && cur.hasRds()) return;   // already someone's
        if (cur != null && !cur.customName.isEmpty()) {
            // joined earlier only by name (build 58: "כאן מורשת" apart from MORESH@J): now to the real station
            int c2 = Seed.piOfName(cur.customName);
            Store.Station real = c2 != 0 ? store.byPi(c2) : null;
            if (real == null || real == cur) return;
            autoJoined.add(raw);
            String before2;
            try { before2 = store.toJson(); } catch (Exception e) { before2 = null; }
            store.merge(real, cur);
            store.save();
            core.log(raw + " (" + cur.customName + ") merged into " + real.label() + " by its code");
            changed();
            for (UiListener l : new ArrayList<>(ui)) l.onAutoJoined(RadioCore.formatFreq(raw) + " חובר ל" + real.label() + " · מהרשימה המובנית", before2);
            return;
        }
        int code = Seed.pi(raw);
        String guess = Seed.guess(raw);
        if (code == 0 && guess != null) code = Seed.piOfName(guess);   // by the name's code
        Store.Station target = code != 0 ? store.byPi(code) : null;
        if (target == null && guess != null)
            for (Store.Station s : store.stations.values())
                if (s != cur && (s.knowsName(guess) || guess.equals(s.customName))) { target = s; break; }
        if (target == null && guess == null) return;
        autoJoined.add(raw);
        String before;
        try { before = store.toJson(); } catch (Exception e) { before = null; }
        if (target == null) {
            // the map names it but no such station is known yet: this frequency becomes it
            target = cur != null ? cur : store.observe(raw, "", 0, core.isAm());
            target.customName = guess;
            if (code != 0) target.pi = code;
            store.save();
        } else {
            store.attachFreq(target, raw);
        }
        core.log(raw + " joined to " + target.label() + " by itself (built-in map" + (code != 0 ? ", code" : ", region") + ")");
        changed();
        String msg = RadioCore.formatFreq(raw) + " חובר ל" + target.label() + " · מהרשימה המובנית";
        for (UiListener l : new ArrayList<>(ui)) l.onAutoJoined(msg, before);
    }

    public boolean offerJoin() {
        autoJoin();
        if (scanning || busy || core.freq <= 0 || core.pi != 0 || !core.ps.isEmpty()) return false;
        if (SystemClock.elapsedRealtime() - core.lastFreqChange < 15000) return false;
        if (unnamedDismissed.contains(core.freq)) return false;
        Store.Station st = currentStation();
        if (st != null && (st.hasRds() || !st.customName.isEmpty())) return false;
        // known code for this frequency and that station is known: join it without asking
        Store.Station known = Seed.pi(core.freq) != 0 ? store.byPi(Seed.pi(core.freq)) : null;
        if (known != null) {
            store.attachFreq(known, core.freq);
            core.log(core.freq + " joined to " + known.label() + " (known code)");
            changed();
            return false;
        }
        return true;
    }

    public void dismissJoin() { unnamedDismissed.add(core.freq); changed(); }

    /** Measures every frequency of the station for 4 s each, then plays the best one. */
    public void testAll(final Store.Station st, final Runnable progress) {
        if (st == null || st.freqs.size() < 2) return;
        final List<Store.Freq> fs = new ArrayList<>(st.freqs);
        testStep(st, fs, 0, progress);
    }

    public boolean testing = false;
    public String testingNote = "";

    private void testStep(final Store.Station st, final List<Store.Freq> fs, final int i, final Runnable progress) {
        if (i >= fs.size()) {
            testing = false;
            testingNote = "";
            Store.Freq best = fs.get(0);
            for (Store.Freq f : fs) if (Store.bars(f) > Store.bars(best)) best = f;
            final Store.Freq win = best;
            tuneTo(win.raw, ok -> { setStatus("הכי טוב כאן: " + RadioCore.formatFreq(win.raw)); progress.run(); changed(); });
            return;
        }
        testing = true;
        final Store.Freq f = fs.get(i);
        testingNote = "בודק " + RadioCore.formatFreq(f.raw) + " (" + (i + 1) + " מתוך " + fs.size() + ")";
        progress.run();
        tuneTo(f.raw, ok -> {
            final int g = gen;
            final long t0 = SystemClock.elapsedRealtime();
            final boolean[] st0 = {false};
            final long[] piAt = {0};
            final Runnable[] tick = new Runnable[1];
            tick[0] = () -> {
                if (g != gen) { testing = false; return; }
                long el = SystemClock.elapsedRealtime() - t0;
                if ((core.statusFlags & 0x10) != 0) st0[0] = true;
                if (piAt[0] == 0 && core.pi != 0) piAt[0] = el;
                if (el < 4000) { core.post(tick[0], 200); return; }
                f.piMs = piAt[0] > 0 ? (int) piAt[0] : 0;
                if (st0[0]) f.stereoAt = System.currentTimeMillis();
                if (piAt[0] > 0) f.good(); else f.bad();
                store.save();
                testStep(st, fs, i + 1, progress);
            };
            core.post(tick[0], 200);
        });
    }

    @Override
    public void onRadioChanged() {
        if (core.pi != stablePi) { stablePi = core.pi; stablePiSince = SystemClock.elapsedRealtime(); }
        measureQuality();
        watchSeek();
        if (!afApplied && core.rdsSeen && core.connected && !scanning) {
            afApplied = true;
            if (core.afOn() != store.afWanted) {
                core.log("AF -> " + (store.afWanted ? "on" : "off") + " (user setting)");
                core.setAf(store.afWanted);
            }
        }
        if (!scanning && core.freq > 0 && (core.pi != 0 || !core.ps.isEmpty())) {
            if (core.freq != learnFreq || core.pi != learnPi
                    || !Store.normalize(core.ps).equals(Store.normalize(learnPs))) {
                learnFreq = core.freq;
                learnPs = core.ps;
                learnPi = core.pi;
                core.cancel(learn);
                // PS must stay the same for 4 s (ignores scrolling / dynamic PS text). On a
                // frequency of the station the user chose, something else must stay 30 s
                // before it is learned (a transmitter breaking in for a moment is not news).
                Store.Station chosen = store.currentStationId == null ? null : store.stations.get(store.currentStationId);
                boolean intruder = chosen != null && chosen.findNear(core.freq) != null && !matches(chosen);
                core.post(learn, intruder ? 30000 : learnPi != 0 ? 1500 : 4000);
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
        boolean rdsOk = hasRds && !core.rdsLostFor(6000);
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
            checkNewArea();
            checkAreaList();
            boolean j = offerJoin();
            if (j != joinShown) { joinShown = j; changed(); }
            if (weakOffer != 0 && (core.freq != weakFrom || scanning)) { weakOffer = 0; changed(); }
            if (busy || scanning || core.freq <= 0) return;
            Store.Station st = currentStation();
            if (st == null || st.freqs.size() < 2 || !st.hasRds()) return;
            long now = SystemClock.elapsedRealtime();
            boolean rdsLost = core.rdsLostFor(30000) && now - core.lastFreqChange > 60000;
            if (!rdsLost || now - lastFollow < 300000) return;
            lastFollow = now;
            if (store.autoFollow) {
                core.log("RDS lost on " + core.freq + ", following station");
                setStatus("הקליטה נחלשה – עובר לתדר אחר של " + st.label());
                play(st);
                return;
            }
            // not on its own: a small offer the driver can take or ignore
            for (Store.Freq f : st.candidates())
                if (Math.abs(f.raw - core.freq) > 5) {
                    weakOffer = f.raw;
                    weakFrom = core.freq;
                    weakStationId = st.id;
                    core.log("RDS lost on " + core.freq + ": offering " + f.raw + " for " + st.label());
                    changed();
                    break;
                }
        }
    };

    /** "The station faded here: go to X?" (0 = no offer). Taken with acceptWeak, dropped with dismissWeak. */
    public volatile int weakOffer = 0;
    private int weakFrom = 0;
    private String weakStationId = null;

    public String weakOfferText() {
        Store.Station st = weakStationId == null ? null : store.stations.get(weakStationId);
        if (weakOffer == 0 || st == null) return null;
        return st.label() + " נחלשה · לעבור ל-" + RadioCore.formatFreq(weakOffer) + "?";
    }

    public void acceptWeak() {
        int to = weakOffer;
        weakOffer = 0;
        if (to != 0) { core.takeAudio(); tuneTo(to, null); }
    }

    public void dismissWeak() { weakOffer = 0; changed(); }

    // ================= new area =================
    // Entering a ~10 km area never scanned, where nothing we know is heard: offer a
    // scan with a small button, only when parked (or the user taps it), once per area.

    /** Area for which the "new area – scan?" button is showing, or null. */
    public String newAreaOffer = null;

    private void checkNewArea() {
        LocationTracker lt = LocationTracker.get();
        String area = lt.area();
        if (newAreaOffer != null && !newAreaOffer.equals(area)) { newAreaOffer = null; changed(); }
        if (area == null || scanning || busy || newAreaOffer != null) return;
        if (store.scannedAreas.contains(area) || store.offeredAreas.contains(area)) return;
        if (!lt.parked()) return;
        boolean weak = core.freq <= 0 || core.rdsLostFor(10000) || !heardAroundHere();
        if (!weak) return;
        newAreaOffer = area;
        store.offeredAreas.add(area);
        while (store.offeredAreas.size() > 500) store.offeredAreas.remove(store.offeredAreas.iterator().next());
        store.save();
        core.log("new area " + area + ": offering a scan");
        changed();
    }

    private boolean heardAroundHere() {
        LocationTracker lt = LocationTracker.get();
        String c = lt.cell();
        if (c == null) return true;
        java.util.Set<String> near = new java.util.HashSet<>(java.util.Arrays.asList(lt.neighbours()));
        near.add(c);
        for (Store.Station s : store.stations.values())
            for (Store.Freq f : s.freqs)
                for (Map.Entry<String, Integer> e : f.cells.entrySet())
                    if (e.getValue() > 0 && near.contains(e.getKey())) return true;
        return false;
    }

    public void dismissNewArea() { newAreaOffer = null; changed(); }

    // ---- lists that turn on by themselves in their area (only lists the user marked) ----
    private String lastArea = null;
    private int listBeforeArea = -1;

    private void checkAreaList() {
        String area = LocationTracker.get().area();
        if (area == null || area.equals(lastArea)) return;
        lastArea = area;
        int match = -1;
        for (int i = 0; i < store.lists.size(); i++) if (area.equals(store.lists.get(i).area)) match = i;
        if (match >= 0 && match != store.activeList) {
            if (listBeforeArea < 0) listBeforeArea = store.activeList;
            store.activeList = match;
            store.save();
            setStatus("עברתי לרשימה \"" + store.lists.get(match).name + "\" (האזור שלה)");
            core.post(() -> setStatus(""), 5000);
            changed();
        } else if (match < 0 && listBeforeArea >= 0) {
            if (listBeforeArea < store.lists.size()) {
                store.activeList = listBeforeArea;
                store.save();
                setStatus("חזרתי לרשימה \"" + store.active().name + "\"");
                core.post(() -> setStatus(""), 5000);
            }
            listBeforeArea = -1;
            changed();
        }
    }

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

    /** Deep scan: waits at every station for its name (a few minutes), so all names are ready. */
    private boolean scanDeep;

    public void startScan() { startScan(false); }

    public void startScan(boolean deep) {
        cancelAll();
        scanDeep = deep;
        final int g = gen;
        scanFound.clear();
        scanResult = null;
        scanRetries = 0;
        scanLastFound = 0;
        scanLastPi = 0;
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
                final int f = core.freq;
                if (f <= scanPrev) { core.log("scan: wrapped at " + f); endScan(g); return; }
                scanPrev = f;
                // Quick scan: a short wait for the station code only (names come while listening).
                // Deep scan: a longer wait for the code, then for the name.
                long piWait = core.isAm() ? 10 : scanDeep ? 1500 : 450;
                waitFor(() -> core.pi != 0 || core.freq != f, piWait, g, x -> {
                    if (core.freq != f) { core.post(() -> seekNext(g), 100); return; }
                    Runnable stop = () -> {
                        scanStop(f);
                        setStatus((scanDeep ? "סריקה עמוקה: " : "סריקה: ") + RadioCore.formatFreq(f) + " · נמצאו " + scanFound.size());
                        if (scanFound.size() >= 80) { endScan(g); return; }
                        core.post(() -> seekNext(g), 60);
                    };
                    if (scanDeep && core.pi != 0 && (core.ps == null || core.ps.trim().isEmpty())) {
                        setStatus("סריקה עמוקה: " + RadioCore.formatFreq(f) + " · מחכה לשם…");
                        waitFor(() -> (core.ps != null && !core.ps.trim().isEmpty()) || core.freq != f, 4000, g, y -> stop.run());
                    } else stop.run();
                });
            });
        });
    }

    private int scanLastPi;

    /**
     * One stop of the scan. The same transmitter is heard on 2–3 neighbouring
     * frequencies (97.4 / 97.5 / 97.6): a stop within 0.2 MHz of the last one with the
     * same PI (or, without RDS, within 0.1) is that same station, and Store keeps only
     * the middle frequency. A different PI right beside it is a real, different station.
     */
    private void scanStop(int raw) {
        int f = Store.snap(raw);
        int pi = core.pi;
        boolean near = scanLastFound != 0 && f - scanLastFound <= Store.NEAR;
        boolean same = near && (pi != 0 ? pi == scanLastPi : f - scanLastFound <= 10 && scanLastPi == 0);
        Store.Station st;
        if (pi != 0) st = store.observe(f, core.ps, pi, core.isAm());
        else {
            st = store.byFreq(f);
            if (st != null && !st.hasRds()) st = null;
            Store.Station known = Seed.pi(f) != 0 ? store.byPi(Seed.pi(f)) : null;
            if (st == null && known != null) {
                // no RDS here, but this frequency is that station's: join it at once
                store.attachFreq(known, f);
                st = known;
                core.log("scan: " + raw + " joined to " + known.label() + " (known code)");
            }
            if (st == null) {
                Store.Station b = store.builtInAt(f);
                if (b != null) {
                    // no RDS here, but the built-in map has a station on this frequency
                    store.markGood(b, f);
                    st = b;
                    core.log("scan: " + raw + " is " + b.label() + " (built-in map)");
                }
            }
            if (st == null) st = store.observe(f, "", 0, core.isAm());
        }
        core.log("scan: " + raw + (pi != 0 ? " PI " + Integer.toHexString(pi) : " no PI")
                + (core.ps != null && !core.ps.isEmpty() ? " \"" + core.ps + "\"" : "")
                + (same ? " = same station as " + scanLastFound : ""));
        scanLastFound = f;
        scanLastPi = pi;
        if (store.hidden(st)) { core.log("scan: " + raw + " hidden (registered outside Israel)"); changed(); return; }
        if (!scanFound.contains(st.id)) scanFound.add(st.id);
        changed();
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
                // a unit that reports "seeking" is trusted as soon as it stops; others need a quiet moment
                boolean settled = core.reportsSeeking() ? (!seeking && quiet >= 250) || quiet >= 1200
                        : (!seeking && quiet >= 600) || quiet >= 1500;
                if (settled) then.run();
                else core.post(this, 50);
            }
        };
        core.post(r, 100);
    }

    private void endScan(int g) {
        if (g != gen) return;
        finishScan(true);
    }

    /** Ends the scan; tuneBack = return to what was playing before it. */
    private void finishScan(boolean tuneBack) {
        if (!scanning) return;
        scanning = false;
        busy = false;
        if (scanAfWasOn) core.setAf(true);
        String area = LocationTracker.get().area();
        if (area != null) { store.scannedAreas.add(area); store.save(); }
        newAreaOffer = null;
        scanResult = new ArrayList<>();
        for (String id : scanFound) if (store.stations.containsKey(id) && !scanResult.contains(id)) scanResult.add(id);
        core.log("scan: done, " + scanFound.size() + " stations");
        setStatus("הסריקה הסתיימה: נמצאו " + scanFound.size() + " תחנות");
        // back to what was playing before the scan
        if (tuneBack && scanBackTo > 0) tuneTo(scanBackTo, null);
        changed();
        core.post(() -> { if (!scanning) setStatus(""); }, 6000);
    }

    /** Stops a running scan, keeping what it found so far. */
    public void stopScan() {
        if (!scanning) return;
        endScan(gen);
    }

    /** Saves the last scan as one new list. */
    /**
     * After a scan, everything arranges itself: each station found (already joined by its
     * code, with every frequency it was heard on) goes into the list of this area, sorted by
     * name; scanning the same area again updates that list instead of adding another.
     * Returns the list's name.
     */
    public String organizeScan() { return organizeScan(-1, null); }

    /**
     * Puts what the scan found into a list: {@code into} = an existing list's index, or -1
     * for a new list named {@code newName}. Sorted by frequency (88 → 108), unnamed included.
     */
    public String organizeScan(int into, String newName) {
        List<String> ids = scanResult;
        scanResult = null;
        if (ids == null || ids.isEmpty()) return null;
        String area = LocationTracker.get().area();
        Store.PresetList l = into >= 0 && into < store.lists.size() ? store.lists.get(into) : null;
        if (l == null && newName != null) {
            l = new Store.PresetList(newName);
            store.lists.add(l);
        }
        if (l == null && area != null) for (Store.PresetList x : store.lists) if (area.equals(x.area)) l = x;
        if (l == null) {
            l = new Store.PresetList("סריקה " + new java.text.SimpleDateFormat("d.M", java.util.Locale.US).format(new java.util.Date()));
            if (area != null) l.area = area;
            store.lists.add(l);
        }
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
        for (String id : l.slots) if (id != null && store.stations.containsKey(id)) all.add(id);
        for (String id : ids) if (store.stations.containsKey(id)) all.add(id);
        List<Store.Station> sts = new ArrayList<>();
        for (String id : all) sts.add(store.stations.get(id));
        java.util.Collections.sort(sts, (x, y) -> Integer.compare(x.bestFreq(), y.bestFreq()));
        l.slots.clear();
        for (Store.Station x : sts) l.slots.add(x.id);
        store.activeList = store.lists.indexOf(l);
        store.save();
        changed();
        return l.name;
    }

    public int saveScanAsLists(String name) {
        List<String> ids = scanResult;
        scanResult = null;
        if (ids == null || ids.isEmpty()) return 0;
        // one list with every station found (lists have no size limit)
        Store.PresetList l = new Store.PresetList(name);
        l.slots.addAll(ids);
        store.lists.add(l);
        int made = 1;
        store.activeList = store.lists.size() - made;
        store.save();
        changed();
        return made;
    }
}
