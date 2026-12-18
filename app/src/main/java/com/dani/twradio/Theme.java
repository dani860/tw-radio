package com.dani.twradio;

import android.graphics.Color;
import android.graphics.Typeface;

/**
 * A theme = one of three layouts + a style. The radio engine knows nothing about
 * themes; a theme only decides how the main screen looks (design canvas
 * "רדיו לרכב: עיצוב מלוטש", page "שבע ערכות נושא").
 *
 *   layout A: the station name in the middle (modern, futuristic)
 *   layout B: the frequency in the middle (retro wood, tubes, LCD)
 *   layout C: big buttons, now-playing panel on the side (transistor, flip board)
 */
public final class Theme {

    public static final int LAYOUT_A = 0, LAYOUT_B = 1, LAYOUT_C = 2, LAYOUT_D = 3;
    public static final String MODERN = "classic", FUTURE_ID = "future", RETRO = "retro",
            TUBES = "tubes", LCD = "lcd", TRANSISTOR = "transistor", FLAP = "flap", BROADCAST = "broadcast", BASE = "base";

    public final String id;
    public final String title;
    public int layout;

    // colours
    public int[] background;           // gradient stops, top to bottom
    public int card, cardHi, cardText, cardDim, cardOnText, cardShadow;
    public int accent, accent2, text, dim, warn;
    public int panel;                  // layout C side panel / layout B display frame
    public int tabOn, tabOnText, tabOff, tabOffText;
    public int bar, barText;
    public int arrow, arrowText;
    public int radius;                 // dp, cards

    // fonts: bundled names for Fonts.get
    public String nameFont = "heebo", freqFont = "heebo", bodyFont = "heebo";
    public int nameWeight = 800, freqWeight = 400;
    public int nameSize = 96, freqSize = 44;

    /** Kept for the dialogs, which style themselves from the theme. */
    public Typeface bodyFace = Typeface.DEFAULT;
    public boolean posterCards;

    private Theme(String id, String title, int layout) { this.id = id; this.title = title; this.layout = layout; }

    public Typeface name() { return "karantina".equals(nameFont) ? (Fonts.display != null ? Fonts.display : Typeface.DEFAULT_BOLD) : Fonts.get(nameFont, nameWeight); }
    public Typeface freq() { return Fonts.get(freqFont, freqWeight); }
    public Typeface body() { return Fonts.get(bodyFont, 400); }
    public Typeface bold() { return Fonts.get(bodyFont, 700); }

    public static final Theme MODERN_NIGHT = modern(false);
    public static final Theme MODERN_DAY = modern(true);
    public static final Theme FUTURE = future();
    public static final Theme RETRO_T = retro();
    public static final Theme TUBES_T = tubes();
    public static final Theme LCD_T = lcd();
    public static final Theme TRANSISTOR_T = transistor();
    public static final Theme FLAP_T = flap();
    public static final Theme BROADCAST_T = broadcast();
    public static final Theme BASE_T = base();
    /** Order in the theme picker. */
    // חדיש is now בסיס with one row of keys (Store.baseOneRow): it is no longer offered on its own
    public static final Theme[] ALL = {BASE_T, BROADCAST_T, FUTURE, RETRO_T, TUBES_T, LCD_T, TRANSISTOR_T, FLAP_T};

    /** The theme to show now: the user's choice (the modern one has a day variant). */
    public static Theme resolve(Store st) {
        Theme t = byId(st.theme);
        if (t == MODERN_NIGHT && !isNight(st)) return MODERN_DAY;
        return t;
    }

    /** The system's own night mode (dark theme, or the car's lights where the unit ties them). */
    public static volatile boolean systemNight = false;

    /** dayNight: 0 by the hour, 1 always day, 2 always night, 3 like the screen (the system's night mode). */
    public static boolean isNight(Store st) {
        if (st.dayNight == 1) return false;
        if (st.dayNight == 2) return true;
        if (st.dayNight == 3) return systemNight;
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h < 6 || h >= 19;
    }

    /** Settings order of the day / night choice, as stored values. */
    public static final int[] DAY_NIGHT_ORDER = {3, 0, 1, 2};
    public static final String[] DAY_NIGHT_NAMES = {"כמו המסך", "לפי השעה", "יום", "לילה"};

    public static Theme byId(String id) {
        for (Theme t : ALL) if (t.id.equals(id)) return t;
        return BASE_T;
    }

