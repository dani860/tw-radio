package com.dani.twradio;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Persistent data: the station directory (one entry per real station, merged
 * across all the frequencies it is heard on) and the user's preset lists.
 *
 * Merging: by RDS PI when the radio sends one, otherwise by station name.
 * A frequency that already belongs to a named station keeps belonging to it
 * when a different name shows up on it: that name becomes an alias (stations
 * that rotate their name text would otherwise split into many entries).
 * Manual merge and split fix whatever the automatic rules get wrong.
 */
public final class Store {


    /** Colours offered for stations (also the automatic ones). */
    public static final int[] PALETTE = {
            0xFF35E0FF, 0xFFFFB547, 0xFFFF5C9A, 0xFF9B7BFF,
            0xFF3DFFA8, 0xFF4F8BFF, 0xFFFF7A45, 0xFFE6E04A
    };

    // ---------------- model ----------------

    public static final class Freq {
        public int raw;
        public int score;      // grows when RDS confirms the station on this frequency
        public long lastOk;
        /**
         * ~10 km areas where ANOTHER station was heard on this frequency (the same frequency is
         * used by different stations in different parts of the country). There this frequency
         * is tried last; everywhere else it stays this station's.
         */
        public final java.util.Set<String> otherHere = new java.util.TreeSet<>();

        public boolean takenHere() {
            String a = LocationTracker.get().area();
            return a != null && otherHere.contains(a);
        }

        /** Last time the radio showed stereo here (strong signal), 0 = never seen. */
        public long stereoAt;
        /** How long the PI took to arrive the last time (ms), 0 = unknown; short = clean signal. */
        public int piMs;
        /** Score per ~2 km location cell (see LocationTracker), most recently used last. */
        public final Map<String, Integer> cells = new LinkedHashMap<>();
        /** Came from the built-in map and was never heard yet (not an echo to fold away). */
        public boolean fromMap;
        Freq(int raw) { this.raw = raw; }

        /** From the map and never heard: a real transmitter somewhere, maybe not here. */
        public boolean mapOnly() { return fromMap && lastOk == 0 && score == 0 && cells.isEmpty(); }

        /** Heard well here (RDS confirmed). */
        void good() {
            score = Math.min(20, score + 1);
            lastOk = System.currentTimeMillis();
            bump(1);
        }

        /** Lost or not found here. */
        void bad() {
            score = Math.max(-10, score - 2);
            bump(-2);
        }

        private void bump(int d) {
            String c = LocationTracker.get().cell();
            if (c == null) return;
            Integer old = cells.remove(c);
            int v = Math.max(-10, Math.min(20, (old == null ? 0 : old) + d));
            cells.put(c, v);
            while (cells.size() > 300) cells.remove(cells.keySet().iterator().next());
        }

        /** How good this frequency is around the current location (0 when unknown). */
        public int localScore() {
            if (takenHere()) return -1000;
            LocationTracker lt = LocationTracker.get();
            String c = lt.cell();
            if (c == null) return 0;
            Integer here = cells.get(c);
            int sum = here == null ? 0 : here * 3;
            for (String n : lt.neighbours()) {
                Integer v = cells.get(n);
                if (v != null) sum += v;
            }
            return sum;
        }
    }

    /** The RDS code's first digit is the country; Israel's is 4. No code = unknown, kept. */
    public static boolean foreign(int pi) { return pi != 0 && ((pi >> 12) & 0xF) != 4; }

    /** Hidden by the "Israeli stations only" setting. */
    public boolean hidden(Station st) { return israelOnly && st != null && foreign(st.pi); }

    /** A random id for this install, made once (so logs from one unit can be told apart). */
    public String installId() {
        if (installId == null || installId.isEmpty()) {
            installId = java.util.UUID.randomUUID().toString().substring(0, 8);
            save();
        }
        return installId;
    }

    public static final class Station {
        public String id;
        public String name = "";
        public String customName = "";
        public int pi;
        public boolean am;
        public int color = 0;  // 0 = automatic
        /** Set on a station that came from the built-in map (its key in {@link Seed.Entry}). */
        public String builtIn = "";
        public final List<String> aliases = new ArrayList<>();
        public final List<Freq> freqs = new ArrayList<>();
        /** Neighbour frequencies joined into a real one (heard there only as its echo). Kept,
         *  not forgotten: heard alone somewhere else, they come back as a real frequency. */
        public final java.util.Set<Integer> ghosts = new java.util.TreeSet<>();
        /** Frequencies the user removed: the built-in map does not add them back. */
        public final java.util.Set<Integer> dropped = new java.util.TreeSet<>();
        /** The user's answers, by area: "raw@zone" = yes this is the station here / no it is not. */
        public final java.util.Set<String> yesHere = new java.util.TreeSet<>(), noHere = new java.util.TreeSet<>();
        /** raw@zone → how often another station's code was heard where the user said yes (not saved). */
        public final java.util.Map<String, Integer> disputed = new java.util.HashMap<>();
        /** The user's own answer for this frequency in this area: 1 yes, -1 no, 0 none. */
        public int answerHere(int raw) {
            String k = snap(raw) + "@" + zone();
            return yesHere.contains(k) ? 1 : (noHere.contains(k) ? -1 : 0);
        }

        public String label() {
            if (!customName.isEmpty()) return customName;
            if (!name.isEmpty()) return name;
            return freqs.isEmpty() ? "?" : RadioCore.formatFreq(freqs.get(0).raw);
        }

        public int colorValue() {
            if (color != 0) return color;
            return PALETTE[Math.abs(id == null ? 0 : id.hashCode()) % PALETTE.length];
        }

        public Freq find(int raw) {
            for (Freq f : freqs) if (f.raw == raw) return f;
            return null;
        }

