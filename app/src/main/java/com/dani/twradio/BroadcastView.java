package com.dani.twradio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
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
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Theme "שידור": the whole main screen drawn in one view, at design coordinates
 * (1256 × 696, scaled to fit), from the approved canvas design "קו · שידור".
 * Glass buttons, seek blades and icons are pictures (assets/broadcast); everything
 * that changes (frequency, names, scale, signal) is drawn live on top.
 *
 * No clock and no line on top (the car shows its own). The station buttons are one
 * strip that scrolls smoothly with the finger and settles on a button; the button
 * pressed lights fully, a button whose station is reached another way (by hand, by
 * seek) gets only a faint rim.
 */
final class BroadcastView extends View {

    static final float DW = 1256f, DH = 696f;
    private static final int CYAN = 0xFF38E1FF, AMBER = 0xFFFF9A3C, VIOLET = 0xFFA64BFF, RED = 0xFFE0365A;
    private static final int[] DAY_BG = {0xFFF4F8FC, 0xFFE6EDF5, 0xFFD8E2EE};

    /** In the day a bright accent is too faint on white: the same hue, deeper. */
    private static int dayAccent(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        if (hsv[1] < 0.15f) return 0xFF0F1B2A;     // white accent → ink
        hsv[1] = Math.max(hsv[1], 0.75f);
        hsv[2] = Math.min(hsv[2], 0.72f);
        return Color.HSVToColor(hsv);
    }
    private static final int MAX_SLOTS = 400;

    // preset strip geometry (design units), set per frame
    private static final float GAP = 10, MARGIN = 24;
    private float BW = 234, BH = 108, BTOP = 516, SCX = 234 / 310f, SCY = 108 / 140f;
    private int visible = 5;
    /** Personal look, read every frame: accent, glow strength, motion. */
    private int acc = CYAN;
    private float gmul = 1f;
    private boolean preview;
    // scale
    private static final float SC_TOP = 300, SC_BOT = 456, PX_PER_RAW = 0.42f, TICK_BASE = 420;
    /** Width of the screen in design units: 1256 at 16:9, more on wider screens. */
    private float W = DW, SC_L = 239, SC_R = 1017;
    // seek / step blades
    private static final float BLADE_TOP = 384, BLADE_H = 72;
    // top bar
    private static final float BAR_TOP = 6, BAR_H = 64;
    private float stripL = 600;

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;

    private Bitmap btnN, btnA, btnD, seekL, stepL, stepR, seekR, antenna;
    /** Day: soft shadows of the arrows and the antenna (alpha masks, blurred once). */
    private Bitmap shSeekL, shStepL, shStepR, shSeekR, shAntenna;
    private final int[] shOff = new int[2];
    private Typeface fThin, fLight, fReg, fMed, fSemi, fBold;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix(), inv = new Matrix();
    private final RectF r = new RectF();
    private final ColorMatrix cm = new ColorMatrix(), cm2 = new ColorMatrix();
    private final Path streak = new Path();

    private boolean active;
    /** Day: the same screen, light. Night (the original) is unchanged. */
    private boolean day;
    private final long t0 = SystemClock.uptimeMillis();
    private float scale = 1f;

    // shown state + animations
    private int shownFreq = 0, fromFreq = 0;
    private long freqAt = 0;
    private float scaleFrom = 0, scaleTo = 0;
    private long scaleAt = 0;
    private String playingId = null;
    /** Station started from a button: that button glows fully. Cleared when the station changes. */
    private String chosenId;
    private final float[] onAlpha = new float[MAX_SLOTS];
    private final long[] onAt = new long[MAX_SLOTS];
    private final boolean[] onNow = new boolean[MAX_SLOTS];
    private final DecelerateInterpolator ease = new DecelerateInterpolator(2.2f);

    // preset strip scroll (design units; 0 = first button at the right edge)
    private float scroll = 0, scrollFrom = 0, scrollTo = 0;
    private long scrollAt = -1;
    // lists strip scroll
    private float listScroll = 0, listMax = 0;

    // touch
    private float downX, downY, lastX, downScroll;
    private boolean dragging, longDone, swiping, listSwiping;
    /** A finger is down on something that may be a tap: that thing is drawn sunk in. */
    private boolean pressing;
    /** The frequency tuned by dragging the scale, shown until the radio reports it. */
    private int pendingFreq;
    private long pendingAt;
    private int dragPreview = -1;
    private VelocityTracker vt;
    private final Runnable longPress = this::onLongPress;

    /** One thing that can be tapped, in design coordinates. */
    private static final class Hit {
        final RectF box; final Runnable tap, hold;
        Hit(RectF b, Runnable t, Runnable h) { box = b; tap = t; hold = h; }
    }
    private final List<Hit> hits = new ArrayList<>();

    BroadcastView(MainActivity a, Controller ctl) {
        super(a);
        this.a = a;
        this.ctl = ctl;
        this.core = ctl.core;
        this.store = ctl.store;
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        Context c = a.getApplicationContext();
        btnN = bmp(c, "btn_normal"); btnA = bmp(c, "btn_active"); btnD = bmp(c, "btn_day");
        // seek / step and the antenna are drawn (TV-style chevrons, a line antenna)
        fThin = face(c, "extralight"); fLight = face(c, "light"); fReg = face(c, "regular");
        fMed = face(c, "medium"); fSemi = face(c, "semibold"); fBold = face(c, "bold");
        shownFreq = core.freq;
        scaleFrom = scaleTo = core.freq > 0 ? core.freq : 9750;
        Store.Station cur = ctl.currentStation();
        chosenId = cur == null ? null : cur.id;   // resumed station counts as chosen
        setContentDescription("רדיו");
    }

    private static Bitmap bmp(Context c, String name) {
        try (InputStream in = c.getAssets().open("broadcast/" + name + ".png")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            RadioCore.get().log("broadcast asset " + name + ": " + e);
            return null;
        }
    }

    /** A blurred alpha copy, drawn tinted under a picture in the day. */
    private Bitmap shadow(Bitmap b) {
        if (b == null) return null;
        try {
            Paint bp = new Paint();
            bp.setMaskFilter(new android.graphics.BlurMaskFilter(8, android.graphics.BlurMaskFilter.Blur.NORMAL));
            return b.extractAlpha(bp, shOff);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Draws a picture inside a box, keeping its proportions (centred). */
    private void fit(Canvas c, Bitmap b, float x, float y, float w, float h, RectF out) {
        float k = Math.min(w / b.getWidth(), h / b.getHeight());
        float dw = b.getWidth() * k, dh = b.getHeight() * k;
        out.set(x + (w - dw) / 2, y + (h - dh) / 2, x + (w + dw) / 2, y + (h + dh) / 2);
    }

    /** Day: the picture's soft shadow, a little below it. */
    private void dayShadow(Canvas c, Bitmap sh, Bitmap src, RectF d, float dy, int color) {
        if (sh == null || src == null) return;
        float kx = d.width() / src.getWidth(), ky = d.height() / src.getHeight();
        p.reset();
        p.setFilterBitmap(true);
        p.setColor(color);
        r.set(d.left + shOff[0] * kx, d.top + shOff[1] * ky + dy,
                d.left + (shOff[0] + sh.getWidth()) * kx, d.top + (shOff[1] + sh.getHeight()) * ky + dy);
        c.drawBitmap(sh, null, r, p);
    }

    private static Typeface face(Context c, String w) {
        try {
            return Typeface.createFromAsset(c.getAssets(), "fonts/plexhe_" + w + ".ttf");
        } catch (Exception e) {
            return Fonts.get("plex", w.equals("semibold") || w.equals("bold") ? 700 : 400);
        }
    }

    // ------------------------------------------------------------ lifecycle
    void setActive(boolean on) {
        active = on;
        removeCallbacks(tick);
        if (on) post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            invalidate();
            if (store.motion < 2) postDelayed(this, store.motion == 1 ? 66 : 33);
        }
    };

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        active = false;
        removeCallbacks(tick);
    }

