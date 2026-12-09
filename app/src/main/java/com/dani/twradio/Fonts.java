package com.dani.twradio;

import android.content.Context;
import android.graphics.Typeface;

/** The bundled fonts of the futuristic theme (SIL Open Font License, see assets/fonts). */
public final class Fonts {

    public static Typeface display;   // Karantina Bold – big station names
    public static Typeface text;      // IBM Plex Sans Hebrew Regular
    public static Typeface textBold;  // IBM Plex Sans Hebrew SemiBold
    public static Typeface digits;    // Unbounded Medium – frequencies
    public static Typeface digitsLight;

    private static boolean loaded = false;

    public static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        display = asset(c, "fonts/karantina_bold.ttf", Typeface.DEFAULT_BOLD);
        text = asset(c, "fonts/plex_regular.ttf", Typeface.DEFAULT);
        textBold = asset(c, "fonts/plex_semibold.ttf", Typeface.DEFAULT_BOLD);
        digits = variable(c, "fonts/unbounded.ttf", 500, Typeface.DEFAULT_BOLD);
        digitsLight = variable(c, "fonts/unbounded.ttf", 300, Typeface.DEFAULT);
    }

    private static Typeface asset(Context c, String path, Typeface fallback) {
        try {
            return Typeface.createFromAsset(c.getAssets(), path);
        } catch (Exception e) {
            RadioCore.get().log("font " + path + ": " + e);
            return fallback;
        }
    }

    private static Typeface variable(Context c, String path, int weight, Typeface fallback) {
        try {
            Typeface t = new Typeface.Builder(c.getAssets(), path)
                    .setFontVariationSettings("'wght' " + weight)
                    .build();
            return t != null ? t : fallback;
        } catch (Exception e) {
            RadioCore.get().log("font " + path + ": " + e);
            return fallback;
        }
    }
}
