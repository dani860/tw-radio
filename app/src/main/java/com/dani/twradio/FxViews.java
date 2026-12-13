package com.dani.twradio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Hand-drawn pieces of the futuristic theme. Sizes are in "sketch pixels" × scale. */
final class FxViews {

    private FxViews() { }

    static final int INK = Color.rgb(3, 5, 10);
    static final int PAPER = Color.rgb(244, 247, 251);
    static final int PURPLE = Color.rgb(123, 77, 255);
    static final int CARD_BASE = Color.rgb(10, 15, 30);

    static int alpha(int c, float a) {
        return Color.argb(Math.round(Color.alpha(c) * a), Color.red(c), Color.green(c), Color.blue(c));
    }

    /** A second colour for two-tone gradients: hue turned by {@code deg}. */
    static int partner(int c, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + deg + 360) % 360;
        hsv[2] = Math.min(1f, hsv[2] * 0.95f);
        return Color.HSVToColor(hsv);
    }

    private static RadialGradient blob(float cx, float cy, float r, int c, float stop) {
        return new RadialGradient(cx, cy, Math.max(1, r), new int[]{c, alpha(c, 0f)},
                new float[]{0f, stop}, Shader.TileMode.CLAMP);
    }

    // ------------------------------------------------------------------
    /** Near-black background with two soft coloured glows. */
    static final class GlowBackground extends View {
        int accent;
        float strength = 1f;  // lower at night
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlowBackground(Context c, int accent) { super(c); this.accent = accent; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = w / 1280f;
            c.drawColor(INK);
            p.setShader(blob(250 * s, 90 * s, 410 * s, alpha(accent, 0.42f * strength), 0.62f));
            c.drawRect(0, 0, w, h, p);
            p.setShader(blob(w - 500 * s, h, 380 * s, alpha(PURPLE, 0.32f * strength), 0.62f));
            c.drawRect(0, 0, w, h, p);
        }
    }

    // ------------------------------------------------------------------
    /** Text filled with a vertical white-to-accent gradient (the big station name). */
    static final class GradientText extends TextView {
        int accent;

        GradientText(Context c, int accent) { super(c); this.accent = accent; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            shade();
        }

        void shade() {
            int h = Math.max(1, getHeight());
            int end = Color.rgb((255 + Color.red(accent) * 4) / 5, (255 + Color.green(accent) * 4) / 5,
                    (255 + Color.blue(accent) * 4) / 5);
            getPaint().setShader(new LinearGradient(0, 0, 0, h, new int[]{Color.WHITE, Color.WHITE, end},
                    new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            invalidate();
        }
    }

    // ------------------------------------------------------------------
    /** Animated "cover art" card, tilted in 3D, with rings and a reflection. */
    static final class CoverView extends View {
        int accent;
        String freq = "", name = "";
        boolean animate = true;
        private float s = 1f;
        private final float cardPx;      // card size (square), in sketch px
        private final float reflPx = 44; // reflection height
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mask = new Paint();
        private final Path clip = new Path();
        private RadialGradient g1, g2, g3;
        private LinearGradient gloss;

        CoverView(Context c, int accent, float scale, float cardPx) {
            super(c);
            this.accent = accent;
            this.s = scale;
            this.cardPx = cardPx;
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setRotationY(-16);
            setRotationX(4);
            setCameraDistance(9000 * getResources().getDisplayMetrics().density);
        }

        int wantedWidth() { return Math.round(cardPx * s); }
        int wantedHeight() { return Math.round((cardPx + 10 + reflPx) * s); }

        void setAccent(int a) {
            if (a == accent) return;
            accent = a;
            g1 = null;
            invalidate();
        }

        private void shaders(float W) {
            g1 = blob(0.8f * W, 0.15f * W, 0.85f * W, accent, 0.6f);
            g2 = blob(0.1f * W, 0.95f * W, 0.9f * W, PURPLE, 0.62f);
            g3 = blob(0.35f * W, 0.3f * W, 0.6f * W, Color.argb(0x55, 0xFF, 0x2D, 0x8A), 0.7f);
            gloss = new LinearGradient(0, 0, 0.45f * W, W, new int[]{0x47FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.38f}, Shader.TileMode.CLAMP);
            clip.reset();
            clip.addRoundRect(new RectF(0, 0, W, W), 36 * s, 36 * s, Path.Direction.CW);
        }

        private void drawCard(Canvas c, float W, long t) {
            c.save();
            c.clipPath(clip);
            c.drawColor(CARD_BASE);
            p.setStyle(Paint.Style.FILL);
            for (Shader sh : new Shader[]{g1, g2, g3}) {
                p.setShader(sh);
                c.drawRect(0, 0, W, W, p);
            }
            p.setShader(null);
            // rings
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.6f * s);
            float base = 90 * s;
            for (int k = 0; k < 3; k++) {
                float ph = ((t % 3600) / 3600f + k / 3f) % 1f;
                p.setColor(Color.argb(Math.round(0.7f * (1 - ph) * 0.55f * 255), 255, 255, 255));
                c.drawCircle(W / 2, W / 2, base * (0.6f + 0.9f * ph), p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(gloss);
            c.drawRect(0, 0, W, W, p);
            p.setShader(null);
            // texts
            tp.setColor(Color.argb(230, 255, 255, 255));
            tp.setTypeface(Fonts.digits);
            tp.setTextSize(14 * s);
            tp.setLetterSpacing(0.14f);
            tp.setTextAlign(Paint.Align.LEFT);
            c.drawText(freq, 24 * s, 22 * s - tp.ascent(), tp);
            tp.setLetterSpacing(0f);
            tp.setColor(Color.WHITE);
            tp.setTypeface(Fonts.display);
            float size = 76 * s;
            tp.setTextSize(size);
            float avail = W - 50 * s;
            float w = tp.measureText(name);
            if (w > avail) tp.setTextSize(size * avail / w);
            tp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(name, W - 26 * s, W - 18 * s - tp.descent(), tp);
            c.restore();
            // edge
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f * s);
            p.setColor(0x33FFFFFF);
            c.drawPath(clip, p);
            p.setStyle(Paint.Style.FILL);
        }

        @Override protected void onDraw(Canvas c) {
            float W = cardPx * s;
            if (g1 == null) shaders(W);
            long t = SystemClock.uptimeMillis();
            drawCard(c, W, t);
            // reflection
            float top = W + 10 * s, bottom = top + reflPx * s;
            int layer = c.saveLayer(0, top, W, bottom, null);
            c.save();
            c.translate(0, top + W);
            c.scale(1, -1);
            drawCard(c, W, t);
            c.restore();
            mask.setShader(new LinearGradient(0, top, 0, bottom, 0x40000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, top, W, bottom, mask);
            c.restoreToCount(layer);
            if (animate && isShown()) postInvalidateDelayed(40);
        }
    }

    // ------------------------------------------------------------------
    /** The FM band as a line: current frequency glows, the station's other frequencies are rings. */
    static final class DialView extends View {
        interface Tap { void tune(int raw); }

        int accent;
        int min = 8750, max = 10800;
        int current = 0;
        final List<Integer> others = new ArrayList<>();
        String caption = "";
        Tap tap;
        private float s = 1f;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        DialView(Context c, int accent, float scale) { super(c); this.accent = accent; s = scale; }

        private float x(int raw) {
            float w = getWidth();
            float f = (raw - min) / (float) (max - min);
            return Math.max(8 * s, Math.min(w - 8 * s, f * w));
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth();
            float ly = 10 * s;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x2EFFFFFF);
            c.drawRect(0, ly, w, ly + Math.max(1, s), p);
            // labels
            p.setTypeface(Fonts.digitsLight);
            p.setTextSize(11 * s);
            p.setColor(0x80F4F7FB);
            float ty = 24 * s - p.ascent();
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText(String.valueOf(Math.round(min / 100f)), 0, ty, p);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(String.valueOf(Math.round((min + max) / 200f)), w / 2, ty, p);
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(String.valueOf(Math.round(max / 100f)), w, ty, p);
            // other frequencies
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * s);
            for (int raw : others) {
                if (raw == current) continue;
                p.setStyle(Paint.Style.FILL);
                p.setColor(INK);
                c.drawCircle(x(raw), ly, 5 * s, p);
                p.setStyle(Paint.Style.STROKE);
                p.setColor(accent);
                c.drawCircle(x(raw), ly, 5 * s, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (current >= min && current <= max) {
                float cx = x(current);
                for (int i = 3; i >= 1; i--) {
                    p.setColor(alpha(accent, 0.12f));
                    c.drawCircle(cx, ly, (8 + i * 6) * s, p);
                }
                p.setColor(accent);
                c.drawCircle(cx, ly, 8 * s, p);
                if (!caption.isEmpty()) {
                    p.setTypeface(Fonts.textBold);
                    p.setTextSize(13 * s);
                    p.setColor(PAPER);
                    float tw = p.measureText(caption);
                    float tx = Math.max(tw / 2, Math.min(w - tw / 2, cx));
                    p.setTextAlign(Paint.Align.CENTER);
                    c.drawText(caption, tx, 22 * s - p.ascent(), p);
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
            if (e.getAction() != MotionEvent.ACTION_UP || tap == null) return false;
            int best = 0;
            float bestD = 40 * s;
            for (int raw : others) {
                float d = Math.abs(x(raw) - e.getX());
                if (d < bestD) { bestD = d; best = raw; }
            }
            if (best != 0 && best != current) { tap.tune(best); return true; }
            return false;
        }
    }

    // ------------------------------------------------------------------
    /** Simple line icons, drawn rather than loaded. */
    static final class IconView extends View {
        static final int SEARCH = 0, SLIDERS = 1, LIST = 2, MORE = 3, STOP = 4,
                SEEK_BACK = 5, STEP_BACK = 6, STEP_FWD = 7, SEEK_FWD = 8;
        int kind;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        IconView(Context c, int kind, float scale) {
            super(c);
            this.kind = kind;
            s = scale;
            p.setColor(PAPER);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        void setTint(int color) { p.setColor(color); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float u = 22 * s / 24f; // the sketch icons use a 24-unit box drawn at 22 px
            c.save();
            c.translate(cx - 12 * u, cy - 12 * u);
            p.setStrokeWidth(1.8f * u);
            p.setStyle(Paint.Style.STROKE);
            switch (kind) {
                case SEARCH:
                    c.drawCircle(11 * u, 11 * u, 7 * u, p);
                    c.drawLine(20 * u, 20 * u, 16.5f * u, 16.5f * u, p);
                    break;
                case SLIDERS:
                    c.drawLine(4 * u, 7 * u, 14 * u, 7 * u, p);
                    c.drawLine(18 * u, 7 * u, 20 * u, 7 * u, p);
                    c.drawLine(4 * u, 17 * u, 8 * u, 17 * u, p);
                    c.drawLine(12 * u, 17 * u, 20 * u, 17 * u, p);
                    c.drawCircle(16 * u, 7 * u, 2 * u, p);
                    c.drawCircle(10 * u, 17 * u, 2 * u, p);
                    break;
                case LIST:
                    for (int i = 0; i < 3; i++) {
                        c.drawLine(9 * u, (6 + i * 6) * u, 20 * u, (6 + i * 6) * u, p);
                        c.drawPoint(5 * u, (6 + i * 6) * u, p);
                    }
                    break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    for (int i = 0; i < 3; i++) c.drawCircle((5 + i * 7) * u, 12 * u, 1.8f * u, p);
                    break;
                case STOP:
                    p.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(new RectF(6 * u, 6 * u, 18 * u, 18 * u), 2 * u, 2 * u, p);
                    break;
                default:
                    p.setStyle(Paint.Style.FILL);
                    boolean fwd = kind == STEP_FWD || kind == SEEK_FWD;
                    boolean seek = kind == SEEK_BACK || kind == SEEK_FWD;
                    if (!fwd) { c.scale(-1, 1, 12 * u, 12 * u); }
                    path.reset();
                    if (seek) {
                        tri(3, 12);
                        tri(11, 12);
                        c.drawPath(path, p);
                        c.drawRect(19.5f * u, 6 * u, 21.5f * u, 18 * u, p);
                    } else {
                        tri(8, 12);
                        c.drawPath(path, p);
                    }
                    break;
            }
            c.restore();
        }

        private void tri(float x, float cy) {
            float u = 22 * s / 24f;
            path.moveTo(x * u, (cy - 6) * u);
            path.lineTo((x + 8) * u, cy * u);
            path.lineTo(x * u, (cy + 6) * u);
            path.close();
        }
    }

    // ------------------------------------------------------------------
    /** Background of a station "poster" card: two colour glows, a ring, a sheen and an edge. */
    static final class PosterDrawable extends Drawable {
        private final int c1, c2;
        private final boolean on, empty;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        PosterDrawable(int c1, int c2, boolean on, boolean empty, float scale) {
            this.c1 = c1;
            this.c2 = c2;
            this.on = on;
            this.empty = empty;
            this.s = scale;
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width(), h = b.height(), r = 22 * s;
            RectF rf = new RectF(b);
            Path clip = new Path();
            clip.addRoundRect(rf, r, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            if (empty) {
                c.drawColor(0x0FFFFFFF);
            } else {
                c.drawColor(CARD_BASE);
                p.setShader(new RadialGradient(b.left + 0.9f * w, b.top + 0.1f * h, Math.max(w, h) * 1.0f,
                        new int[]{c1, alpha(c1, 0f)}, new float[]{0f, 0.58f}, Shader.TileMode.CLAMP));
                c.drawRect(rf, p);
                p.setShader(new RadialGradient(b.left + 0.05f * w, b.bottom, Math.max(w, h) * 1.0f,
                        new int[]{c2, alpha(c2, 0f)}, new float[]{0f, 0.62f}, Shader.TileMode.CLAMP));
                c.drawRect(rf, p);
                p.setShader(null);
                // decorative ring in the corner
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, s));
                p.setColor(0x29FFFFFF);
                c.drawCircle(b.left + 35 * s, b.top + 35 * s, 85 * s, p);
                p.setColor(0x1FFFFFFF);
                c.drawCircle(b.left + 35 * s, b.top + 35 * s, 112 * s, p);
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(b.left, b.top, b.left + 0.4f * w, b.bottom,
                        new int[]{0x33FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.4f}, Shader.TileMode.CLAMP));
                c.drawRect(rf, p);
                p.setShader(null);
            }
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            if (on) {
                p.setStrokeWidth(3 * s);
                p.setColor(Color.WHITE);
            } else {
                p.setStrokeWidth(Math.max(1, s));
                p.setColor(empty ? 0x40FFFFFF : 0x24FFFFFF);
            }
            float in = p.getStrokeWidth() / 2;
            c.drawRoundRect(new RectF(rf.left + in, rf.top + in, rf.right - in, rf.bottom - in), r, r, p);
            p.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
