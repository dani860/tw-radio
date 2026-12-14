package com.dani.twradio;

import android.content.Context;
import android.graphics.Typeface;

import java.util.HashMap;
import java.util.Map;

/** Bundled fonts (SIL Open Font License, see assets/fonts/LICENSES-OFL.txt). */
public final class Fonts {

    public static Typeface display;   // Karantina Bold – big station names (futuristic)
    public static Typeface text;      // IBM Plex Sans Hebrew Regular
    public static Typeface textBold;  // IBM Plex Sans Hebrew SemiBold
    public static Typeface digits;    // Unbounded Medium – frequencies
    public static Typeface digitsLight;

    private static Context app;
    private static final Map<String, Typeface> cache = new HashMap<>();
    private static boolean loaded = false;

    public static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        app = c.getApplicationContext();
        display = asset(c, "fonts/karantina_bold.ttf", Typeface.DEFAULT_BOLD);
        text = asset(c, "fonts/plex_regular.ttf", Typeface.DEFAULT);
        textBold = asset(c, "fonts/plex_semibold.ttf", Typeface.DEFAULT_BOLD);
        digits = variable(c, "fonts/unbounded.ttf", 500, Typeface.DEFAULT_BOLD);
        digitsLight = variable(c, "fonts/unbounded.ttf", 300, Typeface.DEFAULT);
    }

    /**
     * A bundled face by name and weight: heebo, rubik, assistant, frankruhl, oswald
     * (variable, any weight), suezone, sharetechmono, karantina, plex.
     */
    public static synchronized Typeface get(String name, int weight) {
        String key = name + ":" + weight;
        Typeface t = cache.get(key);
        if (t != null) return t;
        Typeface fb = weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        if (app == null) return fb;
        switch (name) {
            case "karantina": t = display; break;
            case "plex": t = weight >= 600 ? textBold : text; break;
            case "suezone": t = asset(app, "fonts/suezone.ttf", fb); break;
            case "sharetechmono": t = asset(app, "fonts/sharetechmono.ttf", fb); break;
            default: t = variable(app, "fonts/" + name + ".ttf", weight, fb);
        }
        cache.put(key, t);
        return t;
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
