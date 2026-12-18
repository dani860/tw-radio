package com.dani.twradio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * The seven classic themes, drawn whole in one view at design coordinates 1280 × 720
 * (design canvas "רדיו לרכב: עיצוב מלוטש", page "ערכות נושא · עם הכפתורים של שידור").
 * Each theme keeps its own layout and character, and every theme has the controls of
 * "שידור": settings / stations / scan on top beside stereo and AF, seek and step both
 * ways, "+2" on a button with more frequencies, a strip of buttons that scrolls with
 * the finger and a thin bar that shows where we are, the lists with "+".
 *
 *   A (חדיש, עתידני): the name in the middle, seek and step on both sides, a scale, 5 buttons.
 *   B (רטרו, נורות, LCD): the frequency in the middle (dial / tubes / LCD), the lists, 5 buttons.
 *   C (טרנזיסטור, לוח מתהפך): a side panel with the station and the arrows, 8 big buttons.
 *
 * Every theme has a night and a day palette.
 */
final class ClassicView extends View {

    static final float DW = 1280f, DH = 720f;
    private static final int MAX_SLOTS = 400;

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;
    private final String id;
    private final boolean night;
    private final Pal P;
    private boolean preview;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix inv = new Matrix();
    private final RectF r = new RectF();
    private final Path path = new Path();
    private float scale = 1f;

    // fonts
    private final Typeface heebo3, heebo4, heebo5, heebo7, heebo8, heebo9, heebo2;
    private final Typeface oswald3, oswald5, suez, frank4, frank7, mono, rubik4, rubik6, rubik8;

    // state shown
    private int shownFreq;
    private String playingId, chosenId;
    private final DecelerateInterpolator ease = new DecelerateInterpolator(2.2f);

    // strip: geometry set by each layout, scroll in design units (0 = first column at the right)
    private final RectF stripRect = new RectF();
    private int cols = 5, rows = 1;
    private float gap = 12, keyW = 200, keyH = 120;
    private float scroll = 0, scrollFrom = 0, scrollTo = 0;
    private long scrollAt = -1;
    // lists strip
    private final RectF listRect = new RectF();
    private float listScroll = 0, listMax = 0;
    // scale
    private final RectF rulerRect = new RectF();
    private float ppr = 0.34f;     // design units per raw unit
    private int dragPreview = -1;

    // touch
    private float downX, downY, lastX, downScroll;
    private boolean dragging, longDone, swiping, listSwiping, pressing;
    private VelocityTracker vt;
    private final Runnable longPress = this::onLongPress;

    private static final class Hit {
        final RectF box; final Runnable tap, hold;
        Hit(RectF b, Runnable t, Runnable h) { box = new RectF(b); tap = t; hold = h; }
    }
    private final List<Hit> hits = new ArrayList<>();

    ClassicView(MainActivity a, Controller ctl, String themeId, boolean night) {
        super(a);
        this.a = a;
        this.ctl = ctl;
        this.core = ctl.core;
        this.store = ctl.store;
        this.id = themeId;
        // retro has one look (bright) and "נורות ומחוגים" one (dark, glowing); their pop-ups and
        // settings still follow day / night (Glass takes Pal.of with the real night)
        this.night = Theme.TUBES.equals(themeId) || (night && !Theme.RETRO.equals(themeId));
        this.P = Pal.of(themeId, this.night);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        Fonts.load(a);
        heebo2 = Fonts.get("heebo", 200); heebo3 = Fonts.get("heebo", 300); heebo4 = Fonts.get("heebo", 400);
        heebo5 = Fonts.get("heebo", 500); heebo7 = Fonts.get("heebo", 700); heebo8 = Fonts.get("heebo", 800);
        heebo9 = Fonts.get("heebo", 900);
        oswald3 = Fonts.get("oswald", 300); oswald5 = Fonts.get("oswald", 500);
        suez = Fonts.get("suezone", 400); frank4 = Fonts.get("frankruhl", 400); frank7 = Fonts.get("frankruhl", 700);
        mono = Fonts.get("sharetechmono", 400);
        rubik4 = Fonts.get("rubik", 400); rubik6 = Fonts.get("rubik", 600); rubik8 = Fonts.get("rubik", 800);
        shownFreq = core.freq;
        Store.Station cur = ctl.currentStation();
        chosenId = cur == null ? null : cur.id;
        playingId = chosenId;
        setContentDescription("רדיו");
    }

    void setPreview(boolean on) { preview = on; }

    void setActive(boolean on) { invalidate(); }

    /** New radio state. */
    void render() {
        int f = dragPreview > 0 ? dragPreview : core.freq;
        shownFreq = f;
        Store.Station cur = ctl.currentStation();
        String sid = cur == null ? null : cur.id;
        String fromButton = ctl.slotPlayedId;
        if (fromButton != null && fromButton.equals(sid)) { chosenId = sid; ctl.slotPlayedId = null; }
        else if (chosenId != null && !chosenId.equals(sid)) chosenId = null;
        boolean changed = sid != null && !sid.equals(playingId);
        playingId = sid;
        // only a button (screen or steering wheel) moves the strip; tuning by hand never does
        if (changed && !swiping && getWidth() > 0 && sid.equals(chosenId)) revealPlaying();
        invalidate();
    }

    // =================================================================== palettes
    /** Colours of one theme in one light. */
    static final class Pal {
        int bg0, bg1, ink, dim, acc, acc2, ok, off;
        int chip, chipOn, chipLine, chipInk, chipOnInk;
        int key, keyOn, keyLine, keyOnLine, manual, keyInk, keyOnInk, keyDim, keyOnDim, keyShadow;
        int badge, badgeInk, barOff, tick, minor, label, needle, track, thumb;
        // theme pieces
        int grid, pink, cream, tray, brass, brassLine, red, wood, grainA, grainB;
        int glow, glass, glassLine, knob0, knob1, lampOff;
        int lcd0, lcd1, lcdInk, frame;
        int body0, body1, grille, hole, card, cardLine, head;
        int panel, panelLine;

        static Pal of(String id, boolean night) {
            Pal p = new Pal();
            switch (id) {
                case Theme.BASE: base(p, night); break;
                case Theme.FUTURE_ID: future(p, night); break;
                case Theme.RETRO: retro(p, night); break;
                case Theme.TUBES: tubes(p, night); break;
                case Theme.LCD: lcd(p, night); break;
                case Theme.TRANSISTOR: transistor(p, night); break;
                case Theme.FLAP: flap(p, night); break;
                default: modern(p, night);
            }
            return p;
        }

        static void modern(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF0E121C; p.bg1 = 0xFF0B0E16; p.ink = 0xFFF2F4F7; p.dim = 0xFF96A0B2; p.acc = 0xFF40AAFF;
                p.chip = 0xFF1A202E; p.chipOn = 0xFF40AAFF; p.chipInk = 0xFFC9D0DA; p.chipOnInk = 0xFF04121F; p.chipLine = 0;
                p.key = 0xFF1A202E; p.keyOn = 0xFF13263D; p.manual = 0xFF2D5D88; p.keyShadow = 0;
                p.ok = 0xFF7FD3A7; p.off = 0xFF7A8496; p.badge = 0xFF24314A; p.badgeInk = 0xFF8CCBFF; p.barOff = 0xFF2C3444;
                p.tick = 0xFF5A6477; p.minor = 0xFF2C3444; p.track = 0xFF1F2636;
            } else {
                p.bg0 = 0xFFEEF2F8; p.bg1 = 0xFFE1E7F0; p.ink = 0xFF121826; p.dim = 0xFF56607A; p.acc = 0xFF1673D9;
                p.chip = 0xFFFFFFFF; p.chipOn = 0xFF1673D9; p.chipInk = 0xFF2A3346; p.chipOnInk = 0xFFFFFFFF; p.chipLine = 0;
                p.key = 0xFFFFFFFF; p.keyOn = 0xFFDEECFC; p.manual = 0xFF8DB8E8; p.keyShadow = 0x14142850;
                p.ok = 0xFF1E8A57; p.off = 0xFF6A7488; p.badge = 0xFFE3ECF8; p.badgeInk = 0xFF1667C4; p.barOff = 0xFFC9D0DB;
                p.tick = 0xFF7C879C; p.minor = 0xFFC3CAD6; p.track = 0xFFCFD6E0;
            }
            p.keyInk = p.ink; p.keyOnInk = p.ink; p.keyDim = p.dim; p.keyOnDim = p.acc; p.keyOnLine = p.acc;
            p.label = p.dim; p.needle = p.acc; p.thumb = p.acc;
        }

