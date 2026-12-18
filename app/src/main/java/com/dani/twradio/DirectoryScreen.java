package com.dani.twradio;

import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * "כל התחנות" as a full screen in the glass line: search at the top, two columns of
 * station cards. A card shows the station's colour, name and every frequency it has,
 * each with a little reception meter; the one playing glows. Tap a card: it plays and
 * the screen stays. "⋮": rename, frequencies, join, delete (the existing station menu).
 */
final class DirectoryScreen {
    private final MainActivity a;
    private final Controller ctl;
    private final Store store;
    private Dialog dlg;
    private final List<Store.Station> shown = new ArrayList<>();
    private BaseAdapter adapter;
    private String query = "";
    private boolean byFreq;
    private TextView title, sortChip, newList, close;
    /** Choosing stations for a new list: tap ticks a card instead of playing it. */
    private boolean selecting;
    private final java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<>();

    DirectoryScreen(MainActivity a, Controller ctl, boolean byFreq) {
        this.a = a;
        this.ctl = ctl;
        this.store = ctl.store;
        this.byFreq = byFreq;
    }

    private int dp(float v) { return Glass.dp(a, v); }

    void show() {
        dlg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(Glass.screenBackground(store));
        root.setPadding(dp(28), dp(8), dp(28), dp(20));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        title = Glass.text(a, "כל התחנות", 28, "semibold", Glass.INK);
        head.addView(title, new LinearLayout.LayoutParams(-2, -2));

        EditText search = new EditText(a);
        search.setHint("חיפוש לפי שם או תדר");
        search.setSingleLine(true);
        search.setTextSize(19);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, dp(56), 1f);
        sl.setMarginStart(dp(28));
        sl.setMarginEnd(dp(14));
        head.addView(search, sl);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { query = s.toString().trim(); refill(); }
        });

        newList = capsule("צור רשימה חדשה", v -> {
            if (!selecting) { selecting = true; picked.clear(); refill(); }
            else if (!picked.isEmpty()) nameNewList();
        });
        head.addView(newList, new LinearLayout.LayoutParams(-2, dp(56)));
        sortChip = capsule("", v -> { byFreq = !byFreq; refill(); });
        LinearLayout.LayoutParams sortLp = new LinearLayout.LayoutParams(-2, dp(56));
        sortLp.setMarginStart(dp(10));
        head.addView(sortChip, sortLp);
        close = capsule("✕", v -> {
            if (selecting) { selecting = false; picked.clear(); refill(); }
            else dlg.dismiss();
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, dp(56));
        cl.setMarginStart(dp(10));
        head.addView(close, cl);
        root.addView(head, new LinearLayout.LayoutParams(-1, dp(84)));

        View line = new View(a);   // space only, no line
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        ll.bottomMargin = dp(16);
        root.addView(line, ll);

        GridView grid = new GridView(a);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(dp(14));
        grid.setVerticalSpacing(dp(14));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        grid.setVerticalScrollBarEnabled(false);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) { return card(shown.get(i)); }
        };
        grid.setAdapter(adapter);
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));

        Glass.restyle(search);
        refill();
        dlg.setContentView(root);
        dlg.setOnDismissListener(d -> a.render());
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
    }

    private TextView capsule(String s, View.OnClickListener l) {
        TextView t = Glass.text(a, s, 18, "medium", Glass.INK);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(24), 0, dp(24), 0);
        t.setBackground(Glass.button(a, 14, 0));
        t.setOnClickListener(l);
        return t;
    }

    /** The ticked stations become a new list, in frequency order, after asking its name. */
    private void nameNewList() {
        final List<Store.Station> chosen = new ArrayList<>();
        for (String id : picked) { Store.Station st = store.stations.get(id); if (st != null) chosen.add(st); }
        if (chosen.isEmpty()) return;
        Collections.sort(chosen, (x, y) -> Integer.compare(x.bestFreq(), y.bestFreq()));
        final EditText e = new EditText(a);
        e.setText("רשימה " + (store.lists.size() + 1));
        e.setSingleLine(true);
        new Glass.Builder(a).setTitle("שם הרשימה (" + chosen.size() + " תחנות)").setView(e)
                .setPositiveButton("צור", (d2, w2) -> {
                    String nm = e.getText().toString().trim();
                    Store.PresetList l = new Store.PresetList(nm.isEmpty() ? "רשימה " + (store.lists.size() + 1) : nm);
                    for (Store.Station st : chosen) l.slots.add(st.id);
                    store.lists.add(l);
                    store.activeList = store.lists.size() - 1;
                    store.save();
                    selecting = false;
                    picked.clear();
                    a.render();
                    dlg.dismiss();
                })
                .setNegativeButton("ביטול", null).show();
    }

    private void refill() {
        shown.clear();
        List<Store.Station> all = store.sortedStations();
        if (byFreq) Collections.sort(all, (x, y) -> Integer.compare(x.bestFreq(), y.bestFreq()));
        String q = query.toLowerCase(Locale.ROOT);
        for (Store.Station st : all) {
            if (store.hidden(st)) continue;
            if (q.isEmpty()) { shown.add(st); continue; }
            boolean hit = st.label().toLowerCase(Locale.ROOT).contains(q);
            String heb = hebrew(st);
            if (heb != null && heb.contains(q)) hit = true;
            for (Store.Freq f : st.freqs) if (RadioCore.formatFreq(f.raw).startsWith(q)) hit = true;
            if (hit) shown.add(st);
        }
        if (selecting) {
            title.setText("בחר תחנות · " + picked.size());
            newList.setText(picked.isEmpty() ? "סמן תחנות" : "צור רשימה");
            newList.setAlpha(picked.isEmpty() ? 0.5f : 1f);
            close.setText("ביטול");
        } else {
            title.setText("כל התחנות · " + all.size());
            newList.setText("צור רשימה חדשה");
            newList.setAlpha(1f);
            close.setText("✕");
        }
        sortChip.setText(byFreq ? "לפי תדר" : "לפי שם");
        adapter.notifyDataSetChanged();
    }

    private View card(final Store.Station st) {
        Store.Station cur = ctl.currentStation();
        boolean playing = cur != null && cur.id.equals(st.id);
        int acc = Glass.accent(store);

        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(14), dp(12), dp(14));
        c.setMinimumHeight(dp(112));
        c.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(150)));
        // flat card; only the playing (or ticked) one is marked, with a tint of the accent
        boolean ticked = selecting && picked.contains(st.id);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor((selecting ? ticked : playing) ? Glass.mix(Glass.FACE_TOP, acc, Glass.skin.dark ? 0.18f : 0.12f) : Glass.FACE_TOP);
        c.setBackground(bg);

        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (selecting) {
            // a round tick box in place of the colour dot
            TextView box = Glass.text(a, ticked ? "✓" : "", 20, "semibold", ticked ? Glass.ACC_INK : Glass.INK);
            box.setGravity(Gravity.CENTER);
            GradientDrawable bx = new GradientDrawable();
            bx.setShape(GradientDrawable.OVAL);
            bx.setColor(ticked ? acc : 0);
            bx.setStroke(Math.max(1, dp(2)), ticked ? acc : Glass.DIM);
            box.setBackground(bx);
            top.addView(box, new LinearLayout.LayoutParams(dp(34), dp(34)));
        }
        // a Hebrew name from the national map when the station only sends Latin letters
        String heb = hebrew(st);
        TextView name = Glass.text(a, heb != null ? heb : st.label(), 19, "semibold", Glass.INK);
        name.setSingleLine(true);
        name.setTextDirection(View.TEXT_DIRECTION_RTL);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, -2, 1f);
        if (selecting) nl.setMarginStart(dp(12));
        top.addView(name, nl);
        if (playing) {
            TextView on = Glass.text(a, "מתנגן", 14, "medium", acc);
            on.setPadding(dp(10), dp(4), dp(10), dp(4));
            on.setBackground(Glass.chip(a, acc, true));
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2);
            ol.setMarginStart(dp(10));
            top.addView(on, ol);
        }
        TextView more = Glass.text(a, "⋮", 26, "regular", Glass.DIM);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("עוד פעולות");
        more.setOnClickListener(v -> a.stationMenu(st, () -> {
            if (!store.stations.containsKey(st.id)) shown.remove(st);
            adapter.notifyDataSetChanged();
        }));
        if (!selecting) top.addView(more, new LinearLayout.LayoutParams(dp(52), dp(44)));
        c.addView(top, new LinearLayout.LayoutParams(-1, -2));
        {
            // always the second line (empty when there is no Latin name): every card the same
            // height, so a taller one never runs into the card under it
            TextView sent = Glass.text(a, heb != null ? st.label() : " ", 14, "regular", Glass.DIM);
            sent.setSingleLine(true);
            sent.setTextDirection(View.TEXT_DIRECTION_RTL);
            sent.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            sent.setPadding(0, dp(2), 0, 0);
            c.addView(sent, new LinearLayout.LayoutParams(-1, -2));
        }

        // every frequency, with its little meter; the playing one lit
        LinearLayout freqs = new LinearLayout(a);
        freqs.setGravity(Gravity.CENTER_VERTICAL);
        int n = 0;
        // the frequencies worth trying here first; the rest of the country's only counted
        List<Store.Freq> here = st.candidates();
        for (Store.Freq f : here) {
            if (n++ >= 3) break;
            boolean now = playing && f.raw == ctl.core.freq;
            freqs.addView(freqChip(f, now, acc), chipLp(n > 1));
        }
        int shownN = Math.min(3, here.size());
        if (st.freqs.size() > shownN) {
            TextView more2 = Glass.text(a, "+" + (st.freqs.size() - shownN), 15, "regular", Glass.DIM);
            freqs.addView(more2, chipLp(true));
        }
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
        fl.topMargin = dp(12);
        c.addView(freqs, fl);

        c.setOnClickListener(v -> {
            if (selecting) {
                if (!picked.remove(st.id)) picked.add(st.id);
                refill();
                return;
            }
            // like the buttons: a tap plays it, a tap on the playing one goes to its next frequency
            Store.Station now = ctl.currentStation();
            if (now != null && now.id.equals(st.id) && st.candidates().size() > 1) ctl.nextFrequencyOfCurrent();
            else ctl.play(st);
            c.postDelayed(adapter::notifyDataSetChanged, 1200);
        });
        c.setOnLongClickListener(v -> { if (!selecting) a.stationMenu(st, adapter::notifyDataSetChanged); return true; });
        c.setContentDescription(st.label());
        return c;
    }

    /** The national map's Hebrew name for a station the user has not named, if the map knows it. */
    private static String hebrew(Store.Station st) {
        if (!st.customName.isEmpty() || st.freqs.isEmpty()) return null;
        String g = Seed.guess(st.bestFreq());
        if (g == null || g.equals(st.label())) return null;
        for (int i = 0; i < g.length(); i++) if (g.charAt(i) >= 0x5D0 && g.charAt(i) <= 0x5EA) return g;
        return null;
    }

    private LinearLayout.LayoutParams chipLp(boolean gap) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, dp(36));
        if (gap) l.setMarginStart(dp(8));
        return l;
    }

    private View freqChip(Store.Freq f, boolean on, int acc) {
        LinearLayout ch = new LinearLayout(a);
        ch.setGravity(Gravity.CENTER_VERTICAL);
        ch.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ch.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable cb = new GradientDrawable();
        cb.setCornerRadius(dp(10));
        cb.setColor(Glass.skin.dark ? 0x12FFFFFF : 0x0C000000);
        ch.setBackground(cb);
        TextView t = Glass.text(a, RadioCore.formatFreq(f.raw), 16, on ? "semibold" : "regular", on ? acc : Glass.SOFT);
        ch.addView(t, new LinearLayout.LayoutParams(-2, -2));
        Meter m = new Meter(a, Store.bars(f), on ? acc : Glass.SOFT);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(dp(24), dp(16));
        ml.leftMargin = dp(8);
        ch.addView(m, ml);
        return ch;
    }

    /** Five tiny bars, as many lit as the frequency earns here. */
    static final class Meter extends View {
        private final int bars, color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Meter(android.content.Context c, int bars, int color) { super(c); this.bars = bars; this.color = color; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), bw = w / 5f;
            for (int i = 0; i < 5; i++) {
                p.setColor(i < bars ? color : (Glass.INK & 0x00FFFFFF) | 0x26000000);
                float bh = h * (0.35f + 0.13f * i);
                c.drawRoundRect(i * bw + 1, h - bh, (i + 1) * bw - 1, h, 1.5f, 1.5f, p);
            }
        }
    }
}