        /** This frequency, or one of this station's within 0.2 MHz of it (FM). */
        public Freq findNear(int raw) {
            Freq f = find(raw);
            if (f != null || !RadioCore.isFmRaw(raw)) return f;
            Freq best = null;
            // "the neighbour is the same station" only for frequencies really heard: a map
            // frequency (רדיו חיפה 107.5) must not pull in 107.6 somewhere it was never heard
            for (Freq x : freqs)
                if (!x.mapOnly() && Math.abs(x.raw - raw) <= NEAR && (best == null || Math.abs(x.raw - raw) < Math.abs(best.raw - raw))) best = x;
            return best;
        }

        public boolean knowsName(String n) {
            return name.equals(n) || aliases.contains(n);
        }

        /** Frequencies ordered best-first: best here, then best overall, then most recent. */
        public List<Freq> ranked() {
            List<Freq> l = new ArrayList<>(freqs);
            Collections.sort(l, (a, b) -> {
                int la = a.localScore(), lb = b.localScore();
                if (la != lb) return Integer.compare(lb, la);
                if (a.score != b.score) return Integer.compare(b.score, a.score);
                return Long.compare(b.lastOk, a.lastOk);
            });
            return l;
        }

        /**
         * The frequencies worth trying here, best first: heard ones, and map ones that belong
         * to this region. Never empty when the station has a frequency; at most 5.
         */
        public List<Freq> candidates() {
            List<Freq> out = new ArrayList<>();
            String z = zone();
            for (Freq f : ranked()) {
                if (noHere.contains(f.raw + "@" + z)) continue;              // the user said: not here
                if (!f.mapOnly() || Seed.likelyHere(f.raw) || yesHere.contains(f.raw + "@" + z)) out.add(f);
            }
            if (out.isEmpty()) out = ranked();
            return out.size() > 5 ? new ArrayList<>(out.subList(0, 5)) : out;
        }

        public int bestFreq() {
            List<Freq> r = ranked();
            return r.isEmpty() ? 0 : r.get(0).raw;
        }

        public boolean hasRds() { return pi != 0 || !name.isEmpty(); }
    }

    /** A list of station buttons. No fixed size: it grows as stations are saved. */
    public static final class PresetList {
        /** The name as shown: with a pin when the list turns on by itself in its area. */
        public String label() { return area == null || area.isEmpty() ? name : "📍 " + name; }

        public String name;
        /** ~10 km area (LocationTracker.area) where this list turns on by itself; "" = never. */
        public String area = "";
        public final java.util.ArrayList<String> slots = new java.util.ArrayList<>();
        PresetList(String name) { this.name = name; }

        public int size() { return slots.size(); }

        public String get(int i) { return i >= 0 && i < slots.size() ? slots.get(i) : null; }

        public void set(int i, String id) {
            while (slots.size() <= i) slots.add(null);
            slots.set(i, id);
            trim();
        }

        /** Index of the first empty button, or the end of the list. */
        public int firstEmpty() {
            int i = slots.indexOf(null);
            return i < 0 ? slots.size() : i;
        }

        void trim() { while (!slots.isEmpty() && slots.get(slots.size() - 1) == null) slots.remove(slots.size() - 1); }
    }

    // ---------------- data ----------------

    public final Map<String, Station> stations = new LinkedHashMap<>();
    /** Built-in stations the user deleted (by key): they are not added again. */
    public final java.util.Set<String> removedBuiltIn = new java.util.TreeSet<>();
    /** Version of the built-in map last added (see {@link #addBuiltIn}). */
    public int builtInVersion = 0;
    static final int BUILT_IN_VERSION = 2;   // 2: קול חי מיוזיק, קול פליי
    public final List<PresetList> lists = new ArrayList<>();
    public int activeList = 0;
    public boolean autoFollow = false;
    /** The radio's own AF (automatic frequency jumping): off unless the user turns it on. */
    public boolean afWanted = false;
    /** Back on the main screen: false = radio off (like the stock radio), true = keep playing. */
    public boolean backKeepsPlaying = false;
    /** Theme "שידור": the playing station's colour tints the screen. */
    public boolean stationColors = true;
    /** Theme "שידור", personal look: accent, glow 0–2, motion 0 full / 1 gentle / 2 still, bigger buttons, bigger frequency. */
    public int accentColor = 0xFF38E1FF;
    /** The colour of the windows and Settings, any theme; 0 = the theme's own. */
    public int dialogColor = 0;
    public int glowLevel = 1;
    public int motion = 0;
    public boolean bigButtons = false;
    public boolean bigFreq = false;
    /** Theme "שידור": words under the top-bar buttons (הגדרות, תחנות, סריקה). */
    public boolean iconLabels = true;
    /** Car started again: come back to this app if it was on screen when the car stopped. */
    public boolean returnToApp = true;
    /** The first-run offer to send a diagnostics log was shown. */
    public boolean diagOffered = false;
    /** Name the user gave for the developer's logs (optional), and a random id per install. */
    public String userName = "";
    public String installId = "";
    /** Hide stations whose RDS code says they are registered outside Israel (country digit ≠ 4). */
    public boolean israelOnly = false;
    /** The first-start steps (Wizard) were gone through or skipped. */
    public boolean wizardDone = false;
    /** The tips are still owed: shown once on a later start. */
    public boolean tipsPending = false;
    /** We already explained once why "display over other apps" is needed. */
    public boolean overlayAsked = false;
    /** The area chosen by hand ("" = by location). Used where there is no location, or when the user prefers it. */
    public static String manualZone = "";
    /** The area we were in last: used while there is no fresh location (start of a drive). */
    public static String lastZone = "";
    public boolean inFront = false;
    /** Lower the radio while navigation speaks (best effort; percent of the normal volume). */
    public boolean duckNav = false;
    public int duckPercent = 30;
    /** ~10 km areas already scanned, and areas where a scan was already offered. */
    public final java.util.Set<String> scannedAreas = new java.util.LinkedHashSet<>();
    public final java.util.Set<String> offeredAreas = new java.util.LinkedHashSet<>();
    public boolean wheelControl = true;
    public boolean autoResume = true;     // after start-up / wake: tune back to the last station
    public String theme = "base";         // new installs start on בסיס
    /** בסיס with one row of station keys instead of two (what חדיש was). */
    public boolean baseOneRow = false;
    public int dayNight = 0;              // 0 by the hour, 1 day, 2 night, 3 like the screen
    public boolean animations = true;
    public boolean mediaSession = false;  // show the station to the system's media controls (experimental)
    /** Steering-wheel key code -> action name (see Controller.ACTIONS); empty = defaults. */
    public final Map<Integer, String> keyMap = new LinkedHashMap<>();
    public int directTuneWorks = -1;      // -1 unknown, 0 no, 1 yes
    public int stepRaw = 0;               // measured tuning step (raw units), 0 = unknown
    public String currentStationId = null;

