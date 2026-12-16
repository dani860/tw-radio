package com.dani.twradio;

import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * On-device check of what this head unit's radio supports: state query,
 * RDS name and PI, stereo flag, direct tuning, step/seek direction and size,
 * and whether the AF and LOC/DX switches answer. Every test that moves away
 * from the current frequency tunes back to it afterwards.
 */
public final class Diagnostics {

    public enum State { WAIT, RUN, PASS, FAIL, INFO }

    public static final class Item {
        public final String title;
        public State state = State.WAIT;
        public String detail = "";
        Item(String t) { title = t; }
    }

    public interface Listener {
        void onUpdate();
        void onDone();
    }

    private interface Step { void run(Runnable next); }
    private interface Cond { boolean test(); }
    private interface Done { void done(boolean ok); }

    private final RadioCore core = RadioCore.get();
    private final Controller ctl;
    private Listener listener;

    public final List<Item> items = new ArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    public boolean running = false;
    public long startedAt = 0;
    private int token = 0;
    private int origFreq = 0;
    private Map<Integer, Integer> countsAtStart = new TreeMap<>();

    private final Item iKind;
    private final Item iConn, iQuery, iRange, iName, iPi, iFlags, iDirect, iStep, iSeek, iAf, iLoc, iMsgs;

    public Diagnostics(Controller ctl) {
        this.ctl = ctl;
        iKind = add("סוג המכשיר");
        iConn = add("חיבור לרדיו");
        iQuery = add("בקשת מצב מהרדיו");
        iRange = add("תחום תדרים וצעד (הודעה 1030)");
        iName = add("שם תחנה (PS)");
        iPi = add("קוד תחנה (PI)");
        iFlags = add("סטריאו ורגישות (דגלי מצב)");
        iDirect = add("כיוון ישיר לתדר");
        iStep = add("צעד תדר: כיוון וגודל");
        iSeek = add("חיפוש תחנה: כיוון");
        iAf = add("מתג AF (מעבר תדר של הרדיו)");
        iLoc = add("מתג LOC/DX (רגישות)");
        iMsgs = add("הודעות שהתקבלו בזמן הבדיקה");

        steps.add(this::stepKind);
        steps.add(this::stepConnect);
        steps.add(this::stepQuery);
        steps.add(this::stepRange);
        steps.add(this::stepRds);
        steps.add(this::stepFlags);
        steps.add(this::stepDirect);
        steps.add(this::stepStep);
        steps.add(this::stepSeek);
        steps.add(this::stepAf);
        steps.add(this::stepLoc);
        steps.add(this::stepMsgs);
    }

    private Item add(String t) {
        Item i = new Item(t);
        items.add(i);
        return i;
    }

    public void setListener(Listener l) { listener = l; }

    public void start() {
        if (running) return;
        for (Item i : items) { i.state = State.WAIT; i.detail = ""; }
        ctl.cancelAll();
        ctl.busy = true; // keeps auto-follow and background work out of the way
        running = true;
        startedAt = System.currentTimeMillis();
        countsAtStart = new TreeMap<>(core.msgCount);
        final int t = ++token;
        core.log("=== diagnostics start ===");
        update();
        runStep(0, t);
    }

    public void cancel() {
        if (!running) return;
        token++;
        for (Item i : items) if (i.state == State.RUN || i.state == State.WAIT) {
            i.state = State.INFO;
            i.detail = "בוטל";
        }
        finish();
    }

    private void runStep(final int i, final int t) {
        if (t != token) return;
        if (i >= steps.size()) { finish(); return; }
        steps.get(i).run(() -> core.post(() -> runStep(i + 1, t), 300));
    }

    private void finish() {
        running = false;
        ctl.busy = false;
        core.log("=== diagnostics end ===");
        update();
        if (listener != null) listener.onDone();
    }

    private void update() { if (listener != null) listener.onUpdate(); }

