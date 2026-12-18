package com.dani.twradio;

import java.util.HashMap;
import java.util.Map;

/**
 * Built-in list of Israeli FM frequencies (2026-12, from the stations' published
 * reception tables as quoted on Hebrew Wikipedia / Hamichlol, plus Galgalatz on
 * English Wikipedia). Used only as a first guess for the name shown on a frequency
 * we have never heard; it is never stored. The station's own RDS (PI / name)
 * confirms or replaces it within about a second.
 */
public final class Seed {
    private Seed() { }

    private static final Map<Integer, String> NAMES = new HashMap<>();

    private static void add(String name, double... mhz) {
        for (double m : mhz) {
            int raw = (int) Math.round(m * 100);
            if (!NAMES.containsKey(raw)) NAMES.put(raw, name);
        }
    }

    static {
        add("כאן ב", 95.0, 95.2, 95.5, 94.5);
        add("כאן גימל", 97.8, 105.5, 89.7, 97.5);
        add("כאן 88", 87.6, 88.0, 88.5, 88.2);
        add("כאן תרבות", 104.9, 104.7, 105.1, 105.3);
        add("כאן קול המוזיקה", 98.5, 97.2, 103.7, 91.3);
        add("כאן מורשת", 90.5, 90.8, 92.5, 100.7);
        add("כאן רק\"ע", 101.3, 101.8, 100.3, 100.5);
        add("גלי צה\"ל", 96.6, 102.3, 104.0);
        add("גלגלצ", 91.8, 107.0, 107.1, 99.8, 104.1);
        add("רדיו קול חי", 93.0, 92.8);
        add("רדיוס", 100.0);
        add("103FM", 103.0, 103.1);
        add("רדיו תל אביב", 102.0);
        add("רדיו לב המדינה", 91.0);
        add("רדיו 90", 90.0);
        add("רדיו ירושלים", 101.0);
        add("רדיו דרום", 95.8, 97.0);
        add("רדיו קול רגע", 96.0, 91.5);
        add("רדיו אילת", 102.0);
        add("רדיו צפון", 104.5);
    }

    // Station codes (RDS PI) seen on this unit's frequencies (logs 2026-12-13/15, and the
    // radio's own preset table). A frequency heard without RDS is joined to the station
    // with this code, if it is already known.
    private static final Map<Integer, Integer> PI = new HashMap<>();

    private static void pi(int code, double... mhz) {
        for (double m : mhz) PI.put((int) Math.round(m * 100), code);
    }

    static {
        pi(0x4416, 92.1, 105.7);              // קול ברמה
        pi(0x4414, 92.8, 93.0);               // קול חי
        pi(0x441C, 94.8, 106.5, 89.3);        // גלי ישראל
        pi(0x441A, 101.0);                    // רדיו ירושלים
        pi(0x430B, 99.0);                     // eco99fm
        pi(0x42E8, 102.3, 104.0, 96.6);       // גלי צה"ל
        pi(0x42E9, 91.8);                     // גלגלצ
        pi(0x42E1, 104.9, 105.3);             // כאן תרבות
        pi(0x42E2, 95.2, 95.5);               // כאן ב
        pi(0x42E3, 89.7, 97.5);               // כאן גימל
        pi(0x42E5, 88.2);                     // כאן 88
        pi(0x42E4, 88.8);                     // כאן מכאן
        pi(0x42EA, 90.8);                     // כאן מורשת
        pi(0x42E6, 91.3);                     // כאן קול המוזיקה
    }

    /** Station names of the map → their station code, so "כנראה כאן מורשת" finds the station
     *  learned as "MORESH@J" (code 42EA) even on a frequency the code table does not list. */
    private static final Map<String, Integer> NAME_PI = new HashMap<>();

    static {
        NAME_PI.put("קול ברמה", 0x4416);
        NAME_PI.put("קול חי", 0x4414);
        NAME_PI.put("רדיו קול חי", 0x4414);
        NAME_PI.put("גלי ישראל", 0x441C);
        NAME_PI.put("רדיו ירושלים", 0x441A);
        NAME_PI.put("eco99fm", 0x430B);
        NAME_PI.put("גלי צה\"ל", 0x42E8);
        NAME_PI.put("גלגלצ", 0x42E9);
        NAME_PI.put("כאן תרבות", 0x42E1);
        NAME_PI.put("כאן ב", 0x42E2);
        NAME_PI.put("כאן גימל", 0x42E3);
        NAME_PI.put("כאן 88", 0x42E5);
        NAME_PI.put("כאן מכאן", 0x42E4);
        NAME_PI.put("כאן מורשת", 0x42EA);
        NAME_PI.put("כאן קול המוזיקה", 0x42E6);
        NAME_PI.put("קול חי מיוזיק", 0x4415);   // heard on 102.5 in Jerusalem (Daniel, 2026-12-17)
        NAME_PI.put("קול פליי", 0x4417);         // "Kol-Play", heard on 107.6
    }

