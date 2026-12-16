package com.dani.twradio;

/**
 * Developer simulation: a pretend radio with Israeli stations, for working on the screens
 * on a computer or phone with no tuner. Tune, seek, step, scan, RDS name, code and text all
 * behave like a real unit, with small delays. Nothing here talks to any hardware.
 *
 * Turned on in Settings → מתקדם → "סימולציה (למפתחים בלבד)"; remembered between starts.
 */
final class SimLink implements RadioLink {

    /** One pretend station: frequency (10 kHz), RDS code, RDS name, radiotext lines. */
    private static final class Sim {
        final int raw, pi; final String ps; final String[] rt; final boolean stereo;
        Sim(double mhz, int pi, String ps, boolean stereo, String... rt) {
            this.raw = (int) Math.round(mhz * 100); this.pi = pi; this.ps = ps; this.stereo = stereo; this.rt = rt;
        }
    }

    // Codes and frequencies from the built-in map (Seed), so auto-join and "next frequency" work.
    // Two without a name (only code), one with no RDS at all, one foreign (for "Israeli only").
    private static final Sim[] STATIONS = {
            new Sim(88.2, 0x42E5, "KAN 88", true, "כאן 88 · מוזיקה"),
            new Sim(88.8, 0x42E4, "", true),
            new Sim(89.3, 0x441C, "GALEY", true, "גלי ישראל · שידור חי", "חדשות בכל שעה עגולה"),
            new Sim(89.7, 0x42E3, "KAN GIM", true, "כאן גימל"),
            new Sim(90.8, 0x42EA, "MORESH@J", false, "כאן מורשת · שיעור יומי"),
            new Sim(91.3, 0x42E6, "KOL MUS", true, "קול המוזיקה · קונצרט"),
            new Sim(91.8, 0x42E9, "GLGLZ", true, "גלגלצ"),
            new Sim(92.1, 0x4416, "k.barama", true, "קול ברמה · הרדיו שלך", "לפרסום התקשרו"),
            new Sim(93.0, 0x4414, "KOLHAI", true, "רדיו קול חי"),
            new Sim(94.4, 0, "", false),
            new Sim(95.5, 0x42E2, "BET", true, "כאן ב · חדשות ואקטואליה"),
            new Sim(96.6, 0x42E8, "GALATZ", true, "גלי צה\"ל"),
            new Sim(97.5, 0x42E3, "", true),
            new Sim(99.0, 0x430B, "ECO99", true, "eco99fm"),
            new Sim(101.0, 0x441A, "JERUSALM", true, "רדיו ירושלים"),
            new Sim(102.3, 0x42E8, "GALATZ", true, "גלי צה\"ל"),
            new Sim(103.7, 0x8301, "FALASTIN", false, "foreign station (test)"),
            new Sim(104.9, 0x42E1, "KAN TARB", true, "כאן תרבות"),
            new Sim(106.5, 0x441C, "GALEY", true, "גלי ישראל"),
    };

    private static final int FM_MIN = 8750, FM_MAX = 10800;

    private final RadioCore core;
    private int gen = 0;      // bumps on every new frequency, cancels old RDS timers
    private int rtIndex = 0;

    SimLink(RadioCore core) { this.core = core; }

    @Override public String name() { return "Simulation"; }

    @Override public boolean open() {
        core.log("SIMULATION: pretend radio, no hardware");
        core.fmMin = FM_MIN; core.fmMax = FM_MAX; core.fmStep = 10;
        core.rangeInfo = "simulation";
        core.radioOn = true; core.sourceIsRadio = true;
        core.post(() -> {
            core.linkUp();
            land(core.freq >= FM_MIN && core.freq <= FM_MAX ? core.freq : 9550);
        }, 300);
        return true;
    }

    @Override public void close() { gen++; }

    @Override public void requestState() { core.changed(); }

    @Override public void tune(int raw) {
        if (!RadioCore.isFmRaw(raw)) { core.log("sim: AM not simulated"); return; }
        core.log("sim > tune " + RadioCore.formatFreq(raw));
        int f = clamp(raw);
        core.post(() -> land(f), 120);
    }

