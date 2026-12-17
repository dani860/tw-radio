package com.dani.twradio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * The main screen. Every theme is one of three layouts with its own style (design
 * canvas "רדיו לרכב: עיצוב מלוטש", page "שבע ערכות נושא"):
 *
 *   A  name in the middle:  tabs · info │ ◀ name / freq / text / actions ▶ │ 6 buttons │ bar
 *   B  frequency in the middle: name · actions │ ◀ display (scale / tubes / LCD) ▶ │ tabs │ 6 buttons │ bar
 *   C  big buttons: side panel (now playing, ◀ ▶) │ tabs, 8 buttons (2 × 4), bar
 *
 * The same actions everywhere: tap a button = play, hold = save here; arrows tap = 0.1,
 * hold = seek; tap the frequency = type one; "other frequency" tap = next, hold = compare.
 * Sizes are written for a 1280 × 720 screen and scaled.
 */
final class MainScreen {

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;
    private final Theme T;
    private final String style;
    private float s = 1f;
    private int page = 0;

    private TextView name, freq, unit, rt, status;
    private FlapText flapName, flapFreq;
    private TubeDigits tubes;
    private Meter meter;
    private DialBar dial;
    private TextView lcdFlags, lcdGhost;
    private TextView bandChip, stChip, afChip, locChip, altChip, areaChip, joinChip;
    private LinearLayout tabs, presets, dots;
    private TextView pageLabel;
    private TextView scanLabel, bandLabel;
    private FxViews.IconView scanIcon;
    private String lastCards = "";
    private BroadcastView broadcast;
    private ClassicView classic;

    MainScreen(MainActivity a, Controller ctl, Theme t) {
        this.a = a;
        this.ctl = ctl;
        this.core = ctl.core;
        this.store = ctl.store;
        this.T = t;
        this.style = t.id;
    }

    private boolean is(String id) { return style.equals(id); }

    private static int mix(int c, int with, float f) {
        return Color.rgb(Math.round(Color.red(c) + (Color.red(with) - Color.red(c)) * f),
                Math.round(Color.green(c) + (Color.green(with) - Color.green(c)) * f),
                Math.round(Color.blue(c) + (Color.blue(with) - Color.blue(c)) * f));
    }

    private int px(float v) { return Math.round(v * s); }