    private void set(Item it, State s, String d) {
        it.state = s;
        it.detail = d;
        update();
    }

    // ---------------- steps ----------------

    /** Which kind of unit: only looks, sends nothing. Its full findings go into the log. */
    private void stepKind(Runnable next) {
        String k = Platform.kind(ctl.app);
        core.log("platform:\n" + Platform.report(ctl.app).trim());
        set(iKind, State.INFO, Platform.TOPWAY.equals(k) ? "TopWay: נתמך" : Platform.JANCAR.equals(k) || k.startsWith(Platform.FYT) ? k + ": נתמך בניסיון (עדיין לא נבדק במכשיר כזה)" : k + " · עדיין לא נתמך, הפרטים נשמרו ביומן");
        next.run();
    }

    private void stepConnect(Runnable next) {
        set(iConn, State.RUN, "");
        if (!core.connected) core.connect();
        // some links (FYT) connect a moment later
        delay(core.connected ? 0 : 3000, () -> connected(next));
    }

    private void connected(Runnable next) {
        if (core.connected && !core.isTopWay()) {
            set(iConn, State.PASS, "מחובר דרך " + core.linkName());
            // the remaining checks speak TopWay; on this unit the log shows what happened
            for (Item i : items) if (i != iConn && i != iKind) { i.state = State.INFO; i.detail = "לא נבדק במכשיר מסוג זה (ראו יומן)"; }
            finish();
        } else if (core.connected) {
            set(iConn, State.PASS, "מחובר");
            next.run();
        } else {
            set(iConn, State.FAIL, core.error == null ? "אין חיבור" : core.error);
            for (Item i : items) if (i != iConn && i != iKind) { i.state = State.FAIL; i.detail = "אין חיבור לרדיו"; }
            finish();
        }
    }

    private void stepQuery(final Runnable next) {
        set(iQuery, State.RUN, "");
        final int s1 = count(1025), r1 = count(1028), g1 = count(1030);
        core.write(RadioCore.MSG_STATUS, 255);
        core.write(RadioCore.MSG_RDS, 255);
        core.write(RadioCore.MSG_RT, 0);
        delay(2000, () -> {
            int s = count(1025) - s1, r = count(1028) - r1, g = count(1030) - g1;
            origFreq = core.freq;
            String d = String.format(Locale.US, "תשובות: 1025×%d, 1028×%d, 1030×%d · בנד %s · תדר %s",
                    s, r, g, bandName(), RadioCore.formatFreq(core.freq));
            set(iQuery, s > 0 ? State.PASS : State.FAIL, d);
            next.run();
        });
    }

    private void stepRange(Runnable next) {
        if (core.rangeInfo == null) set(iRange, State.FAIL, "לא התקבלה הודעה 1030");
        else set(iRange, State.INFO, core.rangeInfo);
        next.run();
    }

    private void stepRds(final Runnable next) {
        set(iName, State.RUN, "ממתין עד 8 שניות…");
        set(iPi, State.RUN, "ממתין עד 8 שניות…");
        final long t0 = SystemClock.elapsedRealtime();
        final boolean hadPs = !core.ps.isEmpty(), hadPi = core.pi != 0;
        waitFor(() -> !core.ps.isEmpty() && core.pi != 0, 8000, ok -> {
            long ms = SystemClock.elapsedRealtime() - t0;
            if (!core.ps.isEmpty())
                set(iName, State.PASS, "\"" + core.ps + "\"" + (hadPs ? " (כבר היה)" : " אחרי " + ms + " מ\"ש"));
            else
                set(iName, State.FAIL, "לא הגיע שם תחנה ב-" + RadioCore.formatFreq(core.freq) + " (אולי אין RDS בתדר הזה)");
            if (core.pi != 0)
                set(iPi, State.PASS, String.format(Locale.US, "PI = %04X%s", core.pi, hadPi ? " (כבר היה)" : ""));
            else
                set(iPi, State.FAIL, "לא הגיע PI. ריכוז התחנות יעבוד לפי שם");
            next.run();
        });
    }