    /** New radio state: start the animations that follow from it. */
    void render() {
        long now = SystemClock.uptimeMillis();
        int f = dragPreview > 0 ? dragPreview : core.freq;
        if (dragPreview <= 0 && pendingFreq > 0) {
            // tuned by dragging: keep showing it until the radio reports it (no roll back and forth)
            if (core.freq == pendingFreq || now - pendingAt > 2500) pendingFreq = 0;
            else f = pendingFreq;
        }
        if (f != shownFreq) {
            fromFreq = shownFreq;
            shownFreq = f;
            freqAt = now;
            scaleFrom = currentScale(now);
            scaleTo = f > 0 ? f : scaleTo;
            scaleAt = now;
        }
        Store.Station cur = ctl.currentStation();
        String id = cur == null ? null : cur.id;
        String fromButton = ctl.slotPlayedId;
        if (fromButton != null && fromButton.equals(id)) { chosenId = id; ctl.slotPlayedId = null; }
        else if (chosenId != null && !chosenId.equals(id)) chosenId = null;
        boolean changed = id != null && !id.equals(playingId);
        playingId = id;
        // only a button (screen or steering wheel) moves the strip; tuning by hand never does
        if (changed && !swiping && id.equals(chosenId)) revealPlaying();
        invalidate();
    }

    /** The playing station's button, when it is off screen, slides into view. */
    private void revealPlaying() {
        Store.PresetList list = store.active();
        int j = -1;
        for (int i = 0; i < list.size(); i++) if (playingId.equals(list.get(i))) { j = i; break; }
        if (j < 0) return;
        float pitch = BW + GAP;
        int first = Math.round(target() / pitch);
        if (j < first) scrollToPos(j * pitch);
        else if (j > first + visible - 1) scrollToPos((j - visible + 1) * pitch);
    }

    private float target() { return scrollAt >= 0 ? scrollTo : scroll; }