    private TextView tv(String text, float size, Typeface face, int color) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s);
        t.setTypeface(face);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private GradientDrawable box(int fill, float radius, int stroke, float strokeW) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius * s);
        if (stroke != 0) g.setStroke(Math.max(1, px(strokeW)), stroke);
        return g;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(a);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    private static LinearLayout.LayoutParams weight(int w, int h, float wt) { return new LinearLayout.LayoutParams(w, h, wt); }

    private LinearLayout.LayoutParams gapTop(int w, int h, int gap) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h);
        l.topMargin = px(gap);
        return l;
    }

    private int perPage() { return T.layout == Theme.LAYOUT_C ? 8 : 6; }

    // =================================================================
    View build() {
        Fonts.load(a);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        s = Math.min(dm.widthPixels / 1280f, dm.heightPixels / 720f);
        page = Math.max(0, Math.min(page, pages() - 1));

        if (T.layout == Theme.LAYOUT_D) {
            broadcast = new BroadcastView(a, ctl);
            broadcast.render();
            return broadcast;
        }
        // the seven classic themes: each on its own layout, drawn whole, with the controls of "שידור"
        classic = new ClassicView(a, ctl, T.id, Theme.isNight(store));
        classic.render();
        if (classic != null) return classic;

        FrameLayout root = new FrameLayout(a);
        if (is(Theme.FUTURE_ID)) {
            FxViews.GlowBackground bg = new FxViews.GlowBackground(a, T.accent);
            bg.strength = Theme.isNight(store) ? 0.55f : 1f;
            root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        } else if (is(Theme.RETRO)) {
            root.setBackground(new WoodDrawable(T.background[0], s));
        } else if (is(Theme.TUBES)) {
            root.setBackground(new GlowFill(T.background[0], T.accent, s));
        } else {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, T.background));
        }

        makeCommon();
        View content;
        if (T.layout == Theme.LAYOUT_B) content = layoutB();
        else if (T.layout == Theme.LAYOUT_C) content = layoutC();
        else content = layoutA();
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        lastCards = "";
        render();
        return root;
    }

    /** Pieces every layout uses. */
    private void makeCommon() {
        bandChip = info("FM");
        stChip = info("סטריאו");
        afChip = info("AF");
        locChip = info("LOC");
        afChip.setOnClickListener(v -> ctl.setAfWanted(!core.afOn()));
        locChip.setOnClickListener(v -> core.setLoc(!core.locOn()));

        altChip = action("");
        altChip.setOnClickListener(v -> ctl.nextFrequencyOfCurrent());
        altChip.setOnLongClickListener(v -> { a.showFrequencies(); return true; });
        joinChip = action("אין שם · איזו תחנה?");
        joinChip.setOnClickListener(v -> a.joinUnnamed());
        joinChip.setOnLongClickListener(v -> { ctl.dismissJoin(); return true; });
        areaChip = action("אזור חדש · לסרוק?");
        areaChip.setOnClickListener(v -> a.confirmScan());
        areaChip.setOnLongClickListener(v -> { ctl.dismissNewArea(); return true; });

        tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);

        presets = new PagerRow(a, this::turnPage);
        presets.setOrientation(LinearLayout.VERTICAL);
        presets.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        dots = new LinearLayout(a);
        dots.setGravity(Gravity.CENTER);
        dots.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        pageLabel = tv("", 16, T.body(), T.dim);
        pageLabel.setPadding(px(14), 0, px(14), 0);
        pageLabel.setOnClickListener(v -> turnPage(page + 1 < pages() ? 1 : -page));

        rt = tv("", 19, T.body(), T.dim);
        status = tv("", 17, T.body(), T.warn);
    }

    private HorizontalScrollView tabStrip() {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(tabs);
        return hs;
    }

    private LinearLayout actions() {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER);
        for (TextView t : new TextView[]{altChip, joinChip, areaChip}) {
            LinearLayout.LayoutParams l = lp(-2, px(52));
            l.setMargins(px(6), 0, px(6), 0);
            r.addView(t, l);
        }
        return r;
    }

    private LinearLayout infoRow() {
        LinearLayout r = row();
        for (TextView t : new TextView[]{bandChip, stChip, afChip, locChip}) {
            LinearLayout.LayoutParams l = lp(-2, px(40));
            l.setMarginEnd(px(8));
            r.addView(t, l);
        }
        return r;
    }

    // ------------------------------------------------------------ layout A
    private View layoutA() {
        LinearLayout col = column();
        col.setPadding(px(32), px(22), px(32), px(16));

        LinearLayout top = row();
        top.addView(tabStrip(), weight(0, px(52), 1f));
        top.addView(infoRow(), lp(-2, -2));
        col.addView(top, lp(-1, px(52)));

        LinearLayout center = row();
        center.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // low frequencies on the left
        center.addView(arrowColumn(false, 96, 120, false), lp(px(96), -2));
        LinearLayout now = column();
        now.setGravity(Gravity.CENTER);
        name = tv("", T.nameSize, T.name(), T.text);
        now.addView(name, lp(-1, -2));
        LinearLayout fr = row();
        fr.setGravity(Gravity.CENTER);
        fr.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        freq = tv("", T.freqSize, T.freq(), T.accent);
        unit = tv("MHz", 20, T.body(), T.dim);
        fr.addView(freq, lp(-2, -2));
        LinearLayout.LayoutParams ul = lp(-2, -2);
        ul.leftMargin = px(10);
        fr.addView(unit, ul);
        now.addView(fr, gapTop(-1, -2, 6));
        freq.setOnClickListener(v -> editInPlace(freq));
        name.setOnClickListener(v -> { if (ctl.currentStation() == null && core.ps.isEmpty()) a.askFrequency(); });
        now.addView(rt, gapTop(-1, -2, 6));
        now.addView(status, lp(-1, -2));
        now.addView(actions(), gapTop(-1, -2, 14));
        center.addView(now, weight(0, -2, 1f));
        center.addView(arrowColumn(true, 96, 120, false), lp(px(96), -2));
        col.addView(center, weight(-1, 0, 1f));

        col.addView(presets, gapTop(-1, px(104), 4));
        col.addView(dots, lp(-1, px(24)));

        View line = new View(a);
        line.setBackgroundColor(FxViews.alpha(T.dim, 0.18f));
        col.addView(line, gapTop(-1, Math.max(1, px(1)), 4));
        col.addView(bottomBar(false), gapTop(-1, px(64), 8));
        return col;
    }

    // ------------------------------------------------------------ layout B
    private View layoutB() {
        LinearLayout col = column();
        col.setPadding(px(32), px(20), px(32), px(16));

        LinearLayout head = row();
        LinearLayout who = column();
        name = tv("", T.nameSize, T.name(), T.text);
        name.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        who.addView(name, lp(-1, -2));
        rt.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        who.addView(rt, gapTop(-1, -2, 2));
        status.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        who.addView(status, lp(-1, -2));
        head.addView(who, weight(0, -2, 1f));
        if (!is(Theme.LCD)) head.addView(actions(), lp(-2, -2));
        else name.setVisibility(View.GONE); // the LCD itself shows the name and the text
        col.addView(head, lp(-1, -2));

        LinearLayout center = row();
        center.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        boolean knob = !is(Theme.LCD);
        center.addView(arrowColumn(false, knob ? 92 : 84, 150, knob), lp(px(knob ? 92 : 84), -2));
        LinearLayout disp = column();
        disp.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        View display = is(Theme.RETRO) ? retroScale() : is(Theme.TUBES) ? tubesDisplay() : lcdDisplay();
        disp.addView(display, lp(-1, is(Theme.LCD) ? px(236) : -2));
        if (!is(Theme.RETRO)) {
            dial = new DialBar(a, s, T.accent, T.text, T.dim);
            dial.centered = true;
            dial.labelSize = 16;
            dial.listener = raw -> { core.takeAudio(); ctl.tuneTo(raw, null); };
            dial.setBackground(box(is(Theme.LCD) ? T.panel : FxViews.alpha(Color.BLACK, 0.25f), 12, 0, 0));
            disp.addView(dial, gapTop(-1, px(70), 12));
        }
        LinearLayout.LayoutParams dl = weight(0, -2, 1f);
        dl.setMargins(px(18), 0, px(18), 0);
        center.addView(disp, dl);
        center.addView(arrowColumn(true, knob ? 92 : 84, 150, knob), lp(px(knob ? 92 : 84), -2));
        col.addView(center, weight(-1, 0, 1f));

        LinearLayout tabRow = row();
        tabRow.addView(tabStrip(), weight(0, px(48), 1f));
        if (is(Theme.LCD)) tabRow.addView(actions(), lp(-2, -2));
        tabRow.addView(pageLabel, lp(-2, px(48)));
        col.addView(tabRow, gapTop(-1, px(52), 8));

        col.addView(presets, gapTop(-1, px(is(Theme.RETRO) ? 116 : 96), 8));
        col.addView(bottomBar(true), gapTop(-1, px(56), 12));
        return col;
    }

    /** Retro: a cream scale in a dark frame, the frequency above the ticks, a red needle. */
    private View retroScale() {
        FrameLayout frame = new FrameLayout(a);
        frame.setBackground(box(T.panel, 14, 0, 0));
        frame.setPadding(px(10), px(10), px(10), px(10));
        LinearLayout panel = column();
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(244, 232, 204), Color.rgb(232, 216, 180)}) {{ setCornerRadius(8 * s); }});
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout fr = row();
        fr.setGravity(Gravity.CENTER);
        freq = tv("", T.freqSize, T.freq(), Color.rgb(59, 36, 16));
        unit = tv("MHz", 20, T.body(), Color.rgb(122, 74, 30));
        fr.addView(freq, lp(-2, -2));
        LinearLayout.LayoutParams ul = lp(-2, -2);
        ul.leftMargin = px(10);
        fr.addView(unit, ul);
        freq.setOnClickListener(v -> editInPlace(freq));
        panel.addView(fr, gapTop(-1, -2, 14));
        dial = new DialBar(a, s, T.accent2, Color.rgb(59, 36, 16), Color.rgb(59, 36, 16));
        dial.needle = T.accent2;
        dial.labelSize = 20;
        dial.labelFace = T.freq();
        dial.markColor = Color.rgb(122, 74, 30);
        dial.centered = true;
        dial.listener = raw -> { core.takeAudio(); ctl.tuneTo(raw, null); };
        panel.addView(dial, gapTop(-1, px(104), 4));
        frame.addView(panel, new FrameLayout.LayoutParams(-1, -2));
        return frame;
    }

    /** Tubes: glowing digits in glass tubes and a reception meter beside them. */
    private View tubesDisplay() {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER);
        r.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tubes = new TubeDigits(a, s, T.accent, T.freq());
        tubes.setOnClickListener(v -> a.askFrequency());
        r.addView(tubes, lp(px(440), px(160)));
        unit = tv("MHz", 24, T.freq(), T.dim);
        LinearLayout.LayoutParams ul = lp(-2, -2);
        ul.setMargins(px(6), 0, px(36), 0);
        r.addView(unit, ul);
        meter = new Meter(a, s);
        r.addView(meter, lp(px(240), px(170)));
        return r;
    }

    /** LCD: name, text and big segment-like digits on a green panel in a dark frame. */
    private View lcdDisplay() {
        FrameLayout frame = new FrameLayout(a);
        frame.setBackground(box(T.panel, 18, 0, 0));
        frame.setPadding(px(14), px(14), px(14), px(14));
        int ink = T.accent2;
        LinearLayout panel = column();
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.rgb(186, 201, 142), Color.rgb(166, 182, 120)}) {{ setCornerRadius(8 * s); }});
        panel.setPadding(px(28), px(16), px(28), px(16));
        lcdFlags = tv("", 20, Fonts.get("sharetechmono", 400), ink);
        lcdFlags.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        panel.addView(lcdFlags, lp(-1, -2));
        LinearLayout bottom = row();
        bottom.setGravity(Gravity.BOTTOM);
        LinearLayout who = column();
        TextView n2 = tv("", T.nameSize, T.name(), ink);
        n2.setGravity(Gravity.START);
        who.addView(n2, lp(-1, -2));
        TextView r2 = tv("", 20, T.body(), ink);
        r2.setGravity(Gravity.START);
        who.addView(r2, gapTop(-1, -2, 4));
        bottom.addView(who, weight(0, -2, 1f));
        FrameLayout digits = new FrameLayout(a);
        lcdGhost = tv("188.8", T.freqSize, T.freq(), FxViews.alpha(ink, 0.12f));
        lcdGhost.setTextDirection(View.TEXT_DIRECTION_LTR);
        freq = tv("", T.freqSize, T.freq(), ink);
        freq.setTextDirection(View.TEXT_DIRECTION_LTR);
        freq.setGravity(Gravity.END);
        lcdGhost.setGravity(Gravity.END);
        digits.addView(lcdGhost, new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        digits.addView(freq, new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        freq.setOnClickListener(v -> a.askFrequency());
        bottom.addView(digits, lp(-2, -2));
        panel.addView(bottom, weight(-1, 0, 1f));
        frame.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        // in this theme the header shows nothing: the LCD carries the name and the text
        lcdName = n2;
        lcdRt = r2;
        return frame;
    }

    private TextView lcdName, lcdRt;

    // ------------------------------------------------------------ layout C
    private View layoutC() {
        LinearLayout root = row();
        root.setGravity(Gravity.NO_GRAVITY);
        root.setPadding(px(24), px(24), px(24), px(24));

        LinearLayout panel = column();
        panel.setPadding(px(26), px(26), px(26), px(26));
        if (is(Theme.TRANSISTOR)) {
            panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.rgb(217, 69, 58), Color.rgb(168, 44, 35)}) {{ setCornerRadius(34 * s); }});
        } else {
            panel.setBackground(box(T.panel, 22, Color.rgb(38, 38, 41), 1));
        }

        if (is(Theme.FLAP)) {
            TextView cap = tv("משדר עכשיו", 16, Fonts.get("oswald", 500), T.accent);
            cap.setGravity(Gravity.START);
            cap.setLetterSpacing(0.15f);
            panel.addView(cap, lp(-1, -2));
            LinearLayout mid = column();
            mid.setGravity(Gravity.CENTER_VERTICAL);
            flapName = new FlapText(a, s, T.name(), T.text, 44, 64);
            mid.addView(flapName, lp(-1, px(70)));
            flapFreq = new FlapText(a, s, T.freq(), T.accent, 64, 84);
            flapFreq.ltr = true;
            flapFreq.setOnClickListener(v -> a.askFrequency());
            mid.addView(flapFreq, gapTop(-1, px(90), 12));
            rt.setGravity(Gravity.START);
            mid.addView(rt, gapTop(-1, -2, 12));
            status.setGravity(Gravity.START);
            mid.addView(status, lp(-1, -2));
            panel.addView(mid, weight(-1, 0, 1f));
            panel.addView(infoRow(), gapTop(-1, px(40), 8));
        } else {
            panel.addView(infoRow(), lp(-1, px(40)));
            FrameLayout grille = new FrameLayout(a);
            grille.setBackground(new GrilleDrawable(Color.rgb(142, 36, 29), Color.rgb(94, 23, 18), s));
            LinearLayout label = column();
            label.setBackground(box(Color.rgb(247, 239, 217), 14, Color.rgb(216, 201, 164), 4));
            label.setPadding(px(18), px(14), px(18), px(14));
            name = tv("", T.nameSize, T.name(), T.text);
            name.setGravity(Gravity.START);
            label.addView(name, lp(-1, -2));
            LinearLayout fr = row();
            rt.setGravity(Gravity.START);
            rt.setTextColor(T.dim);
            fr.addView(rt, weight(0, -2, 1f));
            freq = tv("", T.freqSize, T.freq(), T.accent);
            freq.setTextDirection(View.TEXT_DIRECTION_LTR);
            freq.setOnClickListener(v -> editInPlace(freq));
            fr.addView(freq, lp(-2, -2));
            label.addView(fr, gapTop(-1, -2, 4));
            label.addView(status, lp(-1, -2));
            grille.addView(label, new FrameLayout.LayoutParams(px(310), -2, Gravity.CENTER));
            panel.addView(grille, gapTop(-1, 0, 14));
            ((LinearLayout.LayoutParams) grille.getLayoutParams()).weight = 1f;
        }
        LinearLayout act = column();
        for (TextView t : new TextView[]{altChip, joinChip, areaChip}) act.addView(t, gapTop(-1, px(52), 8));
        panel.addView(act, gapTop(-1, -2, 6));
        LinearLayout arrows = row();
        arrows.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams s1 = weight(0, px(80), 0.7f);
        s1.rightMargin = px(10);
        arrows.addView(seekButton(false), s1);
        LinearLayout.LayoutParams a1 = weight(0, px(80), 1f);
        a1.rightMargin = px(10);
        arrows.addView(arrow(false), a1);
        LinearLayout.LayoutParams a2 = weight(0, px(80), 1f);
        a2.rightMargin = px(10);
        arrows.addView(arrow(true), a2);
        arrows.addView(seekButton(true), weight(0, px(80), 0.7f));
        panel.addView(arrows, gapTop(-1, px(80), 14));
        root.addView(panel, lp(px(430), -1));

        LinearLayout right = column();
        LinearLayout tabRow = row();
        tabRow.addView(tabStrip(), weight(0, px(48), 1f));
        tabRow.addView(pageLabel, lp(-2, px(48)));
        right.addView(tabRow, lp(-1, px(48)));
        right.addView(presets, gapTop(-1, 0, 14));
        ((LinearLayout.LayoutParams) presets.getLayoutParams()).weight = 1f;
        right.addView(bottomBar(true), gapTop(-1, px(58), 14));
        LinearLayout.LayoutParams rl = weight(0, -1, 1f);
        rl.setMarginStart(px(20));
        root.addView(right, rl);
        return root;
    }

    // ------------------------------------------------------------ pieces
    /** Small status label: FM · stereo · AF · LOC (AF and LOC can be tapped). */
    private TextView info(String text) {
        TextView t = tv(text, 15, T.bold(), T.dim);
        t.setPadding(px(14), 0, px(14), 0);
        return t;
    }

    private void setInfo(TextView t, String text, boolean on, int onColor) {
        t.setText(text);
        boolean light = Color.luminance(T.background[0]) > 0.5f;
        int fill = is(Theme.FUTURE_ID) ? 0 : (light ? FxViews.alpha(T.text, 0.06f) : FxViews.alpha(Color.WHITE, 0.07f));
        t.setBackground(box(fill, 10, 0, 0));
        t.setTextColor(on ? onColor : FxViews.alpha(T.dim, 0.55f));
    }

    /** Wide action button under the name: other frequency, which station, new area. */
    private TextView action(String text) {
        TextView t = tv(text, 18, T.bold(), T.accent);
        t.setPadding(px(22), 0, px(22), 0);
        int stroke = is(Theme.TRANSISTOR) ? 0 : T.accent;
        int fill = is(Theme.TRANSISTOR) ? Color.rgb(247, 239, 217) : (is(Theme.FUTURE_ID) ? FxViews.alpha(T.accent, 0.16f) : 0);
        t.setBackground(box(fill, is(Theme.RETRO) ? 8 : 26, stroke, 1.5f));
        return t;
    }

    /** ◀ / ▶ : tap = 0.1 MHz, hold = seek to the next station. */
    private View arrow(boolean up) {
        FrameLayout f = new FrameLayout(a);
        if (is(Theme.RETRO) || is(Theme.TUBES)) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g.setGradientRadius(60 * s);
            g.setGradientCenter(0.35f, 0.3f);
            g.setColors(new int[]{mix(T.arrow, Color.WHITE, 0.25f), Theme.shade(T.arrow, 0.5f)});
            g.setStroke(px(4), Theme.shade(T.arrow, 0.35f));
            f.setBackground(g);
        } else if (T.layout == Theme.LAYOUT_C || is(Theme.LCD)) {
            f.setBackground(new KeyDrawable(T.arrow, is(Theme.FLAP) ? 0 : Theme.shade(T.arrow, 0.6f), 0, 0, 18 * s, false, false, s));
        } else {
            f.setBackground(box(T.arrow, 24, is(Theme.FUTURE_ID) ? FxViews.alpha(T.accent, 0.4f) : 0, 1.5f));
        }
        FxViews.IconView iv = new FxViews.IconView(a, up ? FxViews.IconView.STEP_FWD : FxViews.IconView.STEP_BACK, s * 1.5f);
        iv.setTint(T.arrowText);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(v -> { core.takeAudio(); ctl.stepTenth(up); });
        f.setContentDescription(up ? "תדר למעלה" : "תדר למטה");
        return f;
    }

    /** ⏩ / ⏪ : seek to the next station (stops at saved frequencies too). */
    private View seekButton(boolean up) {
        FrameLayout f = new FrameLayout(a);
        int c = is(Theme.TRANSISTOR) ? T.accent : (is(Theme.RETRO) ? T.text : T.accent);
        int fill = is(Theme.TRANSISTOR) ? Color.rgb(247, 239, 217) : FxViews.alpha(c, 0.12f);
        f.setBackground(box(fill, 28, c, 1.5f));
        FxViews.IconView iv = new FxViews.IconView(a, up ? FxViews.IconView.SEEK_FWD : FxViews.IconView.SEEK_BACK, s * 1.1f);
        iv.setTint(c);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(v -> ctl.seekNext(up));
        f.setContentDescription(up ? "חיפוש תחנה למעלה" : "חיפוש תחנה למטה");
        return f;
    }

    /** A step arrow with its seek button under it. */
    private View arrowColumn(boolean up, int w, int stepH, boolean round) {
        LinearLayout c = column();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(arrow(up), lp(px(w), px(round ? w : stepH)));
        c.addView(seekButton(up), gapTop(px(w), px(52), 12));
        return c;
    }

    private View bottomBar(boolean separate) {
        LinearLayout bar = row();
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scanIcon = new FxViews.IconView(a, FxViews.IconView.SEARCH, s);
        bandLabel = tv("FM / AM", 17, T.body(), T.barText);
        View[] items = {
                barItem(FxViews.IconView.LIST, "כל התחנות", a::showDirectory, separate),
                barItem(-2, "סריקה", () -> { a.confirmScan(); render(); }, separate),
                barItem(-3, "FM / AM", () -> core.setBand((core.band + 1) % 3), separate),
                barItem(FxViews.IconView.SLIDERS, "אקולייזר", this::openEq, separate),
                barItem(FxViews.IconView.MORE, "הגדרות", a::showSettings, separate)};
        for (int i = 0; i < items.length; i++) {
            LinearLayout.LayoutParams l = weight(0, -1, 1f);
            if (separate && i > 0) l.setMarginStart(px(10));
            bar.addView(items[i], l);
        }
        return bar;
    }

    private View barItem(int icon, String label, Runnable r, boolean separate) {
        LinearLayout v = row();
        v.setGravity(Gravity.CENTER);
        if (separate) {
            if (is(Theme.RETRO)) v.setBackground(box(T.bar, 8, Color.rgb(140, 106, 44), 2));
            else if (is(Theme.LCD) || is(Theme.TRANSISTOR)) v.setBackground(new KeyDrawable(T.bar, Theme.shade(T.bar, 0.55f), 0, 0, 14 * s, false, false, s));
            else v.setBackground(box(T.bar, 14, is(Theme.TUBES) ? Color.rgb(58, 46, 36) : 0, 1.5f));
        } else if (Color.alpha(T.bar) > 0) {
            v.setBackground(box(T.bar, 30, FxViews.alpha(T.dim, 0.25f), 1));
        }
        if (icon != -3) {
            FxViews.IconView iv = icon == -2 ? scanIcon : new FxViews.IconView(a, icon, s);
            iv.setTint(T.barText);
            LinearLayout.LayoutParams il = lp(px(26), px(26));
            il.setMarginEnd(px(10));
            v.addView(iv, il);
        }
        TextView t = tv(label, 17, T.body(), T.barText);
        if (icon == -2) scanLabel = t;
        if (icon == -3) bandLabel = t;
        v.addView(t, lp(-2, -2));
        v.setOnClickListener(x -> r.run());
        v.setContentDescription(label);
        return v;
    }

    private void openEq() {
        try {
            Intent i = new Intent();
            i.setClassName("com.tw.eq", "com.tw.eq.EQActivity");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "לא נמצא אקולייזר במכשיר", Toast.LENGTH_SHORT).show();
        }
    }

    /** Buttons shown: every saved one plus one empty "+" at the end (at least one page). */
    private int buttons() { return Math.max(perPage(), store.active().size() + 1); }

    private int pages() { return (buttons() + perPage() - 1) / perPage(); }

    private void turnPage(int dir) {
        int n = pages();
        int p = Math.max(0, Math.min(n - 1, page + dir));
        if (p == page) return;
        page = p;
        lastCards = "";
        render();
    }

    // =================================================================
    void render() {
        if (broadcast != null) { broadcast.render(); return; }
        if (classic != null) { classic.render(); return; }
        if (presets == null) return;
        Store.Station cur = ctl.currentStation();

        if (dial != null) {
            boolean am = core.isAm();
            dial.min = am ? (core.amMin > 0 ? core.amMin : 522) : (core.fmMin > 0 ? core.fmMin : 8750);
            dial.max = am ? (core.amMax > 0 ? core.amMax : 1620) : (core.fmMax > 0 ? core.fmMax : 10800);
            dial.grid = am ? 9 : 10;
            dial.current = core.freq;
            dial.marks.clear();
            for (Store.Station st : store.stations.values())
                for (Store.Freq f : st.freqs)
                    if (RadioCore.isFmRaw(f.raw) != am) dial.marks.add(f.raw);
            dial.invalidate();
        }

        // what to show
        String label = cur != null ? cur.label() : core.ps;
        String nm;
        int nmColor = T.text;
        boolean guess = false;
        if (!core.connected) { nm = "אין חיבור לרדיו"; nmColor = T.warn; }
        else if ((label == null || label.isEmpty()) && Seed.guess(core.freq) != null) { nm = Seed.guess(core.freq); nmColor = T.dim; guess = true; }
        else if (label == null || label.isEmpty()) nm = core.freq > 0 ? RadioCore.formatFreq(core.freq) : "---";
        else nm = label;
        String fq = core.freq > 0 ? RadioCore.formatFreq(core.freq) : "";
        String un = core.freq > 0 ? RadioCore.unit(core.freq) : "";
        String text = core.rt == null ? "" : core.rt.trim();
        if (guess) text = "מהרשימה המובנית";

        if (name != null) { name.setText(nm); name.setTextColor(is(Theme.TRANSISTOR) ? T.text : nmColor); }
        if (flapName != null) flapName.setText(nm);
        if (lcdName != null) lcdName.setText(nm);
        if (freq != null) freq.setText(fq);
        if (flapFreq != null) flapFreq.setText(fq);
        if (tubes != null) tubes.setText(fq);
        if (unit != null) unit.setText(un);
        rt.setText(text);
        rt.setVisibility(text.isEmpty() || is(Theme.LCD) ? (T.layout == Theme.LAYOUT_A ? View.INVISIBLE : View.GONE) : View.VISIBLE);
        if (lcdRt != null) lcdRt.setText(text);
        status.setText(ctl.status == null ? "" : ctl.status);
        status.setVisibility(ctl.status == null || ctl.status.isEmpty() ? View.GONE : View.VISIBLE);

        // status
        boolean st = (core.statusFlags & 0x10) != 0, loc = (core.statusFlags & 0x08) != 0;
        String band = core.band == 2 ? "AM" : "FM" + (core.band + 1);
        setInfo(bandChip, band, true, T.text);
        setInfo(stChip, "סטריאו", st, is(Theme.TRANSISTOR) ? Color.rgb(255, 246, 238) : T.accent2);
        setInfo(afChip, core.afOn() ? "AF" : "AF כבוי", core.afOn(), T.text);
        setInfo(locChip, "LOC", loc, T.text);
        if (is(Theme.TRANSISTOR)) for (TextView t : new TextView[]{bandChip, afChip, locChip}) if (t.getCurrentTextColor() == T.text) t.setTextColor(Color.rgb(255, 246, 238));
        if (lcdFlags != null)
            lcdFlags.setText(band + "   " + (st ? "ST" : "  ") + "   " + (core.afOn() ? "AF" : "  ") + "   " + (loc ? "LOC" : "   "));
        if (meter != null) {
            Store.Freq f = cur == null ? null : cur.find(core.freq);
            float q = f == null ? (core.pi != 0 ? 0.5f : 0.15f) : Store.bars(f) / 5f;
            if (st) q = Math.max(q, 0.8f);
            meter.setValue(q);
        }

        int[] fc = ctl.frequencyCounter();
        altChip.setText(fc != null ? "תדר נוסף לתחנה · " + Math.max(1, fc[0]) + " מתוך " + fc[1] : "");
        altChip.setVisibility(fc != null ? View.VISIBLE : View.GONE);
        joinChip.setVisibility(ctl.offerJoin() ? View.VISIBLE : View.GONE);
        areaChip.setVisibility(ctl.newAreaOffer != null && !ctl.scanning ? View.VISIBLE : View.GONE);

        bandLabel.setText(core.band == 2 ? "AM" : "FM / AM");
        scanIcon.kind = ctl.scanning ? FxViews.IconView.STOP : FxViews.IconView.SEARCH;
        scanIcon.invalidate();
        scanLabel.setText(ctl.scanning ? "עצור" : "סריקה");

        renderTabs();
        renderCards(cur);
    }

    private void renderTabs() {
        tabs.removeAllViews();
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean on = i == store.activeList;
            TextView t = tv(store.lists.get(i).name, 18, on ? T.bold() : T.body(), on ? T.tabOnText : T.tabOffText);
            t.setPadding(px(22), 0, px(22), 0);
            int stroke = (is(Theme.RETRO) || is(Theme.TUBES)) ? (on ? T.accent : Theme.shade(T.accent, 0.6f))
                    : is(Theme.FUTURE_ID) ? (on ? T.accent : FxViews.alpha(T.dim, 0.35f)) : 0;
            t.setBackground(box(on ? T.tabOn : T.tabOff, is(Theme.RETRO) ? 6 : 22, stroke, 1.5f));
            t.setOnClickListener(v -> {
                store.activeList = idx;
                store.save();
                page = 0;
                lastCards = "";
                render();
            });
            t.setOnLongClickListener(v -> { a.listMenu(idx); return true; });
            LinearLayout.LayoutParams l = lp(-2, px(44));
            l.setMarginEnd(px(8));
            tabs.addView(t, l);
        }
        TextView add = tv("+", 24, T.body(), T.tabOffText);
        add.setContentDescription("רשימה חדשה");
        add.setOnClickListener(v -> a.addList());
        tabs.addView(add, lp(px(48), px(44)));
    }

    private void renderCards(Store.Station cur) {
        Store.PresetList list = store.active();
        int n = pages(), per = perPage();
        if (page >= n) page = n - 1;
        StringBuilder key = new StringBuilder().append(store.activeList).append('/').append(page).append('/')
                .append(cur == null ? "-" : cur.id).append('/');
        int first = page * per;
        for (int i = first; i < first + per; i++) {
            String id = list.get(i);
            Store.Station st = id == null ? null : store.stations.get(id);
            key.append(st == null ? "-" : st.id + ":" + st.label() + ":" + st.bestFreq()).append(';');
        }
        String k = key.toString();
        if (!k.equals(lastCards)) {
            lastCards = k;
            presets.removeAllViews();
            int rows = T.layout == Theme.LAYOUT_C ? 2 : 1, cols = per / rows;
            for (int r = 0; r < rows; r++) {
                LinearLayout line = row();
                line.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                for (int c = 0; c < cols; c++) {
                    int i = first + r * cols + c;
                    View card = i < buttons() ? card(i, list, cur) : new View(a);
                    LinearLayout.LayoutParams l = weight(0, -1, 1f);
                    if (c > 0) l.setMarginStart(px(T.layout == Theme.LAYOUT_C ? 14 : 12));
                    line.addView(card, l);
                }
                LinearLayout.LayoutParams ll = weight(-1, 0, 1f);
                if (r > 0) ll.topMargin = px(14);
                presets.addView(line, ll);
            }
        }
        pageLabel.setText(n > 1 ? "‹  " + (page + 1) + " / " + n + "  ›" : "");
        pageLabel.setVisibility(n > 1 ? View.VISIBLE : View.GONE);
        dots.removeAllViews();
        if (T.layout != Theme.LAYOUT_A) return;
        dots.setVisibility(n > 1 ? View.VISIBLE : View.INVISIBLE);
        if (n > 6) {
            TextView label = tv("עמוד " + (page + 1) + " מתוך " + n, 15, T.body(), T.dim);
            label.setOnClickListener(v -> turnPage(page + 1 < n ? 1 : -page));
            dots.addView(label, lp(-2, -1));
            return;
        }
        for (int p = 0; p < n; p++) {
            final int target = p;
            FrameLayout hit = new FrameLayout(a);
            View d = new View(a);
            d.setBackground(box(p == page ? T.accent : FxViews.alpha(T.dim, 0.4f), 3, 0, 0));
            hit.addView(d, new FrameLayout.LayoutParams(px(p == page ? 22 : 7), px(7), Gravity.CENTER));
            hit.setOnClickListener(v -> { page = target; lastCards = ""; render(); });
            dots.addView(hit, lp(px(36), -1));
        }
    }

    private View card(final int slot, Store.PresetList list, Store.Station cur) {
        String id = list.get(slot);
        final Store.Station st = id == null ? null : store.stations.get(id);
        boolean on = st != null && cur != null && st.id.equals(cur.id);
        boolean big = T.layout == Theme.LAYOUT_C;

        LinearLayout v = column();
        v.setGravity(big || is(Theme.FUTURE_ID) ? Gravity.BOTTOM | Gravity.START : Gravity.CENTER);
        v.setPadding(px(big ? 20 : 12), px(10), px(big ? 20 : 12), px(big ? 18 : 10));
        int textColor = on ? T.cardOnText : T.cardText;

        if (st == null) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(T.radius * s);
            g.setColor(0);
            g.setStroke(Math.max(1, px(1.5f)), FxViews.alpha(T.layout == Theme.LAYOUT_C && is(Theme.TRANSISTOR) ? T.cardDim : T.dim, 0.35f), px(8), px(6));
            v.setBackground(g);
            v.setGravity(Gravity.CENTER);
            v.addView(tv("+", 34, T.body(), FxViews.alpha(is(Theme.RETRO) ? T.text : T.dim, 0.6f)), lp(-1, -2));
        } else {
            if (is(Theme.FUTURE_ID)) {
                int c1 = st.colorValue();
                v.setBackground(new FxViews.PosterDrawable(c1, FxViews.partner(c1, 55), on, false, s));
            } else if (is(Theme.MODERN)) {
                v.setBackground(box(on ? T.cardHi : T.card, T.radius, on ? T.accent : 0, 2));
            } else {
                int face = on ? T.cardHi : T.card;
                int shadow = on ? 0 : T.cardShadow;
                int stroke = on ? (is(Theme.TUBES) || is(Theme.FLAP) ? T.accent : 0) : (is(Theme.TUBES) ? Color.rgb(58, 46, 36) : 0);
                boolean pressed = on && T.cardShadow != 0;
                v.setBackground(new KeyDrawable(face, shadow, stroke, 2 * s, T.radius * s, is(Theme.FLAP), pressed, s));
                if (is(Theme.TUBES)) v.setForeground(new LampDrawable(on ? T.accent : Color.rgb(58, 46, 36), on, s));
            }
            TextView n1 = tv(st.label(), big ? 26 : (is(Theme.FUTURE_ID) ? 34 : 22),
                    is(Theme.FUTURE_ID) ? T.name() : T.bold(), textColor);
            if (big || is(Theme.FUTURE_ID)) n1.setGravity(Gravity.START);
            v.addView(n1, lp(-1, -2));
            TextView fq = tv(RadioCore.formatFreq(st.bestFreq()), big ? 17 : 16,
                    is(Theme.FLAP) ? Fonts.get("oswald", 500) : T.body(),
                    on ? FxViews.alpha(T.cardOnText, 0.85f) : (is(Theme.FLAP) ? T.accent : T.cardDim));
            fq.setTextDirection(View.TEXT_DIRECTION_LTR);
            if (big || is(Theme.FUTURE_ID)) fq.setGravity(Gravity.START);
            v.addView(fq, gapTop(-1, -2, 4));
        }
        v.setOnClickListener(x -> {
            if (st != null) ctl.playSlot(slot);
            else if (core.freq > 0) save(slot);
            else a.slotMenu(slot, null);
        });
        v.setOnLongClickListener(x -> {
            Store.Station now = ctl.currentStation();
            boolean same = st != null && now != null && st.id.equals(now.id);
            if (core.freq > 0 && !same && st != null) a.confirmReplace(slot, st);
            else if (core.freq > 0 && !same) save(slot);
            else a.slotMenu(slot, st);
            return true;
        });
        v.setContentDescription(st == null ? "כפתור ריק " + (slot + 1) + ", לחיצה שומרת את התחנה" : st.label());
        return v;
    }

    private void save(int slot) {
        Store.Station st = ctl.saveCurrentTo(slot);
        lastCards = "";
        render();
        if (st != null) Toast.makeText(a, "נשמר בכפתור " + (slot + 1) + ": " + st.label(), Toast.LENGTH_SHORT).show();
    }

    void setActive(boolean on) {
        if (broadcast != null) broadcast.setActive(on);
        if (classic != null) classic.setActive(on);
    }

    void leave() { }

    // ---------------- inline frequency editing ----------------
    private EditText editing;

    /** Tapping the frequency turns it into a field right there, in the same look. */
    private void editInPlace(TextView target) {
        if (editing != null || core.freq <= 0) return;
        if (!(target.getParent() instanceof LinearLayout)) { a.askFrequency(); return; }
        final LinearLayout parent = (LinearLayout) target.getParent();
        final int at = parent.indexOfChild(target);
        final EditText e = new EditText(a);
        e.setTypeface(target.getTypeface());
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, target.getTextSize());
        e.setTextColor(T.text);
        e.setHintTextColor(FxViews.alpha(T.dim, 0.6f));
        e.setGravity(Gravity.CENTER);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.setBackground(box(FxViews.alpha(T.accent, 0.10f), 14, T.accent, 1.5f));
        e.setPadding(px(12), 0, px(12), 0);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        e.setText(RadioCore.formatFreq(core.freq));
        e.selectAll();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        if (target.getLayoutParams() instanceof LinearLayout.LayoutParams)
            lp.topMargin = ((LinearLayout.LayoutParams) target.getLayoutParams()).topMargin;
        e.setMinWidth(px(220));
        target.setVisibility(View.GONE);
        parent.addView(e, at, lp);
        editing = e;
        final Runnable close = () -> {
            if (editing != e) return;
            editing = null;
            InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(e.getWindowToken(), 0);
            parent.removeView(e);
            target.setVisibility(View.VISIBLE);
        };
        e.setOnEditorActionListener((v, id, ev) -> {
            String s = e.getText().toString().trim();
            close.run();
            try {
                double val = Double.parseDouble(s);
                int raw = val < 200 ? (int) Math.round(val * 100) : (int) Math.round(val);
                if (RadioCore.isFmRaw(raw)) raw = Store.snap(raw);
                ctl.tuneTo(raw, null);
            } catch (Exception ignored) {
                Toast.makeText(a, "תדר לא תקין", Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        e.setOnFocusChangeListener((v, has) -> { if (!has) close.run(); });
        e.requestFocus();
        e.post(() -> {
            InputMethodManager im = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT);
        });
    }


    // =================================================================
    /** Horizontal row that turns pages on a sideways swipe but lets taps reach the cards. */
    static final class PagerRow extends LinearLayout {
        interface Turn { void turn(int dir); }

        private final Turn turn;
        private final int slop;
        private float downX, downY;

        PagerRow(Context c, Turn turn) {
            super(c);
            this.turn = turn;
            this.slop = ViewConfiguration.get(c).getScaledTouchSlop() * 3;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                return false;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = e.getX() - downX, dy = e.getY() - downY;
                return Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f;
            }
            return false;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = e.getX() - downX;
                // right-to-left screen: swiping to the right brings the next page
                if (Math.abs(dx) > slop) turn.turn(dx > 0 ? 1 : -1);
            }
            return true;
        }
    }

    // =================================================================
    /** Frequency bar: drag the marker to tune; dots mark known stations. */
    static final class DialBar extends View {
        interface Tune { void tune(int raw); }

        int min = 8750, max = 10800, grid = 10, current = 0;
        final List<Integer> marks = new ArrayList<>();
        Tune listener;
        /** Look: needle colour, label size and face, colour of the known-station marks. */
        int needle = 0xFFFF3B4E, markColor = 0;
        float labelSize = 12;
        Typeface labelFace;
        /** Centered: the needle stays in the middle and the scale moves under it. */
        boolean centered = false;
        int span = 800; // visible range when centered (raw units: 800 = 8 MHz FM)
        private int startCenter, pending = -1;
        private long pendingAt;
        private int preview = -1;
        private final float s;
        private final int accent, text, dim;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        private float downX;
        private boolean dragged;

        DialBar(Context c, float s, int accent, int text, int dim) {
            super(c);
            this.s = s;
            this.accent = accent;
            this.text = text;
            this.dim = dim;
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
        }

        private float pad() { return 18 * s; }

        private float x(int raw) {
            float w = getWidth() - 2 * pad();
            float f = (raw - min) / (float) Math.max(1, max - min);
            return pad() + Math.max(0f, Math.min(1f, f)) * w;
        }

        private int raw(float x) {
            float w = getWidth() - 2 * pad();
            float f = Math.max(0f, Math.min(1f, (x - pad()) / Math.max(1f, w)));
            int r = min + Math.round(f * (max - min) / grid) * grid;
            return Math.max(min, Math.min(max, r));
        }

        private int centerValue() {
            if (preview > 0) return preview;
            if (pending > 0) {
                if (pending == current || android.os.SystemClock.elapsedRealtime() - pendingAt > 3000) pending = -1;
                else return pending;
            }
            return current > 0 ? current : (min + max) / 2;
        }

        private float cx(int raw, int center) {
            return getWidth() / 2f + (raw - center) * getWidth() / (float) span;
        }

        private int snapRaw(float v) {
            int r = Math.round(v / grid) * grid;
            return Math.max(min, Math.min(max, r));
        }

        private void drawCentered(Canvas c) {
            float h = getHeight(), w = getWidth();
            int center = centerValue();
            int sp = grid == 10 ? span : 72 * grid;
            span = sp;
            float base = h * 0.58f;
            int lo = center - sp / 2 - grid, hi = center + sp / 2 + grid;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, 1.5f * s));
            int step = grid; // every 0.1 MHz
            for (int r = ((Math.max(min, lo) + step - 1) / step) * step; r <= Math.min(max, hi); r += step) {
                boolean big = r % (grid * 10) == 0, mid = r % (grid * 5) == 0;
                float len = (big ? 26 : mid ? 16 : 8) * s;
                p.setColor(FxViews.alpha(dim, big ? 0.9f : mid ? 0.6f : 0.35f));
                float x = cx(r, center);
                c.drawLine(x, base - len, x, base, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(labelFace != null ? labelFace : (Fonts.digitsLight != null ? Fonts.digitsLight : Typeface.DEFAULT));
            p.setTextSize(labelSize * s);
            p.setColor(FxViews.alpha(text, 0.85f));
            p.setTextAlign(Paint.Align.CENTER);
            int ls = grid * 10;
            for (int r = ((Math.max(min, lo) + ls - 1) / ls) * ls; r <= Math.min(max, hi); r += ls)
                c.drawText(grid == 10 ? String.valueOf(r / 100) : String.valueOf(r), cx(r, center), h - 6 * s, p);
            p.setColor(markColor != 0 ? markColor : accent);
            for (int r : marks) if (r >= lo && r <= hi) c.drawCircle(cx(r, center), base - 34 * s, 4 * s, p);
            // the needle, fixed in the middle
            p.setColor(needle);
            c.drawRect(w / 2 - 2 * s, 2 * s, w / 2 + 2 * s, base + 6 * s, p);
            if (preview > 0) {
                p.setTypeface(Fonts.digits != null ? Fonts.digits : Typeface.DEFAULT_BOLD);
                p.setTextSize(15 * s);
                p.setColor(needle);
                c.drawText(grid == 10 ? RadioCore.formatFreq(preview) : String.valueOf(preview), w / 2, base + 26 * s, p);
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (centered) { drawCentered(c); return; }
            float h = getHeight();
            float base = h * 0.62f;
            // ticks: every 0.5 MHz (FM) / 45 kHz (AM), taller every 1 MHz
            p.setStyle(Paint.Style.STROKE);
            int step = grid * 10;
            for (int r = ((min + step - 1) / step) * step; r <= max; r += step) {
                boolean big = (r / step) % 2 == 0;
                p.setColor(FxViews.alpha(dim, big ? 0.7f : 0.35f));
                p.setStrokeWidth(Math.max(1, s));
                c.drawLine(x(r), base - (big ? 14 : 8) * s, x(r), base, p);
            }
            p.setColor(FxViews.alpha(dim, 0.5f));
            c.drawLine(pad(), base, getWidth() - pad(), base, p);
            // labels
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(labelFace != null ? labelFace : (Fonts.digitsLight != null ? Fonts.digitsLight : Typeface.DEFAULT));
            p.setTextSize(labelSize * s);
            p.setColor(FxViews.alpha(text, labelFace != null ? 1f : 0.6f));
            p.setTextAlign(Paint.Align.CENTER);
            int labelStep = grid == 10 ? 400 : 180;
            for (int r = ((min + labelStep - 1) / labelStep) * labelStep; r <= max; r += labelStep) {
                c.drawText(grid == 10 ? String.valueOf(r / 100) : String.valueOf(r), x(r), h - 2 * s, p);
            }
            // known stations
            p.setColor(markColor != 0 ? markColor : accent);
            for (int r : marks) c.drawCircle(x(r), base - 22 * s, 3.5f * s, p);
            // marker
            int m = preview > 0 ? preview : current;
            if (m >= min && m <= max) {
                float mx = x(m);
                p.setColor(needle);
                float top = labelFace != null ? 4 * s : base - 34 * s;
                c.drawRect(mx - 2f * s, top, mx + 2f * s, labelFace != null ? getHeight() - 4 * s : base + 4 * s, p);
                if (preview > 0) {
                    p.setTypeface(Fonts.digits != null ? Fonts.digits : Typeface.DEFAULT_BOLD);
                    p.setTextSize(15 * s);
                    p.setColor(text);
                    String t = grid == 10 ? RadioCore.formatFreq(m) : String.valueOf(m);
                    float tw = p.measureText(t) / 2 + 4 * s;
                    c.drawText(t, Math.max(tw, Math.min(getWidth() - tw, mx)), base - 38 * s, p);
                }
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = e.getX();
                    dragged = false;
                    startCenter = centerValue();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragged && Math.abs(e.getX() - downX) < 20) return true;
                    dragged = true;
                    // centered: the scale follows the finger (drag left = higher); else the marker does
                    preview = centered ? snapRaw(startCenter - (e.getX() - downX) * span / Math.max(1f, getWidth())) : raw(e.getX());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP: {
                    int r;
                    if (centered) {
                        // a drag tunes to what is under the needle; a tap brings the tapped point to the middle
                        r = dragged ? preview : snapRaw(startCenter + (e.getX() - getWidth() / 2f) * span / Math.max(1f, getWidth()));
                        pending = r;
                        pendingAt = android.os.SystemClock.elapsedRealtime();
                        preview = -1;
                        invalidate();
                        if (listener != null && r > 0 && r != current) listener.tune(r);
                    } else {
                        r = raw(e.getX());
                        preview = -1;
                        invalidate();
                        if (dragged && listener != null && r != current) listener.tune(r);
                    }
                    dragged = false;
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    preview = -1;
                    invalidate();
                    return true;
            }
            return false;
        }
    }

    // =================================================================
    /** A key: a face over a darker edge below it (or pressed in), optional split line and outline. */
    static final class KeyDrawable extends Drawable {
        private final int face, shadow, stroke;
        private final float strokeW, radius, depth;
        private final boolean split, pressed;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        KeyDrawable(int face, int shadow, int stroke, float strokeW, float radius, boolean split, boolean pressed, float s) {
            this.face = face; this.shadow = shadow; this.stroke = stroke; this.strokeW = strokeW;
            this.radius = radius; this.split = split; this.pressed = pressed;
            this.depth = shadow != 0 || pressed ? 5 * s : 0;
        }

        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            p.setStyle(Paint.Style.FILL);
            if (shadow != 0 && !pressed) {
                p.setColor(shadow);
                r.set(0, depth, w, h);
                c.drawRoundRect(r, radius, radius, p);
            }
            float top = pressed ? depth : 0, bottom = pressed ? h : h - depth;
            r.set(0, top, w, bottom);
            p.setColor(face);
            c.drawRoundRect(r, radius, radius, p);
            if (pressed) {
                p.setColor(0x33000000);
                r.set(0, top, w, top + 6 * depth / 5);
                c.drawRoundRect(r, radius, radius, p);
            }
            if (split) {
                p.setColor(0xFF0C0C0D);
                float mid = (top + bottom) / 2;
                c.drawRect(0, mid - 1.5f, w, mid + 1.5f, p);
                p.setColor(0x14FFFFFF);
                r.set(0, top, w, mid);
                c.drawRoundRect(r, radius, radius, p);
            }
            if (stroke != 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(strokeW);
                p.setColor(stroke);
                r.set(strokeW / 2, top + strokeW / 2, w - strokeW / 2, bottom - strokeW / 2);
                c.drawRoundRect(r, radius, radius, p);
            }
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** A small indicator lamp in the corner of a tubes-theme button. */
    static final class LampDrawable extends Drawable {
        private final int color;
        private final boolean lit;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        LampDrawable(int color, boolean lit, float s) { this.color = color; this.lit = lit; this.s = s; }

        @Override public void draw(Canvas c) {
            float x = getBounds().width() - 16 * s, y = 16 * s;
            if (lit) {
                p.setShader(new RadialGradient(x, y, 16 * s, FxViews.alpha(color, 0.6f), 0, Shader.TileMode.CLAMP));
                c.drawCircle(x, y, 16 * s, p);
                p.setShader(null);
            }
            p.setColor(color);
            c.drawCircle(x, y, 5 * s, p);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Wood: a warm base with fine darker grain lines. */
    static final class WoodDrawable extends Drawable {
        private final int base;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        WoodDrawable(int base, float s) { this.base = base; this.s = s; }

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            c.drawColor(base);
            java.util.Random rnd = new java.util.Random(7);
            p.setStyle(Paint.Style.STROKE);
            for (float x = 0; x < w; x += 9 * s) {
                p.setColor(Color.argb(18 + rnd.nextInt(16), 0, 0, 0));
                p.setStrokeWidth((1 + rnd.nextInt(2)) * s);
                float lean = (rnd.nextFloat() - 0.5f) * 14 * s;
                c.drawLine(x, 0, x + lean, h, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, h, 0x14FFFFFF, 0x22000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** A dark base with a soft warm glow in the middle (tubes). */
    static final class GlowFill extends Drawable {
        private final int base, glow;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        GlowFill(int base, int glow, float s) { this.base = base; this.glow = glow; }

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            c.drawColor(base);
            p.setShader(new RadialGradient(w / 2f, h * 0.4f, Math.max(w, h) * 0.45f, FxViews.alpha(glow, 0.14f), 0, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** Speaker grille: rows of holes in a rounded panel (transistor). */
    static final class GrilleDrawable extends Drawable {
        private final int base, hole;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        GrilleDrawable(int base, int hole, float s) { this.base = base; this.hole = hole; this.s = s; }

        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            r.set(0, 0, w, h);
            p.setColor(base);
            c.drawRoundRect(r, 20 * s, 20 * s, p);
            p.setColor(hole);
            float step = 16 * s;
            for (float y = step; y < h - step / 2; y += step)
                for (float x = step; x < w - step / 2; x += step) c.drawCircle(x, y, 3 * s, p);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** The frequency as glowing digits in glass tubes. */
    static final class TubeDigits extends View {
        private String text = "";
        private final float s;
        private final int glow;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        TubeDigits(Context c, float s, int glow, Typeface face) {
            super(c);
            this.s = s;
            this.glow = glow;
            p.setTypeface(face);
            p.setTextAlign(Paint.Align.CENTER);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // for the glow
        }

        void setText(String t) { if (!t.equals(text)) { text = t; invalidate(); } }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), tw = 92 * s, gap = 10 * s, dot = 26 * s;
            float total = 0;
            for (char ch : text.toCharArray()) total += (ch == '.' ? dot : tw) + gap;
            float x = Math.max(0, getWidth() - total) / 2;
            for (char ch : text.toCharArray()) {
                if (ch == '.') {
                    p.setStyle(Paint.Style.FILL);
                    p.setShadowLayer(14 * s, 0, 0, glow);
                    p.setColor(glow);
                    c.drawCircle(x + dot / 2, h - 22 * s, 6 * s, p);
                    p.clearShadowLayer();
                    x += dot + gap;
                    continue;
                }
                r.set(x, 4 * s, x + tw, h - 4 * s);
                p.setShadowLayer(0, 0, 0, 0);
                p.setStyle(Paint.Style.FILL);
                p.setShader(new LinearGradient(0, r.top, 0, r.bottom, 0x1AFFFFFF, 0x05FFFFFF, Shader.TileMode.CLAMP));
                c.drawRoundRect(r, tw / 2, 14 * s, p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f * s);
                p.setColor(0x40FFC896);
                c.drawRoundRect(r, tw / 2, 14 * s, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(glow);
                p.setTextSize(104 * s);
                p.setShadowLayer(16 * s, 0, 0, glow);
                Paint.FontMetrics fm = p.getFontMetrics();
                c.drawText(String.valueOf(ch), x + tw / 2, (r.top + r.bottom) / 2 - (fm.ascent + fm.descent) / 2, p);
                p.clearShadowLayer();
                x += tw + gap;
            }
        }
    }

    /** A reception meter: cream face, scale 0–10, red needle. */
    static final class Meter extends View {
        private float value = 0.2f, shown = 0.2f;
        private final float s;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Meter(Context c, float s) { super(c); this.s = s; }

        void setValue(float v) {
            value = Math.max(0f, Math.min(1f, v));
            if (Math.abs(value - shown) > 0.01f) invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            shown += (value - shown) * 0.25f;
            if (Math.abs(value - shown) > 0.01f) postInvalidateDelayed(30);
            r.set(0, 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF2A2018);
            c.drawRoundRect(r, 18 * s, 18 * s, p);
            r.set(6 * s, 6 * s, w - 6 * s, h - 6 * s);
            p.setColor(0xFFF2E6CC);
            c.drawRoundRect(r, 14 * s, 14 * s, p);
            float cx = w / 2, cy = h - 34 * s, rad = Math.min(w / 2 - 24 * s, h - 54 * s);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * s);
            p.setColor(0xFF3A2A1A);
            r.set(cx - rad, cy - rad, cx + rad, cy + rad);
            c.drawArc(r, 200, 140, false, p);
            p.setColor(0xFFB0281A);
            p.setStrokeWidth(4 * s);
            c.drawArc(r, 312, 28, false, p);
            p.setStrokeWidth(2 * s);
            p.setColor(0xFF3A2A1A);
            for (int i = 0; i <= 10; i++) {
                double ang = Math.toRadians(200 + 14 * i);
                float in = rad - (i % 5 == 0 ? 14 : 8) * s;
                c.drawLine(cx + (float) Math.cos(ang) * in, cy + (float) Math.sin(ang) * in,
                        cx + (float) Math.cos(ang) * rad, cy + (float) Math.sin(ang) * rad, p);
            }
            double na = Math.toRadians(200 + 140 * shown);
            p.setColor(0xFFB0281A);
            p.setStrokeWidth(4 * s);
            c.drawLine(cx, cy, cx + (float) Math.cos(na) * (rad + 4 * s), cy + (float) Math.sin(na) * (rad + 4 * s), p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF2A2018);
            c.drawCircle(cx, cy, 11 * s, p);
            p.setColor(0xFF6A5440);
            p.setTextSize(14 * s);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText("איכות קליטה", cx, h - 12 * s, p);
        }
    }

    /** Text on split-flap tiles, one tile per letter (right to left for Hebrew). */
    static final class FlapText extends View {
        private String text = "";
        boolean ltr = false;
        private final float s, tileW, tileH;
        private final int color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        FlapText(Context c, float s, Typeface face, int color, float tileW, float tileH) {
            super(c);
            this.s = s;
            this.color = color;
            this.tileW = tileW;
            this.tileH = tileH;
            p.setTypeface(face);
            p.setTextAlign(Paint.Align.CENTER);
        }

        void setText(String t) { if (!t.equals(text)) { text = t; invalidate(); } }

        @Override protected void onDraw(Canvas c) {
            int n = text.length();
            if (n == 0) return;
            float gap = 5 * s;
            float tw = Math.min(tileW * s, (getWidth() - gap * (n - 1)) / n);
            float th = Math.min(tileH * s, getHeight());
            if (tw / (tileW * s) < 1) th = th * Math.max(0.6f, tw / (tileW * s));
            boolean rtl = !ltr && text.matches(".*[\\u0590-\\u05FF].*");
            float total = n * tw + (n - 1) * gap;
            float x0 = rtl ? getWidth() - tw : (ltr ? getWidth() - total : 0);
            p.setTextSize(th * 0.62f);
            Paint.FontMetrics fm = p.getFontMetrics();
            for (int i = 0; i < n; i++) {
                float x = rtl ? x0 - i * (tw + gap) : x0 + i * (tw + gap);
                r.set(x, 0, x + tw, th);
                p.setColor(0xFF232326);
                c.drawRoundRect(r, 6 * s, 6 * s, p);
                p.setColor(0xFF19191C);
                c.drawRect(x, th / 2, x + tw, th - 6 * s, p);
                c.drawRoundRect(new RectF(x, th / 2, x + tw, th), 6 * s, 6 * s, p);
                char ch = text.charAt(i);
                if (ch != ' ') {
                    p.setColor(color);
                    c.drawText(String.valueOf(ch), x + tw / 2, th / 2 - (fm.ascent + fm.descent) / 2, p);
                }
                p.setColor(0xFF0C0C0D);
                c.drawRect(x, th / 2 - 1.5f * s, x + tw, th / 2 + 1.5f * s, p);
            }
        }
    }
}
