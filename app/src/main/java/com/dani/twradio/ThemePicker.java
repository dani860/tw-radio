package com.dani.twradio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Themes as tiles, each with a small picture of its main screen: the "שידור" tile is
 * the real screen drawn small, the others a sketch in their own colours and fonts.
 */
final class ThemePicker {
    interface OnPick { void pick(Theme t); }

    private static Bitmap broadcastShot;
    private static final java.util.Map<String, Bitmap> classicShots = new java.util.HashMap<>();
    private static final java.util.Map<String, Bitmap> classicShots = new java.util.HashMap<>();

    static View grid(MainActivity a, Controller ctl, String currentId, int columns, OnPick cb) {
        broadcastShot = null;   // drawn again with today's colours
        classicShots.clear();
        classicShots.clear();
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout row = null;
        int acc = Glass.accent(ctl.store);
        for (int i = 0; i < Theme.ALL.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(a);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
                rl.bottomMargin = Glass.dp(a, 14);
                box.addView(row, rl);
            }
            final Theme t = Theme.ALL[i];
            boolean on = t.id.equals(currentId);
            LinearLayout tile = new LinearLayout(a);
            tile.setOrientation(LinearLayout.VERTICAL);
            Thumb th = new Thumb(a, ctl, t, on, acc);
            tile.addView(th, new LinearLayout.LayoutParams(-1, -2));
            TextView name = Glass.text(a, t.title, 16, on ? "semibold" : "regular", on ? Glass.INK : Glass.SOFT);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setPadding(0, Glass.dp(a, 8), 0, 0);
            tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
            tile.setOnClickListener(v -> cb.pick(t));
            tile.setContentDescription(t.title);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i % columns != 0) tl.setMarginStart(Glass.dp(a, 12));
            row.addView(tile, tl);
        }
        // fill the last row so the tiles keep their size
        if (row != null) for (int k = Theme.ALL.length % columns; k > 0 && k < columns; k++) {
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, 1, 1f);
            tl.setMarginStart(Glass.dp(a, 12));
            row.addView(new View(a), tl);
        }
        return box;
    }

    /** The real "שידור" screen, drawn once, small. */
    private static Bitmap shot(MainActivity a, Controller ctl) {
        if (broadcastShot != null) return broadcastShot;
        try {
            BroadcastView v = new BroadcastView(a, ctl);
            v.setPreview(true);
            int w = 1256, h = 696;
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, w, h);
            Bitmap big = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(big));
            broadcastShot = Bitmap.createScaledBitmap(big, 480, 266, true);
            big.recycle();
        } catch (Throwable e) {
            RadioCore.get().log("theme shot: " + e);
        }
        return broadcastShot;
    }

    /** A classic theme's real screen, in today's light, drawn once, small. */
    private static Bitmap classicShot(MainActivity a, Controller ctl, String id) {
        Bitmap b = classicShots.get(id);
        if (b != null) return b;
        try {
            ClassicView v = new ClassicView(a, ctl, id, Theme.isNight(ctl.store));
            v.setPreview(true);
            int w = 1280, h = 720;
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, w, h);
            Bitmap big = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(big));
            b = Bitmap.createScaledBitmap(big, 480, 270, true);
            big.recycle();
            classicShots.put(id, b);
        } catch (Throwable e) {
            RadioCore.get().log("theme shot " + id + ": " + e);
        }
        return b;
    }

    /** A classic theme's real main screen, drawn once, small (day or night as now). */
    private static Bitmap classicShot(MainActivity a, Controller ctl, String id) {
        Bitmap b = classicShots.get(id);
        if (b != null) return b;
        try {
            ClassicView v = new ClassicView(a, ctl, id, Theme.isNight(ctl.store));
            v.setPreview(true);
            int w = 1256, h = 696;
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, w, h);
            Bitmap big = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(big));
            b = Bitmap.createScaledBitmap(big, 480, 266, true);
            big.recycle();
            classicShots.put(id, b);
        } catch (Throwable e) {
            RadioCore.get().log("theme shot " + id + ": " + e);
        }
        return b;
    }

    static final class Thumb extends View {
        private final MainActivity a;
        private final Controller ctl;
        private final Theme t;
        private final boolean on;
        private final int acc;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        private final RectF r = new RectF();

        Thumb(MainActivity a, Controller ctl, Theme t, boolean on, int acc) {
            super(a);
            this.a = a;
            this.ctl = ctl;
            this.t = t;
            this.on = on;
            this.acc = acc;
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            setMeasuredDimension(w, Math.round(w * 9 / 16f));
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h * 0.08f;
            clip.reset();
            r.set(0, 0, w, h);
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            if (Theme.BROADCAST.equals(t.id)) {
                Bitmap b = shot(a, ctl);
                if (b != null) c.drawBitmap(b, null, r, p);
            } else {
                Bitmap b = classicShot(a, ctl, t.id);
                if (b != null) c.drawBitmap(b, null, r, p); else sketch(c, w, h);
            }
            c.restore();
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            float sw = on ? Math.max(2, h / 45f) : Math.max(1, h / 150f);
            p.setStrokeWidth(sw);
            p.setColor(on ? acc : Glass.RIM);
            if (on) p.setShadowLayer(h / 14f, 0, 0, acc);
            r.set(sw / 2, sw / 2, w - sw / 2, h - sw / 2);
            c.drawRoundRect(r, rad, rad, p);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.FILL);
        }

        /** The theme in miniature: its background, its big line, its buttons. */
        private void sketch(Canvas c, float w, float h) {
            int[] bg = t.background.length > 1 ? t.background : new int[]{t.background[0], t.background[0]};
            p.setShader(new LinearGradient(0, 0, 0, h, bg, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            float cr = Math.max(2, t.radius * h / 360f);
            if (t.layout == Theme.LAYOUT_C) {
                // now-playing panel on the right, big buttons on the left
                r.set(w * 0.62f, h * 0.08f, w * 0.95f, h * 0.92f);
                p.setColor(t.panel);
                c.drawRoundRect(r, cr, cr, p);
                big(c, "97.5", t.freq(), w * 0.785f, h * 0.5f, h * 0.2f, t.text);
                small(c, "כאן 88", w * 0.785f, h * 0.68f, h * 0.08f, t.dim);
                for (int row = 0; row < 2; row++)
                    for (int col = 0; col < 3; col++) {
                        float cw = w * 0.17f, ch = h * 0.34f;
                        float x = w * 0.05f + col * (cw + w * 0.02f), y = h * 0.12f + row * (ch + h * 0.06f);
                        card(c, x, y, cw, ch, cr, row == 0 && col == 2);
                    }
                return;
            }
            String main = t.layout == Theme.LAYOUT_A ? "כאן 88" : "97.5";
            Typeface f = t.layout == Theme.LAYOUT_A ? t.name() : t.freq();
            big(c, main, f, w / 2, h * 0.44f, h * 0.24f, t.text);
            small(c, t.layout == Theme.LAYOUT_A ? "97.5 FM" : "כאן 88", w / 2, h * 0.58f, h * 0.08f,
                    t.layout == Theme.LAYOUT_A ? t.accent : t.dim);
            float cw = w * 0.2f, gap = w * 0.033f, y = h * 0.7f, ch = h * 0.2f;
            for (int k = 0; k < 4; k++) card(c, w - gap - (k + 1) * cw - k * gap, y, cw, ch, cr, k == 0);
        }

        private void card(Canvas c, float x, float y, float cw, float ch, float cr, boolean hi) {
            r.set(x, y, x + cw, y + ch);
            p.setColor(hi ? t.cardHi : t.card);
            c.drawRoundRect(r, cr, cr, p);
            if (hi) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1.5f, ch / 18f));
                p.setColor(t.accent);
                c.drawRoundRect(r, cr, cr, p);
                p.setStyle(Paint.Style.FILL);
            }
            p.setColor(hi ? t.cardOnText : t.cardText);
            p.setAlpha(150);
            c.drawRoundRect(x + cw * 0.3f, y + ch * 0.38f, x + cw * 0.85f, y + ch * 0.52f, 2, 2, p);
            p.setAlpha(255);
        }

        private void big(Canvas c, String s, Typeface f, float x, float y, float size, int color) {
            p.setTypeface(f);
            p.setTextSize(size);
            p.setColor(color);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, x, y, p);
        }

        private void small(Canvas c, String s, float x, float y, float size, int color) {
            p.setTypeface(t.body());
            p.setTextSize(size);
            p.setColor(color);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, x, y, p);
        }
    }
}