    /** The station code of a name on the map, or 0. */
    public static int piOfName(String name) {
        Integer p = name == null ? null : NAME_PI.get(name);
        return p == null ? 0 : p;
    }

    /** The station code usually on this frequency, or 0. */
    public static int pi(int raw) {
        Integer p = PI.get(Store.snap(raw));
        return p == null ? 0 : p;
    }

    /** A likely name for this frequency, or null: by the region we are in, else the national list. */
    public static String guess(int raw) {
        LocationTracker lt = LocationTracker.get();
        if (lt.valid()) {
            String g = guessAt(raw, lt.lat, lt.lon);
            if (g != null) return g;
            Region r = regionAt(lt.lat, lt.lon);
            if (r != null && r.taken(raw)) return null;   // in this region it is someone else's; unknown here
        }
        return NAMES.get(Store.snap(raw));
    }

    // ------------------------------------------------------------------
    // National map: which station is on which frequency in each region (public reception
    // tables, 2026-12: English Wikipedia "List of radio stations in Israel", Hebrew Wikipedia /
    // Hamichlol station pages, plus frequencies this unit has heard with a confirming code).
    // A region is a centre and a radius; the smallest region that holds us wins. The result is
    // only a guess ("כנראה"): the station's own code confirms or overrules it.

    static final class Region {
        final String name;
        final double lat, lon, km;
        final Map<Integer, String> freqs = new HashMap<>();
        Region(String name, double lat, double lon, double km) { this.name = name; this.lat = lat; this.lon = lon; this.km = km; }
        Region add(String station, double... mhz) {
            for (double m : mhz) freqs.put((int) Math.round(m * 100), station);
            return this;
        }
        boolean taken(int raw) { return freqs.containsKey(Store.snap(raw)); }
    }

    static final java.util.List<Region> REGIONS = new java.util.ArrayList<>();

    static {
        REGIONS.add(new Region("ירושלים", 31.78, 35.21, 30)
                .add("כאן 88", 87.6, 88.0).add("כאן רק\"ע", 88.2).add("גלי ישראל", 89.3, 94.0, 94.8, 106.5)
                .add("כאן קול המוזיקה", 91.3).add("קול ברמה", 92.1, 105.7).add("קול חי", 92.8, 93.0)
                .add("כאן ב", 95.0, 95.2, 95.5).add("כאן גימל", 97.5, 97.8).add("כאן מורשת", 92.5, 98.4)
                .add("קול חי מיוזיק", 102.5).add("קול פליי", 107.6)
                .add("רדיו ירושלים", 101.0).add("כאן תרבות", 104.9, 105.1, 105.3).add("גלי צה\"ל", 104.0)
                .add("גלגלצ", 91.8).add("eco99fm", 99.0));
        REGIONS.add(new Region("מרכז", 32.08, 34.80, 38)
                .add("כאן 88", 88.0).add("כאן רק\"ע", 88.2, 101.3).add("כאן גימל", 89.7, 97.8).add("רדיו 90", 90.0)
                .add("רדיו לב המדינה", 91.0).add("קול ברמה", 92.1).add("גלגלצ", 91.8).add("קול חי", 92.8, 93.0)
                .add("כאן קול המוזיקה", 94.4).add("כאן ב", 95.0, 95.5).add("כאן מורשת", 97.2, 100.7)
                .add("eco99fm", 99.0).add("103FM", 103.0).add("כאן תרבות", 104.8).add("גלי ישראל", 89.3, 94.0, 106.5)
                .add("רדיוס", 100.0).add("רדיו תל אביב", 102.0).add("גלי צה\"ל", 104.0, 96.6));
        REGIONS.add(new Region("חיפה", 32.80, 35.00, 28)
                .add("כאן 88", 88.0).add("כאן רק\"ע", 88.5, 93.7).add("כאן ב", 89.5, 95.5, 103.7)
                .add("רדיו קול רגע", 96.0).add("כאן קול המוזיקה", 100.2).add("כאן גימל", 105.5)
                .add("רדיו חיפה", 107.5).add("גלי צה\"ל", 102.3));
        REGIONS.add(new Region("צפת", 32.96, 35.50, 14)
                .add("כאן 88", 87.6).add("כאן גימל", 88.1).add("כאן ב", 92.0).add("כאן קול המוזיקה", 98.5)
                .add("גלי צה\"ל", 96.6));
        REGIONS.add(new Region("צפון והגליל העליון", 33.00, 35.55, 35)
                .add("כאן רק\"ע", 94.4).add("כאן קול המוזיקה", 95.7).add("כאן גימל", 97.7).add("כאן ב", 100.5)
                .add("רדיו צפון", 104.5).add("גלי צה\"ל", 104.0));
        REGIONS.add(new Region("באר שבע", 31.25, 34.79, 35)
                .add("כאן 88", 88.5).add("כאן קול המוזיקה", 90.2).add("גלגלצ", 93.5)
                .add("רדיו דרום", 95.8, 97.0, 101.5).add("כאן ב", 103.3).add("גלי צה\"ל", 102.3, 104.0)
                .add("כאן גימל", 106.9).add("כאן רק\"ע", 107.3).add("קול ברמה", 104.3));
        REGIONS.add(new Region("אילת", 29.56, 34.95, 25)
                .add("רדיו אילת", 102.0).add("גלי צה\"ל", 104.0));
    }