    private final SharedPreferences prefs;
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private static Store instance;
    /** Set when the saved data could not be read on start; shown once to the user. */
    public String loadProblem = null;

    public static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    /**
     * Careful load: if the saved data is damaged it is never overwritten. The damaged text is
     * kept aside (data_broken), the previous good copy (data_prev) is loaded instead, and the
     * user is told. Nothing is saved over the original until something loaded cleanly.
     */
    private Store(Context c) {
        app = c;
        prefs = c.getSharedPreferences("radio", Context.MODE_PRIVATE);
        String s = prefs.getString("data", null);
        if (s != null) {
            try {
                fromJson(s);
            } catch (Exception e) {
                clearAll();
                prefs.edit().putString("data_broken", s).commit();
                String prev = prefs.getString("data_prev", null);
                boolean ok = false;
                if (prev != null) {
                    try { fromJson(prev); ok = true; } catch (Exception e2) { clearAll(); }
                }
                loadProblem = ok
                        ? "קובץ התחנות נפגם. נטען העותק הקודם, והקובץ הפגום נשמר בצד."
                        : "קובץ התחנות נפגם ולא נמצא עותק קודם. אפשר לשחזר מגיבוי (הגדרות ← נתונים). הקובץ הפגום נשמר בצד.";
                if (!ok) saveBlocked = true; // don't write an empty store over the damaged one
            }
        }
        fixUp();
        if (builtInVersion < BUILT_IN_VERSION && !saveBlocked) addBuiltIn();
        main.postDelayed(this::dailyBackup, 15000);
    }

    private boolean saveBlocked = false;

    private void clearAll() {
        stations.clear();
        removedBuiltIn.clear();
        lists.clear();
        keyMap.clear();
        scannedAreas.clear();
        offeredAreas.clear();
    }

    /** Once a day: a copy of everything in Download/TwRadio (the last 7 are kept). */
    private void dailyBackup() {
        if (app == null || stations.isEmpty()) return;
        String today = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(new java.util.Date());
        if (today.equals(prefs.getString("auto_backup_day", ""))) return;
        final String json;
        try { json = toJson(); } catch (Exception e) { return; }
        new Thread(() -> {
            try {
                LogExport.autoBackup(app, "twradio-auto-" + today + ".json", json, 7);
                prefs.edit().putString("auto_backup_day", today).apply();
            } catch (Exception ignored) { }
        }, "twradio-backup").start();
    }

    private void fixUp() {
        for (Station s : stations.values()) mergeNeighbours(s);
        // An unnamed entry whose frequency a named station also has is that station: its
        // buttons follow it and the entry goes.
        for (Station b : new ArrayList<>(stations.values())) {
            if (b.hasRds() || !b.customName.isEmpty() || b.freqs.size() != 1) continue;
            int raw = b.freqs.get(0).raw;
            for (Station s : stations.values())
                if (s != b && s.hasRds() && s.find(raw) != null) {
                    stations.remove(b.id);
                    renameRefs(b.id, s.id);
                    break;
                }
        }
        // Buttons left pointing at an unnamed station that was later found to be a known
        // one (bug in 1.0-beta4): point them at the station on that frequency again.
        for (PresetList l : lists) {
            for (int i = 0; i < l.size(); i++) {
                String id = l.get(i);
                if (id == null || stations.containsKey(id) || !id.startsWith("F:")) continue;
                try {
                    Station now = byFreq(Integer.parseInt(id.substring(2)));
                    if (now == null) continue;
                    if (l.slots.contains(now.id)) { l.slots.remove(i); i--; }
                    else l.slots.set(i, now.id);
                } catch (NumberFormatException ignored) { }
            }
            l.trim();
        }
        if (lists.isEmpty()) lists.add(new PresetList("מועדפים"));
        if (activeList < 0 || activeList >= lists.size()) activeList = 0;
    }

    public PresetList active() { return lists.get(activeList); }

    // ---------------- merging ----------------