    private void stepFlags(Runnable next) {
        int f = core.statusFlags;
        String d = String.format(Locale.US, "סטריאו: %s · LOC/DX: %s · סריקה: %s · דגלים=0x%02X · RDS=0x%02X",
                yes(f & 0x10), yes(f & 0x08), yes(f & 0x80), f, core.rdsFlags);
        set(iFlags, State.INFO, d);
        next.run();
    }

    private void stepDirect(final Runnable next) {
        set(iDirect, State.RUN, "");
        if (origFreq <= 0) { set(iDirect, State.FAIL, "תדר נוכחי לא ידוע"); next.run(); return; }
        final int target = targetNear(origFreq);
        core.directTune(target);
        waitFor(() -> core.freq == target, 1500, ok -> {
            if (ok) {
                ctl.store.directTuneWorks = 1;
                set(iDirect, State.PASS, "הגיע ל-" + RadioCore.formatFreq(target) + " מיד");
            } else {
                if (core.freq == origFreq) ctl.store.directTuneWorks = 0;
                set(iDirect, State.FAIL, "ביקשתי " + RadioCore.formatFreq(target) + ", הרדיו ב-" + RadioCore.formatFreq(core.freq));
            }
            ctl.store.save();
            restore(next);
        });
    }

    private void stepStep(final Runnable next) {
        set(iStep, State.RUN, "");
        final int before = core.freq;
        core.step(true);
        waitFor(() -> core.freq != before, 1500, ok -> {
            if (!ok) { set(iStep, State.FAIL, "התדר לא זז"); restore(next); return; }
            int delta = core.freq - before;
            if (delta != 0 && Math.abs(delta) <= 50) { ctl.store.stepRaw = Math.abs(delta); ctl.store.save(); }
            String size = RadioCore.isFmRaw(before) ? (Math.abs(delta) * 10) + " kHz" : Math.abs(delta) + " kHz";
            if (delta > 0) set(iStep, State.PASS, "\"צעד למעלה\" עולה · גודל צעד " + size);
            else set(iStep, State.FAIL, "\"צעד למעלה\" יורד (הכיוון הפוך) · גודל צעד " + size);
            restore(next);
        });
    }

    private void stepSeek(final Runnable next) {
        set(iSeek, State.RUN, "מחפש תחנה (עד 15 שניות)…");
        final int before = core.freq;
        core.seek(true);
        waitFor(() -> core.freq != before, 15000, moved -> {
            if (!moved) { set(iSeek, State.FAIL, "החיפוש לא התחיל"); restore(next); return; }
            waitFor(() -> SystemClock.elapsedRealtime() - core.lastFreqChange > 1200, 20000, settled -> {
                int after = core.freq;
                boolean up = after > before || before > after + 1500; // wrapped past the top
                String d = RadioCore.formatFreq(before) + " ← " + RadioCore.formatFreq(after);
                set(iSeek, up ? State.PASS : State.FAIL, (up ? "\"חיפוש למעלה\" עולה: " : "הכיוון הפוך: ") + d);
                restore(next);
            });
        });
    }

    private void stepAf(final Runnable next) {
        set(iAf, State.RUN, "");
        if (count(1028) == 0) { set(iAf, State.FAIL, "לא התקבלו דגלי RDS (הודעה 1028)"); next.run(); return; }
        final boolean orig = (core.rdsFlags & 0x40) != 0;
        toggleTest(RadioCore.MSG_RDS, 0, () -> (core.rdsFlags & 0x40) != 0, (on1, on0) -> {
            if (on1 != on0) set(iAf, State.PASS, "מגיב · פקודה 1 ← AF " + yes(on1) + ", פקודה 0 ← AF " + yes(on0));
            else set(iAf, State.FAIL, "הדגל לא השתנה (AF " + yes(on1) + ")");
            core.write(RadioCore.MSG_RDS, 0, orig == on1 ? 1 : 0);
            delay(600, next);
        });
    }

