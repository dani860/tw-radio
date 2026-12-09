package com.dani.twradio;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The futuristic ("TV") main screen, built after the design sketch.
 * It only shows state and forwards taps; all radio logic is in Controller.
 * Sizes are written in the sketch's pixels (1280 × 720) and scaled to the screen.
 */
final class FutureSkin {

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;
    private final int accent;
    private float s = 1f;

    private FxViews.GlowBackground bg;
    private LinearLayout lists, cards, liveChip;
    private TextView freqChip, stereoChip, receptionChip, statusChip, subtitle, favLabel;
    private FxViews.GradientText title;
    private FxViews.CoverView cover;
    private FxViews.DialView dial;
    private FxViews.IconView scanIcon;
    private View statusDot, pulseDot;
    private ObjectAnimator pulse;
    private boolean active = false;

    FutureSkin(MainActivity a, Controller ctl) {
        this.a = a;
        this.ctl = ctl;
        this.core = ctl.core;
        this.store = ctl.store;
        this.accent = Theme.FUTURE.accent;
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
        return t;
    }

    private GradientDrawable glass(float radius, boolean oval) {
        GradientDrawable g = new GradientDrawable();
        if (oval) g.setShape(GradientDrawable.OVAL); else g.setCornerRadius(radius * s);
        g.setColor(0x0FFFFFFF);
        g.setStroke(Math.max(1, px(1)), 0x24FFFFFF);
        return g;
    }

