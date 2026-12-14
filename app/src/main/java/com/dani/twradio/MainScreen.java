package com.dani.twradio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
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
import android.view.ViewConfiguration;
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
 * The main screen of the final spec (plan doc, "המפרט הסופי"). The layout is the
 * same in every theme; the theme only decides colours and fonts.
 *
 *   1. frequency bar (drag to tune; dots = known stations)
 *   2. ◀  big station name / frequency / radiotext  ▶   (tap = 0.1, hold = seek)
 *   3. status chips: band · ST · AF · LOC · "other frequency"
 *   4. list tabs
 *   5. 6 station buttons per page (swipe or dots); tap = play, hold = save here
 *   6. bottom bar: all stations · scan · band · equalizer · settings
 *
 * Sizes are written for a 1280 × 720 screen and scaled.
 */
final class MainScreen {

    private static final int PER_PAGE = 6;

    private final MainActivity a;
    private final Controller ctl;
    private final RadioCore core;
    private final Store store;
    private final Theme T;
    private final boolean future;
    private float s = 1f;
    private int page = 0;

    private DialBar dial;
    private TextView name, freq, rt, status;
    private TextView bandChip, stChip, afChip, locChip, altChip, areaChip, joinChip;
    private LinearLayout tabs, presetRow, dots;
    private TextView scanLabel, bandLabel;
    private FxViews.IconView scanIcon;
    private String lastCards = "";

    MainScreen(MainActivity a, Controller ctl, Theme t) {
        this.a = a;
        this.ctl = ctl;
        this.core = ctl.core;
        this.store = ctl.store;
        this.T = t;
        this.future = t == Theme.FUTURE;
    }

    private int px(float v) { return Math.round(v * s); }

    private Typeface nameFace() { return future ? Fonts.display : T.nameFace; }
    private Typeface digitFace() { return future ? Fonts.digits : T.freqFace; }
    private Typeface bodyFace() { return future ? Fonts.text : T.bodyFace; }
    private Typeface boldFace() { return future ? Fonts.textBold : Typeface.DEFAULT_BOLD; }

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

