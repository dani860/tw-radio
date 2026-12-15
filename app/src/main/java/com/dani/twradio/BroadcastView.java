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
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Theme "שידור": the whole main screen drawn in one view, at design coordinates
 * (1256 × 696, scaled to fit), from the approved canvas design "קו · שידור".
 * Glass buttons, seek blades and icons are pictures (assets/broadcast); everything
 * that changes (frequency, names, scale, signal) is drawn live on top. It moves:
 * coloured light drifts, the playing button's rim shifts colour, digits roll, the
 * scale slides. Nothing moves faster than ~30 frames a second, and only while shown.
 */
final class BroadcastView extends View {

    static final float DW = 1256f, DH = 696f;
    private static final int CYAN = 0xFF38E1FF, AMBER = 0xFFFF9A3C, VIOLET = 0xFFA64BFF, RED = 0xFFE0365A;

    // preset row geometry (design units)
    private static final float GAP = 12;
    private float BW = 190, BH = 86, BTOP = 556;
    private float SC = 190 / 310f;
    /** Personal look, read every frame: accent, glow strength, motion. */
    private int acc = CYAN;
    private float gmul = 1f;
    private boolean preview;
    // scale
    private static final float SC_TOP = 384, SC_BOT = 496, PX_PER_RAW = 0.4f;
    /** Width of the screen in design units: 1256 at 16:9, more on wider screens. */
    private float W = DW, SC_L = 239, SC_R = 1017, BX0 = 28, gapX = GAP;
    // seek / step blades
    private static final float BLADE_TOP = 404, BLADE_H = 72;

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;

    private Bitmap btnN, btnA, seekL, stepL, stepR, seekR, antenna, bcast;
    private Typeface fThin, fLight, fReg, fMed, fSemi, fBold;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix(), inv = new Matrix();
    private final RectF r = new RectF();
    private final ColorMatrix cm = new ColorMatrix(), cm2 = new ColorMatrix();
    private final Path streak = new Path();

    private boolean active;
    private final long t0 = SystemClock.uptimeMillis();
    private int page = 0;

    // shown state + animations
    private int shownFreq = 0, fromFreq = 0;
    private long freqAt = 0;
    private float scaleFrom = 0, scaleTo = 0;
    private long scaleAt = 0;
    private String playingId = null;
    private final float[] onAlpha = new float[6];
    private final long[] onAt = new long[6];
    private final boolean[] onNow = new boolean[6];
    private final DecelerateInterpolator ease = new DecelerateInterpolator(2.2f);

