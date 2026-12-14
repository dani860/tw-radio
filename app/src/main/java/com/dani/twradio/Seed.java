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

    /** The station code usually on this frequency, or 0. */
    public static int pi(int raw) {
        Integer p = PI.get(Store.snap(raw));
        return p == null ? 0 : p;
    }

    /** A likely name for this frequency, or null. */
    public static String guess(int raw) {
        return NAMES.get(Store.snap(raw));
    }
}