        /** בסיס. key = surface, chipOn = raised surface, chipLine = hairline, glass = top highlight, lampOff = faint. */
        static void base(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF141D2B; p.bg1 = 0xFF0B1119; p.key = 0xFF1A2333; p.chipOn = 0xFF212C3E; p.chipLine = 0x14FFFFFF;
                p.glass = 0x1AFFFFFF; p.ink = 0xFFF3F5F8; p.dim = 0xFF8A93A3; p.lampOff = 0xFF4A5160;
                p.acc = 0xFF3A7DF0; p.acc2 = 0xFF2559C4; p.keyShadow = 0x66000000; p.ok = 0xFF6FD3A0;
            } else {
                p.bg0 = 0xFFE4E8EE; p.bg1 = 0xFFEEF1F5; p.key = 0xFFFFFFFF; p.chipOn = 0xFFF6F8FB; p.chipLine = 0x140A1428;
                p.glass = 0xE6FFFFFF; p.ink = 0xFF11151C; p.dim = 0xFF5D6676; p.lampOff = 0xFFB4BBC7;
                p.acc = 0xFF1F66E0; p.acc2 = 0xFF1A52BE; p.keyShadow = 0x24142850; p.ok = 0xFF1E8A57;
            }
            p.chip = p.key; p.chipInk = p.ink; p.chipOnInk = p.ink; p.keyInk = p.ink; p.keyOnInk = 0xFFFFFFFF;
            p.keyDim = p.dim; p.keyOnDim = 0xCCFFFFFF; p.keyOnLine = p.acc; p.manual = p.acc;
            p.off = p.lampOff; p.barOff = p.lampOff; p.badge = p.chipOn; p.badgeInk = p.dim;
            p.tick = p.dim; p.minor = (p.dim & 0x00FFFFFF) | 0x4D000000; p.label = p.dim; p.needle = p.acc;
            p.track = p.chipLine; p.thumb = p.acc;
        }

        static void future(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF1E1846; p.bg1 = 0xFF05060E; p.grid = 0x1A35E0FF; p.acc = 0xFF35E0FF; p.pink = 0xFFFF5C9A;
                p.ink = 0xFFFFFFFF; p.dim = 0xFFA9AEDC; p.chip = 0x99181A38; p.chipLine = 0x59969CC8; p.ok = 0xFF7CF2B0; p.off = 0xFF8A8FC0;
                p.track = 0x1FFFFFFF;
            } else {
                p.bg0 = 0xFFFFFFFF; p.bg1 = 0xFFDCDAF7; p.grid = 0x246E46C8; p.acc = 0xFF0079A8; p.pink = 0xFFC8236A;
                p.ink = 0xFF1A1440; p.dim = 0xFF4E4782; p.chip = 0xCCFFFFFF; p.chipLine = 0x4D5A46B4; p.ok = 0xFF1C8A55; p.off = 0xFF6E68A0;
                p.track = 0x243C288C;
            }
            p.chipOn = p.chip; p.chipInk = p.ink; p.chipOnInk = p.ink;
            p.tick = p.acc; p.minor = (p.acc & 0x00FFFFFF) | 0x59000000; p.label = p.dim; p.needle = p.pink;
            p.badge = 0x7307071A; p.badgeInk = 0xFFFFFFFF;
        }

        static void retro(Pal p, boolean n) {
            if (n) {
                p.wood = 0xFF6B4226; p.grainA = 0x1A000000; p.grainB = 0x0DFFFFFF; p.ink = 0xFFF3E6C8; p.dim = 0xFFE6D3A8;
                p.brass = 0xFFC9A45C; p.brassLine = 0xFF8C6A2C; p.chip = 0xFF3B2410; p.tray = 0xFF2A190C; p.cream = 0xFFF1E3C2;
                p.red = 0xFFC0392B; p.off = 0xFFC4A878;
            } else {
                p.wood = 0xFFC99A62; p.grainA = 0x1F5A320A; p.grainB = 0x1AFFFFFF; p.ink = 0xFF2A170A; p.dim = 0xFF4E3214;
                p.brass = 0xFFE8C67E; p.brassLine = 0xFF7A5422; p.chip = 0xFFF6EAD0; p.tray = 0xFF7A5228; p.cream = 0xFFFFF8E6;
                p.red = 0xFFB0281C; p.off = 0xFF6A4A20;
            }
            p.bg0 = p.wood; p.bg1 = p.wood; p.acc = p.brass; p.track = 0x4D000000; p.thumb = p.brass;
            p.chipLine = p.brassLine; p.chipInk = p.ink;
        }

        static void tubes(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF17120E; p.bg1 = 0xFF17120E; p.glow = 0x1AFF8C28; p.acc = 0xFFFFA640; p.acc2 = 0xFFFFA640;
                p.glass = 0x1AFFFFFF; p.glassLine = 0x40FFC896; p.ink = 0xFFF4E7D7; p.dim = 0xFFB9A48C; p.chipLine = 0xFF4A3A2A;
                p.key = 0xFF1E1712; p.keyOn = 0xFF2E2116; p.knob0 = 0xFF4A3A2C; p.knob1 = 0xFF1E1712; p.ok = 0xFF7CF29A;
                p.lampOff = 0xFF3A2E24; p.tick = 0xFFC9A57A; p.minor = 0xFF6B5440; p.track = 0x1AFFE6C8; p.barOff = 0x24FFE6C8;
                p.keyDim = 0xFFC9A57A;
            } else {
                p.bg0 = 0xFFF3E9DA; p.bg1 = 0xFFF3E9DA; p.glow = 0x29FF9632; p.acc = 0xFFB85A00; p.acc2 = 0xFFC25E00;
                p.glass = 0xE6FFFFFF; p.glassLine = 0xFFD9BFA0; p.ink = 0xFF2A1E14; p.dim = 0xFF6B5440; p.chipLine = 0xFFCDB394;
                p.key = 0xFFFFFAF2; p.keyOn = 0xFFFFF1DE; p.knob0 = 0xFFFFFFFF; p.knob1 = 0xFFE3D2B8; p.ok = 0xFF1E8A4A;
                p.lampOff = 0xFFD9C7AE; p.tick = 0xFF5A4530; p.minor = 0xFFBFA27E; p.track = 0x243C2814; p.barOff = 0x293C2814;
                p.keyDim = 0xFF7A5A3A;
            }
            p.chip = p.key; p.label = p.dim; p.needle = p.acc; p.thumb = p.acc;
        }

        static void lcd(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF3A3D42; p.bg1 = 0xFF26282C; p.frame = 0xFF1A1B1E; p.lcd0 = 0xFFBAC98E; p.lcd1 = 0xFFA6B678; p.lcdInk = 0xFF1E2A12;
                p.ink = 0xFFE6E8EA; p.dim = 0xFFC8CBCF; p.knob0 = 0xFF4C5056; p.knob1 = 0xFF33363B; p.keyShadow = 0xFF1A1B1E;
                p.chipOn = 0xFFBAC98E; p.chip = 0xFF44484E; p.tray = 0xFF2E3034; p.brassLine = 0xFF18191B;
                p.key = 0xFF55595F; p.keyOn = 0xFF3D4045; p.manual = 0xFF8A9A66; p.track = 0xFF2E3034; p.thumb = 0xFFBAC98E;
            } else {
                p.bg0 = 0xFFD7D9DC; p.bg1 = 0xFFC2C5C9; p.frame = 0xFF5A5E64; p.lcd0 = 0xFFD3E0AA; p.lcd1 = 0xFFC3D293; p.lcdInk = 0xFF1A2610;
                p.ink = 0xFF1C1E22; p.dim = 0xFF3A3E44; p.knob0 = 0xFFF2F3F4; p.knob1 = 0xFFD9DBDE; p.keyShadow = 0xFF8A8E94;
                p.chipOn = 0xFF9CB25E; p.chip = 0xFFE6E7E9; p.tray = 0xFFECEDEF; p.brassLine = 0xFF9A9EA4;
                p.key = 0xFFF4F5F6; p.keyOn = 0xFFDCDEE1; p.manual = 0xFF7A9A46; p.track = 0xFFAEB2B8; p.thumb = 0xFF9CB25E;
            }
            p.acc = p.thumb;
        }

        static void transistor(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF2A2220; p.bg1 = 0xFF120E0D; p.body0 = 0xFF8E2A22; p.body1 = 0xFF5E1712; p.grille = 0xFF4A120E; p.hole = 0xFF2A0806;
                p.card = 0xFF2E2622; p.cardLine = 0xFF4A3E36; p.red = 0xFFE0473C; p.key = 0xFF2E2622; p.keyInk = 0xFFF4EADC;
                p.keyShadow = 0xFF120E0C; p.ink = 0xFFF4EADC; p.dim = 0xFFC2B4A2; p.chip = 0xFF3A302A; p.chipInk = 0xFFD8CCBC;
                p.knob0 = 0xFF5A5450; p.knob1 = 0xFF3A3532; p.brassLine = 0xFF151210; p.minor = 0xFF5A4E44; p.track = 0xFF3A302A;
                p.head = 0xFFFFD7CC;
            } else {
                p.bg0 = 0xFFFBF6EE; p.bg1 = 0xFFE9DFD0; p.body0 = 0xFFD9453A; p.body1 = 0xFFA82C23; p.grille = 0xFF8E241D; p.hole = 0xFF5E1712;
                p.card = 0xFFF7EFD9; p.cardLine = 0xFFD8C9A4; p.red = 0xFFB22D24; p.key = 0xFFFBF7EE; p.keyInk = 0xFF2A2420;
                p.keyShadow = 0xFFCFC2A8; p.ink = 0xFF2A2420; p.dim = 0xFF6B5D4E; p.chip = 0xFFDED4C2; p.chipInk = 0xFF4A3F36;
                p.knob0 = 0xFFF4F4F2; p.knob1 = 0xFFBDBDB8; p.brassLine = 0xFF7D7D78; p.minor = 0xFFC9BCA4; p.track = 0xFFDCD2BE;
                p.head = 0xFFFFE0D6;
            }
            p.acc = p.red; p.thumb = p.red;
        }

        static void flap(Pal p, boolean n) {
            if (n) {
                p.bg0 = 0xFF0C0C0D; p.bg1 = 0xFF0C0C0D; p.panel = 0xFF161618; p.panelLine = 0xFF262629; p.acc = 0xFFFFC93C;
                p.ink = 0xFFF2F2F0; p.dim = 0xFFA4A4AB; p.chip = 0xFF1C1C1F; p.chipInk = 0xFFC4C4CA; p.minor = 0xFF3A3A40;
                p.track = 0xFF222225; p.key = 0xFF232326;
            } else {
                p.bg0 = 0xFFE2E2DE; p.bg1 = 0xFFE2E2DE; p.panel = 0xFFF4F4F2; p.panelLine = 0xFFC8C8C4; p.acc = 0xFFB88400;
                p.ink = 0xFF141416; p.dim = 0xFF4A4A50; p.chip = 0xFFFFFFFF; p.chipInk = 0xFF3A3A40; p.minor = 0xFFA8A8A4;
                p.track = 0xFFC4C4C0; p.key = 0xFFFFFFFF;
            }
            p.thumb = night(p) ? 0xFFFFC93C : 0xFFE0A800;
        }

        private static boolean night(Pal p) { return Color.luminance(p.bg0) < 0.3f; }
    }

    /** Extra design width on a screen wider than 16:9: every theme spreads over it (see onDraw). */
    private float wideX;
    /** The same extra width, and half of it, for the draw methods: right-hand parts move by E, centred ones by H2. */
    private float E, H2;

    // =================================================================== frame
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w / DW, h / DH);
        scale = s;
        float ox = (w - DW * s) / 2f, oy = (h - DH * s) / 2f;
        // Retro spreads over a wider screen instead of shrinking into its middle: the design
        // gets the extra width (wideX) and places its parts by it
        wideX = 0;
        if (w / s > DW + 1) { wideX = w / s - DW; ox = 0; }
        E = wideX; H2 = wideX / 2;
        // in the settings preview the retro frame's rounded corners show: nothing outside them
        boolean clipCorners = preview && Theme.RETRO.equals(id);
        if (clipCorners) {
            c.save();
            Path cp = new Path();
            cp.addRoundRect(new RectF(0, 0, w, h), 18 * s, 18 * s, Path.Direction.CW);
            c.clipPath(cp);
        }
        // the background fills the whole view
        drawBackdrop(c, w, h, ox, oy, s);
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(ox, oy);
        m.invert(inv);

        long now = SystemClock.uptimeMillis();
        if (scrollAt >= 0) {
            float k = Math.min(1f, (now - scrollAt) / 380f);
            scroll = scrollFrom + (scrollTo - scrollFrom) * ease.getInterpolation(k);
            if (k >= 1f) scrollAt = -1; else postInvalidateOnAnimation();
        }
        if (!swiping && scrollAt < 0) scroll = Math.max(0, Math.min(maxScroll(), scroll));

        hits.clear();
        Now n = now();
        switch (id) {
            case Theme.BASE: drawBase(c, n); break;
            case Theme.FUTURE_ID: drawFuture(c, n); break;
            case Theme.RETRO: drawRetro(c, n); break;
            case Theme.TUBES: drawTubes(c, n); break;
            case Theme.LCD: drawLcd(c, n); break;
            case Theme.TRANSISTOR: drawTransistor(c, n); break;
            case Theme.FLAP: drawFlapDrawn(c, n); break;   // the earlier board (as the transistor), as Daniel asked 18.12
            default: drawModern(c, n);
        }
        c.restore();
        if (Theme.RETRO.equals(id)) retroFrame(c, w, h, s);
        if (clipCorners) c.restore();
    }

    /** A thin brass frame round the whole screen, whatever its size. */
    private void retroFrame(Canvas c, float w, float h, float s) {
        float t = Math.max(6, 11 * s), rad = 18 * s;
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        // dark outer edge, the brass band (light from above), a dark inner line
        p.setStrokeWidth(t);
        p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFFF2D38A, 0xFFB9852E, 0xFF8A5F1E, 0xFFC99A45},
                new float[]{0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        r.set(t / 2, t / 2, w - t / 2, h - t / 2);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);
        p.setStrokeWidth(Math.max(1, 1.5f * s));
        p.setColor(0xCC2A1608);
        r.set(t, t, w - t, h - t);
        c.drawRoundRect(r, Math.max(2, rad - t), Math.max(2, rad - t), p);
        p.setColor(0x80FFF2C8);
        r.set(0.75f, 0.75f, w - 0.75f, h - 0.75f);
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void drawBackdrop(Canvas c, float w, float h, float ox, float oy, float s) {
        p.reset();
        p.setAntiAlias(true);
        if (Theme.RETRO.equals(id) && art("retro/wood") != null) {
            Bitmap wood = art("retro/wood");
            // the picture has small notches along its sides: leave 4% off each edge
            int cx0 = Math.round(wood.getWidth() * 0.04f), cy0 = Math.round(wood.getHeight() * 0.03f);
            Rect src = new Rect(cx0, cy0, wood.getWidth() - cx0, wood.getHeight() - cy0);
            float k = Math.max(w / src.width(), h / src.height());
            float ww = src.width() * k, wh = src.height() * k;
            // a deeper, calmer wood than the raw picture (less orange, less shine)
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(0.82f);
            float br = night ? 0.4f : 0.8f;
            ColorMatrix dim = new ColorMatrix();
            dim.setScale(br, br * 0.97f, br * 0.94f, 1);
            m.postConcat(dim);
            ap.reset();
            ap.setFilterBitmap(true);
            ap.setColorFilter(new ColorMatrixColorFilter(m));
            dr.set((w - ww) / 2, (h - wh) / 2, (w + ww) / 2, (h + wh) / 2);
            c.drawBitmap(wood, src, dr, ap);
            // darker towards the edges
            p.setShader(new RadialGradient(w / 2, h * 0.42f, Math.max(w, h) * 0.62f, new int[]{0, 0, night ? 0x8C000000 : 0x38000000},
                    new float[]{0f, night ? 0.45f : 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            return;
        }
        if (Theme.TUBES.equals(id) && art("tubes/tube") != null) {
            p.setShader(new RadialGradient(w / 2, h * 0.38f, Math.max(w, h) * 0.7f, 0xFF2C2018, 0xFF0E0A08, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            return;
        }
        if (Theme.TRANSISTOR.equals(id) && art("transistor/speaker") != null) {
            // the cream plastic case, over the whole screen (a little dimmer at night)
            p.setShader(new LinearGradient(0, 0, 0, h, night ? 0xFFB9B09E : 0xFFF2E9D6, night ? 0xFFA79C86 : 0xFFE3D6BA, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            p.setColor(0x08000000);
            for (float y = 0; y < h; y += 3) c.drawRect(0, y, w, y + 1, p);
            return;
        }
        if (Theme.LCD.equals(id) && art("lcd/screen") != null) {
            // black plastic, the same by day and by night
            p.setShader(new LinearGradient(0, 0, 0, h, 0xFF262626, 0xFF111111, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            return;
        }
        if (Theme.FLAP.equals(id) && false) {   // the earlier board has its own background
            p.setShader(new RadialGradient(w / 2, h * 0.32f, Math.max(w, h) * 0.7f, 0xFF2A2418, 0xFF0D0C0B, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            return;
        }
        if (Theme.RETRO.equals(id)) {
            p.setColor(P.wood);
            c.drawRect(0, 0, w, h, p);
            // wood grain: fine dark lines and wider light ones, slightly tilted
            c.save();
            c.translate(ox, oy);
            c.scale(s, s);
            float left = -ox / s, right = (w - ox) / s, top = -oy / s, bottom = (h - oy) / s;
            p.setColor(P.grainA);
            for (float x = left - 40; x < right + 40; x += 9) c.drawRect(x, top, x + 2, bottom, p);
            p.setColor(P.grainB);
            for (float x = left - 40; x < right + 40; x += 23) c.drawRect(x, top, x + 1, bottom, p);
            c.restore();
            return;
        }
        if (Theme.BASE.equals(id)) {
            p.setShader(new LinearGradient(0, 0, 0, h, P.bg0, P.bg1, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w / 2f, -h * 0.15f, Math.max(w, h) * 0.55f, night ? 0x552A4A7A : 0x99BCD4F5, 0, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            return;
        }
        if (Theme.FUTURE_ID.equals(id)) {
            p.setShader(new RadialGradient(w / 2f, oy + 0.34f * DH * s, Math.max(w, h) * 0.7f,
                    new int[]{P.bg0, mix(P.bg0, P.bg1, 0.6f), P.bg1}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, 0, 0, h, P.bg0, P.bg1, Shader.TileMode.CLAMP));
        }
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
    }

    // =================================================================== what to show
    /** Everything the screen says right now, worked out once a frame. */
    private static final class Now {
        Store.Station cur;
        String name = "", sub = "", freq = "", unit = "MHz";
        boolean guess, noConn, stereo, af, loc, am;
        String pill; Runnable pillTap, pillHold;
        int[] counter;
        int level;  // 0..4, reception of the playing frequency
        float meter;
    }

    private Now now() {
        Now n = new Now();
        Store.Station cur = ctl.currentStation();
        n.cur = cur;
        int f = shownFreq > 0 ? shownFreq : core.freq;
        if (dragPreview > 0) f = dragPreview;
        n.freq = f > 0 ? RadioCore.formatFreq(f) : "---";
        n.unit = f > 0 ? RadioCore.unit(f) : "MHz";
        n.am = core.isAm();
        n.stereo = (core.statusFlags & 0x10) != 0;
        n.loc = (core.statusFlags & 0x08) != 0;
        n.af = core.afOn();
        n.noConn = !core.connected;
        String label = cur != null ? cur.label() : (core.ps == null ? "" : core.ps.trim());
        if (n.noConn) n.name = "אין חיבור לרדיו";
        else if (label.isEmpty() && f > 0 && Seed.guess(f) != null) { n.name = Seed.guess(f); n.guess = true; }
        else n.name = label.isEmpty() ? (f > 0 ? RadioCore.formatFreq(f) : "---") : label;

        String status = ctl.status == null ? "" : ctl.status;
        n.counter = ctl.frequencyCounter();
        n.sub = !status.isEmpty() ? status : (core.rt == null ? "" : core.rt.trim());
        if (n.sub.isEmpty() && n.guess) n.sub = "כנראה · מהרשימה המובנית";
        if (n.noConn) {
            String k = Platform.kind(a);
            n.sub = Platform.TOPWAY.equals(k) || Platform.JANCAR.equals(k) || k.startsWith(Platform.FYT) ? "" : "סוג המכשיר: " + k + " · עדיין לא נתמך. הגדרות ← מתקדם ← אבחון";
        }
        String weak = ctl.weakOfferText();
        if (!n.noConn && weak != null) {
            n.pill = weak; n.pillTap = ctl::acceptWeak; n.pillHold = ctl::dismissWeak;
        } else if (!n.noConn && ctl.newAreaOffer != null && !ctl.scanning) {
            n.pill = "אזור חדש · לסרוק?"; n.pillTap = a::confirmScan; n.pillHold = ctl::dismissNewArea;
        } else if (!n.noConn && ctl.offerJoin()) {
            String g = Seed.guess(f);
            n.pill = g != null ? "כנראה " + g + " · לחבר?" : "אין שם · איזו תחנה?";
            n.pillTap = a::joinUnnamed; n.pillHold = ctl::dismissJoin;
        } else if (!n.noConn && cur == null && f > 0) {
            n.pill = "+  שמירה ברשימה"; n.pillTap = this::saveToFirstEmpty; n.pillHold = null;
        }
        Store.Freq fr = cur == null ? null : cur.find(core.freq);
        n.level = fr == null ? (core.pi != 0 ? 2 : (n.stereo ? 2 : 0)) : Math.round(Store.bars(fr) * 4 / 5f);
        float q = fr == null ? (core.pi != 0 ? 0.5f : 0.15f) : Store.bars(fr) / 5f;
        if (n.stereo) q = Math.max(q, 0.8f);
        n.meter = q;
        return n;
    }

    private void saveToFirstEmpty() {
        Store.PresetList list = store.active();
        int slot = list.firstEmpty();
        Store.Station st = ctl.saveCurrentTo(slot);
        if (st != null) android.widget.Toast.makeText(a, "נשמר בכפתור " + (slot + 1), android.widget.Toast.LENGTH_SHORT).show();
        render();
    }

    private void nameTap() {
        if (!core.connected) { a.startActivity(new android.content.Intent(a, DiagActivity.class)); return; }
        int[] fc = ctl.frequencyCounter();
        if (fc != null) ctl.nextFrequencyOfCurrent();
        else if (ctl.currentStation() == null && (core.ps == null || core.ps.isEmpty())) a.askFrequency();
    }

    private void scanTap() {
        if (ctl.scanning) ctl.cancelAll(); else a.confirmScan();
    }

    // =================================================================== pictures (GPT parts)
    /** Pictures of the themes made from real parts (assets/retro, assets/transistor), decoded once. */
    private static final java.util.Map<String, Bitmap> ART = new java.util.HashMap<>();
    private final Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect sr = new Rect();
    private final RectF dr = new RectF();

    private Bitmap art(String name) {
        Bitmap b = ART.get(name);
        if (b != null || ART.containsKey(name)) return b;
        try (java.io.InputStream in = getContext().getAssets().open(name + ".webp")) {
            b = BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            RadioCore.get().log("theme picture " + name + ": " + e);
        }
        ART.put(name, b);
        return b;
    }

    /** The paint for pictures: k < 1 darkens (night), alpha a. */
    private Paint artPaint(float k, float a) {
        ap.reset();
        ap.setAntiAlias(true);
        ap.setFilterBitmap(true);
        if (k != 1f) {
            ColorMatrix m = new ColorMatrix();
            m.setScale(k, k, k, 1);
            ap.setColorFilter(new ColorMatrixColorFilter(m));
        }
        ap.setAlpha(Math.round(255 * Math.max(0, Math.min(1, a))));
        return ap;
    }

    /** A picture stretched over a box, its corners ({@code s} picture pixels) kept at {@code bw} design units. */
    private final android.util.LruCache<String, Bitmap> nineCache = new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap v) { return v.getByteCount(); }
    };

    /**
     * A picture stretched keeping its corners. The nine pieces are put together once, on whole
     * screen pixels, in a picture of their own, and that is drawn: drawn one by one on the scaled
     * screen they left hairline seams, a grid of thin lines across every key.
     */
    private void nine(Canvas c, Bitmap b, int s, float l, float t, float rr, float bt, float bw, boolean fill, Paint paint) {
        if (b == null) return;
        int W = b.getWidth(), H = b.getHeight();
        bw = Math.min(bw, Math.min((rr - l) / 2f, (bt - t) / 2f));
        float sc = Math.max(0.5f, scale);
        int pw = Math.round((rr - l) * sc), ph = Math.round((bt - t) * sc);
        if (pw < 2 || ph < 2) return;
        int bp = Math.max(1, Math.round(bw * sc));
        String key = System.identityHashCode(b) + ":" + s + ":" + pw + "x" + ph + ":" + bp + (fill ? "f" : "o");
        Bitmap out = nineCache.get(key);
        if (out == null) {
            out = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
            Canvas oc = new Canvas(out);
            Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG);
            int[] sx = {0, s, W - s, W}, sy = {0, s, H - s, H};
            int[] dx = {0, bp, pw - bp, pw}, dy = {0, bp, ph - bp, ph};
            android.graphics.Rect si = new android.graphics.Rect(), di = new android.graphics.Rect();
            for (int i = 0; i < 3; i++)
                for (int j = 0; j < 3; j++) {
                    if (!fill && i == 1 && j == 1) continue;
                    if (dx[i + 1] <= dx[i] || dy[j + 1] <= dy[j]) continue;
                    si.set(sx[i], sy[j], sx[i + 1], sy[j + 1]);
                    di.set(dx[i], dy[j], dx[i + 1], dy[j + 1]);
                    oc.drawBitmap(b, si, di, fp);
                }
            nineCache.put(key, out);
        }
        dr.set(l, t, rr, bt);
        c.drawBitmap(out, null, dr, paint);
    }

    private void pic(Canvas c, Bitmap b, float l, float t, float rr, float bt, Paint paint) {
        if (b == null) return;
        dr.set(l, t, rr, bt);
        c.drawBitmap(b, null, dr, paint);
    }

    /** The finger is down on this box (not dragging or swiping): draw it pressed. */
    private boolean pressedOn(RectF b) {
        return pressing && b.contains(downX, downY);
    }

    // =================================================================== shared pieces
    /** One rounded box. */
    private void box(Canvas c, float l, float t, float rr, float b, float rad, int fill) {
        if (Color.alpha(fill) == 0) return;
        p.reset();
        p.setAntiAlias(true);
        p.setColor(fill);
        r.set(l, t, rr, b);
        c.drawRoundRect(r, rad, rad, p);
    }

    private void boxV(Canvas c, float l, float t, float rr, float b, float rad, int top, int bottom) {
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, t, 0, b, top, bottom, Shader.TileMode.CLAMP));
        r.set(l, t, rr, b);
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);
    }

    private void line(Canvas c, float l, float t, float rr, float b, float rad, int color, float width) {
        if (Color.alpha(color) == 0 || width <= 0) return;
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        r.set(l + width / 2, t + width / 2, rr - width / 2, b - width / 2);
        c.drawRoundRect(r, Math.max(0, rad - width / 2), Math.max(0, rad - width / 2), p);
        p.setStyle(Paint.Style.FILL);
    }

    private void dashed(Canvas c, float l, float t, float rr, float b, float rad, int color, float width) {
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        p.setPathEffect(new android.graphics.DashPathEffect(new float[]{8, 6}, 0));
        r.set(l + width / 2, t + width / 2, rr - width / 2, b - width / 2);
        c.drawRoundRect(r, rad, rad, p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
    }

    /** A soft glow around a box (drawn under it). */
    private void glow(Canvas c, float l, float t, float rr, float b, float rad, int color, float blur) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(alpha(color, 0.01f));
        p.setShadowLayer(blur, 0, 0, color);
        r.set(l, t, rr, b);
        c.drawRoundRect(r, rad, rad, p);
        p.clearShadowLayer();
    }

    private void blob(Canvas c, float cx, float cy, float rx, float ry, int color) {
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new RadialGradient(0, 0, 1, new int[]{color, alpha(color, 0)}, null, Shader.TileMode.CLAMP));
        c.save();
        c.translate(cx, cy);
        c.scale(rx, ry);
        c.drawCircle(0, 0, 1, p);
        c.restore();
        p.setShader(null);
    }

    private float text(Canvas c, String s, float x, float y, float size, Typeface f, int color, Paint.Align al) {
        if (s == null || s.isEmpty()) return 0;
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(al);
        tp.setLetterSpacing(0);
        c.drawText(s, x, y, tp);
        return tp.measureText(s);
    }

    /** Text cut to fit {@code max} design units. */
    private float textFit(Canvas c, String s, float x, float y, float size, Typeface f, int color, Paint.Align al, float max) {
        if (s == null || s.isEmpty()) return 0;
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setLetterSpacing(0);
        String t = TextUtils.ellipsize(s, tp, max, TextUtils.TruncateAt.END).toString();
        return text(c, t, x, y, size, f, color, al);
    }

    /** The largest size up to {@code size} at which {@code s} fits in {@code max}. */
    private float fitSize(String s, float size, Typeface f, float max) {
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setLetterSpacing(0);
        float w = tp.measureText(s);
        return w <= max || w <= 0 ? size : Math.max(size * 0.45f, size * max / w);
    }

    private float measure(String s, float size, Typeface f) {
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setLetterSpacing(0);
        return tp.measureText(s);
    }

    static final int GEAR = 0, LIST = 1, SCAN = 2, STOP = 3, SEEK_L = 4, SEEK_R = 5, STEP_L = 6, STEP_R = 7, STEREO = 8;

    /** Line icons on a 24-unit grid, centred at cx, cy. */
    private void icon(Canvas c, int kind, float cx, float cy, float size, int color, float sw) {
        float k = size / 24f;
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(sw * k);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        c.save();
        c.translate(cx - 12 * k, cy - 12 * k);
        c.scale(k, k);
        p.setStrokeWidth(sw);
        path.reset();
        switch (kind) {
            case GEAR: {
                // a cog: eight flat teeth round a ring (not rays, which read as a sun)
                c.drawCircle(12, 12, 3.2f, p);
                int teeth = 8;
                for (int i = 0; i < teeth * 2; i++) {
                    double a0 = Math.PI * 2 * i / (teeth * 2) - Math.PI / 2;
                    double a1 = Math.PI * 2 * (i + 1) / (teeth * 2) - Math.PI / 2;
                    float rr = i % 2 == 0 ? 10f : 7.6f;
                    float x0 = 12 + (float) Math.cos(a0) * rr, y0 = 12 + (float) Math.sin(a0) * rr;
                    float x1 = 12 + (float) Math.cos(a1) * rr, y1 = 12 + (float) Math.sin(a1) * rr;
                    if (i == 0) path.moveTo(x0, y0); else path.lineTo(x0, y0);
                    path.lineTo(x1, y1);
                }
                path.close();
                c.drawPath(path, p);
                break;
            }
            case LIST:
                path.moveTo(9, 6); path.lineTo(20, 6); path.moveTo(9, 12); path.lineTo(20, 12); path.moveTo(9, 18); path.lineTo(20, 18);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(4.5f, 6, 1.3f, p); c.drawCircle(4.5f, 12, 1.3f, p); c.drawCircle(4.5f, 18, 1.3f, p);
                break;
            case SCAN:
                r.set(6, 6, 18, 18);
                c.drawArc(r, -45, 90, false, p); c.drawArc(r, 135, 90, false, p);
                r.set(1.5f, 1.5f, 22.5f, 22.5f);
                c.drawArc(r, -45, 90, false, p); c.drawArc(r, 135, 90, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 12, 2, p);
                break;
            case STOP:
                p.setStyle(Paint.Style.FILL);
                r.set(7, 7, 17, 17);
                c.drawRoundRect(r, 1.5f, 1.5f, p);
                break;
            case SEEK_L:
                path.moveTo(12, 6); path.lineTo(6, 12); path.lineTo(12, 18); path.moveTo(19, 6); path.lineTo(13, 12); path.lineTo(19, 18);
                c.drawPath(path, p);
                break;
            case SEEK_R:
                path.moveTo(12, 6); path.lineTo(18, 12); path.lineTo(12, 18); path.moveTo(5, 6); path.lineTo(11, 12); path.lineTo(5, 18);
                c.drawPath(path, p);
                break;
            case STEP_L:
                path.moveTo(15, 6); path.lineTo(9, 12); path.lineTo(15, 18);
                c.drawPath(path, p);
                break;
            case STEP_R:
                path.moveTo(9, 6); path.lineTo(15, 12); path.lineTo(9, 18);
                c.drawPath(path, p);
                break;
            default:
                c.drawCircle(8, 12, 5, p); c.drawCircle(16, 12, 5, p);
        }
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    /** Four rising bars, right edge at x, bottom at y. */
    private void bars(Canvas c, float x, float y, int level, int on, int off, float h) {
        float w = 4, g = 3;
        float l = x - 4 * w - 3 * g;
        for (int i = 0; i < 4; i++) {
            float bh = 5 + i * (h - 5) / 3f;
            box(c, l + i * (w + g), y - bh, l + i * (w + g) + w, y, 1, i < level ? on : off);
        }
    }

    private void add(float l, float t, float rr, float b, Runnable tap, Runnable hold) {
        if (preview) return;
        hits.add(new Hit(new RectF(l, t, rr, b), tap, hold));
    }

    /** "+2" chip. */
    private void badge(Canvas c, float l, float t, int more, int bg, int ink, Typeface f) {
        if (more <= 0) return;
        String s = "+" + more;
        float w = measure(s, 14, f) + 16;
        box(c, l, t, l + w, t + 24, 12, bg);
        text(c, s, l + w / 2, t + 17, 14, f, ink, Paint.Align.CENTER);
    }

    // ------------------------------------------------------------------- the top tools
    interface ToolLook { void face(Canvas c, RectF b, boolean warn); }

    /** Settings · stations · scan, left to right from x; returns the right edge. */
    private float tools(Canvas c, float x, float y, float h, float size, Typeface f, int ink, int iconColor, float pad, ToolLook look) {
        String[] labels = {"הגדרות", "תחנות", ctl.scanning ? "עצור" : "סריקה"};
        int[] kinds = {GEAR, LIST, ctl.scanning ? STOP : SCAN};
        Runnable[] runs = {a::showSettings, a::showDirectory, this::scanTap};
        boolean words = store.iconLabels;
        for (int i = 0; i < 3; i++) {
            float tw = words ? measure(labels[i], size, f) : 0;
            float w = words ? pad + 22 + 9 + tw + pad : h;
            RectF b = new RectF(x, y, x + w, y + h);
            boolean warn = i == 2 && ctl.scanning;
            look.face(c, b, warn);
            int ic = warn ? 0xFFFFAA3C : iconColor;
            if (words) {
                icon(c, kinds[i], b.right - pad - 11, b.centerY(), 22, ic, 2);
                text(c, labels[i], b.right - pad - 22 - 9, b.centerY() + size * 0.36f, size, f, warn ? 0xFFFFAA3C : ink, Paint.Align.RIGHT);
            } else icon(c, kinds[i], b.centerX(), b.centerY(), 22, ic, 2);
            add(b.left - 4, b.top - 6, b.right + 4, b.bottom + 6, runs[i], null);
            x = b.right + 10;
        }
        return x;
    }

    // ------------------------------------------------------------------- lists
    interface TabLook { void face(Canvas c, RectF b, boolean on); }

    /** How wide the lists and their "+" are: a panel behind them is only as long as this. */
    private float listsContent(float size, float pad, float h, Typeface on, Typeface off) {
        float content = 0;
        for (int i = 0; i < store.lists.size(); i++)
            content += measure(store.lists.get(i).label(), size, i == store.activeList ? on : off) + 2 * pad + 8;
        return content + h;
    }

    /** The lists from the right edge leftwards, then "+"; scrolls sideways when they do not fit. */
    private void lists(Canvas c, float left, float right, float y, float h, float size, float pad, Typeface on, Typeface off,
                       int inkOn, int inkOff, TabLook look, TabLook plus) {
        float content = 0;
        for (int i = 0; i < store.lists.size(); i++)
            content += measure(store.lists.get(i).label(), size, i == store.activeList ? on : off) + 2 * pad + 8;
        content += h;
        float width = right - left;
        listMax = Math.max(0, content - width);
        listScroll = Math.max(0, Math.min(listMax, listScroll));
        listRect.set(left, y - 6, right, y + h + 6);
        c.save();
        c.clipRect(left - 2, y - 14, right + 14, y + h + 14);
        float x = right + listScroll;
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean isOn = i == store.activeList;
            String name = store.lists.get(i).label();
            float w = measure(name, size, isOn ? on : off) + 2 * pad;
            RectF b = new RectF(x - w, y, x, y + h);
            if (b.right > left && b.left < right + 4) {
                look.face(c, b, isOn);
                text(c, name, b.centerX(), b.centerY() + size * 0.36f, size, isOn ? on : off, isOn ? inkOn : inkOff, Paint.Align.CENTER);
                if (b.left >= left - 20) add(b.left, b.top, b.right, b.bottom, () -> {
                    store.activeList = idx;
                    store.save();
                    scroll = 0;
                    scrollAt = -1;
                    render();
                }, () -> a.listMenu(idx));
            }
            x -= w + 8;
        }
        RectF pb = new RectF(x - h, y, x, y + h);
        if (pb.right > left) {
            plus.face(c, pb, false);
            text(c, "+", pb.centerX(), pb.centerY() + 9, 26, heebo3, inkOff, Paint.Align.CENTER);
            add(pb.left, pb.top, pb.right, pb.bottom, a::addList, null);
        }
        c.restore();
    }

    // ------------------------------------------------------------------- the scale
    /**
     * A tuning scale in {@code b}: ticks every 0.5 MHz (or 9 kHz), numbers every 2 MHz, the playing
     * frequency under the needle in the middle. Drag to tune, tap to bring a point to the needle.
     */
    private void ruler(Canvas c, RectF b, float pxPerMhz, int tick, int minor, int label, Typeface f, float labelSize,
                       int needle, int needleGlow, int dots) {
        rulerRect.set(b);
        boolean am = core.isAm();
        ppr = am ? 0.6f : pxPerMhz / 100f;
        int center = dragPreview > 0 ? dragPreview : (shownFreq > 0 ? shownFreq : (am ? 1053 : 9750));
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        int step = am ? 9 : 50, mid = am ? 45 : 100, lab = am ? 180 : 200;
        float cx = b.centerX(), base = b.bottom - 22;
        c.save();
        c.clipRect(b.left - 24, b.top - 4, b.right + 24, b.bottom + 4);
        int first = (int) ((center - (cx - b.left) / ppr) / step) * step;
        for (int raw = Math.max(min - (min % step), first); raw <= max; raw += step) {
            float x = cx + (raw - center) * ppr;
            if (x < b.left - 2) continue;
            if (x > b.right + 2) break;
            boolean major = raw % mid == 0;
            box(c, x - (major ? 1 : 0.5f), base - (major ? 14 : 7), x + (major ? 1 : 0.5f), base, 0, major ? tick : minor);
            if (raw % lab == 0)
                text(c, am ? String.valueOf(raw) : String.valueOf(raw / 100), x, b.bottom - 2, labelSize, f, label, Paint.Align.CENTER);
        }
        // saved stations: small dots over the ticks
        if (Color.alpha(dots) > 0) {
            for (Store.Station st : store.stations.values())
                for (Store.Freq fr : st.freqs) {
                    if (RadioCore.isFmRaw(fr.raw) == am) continue;
                    float x = cx + (fr.raw - center) * ppr;
                    if (x >= b.left && x <= b.right) {
                        p.reset(); p.setAntiAlias(true); p.setColor(dots);
                        c.drawCircle(x, base - 22, 3, p);
                    }
                }
        }
        c.restore();
        // needle
        p.reset();
        p.setAntiAlias(true);
        if (Color.alpha(needleGlow) > 0) p.setShadowLayer(10, 0, 0, needleGlow);
        p.setColor(needle);
        r.set(cx - 1.5f, b.top + 2, cx + 1.5f, base + 4);
        c.drawRoundRect(r, 1.5f, 1.5f, p);
        p.clearShadowLayer();
    }

    private void posbar(Canvas c, float x, float y, float w, int track, int thumb) {
        float max = maxScroll();
        if (max <= 0) return;
        box(c, x, y, x + w, y + 4, 2, track);
        int n = columns();
        float tw = Math.max(36, w * cols / (float) Math.max(cols, n));
        float pos = Math.max(0, Math.min(1, scroll / max));
        float tx = x + (w - tw) * (1 - pos);   // RTL: the first buttons are on the right
        box(c, tx, y, tx + tw, y + 4, 2, thumb);
    }

    // ------------------------------------------------------------------- the strip of buttons
    interface KeyLook {
        /** Draw one button; st == null is an empty slot. */
        void key(Canvas c, RectF b, int slot, Store.Station st, boolean on, boolean manual, int more, int level, String freq);
    }

    private int buttons() { return Math.min(MAX_SLOTS, Math.max(cols * rows, store.active().size() + 1)); }

    private int columns() {
        int n = buttons();
        if (rows == 1) return n;
        int pages = (n + cols * rows - 1) / (cols * rows);
        return pages * cols;
    }

    private float pitch() { return keyW + gap; }

    /** One row: scroll by a button; two rows: by a whole screen of buttons. */
    private float snapUnit() { return rows == 1 ? pitch() : cols * pitch(); }

    private float maxScroll() { return Math.max(0, (columns() - cols) * pitch()); }

    private void strip(Canvas c, RectF b, int cols, int rows, float gap, Now n, KeyLook look) {
        this.cols = cols;
        this.rows = rows;
        this.gap = gap;
        stripRect.set(b);
        keyW = (b.width() - (cols - 1) * gap) / cols;
        keyH = (b.height() - (rows - 1) * gap) / rows;
        Store.PresetList list = store.active();
        int count = buttons();
        float pitch = pitch();
        c.save();
        // only whole keys show: nothing of the next ones peeks in at the sides (all themes)
        float side = 2;
        c.clipRect(b.left - side, b.top - 30, b.right + side, b.bottom + 30);
        for (int slot = 0; slot < count; slot++) {
            int col, row;
            if (rows == 1) { col = slot; row = 0; }
            else {
                int per = cols * rows, page = slot / per, j = slot % per;
                row = j / cols;
                col = page * cols + j % cols;
            }
            float x = b.right - keyW - col * pitch + scroll;
            if (x > b.right + 40 || x + keyW < b.left - 40) continue;
            float y = b.top + row * (keyH + gap);
            RectF k = new RectF(x, y, x + keyW, y + keyH);
            String sid = list.get(slot);
            final Store.Station st = sid == null ? null : store.stations.get(sid);
            boolean isCur = st != null && n.cur != null && st.id.equals(n.cur.id);
            boolean chosen = isCur && st.id.equals(chosenId);
            int raw = st == null ? 0 : (isCur && core.freq > 0 ? core.freq : st.bestFreq());
            Store.Freq fr = st == null ? null : st.find(raw);
            int level = fr == null ? 0 : Math.round(Store.bars(fr) * 4 / 5f);
            look.key(c, k, slot, st, chosen, isCur && !chosen,
                    st == null ? 0 : st.candidates().size() - 1, level, st == null ? "" : RadioCore.formatFreq(raw));
            if (x + keyW < b.left || x > b.right) continue;
            final int sl = slot;
            final boolean playing = isCur;
            add(Math.max(b.left, x), y, Math.min(b.right, x + keyW), y + keyH, () -> {
                if (st != null) { chosenId = st.id; ctl.playSlot(sl); }
                else if (core.freq > 0) { ctl.saveCurrentTo(sl); render(); }
                else a.slotMenu(sl, null);
            }, () -> {
                if (core.freq > 0 && !playing && st != null) a.confirmReplace(sl, st);
                else if (core.freq > 0 && !playing) { ctl.saveCurrentTo(sl); render(); }
                else a.slotMenu(sl, st);
            });
        }
        c.restore();
    }

    private void revealPlaying() {
        Store.PresetList list = store.active();
        int j = -1;
        for (int i = 0; i < list.size(); i++) if (playingId.equals(list.get(i))) { j = i; break; }
        if (j < 0) return;
        int col = rows == 1 ? j : (j / (cols * rows)) * cols + (j % (cols * rows)) % cols;
        float pitch = pitch();
        float t = scrollAt >= 0 ? scrollTo : scroll;
        int first = Math.round(t / pitch);
        if (col < first) scrollToPos(rows == 1 ? col * pitch : (col / cols) * cols * pitch);
        else if (col > first + cols - 1) scrollToPos(rows == 1 ? (col - cols + 1) * pitch : (col / cols) * cols * pitch);
    }

    private void scrollToPos(float to) {
        to = Math.max(0, Math.min(maxScroll(), to));
        scrollFrom = scroll;
        scrollTo = to;
        scrollAt = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------- "more frequencies"
    /**
     * The same control in every theme: a pill with an arrow, the words and one dot per frequency
     * (the playing one filled). Tap: the station's next frequency; hold: its list of frequencies.
     * x is the pill's centre, left or right edge as {@code al} says. Returns the pill.
     */
    private RectF moreFreq(Canvas c, float x, float cy, Paint.Align al, Now n, Typeface f, int fill, int line, int ink) {
        if (n.counter == null || n.counter[1] < 2) return null;
        String word = "עוד תדר";
        float ts = 18, dots = n.counter[1] * 16, w = 22 + 26 + measure(word, ts, f) + 14 + dots + 18, h = 44;
        float l = al == Paint.Align.CENTER ? x - w / 2 : (al == Paint.Align.RIGHT ? x - w : x);
        RectF b = new RectF(l, cy - h / 2, l + w, cy + h / 2);
        boolean down = pressedOn(b);
        box(c, b.left, b.top + (down ? 2 : 0), b.right, b.bottom + (down ? 2 : 0), h / 2, fill);
        if (Color.alpha(line) > 0) line(c, b.left, b.top + (down ? 2 : 0), b.right, b.bottom + (down ? 2 : 0), h / 2, line, 1.5f);
        float yy = b.centerY() + (down ? 2 : 0);
        // RTL: arrow on the right, then the words, then the dots
        p.reset(); p.setAntiAlias(true); p.setColor(ink); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        float ax = b.right - 22;
        path.reset();
        path.moveTo(ax - 2, yy - 7); path.lineTo(ax - 9, yy); path.lineTo(ax - 2, yy + 7);
        path.moveTo(ax - 9, yy); path.lineTo(ax + 4, yy);
        c.drawPath(path, p);
        float tx = b.right - 22 - 26;
        float tw = text(c, word, tx, yy + ts * 0.36f, ts, f, ink, Paint.Align.RIGHT);
        float dx = tx - tw - 14 - 6;
        for (int i = 0; i < n.counter[1]; i++) {
            boolean on = i == Math.max(1, n.counter[0]) - 1;
            p.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            c.drawCircle(dx, yy, on ? 6 : 5, p);
            dx -= 16;
        }
        p.setStyle(Paint.Style.FILL);
        add(b.left - 10, b.top - 10, b.right + 10, b.bottom + 10, ctl::nextFrequencyOfCurrent, a::showFrequencies);
        return b;
    }

    // ------------------------------------------------------------------- a suggestion pill
    private RectF pill(Canvas c, float cx, float cy, Now n, float size, Typeface f, int fill, int stroke, int ink, float rad, Paint.Align al) {
        float w = measure(n.pill, size, f) + 44;
        float h = size + 20;
        float l = al == Paint.Align.CENTER ? cx - w / 2 : (al == Paint.Align.RIGHT ? cx - w : cx);
        RectF b = new RectF(l, cy - h / 2, l + w, cy + h / 2);
        box(c, b.left, b.top, b.right, b.bottom, rad, fill);
        line(c, b.left, b.top, b.right, b.bottom, rad, stroke, 1.5f);
        text(c, n.pill, b.centerX(), b.centerY() + size * 0.36f, size, f, ink, Paint.Align.CENTER);
        add(b.left, b.top, b.right, b.bottom, n.pillTap, n.pillHold);
        return b;
    }

    // =================================================================== A · חדיש
    private void drawModern(Canvas c, Now n) {
        // top: tools and status on the left, lists on the right
        float x = tools(c, 32, 26, 52, 17, heebo5, P.chipInk, P.chipInk, 18, (cv, b, warn) -> {
            if (P.keyShadow != 0) glow(cv, b.left, b.top + 2, b.right, b.bottom + 2, 14, P.keyShadow, 6);
            box(cv, b.left, b.top, b.right, b.bottom, 14, P.chip);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 14, 0xFFFFAA3C, 1.5f);
        });
        x = statusChips(c, x, 34, 36, n);
        float right = 1248 + E, left = Math.max(x + 24, 600);
        left = Math.max(left, right - listsContent(18, 22, 44, heebo7, heebo5) - 14);
        // the lists sit on one panel, as long as they are (more scroll inside it)
        box(c, left, 24, right, 80, 16, P.chip);
        lists(c, left + 6, right - 6, 30, 44, 18, 22, heebo7, heebo5, P.chipOnInk, P.dim,
                (cv, b, on) -> { if (on) box(cv, b.left, b.top, b.right, b.bottom, 12, P.chipOn); },
                (cv, b, on) -> { });

        // middle: seek / step on both sides, the name, the frequency, the text
        sides(c, 32, 1136 + E, 145, 112, 104, 14, (cv, b, kind, label) -> {
            if (P.keyShadow != 0) glow(cv, b.left, b.top + 2, b.right, b.bottom + 2, 22, P.keyShadow, 6);
            box(cv, b.left, b.top, b.right, b.bottom, 22, P.chip);
            icon(cv, kind, b.centerX(), b.centerY() - 10, kind == SEEK_L || kind == SEEK_R ? 36 : 30, P.ink, 2.2f);
            text(cv, label, b.centerX(), b.bottom - 16, 14, heebo4, P.dim, Paint.Align.CENTER);
        });
        float nameSize = fitSize(n.name, n.noConn ? 64 : 104, heebo8, 900);
        int nameInk = n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink);
        text(c, n.name, 640 + H2, 244, nameSize, heebo8, nameInk, Paint.Align.CENTER);
        add(640 + H2 - 450, 140, 640 + H2 + 450, 260, this::nameTap, a::showFrequencies);
        float fw = measure(n.freq, 48, heebo3);
        float uw = measure(n.unit, 20, heebo4);
        float fx = 640 + H2 - (fw + 10 + uw) / 2;
        text(c, n.freq, fx, 308, 48, heebo3, P.acc, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 10, 308, 20, heebo4, P.dim, Paint.Align.LEFT);
        add(fx - 10, 262, fx + fw + uw + 20, 318, a::askFrequency, null);
        if (n.pill != null) pill(c, 640 + H2, 350, n, 19, heebo5, alpha(P.chip, 1f), alpha(P.acc, 0.6f), P.ink, 14, Paint.Align.CENTER);
        else textFit(c, n.sub, 640 + H2, 352, 21, heebo4, P.dim, Paint.Align.CENTER, n.counter != null && n.counter[1] > 1 ? 560 : 860);
        moreFreq(c, 40, 345, Paint.Align.LEFT, n, heebo7, P.chip, alpha(P.acc, 0.5f), P.acc);

        ruler(c, new RectF(240, 430, 1040 + E, 488), 34, P.tick, P.minor, P.dim, heebo4, 15, P.acc, 0, P.acc);

        strip(c, new RectF(32, 504, 1248 + E, 636), 5 + (int) (E / 240), 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 18, alpha(P.dim, 0.45f), 1.5f); text(cv, "+", b.centerX(), b.centerY() + 14, 40, heebo3, alpha(P.dim, 0.7f), Paint.Align.CENTER); return; }
            if (P.keyShadow != 0) glow(cv, b.left, b.top + 2, b.right, b.bottom + 2, 18, P.keyShadow, 8);
            box(cv, b.left, b.top, b.right, b.bottom, 18, on ? P.keyOn : P.key);
            if (on) line(cv, b.left, b.top, b.right, b.bottom, 18, P.acc, 2);
            else if (manual) line(cv, b.left, b.top, b.right, b.bottom, 18, P.manual, 1.5f);
            badge(cv, b.left + 12, b.top + 10, more, P.badge, P.badgeInk, heebo7);
            textFit(cv, st.label(), b.centerX(), b.centerY() + 2, 27, heebo7, P.ink, Paint.Align.CENTER, b.width() - 24);
            float tw = measure(freq, 18, heebo4);
            float gx = b.centerX() + (tw + 10 + 25) / 2;
            text(cv, freq, gx, b.centerY() + 36, 18, heebo4, on ? P.acc : P.dim, Paint.Align.RIGHT);
            bars(cv, gx - tw - 10, b.centerY() + 36, level, on ? P.acc : P.dim, P.barOff, 14);
        });
        posbar(c, 490 + H2, 664, 300, P.track, P.acc);
    }

    // =================================================================== A · בסיס
    /** A soft surface: shadow, fill (top to bottom), hairline, and a light line along the top edge. */
    private void surface(Canvas c, RectF b, float rad, int top, int bottom, boolean shadow) {
        if (shadow && Color.alpha(P.keyShadow) > 0) {
            p.reset();
            p.setAntiAlias(true);
            p.setColor(bottom);
            p.setShadowLayer(14, 0, 6, P.keyShadow);
            c.drawRoundRect(b, rad, rad, p);
            p.clearShadowLayer();
        }
        boxV(c, b.left, b.top, b.right, b.bottom, rad, top, bottom);
        line(c, b.left, b.top, b.right, b.bottom, rad, P.chipLine, 1.5f);
        // the top light: a thin bright arc just inside the upper edge
        c.save();
        c.clipRect(b.left, b.top, b.right, b.top + rad * 0.6f);
        line(c, b.left + 1, b.top + 1, b.right - 1, b.bottom, rad - 1, P.glass, 1.2f);
        c.restore();
    }

    /** A round control: an outer ring, a raised inner disc, the icon. */
    private void roundKey(Canvas c, float cx, float cy, float d, int kind) {
        float R = d / 2;
        p.reset();
        p.setAntiAlias(true);
        p.setColor(P.bg1);
        c.drawCircle(cx, cy, R, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(P.chipLine);
        c.drawCircle(cx, cy, R - 0.75f, p);
        p.setStyle(Paint.Style.FILL);
        r.set(cx - R + 6, cy - R + 6, cx + R - 6, cy + R - 6);
        surface(c, r, R - 6, P.chipOn, P.key, true);
        icon(c, kind, cx, cy, d * 0.4f, P.ink, 2.2f);
    }

    private void drawBase(Canvas c, Now n) {
        // top: tools on the left (square), the lists as one selector on the right
        float tEnd = tools(c, 32, 24, 56, 17, rubik6, P.ink, P.ink, 18, (cv, b, warn) -> {
            surface(cv, b, 16, P.chipOn, P.key, true);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 16, 0xFFFFAA3C, 1.5f);
        });
        float right = 1248 + E, left = Math.max(600 + E, right - listsContent(19, 24, 48, rubik6, rubik4) - 10);
        RectF seg = new RectF(left, 24, right, 80);
        box(c, seg.left, seg.top, seg.right, seg.bottom, 16, P.key);
        line(c, seg.left, seg.top, seg.right, seg.bottom, 16, P.chipLine, 1.5f);
        lists(c, left + 4, right - 4, 28, 48, 19, 24, rubik6, rubik4, P.ink, P.dim,
                (cv, b, on) -> { if (on) surface(cv, b, 12, P.chipOn, P.chipOn, true); },
                (cv, b, on) -> box(cv, b.right + 1, b.top + 12, b.right + 2, b.bottom - 12, 0, P.lampOff));

        // STEREO · AF beside the tools, quiet
        float sx = tEnd + 18;
        float stw = text(c, "STEREO", sx, 60, 15, rubik6, n.stereo ? P.acc : P.lampOff, Paint.Align.LEFT);
        float afx = sx + stw + 18;
        float afw2 = text(c, "AF", afx, 60, 15, rubik6, n.af ? P.acc : P.lampOff, Paint.Align.LEFT);
        add(afx - 8, 30, afx + afw2 + 8, 80, () -> ctl.setAfWanted(!core.afOn()), null);

        // the station in the middle: the name, the big number, the dots of its frequencies, its text
        final float CX = 640 + H2;
        int nameInk = n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink);
        float nameSize = fitSize(n.name, 38, rubik6, 900);
        text(c, n.name, CX, 146, nameSize, rubik6, nameInk, Paint.Align.CENTER);
        add(CX - 450, 108, CX + 450, 158, this::nameTap, a::showFrequencies);
        float fw = measure(n.freq, 124, rubik4), uw = measure(n.unit, 26, rubik4);
        float fx = CX - (fw + 12 + uw) / 2;
        text(c, n.freq, fx, 270, 124, rubik4, P.ink, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 12, 270, 26, rubik4, P.dim, Paint.Align.LEFT);
        // a quiet keypad mark: the number can be tapped to type a frequency
        p.reset();
        p.setAntiAlias(true);
        p.setColor(P.lampOff);
        for (int rr = 0; rr < 3; rr++) for (int q = 0; q < 3; q++) c.drawCircle(fx + fw + 14 + q * 8, 196 + rr * 8, 2.2f, p);
        add(fx - 10, 162, fx + fw + uw + 30, 280, a::askFrequency, null);
        float ly = 300;
        if (n.counter != null && n.counter[1] > 1) {
            moreFreq(c, CX, ly + 4, Paint.Align.CENTER, n, rubik6, P.chipOn, P.chipLine, P.acc);
            ly += 42;
        } else ly += 24;
        if (n.pill != null) pill(c, CX, ly - 6, n, 18, rubik6, P.chipOn, alpha(P.acc, 0.7f), P.ink, 14, Paint.Align.CENTER);
        else if (!n.sub.startsWith("תדר נוסף")) textFit(c, n.sub, CX, ly, 20, rubik4, P.dim, Paint.Align.CENTER, 900);

        // tuning: seek and step as round keys on both sides of the scale
        float cy = 398;
        roundKey(c, 86, cy, 76, SEEK_L);
        roundKey(c, 168, cy, 64, STEP_L);
        roundKey(c, 1112 + E, cy, 64, STEP_R);
        roundKey(c, 1194 + E, cy, 76, SEEK_R);
        seekStepHits(new RectF(48, cy - 38, 124, cy + 38), new RectF(136, cy - 32, 200, cy + 32),
                new RectF(1156 + E, cy - 38, 1232 + E, cy + 38), new RectF(1080 + E, cy - 32, 1144 + E, cy + 32));
        ruler(c, new RectF(224, 364, 1056 + E, 434), 40, alpha(P.dim, 0.55f), P.minor, P.dim, rubik4, 14, P.acc, 0, alpha(P.dim, 0.6f));

        // the buttons: 4 × 2, a page at a time
        boolean oneRow = store.baseOneRow;
        strip(c, oneRow ? new RectF(48, 500, 1232 + E, 668) : new RectF(48, 456, 1232 + E, 690),
                oneRow ? 5 + (int) (E / 240) : 4 + (int) (E / 300), oneRow ? 1 : 2, 16, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            float rad = 22;
            if (st == null) {
                box(cv, b.left, b.top, b.right, b.bottom, rad, alpha(P.key, 0.4f));
                line(cv, b.left, b.top, b.right, b.bottom, rad, P.chipLine, 1.5f);
                dashed(cv, b.left + 10, b.top + 10, b.right - 10, b.bottom - 10, rad - 8, alpha(P.lampOff, 0.6f), 1.5f);
                text(cv, "+", b.centerX(), b.centerY() + 11, 34, rubik4, P.lampOff, Paint.Align.CENTER);
                return;
            }
            if (on) {
                glow(cv, b.left + 6, b.top + 8, b.right - 6, b.bottom + 4, rad, alpha(P.acc, 0.55f), 22);
                boxV(cv, b.left, b.top, b.right, b.bottom, rad, mix(P.acc, 0xFFFFFFFF, 0.08f), P.acc2);
                cv.save();
                cv.clipRect(b.left, b.top, b.right, b.top + rad * 0.6f);
                line(cv, b.left + 1, b.top + 1, b.right - 1, b.bottom, rad - 1, 0x40FFFFFF, 1.2f);
                cv.restore();
            } else {
                surface(cv, b, rad, P.chipOn, P.key, true);
                if (manual) line(cv, b.left, b.top, b.right, b.bottom, rad, alpha(P.acc, 0.8f), 2);
            }
            int ink = on ? P.keyOnInk : P.ink, sub = on ? P.keyOnDim : P.dim;
            textFit(cv, st.label(), b.right - 22, b.centerY() + 4, 27, rubik6, ink, Paint.Align.RIGHT, b.width() - 70);
            text(cv, freq, b.right - 22, b.centerY() + 34, 16, rubik4, sub, Paint.Align.RIGHT);
            bars(cv, b.left + 18 + 4 * 4 + 3 * 3, b.top + 30, level, on ? 0xFFFFFFFF : P.acc, on ? 0x59FFFFFF : P.lampOff, 14);
            badge(cv, b.left + 54, b.top + 14, more, on ? 0x33FFFFFF : P.badge, on ? 0xFFFFFFFF : P.badgeInk, rubik6);
        });
        posbar(c, 540 + H2, 702, 200, P.chipLine, P.acc);
    }

    /** "סטריאו" and "AF" as two chips; returns the right edge. */
    private float statusChips(Canvas c, float x, float y, float h, Now n) {
        float w1 = measure("סטריאו", 15, heebo7) + 24 + 24;
        box(c, x, y, x + w1, y + h, 10, P.chip);
        icon(c, STEREO, x + w1 - 12 - 9, y + h / 2, 18, n.stereo ? P.ok : P.off, 2);
        text(c, "סטריאו", x + w1 - 12 - 22, y + h / 2 + 5.5f, 15, heebo7, n.stereo ? P.ok : P.off, Paint.Align.RIGHT);
        x += w1 + 8;
        float w2 = measure("AF", 15, heebo7) + 24;
        box(c, x, y, x + w2, y + h, 10, P.chip);
        text(c, "AF", x + w2 / 2, y + h / 2 + 5.5f, 15, heebo7, n.af ? P.ink : P.off, Paint.Align.CENTER);
        add(x - 4, y - 8, x + w2 + 4, y + h + 8, () -> ctl.setAfWanted(!core.afOn()), null);
        return x + w2;
    }

    interface SideLook { void face(Canvas c, RectF b, int kind, String label); }

    /** Seek above step, on the left (down) and on the right (up). */
    private void sides(Canvas c, float leftX, float rightX, float top, float w, float h, float g, SideLook look) {
        RectF sl = new RectF(leftX, top, leftX + w, top + h), tl = new RectF(leftX, top + h + g, leftX + w, top + 2 * h + g);
        RectF sr = new RectF(rightX, top, rightX + w, top + h), tr = new RectF(rightX, top + h + g, rightX + w, top + 2 * h + g);
        look.face(c, sl, SEEK_L, "חיפוש");
        look.face(c, tl, STEP_L, "צעד");
        look.face(c, sr, SEEK_R, "חיפוש");
        look.face(c, tr, STEP_R, "צעד");
        seekStepHits(sl, tl, sr, tr);
    }

    private void seekStepHits(RectF seekDown, RectF stepDown, RectF seekUp, RectF stepUp) {
        if (seekDown.width() > 0) add(seekDown.left - 4, seekDown.top - 4, seekDown.right + 4, seekDown.bottom + 4, () -> ctl.seekNext(false), null);
        if (stepDown.width() > 0) add(stepDown.left - 4, stepDown.top - 4, stepDown.right + 4, stepDown.bottom + 4, () -> { core.takeAudio(); ctl.stepTenth(false); }, () -> ctl.seekNext(false));
        if (seekUp.width() > 0) add(seekUp.left - 4, seekUp.top - 4, seekUp.right + 4, seekUp.bottom + 4, () -> ctl.seekNext(true), null);
        if (stepUp.width() > 0) add(stepUp.left - 4, stepUp.top - 4, stepUp.right + 4, stepUp.bottom + 4, () -> { core.takeAudio(); ctl.stepTenth(true); }, () -> ctl.seekNext(true));
    }

    // =================================================================== A · עתידני
    private static final int[][] POSTER = {{0xFF3F7BFF, 0xFF1B2C7A}, {0xFFFF8A3D, 0xFF8A2A0C}, {0xFF35E0FF, 0xFF155D8A}, {0xFFB45CFF, 0xFF4A1C7A}, {0xFFFF5C9A, 0xFF7A1C45}};

    private void drawFuture(Canvas c, Now n) {
        // perspective grid
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(P.grid);
        for (int gx = -560; gx < 1900 + (int) E; gx += 160) c.drawLine(640 + H2, 330, gx, 720, p);
        c.drawLine(0, 470, 1280 + E, 470, p);
        c.drawLine(0, 540, 1280 + E, 540, p);
        c.drawLine(0, 640, 1280 + E, 640, p);
        p.setStyle(Paint.Style.FILL);

        float x = tools(c, 32, 27, 46, 16, heebo4, P.ink, P.acc, 18, (cv, b, warn) -> {
            box(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, P.chip);
            line(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, warn ? 0xFFFFAA3C : P.chipLine, 1);
        });
        // STEREO · AF
        float sx = x + 6;
        sx += text(c, "STEREO", sx, 56, 14, heebo7, n.stereo ? P.ok : P.off, Paint.Align.LEFT) + 8;
        sx += text(c, "·", sx, 56, 14, heebo7, P.dim, Paint.Align.LEFT) + 8;
        float afw = text(c, "AF", sx, 56, 14, heebo7, n.af ? P.ink : P.off, Paint.Align.LEFT);
        add(sx - 8, 24, sx + afw + 8, 76, () -> ctl.setAfWanted(!core.afOn()), null);
        lists(c, Math.max(sx + afw + 30, 600 + E), 1248 + E, 27, 46, 18, 22, heebo7, heebo4, P.ink, P.dim,
                (cv, b, on) -> {
                    if (on) box(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, P.chip);
                    line(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, on ? P.acc : P.chipLine, 1.5f);
                },
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, P.chipLine, 1.5f));

        // sides: tall capsules, seek in cyan, step in pink
        RectF sl = new RectF(32, 136, 124, 252), tl = new RectF(32, 266, 124, 350);
        RectF sr = new RectF(1156 + E, 136, 1248 + E, 252), tr = new RectF(1156 + E, 266, 1248 + E, 350);
        for (RectF b : new RectF[]{sl, tl, sr, tr}) {
            boolean seek = b == sl || b == sr;
            box(c, b.left, b.top, b.right, b.bottom, 46, P.chip);
            line(c, b.left, b.top, b.right, b.bottom, 46, seek ? P.acc : P.pink, 1.5f);
        }
        icon(c, SEEK_L, sl.centerX(), sl.centerY(), 38, P.acc, 2);
        icon(c, SEEK_R, sr.centerX(), sr.centerY(), 38, P.acc, 2);
        icon(c, STEP_L, tl.centerX(), tl.centerY(), 30, P.pink, 2);
        icon(c, STEP_R, tr.centerX(), tr.centerY(), 30, P.pink, 2);
        seekStepHits(sl, tl, sr, tr);

        // the name, big and glowing
        tp.setLetterSpacing(0.35f);
        tp.setTypeface(heebo7);
        tp.setTextSize(17);
        tp.setColor(P.pink);
        tp.setTextAlign(Paint.Align.CENTER);
        c.drawText("משדרים עכשיו", 640 + H2, 146, tp);
        tp.setLetterSpacing(0);
        float nameSize = fitSize(n.name, n.noConn ? 68 : 116, heebo9, 940);
        if (night && !n.noConn) tp.setShadowLayer(30, 0, 0, alpha(P.acc, 0.45f));
        text(c, n.name, 640 + H2, 252, nameSize, heebo9, n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink), Paint.Align.CENTER);
        tp.clearShadowLayer();
        add(640 + H2 - 470, 150, 640 + H2 + 470, 266, this::nameTap, a::showFrequencies);
        float fw = measure(n.freq, 50, heebo2), uw = measure(n.unit, 18, heebo4);
        float fx = 640 + H2 - (fw + 10 + uw) / 2;
        text(c, n.freq, fx, 318, 50, heebo2, P.acc, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 10, 318, 18, heebo4, P.dim, Paint.Align.LEFT);
        add(fx - 10, 272, fx + fw + uw + 20, 328, a::askFrequency, null);
        if (n.pill != null) pill(c, 640 + H2, 356, n, 18, heebo7, P.chip, P.acc, P.ink, 23, Paint.Align.CENTER);
        else textFit(c, n.sub, 640 + H2, 360, 20, heebo4, P.dim, Paint.Align.CENTER, n.counter != null && n.counter[1] > 1 ? 560 : 860);
        moreFreq(c, 40, 352, Paint.Align.LEFT, n, heebo7, P.chip, alpha(P.acc, 0.6f), P.acc);

        ruler(c, new RectF(240, 432, 1040 + E, 488), 34, P.acc, P.minor, P.dim, heebo4, 15, P.pink, night ? P.pink : 0, P.pink);

        strip(c, new RectF(32, 504, 1248 + E, 636), 5 + (int) (E / 240), 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 22, P.chipLine, 1.5f); text(cv, "+", b.centerX(), b.centerY() + 14, 40, heebo2, P.dim, Paint.Align.CENTER); return; }
            int c1 = st.colorValue() | 0xFF000000;
            int c2 = Theme.shade(FxViews.partner(c1, 20), 0.42f);
            if (on) glow(cv, b.left, b.top, b.right, b.bottom, 22, alpha(P.acc, 0.6f), 18);
            p.reset();
            p.setAntiAlias(true);
            p.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom, c1, c2, Shader.TileMode.CLAMP));
            cv.drawRoundRect(b, 22, 22, p);
            p.setShader(null);
            if (on) line(cv, b.left, b.top, b.right, b.bottom, 22, night ? 0xFFFFFFFF : 0xFF1A1440, 2);
            else if (manual) line(cv, b.left, b.top, b.right, b.bottom, 22, 0x80FFFFFF, 2);
            badge(cv, b.left + 12, b.top + 10, more, 0x7307071A, 0xFFFFFFFF, heebo7);
            bars(cv, b.right - 16, b.top + 28, level, 0xF2FFFFFF, 0x4DFFFFFF, 14);
            textFit(cv, st.label(), b.right - 18, b.bottom - 42, 27, heebo9, 0xFFFFFFFF, Paint.Align.RIGHT, b.width() - 36);
            text(cv, freq, b.right - 18, b.bottom - 16, 17, heebo4, 0xE6FFFFFF, Paint.Align.RIGHT);
        });
        posbar(c, 490 + H2, 664, 300, P.track, P.pink);
    }

    // =================================================================== B · רטרו
    private void knob(Canvas c, float cx, float cy, float d, int kind, int ring, int c0, int c1, int ink, float iconSize) {
        p.reset();
        p.setAntiAlias(true);
        p.setShadowLayer(10, 0, 5, 0x73000000);
        p.setColor(ring);
        c.drawCircle(cx, cy, d / 2, p);
        p.clearShadowLayer();
        p.setShader(new RadialGradient(cx - d * 0.15f, cy - d * 0.2f, d * 0.6f, c0, c1, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, d / 2 - 4, p);
        p.setShader(null);
        icon(c, kind, cx, cy, iconSize, ink, 2.4f);
    }

    private void knobColumn(Canvas c, float cx, float top, float big, float small, boolean up, int ring, int c0, int c1, int ink, int labelInk, Typeface f) {
        float y1 = top + big / 2;
        knob(c, cx, y1, big, up ? SEEK_R : SEEK_L, ring, c0, c1, ink, big * 0.36f);
        text(c, "חיפוש", cx, top + big + 22, 16, f, labelInk, Paint.Align.CENTER);
        float y2 = top + big + 34 + small / 2;
        knob(c, cx, y2, small, up ? STEP_R : STEP_L, ring, c0, c1, ink, small * 0.4f);
        text(c, "צעד", cx, y2 + small / 2 + 22, 16, f, labelInk, Paint.Align.CENTER);
        RectF seek = new RectF(cx - big / 2, top, cx + big / 2, top + big);
        RectF step = new RectF(cx - small / 2, y2 - small / 2, cx + small / 2, y2 + small / 2);
        if (up) seekStepHits(new RectF(), new RectF(), seek, step); else seekStepHits(seek, step, new RectF(), new RectF());
    }

    /** The name and its text at the top right, as in themes B. */
    private void header(Canvas c, Now n, float nameSize, Typeface nf, int ink, int dim, Typeface bf, float leftLimit) {
        float max = 1248 + E - leftLimit;
        float ns = fitSize(n.name, nameSize, nf, max);
        text(c, n.name, 1248 + E, 64, ns, nf, n.noConn ? 0xFFFFAA3C : (n.guess ? dim : ink), Paint.Align.RIGHT);
        add(Math.max(leftLimit, 1248 + E - measure(n.name, ns, nf)) - 8, 18, 1252 + E, 74, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, 1248 + E, 88, n, 15, bf, alpha(ink, 0.08f), alpha(ink, 0.45f), ink, 10, Paint.Align.RIGHT);
        else textFit(c, n.sub, 1248 + E, 92, 19, bf, dim, Paint.Align.RIGHT, max);
    }

    /**
     * רטרו, from the GPT parts: walnut wood in a brass bezel, a deep cream window lit by three
     * lamps with the scale drawn in it and the red needle on its pivot, metal knobs for seek,
     * brass plates, leather tabs for the lists, cream keys (lit = amber). Night: only the
     * window and the lit key give light.
     */
    private void drawRetro(Canvas c, Now n) {
        if (art("retro/window") == null) { drawRetroDrawn(c, n); return; }
        final int INK = 0xFF3A2414, CREAM = 0xFFF3E6CC;
        final float dk = night ? 0.62f : 1f;
        // the wood runs to every edge and a thin brass frame goes round the screen (retroFrame);
        // on a screen wider than 16:9 the parts spread: e = extra width, h2 = half of it
        final float e = wideX, h2 = e / 2;

        // top: brass plates, the stereo lamp, AF; the lists as leather tabs
        float x = tools(c, 40, 24, 58, 21, frank7, CREAM, CREAM, 18, (cv, b, warn) -> {
            boolean down = pressedOn(b);
            nine(cv, art("retro/leather"), 22, b.left, b.top + (down ? 2 : 0), b.right, b.bottom + (down ? 2 : 0), 12, true, artPaint(down ? 0.85f : 1f, 1f));
            if (warn) line(cv, b.left + 3, b.top + 3, b.right - 3, b.bottom - 3, 8, 0xFFFFAA3C, 2);
        });
        x += 6;
        int lampOn = 0xFFFFB04A;
        p.reset();
        p.setAntiAlias(true);
        p.setColor(n.stereo ? lampOn : 0xFF6A5030);
        if (n.stereo) p.setShadowLayer(8, 0, 0, lampOn);
        c.drawCircle(x + 6, 53, 5, p);
        p.clearShadowLayer();
        tp.setShadowLayer(2, 0, 2, 0x99000000);
        tp.setLetterSpacing(0.1f);
        float sw = engraved(c, "STEREO", x + 18, 57, 15, frank7, n.stereo ? CREAM : alpha(CREAM, 0.5f));
        float ax = x + 18 + sw + 16;
        float aw = engraved(c, "AF", ax, 57, 15, frank7, n.af ? CREAM : alpha(CREAM, 0.45f));
        tp.setLetterSpacing(0);
        tp.clearShadowLayer();
        add(ax - 8, 24, ax + aw + 8, 80, () -> ctl.setAfWanted(!core.afOn()), null);
        lists(c, ax + aw + 30, 1240 + e, 24, 58, 21, 22, frank7, frank4, 0xFFFFD9A0, alpha(CREAM, 0.82f),
                (cv, b, on) -> nine(cv, art(on ? "retro/leather_on" : "retro/leather"), 22, b.left, b.top, b.right, b.bottom, 12, true,
                        artPaint(on ? 1f : dk, 1f)),
                (cv, b, on) -> nine(cv, art("retro/leather"), 22, b.left, b.top, b.right, b.bottom, 12, true, artPaint(dk, 1f)));

        // the name, engraved in cream on the wood, in the middle (the bigger keys above need the room)
        final float NX = 640 + h2, nameW = 600;
        float ns = fitSize(n.name, 48, frank7, nameW);
        tp.setShadowLayer(3, 0, 2, 0x99000000);
        text(c, n.name, NX, 136, ns, frank7, n.noConn ? 0xFFFFAA3C : (n.guess ? alpha(CREAM, 0.75f) : CREAM), Paint.Align.CENTER);
        tp.clearShadowLayer();
        float nmw = Math.min(nameW, measure(n.name, ns, frank7));
        add(NX - nmw / 2 - 8, 96, NX + nmw / 2 + 8, 146, this::nameTap, a::showFrequencies);
        if (!n.sub.isEmpty() && n.pill == null && !n.sub.startsWith("תדר נוסף"))
            textFit(c, n.sub, NX, 162, 17, frank4, alpha(CREAM, 0.82f), Paint.Align.CENTER, nameW);
        // the station's other frequency, or a suggestion, on a leather tab at the left
        String tag = n.pill != null ? n.pill : (n.counter != null ? "‹ עוד תדר · " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1] : null);
        if (tag != null) {
            float tw = measure(tag, 18, frank4) + 40;
            RectF tb = new RectF(60, 104, 60 + tw, 150);
            nine(c, art("retro/leather"), 22, tb.left, tb.top, tb.right, tb.bottom, 12, true, artPaint(dk, 1f));
            text(c, tag, tb.centerX(), tb.centerY() + 6.5f, 18, frank4, CREAM, Paint.Align.CENTER);
            if (n.pill != null) add(tb.left, tb.top, tb.right, tb.bottom, n.pillTap, n.pillHold);
            else add(tb.left, tb.top, tb.right, tb.bottom, ctl::nextFrequencyOfCurrent, a::showFrequencies);
        }

        // the window: a warm light round it, the GPT window, our scale, the number, the needle
        float L = 190, T = 172, R = 1090 + e, B = 470;
        final float CX = 640 + h2;
        blob(c, CX, (T + B) / 2, 560 + h2, 200, alpha(0xFFFFB45A, night ? 0.30f : 0.16f));
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0x02000000);
        p.setShadowLayer(18, 0, 12, 0x99000000);
        r.set(L + 10, T + 10, R - 10, B - 6);
        c.drawRoundRect(r, 30, 30, p);
        p.clearShadowLayer();
        nine(c, art("retro/window"), 46, L, T, R, B, 34, true, artPaint(night ? 0.95f : 1f, 1f));
        for (float hx : new float[]{360 + h2 / 2, CX, 920 + h2 * 1.5f}) blob(c, hx, T + 58, 110, 34, alpha(0xFFFFD68C, night ? 0.5f : 0.36f));
        // a soft shadow inside the glass
        p.reset();
        p.setShader(new LinearGradient(0, T + 30, 0, T + 64, 0x473C1E05, 0, Shader.TileMode.CLAMP));
        c.drawRect(L + 32, T + 30, R - 32, T + 64, p);
        p.setShader(null);

        float il = L + 60, ir = R - 60, mid = CX, Y0 = T + 0.52f * (B - T);
        boolean am = core.isAm();
        ppr = am ? 0.6f : 0.40f;
        int center = dragPreview > 0 ? dragPreview : (shownFreq > 0 ? shownFreq : (am ? 1053 : 9750));
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        int step = am ? 9 : 50, midStep = am ? 45 : 100, lab = am ? 180 : 200;
        box(c, il, Y0, ir, Y0 + 2, 0, alpha(INK, 0.85f));
        c.save();
        c.clipRect(il, Y0 - 4, ir, Y0 + 80);
        int first = (int) ((center - (mid - il) / ppr) / step) * step;
        for (int raw = Math.max(min - (min % step), first); raw <= max; raw += step) {
            float xx = mid + (raw - center) * ppr;
            if (xx < il - 2) continue;
            if (xx > ir + 2) break;
            boolean labeled = raw % lab == 0, major = raw % midStep == 0;
            float th = labeled ? 30 : (major ? 20 : 11), tw2 = labeled ? 1.2f : 0.8f;
            box(c, xx - tw2, Y0, xx + tw2, Y0 + th, 0, alpha(INK, major ? 0.92f : 0.6f));
            if (labeled && Math.min(xx - il, ir - xx) > 22)
                text(c, am ? String.valueOf(raw) : String.valueOf(raw / 100), xx, Y0 + 62, 27, frank7, INK, Paint.Align.CENTER);
        }
        c.restore();
        rulerRect.set(il, Y0 - 50, ir, B - 16);
        // the big number
        float fw = measure(n.freq, 96, frank7), uw = measure(n.unit, 30, frank4);
        float fx = CX - (fw + 10 + uw) / 2;
        tp.setShadowLayer(0.5f, 0, 1, 0x99FFFAEB);
        text(c, n.freq, fx, T + 112, 96, frank7, INK, Paint.Align.LEFT);
        tp.clearShadowLayer();
        text(c, n.unit, fx + fw + 10, T + 112, 30, frank4, INK, Paint.Align.LEFT);
        add(fx - 10, T + 30, fx + fw + uw + 20, T + 118, a::askFrequency, null);
        // the needle (pivot on the bottom of the window)
        Bitmap nd = art("retro/needle");
        if (nd != null) {
            float nh = 176, nw = nh * nd.getWidth() / nd.getHeight(), pivot = T + 0.905f * (B - T);
            pic(c, nd, mid - nw / 2, pivot - nh * 162f / 184f, mid + nw / 2, pivot - nh * 162f / 184f + nh, artPaint(1f, 1f));
        }

        // seek: the metal knobs; step: small brass plates under them
        RectF kl = new RectF(30, 244, 174, 388), kr = new RectF(1106 + e, 244, 1250 + e, 388);
        for (RectF kb : new RectF[]{kl, kr}) {
            boolean down = pressedOn(kb);
            blob(c, kb.centerX(), kb.bottom - 6, 70, 16, 0x66000000);
            pic(c, art(kb == kl ? "retro/knob_l" : "retro/knob_r"), kb.left + (down ? 3 : 0), kb.top + (down ? 3 : 0), kb.right - (down ? 3 : 0), kb.bottom - (down ? 3 : 0),
                    artPaint((night ? 0.8f : 1f) * (down ? 0.88f : 1f), 1f));
        }
        RectF sl = new RectF(46, 402, 158, 450), srr = new RectF(1122 + e, 402, 1234 + e, 450);
        for (RectF sb : new RectF[]{sl, srr}) {
            boolean down = pressedOn(sb);
            nine(c, art("retro/brass"), 22, sb.left, sb.top + (down ? 2 : 0), sb.right, sb.bottom + (down ? 2 : 0), 12, true, artPaint(dk * (down ? 0.85f : 1f), 1f));
            text(c, sb == sl ? "‹ 0.1" : "0.1 ›", sb.centerX(), sb.centerY() + 7 + (down ? 2 : 0), 19, frank7, night ? 0xFF6A5030 : INK, Paint.Align.CENTER);
        }
        seekStepHits(kl, sl, kr, srr);

        // the cream keys (lit = amber)
        // the keys sit low, close to the frame (no empty band under them)
        strip(c, new RectF(47, 512, 1233 + e, 648), 5 + (int) (e / 240), 1, 14, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                nine(cv, art("retro/key"), 60, b.left, b.top, b.right, b.bottom, 30, true, artPaint(night ? 0.55f : 0.9f, 0.6f));
                text(cv, "+", b.centerX(), b.centerY() + 12, 36, frank4, alpha(INK, 0.6f), Paint.Align.CENTER);
                return;
            }
            boolean down = pressedOn(b);
            if (on) blob(cv, b.centerX(), b.bottom + 4, b.width() * 0.8f, 40, alpha(0xFFFFAA3C, night ? 0.5f : 0.3f));
            blob(cv, b.centerX(), b.bottom + 2, b.width() * 0.5f, 10, 0x80000000);
            String face = down ? "retro/key_down" : (on ? "retro/key_on" : "retro/key");
            nine(cv, art(face), 60, b.left, b.top, b.right, b.bottom, 30, true, artPaint(night && !on ? 0.78f : 1f, 1f));
            if (manual) nine(cv, art("retro/key_on"), 60, b.left, b.top, b.right, b.bottom, 30, true, artPaint(1f, 0.35f));
            int ink = night && !on ? 0xFF2A190C : INK;
            text(cv, String.valueOf(slot + 1), b.right - 26, b.top + 34, 15, frank7, alpha(ink, 0.5f), Paint.Align.RIGHT);
            textFit(cv, st.label(), b.centerX(), b.top + 58, 30, frank7, ink, Paint.Align.CENTER, b.width() - 60);
            String mr = more > 0 ? "+" + more : "";
            float tw = measure(freq, 20, frank4), mw = more > 0 ? measure(mr, 20, frank7) + 10 : 0;
            float total = 23 + 10 + mw + tw;
            float gx = b.centerX() - total / 2;
            bars(cv, gx + 23, b.top + 96, level, alpha(ink, 0.85f), alpha(ink, 0.2f), 16);
            if (more > 0) text(cv, mr, gx + 33, b.top + 96, 20, frank7, 0xFF8A4A0C, Paint.Align.LEFT);
            text(cv, freq, gx + 33 + mw, b.top + 96, 20, frank4, ink, Paint.Align.LEFT);
        });
        // where we are: a brass bar
        float max2 = maxScroll();
        if (max2 > 0) {
            box(c, 540 + h2, 670, 740 + h2, 675, 3, 0x66000000);
            float tw = Math.max(36, 200 * cols / (float) Math.max(cols, columns()));
            float pos = Math.max(0, Math.min(1, scroll / max2));
            float tx = 540 + h2 + (200 - tw) * (1 - pos);
            boxV(c, tx, 670, tx + tw, 675, 3, 0xFFF4D58E, 0xFFB9852E);
        }
    }

    /** Engraved words on wood (the shadow is set by the caller); returns the width. */
    private float engraved(Canvas c, String s, float x, float y, float size, Typeface f, int color) {
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(Paint.Align.LEFT);
        c.drawText(s, x, y, tp);
        return tp.measureText(s);
    }

    /** The first drawn retro, used only if its pictures are missing. */
    private void drawRetroDrawn(Canvas c, Now n) {
        // brass plates: tools, stereo, AF
        float x = tools(c, 32, 30, 50, 18, frank7, P.ink, P.ink, 16, (cv, b, warn) -> {
            box(cv, b.left, b.top, b.right, b.bottom, 8, P.chip);
            line(cv, b.left, b.top, b.right, b.bottom, 8, warn ? 0xFFFFAA3C : P.brassLine, 2);
        });
        float w1 = measure("סטריאו", 17, frank7) + 54;
        box(c, x, 30, x + w1, 80, 8, n.stereo ? P.brass : 0);
        line(c, x, 30, x + w1, 80, 8, P.brassLine, 2);
        icon(c, STEREO, x + w1 - 14 - 9, 55, 18, n.stereo ? 0xFF3B2410 : P.off, 2);
        text(c, "סטריאו", x + w1 - 14 - 22, 61, 17, frank7, n.stereo ? 0xFF3B2410 : P.off, Paint.Align.RIGHT);
        x += w1 + 10;
        float w2 = measure("AF", 17, frank7) + 28;
        box(c, x, 30, x + w2, 80, 8, n.af ? P.brass : 0);
        line(c, x, 30, x + w2, 80, 8, P.brassLine, 2);
        text(c, "AF", x + w2 / 2, 61, 17, frank7, n.af ? 0xFF3B2410 : P.off, Paint.Align.CENTER);
        add(x - 4, 24, x + w2 + 4, 86, () -> ctl.setAfWanted(!core.afOn()), null);
        header(c, n, 46, suez, P.ink, P.dim, frank4, x + w2 + 30);

        // knobs and the dial
        knobColumn(c, 86, 120, 100, 70, false, P.tray, 0xFF8A5A34, 0xFF3B2410, 0xFFF1E3C2, P.dim, frank4);
        knobColumn(c, 1194, 120, 100, 70, true, P.tray, 0xFF8A5A34, 0xFF3B2410, 0xFFF1E3C2, P.dim, frank4);
        box(c, 158, 108, 1122, 388, 14, P.tray);
        boxV(c, 168, 118, 1112, 378, 8, P.cream, mix(P.cream, 0xFFC8A060, 0.25f));
        int brown = 0xFF3B2410;
        float fw = measure(n.freq, 76, suez), uw = measure(n.unit, 22, frank4);
        float fx = 640 - (fw + 10 + uw) / 2;
        text(c, n.freq, fx, 222, 76, suez, brown, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 10, 222, 22, frank4, 0xFF7A4A1E, Paint.Align.LEFT);
        add(fx - 10, 150, fx + fw + uw + 20, 232, a::askFrequency, null);
        box(c, 220, 248, 1060, 250, 0, brown);
        ruler(c, new RectF(220, 256, 1060, 352), 38, brown, 0xFF8A6A3C, brown, frank4, 20, P.red, alpha(P.red, 0.6f), 0);

        // lists: brass-edged tabs
        lists(c, 400, 1248, 402, 46, 18, 20, frank7, frank4, P.ink, P.dim,
                (cv, b, on) -> {
                    if (on) box(cv, b.left, b.top, b.right, b.bottom, 6, P.chip);
                    line(cv, b.left, b.top, b.right, b.bottom, 6, on ? P.brass : P.brassLine, 2);
                },
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, 6, P.brassLine, 2));

        // the tray of cream keys
        box(c, 32, 462, 1248, 612, 10, P.tray);
        strip(c, new RectF(44, 474, 1236, 596), 5, 1, 10, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                dashed(cv, b.left, b.top, b.right, b.bottom, 6, 0x80E6D3A8, 1.5f);
                text(cv, "+", b.centerX(), b.centerY() + 12, 34, frank4, 0xB3E6D3A8, Paint.Align.CENTER);
                return;
            }
            float dy = on ? 4 : 0;
            if (!on) box(cv, b.left, b.top + 6, b.right, b.bottom + 6, 6, 0xFF1A0F06);
            boxV(cv, b.left, b.top + dy, b.right, b.bottom + dy, 6, on ? 0xFFE9D7AC : 0xFFFBF3DF, on ? 0xFFF6EAD0 : 0xFFE8D6AE);
            line(cv, b.left, b.top + dy, b.right, b.bottom + dy, 6, on ? P.red : (manual ? 0xFFC9A45C : 0xFF8A6A3C), on ? 3 : (manual ? 2 : 1));
            if (more > 0) {
                String s = "+" + more;
                float w = measure(s, 13, frank7) + 14;
                box(cv, b.left + 10, b.top + 8 + dy, b.left + 10 + w, b.top + 30 + dy, 4, P.red);
                text(cv, s, b.left + 10 + w / 2, b.top + 24 + dy, 13, frank7, 0xFFFFF4D8, Paint.Align.CENTER);
            }
            textFit(cv, st.label(), b.centerX(), b.centerY() + 4 + dy, 27, suez, brown, Paint.Align.CENTER, b.width() - 20);
            float tw = measure(freq, 18, frank4);
            float gx = b.centerX() + (tw + 10 + 25) / 2;
            text(cv, freq, gx, b.centerY() + 36 + dy, 18, frank4, 0xFF7A4A1E, Paint.Align.RIGHT);
            bars(cv, gx - tw - 10, b.centerY() + 34 + dy, level, 0xFF7A4A1E, 0x333C2410, 14);
        });
        posbar(c, 490, 666, 300, P.track, P.brass);
    }

    // =================================================================== B · נורות ומחוגים
    private void drawTubes(Canvas c, Now n) {
        if (art("tubes/tube") == null) { drawTubesDrawn(c, n); return; }
        final int CREAM = 0xFFF3E3CC, AMB = 0xFFFFB15A, GLOW = 0xFFFF7A10, DARK = 0xFF2A1608;
        // one smoked-metal panel over the whole screen: every part is mounted on it
        float PR = 1270 + E;
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, 4, 0, 716, new int[]{0xFF38322B, 0xFF26211D, 0xFF1B1815}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRoundRect(10, 4, PR, 716, 26, 26, p);
        p.setShader(null);
        p.setColor(0x08FFFFFF);
        for (float bx = 14; bx < PR; bx += 3) c.drawRect(bx, 6, bx + 1, 714, p);
        line(c, 10, 4, PR, 716, 26, 0x66000000, 2);
        line(c, 12, 6, PR - 2, 714, 24, 0x2EFFE6C0, 1);
        for (float[] sc : new float[][]{{34, 28}, {PR - 24, 28}, {34, 692}, {PR - 24, 692}}) {
            p.setShader(new RadialGradient(sc[0] - 2, sc[1] - 2, 9, 0xFFD8D2C8, 0xFF3A3632, Shader.TileMode.CLAMP));
            c.drawCircle(sc[0], sc[1], 7, p);
            p.setShader(null);
            box(c, sc[0] - 5, sc[1] - 1, sc[0] + 5, sc[1] + 1, 1, 0xFF2A2622);
        }

        // top: brushed pills for the tools, amber lamps, the lists as pills (lit = amber)
        float x = tools(c, 36, 18, 50, 17, heebo7, CREAM, CREAM, 16, (cv, b, warn) -> {
            boolean down = pressedOn(b);
            nine(cv, art(down ? "tubes/pill_down" : "tubes/pill"), 77, b.left, b.top, b.right, b.bottom, 25, true, artPaint(1f, 1f));
            if (warn) line(cv, b.left + 3, b.top + 3, b.right - 3, b.bottom - 3, 20, 0xFFFFAA3C, 2);
        });
        x += 8;
        pic(c, art(n.stereo ? "tubes/lamp_on" : "tubes/lamp"), x, 31, x + 24, 55, artPaint(1f, 1f));
        tp.setLetterSpacing(0.1f);
        float sw = text(c, "STEREO", x + 30, 49, 13, heebo7, n.stereo ? CREAM : alpha(CREAM, 0.45f), Paint.Align.LEFT);
        float ax = x + 30 + sw + 16;
        pic(c, art(n.af ? "tubes/lamp_on" : "tubes/lamp"), ax, 31, ax + 24, 55, artPaint(1f, 1f));
        float aw = text(c, "AF", ax + 30, 49, 13, heebo7, n.af ? CREAM : alpha(CREAM, 0.45f), Paint.Align.LEFT);
        tp.setLetterSpacing(0);
        add(ax - 6, 14, ax + 30 + aw + 8, 72, () -> ctl.setAfWanted(!core.afOn()), null);
        lists(c, ax + 30 + aw + 30, 1244 + E, 18, 50, 17, 20, heebo7, heebo5, 0xFFFFD9A8, alpha(CREAM, 0.8f),
                (cv, b, on) -> nine(cv, art(on ? "tubes/pill_on" : "tubes/pill"), 77, b.left, b.top, b.right, b.bottom, 25, true, artPaint(1f, 1f)),
                (cv, b, on) -> nine(cv, art("tubes/pill"), 77, b.left, b.top, b.right, b.bottom, 25, true, artPaint(0.8f, 1f)));

        // the name plate with its screws
        // an engraved line under the top row instead of a separate plate
        box(c, 44, 88, PR - 34, 90, 0, 0xFF0D0B09);
        box(c, 44, 90, PR - 34, 91, 0, 0x3DFFE6C0);
        float nameLeft = 420 + E, nameR = 1180 + E;
        float ns = fitSize(n.name, 40, heebo7, nameR - nameLeft);
        tp.setShadowLayer(3, 0, 2, 0xCC000000);
        text(c, n.name, nameR, n.sub.isEmpty() ? 152 : 140, ns, heebo7, n.noConn ? 0xFFFFAA3C : (n.guess ? alpha(CREAM, 0.75f) : CREAM), Paint.Align.RIGHT);
        if (!n.sub.isEmpty() && n.pill == null && !n.sub.startsWith("תדר נוסף"))
            textFit(c, n.sub, nameR, 174, 17, heebo4, alpha(CREAM, 0.75f), Paint.Align.RIGHT, nameR - nameLeft);
        tp.clearShadowLayer();
        add(Math.max(nameLeft, nameR - measure(n.name, ns, heebo7)) - 8, 90, nameR + 10, 186, this::nameTap, a::showFrequencies);
        String tag = n.pill != null ? n.pill : (n.counter != null ? "‹ עוד תדר · " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1] : null);
        if (tag != null) {
            float tw = Math.min(360, measure(tag, 17, heebo5));
            tp.setShadowLayer(8, 0, 0, alpha(GLOW, 0.6f));
            textFit(c, tag, 96, 145, 17, heebo5, AMB, Paint.Align.LEFT, 360);
            tp.clearShadowLayer();
            if (n.pill != null) add(80, 104, 112 + tw, 172, n.pillTap, n.pillHold);
            else add(80, 104, 112 + tw, 172, ctl::nextFrequencyOfCurrent, a::showFrequencies);
        }

        // seek: the black knobs; step: the small metal buttons under them
        RectF kl = new RectF(30, 226, 158, 350), kr = new RectF(1122 + E, 226, 1250 + E, 350);
        for (RectF kb : new RectF[]{kl, kr}) {
            boolean down = pressedOn(kb);
            blob(c, kb.centerX(), kb.bottom - 4, 62, 14, 0x99000000);
            float d = down ? 3 : 0;
            pic(c, art(kb == kl ? "tubes/knob_l" : "tubes/knob_r"), kb.left + d, kb.top + d, kb.right - d, kb.bottom - d, artPaint(down ? 0.85f : 1f, 1f));
        }
        RectF sl = new RectF(62, 362, 126, 425), srr = new RectF(1154 + E, 362, 1218 + E, 425);
        for (RectF sb : new RectF[]{sl, srr}) {
            boolean down = pressedOn(sb);
            blob(c, sb.centerX(), sb.bottom, 30, 8, 0x99000000);
            pic(c, art(down ? "tubes/btn_down" : "tubes/btn"), sb.left, sb.top, sb.right, sb.bottom, artPaint(1f, 1f));
            float cx = sb.centerX(), cy = sb.centerY(), k = sb == sl ? 1 : -1;
            p.reset();
            p.setAntiAlias(true);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(DARK);
            path.reset();
            path.moveTo(cx + 3 * k, cy - 7);
            path.lineTo(cx - 4 * k, cy);
            path.lineTo(cx + 3 * k, cy + 7);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            text(c, "0.1", cx, 446, 14, heebo7, alpha(CREAM, 0.7f), Paint.Align.CENTER);
        }
        seekStepHits(kl, sl, kr, srr);

        // the reception meter: our scale on its face, the needle turned by the signal
        float vx = 196, vy = 214, vw = 336, vh = 207;
        blob(c, vx + vw / 2, vy + vh - 6, vw * 0.55f, 26, 0xAA000000);
        pic(c, art("tubes/vu"), vx, vy, vx + vw, vy + vh, artPaint(1f, 1f));
        float px = vx + vw * 333f / 667f, py = vy + vh * 268f / 411f;
        p.reset();
        p.setAntiAlias(true);
        for (int i = 0; i <= 10; i++) {
            double an = Math.toRadians(-50 + i * 10);
            float r1 = 92, r2 = i % 5 == 0 ? 104 : 99;
            p.setColor(i >= 8 ? 0xFFB3261E : 0xFF3A2A1C);
            p.setStrokeWidth(i % 5 == 0 ? 2.2f : 1.4f);
            c.drawLine(px + r1 * (float) Math.sin(an), py - r1 * (float) Math.cos(an), px + r2 * (float) Math.sin(an), py - r2 * (float) Math.cos(an), p);
        }
        tp.setLetterSpacing(0.15f);
        text(c, "קליטה", px, py - 40, 13, heebo7, 0xFF5A4430, Paint.Align.CENTER);
        tp.setLetterSpacing(0);
        Bitmap nd = art("tubes/needle");
        if (nd != null) {
            float nh = 118, nw = nh * nd.getWidth() / nd.getHeight();
            c.save();
            c.rotate(-50 + 100 * Math.max(0, Math.min(1, n.meter)), px, py);
            pic(c, nd, px - nw / 2, py - nh * 325f / 350f, px + nw / 2, py - nh * 325f / 350f + nh, artPaint(1f, 1f));
            c.restore();
        }

        // an old analogue dial (no number tubes): ivory face, a fixed scale of the whole band,
        // the stations as small marks, a red needle where we are, the number engraved in a corner
        float dl = 560, dr2 = 1100 + E, dt = 206, db = 428;
        blob(c, (dl + dr2) / 2, db - 4, (dr2 - dl) * 0.5f, 22, 0xAA000000);
        box(c, dl - 6, dt - 6, dr2 + 6, db + 6, 22, 0xFF120F0C);
        boxV(c, dl, dt, dr2, db, 18, night ? 0xFF8E7C5A : 0xFFF1E4C2, night ? 0xFF6E5D40 : 0xFFDCC99C);
        if (night) blob(c, (dl + dr2) / 2, (dt + db) / 2, (dr2 - dl) * 0.45f, 90, alpha(0xFFFFB45A, 0.35f));
        line(c, dl + 8, dt + 8, dr2 - 8, db - 8, 12, 0x553A2A1C, 1.5f);
        boolean amD = core.isAm();
        int lo = amD ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int hi = amD ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        float fl = dl + 46, fr = dr2 - 46, base = dt + 128;
        int dInk = 0xFF2E2014;
        int stepD = amD ? 18 : 50, majD = amD ? 90 : 100, labD = amD ? 180 : 200;
        for (int raw = lo - lo % stepD; raw <= hi; raw += stepD) {
            if (raw < lo) continue;
            float xx = fl + (raw - lo) * (fr - fl) / (float) (hi - lo);
            boolean major = raw % majD == 0, lab = raw % labD == 0;
            float th = lab ? 26 : (major ? 18 : 9);
            box(c, xx - (major ? 1.1f : 0.6f), base - th, xx + (major ? 1.1f : 0.6f), base, 0, alpha(dInk, major ? 0.9f : 0.55f));
            if (lab) text(c, amD ? String.valueOf(raw) : String.valueOf(raw / 100), xx, base + 34, 22, oswald3, dInk, Paint.Align.CENTER);
        }
        box(c, fl, base, fr, base + 2, 0, alpha(dInk, 0.8f));
        // saved stations: small marks above the scale
        p.reset(); p.setAntiAlias(true); p.setColor(alpha(0xFF8A2A10, 0.75f));
        for (Store.Station st : store.stations.values())
            for (Store.Freq fr2 : st.freqs) {
                if (RadioCore.isFmRaw(fr2.raw) == amD || fr2.raw < lo || fr2.raw > hi) continue;
                float xx = fl + (fr2.raw - lo) * (fr - fl) / (float) (hi - lo);
                c.drawCircle(xx, base - 36, 2.6f, p);
            }
        tp.setLetterSpacing(0.12f);
        text(c, amD ? "AM · kHz" : "FM · MHz", fl, dt + 40, 15, heebo7, alpha(dInk, 0.6f), Paint.Align.LEFT);
        tp.setLetterSpacing(0);
        text(c, n.freq, fr, dt + 48, 34, oswald3, dInk, Paint.Align.RIGHT);
        int nowF = dragPreview > 0 ? dragPreview : (shownFreq > 0 ? shownFreq : core.freq);
        if (nowF >= lo && nowF <= hi) {
            float nx = fl + (nowF - lo) * (fr - fl) / (float) (hi - lo);
            p.reset();
            p.setAntiAlias(true);
            p.setShadowLayer(6, 2, 2, 0x66000000);
            p.setColor(0xFFC21E10);
            r.set(nx - 1.6f, dt + 58, nx + 1.6f, db - 22);
            c.drawRoundRect(r, 1.6f, 1.6f, p);
            p.clearShadowLayer();
        }
        add(dl, dt, dr2, db, a::askFrequency, null);

        // the scale in the dark glass strip, with a glowing needle in the middle
        nine(c, art("tubes/strip"), 50, 36, 452, 1244 + E, 526, 24, true, artPaint(1f, 1f));
        float il = 76, ir = 1204 + E, mid = 640 + H2, Y0 = 466;
        boolean am = core.isAm();
        ppr = am ? 0.6f : 0.46f;
        int center = dragPreview > 0 ? dragPreview : (shownFreq > 0 ? shownFreq : (am ? 1053 : 9750));
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        int step = am ? 9 : 50, midStep = am ? 45 : 100, lab = am ? 180 : 200;
        c.save();
        c.clipRect(il, Y0 - 4, ir, 522);
        int first = (int) ((center - (mid - il) / ppr) / step) * step;
        for (int raw = Math.max(min - (min % step), first); raw <= max; raw += step) {
            float xx = mid + (raw - center) * ppr;
            if (xx < il - 2) continue;
            if (xx > ir + 2) break;
            boolean labeled = raw % lab == 0, major = raw % midStep == 0;
            float h = labeled ? 18 : (major ? 12 : 7), hw = major ? 0.8f : 0.5f;
            box(c, xx - hw, Y0, xx + hw, Y0 + h, 0, alpha(AMB, major ? 0.9f : 0.5f));
            if (labeled && Math.min(xx - il, ir - xx) > 22)
                text(c, am ? String.valueOf(raw) : String.valueOf(raw / 100), xx, Y0 + 40, 15, heebo5, alpha(AMB, 0.85f), Paint.Align.CENTER);
        }
        c.restore();
        rulerRect.set(il, 446, ir, 532);
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0xFFFFD08A);
        p.setShadowLayer(10, 0, 0, 0xFFFF7A00);
        r.set(mid - 1.5f, 460, mid + 1.5f, 518);
        c.drawRoundRect(r, 2, 2, p);
        p.clearShadowLayer();

        // the glass keys (lit = amber, dark writing)
        // the keys sit in a tray let into the panel
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0xFF141110);
        p.setShadowLayer(10, 0, 3, 0xFF000000);
        c.drawRoundRect(30, 538, PR - 20, 672, 16, 16, p);
        p.clearShadowLayer();
        box(c, 32, 672, PR - 22, 673, 0, 0x2EFFE6C0);
        strip(c, new RectF(48, 550, 1232 + E, 660), 5 + (int) (E / 240), 1, 14, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                nine(cv, art("tubes/key"), 70, b.left, b.top, b.right, b.bottom, 41, true, artPaint(0.7f, 0.6f));
                text(cv, "+", b.centerX(), b.centerY() + 12, 34, heebo3, alpha(CREAM, 0.6f), Paint.Align.CENTER);
                return;
            }
            boolean down = pressedOn(b);
            if (on) blob(cv, b.centerX(), b.centerY(), b.width() * 0.6f, 60, alpha(0xFFFF8A1E, 0.35f));
            nine(cv, art(down ? "tubes/key_down" : (on ? "tubes/key_on" : "tubes/key")), 70, b.left, b.top, b.right, b.bottom, 41, true, artPaint(1f, 1f));
            if (manual) nine(cv, art("tubes/key_on"), 70, b.left, b.top, b.right, b.bottom, 41, true, artPaint(1f, 0.35f));
            int ink = on ? DARK : CREAM;
            text(cv, String.valueOf(slot + 1), b.right - 28, b.top + 32, 14, heebo7, alpha(ink, 0.5f), Paint.Align.RIGHT);
            textFit(cv, st.label(), b.centerX(), b.top + 58, 26, heebo7, ink, Paint.Align.CENTER, b.width() - 60);
            String mr = more > 0 ? "+" + more : "";
            float fw = measure(freq, 17, heebo4), mw = more > 0 ? measure(mr, 17, heebo7) + 8 : 0;
            float gx = b.centerX() - (21 + 10 + mw + fw) / 2;
            bars(cv, gx + 21, b.top + 90, level, alpha(ink, 0.85f), alpha(ink, 0.22f), 14);
            if (more > 0) text(cv, mr, gx + 31, b.top + 90, 17, heebo7, on ? 0xFF7A3A08 : AMB, Paint.Align.LEFT);
            text(cv, freq, gx + 31 + mw, b.top + 90, 17, heebo4, alpha(ink, 0.85f), Paint.Align.LEFT);
        });
        posbar(c, 540 + H2, 690, 200, 0x33FFB15A, AMB);
    }

    /** The first drawn tubes, used only if the pictures are missing. */
    private void drawTubesDrawn(Canvas c, Now n) {
        blob(c, 640, 210, 360, 150, P.glow);
        float x = tools(c, 32, 30, 50, 17, heebo4, P.ink, P.acc, 16, (cv, b, warn) -> {
            box(cv, b.left, b.top, b.right, b.bottom, 10, P.key);
            line(cv, b.left, b.top, b.right, b.bottom, 10, warn ? 0xFFFFAA3C : P.chipLine, 1.5f);
        });
        x += 6;
        lamp(c, x + 7, 55, n.stereo, P.ok);
        x += 22 + text(c, "סטריאו", x + 22, 61, 17, heebo4, n.stereo ? P.ink : P.dim, Paint.Align.LEFT) + 16;
        lamp(c, x + 7, 55, n.af, P.acc);
        float aw = text(c, "AF", x + 22, 61, 17, heebo4, n.af ? P.ink : P.dim, Paint.Align.LEFT);
        add(x - 6, 26, x + 22 + aw + 8, 84, () -> ctl.setAfWanted(!core.afOn()), null);
        header(c, n, 44, heebo7, P.ink, P.dim, heebo4, x + 22 + aw + 30);

        knobColumn(c, 82, 120, 92, 66, false, P.chipLine, P.knob0, P.knob1, P.acc, P.dim, heebo4);
        knobColumn(c, 1198, 120, 92, 66, true, P.chipLine, P.knob0, P.knob1, P.acc, P.dim, heebo4);

        // meter on the left, the tubes on the right of it
        String fq = n.freq;
        int digits = 0;
        for (int i = 0; i < fq.length(); i++) if (fq.charAt(i) != '.') digits++;
        float tubeW = digits > 3 ? 84 : 96, tubeH = 158, dotW = fq.indexOf('.') >= 0 ? 30 : 0;
        float tubesW = digits * tubeW + (fq.length() - 1) * 10 + dotW + 66;
        float meterW = 250, total = meterW + 44 + tubesW;
        float mx = 640 - total / 2, top = 108 + (250 - 176) / 2f;
        meter(c, mx, top, n.meter);
        float tx = mx + meterW + 44, ty = 108 + (250 - tubeH) / 2f;
        for (int i = 0; i < fq.length(); i++) {
            char ch = fq.charAt(i);
            if (ch == '.') {
                if (night) tp.setShadowLayer(16, 0, 0, alpha(0xFFFF8C28, 0.9f));
                text(c, ".", tx + 10, ty + tubeH - 10, 90, oswald3, P.acc2, Paint.Align.CENTER);
                tp.clearShadowLayer();
                tx += dotW + 10;
                continue;
            }
            // glass tube
            p.reset();
            p.setAntiAlias(true);
            path.reset();
            float rr = tubeW / 2;
            path.moveTo(tx, ty + tubeH - 14);
            path.lineTo(tx, ty + rr);
            path.arcTo(new RectF(tx, ty, tx + tubeW, ty + tubeW), 180, 180);
            path.lineTo(tx + tubeW, ty + tubeH - 14);
            path.quadTo(tx + tubeW, ty + tubeH, tx + tubeW - 14, ty + tubeH);
            path.lineTo(tx + 14, ty + tubeH);
            path.quadTo(tx, ty + tubeH, tx, ty + tubeH - 14);
            path.close();
            p.setShader(new LinearGradient(0, ty, 0, ty + tubeH, P.glass, alpha(P.glass, Color.alpha(P.glass) / 255f * 0.2f), Shader.TileMode.CLAMP));
            c.drawPath(path, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(P.glassLine);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            if (night) tp.setShadowLayer(18, 0, 0, alpha(0xFFFF8C28, 0.95f));
            else tp.setShadowLayer(10, 0, 0, alpha(0xFFFF8C28, 0.45f));
            text(c, String.valueOf(ch), tx + tubeW / 2, ty + tubeH / 2 + 38, 110, oswald3, P.acc2, Paint.Align.CENTER);
            tp.clearShadowLayer();
            tx += tubeW + 10;
        }
        text(c, n.unit, tx + 4, ty + tubeH - 8, 24, oswald3, P.dim, Paint.Align.LEFT);
        add(mx + meterW + 30, ty, tx + 60, ty + tubeH, a::askFrequency, null);

        ruler(c, new RectF(180, 364, 1100, 416), 40, P.tick, P.minor, P.dim, oswald3, 15, P.acc, night ? P.acc : 0, P.ok);

        lists(c, 400, 1248, 428, 46, 18, 18, heebo7, heebo4, P.ink, P.dim,
                (cv, b, on) -> {
                    if (on) box(cv, b.left, b.top, b.right, b.bottom, 10, P.keyOn);
                    line(cv, b.left, b.top, b.right, b.bottom, 10, on ? P.acc : P.chipLine, 1.5f);
                },
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, 10, P.chipLine, 1.5f));

        strip(c, new RectF(32, 488, 1248, 604), 5, 1, 10, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 12, P.chipLine, 1.5f); text(cv, "+", b.centerX(), b.centerY() + 12, 34, heebo3, P.dim, Paint.Align.CENTER); return; }
            box(cv, b.left, b.top, b.right, b.bottom, 12, on ? P.keyOn : P.key);
            if (manual) dashed(cv, b.left, b.top, b.right, b.bottom, 12, P.acc, 1.5f);
            else line(cv, b.left, b.top, b.right, b.bottom, 12, on ? P.acc : P.chipLine, 1.5f);
            lamp(cv, b.right - 19, b.top + 17, on, P.acc);
            for (int i = 0; i < more && i < 3; i++) lamp(cv, b.left + 16 + i * 12, b.top + 17, true, P.ok, 4);
            if (more > 0) text(cv, "+" + more, b.left + 16 + Math.min(3, more) * 12, b.top + 22, 13, heebo4, P.ok, Paint.Align.LEFT);
            textFit(cv, st.label(), b.centerX(), b.centerY() + 4, 25, heebo7, P.ink, Paint.Align.CENTER, b.width() - 24);
            float tw = measure(freq, 17, heebo4);
            float gx = b.centerX() + (tw + 10 + 25) / 2;
            text(cv, freq, gx, b.centerY() + 34, 17, heebo4, P.dim, Paint.Align.RIGHT);
            bars(cv, gx - tw - 10, b.centerY() + 32, level, P.keyDim, P.barOff, 14);
        });
        posbar(c, 490, 668, 300, P.track, P.acc);
    }

    private void lamp(Canvas c, float cx, float cy, boolean on, int color) { lamp(c, cx, cy, on, color, 7); }

    private void lamp(Canvas c, float cx, float cy, boolean on, int color, float rad) {
        p.reset();
        p.setAntiAlias(true);
        if (on) p.setShadowLayer(rad * 1.4f, 0, 0, color);
        p.setColor(on ? color : P.lampOff);
        c.drawCircle(cx, cy, rad, p);
        p.clearShadowLayer();
    }

    /** The cream reception meter with a red needle (0 – 10). */
    private void meter(Canvas c, float x, float y, float v) {
        float w = 250, h = 176;
        box(c, x - 6, y - 6, x + w + 6, y + h + 6, 18, 0xFF2A2018);
        boxV(c, x, y, x + w, y + h, 14, 0xFFF2E6CC, 0xFFE6D4AE);
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(0xFF3A2A1A);
        r.set(x + 22, y + 22, x + w - 22, y + 222);
        c.drawArc(r, 215, 110, false, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "0", x + 30, y + 78, 16, oswald3, 0xFF3A2A1A, Paint.Align.CENTER);
        text(c, "5", x + w / 2, y + 44, 16, oswald3, 0xFF3A2A1A, Paint.Align.CENTER);
        text(c, "10", x + w - 32, y + 78, 16, oswald3, 0xFFB0281A, Paint.Align.CENTER);
        float pcx = x + w / 2, pcy = y + 130;
        float ang = (float) Math.toRadians(-55 + 110 * Math.max(0, Math.min(1, v)));
        p.setColor(0xFFB0281A);
        p.setStrokeWidth(4);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(pcx, pcy, pcx + (float) Math.sin(ang) * 86, pcy - (float) Math.cos(ang) * 86, p);
        p.setColor(0xFF2A2018);
        c.drawCircle(pcx, pcy, 12, p);
        text(c, "איכות קליטה", x + w / 2, y + h - 10, 14, heebo4, 0xFF6A5440, Paint.Align.CENTER);
    }

    // =================================================================== B · LCD
    private void drawLcd(Canvas c, Now n) {
        if (art("lcd/screen") == null) { drawLcdDrawn(c, n); return; }
        final int INK = 0xFF18260A, GLOW = 0xFF9BDC3A, LIGHT = 0xFFDCDCDC, DIM = 0xFF9A9A9A;
        // top: the tools as square black keys, the lists as grey rubber keys
        float x = 36;
        int[] kinds = {GEAR, LIST, ctl.scanning ? STOP : SCAN};
        Runnable[] runs = {a::showSettings, a::showDirectory, this::scanTap};
        for (int i = 0; i < 3; i++) {
            RectF b = new RectF(x, 24, x + 70, 94);
            boolean down = pressedOn(b), warn = i == 2 && ctl.scanning;
            pic(c, art(down ? "lcd/sq_down" : (warn ? "lcd/sq_on" : "lcd/sq")), b.left, b.top, b.right, b.bottom, artPaint(1f, 1f));
            icon(c, kinds[i], b.centerX(), b.centerY() + (down ? 2 : 0), 26, warn ? GLOW : LIGHT, 2.2f);
            add(b.left - 4, b.top - 4, b.right + 4, b.bottom + 4, runs[i], null);
            x = b.right + 14;
        }
        lists(c, x + 30, 1244 + E, 30, 58, 19, 24, heebo7, heebo5, 0xFFEFFFD8, LIGHT,
                (cv, b, on) -> nine(cv, art(on ? "lcd/key_on" : (pressedOn(b) ? "lcd/key_down" : "lcd/key")), 60, b.left, b.top, b.right, b.bottom, 22, true, artPaint(1f, 1f)),
                (cv, b, on) -> nine(cv, art("lcd/key"), 60, b.left, b.top, b.right, b.bottom, 22, true, artPaint(1f, 0.8f)));

        // the LCD itself, lit green, with unlit segments behind the digits
        float L = 200, T = 112, R = 1076 + E, B = 366;
        nine(c, art("lcd/screen"), 100, L, T, R, B, 62, true, artPaint(1f, 1f));
        float il = L + 70, ir = R - 70;
        String band = n.am ? "AM" : "FM" + (core.band + 1);
        float fx = il;
        fx += text(c, band, fx, T + 72, 22, mono, INK, Paint.Align.LEFT) + 18;
        fx += text(c, "ST", fx, T + 72, 22, mono, alpha(INK, n.stereo ? 1f : 0.25f), Paint.Align.LEFT) + 18;
        text(c, "LOC", fx, T + 72, 22, mono, alpha(INK, n.loc ? 1f : 0.25f), Paint.Align.LEFT);
        String ghost = n.am ? "8888" : "188.8";
        String shown = n.freq;
        while (shown.length() < ghost.length()) shown = " " + shown;
        float digitsRight = il + 520;
        // everything inside the glass ends by T + 212: lower down the frame hides it
        text(c, ghost, digitsRight, T + 184, 128, mono, alpha(0xFF3C5A0C, 0.22f), Paint.Align.RIGHT);
        text(c, shown, digitsRight, T + 184, 128, mono, INK, Paint.Align.RIGHT);
        text(c, n.unit, digitsRight + 10, T + 184, 24, mono, INK, Paint.Align.LEFT);
        add(il, T + 70, digitsRight + 70, T + 200, a::askFrequency, null);
        // the name on the right of the glass, the station's text under it
        float nameW = ir - (digitsRight + 110);
        float nameSize = fitSize(n.name, 50, heebo8, nameW);
        boolean hasMore = n.counter != null && n.counter[1] > 1;
        text(c, n.name, ir, T + 126, nameSize, heebo8, n.noConn ? 0xFF8A3A0A : (n.guess ? alpha(INK, 0.7f) : INK), Paint.Align.RIGHT);
        add(ir - nameW, T + 80, ir + 10, T + 140, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, ir, T + 168, n, 17, heebo7, alpha(INK, 0.08f), INK, INK, 6, Paint.Align.RIGHT);
        else textFit(c, n.sub, ir, T + 162, 18, heebo5, alpha(INK, 0.85f), Paint.Align.RIGHT, nameW);
        if (hasMore && n.pill == null) moreFreq(c, ir, T + 192, Paint.Align.RIGHT, n, heebo7, alpha(INK, 0.1f), alpha(INK, 0.55f), INK);
        // the lamps and the signal, beside the glass
        float lx = R + 24;
        pic(c, art(n.stereo ? "lcd/led_on" : "lcd/led"), lx, T + 14, lx + 44, T + 58, artPaint(1f, 1f));
        text(c, "STEREO", lx + 52, T + 44, 15, heebo7, n.stereo ? 0xFFB8FF5A : DIM, Paint.Align.LEFT);
        pic(c, art(n.af ? "lcd/led_on" : "lcd/led"), lx, T + 74, lx + 44, T + 118, artPaint(1f, 1f));
        float afw = text(c, "AF", lx + 52, T + 104, 15, heebo7, n.af ? 0xFFB8FF5A : DIM, Paint.Align.LEFT);
        add(lx - 6, T + 66, lx + 60 + afw, T + 124, () -> ctl.setAfWanted(!core.afOn()), null);
        Bitmap sb = art("lcd/bars");
        if (sb != null) {
            float bw = 1244 + E - lx, bh = bw * sb.getHeight() / sb.getWidth();
            pic(c, sb, lx, T + 150, lx + bw, T + 150 + bh, artPaint(1f, 1f));
            // lit cells for the reception
            int cells = 11, lit = Math.round(n.level / 4f * cells);
            float cw = bw * 0.82f / cells, cx0 = lx + bw * 0.06f;
            for (int i = 0; i < lit; i++) box(c, cx0 + i * (bw * 0.88f / cells), T + 150 + bh * 0.25f, cx0 + i * (bw * 0.88f / cells) + cw * 0.8f, T + 150 + bh * 0.72f, 1, alpha(GLOW, 0.85f));
        }

        // tuning: knobs for seek, rocker keys for step, the green segment band between them
        RectF kl = new RectF(30, 392, 122, 484), kr = new RectF(1158 + E, 392, 1250 + E, 484);
        RectF sl = new RectF(136, 412, 236, 466), srr = new RectF(1044 + E, 412, 1144 + E, 466);
        for (RectF b : new RectF[]{kl, kr}) {
            boolean down = pressedOn(b);
            pic(c, art(b == kl ? (down ? "lcd/knob_l_on" : "lcd/knob_l") : (down ? "lcd/knob_r_on" : "lcd/knob_r")), b.left, b.top, b.right, b.bottom, artPaint(1f, 1f));
        }
        for (RectF b : new RectF[]{sl, srr}) {
            boolean down = pressedOn(b);
            nine(c, art(down ? "lcd/rocker_down" : "lcd/rocker"), 60, b.left, b.top, b.right, b.bottom, 20, true, artPaint(1f, 1f));
            text(c, b == sl ? "‹ 0.1" : "0.1 ›", b.centerX(), b.centerY() + 7, 18, mono, LIGHT, Paint.Align.CENTER);
        }
        seekStepHits(kl, sl, kr, srr);
        lcdBar(c, new RectF(262, 418, 1018 + E, 452), GLOW);

        // the keys sit on the black panel with its screws
        nine(c, art("lcd/panel"), 120, 18, 498, 1262 + E, 706, 66, true, artPaint(1f, 1f));
        strip(c, new RectF(84, 530, 1196 + E, 666), 5 + (int) (E / 240), 1, 16, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                nine(cv, art("lcd/key"), 60, b.left, b.top, b.right, b.bottom, 24, true, artPaint(0.6f, 0.6f));
                text(cv, "+", b.centerX(), b.centerY() + 12, 34, mono, DIM, Paint.Align.CENTER);
                return;
            }
            boolean down = pressedOn(b);
            nine(cv, art(down ? "lcd/key_down" : (on ? "lcd/key_on" : "lcd/key")), 60, b.left, b.top, b.right, b.bottom, 24, true, artPaint(1f, 1f));
            if (manual && !on) nine(cv, art("lcd/key_on"), 60, b.left, b.top, b.right, b.bottom, 24, true, artPaint(1f, 0.35f));
            int ki = on ? 0xFFEFFFD8 : LIGHT, sub = on ? 0xFFB6FF6A : DIM;
            text(cv, String.valueOf(slot + 1), b.right - 18, b.top + 26, 15, mono, alpha(sub, 0.8f), Paint.Align.RIGHT);
            // the key's face sits above its lip: the words a little higher than the middle
            textFit(cv, st.label(), b.centerX(), b.centerY() - 2, 26, heebo7, ki, Paint.Align.CENTER, b.width() - 28);
            String mr = more > 0 ? "+" + more + "  " : "";
            text(cv, mr + freq, b.centerX(), b.bottom - 26, 18, mono, sub, Paint.Align.CENTER);
            bars(cv, b.left + 16 + 4 * 4 + 3 * 3, b.top + 26, level, sub, alpha(sub, 0.25f), 13);
        });
        posbar(c, 490 + H2, 690, 300, 0x33FFFFFF, GLOW);
    }

    /** The first drawn LCD, used only if its pictures are missing. */
    private void drawLcdDrawn(Canvas c, Now n) {
        // rubber keys on the sides: seek tall, step short
        RectF sl = new RectF(32, 22, 124, 232), tl = new RectF(32, 246, 124, 398);
        RectF sr = new RectF(1156 + E, 22, 1248 + E, 232), tr = new RectF(1156 + E, 246, 1248 + E, 398);
        for (RectF b : new RectF[]{sl, tl, sr, tr}) {
            box(c, b.left, b.top + 4, b.right, b.bottom + 4, 16, P.keyShadow);
            boxV(c, b.left, b.top, b.right, b.bottom, 16, P.knob0, P.knob1);
        }
        icon(c, SEEK_L, sl.centerX(), sl.centerY() - 10, 36, P.ink, 2.4f);
        icon(c, SEEK_R, sr.centerX(), sr.centerY() - 10, 36, P.ink, 2.4f);
        icon(c, STEP_L, tl.centerX(), tl.centerY() - 10, 30, P.ink, 2.4f);
        icon(c, STEP_R, tr.centerX(), tr.centerY() - 10, 30, P.ink, 2.4f);
        for (RectF b : new RectF[]{sl, sr}) text(c, "חיפוש", b.centerX(), b.centerY() + 30, 15, heebo4, P.dim, Paint.Align.CENTER);
        for (RectF b : new RectF[]{tl, tr}) text(c, "צעד", b.centerX(), b.centerY() + 28, 15, heebo4, P.dim, Paint.Align.CENTER);
        seekStepHits(sl, tl, sr, tr);

        // the LCD
        box(c, 144, 22, 1136 + E, 398, 18, P.frame);
        boxV(c, 158, 36, 1122 + E, 384, 8, P.lcd0, P.lcd1);
        int ink = P.lcdInk;
        String band = n.am ? "AM" : "FM" + (core.band + 1);
        float fx = 186;
        fx += text(c, band, fx, 70, 21, mono, ink, Paint.Align.LEFT) + 18;
        fx += text(c, "ST", fx, 70, 21, mono, alpha(ink, n.stereo ? 1f : 0.3f), Paint.Align.LEFT) + 18;
        float afx = fx;
        fx += text(c, "AF", fx, 70, 21, mono, alpha(ink, n.af ? 1f : 0.3f), Paint.Align.LEFT) + 18;
        add(afx - 8, 44, afx + 34, 82, () -> ctl.setAfWanted(!core.afOn()), null);
        text(c, "LOC", fx, 70, 21, mono, alpha(ink, n.loc ? 1f : 0.3f), Paint.Align.LEFT);
        if (n.counter != null && n.counter[1] > 1) text(c, "עוד " + (n.counter[1] - 1) + " תדרים", 1094 + E, 70, 21, heebo5, ink, Paint.Align.RIGHT);
        // big digits with their unlit segments behind
        String ghost = n.am ? "8888" : "188.8";
        String shown = n.freq;
        while (shown.length() < ghost.length()) shown = " " + shown;
        float digitsRight = 600 + H2;
        tp.setTypeface(mono);
        tp.setTextSize(150);
        text(c, ghost, digitsRight, 300, 150, mono, alpha(ink, 0.10f), Paint.Align.RIGHT);
        text(c, shown, digitsRight, 300, 150, mono, ink, Paint.Align.RIGHT);
        text(c, n.unit, digitsRight + 8, 300, 22, mono, ink, Paint.Align.LEFT);
        add(180 + H2, 160, 640 + H2, 310, a::askFrequency, null);
        // name and text on the right
        float nameSize = fitSize(n.name, 58, heebo8, 430);
        text(c, n.name, 1094 + E, 258, nameSize, heebo8, n.noConn ? 0xFF8A3A0A : ink, Paint.Align.RIGHT);
        add(660 + E, 200, 1100 + E, 270, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, 1094 + E, 298, n, 18, heebo7, alpha(ink, 0.08f), ink, ink, 6, Paint.Align.RIGHT);
        else textFit(c, n.sub, 1094 + E, 296, 21, heebo5, ink, Paint.Align.RIGHT, 430);
        // segment bar across the band; tap or drag tunes, like a scale
        lcdBar(c, new RectF(200, 336, 1080 + E, 362), ink);

        // lists on the right, the tools on the left
        float tx = tools(c, 32, 412, 46, 17, heebo4, P.dim, P.dim, 16, (cv, b, warn) -> {
            box(cv, b.left, b.top + 3, b.right, b.bottom + 3, 23, P.brassLine);
            box(cv, b.left, b.top, b.right, b.bottom, 23, P.tray);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 23, 0xFFFFAA3C, 1.5f);
        });
        lists(c, tx + 30, 1248 + E, 412, 46, 18, 18, heebo7, heebo4, P.lcdInk, P.dim,
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 23, on ? P.chipOn : P.chip),
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 23, P.chip));

        strip(c, new RectF(32, 472, 1248 + E, 604), 5 + (int) (E / 240), 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 14, alpha(P.dim, 0.5f), 1.5f); text(cv, "+", b.centerX(), b.centerY() + 12, 34, mono, P.dim, Paint.Align.CENTER); return; }
            if (on) {
                boxV(cv, b.left, b.top, b.right, b.bottom, 14, P.lcd0, P.lcd1);
            } else {
                box(cv, b.left, b.top + 4, b.right, b.bottom + 4, 14, P.keyShadow);
                boxV(cv, b.left, b.top, b.right, b.bottom, 14, P.key, P.keyOn);
                if (manual) line(cv, b.left, b.top, b.right, b.bottom, 14, P.manual, 2);
            }
            int ki = on ? P.lcdInk : P.ink;
            if (more > 0) text(cv, "+" + more, b.left + 12, b.top + 26, 17, mono, ki, Paint.Align.LEFT);
            text(cv, String.valueOf(slot + 1), b.centerX(), b.top + 34, 17, mono, alpha(ki, 0.75f), Paint.Align.CENTER);
            textFit(cv, st.label(), b.centerX(), b.centerY() + 16, 25, heebo7, ki, Paint.Align.CENTER, b.width() - 20);
            text(cv, freq, b.centerX(), b.bottom - 18, 18, mono, alpha(ki, 0.85f), Paint.Align.CENTER);
        });
        posbar(c, 490 + H2, 638, 300, P.track, P.thumb);
    }

    /** LCD segments from the bottom of the band to the top, lit up to the playing frequency. */
    private void lcdBar(Canvas c, RectF b, int ink) {
        boolean am = core.isAm();
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        int f = dragPreview > 0 ? dragPreview : shownFreq;
        int segs = 41;
        float w = 10, g = (b.width() - segs * w) / (segs - 1);
        for (int i = 0; i < segs; i++) {
            float x = b.left + i * (w + g);
            int raw = min + (max - min) * i / (segs - 1);
            boolean lit = f > 0 && raw <= f;
            float h = i % 4 == 1 ? 18 : 12;
            box(c, x, b.bottom - h, x + w, b.bottom, 0, alpha(ink, lit ? 1f : 0.12f));
        }
        // the bar acts as a scale: same touch area and rate as the others
        rulerRect.set(b.left, b.top - 14, b.right, b.bottom + 6);
        ppr = b.width() / (float) Math.max(1, max - min);
    }

    // =================================================================== C · טרנזיסטור
    /**
     * טרנזיסטור, from the GPT parts: cream tiles (lit = glossy red, empty = dark with a stitch),
     * chrome pills, a red speaker panel with the station window, signal bars, the next-frequency
     * pill, chrome seek pills and round step knobs. Night: a dark display in a glowing bezel.
     */
    private void drawTransistor(Canvas c, Now n) {
        if (art("transistor/speaker") == null) { drawTransistorDrawn(c, n); return; }
        final int INK = 0xFF2A1C16, RED = 0xFFB5121B, DARK = 0xFF1E1E1E;
        final float dk = night ? 0.72f : 1f;
        // the keys sit in a dark tray set into the case
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0xFF231F1C);
        c.drawRoundRect(18, 86, 818 + E, 672, 24, 24, p);
        p.setShader(new LinearGradient(0, 86, 0, 120, 0x99000000, 0, Shader.TileMode.CLAMP));
        c.drawRoundRect(18, 86, 818 + E, 672, 24, 24, p);
        p.setShader(null);
        line(c, 15, 83, 821 + E, 675, 27, night ? 0xFF9C927E : 0xFFD8CCB2, 4);

        // left top: chrome tools, the lists as cream pills (the active one lit chrome)
        // cream keys, by day and by night (no silver): the active list carries a red line
        float tx = tools(c, 26, 20, 56, 18, rubik6, INK, RED, 18, (cv, b, warn) -> {
            boolean down = pressedOn(b);
            nine(cv, art("transistor/pill"), 80, b.left, b.top + (down ? 2 : 0), b.right, b.bottom + (down ? 2 : 0), 26, true, artPaint(dk * (down ? 0.88f : 1f), 1f));
            if (warn) line(cv, b.left + 4, b.top + 4, b.right - 4, b.bottom - 4, 22, 0xFFFFAA3C, 2);
        });
        lists(c, tx + 14, 810 + E, 20, 56, 18, 22, rubik6, rubik4, RED, INK,
                (cv, b, on) -> {
                    nine(cv, art("transistor/pill"), 80, b.left, b.top, b.right, b.bottom, 26, true, artPaint(on ? 1f : dk * 0.92f, 1f));
                    if (on) box(cv, b.left + 22, b.bottom - 9, b.right - 22, b.bottom - 5, 2, RED);
                },
                (cv, b, on) -> pic(cv, art("transistor/knob_cream"), b.centerX() - 28, b.centerY() - 28, b.centerX() + 28, b.centerY() + 28, artPaint(dk, 1f)));

        // the station tiles, 4 × 2
        strip(c, new RectF(36, 100, 800 + E, 656), 4 + (int) (E / 200), 2, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                nine(cv, art("transistor/tile_empty"), 90, b.left, b.top, b.right, b.bottom, 34, true, artPaint(night ? 0.8f : 1f, 1f));
                text(cv, "+", b.centerX(), b.centerY() + 16, 46, rubik4, 0xFFEFE4D2, Paint.Align.CENTER);
                return;
            }
            boolean down = pressedOn(b);
            float dy = down ? 3 : 0;
            if (on) blob(cv, b.centerX(), b.centerY(), b.width() * 0.75f, b.height() * 0.62f, alpha(0xFFFF281E, night ? 0.45f : 0.25f));
            nine(cv, art(on ? "transistor/tile_on" : "transistor/tile"), on ? 96 : 90, b.left, b.top + dy, b.right, b.bottom + dy, 36, true,
                    artPaint((night && !on ? 0.78f : 1f) * (down ? 0.9f : 1f), 1f));
            if (manual) line(cv, b.left + 14, b.top + 14 + dy, b.right - 14, b.bottom - 14 + dy, 22, alpha(RED, 0.8f), 2.5f);
            int ink = on ? 0xFFFFFFFF : INK;
            text(cv, String.valueOf(slot + 1), b.right - 40, b.top + 50 + dy, 18, rubik4, alpha(ink, 0.55f), Paint.Align.RIGHT);
            if (more > 0) {
                String m = "+" + more;
                float mw = measure(m, 13, rubik8) + 10;
                box(cv, b.left + 30, b.top + 32 + dy, b.left + 30 + Math.max(26, mw), b.top + 54 + dy, 11, on ? 0xFFFFFFFF : RED);
                text(cv, m, b.left + 30 + Math.max(26, mw) / 2, b.top + 48 + dy, 13, rubik8, on ? RED : 0xFFFFFFFF, Paint.Align.CENTER);
            }
            float ns = fitSize(st.label(), 27, rubik8, b.width() - 68);
            text(cv, st.label(), b.right - 34, b.bottom - 84 + dy, ns, rubik8, ink, Paint.Align.RIGHT);
            float fw = text(cv, freq, b.right - 34, b.bottom - 50 + dy, 21, rubik4, ink, Paint.Align.RIGHT);
            bars(cv, b.right - 34 - fw - 8, b.bottom - 52 + dy, level, alpha(ink, 0.9f), alpha(ink, 0.25f), 18);
        });
        posbar(c, 318 + H2, 664, 200, 0x33FFFFFF, RED);

        // the red speaker panel
        float px = 830 + E, py = 14, pw = 426, ph = 692;
        p.reset();
        p.setColor(0x02000000);
        p.setShadowLayer(22, 0, 14, night ? 0x99000000 : 0x4D000000);
        r.set(px + 10, py + 10, px + pw - 10, py + ph - 10);
        c.drawRoundRect(r, 50, 50, p);
        p.clearShadowLayer();
        nine(c, art("transistor/speaker"), 120, px, py, px + pw, py + ph, 62, true, artPaint(night ? 0.82f : 1f, 1f));
        // stereo · AF
        tp.setShadowLayer(2, 0, 1, 0x99000000);
        tp.setLetterSpacing(0.12f);
        float aw = engraved(c, "AF", px + 40, py + 84, 14, rubik8, n.af ? 0xFFFFE9E3 : 0x80FFE9E3);
        tp.setTextAlign(Paint.Align.LEFT);
        float sw = measure("STEREO", 14, rubik8) * 1.12f;
        engraved(c, "STEREO", px + pw - 40 - sw, py + 84, 14, rubik8, n.stereo ? 0xFFFFE9E3 : 0x80FFE9E3);
        tp.setLetterSpacing(0);
        tp.clearShadowLayer();
        if (n.stereo) {
            p.reset(); p.setAntiAlias(true); p.setColor(0xFFFFFFFF); p.setShadowLayer(8, 0, 0, 0xFFFFFFFF);
            c.drawCircle(px + pw - 40 - sw - 12, py + 79, 4, p);
            p.clearShadowLayer();
        }
        add(px + 30, py + 60, px + 50 + aw, py + 96, () -> ctl.setAfWanted(!core.afOn()), null);

        // the station window (night: a dark display in the glowing bezel)
        float dx = px + 34, dy = py + 100, dw = pw - 68, dh = 186;
        int nc, fc, rc;
        if (night) {
            boxV(c, dx, dy, dx + dw, dy + dh, 30, 0xFF2A0C0C, 0xFF0B0505);
            nine(c, art("transistor/bezel"), 120, dx - 6, dy - 6, dx + dw + 6, dy + dh + 6, 40, false, artPaint(1f, 1f));
            nc = 0xFFFFE3D6; fc = 0xFFFF4A3A; rc = 0xB3FFD2C8;
        } else {
            nine(c, art("transistor/window"), 70, dx, dy, dx + dw, dy + dh, 30, true, artPaint(1f, 1f));
            nc = INK; fc = RED; rc = 0xA62A1C16;
        }
        float ns = fitSize(n.name, 40, rubik8, dw - 52);
        text(c, n.name, dx + dw - 26, dy + 66, ns, rubik8, n.noConn ? 0xFFFFAA3C : nc, Paint.Align.RIGHT);
        add(dx, dy, dx + dw, dy + 76, this::nameTap, a::showFrequencies);
        if (night) tp.setShadowLayer(12, 0, 0, 0xCCFF3C28);
        float fq = text(c, n.freq, dx + 26, dy + 132, 50, rubik8, fc, Paint.Align.LEFT);
        tp.clearShadowLayer();
        add(dx, dy + 82, dx + 40 + fq, dy + 140, a::askFrequency, null);
        if (!n.sub.startsWith("תדר נוסף")) textFit(c, n.sub, dx + dw - 26, dy + 128, 16, rubik4, rc, Paint.Align.RIGHT, dw - fq - 70);
        ruler(c, new RectF(dx + 26, dy + 140, dx + dw - 26, dy + 178), 16, nc, alpha(nc, 0.4f), rc, rubik4, 11, fc, night ? 0x99FF3C28 : 0, 0);

        // signal: the GPT bars, lit up to the level
        Bitmap bars = art("transistor/bars");
        if (bars != null) {
            float bl = px + pw / 2 - 70, bt = py + 304, bwid = 140, bh = 84;
            pic(c, bars, bl, bt, bl + bwid, bt + bh, artPaint(1f, 0.28f));
            c.save();
            c.clipRect(bl, bt, bl + bwid * Math.max(0, Math.min(4, n.level)) / 4f, bt + bh);
            pic(c, bars, bl, bt, bl + bwid, bt + bh, artPaint(1f, 1f));
            c.restore();
        }

        // the station's other frequency (or a suggestion) on a cream pill
        String tag = n.pill != null ? n.pill : (n.counter != null ? "‹ עוד תדר · " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1] : null);
        if (tag != null) {
            RectF tb = new RectF(px + 46, py + 404, px + pw - 46, py + 462);
            boolean down = pressedOn(tb);
            nine(c, art("transistor/pill"), 80, tb.left, tb.top + (down ? 2 : 0), tb.right, tb.bottom + (down ? 2 : 0), 28, true, artPaint(down ? 0.9f : 1f, 1f));
            float ts = fitSize(tag, 19, rubik6, tb.width() - 50);
            text(c, tag, tb.centerX(), tb.centerY() + 7, ts, rubik6, RED, Paint.Align.CENTER);
            if (n.pill != null) add(tb.left, tb.top, tb.right, tb.bottom, n.pillTap, n.pillHold);
            else add(tb.left, tb.top, tb.right, tb.bottom, ctl::nextFrequencyOfCurrent, a::showFrequencies);
        }

        // seek: chrome pills; step: round chrome knobs
        RectF sd = new RectF(px + 46, py + 478, px + 212, py + 544), su = new RectF(px + pw - 212, py + 478, px + pw - 46, py + 544);
        for (RectF b : new RectF[]{sd, su}) {
            boolean down = pressedOn(b);
            nine(c, art("transistor/chrome"), 80, b.left, b.top + (down ? 2 : 0), b.right, b.bottom + (down ? 2 : 0), 30, true, artPaint(down ? 0.85f : 1f, 1f));
            icon(c, b == sd ? SEEK_L : SEEK_R, b.centerX(), b.centerY() + (down ? 2 : 0), 30, DARK, 2.8f);
        }
        RectF td = new RectF(px + 74, py + 556, px + 166, py + 648), tu = new RectF(px + pw - 166, py + 556, px + pw - 74, py + 648);
        for (RectF b : new RectF[]{td, tu}) {
            boolean down = pressedOn(b);
            blob(c, b.centerX(), b.bottom - 4, 44, 10, 0x66000000);
            pic(c, art("transistor/knob"), b.left + (down ? 3 : 0), b.top + (down ? 3 : 0), b.right - (down ? 3 : 0), b.bottom - (down ? 3 : 0), artPaint(down ? 0.88f : 1f, 1f));
            icon(c, b == td ? STEP_L : STEP_R, b.centerX(), b.centerY(), 30, DARK, 2.8f);
            text(c, "0.1", b.centerX(), b.bottom + 16, 15, rubik8, 0xFFFFE9E3, Paint.Align.CENTER);
        }
        seekStepHits(sd, td, su, tu);
        caseFrame(c, 14, night ? 0xFF3A2C24 : 0xFF5A4334, night ? 0xFF1E1612 : 0xFF33251C, 0xFFC9C2B4);
    }

    /**
     * A frame over the whole screen, like the wood of the retro set: a band of {@code band}
     * from the edges, rounded inside, with a thin bright line where it meets the face.
     */
    private void caseFrame(Canvas c, float band, int top, int bottom, int edge) {
        float W = DW + E, H = DH;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(-40, -40, W + 40, H + 40, Path.Direction.CW);
        r.set(band, band, W - band, H - band);
        path.addRoundRect(r, 28, 28, Path.Direction.CW);
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, 0, 0, H, top, bottom, Shader.TileMode.CLAMP));
        c.drawPath(path, p);
        p.setShader(null);
        path.setFillType(Path.FillType.WINDING);
        line(c, band, band, W - band, H - band, 28, edge, 2);
        line(c, band + 2, band + 2, W - band - 2, H - band - 2, 26, 0x33000000, 2);
    }

    /** The first drawn transistor, used only if its pictures are missing. */
    private void drawTransistorDrawn(Canvas c, Now n) {
        // the red radio on the right
        float L = 826, R = 1256, T = 24, B = 696;
        p.reset();
        p.setAntiAlias(true);
        p.setShadowLayer(24, 0, 10, 0x59501E14);
        p.setShader(new LinearGradient(L, T, R, B, P.body0, P.body1, Shader.TileMode.CLAMP));
        r.set(L, T, R, B);
        c.drawRoundRect(r, 34, 34, p);
        p.clearShadowLayer();
        p.setShader(null);
        // stereo · AF
        icon(c, STEREO, R - 24 - 9, 56, 18, n.stereo ? 0xFFFFFFFF : alpha(P.head, 0.5f), 2);
        text(c, "סטריאו", R - 24 - 22, 62, 15, rubik6, n.stereo ? P.head : alpha(P.head, 0.6f), Paint.Align.RIGHT);
        float afw = text(c, "AF", L + 24, 62, 15, rubik6, n.af ? P.head : alpha(P.head, 0.6f), Paint.Align.LEFT);
        if (!n.af) box(c, L + 22, 56, L + 26 + afw, 57.5f, 0, alpha(P.head, 0.6f));
        add(L + 14, 40, L + 34 + afw, 76, () -> ctl.setAfWanted(!core.afOn()), null);
        // the speaker grille, with the station card on it
        float gT = 80, gB = 500;
        box(c, L + 24, gT, R - 24, gB, 20, P.grille);
        p.reset();
        p.setAntiAlias(true);
        p.setColor(P.hole);
        for (float yy = gT + 12; yy < gB - 6; yy += 16)
            for (float xx = L + 36; xx < R - 30; xx += 16) c.drawCircle(xx, yy, 3, p);
        float cw = 320, cl = (L + R) / 2 - cw / 2, ct = (gT + gB) / 2 - 92, cb = ct + 184;
        box(c, cl - 4, ct - 4, cl + cw + 4, cb + 4, 18, P.cardLine);
        box(c, cl, ct, cl + cw, cb, 14, P.card);
        float ns = fitSize(n.name, 40, rubik8, cw - 36);
        text(c, n.name, cl + cw - 18, ct + 52, ns, rubik8, n.noConn ? 0xFFFFAA3C : P.ink, Paint.Align.RIGHT);
        add(cl, ct, cl + cw, ct + 64, this::nameTap, a::showFrequencies);
        float fq = text(c, n.freq, cl + 18, ct + 100, 36, rubik6, P.red, Paint.Align.LEFT);
        add(cl, ct + 64, cl + 30 + fq, ct + 110, a::askFrequency, null);
        if (n.pill == null) textFit(c, n.sub, cl + cw - 18, ct + 98, 15, rubik4, P.dim, Paint.Align.RIGHT, cw - fq - 60);
        box(c, cl + 18, ct + 118, cl + cw - 18, ct + 119.5f, 0, P.cardLine);
        ruler(c, new RectF(cl + 30, ct + 126, cl + cw - 30, ct + 168), 16, P.ink, P.minor, P.dim, rubik4, 12, P.red, 0, 0);
        if (n.pill != null) pill(c, (L + R) / 2, cb + 34, n, 16, rubik6, P.card, P.cardLine, P.ink, 20, Paint.Align.CENTER);
        // chrome pads: seek and step, both ways
        RectF sr = new RectF(L + 24, 520, (L + R) / 2 - 6, 596), sl = new RectF((L + R) / 2 + 6, 520, R - 24, 596);
        RectF tr = new RectF(L + 24, 608, (L + R) / 2 - 6, 684), tl = new RectF((L + R) / 2 + 6, 608, R - 24, 684);
        for (RectF b : new RectF[]{sr, sl, tr, tl}) {
            box(c, b.left, b.top + 5, b.right, b.bottom + 5, 18, P.brassLine);
            boxV(c, b.left, b.top, b.right, b.bottom, 18, P.knob0, P.knob1);
        }
        icon(c, SEEK_R, sr.centerX(), sr.centerY() - 8, 30, P.ink, 2.6f);
        icon(c, SEEK_L, sl.centerX(), sl.centerY() - 8, 30, P.ink, 2.6f);
        icon(c, STEP_R, tr.centerX(), tr.centerY() - 8, 26, P.ink, 2.6f);
        icon(c, STEP_L, tl.centerX(), tl.centerY() - 8, 26, P.ink, 2.6f);
        for (RectF b : new RectF[]{sr, sl}) text(c, "חיפוש", b.centerX(), b.bottom - 12, 13, rubik6, P.dim, Paint.Align.CENTER);
        for (RectF b : new RectF[]{tr, tl}) text(c, "צעד", b.centerX(), b.bottom - 12, 13, rubik6, P.dim, Paint.Align.CENTER);
        seekStepHits(sl, tl, sr, tr);

        // left: lists, tools, 8 big keys
        float tx = tools(c, 24, 24, 48, 16, rubik6, P.ink, P.ink, 14, (cv, b, warn) -> {
            box(cv, b.left, b.top + 3, b.right, b.bottom + 3, 24, P.brassLine);
            boxV(cv, b.left, b.top, b.right, b.bottom, 24, P.knob0, P.knob1);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 24, 0xFFFFAA3C, 1.5f);
        });
        lists(c, tx + 20, 806, 24, 48, 18, 20, rubik6, rubik4, 0xFFFFF6EE, P.chipInk,
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 24, on ? P.red : P.chip),
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, 24, P.minor, 2));
        strip(c, new RectF(24, 88, 806, 650), 4, 2, 16, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 22, P.minor, 2); text(cv, "+", b.centerX(), b.centerY() + 14, 40, rubik4, P.dim, Paint.Align.CENTER); return; }
            float dy = on ? 4 : 0;
            if (!on) box(cv, b.left, b.top + 6, b.right, b.bottom + 6, 22, P.keyShadow);
            box(cv, b.left, b.top + dy, b.right, b.bottom + dy, 22, on ? P.red : P.key);
            if (manual) line(cv, b.left, b.top, b.right, b.bottom, 22, P.red, 2);
            int ki = on ? 0xFFFFF6EE : P.keyInk;
            text(cv, String.valueOf(slot + 1), b.right - 18, b.top + 34 + dy, 22, rubik8, alpha(ki, 0.35f), Paint.Align.RIGHT);
            badge(cv, b.left + 16, b.top + 14 + dy, more, on ? 0xFFFFF6EE : P.keyInk, on ? P.red : P.key, rubik6);
            textFit(cv, st.label(), b.centerX(), b.centerY() + 8 + dy, 29, rubik8, ki, Paint.Align.CENTER, b.width() - 24);
            float tw = measure(freq, 19, rubik4);
            float gx = b.centerX() + (tw + 10 + 25) / 2;
            text(cv, freq, gx, b.centerY() + 42 + dy, 19, rubik4, alpha(ki, 0.85f), Paint.Align.RIGHT);
            bars(cv, gx - tw - 10, b.centerY() + 40 + dy, level, on ? 0xFFFFE0D6 : P.dim, on ? 0x4DFFFFFF : P.minor, 14);
        });
        posbar(c, 235, 680, 360, P.track, P.red);
    }

    // =================================================================== C · לוח מתהפך
    private void flapTile(Canvas c, float l, float t, float w, float h, String ch, Typeface f, float size, int ink) {
        float mid = t + h / 2;
        boxV(c, l, t, l + w, t + h, 6, 0xFF2A2A2E, 0xFF19191C);
        box(c, l, t + h, l + w, t + h + 2, 2, 0xFF000000);
        box(c, l, mid - 1, l + w, mid + 1, 0, 0xFF0C0C0D);
        if (!" ".equals(ch)) text(c, ch, l + w / 2, t + h / 2 + size * 0.36f, size, f, ink, Paint.Align.CENTER);
    }

    private void drawFlap(Canvas c, Now n) {
        if (art("flip/frame") == null) { drawFlapDrawn(c, n); return; }
        final int CREAM = 0xFFF3E9CF, GOLD = 0xFFFFD27A, DIM = 0xFFB9A170, BRASSDIM = 0xFF8A7B5A;
        // top: the tools as round brass buttons, the lists as black keys with a brass edge
        float x = 36;
        int[] kinds = {GEAR, LIST, ctl.scanning ? STOP : SCAN};
        Runnable[] runs = {a::showSettings, a::showDirectory, this::scanTap};
        for (int i = 0; i < 3; i++) {
            RectF b = new RectF(x, 22, x + 66, 90);
            boolean down = pressedOn(b), warn = i == 2 && ctl.scanning;
            pic(c, art(down ? "flip/brass_down" : (warn ? "flip/brass_on" : "flip/brass")), b.left, b.top, b.right, b.bottom, artPaint(1f, 1f));
            icon(c, kinds[i], b.centerX(), b.centerY(), 26, 0xFF2A2010, 2.4f);
            add(b.left - 4, b.top - 4, b.right + 4, b.bottom + 4, runs[i], null);
            x = b.right + 12;
        }
        lists(c, x + 30, 1244 + E, 28, 60, 19, 26, heebo7, heebo5, 0xFFFFF2CF, 0xFFD6C9A8,
                (cv, b, on) -> nine(cv, art(on ? "flip/key_on" : (pressedOn(b) ? "flip/key_down" : "flip/key")), 70, b.left, b.top, b.right, b.bottom, 24, true, artPaint(1f, 1f)),
                (cv, b, on) -> nine(cv, art("flip/key"), 70, b.left, b.top, b.right, b.bottom, 24, true, artPaint(1f, 0.75f)));

        // the board: the black housing with its brass trim, the name and the number on flaps
        float L = 250, T = 108, R = 1030 + E, B = 432;
        blob(c, (L + R) / 2, B - 6, (R - L) * 0.45f, 26, 0xAA000000);
        nine(c, art("flip/frame"), 170, L, T, R, B, 110, true, artPaint(1f, 1f));
        float il = L + 96, ir = R - 98, it = T + 70, ib = B - 64;
        box(c, il, it, ir, ib, 4, 0xFF0E0D0C);
        String nm = n.name;
        int cnt = Math.max(1, nm.length());
        float tw = Math.min(58, (ir - il - 24 - (cnt - 1) * 4) / cnt), th = tw * 420f / 358f;
        float rowW = cnt * tw + (cnt - 1) * 4;
        float tx = (il + ir) / 2 + rowW / 2 - tw;   // right to left
        float ny = it + 14;
        Bitmap tile = art("flip/tile");
        for (int i = 0; i < nm.length(); i++) {
            pic(c, tile, tx, ny, tx + tw, ny + th, artPaint(1f, 1f));
            String ch = String.valueOf(nm.charAt(i));
            if (!" ".equals(ch)) text(c, ch, tx + tw / 2, ny + th / 2 + tw * 0.34f, tw * 0.78f, heebo8, n.noConn ? 0xFFFFAA3C : (n.guess ? alpha(CREAM, 0.7f) : CREAM), Paint.Align.CENTER);
            tx -= tw + 4;
        }
        add(il, ny, ir, ny + th, this::nameTap, a::showFrequencies);
        String fq = n.freq;
        float fw = 64, fh = fw * 420f / 358f;
        float fy = ny + th + 12;
        float total = fq.length() * (fw + 5) - 5;
        float fx = (il + ir) / 2 - total / 2;
        for (int i = 0; i < fq.length(); i++) {
            pic(c, tile, fx, fy, fx + fw, fy + fh, artPaint(1f, 1f));
            text(c, String.valueOf(fq.charAt(i)), fx + fw / 2, fy + fh / 2 + 18, 52, oswald5, GOLD, Paint.Align.CENTER);
            fx += fw + 5;
        }
        text(c, n.unit, fx + 8, fy + fh - 10, 18, oswald5, 0xFFC9A46A, Paint.Align.LEFT);
        add((il + ir) / 2 - total / 2 - 10, fy, fx + 60, fy + fh, a::askFrequency, null);
        // the station's frequencies as dots under the board
        if (n.counter != null && n.counter[1] > 1) {
            float dx = (L + R) / 2 + (n.counter[1] - 1) * 9;
            for (int i = 0; i < n.counter[1]; i++) {
                p.reset();
                p.setAntiAlias(true);
                p.setColor(GOLD);
                p.setStyle(i == Math.max(1, n.counter[0]) - 1 ? Paint.Style.FILL : Paint.Style.STROKE);
                p.setStrokeWidth(1.6f);
                c.drawCircle(dx, B + 16, 5, p);
                dx -= 18;
            }
            p.setStyle(Paint.Style.FILL);
            add((L + R) / 2 - 60, B, (L + R) / 2 + 60, B + 32, ctl::nextFrequencyOfCurrent, a::showFrequencies);
        }
        // left of the board: the station's text; right of it: the two lamps
        if (n.pill != null) pill(c, 236, T + 120, n, 16, heebo7, alpha(GOLD, 0.12f), GOLD, CREAM, 8, Paint.Align.RIGHT);
        else textFit(c, n.sub, 236, T + 120, 18, heebo5, DIM, Paint.Align.RIGHT, 200);
        float lx = R + 30;
        pic(c, art(n.stereo ? "flip/lamp_on" : "flip/lamp"), lx, T + 60, lx + 46, T + 106, artPaint(1f, 1f));
        text(c, "STEREO", lx + 56, T + 90, 16, heebo7, n.stereo ? 0xFFFFCF6A : BRASSDIM, Paint.Align.LEFT);
        pic(c, art(n.af ? "flip/lamp_on" : "flip/lamp"), lx, T + 126, lx + 46, T + 172, artPaint(1f, 1f));
        float afw = text(c, "AF", lx + 56, T + 156, 16, heebo7, n.af ? 0xFFFFCF6A : BRASSDIM, Paint.Align.LEFT);
        add(lx - 6, T + 118, lx + 64 + afw, T + 180, () -> ctl.setAfWanted(!core.afOn()), null);

        // tuning: knobs for seek, small brass buttons for step, a brass scale between them
        RectF kl = new RectF(30, 466, 118, 558), kr = new RectF(1162 + E, 466, 1250 + E, 558);
        RectF sl = new RectF(130, 484, 186, 541), srr = new RectF(1094 + E, 484, 1150 + E, 541);
        for (RectF b : new RectF[]{kl, kr}) {
            boolean down = pressedOn(b);
            String face = (b == kl ? "flip/knob_l" : "flip/knob_r") + (down ? "_on" : "");
            pic(c, art(face), b.left, b.top, b.right, b.bottom, artPaint(1f, 1f));
        }
        for (RectF b : new RectF[]{sl, srr}) {
            boolean down = pressedOn(b);
            pic(c, art(down ? "flip/brass_down" : "flip/brass"), b.left, b.top, b.right, b.bottom, artPaint(1f, 1f));
            icon(c, b == sl ? STEP_L : STEP_R, b.centerX(), b.centerY(), 22, 0xFF2A2010, 2.6f);
        }
        seekStepHits(kl, sl, kr, srr);
        ruler(c, new RectF(206, 474, 1074 + E, 548), 34, alpha(0xFFC9A46A, 0.6f), alpha(0xFFC9A46A, 0.35f), 0xFFD6B67A, oswald5, 14, GOLD, 0xFFFF9A00, alpha(GOLD, 0.8f));

        // the keys
        strip(c, new RectF(36, 578, 1244 + E, 696), 6 + (int) (E / 200), 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) {
                nine(cv, art("flip/key"), 70, b.left, b.top, b.right, b.bottom, 26, true, artPaint(0.6f, 0.6f));
                text(cv, "+", b.centerX(), b.centerY() + 12, 34, oswald5, DIM, Paint.Align.CENTER);
                return;
            }
            boolean down = pressedOn(b);
            nine(cv, art(down ? "flip/key_down" : (on ? "flip/key_on" : "flip/key")), 70, b.left, b.top, b.right, b.bottom, 26, true, artPaint(1f, 1f));
            if (manual && !on) nine(cv, art("flip/key_on"), 70, b.left, b.top, b.right, b.bottom, 26, true, artPaint(1f, 0.35f));
            int ki = on ? 0xFFFFF2CF : 0xFFE6DCC0, sub = on ? GOLD : 0xFFA8987A;
            textFit(cv, st.label(), b.centerX(), b.centerY() + 4, 25, heebo7, ki, Paint.Align.CENTER, b.width() - 30);
            String mr = more > 0 ? "+" + more + "  " : "";
            text(cv, mr + freq, b.centerX(), b.bottom - 18, 17, oswald5, sub, Paint.Align.CENTER);
            bars(cv, b.left + 18 + 4 * 4 + 3 * 3, b.top + 26, level, sub, alpha(sub, 0.25f), 12);
        });
        posbar(c, 540 + H2, 708, 200, 0x33FFD27A, GOLD);
    }

    /** The first drawn flap board, used only if its pictures are missing. */
    private void drawFlapDrawn(Canvas c, Now n) {
        float L = 816 + E, R = 1256 + E, T = 24, B = 696;
        box(c, L, T, R, B, 22, P.panel);
        line(c, L, T, R, B, 22, P.panelLine, 1);
        tp.setLetterSpacing(0.12f);
        tp.setTypeface(oswald5);
        tp.setTextSize(16);
        tp.setColor(P.acc);
        tp.setTextAlign(Paint.Align.RIGHT);
        c.drawText("משדר עכשיו · " + (n.am ? "AM" : "FM"), R - 24, 64, tp);
        tp.setLetterSpacing(0);
        float sx = L + 24;
        sx += text(c, "STEREO", sx, 64, 16, oswald5, n.stereo ? P.ink : P.dim, Paint.Align.LEFT) + 12;
        float afw = text(c, "AF", sx, 64, 16, oswald5, n.af ? P.ink : P.dim, Paint.Align.LEFT);
        if (!n.af) box(c, sx - 1, 58, sx + afw + 1, 59.5f, 0, P.dim);
        add(sx - 8, 40, sx + afw + 8, 80, () -> ctl.setAfWanted(!core.afOn()), null);

        // the name on letter flaps: smaller flaps for a long name, so it stays one line
        String nm = n.name;
        float avail = R - L - 48;
        float tw = Math.min(44, (avail - (nm.length() - 1) * 4) / Math.max(1, nm.length()));
        float th = tw * 68 / 44f;
        float x = R - 24 - tw;
        float ny = 210;
        for (int i = 0; i < nm.length(); i++) {
            flapTile(c, x, ny, tw, th, String.valueOf(nm.charAt(i)), heebo8, tw * 0.95f, n.noConn ? 0xFFFFAA3C : 0xFFF2F2F0);
            x -= tw + 4;
        }
        add(L, ny, R, ny + th, this::nameTap, a::showFrequencies);
        // frequency flaps, right aligned under it
        String fq = n.freq;
        float fw = 70, fh = 96;
        float fx = R - 24 - measure(n.unit, 18, oswald5) - 10 - fq.length() * (fw + 6) + 6;
        float fy = ny + th + 18;
        for (int i = 0; i < fq.length(); i++) {
            flapTile(c, fx, fy, fw, fh, String.valueOf(fq.charAt(i)), oswald5, 64, 0xFFFFC93C);
            fx += fw + 6;
        }
        text(c, n.unit, fx + 4, fy + fh - 4, 18, oswald5, P.dim, Paint.Align.LEFT);
        add(R - 24 - fq.length() * (fw + 6) - 60, fy, R - 24, fy + fh, a::askFrequency, null);
        float sy = fy + fh + 34;
        if (n.pill != null) pill(c, R - 24, sy - 6, n, 17, heebo7, alpha(P.acc, 0.14f), P.acc, P.ink, 10, Paint.Align.RIGHT);
        else {
            String right = n.sub;
            String left = n.counter != null && n.counter[1] > 1 && !right.startsWith("תדר ") ? "תדר נוסף לתחנה · " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1] : "";
            float lw = left.isEmpty() ? 0 : measure(left, 18, heebo4) + 16;
            textFit(c, right, R - 24, sy, 18, heebo4, P.dim, Paint.Align.RIGHT, avail - lw);
            if (!left.isEmpty()) text(c, left, L + 24, sy, 18, heebo4, P.acc, Paint.Align.LEFT);
        }
        // seek / step pads
        RectF sr = new RectF(L + 24, 520, (L + R) / 2 - 6, 596), sl = new RectF((L + R) / 2 + 6, 520, R - 24, 596);
        RectF tr = new RectF(L + 24, 608, (L + R) / 2 - 6, 684), tl = new RectF((L + R) / 2 + 6, 608, R - 24, 684);
        for (RectF b : new RectF[]{sr, sl, tr, tl}) {
            box(c, b.left, b.top, b.right, b.bottom, 14, night ? 0xFF232326 : 0xFFFFFFFF);
            if (!night) line(c, b.left, b.top, b.right, b.bottom, 14, P.panelLine, 1);
        }
        icon(c, SEEK_R, sr.centerX(), sr.centerY() - 8, 30, P.ink, 2.4f);
        icon(c, SEEK_L, sl.centerX(), sl.centerY() - 8, 30, P.ink, 2.4f);
        icon(c, STEP_R, tr.centerX(), tr.centerY() - 8, 26, P.ink, 2.4f);
        icon(c, STEP_L, tl.centerX(), tl.centerY() - 8, 26, P.ink, 2.4f);
        for (RectF b : new RectF[]{sr, sl}) text(c, "חיפוש", b.centerX(), b.bottom - 12, 13, heebo4, P.dim, Paint.Align.CENTER);
        for (RectF b : new RectF[]{tr, tl}) text(c, "צעד", b.centerX(), b.bottom - 12, 13, heebo4, P.dim, Paint.Align.CENTER);
        seekStepHits(sl, tl, sr, tr);

        // left: lists, tools, the flap keys
        float tx = tools(c, 24, 24, 48, 16, heebo5, P.chipInk, P.acc, 14, (cv, b, warn) -> {
            box(cv, b.left, b.top, b.right, b.bottom, 10, P.chip);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 10, 0xFFFFAA3C, 1.5f);
        });
        lists(c, tx + 20, 796 + E, 24, 48, 18, 20, heebo8, heebo4, 0xFF1A1400, P.chipInk,
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 10, on ? P.thumb : P.chip),
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, 10, P.minor, 1.5f));
        strip(c, new RectF(24, 86, 796 + E, 652), 4 + (int) (E / 200), 2, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
            if (st == null) { dashed(cv, b.left, b.top, b.right, b.bottom, 12, P.minor, 1.5f); text(cv, "+", b.centerX(), b.centerY() + 14, 40, heebo4, P.dim, Paint.Align.CENTER); return; }
            float mid = b.centerY();
            boxV(cv, b.left, b.top, b.right, mid, 12, 0xFF2A2A2E, 0xFF1E1E21);
            boxV(cv, b.left, mid, b.right, b.bottom, 12, 0xFF1B1B1E, 0xFF17171A);
            box(cv, b.left, mid - 6, b.right, mid + 6, 0, 0xFF1E1E21);
            box(cv, b.left, mid - 1.5f, b.right, mid + 1.5f, 0, 0xFF0C0C0D);
            if (on) line(cv, b.left, b.top, b.right, b.bottom, 12, 0xFFFFC93C, 3);
            else if (manual) line(cv, b.left, b.top, b.right, b.bottom, 12, 0x80FFC93C, 1.5f);
            badge(cv, b.left + 12, b.top + 10, more, 0xFFFFC93C, 0xFF1A1400, oswald5);
            bars(cv, b.right - 14, b.top + 26, level, on ? 0xFFFFC93C : 0xFFB5B5BB, 0x29FFFFFF, 12);
            textFit(cv, st.label(), b.centerX(), mid - 14, 28, heebo8, 0xFFF2F2F0, Paint.Align.CENTER, b.width() - 20);
            text(cv, freq, b.centerX(), mid + 38, 24, oswald5, 0xFFFFC93C, Paint.Align.CENTER);
        });
        posbar(c, 230 + H2, 680, 360, P.track, P.thumb);
    }

    // =================================================================== touch
    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (preview) return false;
        float[] pt = {ev.getX(), ev.getY()};
        inv.mapPoints(pt);
        float x = pt[0], y = pt[1];
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x;
                downY = y;
                dragging = swiping = listSwiping = longDone = false;
                pressing = true;
                invalidate();
                scrollAt = -1;
                downScroll = scroll;
                postDelayed(longPress, 550);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !swiping && !listSwiping && Math.abs(x - downX) > 24) {   // a finger in a moving car shakes: up to 24 is still a tap
                    removeCallbacks(longPress);
                    pressing = false;
                    if (rulerRect.contains(downX, downY)) dragging = true;
                    else if (stripRect.contains(downX, downY)) { swiping = true; downScroll = scroll; downX = x; }
                    else if (listRect.contains(downX, downY) && listMax > 0) { listSwiping = true; downX = x; downScroll = listScroll; }
                }
                if (dragging) {
                    int center = dragPreview > 0 ? dragPreview : shownFreq;
                    if (center <= 0) center = core.isAm() ? 1053 : 9750;
                    int grid = core.isAm() ? 9 : 10;
                    // the LCD bar runs the other way: further right = higher
                    boolean bar = Theme.LCD.equals(id);
                    float v = bar ? center + (x - lastX) / ppr : center - (x - lastX) / ppr;
                    int snapped = Math.round(v / grid) * grid;
                    dragPreview = Math.max(core.isAm() ? 522 : 8750, Math.min(core.isAm() ? 1620 : 10800, snapped));
                    lastX = x;
                    invalidate();
                } else if (swiping) {
                    float s = downScroll + (x - downX), max = maxScroll();
                    if (s < 0) s = s / 3f;
                    else if (s > max) s = max + (s - max) / 3f;
                    scroll = s;
                    invalidate();
                } else if (listSwiping) {
                    listScroll = Math.max(0, Math.min(listMax, downScroll + (x - downX)));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (dragging) {
                    int target = dragPreview;
                    dragPreview = -1;
                    if (target > 0) { shownFreq = target; core.takeAudio(); ctl.tuneTo(target, null); }
                } else if (swiping) {
                    vt.computeCurrentVelocity(1000);
                    float v = vt.getXVelocity() / scale;
                    float unit = snapUnit();
                    float proj = scroll + v * 0.28f;
                    swiping = false;
                    scrollToPos(Math.round(proj / unit) * unit);
                } else if (listSwiping) {
                    listSwiping = false;
                } else if (!longDone) {
                    Hit h = find(x, y);
                    if (h != null && h.tap != null) { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); h.tap.run(); }
                    else if (rulerRect.contains(x, y)) tapScale(x);
                }
                dragging = swiping = listSwiping = pressing = false;
                recycleVt();
                if (scrollAt < 0) {
                    float unit = snapUnit(), snap = Math.round(scroll / unit) * unit;
                    if (Math.abs(scroll - snap) > 0.5f) scrollToPos(snap);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (swiping) scrollToPos(Math.round(scroll / snapUnit()) * snapUnit());
                dragging = swiping = listSwiping = pressing = false;
                invalidate();
                dragPreview = -1;
                recycleVt();
                return true;
        }
        return true;
    }

    /** A tap on a scale: that point comes to the needle (on the LCD bar: that point of the band). */
    private void tapScale(float x) {
        boolean am = core.isAm();
        int grid = am ? 9 : 10;
        int target;
        if (Theme.LCD.equals(id)) {
            int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
            target = Math.round((min + (x - rulerRect.left) / ppr) / grid) * grid;
        } else {
            if (shownFreq <= 0) return;
            target = Math.round((shownFreq + (x - rulerRect.centerX()) / ppr) / grid) * grid;
        }
        if (target > 0) { core.takeAudio(); ctl.tuneTo(target, null); }
    }

    private void recycleVt() {
        if (vt != null) { vt.recycle(); vt = null; }
    }

    private void onLongPress() {
        Hit h = find(downX, downY);
        if (h != null && h.hold != null) {
            longDone = true;
            pressing = false;
            invalidate();
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            h.hold.run();
        }
    }

    private Hit find(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(x, y)) return hits.get(i);
        return null;
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(longPress);
    }

    // =================================================================== colour helpers
    static int alpha(int c, float a) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255) << 24) | (c & 0xFFFFFF);
    }

    static int mix(int c, int with, float f) {
        return Color.argb(Math.round(Color.alpha(c) + (Color.alpha(with) - Color.alpha(c)) * f),
                Math.round(Color.red(c) + (Color.red(with) - Color.red(c)) * f),
                Math.round(Color.green(c) + (Color.green(with) - Color.green(c)) * f),
                Math.round(Color.blue(c) + (Color.blue(with) - Color.blue(c)) * f));
    }
}
