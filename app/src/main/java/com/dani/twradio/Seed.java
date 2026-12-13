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

    /** A likely name for this frequency, or null. */
    public static String guess(int raw) {
        return NAMES.get(Store.snap(raw));
    }
}