    private void stepLoc(final Runnable next) {
        set(iLoc, State.RUN, "");
        final boolean orig = (core.statusFlags & 0x08) != 0;
        toggleTest(RadioCore.MSG_STATUS, 4, () -> (core.statusFlags & 0x08) != 0, (on1, on0) -> {
            if (on1 != on0) set(iLoc, State.PASS, "מגיב · פקודה 1 ← דגל " + yes(on1) + ", פקודה 0 ← דגל " + yes(on0));
            else set(iLoc, State.FAIL, "הדגל לא השתנה");
            core.write(RadioCore.MSG_STATUS, 4, orig == on1 ? 1 : 0);
            delay(600, next);
        });
    }

    private void stepMsgs(Runnable next) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : core.msgCount.entrySet()) {
            Integer before = countsAtStart.get(e.getKey());
            int n = e.getValue() - (before == null ? 0 : before);
            if (n <= 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(e.getKey()).append('×').append(n);
        }
        set(iMsgs, State.INFO, sb.length() == 0 ? "לא התקבלו הודעות" : sb.toString());
        next.run();
    }

    // ---------------- helpers ----------------

    private interface Pair { void got(boolean on1, boolean on0); }

    /** Sends value 1, then 0, for a switch, and reads its flag after each. */
    private void toggleTest(final int what, final int sub, final Cond flag, final Pair cb) {
        core.write(what, sub, 1);
        delay(400, () -> {
            query();
            delay(1200, () -> {
                final boolean on1 = flag.test();
                core.write(what, sub, 0);
                delay(400, () -> {
                    query();
                    delay(1200, () -> cb.got(on1, flag.test()));
                });
            });
        });
    }

    private void query() {
        core.write(RadioCore.MSG_STATUS, 255);
        core.write(RadioCore.MSG_RDS, 255);
    }

    private void restore(final Runnable next) {
        if (origFreq <= 0 || core.freq == origFreq) { next.run(); return; }
        final int t = token;
        ctl.tuneTo(origFreq, ok -> {
            ctl.busy = true; // tuneTo clears it
            if (t == token) delay(800, next);
        });
    }

    private int targetNear(int raw) {
        if (RadioCore.isFmRaw(raw)) return raw < 10700 ? raw + 20 : raw - 20;
        return raw < 1600 ? raw + 9 : raw - 9;
    }

    private int count(int what) {
        Integer n = core.msgCount.get(what);
        return n == null ? 0 : n;
    }

    private String bandName() { return core.band == 2 ? "AM" : "FM" + (core.band + 1); }

    private static String yes(int bit) { return bit != 0 ? "כן" : "לא"; }
    private static String yes(boolean b) { return b ? "כן" : "לא"; }

    private void delay(long ms, final Runnable r) {
        final int t = token;
        core.post(() -> { if (t == token) r.run(); }, ms);
    }

    private void waitFor(final Cond c, final long timeout, final Done cb) {
        final int t = token;
        final long end = SystemClock.elapsedRealtime() + timeout;
        Runnable r = new Runnable() {
            @Override public void run() {
                if (t != token) return;
                if (c.test()) { cb.done(true); return; }
                if (SystemClock.elapsedRealtime() >= end) { cb.done(false); return; }
                core.post(this, 100);
            }
        };
        core.post(r, 100);
    }

    // ---------------- report ----------------

    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("--- diagnostics");
        if (startedAt > 0) sb.append(String.format(Locale.US, " %tF %<tT", startedAt));
        sb.append(" ---\n");
        for (Item i : items) {
            sb.append('[').append(i.state).append("] ").append(i.title);
            if (!i.detail.isEmpty()) sb.append(": ").append(i.detail);
            sb.append('\n');
        }
        return sb.toString();
    }
}