    private void scrollToPos(float to) {
        to = Math.max(0, Math.min(maxScroll(), to));
        scrollFrom = scroll;
        scrollTo = to;
        scrollAt = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    private int buttons() { return Math.min(MAX_SLOTS, Math.max(visible, store.active().size() + 1)); }

    private float maxScroll() { return Math.max(0, (buttons() - visible) * (BW + GAP)); }

    private float currentScale(long now) {
        float k = store.motion == 2 ? 1f : Math.min(1f, (now - scaleAt) / 640f);
        return scaleFrom + (scaleTo - scaleFrom) * ease.getInterpolation(k);
    }

    // ------------------------------------------------------------ drawing
    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float t = (now - t0) / 1000f * (store.motion == 1 ? 0.5f : store.motion == 2 ? 0f : 1f);
        float s = Math.min(getWidth() / DW, getHeight() / DH);
        scale = s;
        W = getWidth() / s;                       // fill the whole width
        float hDesign = getHeight() / s;
        float ox = 0, oy = (hDesign - DH) / 2f * s;
        SC_L = 230; SC_R = W - 230;
        acc = store.accentColor | 0xFF000000;
        day = !Theme.isNight(store);
        if (day) acc = dayAccent(acc);
        gmul = store.glowLevel == 0 ? 0.55f : store.glowLevel == 2 ? 1.5f : 1f;
        visible = store.bigButtons ? 4 : 5;
        BW = (W - 2 * MARGIN - (visible - 1) * GAP) / visible;
        BH = store.bigButtons ? 126 : 110;
        BTOP = store.bigButtons ? 504 : 516;
        SCX = BW / 310f;
        SCY = BH / 140f;
        // scroll animation
        if (scrollAt >= 0) {
            float k = Math.min(1f, (now - scrollAt) / 380f);
            scroll = scrollFrom + (scrollTo - scrollFrom) * ease.getInterpolation(k);
            if (k >= 1f) scrollAt = -1; else postInvalidateOnAnimation();
        }
        if (!swiping && scrollAt < 0) scroll = Math.max(0, Math.min(maxScroll(), scroll));

        c.drawColor(day ? 0xFFD8E2EE : 0xFF090D14);
        if (oy > 0) {   // taller than 16:9: the background goes on above and below
            p.reset();
            p.setShader(new LinearGradient(0, 0, 0, getHeight(), day ? DAY_BG : new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, getWidth(), getHeight(), p);
            p.setShader(null);
        }
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        m.reset();
        m.setScale(s, s);
        m.postTranslate(ox, oy);
        m.invert(inv);

        Store.Station cur = ctl.currentStation();
        int hue = cur != null && store.stationColors ? cur.colorValue() | 0xFF000000 : acc;

        hits.clear();
        drawBackground(c, t, hue);
        drawTopBar(c);
        drawFrequency(c, now, hue);
        drawInfo(c, cur, hue);
        drawScale(c, now, hue);
        drawBlades(c);
        drawPresets(c, now, t, cur, hue);
        c.restore();
    }

    private void drawBackground(Canvas c, float t, int hue) {
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, 0, 0, DH, day ? DAY_BG : new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, DH, p);
        // soft light in the playing colour behind the frequency
        glow(c, W / 2, 0.32f * DH, 760, 330, alpha(hue, 0.14f));
        // drifting coloured light
        float d1 = (float) Math.sin(t * 2 * Math.PI / 14), d2 = (float) Math.sin(t * 2 * Math.PI / 18 + 1.3);
        glow(c, 160 + 40 * d1, 300 - 14 * d1, 300, 160, alpha(AMBER, day ? 0.20f : 0.26f));
        glow(c, W - 166 - 40 * d2, 280 + 14 * d2, 330, 180, alpha(VIOLET, day ? 0.16f : 0.26f));
        glow(c, W / 2, 580, 270, 110, alpha(hue, 0.13f));
        if (day) return;   // no light streaks in the day: they crossed the name
        // thin light streaks
        p.setStyle(Paint.Style.STROKE);
        float sh = 6 * (float) Math.sin(t * 2 * Math.PI / 20);
        c.save();
        c.scale(W / DW, 1);
        streakPath(-20, 330 + sh, 260, 250, 520, 300, 700, 250 + sh, 1100, 150, 1290, 200);
        p.setShader(new LinearGradient(0, 0, DW, 0, new int[]{0, alpha(AMBER, 0.55f), alpha(acc, 0.35f), 0},
                new float[]{0f, 0.35f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        p.setStrokeWidth(1.6f);
        c.drawPath(streak, p);
        streakPath(-20, 360 - sh, 300, 300, 560, 330, 760, 285 - sh, 1120, 210, 1290, 235);
        p.setShader(new LinearGradient(0, 0, DW, 0, new int[]{0, alpha(RED, 0.35f), 0},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        p.setStrokeWidth(1.1f);
        c.drawPath(streak, p);
        c.restore();
        p.setStyle(Paint.Style.FILL);
        // glass sheen
        p.setShader(new LinearGradient(0, 0, W * 0.36f, DH * 0.5f, 0x0DFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, DH, p);
        p.setShader(null);
    }

    private void streakPath(float x0, float y0, float c1x, float c1y, float c2x, float c2y, float x1, float y1,
                            float c3x, float c3y, float x2, float y2) {
        streak.reset();
        streak.moveTo(x0, y0);
        streak.cubicTo(c1x, c1y, c2x, c2y, x1, y1);
        // smooth continuation ("S" in SVG): reflect the second control point
        streak.cubicTo(2 * x1 - c2x, 2 * y1 - c2y, c3x, c3y, x2, y2);
    }

    private void glow(Canvas c, float cx, float cy, float rx, float ry, int color) {
        color = alpha(color, Math.min(1f, Color.alpha(color) / 255f * gmul));
        p.setShader(new RadialGradient(0, 0, 1, new int[]{color, alpha(color, 0.45f * Color.alpha(color) / 255f), 0},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.translate(cx, cy);
        c.scale(rx, ry);
        c.drawCircle(0, 0, 1, p);
        c.restore();
        p.setShader(null);
    }

    /** A glass capsule for the top bar: faint face, light rim; lit = accent rim and tint. */
    private void glassBox(Canvas c, RectF b, boolean lit) {
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                lit ? alpha(acc, day ? 0.16f : 0.22f) : (day ? 0xF2FFFFFF : 0x1FFFFFFF),
                lit ? alpha(acc, day ? 0.06f : 0.08f) : (day ? 0xD9EEF3F8 : 0x0AFFFFFF), Shader.TileMode.CLAMP));
        c.drawRoundRect(b, 14, 14, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(lit ? alpha(acc, 0.85f) : (day ? 0x33284670 : 0x47AFCDEB));
        if (lit) p.setShadowLayer(10, 0, 0, alpha(acc, 0.5f * gmul));
        c.drawRoundRect(b, 14, 14, p);
        p.clearShadowLayer();
        // top sheen
        p.setColor(0x1FFFFFFF);
        p.setStrokeWidth(1);
        c.drawLine(b.left + 14, b.top + 1.5f, b.right - 14, b.top + 1.5f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Ink of the top bar: light at night, dark blue-black in the day. */
    private int barInk(float a) { return alpha(day ? 0xFF1D2B3D : 0xFFE6EEF6, a); }

    /** A soft dark halo under floating icons and words, so they read on any light. */
    private void barShadow(TextPaint t) {
        if (day) t.setShadowLayer(3, 0, 2, 0x26284670); else t.setShadowLayer(6, 0, 3, 0x99000000);
    }

    private boolean sink(Canvas c, RectF b) {
        if (!pressing || !b.contains(downX, downY)) return false;
        c.save();
        c.translate(0, 2);
        c.scale(0.94f, 0.94f, b.centerX(), b.centerY());
        return true;
    }

    /** Top bar, "direction 1": icons and words float on the background, no boxes. */
    private void drawTopBar(Canvas c) {
        float cy = BAR_TOP + BAR_H / 2;
        // left side: settings, all stations, scan; then STEREO / AF
        float lx = MARGIN + 6;
        lx = iconButton(c, lx, 0, "הגדרות", a::showSettings);
        lx = iconButton(c, lx, 1, "תחנות", a::showDirectory);
        lx = iconButton(c, lx, ctl.scanning ? 3 : 2, ctl.scanning ? "עצור" : "סריקה",
                () -> { if (ctl.scanning) ctl.cancelAll(); else a.confirmScan(); });
        lx += 4;
        boolean st = (core.statusFlags & 0x10) != 0;
        int ink = st ? acc : barInk(day ? 0.45f : 0.4f);
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(ink);
        if (st && !day) p.setShadowLayer(8, 0, 0, alpha(acc, 0.7f * gmul));
        c.drawCircle(lx + 8, cy, 6.5f, p);
        c.drawCircle(lx + 18, cy, 6.5f, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        tp.setLetterSpacing(0.06f);
        if (st && !day) tp.setShadowLayer(10, 0, 0, alpha(acc, 0.7f * gmul));
        text(c, "STEREO", lx + 32, cy + 6, 17, fBold, ink, Paint.Align.LEFT);
        tp.setTypeface(fBold);
        tp.setTextSize(17);
        float ax = lx + 32 + tp.measureText("STEREO") + 20;
        tp.clearShadowLayer();
        // AF: plain words, lit in the accent when on
        boolean af = core.afOn();
        if (af && !day) tp.setShadowLayer(10, 0, 0, alpha(acc, 0.7f * gmul));
        text(c, "AF", ax, cy + 6, 17, fBold, af ? acc : barInk(day ? 0.62f : 0.5f), Paint.Align.LEFT);
        tp.clearShadowLayer();
        tp.setLetterSpacing(0);
        hits.add(new Hit(new RectF(ax - 14, BAR_TOP, ax + 42, BAR_TOP + BAR_H), () -> ctl.setAfWanted(!core.afOn()), null));
        stripL = ax + 42 + 24;

        // right side: the lists as words; the active one has a glowing line under it
        float right = W - MARGIN - 8;
        float stripW = right - stripL;
        float gapL = 30;
        float content = 0;
        tp.setTextSize(22);
        for (int i = 0; i < store.lists.size(); i++) {
            tp.setTypeface(i == store.activeList ? fSemi : fReg);
            content += tp.measureText(store.lists.get(i).label()) + gapL;
        }
        content += 44;
        listMax = Math.max(0, content - stripW);
        listScroll = Math.max(0, Math.min(listMax, listScroll));
        c.save();
        c.clipRect(stripL, 0, right + 8, BAR_TOP + BAR_H + 14);
        float x = right + listScroll;
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean on = i == store.activeList;
            String name = store.lists.get(i).label();
            tp.setTypeface(on ? fSemi : fReg);
            tp.setTextSize(22);
            float w = tp.measureText(name);
            RectF b = new RectF(x - w - 8, BAR_TOP, x + 8, BAR_TOP + BAR_H);
            if (b.right > stripL && b.left < right + 8) {
                boolean sunk = sink(c, b);
                barShadow(tp);
                text(c, name, x, cy + 8, 22, on ? fSemi : fReg, on ? k(Color.WHITE) : barInk(day ? 0.72f : 0.7f), Paint.Align.RIGHT);
                tp.clearShadowLayer();
                if (on) {
                    p.reset();
                    p.setAntiAlias(true);
                    p.setColor(acc);
                    if (!day) p.setShadowLayer(10 * gmul, 0, 0, acc);
                    c.drawRoundRect(x - w, BAR_TOP + BAR_H - 13, x, BAR_TOP + BAR_H - 10, 1.5f, 1.5f, p);
                    p.clearShadowLayer();
                }
                if (sunk) c.restore();
                if (b.left >= stripL - 20) hits.add(new Hit(b, () -> {
                    store.activeList = idx;
                    store.save();
                    scroll = 0;
                    scrollAt = -1;
                    render();
                }, () -> a.listMenu(idx)));
            }
            x -= w + gapL;
        }
        RectF plus = new RectF(x - 40, BAR_TOP, x + 4, BAR_TOP + BAR_H);
        if (plus.right > stripL) {
            boolean sunk = sink(c, plus);
            p.reset();
            p.setAntiAlias(true);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(barInk(0.85f));
            float pcx = plus.centerX(), pcy = cy;
            c.drawLine(pcx - 11, pcy, pcx + 11, pcy, p);
            c.drawLine(pcx, pcy - 11, pcx, pcy + 11, p);
            p.setStyle(Paint.Style.FILL);
            if (sunk) c.restore();
            hits.add(new Hit(plus, a::addList, null));
        }
        c.restore();
        // a soft fade where the strip goes on under the edge
        int bg = day ? 0xFFF2F6FA : 0xFF171F2C;
        if (listMax > 0 && listScroll < listMax - 1) {
            p.reset();
            p.setShader(new LinearGradient(stripL, 0, stripL + 40, 0, bg, bg & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(stripL, BAR_TOP - 2, stripL + 40, BAR_TOP + BAR_H + 2, p);
            p.setShader(null);
        }
        if (listScroll > 1) {
            p.reset();
            p.setShader(new LinearGradient(right - 30, 0, right + 8, 0, bg & 0x00FFFFFF, bg, Shader.TileMode.CLAMP));
            c.drawRect(right - 30, BAR_TOP - 2, right + 8, BAR_TOP + BAR_H + 2, p);
            p.setShader(null);
        }
    }

    private final Path cog = new Path();

    /** A real cog: eight square-ish teeth around a ring, with a hole. */
    private void cogPath(float cx, float cy, float ro, float ri) {
        cog.reset();
        int teeth = 8;
        for (int i = 0; i < teeth * 4; i++) {
            double an = (i / (teeth * 4.0)) * 2 * Math.PI - Math.PI / 2;
            int ph = i % 4;
            float rr = ph == 1 || ph == 2 ? ro : ri;
            float px = cx + (float) Math.cos(an) * rr, py = cy + (float) Math.sin(an) * rr;
            if (i == 0) cog.moveTo(px, py); else cog.lineTo(px, py);
        }
        cog.close();
    }

    /** Top-bar buttons: 0 settings (cog), 1 stations (list), 2 scan (waves), 3 stop. Floating, no box. */
    private float iconButton(Canvas c, float x, int kind, String label, Runnable run) {
        boolean words = store.iconLabels;
        tp.setTypeface(fMed);
        tp.setTextSize(20);
        float tw = words ? tp.measureText(label) : 0;
        float w = words ? 32 + 10 + tw + 8 : 44;
        RectF b = new RectF(x, BAR_TOP, x + w, BAR_TOP + BAR_H);
        boolean sunk = sink(c, b);
        float cy = b.centerY();
        float cx = x + 16;
        int ink = barInk(1f);
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(ink);
        if (day) p.setShadowLayer(3, 0, 2, 0x26284670); else p.setShadowLayer(6, 0, 3, 0x99000000);
        if (kind == 0) {
            cogPath(cx, cy, 13.5f, 10f);
            p.setPathEffect(new android.graphics.CornerPathEffect(1.6f));
            c.drawPath(cog, p);
            p.setPathEffect(null);
            c.drawCircle(cx, cy, 4.2f, p);
        } else if (kind == 1) {
            c.drawLine(cx - 5, cy - 8, cx + 13, cy - 8, p);
            c.drawLine(cx - 5, cy, cx + 13, cy, p);
            c.drawLine(cx - 5, cy + 8, cx + 13, cy + 8, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx - 11, cy - 8, 2f, p);
            c.drawCircle(cx - 11, cy, 2f, p);
            c.drawCircle(cx - 11, cy + 8, 2f, p);
        } else if (kind == 2) {
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, 2.8f, p);
            p.setStyle(Paint.Style.STROKE);
            r.set(cx - 8, cy - 8, cx + 8, cy + 8);
            c.drawArc(r, -45, 90, false, p);
            c.drawArc(r, 135, 90, false, p);
            r.set(cx - 14, cy - 14, cx + 14, cy + 14);
            c.drawArc(r, -40, 80, false, p);
            c.drawArc(r, 140, 80, false, p);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(day ? 0xFFE07A20 : AMBER);
            p.setShadowLayer(10, 0, 0, alpha(AMBER, day ? 0.3f : 0.8f));
            c.drawRoundRect(cx - 9, cy - 9, cx + 9, cy + 9, 3, 3, p);
        }
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        if (words) {
            barShadow(tp);
            text(c, label, x + 32 + 10, cy + 7, 20, fMed, kind == 3 ? (day ? 0xFFB85A00 : AMBER) : ink, Paint.Align.LEFT);
            tp.clearShadowLayer();
        }
        if (sunk) c.restore();
        hits.add(new Hit(new RectF(b.left - 8, 0, b.right + 8, b.bottom + 8), run, null));
        return b.right + 26;
    }

    private final Path ant = new Path();

    /** The antenna as a line drawing (74 × 92 units × k): a white mast, waves in the accent. */
    private void lineAntenna(Canvas c, float x, float y, float k) {
        c.save();
        c.translate(x, y);
        c.scale(k, k);
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(3f);
        int mast = k(0xFFF5F9FD);
        p.setColor(mast);
        if (!day) p.setShadowLayer(8, 0, 0, 0x2EFFFFFF);
        ant.reset();
        ant.moveTo(37, 26); ant.lineTo(24, 88); ant.moveTo(37, 26); ant.lineTo(50, 88);
        ant.moveTo(28, 68); ant.lineTo(46, 68); ant.moveTo(31, 52); ant.lineTo(43, 52); ant.moveTo(26, 78); ant.lineTo(48, 78);
        ant.moveTo(28, 68); ant.lineTo(43, 52); ant.moveTo(46, 68); ant.lineTo(31, 52);
        c.drawPath(ant, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(37, 20, 5, p);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(acc);
        if (!day) p.setShadowLayer(6, 0, 0, acc);
        r.set(10, 4, 42, 36);
        c.drawArc(r, 135, 90, false, p);
        r.set(32, 4, 64, 36);
        c.drawArc(r, -45, 90, false, p);
        p.setColor(alpha(acc, 0.6f));
        r.set(-10, -7, 44, 47);
        c.drawArc(r, 140, 80, false, p);
        r.set(30, -7, 84, 47);
        c.drawArc(r, -40, 80, false, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private void drawFrequency(Canvas c, long now, int hue) {
        int raw = shownFreq;
        boolean fm = raw <= 0 || RadioCore.isFmRaw(raw);
        String to = raw > 0 ? RadioCore.formatFreq(raw) : "---";
        String from = fromFreq > 0 ? RadioCore.formatFreq(fromFreq) : to;
        float k = store.motion == 2 ? 1f : Math.min(1f, (now - freqAt) / 560f);
        float e = ease.getInterpolation(k);

        float size = store.bigFreq ? 132 : 112;
        tp.setTypeface(fMed);   // weight 500: bolder, same size
        tp.setTextSize(size);
        tp.setLetterSpacing(-0.02f);
        float digitW = tp.measureText("0");
        float dotW = tp.measureText(".");
        float width = widthOf(to, digitW, dotW);
        tp.setLetterSpacing(0);
        tp.setTypeface(fReg);
        tp.setTextSize(24);
        String unit = fm ? "MHz" : "kHz";
        float unitW = tp.measureText(unit) + 12;
        tp.setTypeface(fMed);
        tp.setTextSize(size);
        tp.setLetterSpacing(-0.02f);
        float gap = 24, antH = 92 * size / 112f, antW = 74 * size / 112f;
        float total = antW + gap + width + unitW;
        float x0 = (W - total) / 2f;
        float top = store.bigFreq ? 64 : 76, box = size * 0.96f, base = top + box * 0.86f;

        lineAntenna(c, x0, top + box / 2f - antH / 2f, antW / 74f);
        // digits; rolling per changed digit
        float x = x0 + antW + gap;
        String a1 = pad(from, to.length()), b1 = to;
        tp.setColor(k(0xFFF5F9FD));
        if (day) tp.clearShadowLayer(); else tp.setShadowLayer(24, 0, 0, 0x2EFFFFFF);
        tp.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < b1.length(); i++) {
            char nc = b1.charAt(i), oc = i < a1.length() ? a1.charAt(i) : ' ';
            float w = nc == '.' ? dotW : digitW;
            c.save();
            c.clipRect(x - 2, top - 6, x + w + 2, top + box + 10);
            if (k >= 1f || nc == oc || nc == '.') {
                c.drawText(String.valueOf(nc), x, base, tp);
            } else {
                float shift = (box + 10) * e;
                boolean up = shownFreq >= fromFreq;
                if (oc != ' ') c.drawText(String.valueOf(oc), x, base + (up ? -shift : shift), tp);
                c.drawText(String.valueOf(nc), x, base + (up ? (box + 10) - shift : shift - (box + 10)), tp);
            }
            c.restore();
            x += w;
        }
        tp.clearShadowLayer();
        tp.setLetterSpacing(0);
        text(c, unit, x + 12, base, 24, fReg, k(0x99D8E4F2), Paint.Align.LEFT);
        // a quiet keypad mark over the unit: the number can be tapped to type a frequency
        if (!preview) {
            p.reset();
            p.setAntiAlias(true);
            p.setColor(k(0x66D8E4F2));
            float kx = x + 14, ky = top + box * 0.22f;
            for (int r = 0; r < 3; r++) for (int q = 0; q < 3; q++) c.drawCircle(kx + q * 9, ky + r * 9, 2.4f, p);
        }
        if (!preview) hits.add(new Hit(new RectF(x0, top, x0 + total, top + box), a::askFrequency, null));
    }

    private static float widthOf(String s, float dw, float dot) {
        float w = 0;
        for (int i = 0; i < s.length(); i++) w += s.charAt(i) == '.' ? dot : dw;
        return w;
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.insert(0, ' ');
        return b.length() > n ? b.substring(b.length() - n) : b.toString();
    }

    private static final float NY = 234, DOTS_Y = 262, SIDE_Y = 290;

    private void drawInfo(Canvas c, Store.Station cur, int hue) {
        String nm = cur != null ? cur.label() : "";
        if (nm.isEmpty() && core.ps != null && !core.ps.trim().isEmpty()) nm = core.ps.trim();
        String status = ctl.status == null ? "" : ctl.status;
        String side = !status.isEmpty() ? status : (core.rt == null ? "" : core.rt.trim());

        float groupL = W / 2 - 120, groupR = W / 2 + 120;
        if (!core.connected) {
            text(c, "אין חיבור לרדיו", W / 2, NY, 30, fSemi, AMBER, Paint.Align.CENTER);
            String k = Platform.kind(a);
            if (!Platform.TOPWAY.equals(k) && !Platform.JANCAR.equals(k) && !k.startsWith(Platform.FYT))
                text(c, "סוג המכשיר: " + k + " · עדיין לא נתמך. הגדרות ← מתקדם ← אבחון, ושלחו את היומן",
                        W / 2, SIDE_Y, 20, fReg, k(0xA6CDDAE8), Paint.Align.CENTER);
        } else if (ctl.weakOfferText() != null) {
            RectF b = pill(c, NY - 12, ctl.weakOfferText(), ctl::acceptWeak, ctl::dismissWeak);
            groupL = b.left; groupR = b.right;
        } else if (ctl.newAreaOffer != null && !ctl.scanning) {
            RectF b = pill(c, NY - 12, "אזור חדש · לסרוק?", a::confirmScan, ctl::dismissNewArea);
            groupL = b.left; groupR = b.right;
        } else if (ctl.offerJoin()) {
            String g = Seed.guess(shownFreq);
            RectF b = pill(c, NY - 12, g != null ? "כנראה " + g + " · לחבר?" : "אין שם · איזו תחנה?", a::joinUnnamed, ctl::dismissJoin);
            groupL = b.left; groupR = b.right;
        } else if (nm.isEmpty() && shownFreq > 0 && Seed.guess(shownFreq) != null) {
            // from the national map, by region: shown as a guess until the station's own code confirms it
            String g = Seed.guess(shownFreq);
            tp.setTypeface(fSemi);
            tp.setTextSize(34);
            float gw = tp.measureText(g);
            tp.setTypeface(fReg);
            tp.setTextSize(20);
            float kw = tp.measureText("כנראה");
            float right = (W + gw + kw + 14) / 2f;
            text(c, "כנראה", right, NY - 2, 20, fReg, k(0x99CDDAE8), Paint.Align.RIGHT);
            text(c, g, right - kw - 14, NY, 34, fSemi, k(0xDDFFFFFF), Paint.Align.RIGHT);
            p.reset();
            p.setAntiAlias(true);
            p.setColor(alpha(acc, 0.6f));
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{6, 5}, 0));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            c.drawLine(right - kw - 14 - gw, NY + 9, right - kw - 14, NY + 9, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            groupL = right - kw - 14 - gw; groupR = right;
            hits.add(new Hit(new RectF(groupL - 10, NY - 36, groupR + 10, NY + 16), a::joinUnnamed, null));
        } else if (!nm.isEmpty()) {
            tp.setTypeface(fBold);
            tp.setTextSize(40);
            String name = TextUtils.ellipsize(nm, tp, 600, TextUtils.TruncateAt.END).toString();
            float nw = tp.measureText(name);
            text(c, name, W / 2, NY, 40, fBold, k(Color.WHITE), Paint.Align.CENTER);
            groupL = W / 2 - nw / 2; groupR = W / 2 + nw / 2;
            // the station has more frequencies: one dot each, the one playing lit (tap = next)
            int[] fcount = ctl.frequencyCounter();
            float hitBottom = NY + 14;
            if (fcount != null && !preview) {
                int nd = Math.min(8, fcount[1]), curD = Math.max(0, fcount[0] - 1);
                float dgap = 20, dx = W / 2 - (nd - 1) * dgap / 2;
                for (int i = 0; i < nd; i++) {
                    p.reset();
                    p.setAntiAlias(true);
                    float px = dx + (nd - 1 - i) * dgap;   // right to left: the first on the right
                    if (i == curD) {
                        p.setColor(acc);
                        if (!day) p.setShadowLayer(8 * gmul, 0, 0, acc);
                        c.drawCircle(px, DOTS_Y, 5, p);
                        p.clearShadowLayer();
                    } else {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(1.6f);
                        p.setColor(day ? 0x99283C55 : 0x99D6E2F0);
                        c.drawCircle(px, DOTS_Y, 4.2f, p);
                        p.setStyle(Paint.Style.FILL);
                    }
                }
                hitBottom = DOTS_Y + 14;
            }
            hits.add(new Hit(new RectF(groupL - 14, NY - 40, groupR + 14, hitBottom),
                    ctl::nextFrequencyOfCurrent, a::showFrequencies));
        } else if (shownFreq > 0) {
            RectF b = pill(c, NY - 12, "+  שמירה ברשימה", this::saveToFirstEmpty, null);
            groupL = b.left; groupR = b.right;
        }
        // lines of light either side of the name
        float ly = NY - 14;
        int amb = day ? 0xFFE07A20 : AMBER, vio = day ? 0xFF7A3BD6 : VIOLET;
        lightLine(c, groupL - 26 - 200, ly, 200, new int[]{0, amb, hue}, amb);
        lightLine(c, groupR + 26, ly, 200, new int[]{hue, vio, 0}, vio);
        // what the station sends, the status, or "frequency 2 of 3", under the name
        if (!side.isEmpty() && core.connected) {
            tp.setTypeface(fReg);
            tp.setTextSize(20);
            String sd = TextUtils.ellipsize(side, tp, 720, TextUtils.TruncateAt.END).toString();
            text(c, sd, W / 2, SIDE_Y, 20, fReg, status.isEmpty() ? k(0xA6CDDAE8) : (day ? 0xFFB85A00 : AMBER), Paint.Align.CENTER);
        }
    }

    private void lightLine(Canvas c, float x, float cy, float w, int[] colors, int glowColor) {
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(x, 0, x + w, 0, colors, null, Shader.TileMode.CLAMP));
        p.setShadowLayer(6, 0, 0, alpha(glowColor, 0.6f));
        c.drawRoundRect(x, cy - 1, x + w, cy + 1, 1, 1, p);
        p.clearShadowLayer();
        p.setShader(null);
    }

    private RectF pill(Canvas c, float cy, String label, Runnable tap, Runnable hold) {
        tp.setTypeface(fMed);
        tp.setTextSize(20);
        float w = tp.measureText(label) + 44;
        RectF b = new RectF(W / 2 - w / 2, cy - 23, W / 2 + w / 2, cy + 23);
        glassBox(c, b, false);
        text(c, label, W / 2, cy + 7, 20, fMed, k(0xFFE6EEF6), Paint.Align.CENTER);
        hits.add(new Hit(b, tap, hold));
        return b;
    }

    private void saveToFirstEmpty() {
        Store.PresetList list = store.active();
        int slot = list.firstEmpty();
        Store.Station st = ctl.saveCurrentTo(slot);
        if (st != null) android.widget.Toast.makeText(a, "נשמר בכפתור " + (slot + 1), android.widget.Toast.LENGTH_SHORT).show();
        render();
    }

    private void drawScale(Canvas c, long now, int hue) {
        boolean am = core.isAm();
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        float center = dragPreview > 0 ? dragPreview : currentScale(now);
        float cx = (SC_L + SC_R) / 2f, base = TICK_BASE;
        float ppr = am ? 0.6f : PX_PER_RAW;
        int step = am ? 9 : 20, mid = am ? 90 : 100, lab = am ? 180 : 200;
        c.save();
        c.clipRect(SC_L, SC_TOP, SC_R, SC_BOT + 4);
        int first = (int) ((center - (cx - SC_L) / ppr) / step) * step;
        for (int raw = Math.max(min - (min % step), first); raw <= max; raw += step) {
            float x = cx + (raw - center) * ppr;
            if (x < SC_L - 2) continue;
            if (x > SC_R + 2) break;
            float edge = Math.min(1f, Math.min(x - SC_L, SC_R - x) / ((SC_R - SC_L) * 0.08f));
            int h; float alpha, sw;
            if (raw % lab == 0) { h = 34; alpha = 1f; sw = 2f; }
            else if (raw % mid == 0) { h = 24; alpha = 0.72f; sw = 1.4f; }
            else { h = 14; alpha = 0.45f; sw = 1.2f; }
            p.reset();
            p.setColor(alpha(k(0xFFE8F0FA), alpha * edge));
            c.drawRect(x - sw / 2, base - h, x + sw / 2, base, p);
            // a label is never cut by the edge: near it, none is drawn
            if (raw % lab == 0 && x - SC_L > 24 && SC_R - x > 24)
                text(c, am ? String.valueOf(raw) : String.valueOf(raw / 100), x, base + 28, 22, fMed,
                        alpha(k(0xFFDCE6F2), 0.85f * edge), Paint.Align.CENTER);
        }
        c.restore();
        // needle: soft pool of light, amber flare, glowing core
        float breathe = 0.5f + 0.2f * (float) Math.sin((now - t0) / 1000f * 2 * Math.PI / 4);
        glow(c, cx, base - 6, 80, 22, alpha(hue, breathe));
        glow(c, cx, base + 2, 22, 9, alpha(AMBER, 0.9f));
        float needleTop = SC_TOP + 12;
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, needleTop, 0, base + 4, new int[]{day ? acc : Color.WHITE, day ? acc : Color.WHITE, hue, AMBER},
                new float[]{0f, 0.4f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        p.setShadowLayer(14, 0, 0, hue);
        c.drawRoundRect(cx - 2f, needleTop, cx + 2f, base + 4, 2f, 2f, p);
        p.clearShadowLayer();
        p.setShader(null);
        // no value above the needle: the big number follows the finger (render())
    }

    /** Seek and step: frameless glass arrows (pictures), no box behind them. */
    /** Seek and step like a smart TV: thin white chevrons, a small word under each; a focus ring while pressed. */
    private void drawBlades(Canvas c) {
        float sx = DW / 1280f, y = TICK_BASE - 94;
        tvArrow(c, 40 * sx, y, true, false, "חיפוש", () -> ctl.seekNext(false));
        tvArrow(c, 140 * sx, y, false, false, "0.1", () -> { core.takeAudio(); ctl.stepTenth(false); });
        tvArrow(c, W - 140 * sx - 80, y, false, true, "0.1", () -> { core.takeAudio(); ctl.stepTenth(true); });
        tvArrow(c, W - 40 * sx - 80, y, true, true, "חיפוש", () -> ctl.seekNext(true));
    }

    private final Path chev = new Path();

    private void tvArrow(Canvas c, float x, float y, boolean seek, boolean up, String word, Runnable run) {
        RectF box = new RectF(x, y, x + 80, y + 104);
        boolean down = pressing && box.contains(downX, downY);
        if (down) {   // the focus ring of a TV
            p.reset();
            p.setAntiAlias(true);
            p.setColor(alpha(acc, day ? 0.12f : 0.10f));
            if (!day) p.setShadowLayer(16 * gmul, 0, 0, alpha(acc, 0.45f));
            c.drawRoundRect(box, 22, 22, p);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(acc);
            c.drawRoundRect(box, 22, 22, p);
            p.setStyle(Paint.Style.FILL);
        }
        float size = seek ? 64 : 52, k = size / 48f, cx = box.centerX(), cy = box.top + 44;
        chev.reset();
        if (seek) {
            float[][] pts = up ? new float[][]{{14, 12, 26, 24, 14, 36}, {26, 12, 38, 24, 26, 36}} : new float[][]{{34, 12, 22, 24, 34, 36}, {22, 12, 10, 24, 22, 36}};
            for (float[] q : pts) { chev.moveTo(q[0], q[1]); chev.lineTo(q[2], q[3]); chev.lineTo(q[4], q[5]); }
        } else if (up) { chev.moveTo(19, 12); chev.lineTo(31, 24); chev.lineTo(19, 36); }
        else { chev.moveTo(29, 12); chev.lineTo(17, 24); chev.lineTo(29, 36); }
        c.save();
        c.translate(cx - 24 * k, cy - 24 * k);
        c.scale(k, k);
        p.reset();
        p.setAntiAlias(true);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(2.4f);
        p.setColor(day ? 0xFF14263A : 0xFFF2F8FF);
        if (!day) p.setShadowLayer(6, 0, 0, alpha(acc, 0.55f * gmul));
        c.drawPath(chev, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.FILL);
        c.restore();
        text(c, word, cx, box.bottom - 12, 15, fReg, day ? 0xA62A3C55 : 0x9ED6E2F0, Paint.Align.CENTER);
        hits.add(new Hit(new RectF(x - 10, y - 8, x + 90, y + 112), run, null));
    }

    private void drawPresets(Canvas c, long now, float t, Store.Station cur, int hue) {
        Store.PresetList list = store.active();
        int n = buttons();
        float pitch = BW + GAP, right = W - MARGIN;
        float fs = BW / 234f;   // text grows with the buttons
        c.save();
        c.clipRect(0, BTOP - 40, W, BTOP + BH + 36);
        for (int slot = 0; slot < n; slot++) {
            float x = right - BW - slot * pitch + scroll;
            if (x > W + 20 || x + BW < -20) {
                // off screen: keep its light state settled
                continue;
            }
            String id = list.get(slot);
            final Store.Station st = id == null ? null : store.stations.get(id);
            boolean isCur = st != null && cur != null && st.id.equals(cur.id);
            boolean chosen = isCur && st.id.equals(chosenId);
            if (chosen != onNow[slot]) { onNow[slot] = chosen; onAt[slot] = now; }
            float k = store.motion == 2 ? 1f : Math.min(1f, (now - onAt[slot]) / 400f);
            onAlpha[slot] = onNow[slot] ? k : 1 - k;
            if (onAt[slot] == 0) onAlpha[slot] = onNow[slot] ? 1 : 0;
            float on = onAlpha[slot];
            boolean faint = isCur && !chosen;
            int h = st != null && store.stationColors ? (st.colorValue() | 0xFF000000) : acc;

            RectF face = new RectF(x, BTOP, x + BW, BTOP + BH);
            boolean sunk = sink(c, face);
            int hd = day ? dayAccent(h) : h;
            if (day) {
                // light frosted glass made from the same picture; lit = the coloured rim multiplied over it
                glow(c, x + BW / 2, BTOP + BH + 4, BW / 2 - 10, 10, on > 0.01f ? alpha(hd, 0.35f * on) : 0x30284670);
                p.reset();
                p.setFilterBitmap(true);
                p.setAntiAlias(true);
                if (btnD != null) {
                    p.setAlpha(Math.round(255 * (st == null ? 0.55f : 1f)));
                    r.set(x - 22 * SCX, BTOP - 18 * SCY, x - 22 * SCX + 350 * SCX, BTOP - 18 * SCY + 178 * SCY);
                    c.drawBitmap(btnD, null, r, p);
                }
                if (btnA != null && (on > 0.01f || faint)) {
                    hueRotate(cm, -19f);
                    p.setColorFilter(new ColorMatrixColorFilter(cm));
                    p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY));
                    p.setAlpha(Math.round(255 * Math.max(on, faint ? 0.4f : 0f)));
                    r.set(x - 24 * SCX, BTOP - 26 * SCY, x - 24 * SCX + 360 * SCX, BTOP - 26 * SCY + 193 * SCY);
                    c.drawBitmap(btnA, null, r, p);
                    p.setXfermode(null);
                    p.setColorFilter(null);
                }
            } else {
                // light under the button
                glow(c, x + BW / 2, BTOP + BH + 6, BW / 2 - 14, 10, alpha(on > 0.01f ? AMBER : h, 0.18f + 0.6f * on));
                if (on > 0.01f) glow(c, x + BW / 2, BTOP + BH + 6, BW / 2 - 30, 8, alpha(h, 0.7f * on));

                p.reset();
                p.setFilterBitmap(true);
                p.setAntiAlias(true);
                if (btnN != null) {
                    p.setAlpha(Math.round(255 * (st == null ? 0.45f : 1f) * (1 - on)));
                    r.set(x - 22 * SCX, BTOP - 18 * SCY, x - 22 * SCX + 350 * SCX, BTOP - 18 * SCY + 178 * SCY);
                    c.drawBitmap(btnN, null, r, p);
                }
                if (btnA != null && (on > 0.01f || faint)) {
                    float ph = (float) Math.sin(t * 2 * Math.PI / 6);
                    hueRotate(cm, -38f * (0.5f + 0.5f * ph));
                    float br = 1f + 0.09f * (1 + ph);
                    cm2.setScale(br, br, br, 1);
                    cm.postConcat(cm2);
                    p.setColorFilter(new ColorMatrixColorFilter(cm));
                    // the station reached by hand: a faint rim only
                    p.setAlpha(Math.round(255 * Math.max(on, faint ? 0.32f : 0f)));
                    r.set(x - 24 * SCX, BTOP - 26 * SCY, x - 24 * SCX + 360 * SCX, BTOP - 26 * SCY + 193 * SCY);
                    c.drawBitmap(btnA, null, r, p);
                    p.setColorFilter(null);
                }
            }
            // a slow light running along the lit rim, top one way and bottom the other
            if (on > 0.01f && store.motion < 2) {
                float slant0 = BH * 0.2f;
                float u = 0.5f - 0.5f * (float) Math.cos(t * 2 * Math.PI / 7);
                float span = BW - 2 * slant0 - 60;
                float tx = x + slant0 + 30 + span * u, bx = x + BW - slant0 - 30 - span * u;
                glow(c, tx + slant0 * 0.5f, BTOP + 3, 38, 3, alpha(day ? hd : Color.WHITE, 0.9f * on));
                glow(c, tx + slant0 * 0.5f, BTOP + 3, 24, 2, alpha(hd, 0.8f * on));
                glow(c, bx - slant0 * 0.5f, BTOP + BH - 4, 38, 3, alpha(day ? 0xFF7A3BD6 : VIOLET, 0.8f * on));
            }

            // contents: the big number on the right; the name beside it, faded at its end; frequency, +N and bars below
            float rx = x + BW - 44 * fs, cy = BTOP + BH / 2;
            float leftLimit = x + 32 * fs;
            if (st == null) {
                text(c, "+", x + BW / 2, cy + 14 * fs, 40 * fs, fLight, k(0x99D6E2F0), Paint.Align.CENTER);
            } else {
                boolean lit = on > 0.5f;
                String num = String.valueOf(slot + 1);
                float numX = x + BW - 34 * fs - BH * 0.1f;
                if (lit && !day) tp.setShadowLayer(14, 0, 0, hd);
                text(c, num, numX, cy + 17 * fs, 48 * fs, fLight, lit ? k(Color.WHITE) : (day ? 0xD9283C55 : 0xD9E8F0F8), Paint.Align.RIGHT);
                float numW = tp.measureText(num);
                tp.clearShadowLayer();
                rx = numX - numW - 12 * fs;
                // the name: larger, and when too long it fades out instead of "..."
                tp.setTypeface(fSemi);
                tp.setTextSize(24 * fs);
                tp.setTextAlign(Paint.Align.RIGHT);
                String label = st.label();
                float maxW = rx - leftLimit;
                float nw = tp.measureText(label);
                int nameInk = k(Color.WHITE);
                float ny = BTOP + 52 * fs;
                if (nw > maxW) {
                    c.save();
                    c.clipRect(leftLimit, BTOP, rx + 4, BTOP + BH);
                    tp.setShader(new LinearGradient(leftLimit, 0, leftLimit + maxW * 0.2f, 0,
                            nameInk & 0x00FFFFFF, nameInk, Shader.TileMode.CLAMP));
                    c.drawText(label, rx, ny, tp);
                    tp.setShader(null);
                    c.restore();
                } else {
                    text(c, label, rx, ny, 24 * fs, fSemi, nameInk, Paint.Align.RIGHT);
                }
                int raw = isCur && core.freq > 0 ? core.freq : st.bestFreq();
                String fq = RadioCore.formatFreq(raw);
                tp.setTypeface(fMed);
                tp.setTextSize(20 * fs);
                float fw = tp.measureText(fq);
                float ly = BTOP + BH - 18 * fs;
                float fx = rx;
                text(c, fq, fx, ly, 20 * fs, fMed, k(Color.WHITE), Paint.Align.RIGHT);
                float px = fx - fw - 12 * fs;
                // more frequencies of the same station: "+2"
                if (st.candidates().size() > 1) {
                    String more = "+" + (st.candidates().size() - 1);
                    tp.setTypeface(fSemi);
                    tp.setTextSize(18 * fs);
                    float mw = tp.measureText(more);
                    if (px - mw - 40 * fs > leftLimit) {
                        text(c, more, px, ly, 18 * fs, fSemi, lit ? hd : (day ? 0xFF3E5168 : 0xFFBFD0E2), Paint.Align.RIGHT);
                        px -= mw + 12 * fs;
                    }
                }
                // signal: four bars, growing
                Store.Freq f = st.find(raw);
                int bars = f == null ? 0 : Math.round(Store.bars(f) * 4 / 5f);
                float bw6 = 6 * fs, bgap = 3 * fs;
                float bl = px - (4 * bw6 + 3 * bgap);
                if (bl > leftLimit - 6) {
                    for (int b = 0; b < 4; b++) {
                        p.reset();
                        p.setAntiAlias(true);
                        boolean on4 = b < bars;
                        p.setColor(on4 ? (lit ? hd : (day ? 0xD9283C55 : 0xD9E1ECF8)) : (day ? 0x2E142840 : 0x33FFFFFF));
                        float bh4 = (7 + b * 4) * fs, bx4 = bl + b * (bw6 + bgap);
                        c.drawRoundRect(bx4, ly - bh4 + 1 * fs, bx4 + bw6, ly + 1 * fs, 1.5f, 1.5f, p);
                    }
                }
            }
            if (sunk) c.restore();
            if (x + BW < 0 || x > W) continue;
            final boolean isPlaying = isCur;
            final int sl = slot;
            hits.add(new Hit(new RectF(Math.max(0, x), BTOP, Math.min(W, x + BW), BTOP + BH), () -> {
                if (st != null) { chosenId = st.id; ctl.playSlot(sl); }
                else if (core.freq > 0) { ctl.saveCurrentTo(sl); render(); }
                else a.slotMenu(sl, null);
            }, () -> {
                if (core.freq > 0 && !isPlaying && st != null) a.confirmReplace(sl, st);
                else if (core.freq > 0 && !isPlaying) { ctl.saveCurrentTo(sl); render(); }
                else a.slotMenu(sl, st);
            }));
        }
        c.restore();
        // where we are in the strip: a thin track with a light thumb
        float max = maxScroll();
        if (max > 0) {
            float tw = 260, tx = W / 2 - tw / 2, ty = BTOP + BH + 40;
            p.reset();
            p.setAntiAlias(true);
            p.setColor(k(0x24D6E2F0));
            c.drawRoundRect(tx, ty, tx + tw, ty + 4, 2, 2, p);
            float thumb = Math.max(36, tw * visible / (float) n);
            // RTL: the first buttons are on the right, so the thumb starts on the right
            float pos = Math.max(0, Math.min(1, scroll / max));
            float thx = tx + (tw - thumb) * (1 - pos);
            p.setColor(acc);
            p.setShadowLayer(8, 0, 0, alpha(acc, 0.7f));
            c.drawRoundRect(thx, ty, thx + thumb, ty + 4, 2, 2, p);
            p.clearShadowLayer();
        }
    }

    // ------------------------------------------------------------ touch
    /** A live, untouchable copy for the settings' preview. */
    void setPreview(boolean on) { preview = on; }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (preview) return false;
        float[] pt = {ev.getX(), ev.getY()};
        inv.mapPoints(pt);
        float x = pt[0], y = pt[1];
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                invalidate();
                downX = lastX = x;
                downY = y;
                dragging = swiping = listSwiping = longDone = false;
                pressing = true;   // what is under the finger is drawn sunk in
                scrollAt = -1;   // catch a moving strip where it is
                downScroll = scroll;
                postDelayed(longPress, 550);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !swiping && !listSwiping && Math.abs(x - downX) > 24) {   // a finger in a moving car shakes: up to 24 is still a tap
                    removeCallbacks(longPress);
                    pressing = false;
                    if (downY > SC_TOP && downY < SC_BOT && downX > SC_L && downX < SC_R) dragging = true;
                    else if (downY > BTOP - 20) { swiping = true; downScroll = scroll; downX = x; }
                    else if (downY < BAR_TOP + BAR_H + 8 && downX > stripL && listMax > 0) { listSwiping = true; downX = x; downScroll = listScroll; }
                }
                if (dragging) {
                    float center = dragPreview > 0 ? dragPreview : shownFreq;
                    float ppr = core.isAm() ? 0.6f : PX_PER_RAW;
                    int grid = core.isAm() ? 9 : 10;
                    float v = center - (x - lastX) / ppr;
                    int snapped = Math.round(v / grid) * grid;
                    int prev = dragPreview;
                    dragPreview = Math.max(core.isAm() ? 522 : 8750, Math.min(core.isAm() ? 1620 : 10800, snapped));
                    lastX = x;
                    if (dragPreview != prev) render();   // the big number rolls to it as the finger moves
                    else invalidate();
                } else if (swiping) {
                    float s = downScroll + (x - downX), max = maxScroll();
                    // a little give past the ends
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
                    scaleFrom = scaleTo = target;
                    if (target > 0) {
                        pendingFreq = target;
                        pendingAt = SystemClock.uptimeMillis();
                        core.takeAudio();
                        ctl.tuneTo(target, null);
                    }
                } else if (swiping) {
                    vt.computeCurrentVelocity(1000);
                    float v = vt.getXVelocity() / scale;          // design units a second
                    float pitch = BW + GAP;
                    float proj = scroll + v * 0.28f;
                    swiping = false;
                    scrollToPos(Math.round(proj / pitch) * pitch);
                } else if (listSwiping) {
                    listSwiping = false;
                } else if (!longDone) {
                    if (y > SC_TOP + 40 && y < SC_BOT && x > SC_L && x < SC_R) {
                        // a tap on the scale brings that point to the needle
                        float ppr = core.isAm() ? 0.6f : PX_PER_RAW;
                        int grid = core.isAm() ? 9 : 10;
                        float cx = (SC_L + SC_R) / 2f;
                        int target = Math.round((shownFreq + (x - cx) / ppr) / grid) * grid;
                        if (shownFreq > 0 && target > 0) { core.takeAudio(); ctl.tuneTo(target, null); }
                    } else {
                        Hit h = find(x, y);
                        if (h != null && h.tap != null) {
                            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                            h.tap.run();
                        }
                    }
                }
                dragging = swiping = listSwiping = false;
                pressing = false;
                recycleVt();
                if (scrollAt < 0) {   // never left between two buttons
                    float pitch = BW + GAP, snap = Math.round(scroll / pitch) * pitch;
                    if (Math.abs(scroll - snap) > 0.5f) scrollToPos(snap);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (swiping) scrollToPos(Math.round(scroll / (BW + GAP)) * (BW + GAP));
                dragging = swiping = listSwiping = false;
                pressing = false;
                dragPreview = -1;
                recycleVt();
                invalidate();
                return true;
        }
        return true;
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
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            h.hold.run();
        }
    }

    private Hit find(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(x, y)) return hits.get(i);
        return null;
    }

    // ------------------------------------------------------------ helpers
    /** A light ink of the night screen, as dark ink of the same strength in the day. */
    private int k(int c) { return day ? (c & 0xFF000000) | 0x0F1B2A : c; }

    private void text(Canvas c, String s, float x, float y, float size, Typeface f, int color, Paint.Align al) {
        if (s == null || s.isEmpty()) return;
        tp.setTypeface(f);
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(al);
        c.drawText(s, x, y, tp);
    }

    static int alpha(int c, float a) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255) << 24) | (c & 0xFFFFFF);
    }

    /** Hue rotation as a colour matrix (degrees). */
    private static void hueRotate(ColorMatrix out, float deg) {
        double rad = Math.toRadians(deg);
        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
        float lr = 0.213f, lg = 0.715f, lb = 0.072f;
        out.set(new float[]{
                lr + cos * (1 - lr) + sin * (-lr), lg + cos * (-lg) + sin * (-lg), lb + cos * (-lb) + sin * (1 - lb), 0, 0,
                lr + cos * (-lr) + sin * (0.143f), lg + cos * (1 - lg) + sin * (0.140f), lb + cos * (-lb) + sin * (-0.283f), 0, 0,
                lr + cos * (-lr) + sin * (-(1 - lr)), lg + cos * (-lg) + sin * (lg), lb + cos * (1 - lb) + sin * (lb), 0, 0,
                0, 0, 0, 1, 0});
    }
}