    // touch
    private float downX, downY, lastX;
    private boolean dragging, longDone, swiping;
    private int dragPreview = -1;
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
        btnN = bmp(c, "btn_normal"); btnA = bmp(c, "btn_active");
        seekL = bmp(c, "seek_left"); stepL = bmp(c, "step_left");
        stepR = bmp(c, "step_right"); seekR = bmp(c, "seek_right");
        antenna = bmp(c, "antenna"); bcast = bmp(c, "bcast");
        fThin = face(c, "extralight"); fLight = face(c, "light"); fReg = face(c, "regular");
        fMed = face(c, "medium"); fSemi = face(c, "semibold"); fBold = face(c, "bold");
        shownFreq = core.freq;
        scaleFrom = scaleTo = core.freq > 0 ? core.freq : 9750;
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
        Store.PresetList list = store.active();
        for (int i = 0; i < 6; i++) {
            String sid = list.get(page * 6 + i);
            boolean on = sid != null && sid.equals(id);
            if (on != onNow[i]) {
                onNow[i] = on;
                onAt[i] = now;
            }
        }
        playingId = id;
        if (pages() <= page) page = Math.max(0, pages() - 1);
        invalidate();
    }

    private float currentScale(long now) {
        float k = store.motion == 2 ? 1f : Math.min(1f, (now - scaleAt) / 640f);
        return scaleFrom + (scaleTo - scaleFrom) * ease.getInterpolation(k);
    }

    private int pages() {
        int buttons = Math.max(6, store.active().size() + 1);
        return (buttons + 5) / 6;
    }

    // ------------------------------------------------------------ drawing
    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float t = (now - t0) / 1000f * (store.motion == 1 ? 0.5f : store.motion == 2 ? 0f : 1f);
        float s = Math.min(getWidth() / DW, getHeight() / DH);
        W = getWidth() / s;                       // fill the whole width
        float hDesign = getHeight() / s;          // and the whole height
        float ox = 0, oy = (hDesign - DH) / 2f * s;
        SC_L = 239; SC_R = W - 239;
        acc = store.accentColor | 0xFF000000;
        gmul = store.glowLevel == 0 ? 0.55f : store.glowLevel == 2 ? 1.5f : 1f;
        if (store.bigButtons) { BW = 200; BH = 91; BTOP = 548; } else { BW = 190; BH = 86; BTOP = 556; }
        SC = BW / 310f;
        gapX = Math.max(store.bigButtons ? 8 : GAP, (W - 2 * 28 - 6 * BW) / 5f);
        BX0 = (W - (6 * BW + 5 * gapX)) / 2f;
        c.drawColor(0xFF090D14);
        if (oy > 0) {   // taller than 16:9: the background goes on above and below
            p.reset();
            p.setShader(new LinearGradient(0, 0, 0, getHeight(), new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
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
        p.setShader(new LinearGradient(0, 0, 0, DH, new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, DH, p);
        // soft light in the playing colour behind the frequency
        glow(c, W / 2, 0.32f * DH, 760, 330, alpha(hue, 0.14f));
        // drifting coloured light
        float d1 = (float) Math.sin(t * 2 * Math.PI / 14), d2 = (float) Math.sin(t * 2 * Math.PI / 18 + 1.3);
        glow(c, 160 + 40 * d1, 300 - 14 * d1, 300, 160, alpha(AMBER, 0.26f));
        glow(c, W - 166 - 40 * d2, 280 + 14 * d2, 330, 180, alpha(VIOLET, 0.26f));
        glow(c, W / 2, 580, 270, 110, alpha(hue, 0.13f));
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

    private void drawTopBar(Canvas c) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0x26AFCDEB);
        c.drawRect(36, 61, W - 36, 62, p);
        // clock
        text(c, android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis()).toString(),
                W / 2, 38, 22, fReg, 0xFFE2EBF4, Paint.Align.CENTER);
        // lists (right side, right to left)
        float x = W - 36;
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean on = i == store.activeList;
            String name = store.lists.get(i).name;
            tp.setTypeface(on ? fSemi : fReg);
            tp.setTextSize(18);
            float w = tp.measureText(name);
            text(c, name, x, 37, 18, on ? fSemi : fReg, on ? Color.WHITE : 0x99D6E2F0, Paint.Align.RIGHT);
            if (on) {
                p.setColor(acc);
                p.setShadowLayer(8, 0, 0, acc);
                c.drawCircle(x - w - 10, 31, 3, p);
                p.clearShadowLayer();
            }
            hits.add(new Hit(new RectF(x - w - 18, 8, x + 6, 56), () -> {
                store.activeList = idx;
                store.save();
                page = 0;
                render();
            }, () -> a.listMenu(idx)));
            x -= w + (on ? 18 : 0) + 30;
            if (x < W / 2 + 80) break;
        }
        hits.add(new Hit(new RectF(x - 26, 8, x + 10, 56), a::addList, null));
        text(c, "+", x - 8, 39, 24, fLight, 0x80D6E2F0, Paint.Align.CENTER);

        // left side: settings, all stations, scan, then STEREO / AF
        float lx = 36;
        lx = iconButton(c, lx, 0, a::showSettings);
        lx = iconButton(c, lx, 1, a::showDirectory);
        lx = iconButton(c, lx, ctl.scanning ? 3 : 2, () -> { if (ctl.scanning) ctl.cancelAll(); else a.confirmScan(); });
        lx += 14;
        boolean st = (core.statusFlags & 0x10) != 0;
        int ink = st ? Color.WHITE : 0x59D6E2F0;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setColor(ink);
        c.drawCircle(lx + 6, 31, 5, p);
        c.drawCircle(lx + 14, 31, 5, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "STEREO", lx + 26, 37, 16, fMed, ink, Paint.Align.LEFT);
        tp.setTypeface(fMed);
        tp.setTextSize(16);
        float ax = lx + 26 + tp.measureText("STEREO") + 16;
        boolean af = core.afOn();
        text(c, "AF", ax, 37, 16, fMed, af ? Color.WHITE : 0x59D6E2F0, Paint.Align.LEFT);
        hits.add(new Hit(new RectF(ax - 8, 8, ax + 34, 56), () -> ctl.setAfWanted(!core.afOn()), null));
    }

    /** Small line icons in the top bar: 0 settings, 1 list, 2 search, 3 stop. */
    private float iconButton(Canvas c, float x, int kind, Runnable r) {
        float cx = x + 18, cy = 31;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xCCD6E2F0);
        if (kind == 0) {
            c.drawCircle(cx, cy, 4, p);
            for (int k = 0; k < 8; k++) {
                double an = k * Math.PI / 4;
                c.drawLine(cx + (float) Math.cos(an) * 7.5f, cy + (float) Math.sin(an) * 7.5f,
                        cx + (float) Math.cos(an) * 10f, cy + (float) Math.sin(an) * 10f, p);
            }
        } else if (kind == 1) {
            c.drawLine(cx - 9, cy - 6, cx + 9, cy - 6, p);
            c.drawLine(cx - 9, cy, cx + 9, cy, p);
            c.drawLine(cx - 9, cy + 6, cx + 4, cy + 6, p);
        } else if (kind == 2) {
            c.drawCircle(cx - 2, cy - 2, 6.5f, p);
            c.drawLine(cx + 3, cy + 3, cx + 9, cy + 9, p);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(AMBER);
            c.drawRoundRect(cx - 7, cy - 7, cx + 7, cy + 7, 2, 2, p);
        }
        p.setStyle(Paint.Style.FILL);
        hits.add(new Hit(new RectF(x, 6, x + 36, 56), r, null));
        return x + 44;
    }

    private void drawFrequency(Canvas c, long now, int hue) {
        int raw = shownFreq;
        boolean fm = raw <= 0 || RadioCore.isFmRaw(raw);
        String to = raw > 0 ? RadioCore.formatFreq(raw) : "---";
        String from = fromFreq > 0 ? RadioCore.formatFreq(fromFreq) : to;
        float k = store.motion == 2 ? 1f : Math.min(1f, (now - freqAt) / 560f);
        float e = ease.getInterpolation(k);

        float size = store.bigFreq ? 172 : 146;
        tp.setTypeface(fThin);
        tp.setTextSize(size);
        tp.setLetterSpacing(-0.02f);
        float digitW = tp.measureText("0");
        float dotW = tp.measureText(".");
        float width = widthOf(to, digitW, dotW);
        float gap = 26, antW = 108 * size / 146f, antH = 111 * size / 146f;
        float total = antW + gap + width;
        float x0 = (W - total) / 2f;
        float top = store.bigFreq ? 132 : 150, box = size * 0.96f, base = top + box * 0.86f;

        if (antenna != null) {
            p.reset();
            p.setFilterBitmap(true);
            p.setAntiAlias(true);
            r.set(x0, top + box / 2f - antH / 2f, x0 + antW, top + box / 2f + antH / 2f);
            c.drawBitmap(antenna, null, r, p);
        }
        // digits, right-aligned to the slot of the new value; rolling per changed digit
        float x = x0 + antW + gap;
        String a1 = pad(from, to.length()), b1 = to;
        tp.setColor(0xFFF5F9FD);
        tp.setShadowLayer(24, 0, 0, 0x2EFFFFFF);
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
        if (!fm) text(c, "kHz", x + 10, base, 26, fReg, 0xC7D8E4F2, Paint.Align.LEFT);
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

    private void drawInfo(Canvas c, Store.Station cur, int hue) {
        // "97.5 MHz" between two lines of light
        String fq = shownFreq > 0 ? RadioCore.formatFreq(shownFreq) + " " + RadioCore.unit(shownFreq) : "";
        tp.setTypeface(fReg);
        tp.setTextSize(26);
        float tw = tp.measureText(fq);
        float iconW = 36, gap = 12;
        float groupW = tw + gap + iconW;
        float gx = (W - groupW) / 2f, cy = 314;
        text(c, fq, gx, cy + 9, 26, fReg, 0xC7D8E4F2, Paint.Align.LEFT);
        if (bcast != null) {
            p.reset();
            p.setFilterBitmap(true);
            r.set(gx + tw + gap, cy - 14.5f, gx + tw + gap + iconW, cy + 14.5f);
            c.drawBitmap(bcast, null, r, p);
        }
        lightLine(c, gx - 18 - 220, cy, 220, new int[]{0, AMBER, hue}, AMBER);
        lightLine(c, gx + groupW + 18, cy, 220, new int[]{hue, VIOLET, 0}, VIOLET);

        // name line, or what to do with a frequency without a name
        float ny = 358;
        String nm = cur != null ? cur.label() : "";
        if (nm.isEmpty() && core.ps != null && !core.ps.trim().isEmpty()) nm = core.ps.trim();
        String status = ctl.status == null ? "" : ctl.status;
        String side = !status.isEmpty() ? status : (core.rt == null ? "" : core.rt.trim());
        int[] fc = ctl.frequencyCounter();
        if (side.isEmpty() && fc != null && fc[1] > 1) side = "תדר " + Math.max(1, fc[0]) + " מתוך " + fc[1];

        if (!core.connected) {
            text(c, "אין חיבור לרדיו", W / 2, ny + 9, 24, fSemi, AMBER, Paint.Align.CENTER);
        } else if (ctl.newAreaOffer != null && !ctl.scanning) {
            pill(c, ny, "אזור חדש · לסרוק?", a::confirmScan, ctl::dismissNewArea);
        } else if (ctl.offerJoin()) {
            String g = Seed.guess(shownFreq);
            pill(c, ny, g != null ? "כנראה " + g + " · לחבר?" : "אין שם · איזו תחנה?", a::joinUnnamed, ctl::dismissJoin);
        } else if (nm.isEmpty() && shownFreq > 0 && Seed.guess(shownFreq) != null) {
            // from the national map, by region: shown as a guess until the station's own code confirms it
            String g = Seed.guess(shownFreq);
            tp.setTypeface(fSemi);
            tp.setTextSize(26);
            float gw = tp.measureText(g);
            tp.setTypeface(fReg);
            tp.setTextSize(17);
            float kw = tp.measureText("כנראה");
            float right = (W + gw + kw + 12) / 2f;
            text(c, "כנראה", right, ny + 8, 17, fReg, 0x99CDDAE8, Paint.Align.RIGHT);
            text(c, g, right - kw - 12, ny + 9, 26, fSemi, 0xCCFFFFFF, Paint.Align.RIGHT);
            p.reset();
            p.setAntiAlias(true);
            p.setColor(alpha(acc, 0.6f));
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{6, 5}, 0));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            c.drawLine(right - kw - 12 - gw, ny + 16, right - kw - 12, ny + 16, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            hits.add(new Hit(new RectF(right - kw - gw - 24, ny - 22, right + 10, ny + 22), a::joinUnnamed, null));
        } else if (!nm.isEmpty()) {
            tp.setTypeface(fBold);
            tp.setTextSize(26);
            String name = TextUtils.ellipsize(nm, tp, 520, TextUtils.TruncateAt.END).toString();
            float nw = tp.measureText(name);
            tp.setTypeface(fReg);
            tp.setTextSize(17);
            String sd = TextUtils.ellipsize(side, tp, 440, TextUtils.TruncateAt.END).toString();
            float sw = sd.isEmpty() ? 0 : tp.measureText(sd) + 14;
            float right = (W + nw + sw) / 2f;
            text(c, name, right, ny + 9, 26, fBold, Color.WHITE, Paint.Align.RIGHT);
            if (!sd.isEmpty())
                text(c, sd, right - nw - 14, ny + 8, 17, fReg, status.isEmpty() ? 0x99CDDAE8 : AMBER, Paint.Align.RIGHT);
            hits.add(new Hit(new RectF(right - nw - 10, ny - 22, right + 10, ny + 22),
                    ctl::nextFrequencyOfCurrent, a::showFrequencies));
        } else if (shownFreq > 0) {
            pill(c, ny, "+  שמירה ברשימה", this::saveToFirstEmpty, null);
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

    private void pill(Canvas c, float cy, String label, Runnable tap, Runnable hold) {
        tp.setTypeface(fMed);
        tp.setTextSize(17);
        float w = tp.measureText(label) + 36;
        RectF b = new RectF(W / 2 - w / 2, cy - 19, W / 2 + w / 2, cy + 19);
        p.reset();
        p.setAntiAlias(true);
        p.setColor(0x0AFFFFFF);
        c.drawRoundRect(b, 9, 9, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(0x47AFCDEB);
        c.drawRoundRect(b, 9, 9, p);
        p.setStyle(Paint.Style.FILL);
        text(c, label, W / 2, cy + 6, 17, fMed, 0xFFDCE6F0, Paint.Align.CENTER);
        hits.add(new Hit(b, tap, hold));
    }

    private void saveToFirstEmpty() {
        Store.PresetList list = store.active();
        int slot = list.size();
        for (int i = 0; i < list.size(); i++) if (list.get(i) == null) { slot = i; break; }
        Store.Station st = ctl.saveCurrentTo(slot);
        if (st != null) android.widget.Toast.makeText(a, "נשמר בכפתור " + (slot + 1), android.widget.Toast.LENGTH_SHORT).show();
        render();
    }

    private void drawScale(Canvas c, long now, int hue) {
        boolean am = core.isAm();
        int min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
        int max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
        float center = dragPreview > 0 ? dragPreview : currentScale(now);
        float cx = (SC_L + SC_R) / 2f, base = SC_BOT - 26;
        float ppr = am ? 0.6f : PX_PER_RAW;
        int step = am ? 9 : 20, mid = am ? 90 : 100, lab = am ? 180 : 400;
        c.save();
        c.clipRect(SC_L, SC_TOP, SC_R, SC_BOT + 4);
        int first = (int) ((center - (cx - SC_L) / ppr) / step) * step;
        for (int raw = Math.max(min - (min % step), first); raw <= max; raw += step) {
            float x = cx + (raw - center) * ppr;
            if (x < SC_L - 2) continue;
            if (x > SC_R + 2) break;
            float edge = Math.min(1f, Math.min(x - SC_L, SC_R - x) / ((SC_R - SC_L) * 0.08f));
            int h; float alpha;
            if (raw % lab == 0) { h = 26; alpha = 0.8f; }
            else if (raw % mid == 0) { h = 18; alpha = 0.5f; }
            else { h = 10; alpha = 0.28f; }
            p.reset();
            p.setColor(alpha(0xFFE1ECF8, alpha * edge));
            c.drawRect(x - 0.5f, base - h, x + 0.5f, base, p);
            if (raw % lab == 0)
                text(c, am ? String.valueOf(raw) : String.valueOf(raw / 100), x, SC_BOT - 4, 17, fReg,
                        alpha(0xFFCDDAE8, 0.6f * edge), Paint.Align.CENTER);
        }
        c.restore();
        // needle: soft pool of light, amber flare, glowing core
        float breathe = 0.5f + 0.2f * (float) Math.sin((now - t0) / 1000f * 2 * Math.PI / 4);
        glow(c, cx, base - 6, 80, 22, alpha(hue, breathe));
        glow(c, cx, base + 2, 22, 9, alpha(AMBER, 0.9f));
        p.reset();
        p.setAntiAlias(true);
        p.setShader(new LinearGradient(0, 416, 0, base + 4, new int[]{Color.WHITE, Color.WHITE, hue, AMBER},
                new float[]{0f, 0.4f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        p.setShadowLayer(14, 0, 0, hue);
        c.drawRoundRect(cx - 1.5f, 416, cx + 1.5f, base + 4, 1.5f, 1.5f, p);
        p.clearShadowLayer();
        p.setShader(null);
        // value above the needle
        int shown = dragPreview > 0 ? dragPreview : shownFreq;
        tp.setShadowLayer(12, 0, 0, hue);
        text(c, shown > 0 ? RadioCore.formatFreq(shown) : "", cx, 404, 22, fMed, Color.WHITE, Paint.Align.CENTER);
        tp.clearShadowLayer();
    }

    private void drawBlades(Canvas c) {
        blade(c, seekL, 30, 82, () -> ctl.seekNext(false));
        blade(c, stepL, 120, 74, () -> { core.takeAudio(); ctl.stepTenth(false); });
        blade(c, stepR, W - 30 - 82 - 8 - 74, 74, () -> { core.takeAudio(); ctl.stepTenth(true); });
        blade(c, seekR, W - 30 - 82, 82, () -> ctl.seekNext(true));
    }

    private void blade(Canvas c, Bitmap b, float x, float w, Runnable r) {
        if (b != null) {
            p.reset();
            p.setFilterBitmap(true);
            p.setAntiAlias(true);
            RectF d = new RectF(x, BLADE_TOP, x + w, BLADE_TOP + BLADE_H);
            c.drawBitmap(b, null, d, p);
        }
        hits.add(new Hit(new RectF(x - 6, BLADE_TOP - 6, x + w + 6, BLADE_TOP + BLADE_H + 6), r, null));
    }

    private void drawPresets(Canvas c, long now, float t, Store.Station cur, int hue) {
        Store.PresetList list = store.active();
        int n = pages();
        if (page >= n) page = n - 1;
        int buttons = Math.max(6, list.size() + 1);
        for (int i = 0; i < 6; i++) {
            final int slot = page * 6 + i;
            float x = BX0 + (5 - i) * (BW + gapX);
            if (slot >= buttons) continue;
            String id = list.get(slot);
            final Store.Station st = id == null ? null : store.stations.get(id);
            boolean playing = st != null && cur != null && st.id.equals(cur.id);
            if (playing != onNow[i]) { onNow[i] = playing; onAt[i] = now; }
            float k = store.motion == 2 ? 1f : Math.min(1f, (now - onAt[i]) / 400f);
            onAlpha[i] = onNow[i] ? k : 1 - k;
            if (onAt[i] == 0) onAlpha[i] = onNow[i] ? 1 : 0;
            float on = onAlpha[i];
            int h = st != null && store.stationColors ? (st.colorValue() | 0xFF000000) : acc;

            // light under the button
            glow(c, x + BW / 2, BTOP + BH + 6, BW / 2 - 14, 10, alpha(on > 0.01f ? AMBER : h, 0.18f + 0.6f * on));
            if (on > 0.01f) glow(c, x + BW / 2, BTOP + BH + 6, BW / 2 - 30, 8, alpha(h, 0.7f * on));

            p.reset();
            p.setFilterBitmap(true);
            p.setAntiAlias(true);
            if (btnN != null) {
                p.setAlpha(Math.round(255 * (st == null ? 0.45f : 1f) * (1 - on)));
                r.set(x - 22 * SC, BTOP - 18 * SC, x - 22 * SC + 350 * SC, BTOP - 18 * SC + 178 * SC);
                c.drawBitmap(btnN, null, r, p);
            }
            if (btnA != null && on > 0.01f) {
                float ph = (float) Math.sin(t * 2 * Math.PI / 6);
                hueRotate(cm, -38f * (0.5f + 0.5f * ph));
                float br = 1f + 0.09f * (1 + ph);
                cm2.setScale(br, br, br, 1);
                cm.postConcat(cm2);
                p.setColorFilter(new ColorMatrixColorFilter(cm));
                p.setAlpha(Math.round(255 * on));
                r.set(x - 24 * SC, BTOP - 26 * SC, x - 24 * SC + 360 * SC, BTOP - 26 * SC + 193 * SC);
                c.drawBitmap(btnA, null, r, p);
                p.setColorFilter(null);
            }

            // contents: number on the right, name and frequency beside it
            float right = x + BW - 30, cy = BTOP + BH / 2;
            if (st == null) {
                text(c, "+", x + BW / 2, cy + 12, 34, fLight, 0x80D6E2F0, Paint.Align.CENTER);
            } else {
                String num = String.valueOf(slot + 1);
                tp.setTypeface(fLight);
                tp.setTextSize(40);
                float numW = tp.measureText(num);
                tp.setShadowLayer(on > 0.5f ? 14 : 0.01f, 0, 0, on > 0.5f ? h : 0);
                text(c, num, right, cy + 14, 40, fLight, on > 0.5f ? Color.WHITE : 0xD9E8F0F8, Paint.Align.RIGHT);
                tp.clearShadowLayer();
                float tr = right - numW - 12;
                float maxW = tr - (x + 26);
                tp.setTypeface(fSemi);
                tp.setTextSize(18);
                String nm = TextUtils.ellipsize(st.label(), tp, maxW, TextUtils.TruncateAt.END).toString();
                text(c, nm, tr, cy - 3, 18, fSemi, Color.WHITE, Paint.Align.RIGHT);
                int raw = playing && core.freq > 0 ? core.freq : st.bestFreq();
                String fq = RadioCore.formatFreq(raw);
                tp.setTypeface(fReg);
                tp.setTextSize(15);
                float fw = tp.measureText(fq);
                // frequency, then three little signal pills to its left
                text(c, fq, tr, cy + 20, 15, fReg, on > 0.5f ? Color.WHITE : 0xA6D6E2F0, Paint.Align.RIGHT);
                Store.Freq f = st.find(raw);
                int bars = f == null ? 0 : Math.round(Store.bars(f) * 3 / 5f);
                float px = tr - fw - 10;
                float[] ws = {5, 10, 14};
                for (int b = 0; b < 3; b++) {
                    p.reset();
                    p.setAntiAlias(true);
                    boolean lit = b < bars;
                    p.setColor(lit ? (on > 0.5f ? h : 0xB3E4EDF6) : 0x29FFFFFF);
                    c.drawRoundRect(px - ws[b], cy + 13, px, cy + 17, 2, 2, p);
                    px -= ws[b] + 3;
                }
            }
            final boolean isPlaying = playing;
            hits.add(new Hit(new RectF(x, BTOP, x + BW, BTOP + BH), () -> {
                if (st != null) ctl.playSlot(slot);
                else if (core.freq > 0) { ctl.saveCurrentTo(slot); render(); }
                else a.slotMenu(slot, null);
            }, () -> {
                if (core.freq > 0 && !isPlaying && st != null) a.confirmReplace(slot, st);
                else if (core.freq > 0 && !isPlaying) { ctl.saveCurrentTo(slot); render(); }
                else a.slotMenu(slot, st);
            }));
        }
        // page dots
        if (n > 1) {
            float w = n * 14;
            float x = W / 2 + w / 2;
            for (int pg = 0; pg < n; pg++) {
                p.reset();
                p.setAntiAlias(true);
                p.setColor(pg == page ? acc : 0x4DD6E2F0);
                float dw = pg == page ? 16 : 6;
                c.drawRoundRect(x - dw, 676, x, 680, 2, 2, p);
                x -= 14 + (pg == page ? 10 : 0);
            }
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
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x;
                downY = y;
                dragging = swiping = longDone = false;
                postDelayed(longPress, 550);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !swiping && Math.abs(x - downX) > 10) {
                    removeCallbacks(longPress);
                    if (downY > SC_TOP && downY < SC_BOT && downX > SC_L && downX < SC_R) dragging = true;
                    else if (downY > BTOP - 10) swiping = true;
                    else dragging = false;
                }
                if (dragging) {
                    float center = dragPreview > 0 ? dragPreview : shownFreq;
                    float ppr = core.isAm() ? 0.6f : PX_PER_RAW;
                    int grid = core.isAm() ? 9 : 10;
                    float v = center - (x - lastX) / ppr;
                    int snapped = Math.round(v / grid) * grid;
                    dragPreview = Math.max(core.isAm() ? 522 : 8750, Math.min(core.isAm() ? 1620 : 10800, snapped));
                    lastX = x;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (dragging) {
                    int target = dragPreview;
                    dragPreview = -1;
                    scaleFrom = scaleTo = target;
                    if (target > 0) { core.takeAudio(); ctl.tuneTo(target, null); }
                } else if (swiping) {
                    int n = pages();
                    if (x - downX < -40 && page > 0) page--;          // right to left: earlier page
                    else if (x - downX > 40 && page < n - 1) page++;
                    render();
                } else if (!longDone) {
                    if (y > SC_TOP && y < SC_BOT && x > SC_L && x < SC_R) {
                        // a tap on the scale brings that point to the needle
                        float ppr = core.isAm() ? 0.6f : PX_PER_RAW;
                        int grid = core.isAm() ? 9 : 10;
                        float cx = (SC_L + SC_R) / 2f;
                        int target = Math.round((shownFreq + (x - cx) / ppr) / grid) * grid;
                        if (shownFreq > 0 && target > 0) { core.takeAudio(); ctl.tuneTo(target, null); }
                    } else {
                        Hit h = find(x, y);
                        if (h != null && h.tap != null) h.tap.run();
                    }
                }
                dragging = swiping = false;
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                dragging = swiping = false;
                dragPreview = -1;
                return true;
        }
        return true;
    }

    private void onLongPress() {
        Hit h = find(downX, downY);
        if (h != null && h.hold != null) {
            longDone = true;
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            h.hold.run();
        }
    }

    private Hit find(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(x, y)) return hits.get(i);
        return null;
    }

    // ------------------------------------------------------------ helpers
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
