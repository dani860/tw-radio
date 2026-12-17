package com.dani.twradio;

import android.graphics.Canvas;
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
    private boolean dragging, longDone, swiping, listSwiping;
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
        this.night = night;
        this.P = Pal.of(themeId, night);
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
                p.bg0 = 0xFF12151B; p.bg1 = 0xFF0B0D11; p.key = 0xFF191D25; p.chipOn = 0xFF1F242E; p.chipLine = 0x12FFFFFF;
                p.glass = 0x1AFFFFFF; p.ink = 0xFFF3F5F8; p.dim = 0xFF8A93A3; p.lampOff = 0xFF4A5160;
                p.acc = 0xFF3D8BFF; p.acc2 = 0xFF2F6FE0; p.keyShadow = 0x59000000; p.ok = 0xFF6FD3A0;
            } else {
                p.bg0 = 0xFFE4E8EE; p.bg1 = 0xFFEEF1F5; p.key = 0xFFFFFFFF; p.chipOn = 0xFFF6F8FB; p.chipLine = 0x140A1428;
                p.glass = 0xE6FFFFFF; p.ink = 0xFF11151C; p.dim = 0xFF5D6676; p.lampOff = 0xFFB4BBC7;
                p.acc = 0xFF2A6FF0; p.acc2 = 0xFF1F5BD0; p.keyShadow = 0x1F142850; p.ok = 0xFF1E8A57;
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
                p.bg0 = 0xFF1E1A18; p.bg1 = 0xFF1E1A18; p.body0 = 0xFF8E2A22; p.body1 = 0xFF5E1712; p.grille = 0xFF4A120E; p.hole = 0xFF2A0806;
                p.card = 0xFF2E2622; p.cardLine = 0xFF4A3E36; p.red = 0xFFE0473C; p.key = 0xFF2E2622; p.keyInk = 0xFFF4EADC;
                p.keyShadow = 0xFF120E0C; p.ink = 0xFFF4EADC; p.dim = 0xFFC2B4A2; p.chip = 0xFF3A302A; p.chipInk = 0xFFD8CCBC;
                p.knob0 = 0xFF5A5450; p.knob1 = 0xFF3A3532; p.brassLine = 0xFF151210; p.minor = 0xFF5A4E44; p.track = 0xFF3A302A;
                p.head = 0xFFFFD7CC;
            } else {
                p.bg0 = 0xFFEDE6D8; p.bg1 = 0xFFEDE6D8; p.body0 = 0xFFD9453A; p.body1 = 0xFFA82C23; p.grille = 0xFF8E241D; p.hole = 0xFF5E1712;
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

    // =================================================================== frame
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float s = Math.min(w / DW, h / DH);
        scale = s;
        float ox = (w - DW * s) / 2f, oy = (h - DH * s) / 2f;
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
            case Theme.FLAP: drawFlap(c, n); break;
            default: drawModern(c, n);
        }
        c.restore();
    }

    private void drawBackdrop(Canvas c, float w, float h, float ox, float oy, float s) {
        p.reset();
        p.setAntiAlias(true);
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
        if (n.sub.isEmpty() && n.counter != null && n.counter[1] > 1) n.sub = "תדר " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1];
        if (n.noConn) {
            String k = Platform.kind(a);
            n.sub = Platform.TOPWAY.equals(k) || Platform.JANCAR.equals(k) || k.startsWith(Platform.FYT) ? "" : "סוג המכשיר: " + k + " · עדיין לא נתמך. הגדרות ← מתקדם ← אבחון";
        }
        if (!n.noConn && ctl.newAreaOffer != null && !ctl.scanning) {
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
            case GEAR:
                c.drawCircle(12, 12, 3, p);
                path.moveTo(12, 2); path.lineTo(12, 5); path.moveTo(12, 19); path.lineTo(12, 22);
                path.moveTo(2, 12); path.lineTo(5, 12); path.moveTo(19, 12); path.lineTo(22, 12);
                path.moveTo(4.9f, 4.9f); path.lineTo(7, 7); path.moveTo(17, 17); path.lineTo(19.1f, 19.1f);
                path.moveTo(19.1f, 4.9f); path.lineTo(17, 7); path.moveTo(7, 17); path.lineTo(4.9f, 19.1f);
                c.drawPath(path, p);
                break;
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
        c.clipRect(b.left - 30, b.top - 30, b.right + 30, b.bottom + 30);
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
        float right = 1248, left = Math.max(x + 24, 600);
        // the lists sit on one panel
        box(c, left, 24, right, 80, 16, P.chip);
        lists(c, left + 6, right - 6, 30, 44, 18, 22, heebo7, heebo5, P.chipOnInk, P.dim,
                (cv, b, on) -> { if (on) box(cv, b.left, b.top, b.right, b.bottom, 12, P.chipOn); },
                (cv, b, on) -> { });

        // middle: seek / step on both sides, the name, the frequency, the text
        sides(c, 32, 1136, 145, 112, 104, 14, (cv, b, kind, label) -> {
            if (P.keyShadow != 0) glow(cv, b.left, b.top + 2, b.right, b.bottom + 2, 22, P.keyShadow, 6);
            box(cv, b.left, b.top, b.right, b.bottom, 22, P.chip);
            icon(cv, kind, b.centerX(), b.centerY() - 10, kind == SEEK_L || kind == SEEK_R ? 36 : 30, P.ink, 2.2f);
            text(cv, label, b.centerX(), b.bottom - 16, 14, heebo4, P.dim, Paint.Align.CENTER);
        });
        float nameSize = fitSize(n.name, n.noConn ? 64 : 104, heebo8, 900);
        int nameInk = n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink);
        text(c, n.name, 640, 244, nameSize, heebo8, nameInk, Paint.Align.CENTER);
        add(640 - 450, 140, 640 + 450, 260, this::nameTap, a::showFrequencies);
        float fw = measure(n.freq, 48, heebo3);
        float uw = measure(n.unit, 20, heebo4);
        float fx = 640 - (fw + 10 + uw) / 2;
        text(c, n.freq, fx, 308, 48, heebo3, P.acc, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 10, 308, 20, heebo4, P.dim, Paint.Align.LEFT);
        add(fx - 10, 262, fx + fw + uw + 20, 318, a::askFrequency, null);
        if (n.pill != null) pill(c, 640, 350, n, 19, heebo5, alpha(P.chip, 1f), alpha(P.acc, 0.6f), P.ink, 14, Paint.Align.CENTER);
        else textFit(c, n.sub, 640, 352, 21, heebo4, P.dim, Paint.Align.CENTER, 860);

        ruler(c, new RectF(240, 430, 1040, 488), 34, P.tick, P.minor, P.dim, heebo4, 15, P.acc, 0, P.acc);

        strip(c, new RectF(32, 504, 1248, 636), 5, 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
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
        posbar(c, 490, 664, 300, P.track, P.acc);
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
        tools(c, 32, 24, 56, 17, rubik6, P.ink, P.ink, 18, (cv, b, warn) -> {
            surface(cv, b, 16, P.chipOn, P.key, true);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 16, 0xFFFFAA3C, 1.5f);
        });
        float left = 600, right = 1248;
        RectF seg = new RectF(left, 24, right, 80);
        box(c, seg.left, seg.top, seg.right, seg.bottom, 16, P.key);
        line(c, seg.left, seg.top, seg.right, seg.bottom, 16, P.chipLine, 1.5f);
        lists(c, left + 4, right - 4, 28, 48, 19, 24, rubik6, rubik4, P.ink, P.dim,
                (cv, b, on) -> { if (on) surface(cv, b, 12, P.chipOn, P.chipOn, true); },
                (cv, b, on) -> box(cv, b.right + 1, b.top + 12, b.right + 2, b.bottom - 12, 0, P.lampOff));

        // the station: name on the right, frequency on the left
        int nameInk = n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink);
        float nameSize = fitSize(n.name, n.noConn ? 64 : 112, rubik6, 760);
        text(c, n.name, 1232, 252, nameSize, rubik6, nameInk, Paint.Align.RIGHT);
        add(472, 140, 1232, 262, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, 1232, 300, n, 19, rubik6, P.chipOn, alpha(P.acc, 0.7f), P.ink, 14, Paint.Align.RIGHT);
        else textFit(c, n.sub, 1232, 308, 22, rubik4, P.dim, Paint.Align.RIGHT, 760);

        float fw = measure(n.freq, 64, rubik4);
        text(c, n.freq, 48, 250, 64, rubik4, P.ink, Paint.Align.LEFT);
        text(c, n.unit, 48 + fw + 10, 250, 22, rubik4, P.dim, Paint.Align.LEFT);
        add(40, 180, 48 + fw + 80, 262, a::askFrequency, null);
        // small tags under the frequency: reception, stereo, AF
        float tx = 48, ty = 276, th = 30;
        RectF t1 = new RectF(tx, ty, tx + 44, ty + th);
        line(c, t1.left, t1.top, t1.right, t1.bottom, 9, P.chipLine, 1.5f);
        bars(c, t1.right - 12, t1.bottom - 8, n.level, P.acc, P.lampOff, 14);
        tx = t1.right + 8;
        float w2 = measure("STEREO", 14, rubik6) + 24;
        line(c, tx, ty, tx + w2, ty + th, 9, P.chipLine, 1.5f);
        text(c, "STEREO", tx + w2 / 2, ty + 20, 14, rubik6, n.stereo ? P.ok : P.lampOff, Paint.Align.CENTER);
        tx += w2 + 8;
        float w3 = measure("AF", 14, rubik6) + 24;
        line(c, tx, ty, tx + w3, ty + th, 9, P.chipLine, 1.5f);
        text(c, "AF", tx + w3 / 2, ty + 20, 14, rubik6, n.af ? P.acc : P.lampOff, Paint.Align.CENTER);
        add(tx - 4, ty - 8, tx + w3 + 4, ty + th + 8, () -> ctl.setAfWanted(!core.afOn()), null);

        // tuning: seek and step as round keys on both sides of the scale
        float cy = 382;
        roundKey(c, 86, cy, 76, SEEK_L);
        roundKey(c, 168, cy, 64, STEP_L);
        roundKey(c, 1112, cy, 64, STEP_R);
        roundKey(c, 1194, cy, 76, SEEK_R);
        seekStepHits(new RectF(48, cy - 38, 124, cy + 38), new RectF(136, cy - 32, 200, cy + 32),
                new RectF(1156, cy - 38, 1232, cy + 38), new RectF(1080, cy - 32, 1144, cy + 32));
        ruler(c, new RectF(224, 348, 1056, 418), 40, alpha(P.dim, 0.55f), P.minor, P.dim, rubik4, 14, P.acc, 0, alpha(P.dim, 0.6f));

        // the buttons: 4 × 2, a page at a time
        strip(c, new RectF(48, 448, 1232, 684), 4, 2, 16, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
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
        posbar(c, 540, 702, 200, P.chipLine, P.acc);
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
        for (int gx = -560; gx < 1900; gx += 160) c.drawLine(640, 330, gx, 720, p);
        c.drawLine(0, 470, 1280, 470, p);
        c.drawLine(0, 540, 1280, 540, p);
        c.drawLine(0, 640, 1280, 640, p);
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
        lists(c, Math.max(sx + afw + 30, 600), 1248, 27, 46, 18, 22, heebo7, heebo4, P.ink, P.dim,
                (cv, b, on) -> {
                    if (on) box(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, P.chip);
                    line(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, on ? P.acc : P.chipLine, 1.5f);
                },
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, b.height() / 2, P.chipLine, 1.5f));

        // sides: tall capsules, seek in cyan, step in pink
        RectF sl = new RectF(32, 136, 124, 252), tl = new RectF(32, 266, 124, 350);
        RectF sr = new RectF(1156, 136, 1248, 252), tr = new RectF(1156, 266, 1248, 350);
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
        c.drawText("משדרים עכשיו", 640, 146, tp);
        tp.setLetterSpacing(0);
        float nameSize = fitSize(n.name, n.noConn ? 68 : 116, heebo9, 940);
        if (night && !n.noConn) tp.setShadowLayer(30, 0, 0, alpha(P.acc, 0.45f));
        text(c, n.name, 640, 252, nameSize, heebo9, n.noConn ? 0xFFFFAA3C : (n.guess ? P.dim : P.ink), Paint.Align.CENTER);
        tp.clearShadowLayer();
        add(640 - 470, 150, 640 + 470, 266, this::nameTap, a::showFrequencies);
        float fw = measure(n.freq, 50, heebo2), uw = measure(n.unit, 18, heebo4);
        float fx = 640 - (fw + 10 + uw) / 2;
        text(c, n.freq, fx, 318, 50, heebo2, P.acc, Paint.Align.LEFT);
        text(c, n.unit, fx + fw + 10, 318, 18, heebo4, P.dim, Paint.Align.LEFT);
        add(fx - 10, 272, fx + fw + uw + 20, 328, a::askFrequency, null);
        if (n.pill != null) pill(c, 640, 356, n, 18, heebo7, P.chip, P.acc, P.ink, 23, Paint.Align.CENTER);
        else textFit(c, n.sub, 640, 360, 20, heebo4, P.dim, Paint.Align.CENTER, 860);

        ruler(c, new RectF(240, 432, 1040, 488), 34, P.acc, P.minor, P.dim, heebo4, 15, P.pink, night ? P.pink : 0, P.pink);

        strip(c, new RectF(32, 504, 1248, 636), 5, 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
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
        posbar(c, 490, 664, 300, P.track, P.pink);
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
        float max = 1248 - leftLimit;
        float ns = fitSize(n.name, nameSize, nf, max);
        text(c, n.name, 1248, 64, ns, nf, n.noConn ? 0xFFFFAA3C : (n.guess ? dim : ink), Paint.Align.RIGHT);
        add(Math.max(leftLimit, 1248 - measure(n.name, ns, nf)) - 8, 18, 1252, 74, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, 1248, 88, n, 15, bf, alpha(ink, 0.08f), alpha(ink, 0.45f), ink, 10, Paint.Align.RIGHT);
        else textFit(c, n.sub, 1248, 92, 19, bf, dim, Paint.Align.RIGHT, max);
    }

    private void drawRetro(Canvas c, Now n) {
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
        // rubber keys on the sides: seek tall, step short
        RectF sl = new RectF(32, 22, 124, 232), tl = new RectF(32, 246, 124, 398);
        RectF sr = new RectF(1156, 22, 1248, 232), tr = new RectF(1156, 246, 1248, 398);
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
        box(c, 144, 22, 1136, 398, 18, P.frame);
        boxV(c, 158, 36, 1122, 384, 8, P.lcd0, P.lcd1);
        int ink = P.lcdInk;
        String band = n.am ? "AM" : "FM" + (core.band + 1);
        float fx = 186;
        fx += text(c, band, fx, 70, 21, mono, ink, Paint.Align.LEFT) + 18;
        fx += text(c, "ST", fx, 70, 21, mono, alpha(ink, n.stereo ? 1f : 0.3f), Paint.Align.LEFT) + 18;
        float afx = fx;
        fx += text(c, "AF", fx, 70, 21, mono, alpha(ink, n.af ? 1f : 0.3f), Paint.Align.LEFT) + 18;
        add(afx - 8, 44, afx + 34, 82, () -> ctl.setAfWanted(!core.afOn()), null);
        text(c, "LOC", fx, 70, 21, mono, alpha(ink, n.loc ? 1f : 0.3f), Paint.Align.LEFT);
        if (n.counter != null && n.counter[1] > 1) text(c, "עוד " + (n.counter[1] - 1) + " תדרים", 1094, 70, 21, heebo5, ink, Paint.Align.RIGHT);
        // big digits with their unlit segments behind
        String ghost = n.am ? "8888" : "188.8";
        String shown = n.freq;
        while (shown.length() < ghost.length()) shown = " " + shown;
        float digitsRight = 600;
        tp.setTypeface(mono);
        tp.setTextSize(150);
        text(c, ghost, digitsRight, 300, 150, mono, alpha(ink, 0.10f), Paint.Align.RIGHT);
        text(c, shown, digitsRight, 300, 150, mono, ink, Paint.Align.RIGHT);
        text(c, n.unit, digitsRight + 8, 300, 22, mono, ink, Paint.Align.LEFT);
        add(180, 160, 640, 310, a::askFrequency, null);
        // name and text on the right
        float nameSize = fitSize(n.name, 58, heebo8, 430);
        text(c, n.name, 1094, 258, nameSize, heebo8, n.noConn ? 0xFF8A3A0A : ink, Paint.Align.RIGHT);
        add(660, 200, 1100, 270, this::nameTap, a::showFrequencies);
        if (n.pill != null) pill(c, 1094, 298, n, 18, heebo7, alpha(ink, 0.08f), ink, ink, 6, Paint.Align.RIGHT);
        else textFit(c, n.sub, 1094, 296, 21, heebo5, ink, Paint.Align.RIGHT, 430);
        // segment bar across the band; tap or drag tunes, like a scale
        lcdBar(c, new RectF(200, 336, 1080, 362), ink);

        // lists on the right, the tools on the left
        float tx = tools(c, 32, 412, 46, 17, heebo4, P.dim, P.dim, 16, (cv, b, warn) -> {
            box(cv, b.left, b.top + 3, b.right, b.bottom + 3, 23, P.brassLine);
            box(cv, b.left, b.top, b.right, b.bottom, 23, P.tray);
            if (warn) line(cv, b.left, b.top, b.right, b.bottom, 23, 0xFFFFAA3C, 1.5f);
        });
        lists(c, tx + 30, 1248, 412, 46, 18, 18, heebo7, heebo4, P.lcdInk, P.dim,
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 23, on ? P.chipOn : P.chip),
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 23, P.chip));

        strip(c, new RectF(32, 472, 1248, 604), 5, 1, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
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
        posbar(c, 490, 638, 300, P.track, P.thumb);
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
    private void drawTransistor(Canvas c, Now n) {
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
        float L = 816, R = 1256, T = 24, B = 696;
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
            String left = n.counter != null && n.counter[1] > 1 && !right.startsWith("תדר ") ? "תדר " + Math.max(1, n.counter[0]) + " מתוך " + n.counter[1] : "";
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
        lists(c, tx + 20, 796, 24, 48, 18, 20, heebo8, heebo4, 0xFF1A1400, P.chipInk,
                (cv, b, on) -> box(cv, b.left, b.top, b.right, b.bottom, 10, on ? P.thumb : P.chip),
                (cv, b, on) -> dashed(cv, b.left, b.top, b.right, b.bottom, 10, P.minor, 1.5f));
        strip(c, new RectF(24, 86, 796, 652), 4, 2, 12, n, (cv, b, slot, st, on, manual, more, level, freq) -> {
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
        posbar(c, 230, 680, 360, P.track, P.thumb);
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
                scrollAt = -1;
                downScroll = scroll;
                postDelayed(longPress, 550);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !swiping && !listSwiping && Math.abs(x - downX) > 10) {
                    removeCallbacks(longPress);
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
                    if (h != null && h.tap != null) h.tap.run();
                    else if (rulerRect.contains(x, y)) tapScale(x);
                }
                dragging = swiping = listSwiping = false;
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
                dragging = swiping = listSwiping = false;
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