    public static String normalize(String ps) {
        if (ps == null) return "";
        return ps.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    /**
     * Records that {@code raw} carries a station with the given RDS name / PI.
     * Returns the station it was filed under.
     */
    // ---------------- adjacent frequencies ----------------
    // A strong FM station is also heard 0.05–0.2 MHz beside its real frequency (log and
    // test 2026-12-13: GIMEL at 97.4, 97.5 and 97.6). Stations here sit on a 0.1 MHz grid,
    // so frequencies are rounded to it, and a station's frequencies closer than NEAR are one
    // transmitter: only its centre is kept. "Other frequencies" are real, distant transmitters.
    public static final int NEAR = 10; // 0.1 MHz between neighbours of one transmitter

    /** FM to the 0.1 MHz grid; AM unchanged. */
    public static int snap(int raw) {
        return RadioCore.isFmRaw(raw) ? Math.round(raw / 10f) * 10 : raw;
    }

    /** Keeps one frequency per cluster of adjacent ones: the middle one, else the best known. */
    void mergeNeighbours(Station st) {
        for (Freq f : st.freqs) f.raw = snap(f.raw);
        // Echoes already known (ghosts) take part as placeholders, so a cluster that arrives
        // one frequency at a time (97.4, then 97.5, then 97.6) still ends on its centre.
        java.util.List<Freq> all = new ArrayList<>(st.freqs);
        java.util.Set<Freq> placeholders = new java.util.HashSet<>();
        for (int g : st.ghosts) {
            if (st.find(g) != null) continue;
            Freq p = new Freq(g);
            p.score = -100;
            placeholders.add(p);
            all.add(p);
        }
        Collections.sort(all, (x, y) -> Integer.compare(x.raw, y.raw));
        java.util.List<Freq> keep = new ArrayList<>();
        java.util.Set<Integer> ghosts = new java.util.TreeSet<>();
        int i = 0;
        while (i < all.size()) {
            int j = i;
            Freq lastReal = placeholders.contains(all.get(i)) ? null : all.get(i);
            while (j + 1 < all.size()) {
                Freq next = all.get(j + 1);
                if (!RadioCore.isFmRaw(next.raw) || next.raw - all.get(j).raw > NEAR) break;
                if (next.mapOnly() || all.get(j).mapOnly()) break;   // the map's transmitters stay apart
                boolean real = !placeholders.contains(next);
                if (real && lastReal != null && !heardTogether(lastReal, next)) break;
                if (real) lastReal = next;
                j++;
            }
            java.util.List<Freq> cl = all.subList(i, j + 1);
            i = j + 1;
            boolean anyReal = false;
            for (Freq f : cl) if (!placeholders.contains(f)) anyReal = true;
            if (!anyReal) { for (Freq f : cl) ghosts.add(f.raw); continue; }
            Freq best = cl.get(0);
            if (cl.size() >= 3) best = cl.get(cl.size() / 2);
            else for (Freq f : cl) if (f.score > best.score) best = f;
            for (Freq f : cl) if (f != best) {
                ghosts.add(f.raw);
                best.score = Math.max(best.score, f.score);
                best.lastOk = Math.max(best.lastOk, f.lastOk);
                best.stereoAt = Math.max(best.stereoAt, f.stereoAt);
                if (best.piMs == 0) best.piMs = f.piMs;
                for (Map.Entry<String, Integer> e : f.cells.entrySet())
                    if (!best.cells.containsKey(e.getKey()) || best.cells.get(e.getKey()) < e.getValue())
                        best.cells.put(e.getKey(), e.getValue());
            }
            if (best.score < -10) best.score = 0; // a placeholder that became the real centre
            keep.add(best);
        }
        st.freqs.clear();
        st.freqs.addAll(keep);
        st.ghosts.clear();
        st.ghosts.addAll(ghosts);
    }

    /**
     * The echo of a strong station is heard right beside it, in the same place. Two real
     * transmitters 0.1 MHz apart are in different areas (side by side they would jam each
     * other). So neighbours are one transmitter only when heard in the same place; with no
     * location yet, they are assumed to be.
     */
    static boolean heardTogether(Freq a, Freq b) {
        if (a.cells.isEmpty() || b.cells.isEmpty()) return true;
        for (String c : a.cells.keySet()) if (b.cells.containsKey(c)) return true;
        return false;
    }

    public Station observe(int raw, String ps, int pi, boolean am) {
        raw = snap(raw);
        String name = normalize(ps);
        Station st = null;
        if (pi != 0) st = byPi(pi);
        if (st == null && !name.isEmpty()) st = byName(name);

        // No PI and an unknown name on a frequency that already has a named
        // station: keep the station, remember the name as an alias.
        if (st == null && pi == 0 && !name.isEmpty()) {
            Station owner = byFreq(raw);
            if (owner != null && owner.hasRds()) {
                if (!owner.knowsName(name) && owner.aliases.size() < 20) owner.aliases.add(name);
                owner.find(raw).good();
                save();
                return owner;
            }
        }

        if (st == null) {
            // Frequency already known without RDS? upgrade it.
            Station bare = stations.get("F:" + raw);
            if (bare != null && (pi != 0 || !name.isEmpty())) {
                stations.remove(bare.id);
                st = bare;
            }
        }
        if (st == null) {
            st = new Station();
            st.am = am;
        }
        String newId = pi != 0 ? String.format(Locale.US, "PI:%04X", pi)
                : !name.isEmpty() ? "PS:" + name : "F:" + raw;
        if (st.id == null || (st.id.startsWith("F:") && !newId.startsWith("F:"))
                || (st.id.startsWith("PS:") && newId.startsWith("PI:"))) {
            if (st.id != null) {
                stations.remove(st.id);
                renameRefs(st.id, newId);
            }
            st.id = newId;
        }
        if (pi != 0) st.pi = pi;
        if (!name.isEmpty()) {
            if (st.name.isEmpty()) st.name = name;
            else if (!st.knowsName(name) && st.aliases.size() < 20) st.aliases.add(name);
        }

        // Another station on this frequency? An unnamed entry was this one all along (its
        // buttons follow). A named station keeps its frequency: the same frequency belongs to
        // different stations in different areas, so it is only marked "someone else here".
        String area = LocationTracker.get().area();
        for (Station o : new ArrayList<>(stations.values())) {
            if (o == st) continue;
            Freq f = o.find(raw);
            if (f == null || (pi == 0 && name.isEmpty())) continue;
            // the user said "yes, this is X here": a code that passes by (another transmitter
            // breaking in for a moment) does not take the frequency away; it is only noted
            String yesKey = snap(raw) + "@" + zone();
            if (o.yesHere.contains(yesKey)) {
                o.disputed.merge(yesKey, 1, Integer::sum);
                RadioCore.get().log("air code on " + raw + " is not " + o.label() + ", but the user said yes here: kept (" + o.disputed.get(yesKey) + ")");
                continue;
            }
            if (!o.hasRds() && (!o.builtIn.isEmpty() || !o.customName.isEmpty())) {
                // a station from the built-in map: its frequency is not taken away by a code
                // heard on it (another transmitter breaking in); only noted for this area
                if (area != null) f.otherHere.add(area);
                RadioCore.get().log("air code on " + raw + " is not " + o.label() + " (map station): frequency kept");
                continue;
            }
            if (!o.hasRds()) {
                o.freqs.remove(f);
                if (o.freqs.isEmpty()) {
                    if (st.customName.isEmpty()) st.customName = o.customName;
                    if (st.builtIn.isEmpty()) st.builtIn = o.builtIn;
                    stations.remove(o.id);
                    renameRefs(o.id, st.id);
                }
            } else {
                if (area != null) f.otherHere.add(area);
                f.bad();
            }
        }
        // Added as heard; mergeNeighbours then joins it to its neighbour if they were heard
        // in the same place (an echo), or keeps it as a real transmitter of its own.
        Freq f = st.find(raw);
        if (f == null) {
            f = new Freq(raw);
            st.freqs.add(f);
            st.ghosts.remove(raw);
        }
        if (pi != 0 || !name.isEmpty()) {
            f.good();
            if (area != null) f.otherHere.remove(area); // heard here itself
        }
        mergeNeighbours(st);
        stations.put(st.id, st);
        save();
        return st;
    }

    public void markBad(Station st, int raw) {
        Freq f = st.find(raw);
        if (f != null) { f.bad(); save(); }
    }

    public void markGood(Station st, int raw) {
        Freq f = st.find(raw);
        if (f != null) { f.good(); save(); }
    }

    public Station byPi(int pi) {
        for (Station s : stations.values()) if (s.pi == pi) return s;
        return null;
    }

    public Station byName(String name) {
        for (Station s : stations.values()) if (s.name.equals(name)) return s;
        for (Station s : stations.values()) if (s.aliases.contains(name)) return s;
        return null;
    }

    /** The station on this frequency, or on a frequency right next to it (same transmitter). */
    public Station byFreq(int raw) {
        Station exact = byFreqHere(raw);
        if (exact != null) return exact;
        String z = zone();
        for (Station s : stations.values()) {
            Freq f = s.findNear(raw);
            if (f != null && !s.noHere.contains(f.raw + "@" + z)) return s;
        }
        return null;
    }

    // ---------------- manual editing ----------------

    /**
     * The user says: this frequency (no RDS here) is station {@code st}. Its unnamed entry,
     * if any, joins {@code st} with its buttons; otherwise the frequency is added to it.
     */
    public void attachFreq(Station st, int raw) {
        raw = snap(raw);
        Station bare = null;
        for (Station s : stations.values()) if (s != st && s.find(raw) != null && (s.id.startsWith("F:") || !s.hasRds())) bare = s;
        if (bare != null && bare.freqs.size() == 1) { merge(st, bare); return; }
        if (bare != null) bare.freqs.remove(bare.find(raw));
        if (st.find(raw) == null) st.freqs.add(new Freq(raw));
        st.ghosts.remove(raw);
        st.dropped.remove(raw);
        save();
    }

    /** The user takes a frequency off a station (the map will not bring it back). */
    public void dropFreq(Station st, int raw) {
        raw = snap(raw);
        Freq f = st.find(raw);
        if (f != null) st.freqs.remove(f);
        st.dropped.add(raw);
        save();
    }

    /** 0–5 bars for one frequency: how well it does here, stereo, and how fast its RDS arrives. */
    public static int bars(Freq f) {
        int b = Math.max(0, Math.min(3, (f.localScore() + 2) / 3));
        if (f.stereoAt > 0 && System.currentTimeMillis() - f.stereoAt < 30L * 86400000L) b++;
        if (f.piMs > 0 && f.piMs < 1800) b++;
        return Math.min(5, b);
    }

    /** Moves everything of {@code other} into {@code keep} and removes {@code other}. */
    public void merge(Station keep, Station other) {
        if (keep == other) return;
        for (Freq f : other.freqs) if (keep.find(f.raw) == null) keep.freqs.add(f);
        keep.ghosts.addAll(other.ghosts);
        if (!other.name.isEmpty() && !keep.knowsName(other.name)) keep.aliases.add(other.name);
        for (String a : other.aliases) if (!keep.knowsName(a)) keep.aliases.add(a);
        if (keep.pi == 0) keep.pi = other.pi;
        if (keep.customName.isEmpty()) keep.customName = other.customName;
        stations.remove(other.id);
        renameRefs(other.id, keep.id);
        save();
    }

    /** Takes one frequency out of a station into a station of its own. */
    public Station split(Station st, int raw) {
        Freq f = st.find(raw);
        if (f == null || st.freqs.size() < 2) return st;
        st.freqs.remove(f);
        Station n = new Station();
        n.id = "F:" + raw;
        n.am = st.am;
        n.freqs.add(f);
        stations.put(n.id, n);
        save();
        return n;
    }

    /** Buttons pointing at a station that is now another one follow it; one button per station per list. */
    private void renameRefs(String from, String to) {
        for (PresetList l : lists) {
            boolean has = l.slots.contains(to);
            for (int i = 0; i < l.size(); i++) {
                if (!from.equals(l.get(i))) continue;
                if (has) { l.slots.remove(i); i--; }
                else { l.slots.set(i, to); has = true; }
            }
            l.trim();
        }
        if (from.equals(currentStationId)) currentStationId = to;
    }

    public void deleteStation(String id) {
        Station gone = stations.remove(id);
        if (gone != null && !gone.builtIn.isEmpty()) removedBuiltIn.add(gone.builtIn);
        for (PresetList l : lists)
            { for (int i = 0; i < l.size(); i++) if (id.equals(l.get(i))) l.slots.set(i, null); l.trim(); }
        save();
    }

    /**
     * Adds the built-in stations from the map (Seed): a station already known by its code or
     * name gets the map's name (if it has none of its own) and the missing frequencies; an
     * unnamed entry on one of its frequencies joins it. Deleted ones are skipped.
     */
    public void addBuiltIn() {
        for (Seed.Entry en : Seed.catalogue()) {
            if (removedBuiltIn.contains(en.key())) continue;
            Station st = en.pi != 0 ? byPi(en.pi) : null;
            if (st == null) for (Station s : stations.values())
                if (en.key().equals(s.builtIn) || en.name.equals(s.customName)) { st = s; break; }
            if (st == null) {
                st = new Station();
                st.id = en.pi != 0 ? String.format(Locale.US, "PI:%04X", en.pi) : "B:" + en.name;
                st.pi = en.pi;
                stations.put(st.id, st);
            }
            st.builtIn = en.key();
            if (st.customName.isEmpty()) st.customName = en.name;
            for (int raw : en.freqs) {
                if (st.find(raw) != null || st.ghosts.contains(raw) || st.dropped.contains(raw)) continue;
                Station bare = stations.get("F:" + raw);
                if (bare != null && bare != st && !bare.hasRds() && bare.customName.isEmpty()) {
                    merge(st, bare);
                    if (st.find(raw) != null) continue;
                }
                Freq f = new Freq(raw);
                f.fromMap = true;
                st.freqs.add(f);
            }
        }
        builtInVersion = BUILT_IN_VERSION;
        save();
    }

    // ---------------- the user's yes / no, by area ----------------

    /**
     * The area an answer holds for: the built-in map's region (about a city: ירושלים, מרכז,
     * חיפה…), or else a square of about 30 km; "?" while the place is unknown.
     */
    public static String zone() {
        if (manualZone != null && !manualZone.isEmpty()) return manualZone;
        LocationTracker lt = LocationTracker.get();
        if (!lt.valid()) return lastZone != null && !lastZone.isEmpty() ? lastZone : "?";
        Seed.Region r = Seed.regionAt(lt.lat, lt.lon);
        String z = r != null ? r.name : "g" + (int) Math.floor(lt.lat / 0.3) + ":" + (int) Math.floor(lt.lon / 0.3);
        lastZone = z;
        return z;
    }

    /** Already answered (or confirmed by the station's own code) for this frequency in this area. */
    public boolean answered(Station st, int raw) {
        String k = snap(raw) + "@" + zone();
        return st.yesHere.contains(k) || st.noHere.contains(k);
    }

    /** Yes: this frequency is this station here. No: here it is not (it is taken out). */
    public void answer(Station st, int raw, boolean yes) {
        raw = snap(raw);
        String k = raw + "@" + zone();
        if (yes) {
            st.noHere.remove(k);
            st.yesHere.add(k);
            Freq f = st.find(raw);
            if (f != null) f.good();
        } else {
            st.yesHere.remove(k);
            st.noHere.add(k);
        }
        save();
    }

    /** Brings back every built-in station the user deleted. */
    public void restoreBuiltIn() {
        removedBuiltIn.clear();
        addBuiltIn();
    }

    /** The built-in station on this frequency, preferring the one the map names here. */
    public Station builtInAt(int raw) {
        raw = snap(raw);
        String guess = Seed.guess(raw);
        Station any = null;
        for (Station s : stations.values()) {
            if (s.builtIn.isEmpty() || s.find(raw) == null) continue;
            if (guess != null && guess.equals(s.customName)) return s;
            if (any == null) any = s;
        }
        return any;
    }

    public List<Station> sortedStations() {
        List<Station> l = new ArrayList<>(stations.values());
        Collections.sort(l, (a, b) -> {
            if (a.hasRds() != b.hasRds()) return a.hasRds() ? -1 : 1;
            return a.label().compareTo(b.label());
        });
        return l;
    }

    // ---------------- persistence ----------------

    // Saving: changes are collected and written at most once every 2 seconds; the text is
    // built here (where the data lives) and written to disk in the background.
    private boolean savePending = false;
    private final Runnable saveRun = () -> { savePending = false; saveNow(); };

    public void save() {
        if (savePending) return;
        savePending = true;
        main.postDelayed(saveRun, 2000);
    }

    /** Writes right away (leaving the app, after a restore). Keeps the previous copy as data_prev. */
    public void saveNow() {
        if (prefs == null) return;
        main.removeCallbacks(saveRun);
        savePending = false;
        if (saveBlocked && stations.isEmpty()) return;
        try {
            String json = toJson();
            String old = prefs.getString("data", null);
            SharedPreferences.Editor e = prefs.edit();
            if (old != null && !old.equals(json)) e.putString("data_prev", old);
            e.putString("data", json).apply();
            saveBlocked = false;
        } catch (Exception ignored) { }
    }

    public String toJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("format", "twradio-1");
        JSONArray sa = new JSONArray();
        for (Station s : stations.values()) {
            JSONObject o = new JSONObject();
            o.put("id", s.id);
            o.put("name", s.name);
            o.put("custom", s.customName);
            o.put("pi", s.pi);
            o.put("am", s.am);
            o.put("color", s.color);
            if (!s.builtIn.isEmpty()) o.put("bi", s.builtIn);
            JSONArray al = new JSONArray();
            for (String a : s.aliases) al.put(a);
            o.put("aliases", al);
            JSONArray fa = new JSONArray();
            for (Freq f : s.freqs) {
                JSONObject fo = new JSONObject();
                fo.put("r", f.raw);
                fo.put("s", f.score);
                fo.put("t", f.lastOk);
                if (f.stereoAt > 0) fo.put("st", f.stereoAt);
                if (!f.otherHere.isEmpty()) fo.put("oh", new JSONArray(f.otherHere));
                if (f.piMs > 0) fo.put("pm", f.piMs);
                if (f.fromMap) fo.put("m", 1);
                if (!f.cells.isEmpty()) {
                    JSONObject co = new JSONObject();
                    for (Map.Entry<String, Integer> e : f.cells.entrySet()) co.put(e.getKey(), (int) e.getValue());
                    fo.put("c", co);
                }
                fa.put(fo);
            }
            o.put("f", fa);
            if (!s.ghosts.isEmpty()) o.put("g", new JSONArray(s.ghosts));
            if (!s.yesHere.isEmpty()) o.put("yes", new JSONArray(s.yesHere));
            if (!s.dropped.isEmpty()) o.put("dr", new JSONArray(s.dropped));
            if (!s.noHere.isEmpty()) o.put("no", new JSONArray(s.noHere));
            sa.put(o);
        }
        root.put("stations", sa);
        JSONArray la = new JSONArray();
        for (PresetList l : lists) {
            JSONObject o = new JSONObject();
            o.put("name", l.name);
            JSONArray slots = new JSONArray();
            for (String id : l.slots) slots.put(id == null ? "" : id);
            o.put("slots", slots);
            if (!l.area.isEmpty()) o.put("area", l.area);
            la.put(o);
        }
        root.put("lists", la);
        root.put("active", activeList);
        root.put("follow", autoFollow);
        root.put("afw", afWanted);
        root.put("backKeeps", backKeepsPlaying);
        root.put("stationColors", stationColors);
        root.put("accentColor", accentColor);
        root.put("dialogColor", dialogColor);
        root.put("glowLevel", glowLevel);
        root.put("motion", motion);
        root.put("bigButtons", bigButtons);
        root.put("bigFreq", bigFreq);
        root.put("iconLabels", iconLabels);
        root.put("returnToApp", returnToApp);
        root.put("diagOffered", diagOffered);
        root.put("userName", userName);
        root.put("installId", installId);
        root.put("israelOnly", israelOnly);
        root.put("wizardDone", wizardDone);
        root.put("tipsPending", tipsPending);
        root.put("overlayAsked", overlayAsked);
        root.put("manualZone", manualZone);
        root.put("lastZone", lastZone);
        root.put("rmBuiltIn", new JSONArray(removedBuiltIn));
        root.put("builtInV", builtInVersion);
        root.put("inFront", inFront);
        root.put("duckNav", duckNav);
        root.put("duckPercent", duckPercent);
        root.put("scannedAreas", new JSONArray(scannedAreas));
        root.put("offeredAreas", new JSONArray(offeredAreas));
        root.put("wheel", wheelControl);
        root.put("resume", autoResume);
        root.put("theme", theme);
        root.put("baseOneRow", baseOneRow);
        root.put("dayNight", dayNight);
        root.put("anim", animations);
        root.put("media", mediaSession);
        JSONObject km = new JSONObject();
        for (Map.Entry<Integer, String> e : keyMap.entrySet()) km.put(String.valueOf(e.getKey()), e.getValue());
        root.put("keys", km);
        root.put("direct", directTuneWorks);
        root.put("step", stepRaw);
        root.put("current", currentStationId == null ? "" : currentStationId);
        return root.toString();
    }