    // ------------------------------------------------------------------
    private static Theme modern(boolean day) {
        Theme t = new Theme(MODERN, "חדיש", LAYOUT_A);
        if (day) {
            t.background = new int[]{Color.rgb(238, 242, 248), Color.rgb(225, 231, 240)};
            t.card = Color.WHITE; t.cardHi = Color.rgb(222, 236, 252);
            t.accent = Color.rgb(22, 115, 217); t.text = Color.rgb(18, 24, 38); t.dim = Color.rgb(86, 96, 116);
            t.panel = Color.WHITE; t.bar = 0x00000000; t.arrow = Color.WHITE;
        } else {
            t.background = new int[]{Color.rgb(14, 18, 28), Color.rgb(11, 14, 22)};
            t.card = Color.rgb(26, 32, 46); t.cardHi = Color.rgb(19, 38, 61);
            t.accent = Color.rgb(64, 170, 255); t.text = Color.rgb(242, 244, 247); t.dim = Color.rgb(150, 160, 178);
            t.panel = t.card; t.bar = 0x00000000; t.arrow = t.card;
        }
        t.accent2 = Color.rgb(127, 211, 167);
        t.warn = Color.rgb(255, 170, 60);
        t.cardText = t.text; t.cardDim = t.dim; t.cardOnText = t.text; t.cardShadow = 0;
        t.tabOn = t.accent; t.tabOnText = day ? Color.WHITE : Color.rgb(4, 18, 31); t.tabOff = 0; t.tabOffText = t.dim;
        t.barText = t.text; t.arrowText = t.text;
        t.radius = 18;
        t.nameFont = "heebo"; t.nameWeight = 800; t.nameSize = 96;
        t.freqFont = "heebo"; t.freqWeight = 300; t.freqSize = 44;
        return t;
    }

    /** "בסיס": clean and plain, soft rounded surfaces, one blue accent (prototype 17.12, refined by Gemini). */
    private static Theme base() {
        Theme t = new Theme(BASE, "בסיס", LAYOUT_A);
        t.background = new int[]{Color.rgb(18, 21, 27), Color.rgb(11, 13, 17)};
        t.card = Color.rgb(25, 29, 37); t.cardHi = Color.rgb(61, 139, 255);
        t.accent = Color.rgb(61, 139, 255); t.accent2 = Color.rgb(47, 111, 224);
        t.text = Color.rgb(243, 245, 248); t.dim = Color.rgb(138, 147, 163); t.warn = Color.rgb(255, 170, 60);
        t.cardText = t.text; t.cardDim = t.dim; t.cardOnText = Color.WHITE; t.cardShadow = 0;
        t.panel = t.card; t.tabOn = Color.rgb(31, 36, 46); t.tabOnText = t.text; t.tabOff = 0; t.tabOffText = t.dim;
        t.bar = 0; t.barText = t.text; t.arrow = t.card; t.arrowText = t.text;
        t.radius = 22;
        t.nameFont = "rubik"; t.nameWeight = 600; t.nameSize = 112;
        t.freqFont = "rubik"; t.freqWeight = 400; t.freqSize = 64;
        t.bodyFont = "rubik";
        return t;
    }

    private static Theme future() {
        Theme t = new Theme(FUTURE_ID, "עתידני", LAYOUT_A);
        t.background = new int[]{Color.rgb(10, 10, 28), Color.rgb(30, 24, 70), Color.rgb(5, 6, 14)};
        t.card = Color.argb(150, 24, 26, 56); t.cardHi = Color.argb(200, 44, 40, 96);
        t.accent = Color.rgb(53, 224, 255); t.accent2 = Color.rgb(255, 92, 154);
        t.text = Color.WHITE; t.dim = Color.rgb(169, 174, 220); t.warn = Color.rgb(255, 181, 71);
        t.cardText = Color.WHITE; t.cardDim = Color.argb(210, 255, 255, 255); t.cardOnText = Color.WHITE;
        t.panel = t.card; t.tabOn = Color.argb(36, 53, 224, 255); t.tabOnText = Color.WHITE; t.tabOff = 0; t.tabOffText = t.dim;
        t.bar = Color.argb(140, 24, 26, 56); t.barText = Color.rgb(213, 216, 245);
        t.arrow = Color.argb(150, 24, 26, 56); t.arrowText = t.accent;
        t.radius = 20; t.posterCards = true;
        t.nameFont = "karantina"; t.nameSize = 120;
        t.freqFont = "heebo"; t.freqWeight = 200; t.freqSize = 48;
        return t;
    }