    @Override public void step(boolean up) {
        int f = core.freq + (up ? 10 : -10);
        if (f > FM_MAX) f = FM_MIN;
        if (f < FM_MIN) f = FM_MAX;
        final int t = f;
        core.post(() -> land(t), 80);
    }

    /** Seek: "seeking" flag on, a short pause per station passed, lands on the next one. */
    @Override public void seek(boolean up) {
        int from = core.freq;
        Sim next = null;
        for (int i = 0; i < STATIONS.length; i++) {
            Sim s = STATIONS[up ? i : STATIONS.length - 1 - i];
            if (up ? s.raw > from : s.raw < from) { next = s; break; }
        }
        if (next == null) next = up ? STATIONS[0] : STATIONS[STATIONS.length - 1];   // wraps round
        core.log("sim > seek " + (up ? "up" : "down") + " → " + RadioCore.formatFreq(next.raw));
        core.statusFlags |= 0x80;
        core.changed();
        final int t = next.raw;
        int ms = 300 + Math.min(1200, Math.abs(t - from) * 2);
        core.post(() -> { core.statusFlags &= ~0x80; land(t); }, ms);
    }

    @Override public void browseScan() { core.log("sim: browse scan not simulated"); }
    @Override public void setBand(int band) { core.band = band == 2 ? 0 : band; core.changed(); }
    @Override public void gotoPreset(int index) { core.log("sim: presets are the app's own"); }

    @Override public void setAf(boolean on) {
        core.rdsFlags = on ? core.rdsFlags | 0x40 : core.rdsFlags & ~0x40;
        core.rdsSeen = true;
        core.changed();
    }

    @Override public void setReg(boolean on) {
        core.rdsFlags = on ? core.rdsFlags | 0x04 : core.rdsFlags & ~0x04;
        core.changed();
    }

    @Override public void setLoc(boolean on) {
        core.statusFlags = on ? core.statusFlags | 0x08 : core.statusFlags & ~0x08;
        core.changed();
    }

    @Override public void takeAudio() { core.sourceIsRadio = true; core.radioOn = true; }
    @Override public void radioOff() { core.radioOn = false; core.changed(); }
    @Override public void setForeground(boolean fg) { }
    @Override public boolean directTrusted() { return true; }
    @Override public boolean reportsSeeking() { return true; }

    @Override public void raw(int what, int a1, int a2, int argc) {
        core.log("sim: raw message " + what + " ignored");
    }

    // ---------- the pretend tuner ----------

    private static int clamp(int raw) { return Math.max(FM_MIN, Math.min(FM_MAX, raw)); }

    private static Sim at(int raw) {
        for (Sim s : STATIONS) if (s.raw == raw) return s;
        return null;
    }

    /** The tuner arrived: report the frequency, then code, name and text like a real radio. */
    private void land(int raw) {
        final int g = ++gen;
        core.onFrequency(raw);
        core.statusFlags &= ~0x10;
        core.changed();
        final Sim s = at(raw);
        if (s == null) return;                                  // only noise here
        if (s.stereo) core.post(() -> { if (g == gen) { core.statusFlags |= 0x10; core.changed(); } }, 200);
        if (s.pi == 0) return;                                  // a station with no RDS
        core.post(() -> { if (g == gen) { core.onPi(s.pi); core.changed(); } }, 350);
        if (!s.ps.isEmpty())
            core.post(() -> { if (g == gen) { core.onPs(s.ps); core.changed(); } }, 1100);
        if (s.rt.length > 0) {
            rtIndex = 0;
            core.post(new Runnable() {
                @Override public void run() {
                    if (g != gen) return;
                    core.rt = s.rt[rtIndex++ % s.rt.length];
                    core.rdsAlive();
                    core.changed();
                    core.post(this, 6000);                      // text keeps coming, like the real thing
                }
            }, 2200);
        }
    }
}