    /** The smallest region that holds this point, or null. */
    static Region regionAt(double lat, double lon) {
        Region best = null;
        for (Region r : REGIONS) {
            double d = km(lat, lon, r.lat, r.lon);
            if (d <= r.km && (best == null || r.km < best.km)) best = r;
        }
        return best;
    }

    /** The station on this frequency in the region of this point, or null. */
    static String guessAt(int raw, double lat, double lon) {
        Region r = regionAt(lat, lon);
        return r == null ? null : r.freqs.get(Store.snap(raw));
    }

    static double km(double lat1, double lon1, double lat2, double lon2) {
        double dy = (lat2 - lat1) * 111.2;
        double dx = (lon2 - lon1) * 111.2 * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        return Math.sqrt(dx * dx + dy * dy);
    }

    // ------------------------------------------------------------------
    // Built-in stations: the map above turned into stations the app has from the very first
    // start (name, code when known, every frequency), so a quick scan already lands on named,
    // joined stations. Same code = one station; with no code, same name = one station.

    static final class Entry {
        final String name; final int pi;
        final java.util.TreeSet<Integer> freqs = new java.util.TreeSet<>();
        Entry(String name, int pi) { this.name = name; this.pi = pi; }
        /** Key remembered when the user deletes it, so it does not come back. */
        String key() { return pi != 0 ? String.format(java.util.Locale.US, "PI:%04X", pi) : "N:" + name; }
    }

    /** Built-in stations, in a stable order. */
    static java.util.List<Entry> catalogue() {
        java.util.LinkedHashMap<String, Entry> by = new java.util.LinkedHashMap<>();
        for (Region r : REGIONS)
            for (Map.Entry<Integer, String> e : new java.util.TreeMap<>(r.freqs).entrySet()) put(by, e.getValue(), e.getKey());
        for (Map.Entry<Integer, String> e : new java.util.TreeMap<>(NAMES).entrySet()) put(by, e.getValue(), e.getKey());
        for (Map.Entry<Integer, Integer> e : new java.util.TreeMap<>(PI).entrySet()) {
            for (Entry en : by.values()) if (en.pi == e.getValue()) { en.freqs.add(e.getKey()); break; }
        }
        return new java.util.ArrayList<>(by.values());
    }

    private static void put(java.util.Map<String, Entry> by, String name, int raw) {
        int pi = piOfName(name);
        String k = pi != 0 ? "PI:" + pi : "N:" + name;
        Entry en = by.get(k);
        if (en == null) { en = new Entry(name, pi); by.put(k, en); }
        en.freqs.add(raw);
    }

    /**
     * Worth trying here: in our region's table, or anywhere when we do not know where we are.
     * Frequencies from the map that were never heard are tried only when this says so, so a
     * button does not walk through the whole country's transmitters.
     */
    static boolean likelyHere(int raw) {
        LocationTracker lt = LocationTracker.get();
        if (!lt.valid()) {
            for (Region r : REGIONS) if (r.name.equals(Store.lastZone)) return r.taken(raw);
            return true;
        }
        Region r = regionAt(lt.lat, lt.lon);
        return r == null || r.taken(raw);
    }
}