    /** Replaces all data with a backup. Throws (and changes nothing) if it doesn't parse. */
    public void restore(String json) throws Exception {
        Store tmp = new Store(json);
        stations.clear();
        stations.putAll(tmp.stations);
        lists.clear();
        lists.addAll(tmp.lists);
        activeList = tmp.activeList;
        autoFollow = tmp.autoFollow;
        wheelControl = tmp.wheelControl;
        autoResume = tmp.autoResume;
        theme = tmp.theme;
        dayNight = tmp.dayNight;
        animations = tmp.animations;
        mediaSession = tmp.mediaSession;
        keyMap.clear();
        keyMap.putAll(tmp.keyMap);
        directTuneWorks = tmp.directTuneWorks;
        stepRaw = tmp.stepRaw;
        currentStationId = tmp.currentStationId;
        afWanted = tmp.afWanted;
        backKeepsPlaying = tmp.backKeepsPlaying;
        stationColors = tmp.stationColors;
        accentColor = tmp.accentColor;
        dialogColor = tmp.dialogColor;
        glowLevel = tmp.glowLevel;
        motion = tmp.motion;
        bigButtons = tmp.bigButtons;
        bigFreq = tmp.bigFreq;
        iconLabels = tmp.iconLabels;
        returnToApp = tmp.returnToApp;
        userName = tmp.userName;
        israelOnly = tmp.israelOnly;
        removedBuiltIn.clear();
        removedBuiltIn.addAll(tmp.removedBuiltIn);
        builtInVersion = tmp.builtInVersion;
        duckNav = tmp.duckNav;
        duckPercent = tmp.duckPercent;
        scannedAreas.clear();
        scannedAreas.addAll(tmp.scannedAreas);
        offeredAreas.clear();
        offeredAreas.addAll(tmp.offeredAreas);
        fixUp();
        if (builtInVersion < BUILT_IN_VERSION) addBuiltIn();
        saveBlocked = false;
        saveNow();
    }

