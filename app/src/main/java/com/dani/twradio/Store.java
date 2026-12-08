package com.dani.twradio;

import android.content.Context;
import android.content.SharedPreferences;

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
 */
public final class Store {

    public static final int SLOTS = 12;

    // ---------------- model ----------------

    public static final class Freq {
        public int raw;
        public int score;      // grows when RDS confirms the station on this frequency
        public long lastOk;
        Freq(int raw) { this.raw = raw; }
    }

    public static final class Station {
        public String id;
        public String name = "";
        public String customName = "";
        public int pi;
        public boolean am;
        public final List<Freq> freqs = new ArrayList<>();

        public String label() {
            if (!customName.isEmpty()) return customName;
            if (!name.isEmpty()) return name;
            return freqs.isEmpty() ? "?" : RadioCore.formatFreq(freqs.get(0).raw);
        }

        public Freq find(int raw) {
            for (Freq f : freqs) if (f.raw == raw) return f;
            return null;
        }

        /** Frequencies ordered best-first. */
        public List<Freq> ranked() {
            List<Freq> l = new ArrayList<>(freqs);
            Collections.sort(l, (a, b) -> a.score != b.score
                    ? Integer.compare(b.score, a.score)
                    : Long.compare(b.lastOk, a.lastOk));
            return l;
        }

        public int bestFreq() {
            List<Freq> r = ranked();
            return r.isEmpty() ? 0 : r.get(0).raw;
        }

        public boolean hasRds() { return pi != 0 || !name.isEmpty(); }
    }

    public static final class PresetList {
        public String name;
        public final String[] slots = new String[SLOTS];
        PresetList(String name) { this.name = name; }
    }

    // ---------------- data ----------------

    public final Map<String, Station> stations = new LinkedHashMap<>();
    public final List<PresetList> lists = new ArrayList<>();
    public int activeList = 0;
    public boolean autoFollow = false;
    public boolean wheelControl = true;
    public int directTuneWorks = -1; // -1 unknown, 0 no, 1 yes
    public String currentStationId = null;

    private final SharedPreferences prefs;
    private static Store instance;

    public static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        prefs = c.getSharedPreferences("radio", Context.MODE_PRIVATE);
        load();
        if (lists.isEmpty()) lists.add(new PresetList("רשימה 1"));
        if (activeList >= lists.size()) activeList = 0;
    }

    public PresetList active() { return lists.get(activeList); }

    // ---------------- merging ----------------

    public static String normalize(String ps) {
        if (ps == null) return "";
        return ps.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    /**
     * Records that {@code raw} carries a station with the given RDS name / PI.
     * Stations are merged by PI first, then by name. Returns the station.
     */
    public Station observe(int raw, String ps, int pi, boolean am) {
        String name = normalize(ps);
        Station st = null;
        if (pi != 0) st = byPi(pi);
        if (st == null && !name.isEmpty()) st = byName(name);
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
        if (!name.isEmpty() && (st.name.isEmpty() || pi != 0)) st.name = name;

        // A frequency belongs to one station only.
        for (Station o : new ArrayList<>(stations.values())) {
            if (o == st) continue;
            Freq f = o.find(raw);
            if (f != null && (pi != 0 || !name.isEmpty())) {
                o.freqs.remove(f);
                if (o.freqs.isEmpty() && o.id.startsWith("F:")) stations.remove(o.id);
            }
        }
        Freq f = st.find(raw);
        if (f == null) { f = new Freq(raw); st.freqs.add(f); }
        if (pi != 0 || !name.isEmpty()) { f.score = Math.min(20, f.score + 1); f.lastOk = System.currentTimeMillis(); }
        stations.put(st.id, st);
        save();
        return st;
    }

    public void markBad(Station st, int raw) {
        Freq f = st.find(raw);
        if (f != null) { f.score = Math.max(-10, f.score - 2); save(); }
    }

    public void markGood(Station st, int raw) {
        Freq f = st.find(raw);
        if (f != null) { f.score = Math.min(20, f.score + 1); f.lastOk = System.currentTimeMillis(); save(); }
    }

    public Station byPi(int pi) {
        for (Station s : stations.values()) if (s.pi == pi) return s;
        return null;
    }

    public Station byName(String name) {
        for (Station s : stations.values()) if (s.name.equals(name)) return s;
        return null;
    }

    public Station byFreq(int raw) {
        for (Station s : stations.values()) if (s.find(raw) != null) return s;
        return null;
    }

    private void renameRefs(String from, String to) {
        for (PresetList l : lists)
            for (int i = 0; i < SLOTS; i++) if (from.equals(l.slots[i])) l.slots[i] = to;
        if (from.equals(currentStationId)) currentStationId = to;
    }

    public void deleteStation(String id) {
        stations.remove(id);
        for (PresetList l : lists)
            for (int i = 0; i < SLOTS; i++) if (id.equals(l.slots[i])) l.slots[i] = null;
        save();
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

    public void save() {
        try {
            JSONObject root = new JSONObject();
            JSONArray sa = new JSONArray();
            for (Station s : stations.values()) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("custom", s.customName);
                o.put("pi", s.pi);
                o.put("am", s.am);
                JSONArray fa = new JSONArray();
                for (Freq f : s.freqs) {
                    JSONObject fo = new JSONObject();
                    fo.put("r", f.raw);
                    fo.put("s", f.score);
                    fo.put("t", f.lastOk);
                    fa.put(fo);
                }
                o.put("f", fa);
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
                la.put(o);
            }
            root.put("lists", la);
            root.put("active", activeList);
            root.put("follow", autoFollow);
            root.put("wheel", wheelControl);
            root.put("direct", directTuneWorks);
            root.put("current", currentStationId == null ? "" : currentStationId);
            prefs.edit().putString("data", root.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void load() {
        String s = prefs.getString("data", null);
        if (s == null) return;
        try {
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
                JSONArray fa = o.optJSONArray("f");
                if (fa != null) for (int j = 0; j < fa.length(); j++) {
                    JSONObject fo = fa.getJSONObject(j);
                    Freq f = new Freq(fo.getInt("r"));
                    f.score = fo.optInt("s", 0);
                    f.lastOk = fo.optLong("t", 0);
                    st.freqs.add(f);
                }
                stations.put(st.id, st);
            }
            JSONArray la = root.optJSONArray("lists");
            if (la != null) for (int i = 0; i < la.length(); i++) {
                JSONObject o = la.getJSONObject(i);
                PresetList l = new PresetList(o.optString("name", "רשימה"));
                JSONArray slots = o.optJSONArray("slots");
                if (slots != null) for (int j = 0; j < Math.min(SLOTS, slots.length()); j++) {
                    String id = slots.optString(j, "");
                    l.slots[j] = id.isEmpty() ? null : id;
                }
                lists.add(l);
            }
            activeList = root.optInt("active", 0);
            autoFollow = root.optBoolean("follow", false);
            wheelControl = root.optBoolean("wheel", true);
            directTuneWorks = root.optInt("direct", -1);
            String cur = root.optString("current", "");
            currentStationId = cur.isEmpty() ? null : cur;
        } catch (Exception ignored) { }
    }
}