    private static Theme retro() {
        Theme t = new Theme(RETRO, "רטרו · עץ וסקאלה", LAYOUT_B);
        t.background = new int[]{Color.rgb(107, 66, 38), Color.rgb(92, 56, 32)};
        t.card = Color.rgb(246, 237, 214); t.cardHi = Color.rgb(217, 199, 158);
        t.cardText = Color.rgb(59, 36, 16); t.cardDim = Color.rgb(122, 74, 30); t.cardOnText = t.cardText;
        t.cardShadow = Color.rgb(168, 146, 106);
        t.accent = Color.rgb(201, 164, 92); t.accent2 = Color.rgb(192, 57, 43);
        t.text = Color.rgb(243, 230, 200); t.dim = Color.rgb(230, 211, 168); t.warn = Color.rgb(255, 200, 120);
        t.panel = Color.rgb(42, 25, 12);
        t.tabOn = Color.rgb(59, 36, 16); t.tabOnText = t.text; t.tabOff = 0; t.tabOffText = t.dim;
        t.bar = Color.rgb(201, 164, 92); t.barText = Color.rgb(59, 36, 16);
        t.arrow = Color.rgb(74, 46, 24); t.arrowText = Color.rgb(241, 227, 194);
        t.radius = 8;
        t.nameFont = "suezone"; t.nameSize = 44;
        t.freqFont = "suezone"; t.freqSize = 64;
        t.bodyFont = "frankruhl";
        return t;
    }

    private static Theme tubes() {
        Theme t = new Theme(TUBES, "נורות ומחוגים", LAYOUT_B);
        t.background = new int[]{Color.rgb(28, 21, 16), Color.rgb(23, 18, 14)};
        t.card = Color.rgb(30, 23, 18); t.cardHi = Color.rgb(46, 33, 22);
        t.cardText = Color.rgb(244, 231, 215); t.cardDim = Color.rgb(142, 122, 100); t.cardOnText = t.cardText; t.cardShadow = 0;
        t.accent = Color.rgb(255, 166, 64); t.accent2 = Color.rgb(124, 242, 154);
        t.text = Color.rgb(244, 231, 215); t.dim = Color.rgb(185, 164, 140); t.warn = t.accent;
        t.panel = Color.rgb(36, 26, 18);
        t.tabOn = Color.rgb(36, 26, 18); t.tabOnText = t.text; t.tabOff = 0; t.tabOffText = t.dim;
        t.bar = Color.rgb(30, 23, 18); t.barText = Color.rgb(226, 210, 190);
        t.arrow = Color.rgb(58, 46, 36); t.arrowText = t.accent;
        t.radius = 12;
        t.nameFont = "heebo"; t.nameWeight = 700; t.nameSize = 42;
        t.freqFont = "oswald"; t.freqWeight = 300; t.freqSize = 104;
        return t;
    }

    private static Theme lcd() {
        Theme t = new Theme(LCD, "צג LCD של פעם", LAYOUT_B);
        t.background = new int[]{Color.rgb(58, 61, 66), Color.rgb(38, 40, 44)};
        t.card = Color.rgb(72, 76, 82); t.cardHi = Color.rgb(186, 201, 142);
        t.cardText = Color.rgb(230, 232, 234); t.cardDim = Color.rgb(180, 184, 190); t.cardOnText = Color.rgb(30, 42, 18);
        t.cardShadow = Color.rgb(26, 27, 30);
        t.accent = Color.rgb(186, 201, 142); t.accent2 = Color.rgb(30, 42, 18);
        t.text = Color.rgb(230, 232, 234); t.dim = Color.rgb(200, 203, 207); t.warn = Color.rgb(255, 200, 100);
        t.panel = Color.rgb(26, 27, 30);
        t.tabOn = t.accent; t.tabOnText = Color.rgb(30, 42, 18); t.tabOff = Color.rgb(68, 72, 78); t.tabOffText = t.dim;
        t.bar = Color.rgb(46, 48, 52); t.barText = Color.rgb(200, 203, 207);
        t.arrow = Color.rgb(66, 70, 76); t.arrowText = t.text;
        t.radius = 14;
        t.nameFont = "heebo"; t.nameWeight = 800; t.nameSize = 58;
        t.freqFont = "sharetechmono"; t.freqSize = 150;
        return t;
    }