    // =================================================================
    View build() {
        Fonts.load(a);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        s = Math.min(dm.widthPixels / 1280f, dm.heightPixels / 720f);
        page = Math.max(0, Math.min(page, pages() - 1));

        FrameLayout root = new FrameLayout(a);
        if (future) {
            FxViews.GlowBackground bg = new FxViews.GlowBackground(a, T.accent);
            bg.strength = Theme.isNight(store) ? 0.55f : 1f;
            root.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        } else {
            root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, T.background));
        }

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.setPadding(px(32), px(16), px(32), px(14));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // 1 ---------- frequency bar ----------
        dial = new DialBar(a, s, T.accent, T.text, T.dim);
        dial.listener = raw -> {
            core.takeAudio();
            ctl.tuneTo(raw, null);
        };
        col.addView(dial, new LinearLayout.LayoutParams(-1, px(62)));

        // 2 ---------- arrows + now playing ----------
        LinearLayout center = new LinearLayout(a);
        center.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); // low frequencies on the left
        center.setGravity(Gravity.CENTER_VERTICAL);
        center.addView(arrow(false), new LinearLayout.LayoutParams(px(120), px(150)));

        LinearLayout now = new LinearLayout(a);
        now.setOrientation(LinearLayout.VERTICAL);
        now.setGravity(Gravity.CENTER);
        name = tv("", future ? 92 : 64, nameFace(), T.text);
        now.addView(name, new LinearLayout.LayoutParams(-1, -2));
        freq = tv("", 28, digitFace(), T.text);
        freq.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = px(6);
        now.addView(freq, flp);
        freq.setOnClickListener(v -> editInPlace(freq));
        name.setOnClickListener(v -> {
            Store.Station c = ctl.currentStation();
            if (c == null && core.ps.isEmpty()) editInPlace(name); // name line shows the bare frequency
        });
        rt = tv("", 19, bodyFace(), T.dim);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = px(8);
        now.addView(rt, rlp);
        status = tv("", 17, bodyFace(), T.warn);
        now.addView(status, new LinearLayout.LayoutParams(-1, -2));
        center.addView(now, new LinearLayout.LayoutParams(0, -2, 1f));

        center.addView(arrow(true), new LinearLayout.LayoutParams(px(120), px(150)));
        col.addView(center, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 3 ---------- status chips ----------
        LinearLayout chips = new LinearLayout(a);
        chips.setGravity(Gravity.CENTER);
        chips.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        bandChip = chip("FM");
        stChip = chip("ST");
        afChip = chip("AF");
        locChip = chip("LOC");
        altChip = chip("");
        afChip.setOnClickListener(v -> ctl.setAfWanted(!core.afOn()));
        locChip.setOnClickListener(v -> core.write(RadioCore.MSG_STATUS, 4, (core.statusFlags & 0x08) != 0 ? 0 : 1));
        altChip.setOnClickListener(v -> ctl.nextFrequencyOfCurrent());
        altChip.setOnLongClickListener(v -> { a.showFrequencies(); return true; });
        joinChip = chip("אין שם · איזו תחנה?");
        joinChip.setOnClickListener(v -> a.joinUnnamed());
        joinChip.setOnLongClickListener(v -> { ctl.dismissJoin(); return true; });
        areaChip = chip("אזור חדש · לסרוק?");
        areaChip.setOnClickListener(v -> a.confirmScan());
        areaChip.setOnLongClickListener(v -> { ctl.dismissNewArea(); return true; });
        for (TextView t : new TextView[]{bandChip, stChip, afChip, locChip, altChip, areaChip, joinChip}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(56));
            lp.setMargins(px(6), 0, px(6), 0);
            chips.addView(t, lp);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = px(6);
        col.addView(chips, clp);

        // 4 ---------- list tabs ----------
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(a);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(tabs);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, px(50));
        tlp.topMargin = px(10);
        col.addView(hs, tlp);

        // 5 ---------- station buttons ----------
        presetRow = new PagerRow(a, dir -> turnPage(dir));
        presetRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, px(118));
        plp.topMargin = px(8);
        col.addView(presetRow, plp);

        dots = new LinearLayout(a);
        dots.setGravity(Gravity.CENTER);
        dots.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        col.addView(dots, new LinearLayout.LayoutParams(-1, px(30)));

        // 6 ---------- bottom bar ----------
        LinearLayout bar = new LinearLayout(a);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setBackground(box(future ? 0x14FFFFFF : T.card, 20, future ? 0x24FFFFFF : 0, 1));
        bar.addView(barItem(FxViews.IconView.LIST, "כל התחנות", a::showDirectory, null));
        scanIcon = new FxViews.IconView(a, FxViews.IconView.SEARCH, s);
        bar.addView(barItem(-1, "סריקה", () -> {
            a.confirmScan();
            render();
        }, scanIcon));
        bandLabel = tv("FM", 26, digitFace(), T.text);
        bar.addView(barItem(-1, "בנד", () -> core.setBand((core.band + 1) % 3), bandLabel));
        bar.addView(barItem(FxViews.IconView.SLIDERS, "אקולייזר", this::openEq, null));
        bar.addView(barItem(FxViews.IconView.MORE, "הגדרות", a::showSettings, null));
        col.addView(bar, new LinearLayout.LayoutParams(-1, px(86)));

        lastCards = "";
        render();
        return root;
    }

    /** ◀ / ▶ : tap = 0.1 MHz, hold = seek to the next station. */
    private View arrow(boolean up) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(box(future ? 0x0FFFFFFF : T.card, 24, future ? 0x24FFFFFF : 0, 1));
        FxViews.IconView iv = new FxViews.IconView(a, up ? FxViews.IconView.STEP_FWD : FxViews.IconView.STEP_BACK, s * 1.6f);
        f.addView(iv, new FrameLayout.LayoutParams(-1, px(100)));
        TextView hint = tv("לחיצה ארוכה: חיפוש", 13, bodyFace(), T.dim);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        hlp.bottomMargin = px(12);
        f.addView(hint, hlp);
        f.setOnClickListener(v -> { core.takeAudio(); ctl.stepTenth(up); });
        f.setOnLongClickListener(v -> { core.takeAudio(); core.seek(up); return true; });
        f.setContentDescription(up ? "תדר למעלה" : "תדר למטה");
        return f;
    }

    // ---------------- inline frequency editing ----------------
    private EditText editing;

    /** Tapping the frequency turns it into a field right there, in the same look. */
    private void editInPlace(TextView target) {
        if (editing != null || core.freq <= 0) return;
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

    private TextView chip(String text) {
        TextView t = tv(text, 18, boldFace(), T.text);
        t.setPadding(px(20), 0, px(20), 0);
        return t;
    }

    private void setChip(TextView t, String text, boolean on, boolean accent) {
        t.setText(text);
        int fill = accent ? FxViews.alpha(T.accent, 0.22f) : (on ? (future ? 0x24FFFFFF : T.cardHi) : 0x00000000);
        int stroke = accent ? T.accent : (on ? (future ? 0x40FFFFFF : T.dim) : FxViews.alpha(T.dim, 0.35f));
        t.setBackground(box(fill, 18, stroke, accent ? 1.5f : 1f));
        t.setTextColor(on || accent ? T.text : FxViews.alpha(T.dim, 0.6f));
    }

    private View barItem(int icon, String label, Runnable r, View custom) {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        View top = custom != null ? custom : new FxViews.IconView(a, icon, s * 1.2f);
        if (top instanceof FxViews.IconView) ((FxViews.IconView) top).setTint(T.text);
        v.addView(top, new LinearLayout.LayoutParams(-1, px(40)));
        TextView t = tv(label, 15, bodyFace(), T.dim);
        if (custom == scanIcon) scanLabel = t;
        v.addView(t, new LinearLayout.LayoutParams(-1, -2));
        v.setOnClickListener(x -> r.run());
        v.setContentDescription(label);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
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
    private int buttons() { return Math.max(PER_PAGE, store.active().size() + 1); }

    private int pages() { return (buttons() + PER_PAGE - 1) / PER_PAGE; }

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
        if (name == null) return;
        Store.Station cur = ctl.currentStation();

        // dial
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

        // now playing
        String label = cur != null ? cur.label() : core.ps;
        String f = core.freq > 0 ? RadioCore.formatFreq(core.freq) + " " + RadioCore.unit(core.freq) : "";
        if (!core.connected) {
            name.setText("אין חיבור לרדיו");
            name.setTextColor(T.warn);
            freq.setText("");
        } else if ((label == null || label.isEmpty()) && Seed.guess(core.freq) != null) {
            // never heard here yet: the built-in list's guess until RDS confirms it
            name.setText(Seed.guess(core.freq));
            name.setTextColor(T.dim);
            freq.setText(f + "  ·  מהרשימה המובנית");
        } else if (label == null || label.isEmpty()) {
            name.setText(core.freq > 0 ? RadioCore.formatFreq(core.freq) : "---");
            name.setTextColor(T.text);
            freq.setText(core.freq > 0 ? RadioCore.unit(core.freq) : "");
        } else {
            name.setText(label);
            name.setTextColor(T.text);
            freq.setText(f);
        }
        rt.setText(core.rt == null ? "" : core.rt);
        rt.setVisibility(core.rt == null || core.rt.isEmpty() ? View.GONE : View.VISIBLE);
        status.setText(ctl.status == null ? "" : ctl.status);
        status.setVisibility(ctl.status == null || ctl.status.isEmpty() ? View.GONE : View.VISIBLE);

        // chips
        String band = core.band == 2 ? "AM" : "FM" + (core.band + 1);
        setChip(bandChip, band, true, false);
        setChip(stChip, "ST", (core.statusFlags & 0x10) != 0, false);
        setChip(afChip, "AF", core.afOn(), false);
        setChip(locChip, "LOC", (core.statusFlags & 0x08) != 0, false);
        int[] fc = ctl.frequencyCounter();
        if (fc != null) {
            setChip(altChip, "עוד תדר  " + Math.max(1, fc[0]) + " מתוך " + fc[1] + "  ›", true, true);
            altChip.setVisibility(View.VISIBLE);
        } else {
            altChip.setVisibility(View.GONE);
        }

        if (ctl.offerJoin()) {
            setChip(joinChip, "אין שם · איזו תחנה?", true, true);
            joinChip.setVisibility(View.VISIBLE);
        } else {
            joinChip.setVisibility(View.GONE);
        }
        if (ctl.newAreaOffer != null && !ctl.scanning) {
            setChip(areaChip, "אזור חדש · לסרוק?", true, true);
            areaChip.setVisibility(View.VISIBLE);
        } else {
            areaChip.setVisibility(View.GONE);
        }

        // bottom bar
        bandLabel.setText(core.band == 2 ? "AM" : "FM");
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
            TextView t = tv(store.lists.get(i).name, 18, on ? boldFace() : bodyFace(), T.text);
            t.setPadding(px(22), 0, px(22), 0);
            t.setBackground(box(on ? FxViews.alpha(T.accent, 0.22f) : 0x00000000, 22,
                    on ? T.accent : FxViews.alpha(T.dim, 0.45f), on ? 1.5f : 1f));
            t.setOnClickListener(v -> {
                store.activeList = idx;
                store.save();
                page = 0;
                lastCards = "";
                render();
            });
            t.setOnLongClickListener(v -> { a.listMenu(idx); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, px(44));
            lp.setMarginEnd(px(10));
            tabs.addView(t, lp);
        }
        TextView add = tv("+ רשימה", 17, bodyFace(), T.dim);
        add.setPadding(px(18), 0, px(18), 0);
        add.setOnClickListener(v -> a.addList());
        tabs.addView(add, new LinearLayout.LayoutParams(-2, px(44)));
    }

    private void renderCards(Store.Station cur) {
        Store.PresetList list = store.active();
        int n = pages();
        if (page >= n) page = n - 1;
        // rebuild only when something on the cards changed
        StringBuilder key = new StringBuilder().append(store.activeList).append('/').append(page).append('/')
                .append(cur == null ? "-" : cur.id).append('/');
        int first = page * PER_PAGE;
        for (int i = first; i < first + PER_PAGE; i++) {
            String id = list.get(i);
            Store.Station st = id == null ? null : store.stations.get(id);
            key.append(st == null ? "-" : st.id + ":" + st.label() + ":" + st.bestFreq()).append(';');
        }
        String k = key.toString();
        if (!k.equals(lastCards)) {
            lastCards = k;
            presetRow.removeAllViews();
            for (int i = first; i < first + PER_PAGE; i++) {
                View card = i < buttons() ? card(i, list, cur) : new View(a);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                lp.setMargins(px(6), 0, px(6), 0);
                presetRow.addView(card, lp);
            }
        }
        dots.removeAllViews();
        dots.setVisibility(n > 1 ? View.VISIBLE : View.INVISIBLE);
        if (n > 6) {
            // many pages: ‹  page 3 of 8  ›
            TextView prev = tv("‹", 24, bodyFace(), T.text);
            prev.setOnClickListener(v -> turnPage(-1));
            TextView next = tv("›", 24, bodyFace(), T.text);
            next.setOnClickListener(v -> turnPage(1));
            TextView label = tv("עמוד " + (page + 1) + " מתוך " + n + "  ·  " + list.size() + " תחנות", 15, bodyFace(), T.dim);
            dots.addView(prev, new LinearLayout.LayoutParams(px(60), -1));
            dots.addView(label, new LinearLayout.LayoutParams(-2, -1));
            dots.addView(next, new LinearLayout.LayoutParams(px(60), -1));
            return;
        }
        for (int p = 0; p < n; p++) {
            final int target = p;
            FrameLayout hit = new FrameLayout(a);
            View d = new View(a);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(p == page ? T.text : FxViews.alpha(T.dim, 0.45f));
            d.setBackground(g);
            hit.addView(d, new FrameLayout.LayoutParams(px(11), px(11), Gravity.CENTER));
            hit.setOnClickListener(v -> { page = target; lastCards = ""; render(); });
            dots.addView(hit, new LinearLayout.LayoutParams(px(44), -1));
        }
    }

    private View card(final int slot, Store.PresetList list, Store.Station cur) {
        String id = list.get(slot);
        final Store.Station st = id == null ? null : store.stations.get(id);
        boolean on = st != null && cur != null && st.id.equals(cur.id);

        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(px(8), px(6), px(8), px(6));
        if (future) {
            int c1 = st == null ? 0xFF3A4558 : st.colorValue();
            v.setBackground(new FxViews.PosterDrawable(c1, FxViews.partner(c1, 55), on, st == null, s));
        } else {
            v.setBackground(box(on ? T.cardHi : T.card, T.radius, on ? T.accent : 0, 2));
        }
        TextView num = tv(String.valueOf(slot + 1), 13, bodyFace(), FxViews.alpha(T.text, 0.55f));
        v.addView(num, new LinearLayout.LayoutParams(-1, -2));
        if (st == null) {
            v.addView(tv("+", 34, bodyFace(), FxViews.alpha(T.text, 0.5f)), new LinearLayout.LayoutParams(-1, -2));
            v.addView(tv("לחיצה ארוכה: שמור", 12, bodyFace(), FxViews.alpha(T.text, 0.5f)), new LinearLayout.LayoutParams(-1, -2));
        } else {
            v.addView(tv(st.label(), future ? 40 : 24, future ? Fonts.display : boldFace(), T.text),
                    new LinearLayout.LayoutParams(-1, -2));
            TextView fq = tv(RadioCore.formatFreq(st.bestFreq()), 14, digitFace(), FxViews.alpha(T.text, 0.8f));
            fq.setTextDirection(View.TEXT_DIRECTION_LTR);
            v.addView(fq, new LinearLayout.LayoutParams(-1, -2));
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
            else a.slotMenu(slot, st); // already holds what plays: offer rename / clear / choose
            return true;
        });
        v.setContentDescription(st == null ? "כפתור ריק " + (slot + 1) : st.label());
        return v;
    }

    private void save(int slot) {
        Store.Station st = ctl.saveCurrentTo(slot);
        lastCards = "";
        render();
        if (st != null) Toast.makeText(a, "נשמר בכפתור " + (slot + 1) + ": " + st.label(), Toast.LENGTH_SHORT).show();
    }

    void setActive(boolean on) { }

    void leave() { }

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

        @Override protected void onDraw(Canvas c) {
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
            p.setTypeface(Fonts.digitsLight != null ? Fonts.digitsLight : Typeface.DEFAULT);
            p.setTextSize(12 * s);
            p.setColor(FxViews.alpha(text, 0.6f));
            p.setTextAlign(Paint.Align.CENTER);
            int labelStep = grid == 10 ? 400 : 180;
            for (int r = ((min + labelStep - 1) / labelStep) * labelStep; r <= max; r += labelStep) {
                c.drawText(grid == 10 ? String.valueOf(r / 100) : String.valueOf(r), x(r), h - 2 * s, p);
            }
            // known stations
            p.setColor(accent);
            for (int r : marks) c.drawCircle(x(r), base - 22 * s, 3.5f * s, p);
            // marker
            int m = preview > 0 ? preview : current;
            if (m >= min && m <= max) {
                float mx = x(m);
                p.setColor(0xFFFF3B4E);
                c.drawRect(mx - 1.5f * s, base - 34 * s, mx + 1.5f * s, base + 4 * s, p);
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
                    // a short touch does nothing: only a real drag (20 px) tunes
                    getParent().requestDisallowInterceptTouchEvent(true);
                    downX = e.getX();
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragged && Math.abs(e.getX() - downX) < 20) return true;
                    dragged = true;
                    preview = raw(e.getX());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    int r = raw(e.getX());
                    preview = -1;
                    invalidate();
                    if (dragged && listener != null && r != current) listener.tune(r);
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    preview = -1;
                    invalidate();
                    return true;
            }
            return false;
        }
    }
}
