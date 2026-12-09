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
import android.view.MotionEvent;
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
    private TextView freqChip, altChip, stereoChip, receptionChip, statusChip, subtitle, favLabel, doneBtn;
    /** Arrange mode: cards can be dragged sideways; a tap edits a card. */
    private boolean arranging = false, dragging = false;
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
            if (ctl.scanning) ctl.stopScan(); else ctl.startScan();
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
        // another frequency of the same station, best one here first
        altChip = chip("", Fonts.textBold, 14);
        GradientDrawable ag = new GradientDrawable();
        ag.setColor(FxViews.alpha(accent, 0.35f));
        ag.setStroke(Math.max(1, px(1)), FxViews.alpha(accent, 0.9f));
        ag.setCornerRadius(px(16));
        altChip.setBackground(ag);
        altChip.setPadding(px(16), 0, px(16), 0);
        altChip.setOnClickListener(v -> ctl.nextFrequencyOfCurrent());
        chips.addView(altChip, new LinearLayout.LayoutParams(-2, px(32)));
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
        LinearLayout favRow = new LinearLayout(a);
        favRow.setGravity(Gravity.CENTER_VERTICAL);
        favLabel = tv("", 17, Fonts.textBold, 0xD9F4F7FB);
        favLabel.setGravity(Gravity.START);
        favRow.addView(favLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        doneBtn = tv("סיום", 17, Fonts.textBold, FxViews.INK);
        doneBtn.setGravity(Gravity.CENTER);
        doneBtn.setPadding(px(26), 0, px(26), 0);
        GradientDrawable dg = new GradientDrawable();
        dg.setColor(FxViews.PAPER);
        dg.setCornerRadius(px(18));
        doneBtn.setBackground(dg);
        doneBtn.setOnClickListener(v -> setArranging(false));
        doneBtn.setVisibility(View.GONE);
        favRow.addView(doneBtn, new LinearLayout.LayoutParams(-2, px(36)));
        col.addView(favRow, new LinearLayout.LayoutParams(-1, -2));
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
        if (more > 0 && core.freq > 0) {
            java.util.List<Store.Freq> rk = st.ranked();
            int at = 0;
            for (int i = 0; i < rk.size(); i++) if (rk.get(i).raw == core.freq) at = i + 1;
            altChip.setText("⟳  תדר אחר · " + (at > 0 ? at : 1) + " מתוך " + rk.size());
            altChip.setVisibility(View.VISIBLE);
        } else {
            altChip.setVisibility(View.GONE);
        }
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
        // while arranging, cards are rebuilt only when a card itself changed
        if (!arranging) renderCards(st);
        else if (!dragging && !cardsSig().equals(lastSig)) renderCards(st);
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

    private void setArranging(boolean on) {
        arranging = on;
        dragging = false;
        doneBtn.setVisibility(on ? View.VISIBLE : View.GONE);
        renderCards(ctl.currentStation());
    }

    private String lastSig = "";

    private String cardsSig() {
        StringBuilder b = new StringBuilder().append(store.activeList).append('|');
        String[] sl = store.active().slots;
        for (int i = 0; i < store.slotCount; i++) {
            Store.Station st = sl[i] == null ? null : store.stations.get(sl[i]);
            b.append(st == null ? "-" : st.id + "/" + st.label() + "/" + st.colorValue()).append(';');
        }
        return b.toString();
    }

    private void renderCards(Store.Station cur) {
        lastSig = cardsSig();
        cards.removeAllViews();
        Store.PresetList list = store.active();
        favLabel.setText(arranging ? "גרור כפתור ימינה או שמאלה · לחיצה לעריכה" : list.name);
        for (int slot = 0; slot < store.slotCount; slot++) {
            String id = list.slots[slot];
            Store.Station st = id == null ? null : store.stations.get(id);
            boolean on = !arranging && st != null && cur != null && st.id.equals(cur.id);
            View card = card(slot, st, on);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(on ? 288 : 228), px(on ? 162 : 128));
            lp.setMarginEnd(px(16));
            cards.addView(card, lp);
            if (arranging && store.animations) wiggle(card, slot);
        }
    }

    /** A small sway so it is clear the cards can be moved. */
    private void wiggle(View v, int slot) {
        ObjectAnimator w = ObjectAnimator.ofFloat(v, "rotation", -1.2f, 1.2f);
        w.setDuration(260 + (slot % 3) * 30);
        w.setRepeatMode(ValueAnimator.REVERSE);
        w.setRepeatCount(ValueAnimator.INFINITE);
        w.setStartDelay((slot % 4) * 60L);
        w.start();
        v.setTag(w);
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
        if (arranging) {
            f.setOnTouchListener(new DragMove(slot));
        } else {
            f.setOnClickListener(v -> {
                if (st != null) ctl.playSlot(slot); else a.slotMenu(slot, null);
            });
            f.setOnLongClickListener(v -> { setArranging(true); return true; });
        }
        return f;
    }

    // ---------- dragging a card to another place ----------

    private final class DragMove implements View.OnTouchListener {
        private final int from;
        private float downX, downY;
        private boolean moved;
        private int target;

        DragMove(int from) { this.from = from; this.target = from; }

        private float center(int i) {
            View c = cards.getChildAt(i);
            return c.getLeft() + c.getWidth() / 2f;
        }

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    moved = false;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    if (!moved && Math.abs(dx) < px(12) && Math.abs(e.getRawY() - downY) < px(12)) return true;
                    if (!moved) {
                        moved = true;
                        dragging = true;
                        Object w = v.getTag();
                        if (w instanceof ObjectAnimator) ((ObjectAnimator) w).cancel();
                        v.setRotation(0);
                        v.setScaleX(1.08f);
                        v.setScaleY(1.08f);
                        v.setElevation(px(20));
                        v.setAlpha(1f);
                    }
                    v.setTranslationX(dx);
                    // nearest place for the card's centre
                    float c = center(from) + dx;
                    int n = cards.getChildCount(), best = from;
                    float bd = Float.MAX_VALUE;
                    for (int i = 0; i < n; i++) {
                        float d = Math.abs(center(i) - c);
                        if (d < bd) { bd = d; best = i; }
                    }
                    if (best != target) {
                        target = best;
                        // the cards in between slide one place toward where the card came from
                        for (int j = 0; j < n; j++) {
                            if (j == from) continue;
                            float tx = 0;
                            if (from < target && j > from && j <= target) tx = center(j - 1) - center(j);
                            else if (from > target && j >= target && j < from) tx = center(j + 1) - center(j);
                            cards.getChildAt(j).animate().translationX(tx).setDuration(160).start();
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (!moved) {
                        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                            String id = store.active().slots[from];
                            a.slotMenu(from, id == null ? null : store.stations.get(id));
                        }
                        return true;
                    }
                    if (target != from) moveSlot(from, target);
                    renderCards(ctl.currentStation());
                    return true;
            }
            return false;
        }
    }

    /** Moves the button at {@code from} to {@code to}; the ones between shift by one. */
    private void moveSlot(int from, int to) {
        String[] sl = store.active().slots;
        String item = sl[from];
        if (from < to) System.arraycopy(sl, from + 1, sl, from, to - from);
        else System.arraycopy(sl, to, sl, to + 1, from - to);
        sl[to] = item;
        store.save();
    }

    /** Leaving the screen ends arrange mode. */
    void leave() { if (arranging) setArranging(false); }
}