    private static Theme transistor() {
        Theme t = new Theme(TRANSISTOR, "טרנזיסטור כיס", LAYOUT_C);
        t.background = new int[]{Color.rgb(237, 230, 216), Color.rgb(230, 222, 206)};
        t.card = Color.rgb(251, 247, 238); t.cardHi = Color.rgb(178, 45, 36);
        t.cardText = Color.rgb(42, 36, 32); t.cardDim = Color.rgb(107, 93, 78); t.cardOnText = Color.rgb(255, 246, 238);
        t.cardShadow = Color.rgb(207, 194, 168);
        t.accent = Color.rgb(178, 45, 36); t.accent2 = Color.rgb(217, 69, 58);
        t.text = Color.rgb(42, 36, 32); t.dim = Color.rgb(107, 93, 78); t.warn = Color.rgb(178, 45, 36);
        t.panel = Color.rgb(200, 58, 48);
        t.tabOn = t.accent; t.tabOnText = Color.rgb(255, 246, 238); t.tabOff = Color.rgb(222, 212, 194); t.tabOffText = Color.rgb(74, 63, 54);
        t.bar = Color.rgb(226, 226, 222); t.barText = t.text;
        t.arrow = Color.rgb(226, 226, 222); t.arrowText = t.text;
        t.radius = 22;
        t.nameFont = "rubik"; t.nameWeight = 800; t.nameSize = 40;
        t.freqFont = "rubik"; t.freqWeight = 600; t.freqSize = 34;
        t.bodyFont = "rubik";
        return t;
    }

    private static Theme flap() {
        Theme t = new Theme(FLAP, "לוח אותיות מתהפך", LAYOUT_C);
        t.background = new int[]{Color.rgb(12, 12, 13), Color.rgb(12, 12, 13)};
        t.card = Color.rgb(32, 32, 35); t.cardHi = Color.rgb(32, 32, 35);
        t.cardText = Color.rgb(242, 242, 240); t.cardDim = Color.rgb(255, 201, 60); t.cardOnText = t.cardText; t.cardShadow = 0;
        t.accent = Color.rgb(255, 201, 60); t.accent2 = Color.rgb(242, 242, 240);
        t.text = Color.rgb(242, 242, 240); t.dim = Color.rgb(156, 156, 163); t.warn = t.accent;
        t.panel = Color.rgb(22, 22, 24);
        t.tabOn = t.accent; t.tabOnText = Color.rgb(26, 20, 0); t.tabOff = Color.rgb(28, 28, 31); t.tabOffText = Color.rgb(181, 181, 187);
        t.bar = Color.rgb(28, 28, 31); t.barText = Color.rgb(214, 214, 218);
        t.arrow = Color.rgb(35, 35, 38); t.arrowText = t.text;
        t.radius = 12;
        t.nameFont = "heebo"; t.nameWeight = 800; t.nameSize = 40;
        t.freqFont = "oswald"; t.freqWeight = 500; t.freqSize = 56;
        return t;
    }

    /** Layout D: the broadcast screen, drawn whole by {@link BroadcastView}; these colours serve the dialogs. */
    private static Theme broadcast() {
        Theme t = modern(false);
        Theme b = new Theme(BROADCAST, "שידור · זכוכית ואור", LAYOUT_D);
        b.background = new int[]{Color.rgb(26, 34, 48), Color.rgb(9, 13, 20)};
        b.card = t.card; b.cardHi = t.cardHi; b.cardText = t.cardText; b.cardDim = t.cardDim; b.cardOnText = t.cardOnText;
        b.accent = Color.rgb(56, 225, 255); b.accent2 = Color.rgb(166, 75, 255);
        b.text = t.text; b.dim = t.dim; b.warn = Color.rgb(255, 154, 60);
        b.panel = t.panel; b.tabOn = b.accent; b.tabOnText = Color.rgb(4, 18, 31); b.tabOff = 0; b.tabOffText = t.dim;
        b.bar = 0; b.barText = t.text; b.arrow = t.arrow; b.arrowText = t.text; b.radius = 12;
        b.nameFont = "plex"; b.freqFont = "plex"; b.bodyFont = "heebo";
        return b;
    }

    /** A darker shade of a colour, for poster gradients. */
    public static int shade(int c, float f) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }
}
