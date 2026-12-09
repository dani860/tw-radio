package com.dani.twradio;

import android.graphics.Color;
import android.graphics.Typeface;

/**
 * A skin for the main screen. The radio engine (RadioCore, Controller, Store)
 * knows nothing about themes; a theme only decides how things look.
 * More skins (retro, transistor, LCD …) are added here later.
 */
public final class Theme {

    public final String id;
    public final String title;

    public int[] background;       // gradient stops, top to bottom
    public int card, cardHi, accent, accent2, text, dim, warn;
    public int radius;             // dp
    public Typeface freqFace, nameFace, bodyFace;
    public int freqSize, nameSize; // sp
    /** Preset buttons drawn as colourful "posters" in each station's own colour. */
    public boolean posterCards;
    /** Station name above the frequency, large (TV style), instead of below it. */
    public boolean nameFirst;

    private Theme(String id, String title) { this.id = id; this.title = title; }

    public static final Theme CLASSIC = classic();
    public static final Theme CLASSIC_DAY = classicDay();
    public static final Theme FUTURE = future();
    public static final Theme[] ALL = {FUTURE, CLASSIC};

    /** The theme to show now: the user's choice, in its day or night variant. */
    public static Theme resolve(Store st) {
        if ("classic".equals(st.theme)) return isNight(st) ? CLASSIC : CLASSIC_DAY;
        return FUTURE;
    }

    /** dayNight: 0 automatic by the hour, 1 always day, 2 always night. */
    public static boolean isNight(Store st) {
        if (st.dayNight == 1) return false;
        if (st.dayNight == 2) return true;
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h < 6 || h >= 19;
    }

    private static Theme classicDay() {
        Theme t = classic();
        t.background = new int[]{Color.rgb(238, 242, 248), Color.rgb(221, 228, 239)};
        t.card = Color.WHITE;
        t.cardHi = Color.rgb(227, 233, 243);
        t.accent = Color.rgb(22, 115, 217);
        t.accent2 = Color.rgb(0, 150, 120);
        t.text = Color.rgb(18, 24, 38);
        t.dim = Color.rgb(91, 101, 120);
        t.warn = Color.rgb(194, 106, 0);
        return t;
    }

    public static Theme byId(String id) {
        for (Theme t : ALL) if (t.id.equals(id)) return t;
        return FUTURE;
    }

    private static Theme classic() {
        Theme t = new Theme("classic", "חדיש");
        t.background = new int[]{Color.rgb(14, 18, 28), Color.rgb(8, 10, 16)};
        t.card = Color.rgb(26, 32, 46);
        t.cardHi = Color.rgb(36, 46, 66);
        t.accent = Color.rgb(64, 170, 255);
        t.accent2 = Color.rgb(0, 214, 170);
        t.text = Color.WHITE;
        t.dim = Color.rgb(140, 152, 175);
        t.warn = Color.rgb(255, 170, 60);
        t.radius = 18;
        t.freqFace = Typeface.create("sans-serif-light", Typeface.NORMAL);
        t.nameFace = Typeface.DEFAULT_BOLD;
        t.bodyFace = Typeface.DEFAULT;
        t.freqSize = 78;
        t.nameSize = 30;
        t.posterCards = false;
        t.nameFirst = false;
        return t;
    }

    private static Theme future() {
        Theme t = new Theme("future", "עתידני");
        t.background = new int[]{Color.rgb(6, 7, 20), Color.rgb(14, 12, 40), Color.rgb(4, 5, 12)};
        t.card = Color.argb(150, 24, 26, 56);
        t.cardHi = Color.argb(200, 44, 40, 96);
        t.accent = Color.rgb(53, 224, 255);
        t.accent2 = Color.rgb(255, 92, 154);
        t.text = Color.WHITE;
        t.dim = Color.rgb(150, 156, 200);
        t.warn = Color.rgb(255, 181, 71);
        t.radius = 24;
        t.freqFace = Typeface.create("sans-serif-thin", Typeface.NORMAL);
        t.nameFace = Typeface.create("sans-serif-condensed", Typeface.BOLD);
        t.bodyFace = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
        t.freqSize = 60;
        t.nameSize = 46;
        t.posterCards = true;
        t.nameFirst = true;
        return t;
    }

    /** A darker shade of a colour, for poster gradients. */
    public static int shade(int c, float f) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }
}