    /** An empty store that lives only in memory (unit tests). */
    static Store forTest() throws Exception { return new Store("{\"stations\":[]}"); }

    /** Several stations can have a frequency (different areas): the one that is not "someone else here" first. */
    public Station byFreqHere(int raw) {
        Station other = null, bare = null, mapped = null, guessed = null;
        String guess = null;
        boolean guessDone = false;
        for (Station s : stations.values()) {
            Freq f = s.find(raw);
            if (f == null) continue;
            if (!s.hasRds() && s.customName.isEmpty()) { bare = s; continue; } // a named station wins
            if (s.noHere.contains(f.raw + "@" + zone())) continue;              // the user said: not here
            if (f.mapOnly() && !Seed.likelyHere(f.raw) && !s.yesHere.contains(f.raw + "@" + zone())) continue; // another region's
            if (f.takenHere()) { other = s; continue; }
            if (!f.mapOnly()) return s;                    // heard here: it is this one
            // only the built-in map says so: the map's station for this region wins
            if (!guessDone) { guess = Seed.guess(raw); guessDone = true; }
            if (guess != null && guess.equals(s.customName)) guessed = s;
            else if (mapped == null) mapped = s;
        }
        if (guessed != null) return guessed;
        if (mapped != null) return mapped;
        return other != null ? other : bare;
    }