    private TextView chip(String text, Typeface face, float size) {
        TextView t = tv(text, size, face, FxViews.PAPER);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(14), 0, px(14), 0);
        GradientDrawable g = glass(16, false);
        g.setColor(0x14FFFFFF);
        t.setBackground(g);
        return t;
    }

    private FrameLayout roundButton(int icon, float size, Runnable r, String label) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(glass(0, true));
        FxViews.IconView iv = new FxViews.IconView(a, icon, s);
        f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(v -> r.run());
        f.setContentDescription(label);
        f.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        if (icon == FxViews.IconView.SEARCH) scanIcon = iv;
        return f;
    }

    private View gap(float w) {
        View v = new View(a);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(w), 1));
        return v;
    }

    // =================================================================
    View build() {
        Fonts.load(a);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        s = Math.min(dm.widthPixels / 1280f, dm.heightPixels / 720f);

        FrameLayout root = new FrameLayout(a);
        bg = new FxViews.GlowBackground(a, accent);
        bg.strength = Theme.isNight(store) ? 0.55f : 1f;
        root.addView(bg, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(px(44), px(28), px(44), px(24));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // ---------- top bar ----------
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        lists = new LinearLayout(a);
        lists.setPadding(px(4), px(4), px(4), px(4));
        lists.setBackground(glass(28, false));
        hs.addView(lists);
        LinearLayout hsWrap = new LinearLayout(a);
        hsWrap.addView(hs);
        top.addView(hsWrap, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout status = new LinearLayout(a);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(px(16), 0, px(16), 0);
        status.setBackground(glass(20, false));
        statusDot = new View(a);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(accent);
        statusDot.setBackground(dot);
        status.addView(statusDot, new LinearLayout.LayoutParams(px(8), px(8)));
        statusChip = tv("", 15, Fonts.text, 0xD9F4F7FB);
        statusChip.setPadding(px(8), 0, 0, 0);
        status.addView(statusChip);
        top.addView(status, new LinearLayout.LayoutParams(-2, px(40)));
        top.addView(gap(10));
        top.addView(roundButton(FxViews.IconView.SEARCH, 48, () -> {
            if (ctl.scanning) ctl.cancelAll(); else ctl.startScan();
            render();
        }, "סריקה חכמה"));
        top.addView(gap(10));
        top.addView(roundButton(FxViews.IconView.LIST, 48, a::showDirectory, "כל התחנות"));
        top.addView(gap(10));
        top.addView(roundButton(FxViews.IconView.SLIDERS, 48, a::showSettings, "הגדרות"));
        top.addView(gap(10));
        top.addView(roundButton(FxViews.IconView.MORE, 48, a::moreMenu, "עוד"));
        col.addView(top, new LinearLayout.LayoutParams(-1, px(48)));

        // ---------- hero ----------
        LinearLayout hero = new LinearLayout(a);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, 0, 1f);
        hlp.setMargins(0, px(14), 0, px(10));
        col.addView(hero, hlp);

        LinearLayout heroCol = new LinearLayout(a);
        heroCol.setOrientation(LinearLayout.VERTICAL);
        hero.addView(heroCol, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        liveChip = new LinearLayout(a);
        liveChip.setGravity(Gravity.CENTER_VERTICAL);
        liveChip.setPadding(px(14), 0, px(14), 0);
        GradientDrawable red = new GradientDrawable();
        red.setColor(Color.rgb(255, 45, 85));
        red.setCornerRadius(px(16));
        liveChip.setBackground(red);
        pulseDot = new View(a);
        GradientDrawable wd = new GradientDrawable();
        wd.setShape(GradientDrawable.OVAL);
        wd.setColor(Color.WHITE);
        pulseDot.setBackground(wd);
        liveChip.addView(pulseDot, new LinearLayout.LayoutParams(px(7), px(7)));
        TextView live = tv("בשידור חי", 14, Fonts.textBold, Color.WHITE);
        live.setPadding(px(8), 0, 0, 0);
        liveChip.addView(live);
        chips.addView(liveChip, new LinearLayout.LayoutParams(-2, px(32)));
        chips.addView(gap(8));
        freqChip = chip("FM", Fonts.digits, 13);
        freqChip.setLetterSpacing(0.08f);
        freqChip.setOnClickListener(v -> a.askFrequency());
        chips.addView(freqChip, new LinearLayout.LayoutParams(-2, px(32)));
        chips.addView(gap(8));
        stereoChip = chip("STEREO", Fonts.digits, 13);
        stereoChip.setLetterSpacing(0.08f);
        chips.addView(stereoChip, new LinearLayout.LayoutParams(-2, px(32)));
        chips.addView(gap(8));
        receptionChip = chip("", Fonts.text, 14);
        chips.addView(receptionChip, new LinearLayout.LayoutParams(-2, px(32)));
        heroCol.addView(chips);

        title = new FxViews.GradientText(a, accent);
        title.setTypeface(Fonts.display);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 184 * s);
        title.setIncludeFontPadding(false);
        title.setSingleLine(true);
        title.setGravity(Gravity.START);
        title.setLineSpacing(0, 0.82f);
        title.setOnClickListener(v -> {
            Store.Station st = ctl.currentStation();
            if (st != null) a.stationMenu(st);
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.setMargins(0, px(4), 0, 0);
        heroCol.addView(title, tlp);

        subtitle = tv("", 26, Fonts.text, 0xD1F4F7FB);
        subtitle.setGravity(Gravity.START);
        heroCol.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout ctrl = new LinearLayout(a);
        ctrl.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ctrl.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        ctrl.addView(roundButton(FxViews.IconView.SEEK_BACK, 56, () -> core.seek(false), "חיפוש למטה"));
        ctrl.addView(gap(12));
        ctrl.addView(roundButton(FxViews.IconView.STEP_BACK, 56, () -> ctl.stepTenth(false), "צעד למטה"));
        ctrl.addView(gap(12));
        ctrl.addView(roundButton(FxViews.IconView.STEP_FWD, 56, () -> ctl.stepTenth(true), "צעד למעלה"));
        ctrl.addView(gap(12));
        ctrl.addView(roundButton(FxViews.IconView.SEEK_FWD, 56, () -> core.seek(true), "חיפוש למעלה"));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, px(56));
        clp.setMargins(0, px(14), 0, 0);
        heroCol.addView(ctrl, clp);

        dial = new FxViews.DialView(a, accent, s);
        dial.tap = raw -> ctl.tuneTo(raw, null);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, px(44));
        dlp.setMargins(0, px(14), 0, 0);
        heroCol.addView(dial, dlp);

        cover = new FxViews.CoverView(a, accent, s, 300);
        cover.setOnClickListener(v -> ctl.nextFrequencyOfCurrent());
        LinearLayout.LayoutParams cvp = new LinearLayout.LayoutParams(cover.wantedWidth(), cover.wantedHeight());
        cvp.setMarginStart(px(48));
        hero.addView(cover, cvp);

        // ---------- favourites ----------
        favLabel = tv("", 17, Fonts.textBold, 0xD9F4F7FB);
        favLabel.setGravity(Gravity.START);
        col.addView(favLabel, new LinearLayout.LayoutParams(-1, -2));
        HorizontalScrollView cs = new HorizontalScrollView(a);
        cs.setHorizontalScrollBarEnabled(false);
        cards = new LinearLayout(a);
        cards.setGravity(Gravity.CENTER_VERTICAL);
        cs.addView(cards, new FrameLayout.LayoutParams(-2, -1));
        LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(-1, px(166));
        cslp.setMargins(0, px(8), 0, 0);
        col.addView(cs, cslp);

        pulse = ObjectAnimator.ofFloat(pulseDot, "alpha", 1f, 0.25f);
        pulse.setDuration(800);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        return root;
    }

    /** Animations run only while the screen is in front (and the user allows them). */
    void setActive(boolean on) {
        active = on;
        boolean anim = on && store.animations;
        if (cover != null) {
            cover.animate = anim;
            cover.invalidate();
        }
        if (pulse != null) {
            if (anim) { if (!pulse.isStarted()) pulse.start(); }
            else { pulse.cancel(); pulseDot.setAlpha(1f); }
        }
    }

    // =================================================================
    void render() {
        if (title == null) return;
        Store.Station st = ctl.currentStation();
        boolean rds = core.pi != 0 || !core.ps.isEmpty();
        boolean stereo = (core.statusFlags & 0x10) != 0;
        String f = RadioCore.formatFreq(core.freq);

        liveChip.setVisibility(core.connected && rds ? View.VISIBLE : View.GONE);
        freqChip.setText((core.isAm() ? "AM " : "FM ") + (core.freq > 0 ? f : "--"));
        stereoChip.setVisibility(stereo ? View.VISIBLE : View.GONE);
        String rec = !core.connected ? ""   // the title already says it
                : rds && stereo ? "קליטה טובה"
                : rds ? "קליטה בינונית"
                : stereo ? "יש אות, בלי שם תחנה" : "";
        receptionChip.setText(rec);
        receptionChip.setVisibility(rec.isEmpty() ? View.GONE : View.VISIBLE);

        String name = !core.connected ? "אין חיבור"
                : st != null ? st.label() : !core.ps.isEmpty() ? core.ps : f;
        if (!name.equals(title.getText().toString())) {
            title.setText(name);
            fitTitle(name);
        }

        String sub = core.rt;
        if (sub.isEmpty() && st != null && st.freqs.size() > 1) {
            StringBuilder b = new StringBuilder();
            for (Store.Freq q : st.ranked()) {
                if (b.length() > 0) b.append(" · ");
                b.append(RadioCore.formatFreq(q.raw));
            }
            sub = st.freqs.size() + " תדרים: " + b;
        }
        subtitle.setText(sub);
        subtitle.setVisibility(sub.isEmpty() ? View.INVISIBLE : View.VISIBLE);

        // dial
        dial.setVisibility(core.isAm() ? View.INVISIBLE : View.VISIBLE);
        dial.min = core.fmMin > 0 ? core.fmMin : 8750;
        dial.max = core.fmMax > 0 ? core.fmMax : 10800;
        dial.current = core.freq;
        dial.others.clear();
        if (st != null) for (Store.Freq q : st.freqs) dial.others.add(q.raw);
        int more = st == null ? 0 : st.freqs.size() - 1;
        dial.caption = core.freq <= 0 ? "" : f + (more > 0 ? " · עוד " + more + (more == 1 ? " תדר" : " תדרים") + " לתחנה" : "");
        dial.invalidate();

        cover.freq = core.freq > 0 ? f : "";
        cover.name = name;
        cover.setAccent(st != null ? st.colorValue() : accent);
        cover.invalidate();

        // status chip
        String stx = ctl.status;
        if (stx.isEmpty() && LocationTracker.get().valid()) stx = "בחירת תדר חכמה";
        statusChip.setText(stx);
        ((View) statusChip.getParent()).setVisibility(stx.isEmpty() ? View.GONE : View.VISIBLE);
        scanIcon.kind = ctl.scanning ? FxViews.IconView.STOP : FxViews.IconView.SEARCH;
        scanIcon.invalidate();

        renderLists();
        renderCards(st);
    }

    private void fitTitle(String name) {
        Paint p = new Paint();
        p.setTypeface(Fonts.display);
        float size = 184 * s;
        p.setTextSize(size);
        float avail = title.getWidth() > 0 ? title.getWidth() : (1280 - 88 - 300 - 48) * s;
        float w = p.measureText(name);
        if (w > avail * 0.98f) size = Math.max(70 * s, size * avail * 0.98f / w);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        title.shade();
    }

    private void renderLists() {
        lists.removeAllViews();
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean on = i == store.activeList;
            TextView t = tv(store.lists.get(i).name, 17, on ? Fonts.textBold : Fonts.text,
                    on ? FxViews.INK : 0xB8F4F7FB);
            t.setGravity(Gravity.CENTER);
            t.setPadding(px(22), 0, px(22), 0);
            if (on) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(FxViews.PAPER);
                g.setCornerRadius(px(20));
                t.setBackground(g);
            }
            t.setOnClickListener(v -> { store.activeList = idx; store.save(); render(); });
            t.setOnLongClickListener(v -> { a.listMenu(idx); return true; });
            lists.addView(t, new LinearLayout.LayoutParams(-2, px(40)));
        }
        TextView add = tv("+", 20, Fonts.text, 0xB8F4F7FB);
        add.setGravity(Gravity.CENTER);
        add.setPadding(px(16), 0, px(16), 0);
        add.setContentDescription("רשימה חדשה");
        add.setOnClickListener(v -> a.addList());
        lists.addView(add, new LinearLayout.LayoutParams(-2, px(40)));
    }

    private void renderCards(Store.Station cur) {
        cards.removeAllViews();
        Store.PresetList list = store.active();
        favLabel.setText(list.name);
        for (int slot = 0; slot < store.slotCount; slot++) {
            String id = list.slots[slot];
            Store.Station st = id == null ? null : store.stations.get(id);
            boolean on = st != null && cur != null && st.id.equals(cur.id);
            View card = card(slot, st, on);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(on ? 288 : 228), px(on ? 162 : 128));
            lp.setMarginEnd(px(16));
            cards.addView(card, lp);
        }
    }

    private View card(final int slot, final Store.Station st, boolean on) {
        FrameLayout f = new FrameLayout(a);
        f.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int c1 = st == null ? 0xFF3A4558 : st.colorValue();
        f.setBackground(new FxViews.PosterDrawable(c1, FxViews.partner(c1, 55), on, st == null, s));
        if (!on && st != null) f.setAlpha(0.9f);

        if (st == null) {
            TextView plus = tv("+  כפתור " + (slot + 1), 18, Fonts.text, 0x99F4F7FB);
            f.addView(plus, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        } else {
            TextView fq = tv(RadioCore.formatFreq(st.bestFreq()), 12, Fonts.digits, 0xD9FFFFFF);
            fq.setLetterSpacing(0.08f);
            FrameLayout.LayoutParams l1 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
            l1.setMargins(px(16), px(14), 0, 0);
            f.addView(fq, l1);

            String tag = on ? "מנגן עכשיו" : st.freqs.size() > 1 ? st.freqs.size() + " תדרים" : "";
            TextView tg = tv(tag, 12, Fonts.textBold, 0xE6FFFFFF);
            FrameLayout.LayoutParams l2 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
            l2.setMargins(0, px(14), px(16), 0);
            f.addView(tg, l2);

            TextView nm = tv(st.label(), on ? 58 : 46, Fonts.display, Color.WHITE);
            nm.setShadowLayer(12 * s, 0, 2 * s, 0x59000000);
            nm.setGravity(Gravity.RIGHT);
            FrameLayout.LayoutParams l3 = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.RIGHT);
            l3.setMargins(px(12), 0, px(16), px(10));
            f.addView(nm, l3);
        }
        f.setOnClickListener(v -> {
            if (st != null) ctl.playSlot(slot); else a.slotMenu(slot, null);
        });
        f.setOnLongClickListener(v -> { a.slotMenu(slot, st); return true; });
        return f;
    }
}