    /** Parse-only instance used by {@link #restore}. */
    private Store(String json) throws Exception {
        prefs = null;
        app = null;
        fromJson(json);
        if (!new JSONObject(json).has("stations")) throw new Exception("not a TwRadio backup");
    }

    private void fromJson(String s) throws Exception {
        JSONObject root = new JSONObject(s);
        JSONArray sa = root.optJSONArray("stations");
        if (sa != null) for (int i = 0; i < sa.length(); i++) {
            JSONObject o = sa.getJSONObject(i);
            Station st = new Station();
            st.id = o.getString("id");
            st.name = o.optString("name", "");
            st.customName = o.optString("custom", "");
            st.pi = o.optInt("pi", 0);
            st.am = o.optBoolean("am", false);
            st.color = o.optInt("color", 0);
            st.builtIn = o.optString("bi", "");
            JSONArray al = o.optJSONArray("aliases");
            if (al != null) for (int j = 0; j < al.length(); j++) st.aliases.add(al.optString(j, ""));
            JSONArray fa = o.optJSONArray("f");
            if (fa != null) for (int j = 0; j < fa.length(); j++) {
                JSONObject fo = fa.getJSONObject(j);
                Freq f = new Freq(fo.getInt("r"));
                f.score = fo.optInt("s", 0);
                f.lastOk = fo.optLong("t", 0);
                f.stereoAt = fo.optLong("st", 0);
                JSONArray oh = fo.optJSONArray("oh");
                if (oh != null) for (int k = 0; k < oh.length(); k++) f.otherHere.add(oh.optString(k));
                f.piMs = fo.optInt("pm", 0);
                f.fromMap = fo.optInt("m", 0) == 1;
                JSONObject co = fo.optJSONObject("c");
                if (co != null) {
                    java.util.Iterator<String> it = co.keys();
                    while (it.hasNext()) { String k = it.next(); f.cells.put(k, co.optInt(k, 0)); }
                }
                st.freqs.add(f);
            }
            JSONArray ga = o.optJSONArray("g");
            if (ga != null) for (int j = 0; j < ga.length(); j++) st.ghosts.add(ga.optInt(j));
            JSONArray dra = o.optJSONArray("dr");
            if (dra != null) for (int j = 0; j < dra.length(); j++) st.dropped.add(dra.optInt(j));
            JSONArray ya = o.optJSONArray("yes"), na = o.optJSONArray("no");
            if (ya != null) for (int j = 0; j < ya.length(); j++) st.yesHere.add(ya.optString(j));
            if (na != null) for (int j = 0; j < na.length(); j++) st.noHere.add(na.optString(j));
            stations.put(st.id, st);
        }
        JSONArray la = root.optJSONArray("lists");
        if (la != null) for (int i = 0; i < la.length(); i++) {
            JSONObject o = la.getJSONObject(i);
            PresetList l = new PresetList(o.optString("name", "רשימה"));
            JSONArray slots = o.optJSONArray("slots");
            if (slots != null) for (int j = 0; j < slots.length(); j++) {
                String id = slots.optString(j, "");
                l.slots.add(id.isEmpty() ? null : id);
            }
            l.trim();
            l.area = o.optString("area", "");
            lists.add(l);
        }
        activeList = root.optInt("active", 0);
        autoFollow = root.optBoolean("follow", false);
        afWanted = root.optBoolean("afw", false);
        backKeepsPlaying = root.optBoolean("backKeeps", false);
        stationColors = root.optBoolean("stationColors", true);
        accentColor = root.optInt("accentColor", 0xFF38E1FF);
        dialogColor = root.optInt("dialogColor", 0);
        glowLevel = root.optInt("glowLevel", 1);
        motion = root.optInt("motion", 0);
        bigButtons = root.optBoolean("bigButtons", false);
        bigFreq = root.optBoolean("bigFreq", false);
        iconLabels = root.optBoolean("iconLabels", true);
        returnToApp = root.optBoolean("returnToApp", true);
        diagOffered = root.optBoolean("diagOffered", false);
        userName = root.optString("userName", "");
        installId = root.optString("installId", "");
        israelOnly = root.optBoolean("israelOnly", false);
        wizardDone = root.optBoolean("wizardDone", false);
        tipsPending = root.optBoolean("tipsPending", false);
        overlayAsked = root.optBoolean("overlayAsked", false);
        manualZone = root.optString("manualZone", "");
        lastZone = root.optString("lastZone", "");
        JSONArray rb = root.optJSONArray("rmBuiltIn");
        if (rb != null) for (int i = 0; i < rb.length(); i++) removedBuiltIn.add(rb.optString(i));
        builtInVersion = root.optInt("builtInV", 0);
        inFront = root.optBoolean("inFront", false);
        duckNav = root.optBoolean("duckNav", false);
        duckPercent = root.optInt("duckPercent", 30);
        JSONArray scA = root.optJSONArray("scannedAreas");
        if (scA != null) for (int i = 0; i < scA.length(); i++) scannedAreas.add(scA.optString(i));
        JSONArray ofA = root.optJSONArray("offeredAreas");
        if (ofA != null) for (int i = 0; i < ofA.length(); i++) offeredAreas.add(ofA.optString(i));
        wheelControl = root.optBoolean("wheel", true);
        autoResume = root.optBoolean("resume", true);
        theme = root.optString("theme", "base");
        baseOneRow = root.optBoolean("baseOneRow", false);
        // חדיש joined בסיס (18.12): its users keep their one row of keys
        if (Theme.MODERN.equals(theme)) { theme = Theme.BASE; baseOneRow = true; }
        dayNight = root.optInt("dayNight", 0);
        animations = root.optBoolean("anim", true);
        mediaSession = root.optBoolean("media", false);
        keyMap.clear();
        JSONObject km = root.optJSONObject("keys");
        if (km != null) {
            java.util.Iterator<String> it = km.keys();
            while (it.hasNext()) {
                String k = it.next();
                try { keyMap.put(Integer.parseInt(k), km.optString(k, "")); } catch (NumberFormatException ignored) { }
            }
        }
        directTuneWorks = root.optInt("direct", -1);
        stepRaw = root.optInt("step", 0);
        String cur = root.optString("current", "");
        currentStationId = cur.isEmpty() ? null : cur;
    }
}
