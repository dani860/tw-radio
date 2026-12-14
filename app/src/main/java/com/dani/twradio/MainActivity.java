package com.dani.twradio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements Controller.UiListener {

    private static final int REQ_RESTORE = 7;

    // palette, taken from the current theme
    private Theme T;
    private int BG_BOTTOM, CARD, CARD_HI, ACCENT, ACCENT2, TEXT, TEXT_DIM, WARN;

    private Controller ctl;
    private RadioCore core;
    private Store store;

    private TextView freqText, unitText, nameText, rtText, bandBadge, rdsBadge, statusText;
    private LinearLayout altRow, listBar, grid, nowCard;
    private TextView scanBtn;
    private boolean renderPending;
    private MainScreen skin;
    private boolean builtNight;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        startForegroundService(new Intent(this, RadioService.class));
        core = RadioCore.get();
        core.connect();
        ctl = Controller.get(this);
        store = ctl.store;
        applyTheme();
        buildUi();
        render();
        if (store.loadProblem != null) { toastDialog(store.loadProblem); store.loadProblem = null; }
        if (store.stations.isEmpty()) welcome();
        else askLocation();
    }

    /** Location is asked for with one sentence saying what it is for. */
    private void askLocation() {
        if (LocationTracker.permitted(this)) { LocationTracker.get().start(this); return; }
        new AlertDialog.Builder(this)
                .setTitle("מיקום")
                .setMessage("המיקום משמש רק כדי לבחור בכל מקום את התדר שנקלט הכי טוב. הוא לא נשלח לשום מקום.")
                .setPositiveButton("אישור", (d, w) -> requestPermissions(new String[]{
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION}, 1))
                .setNegativeButton("לא עכשיו", null)
                .show();
    }

    /** First start (no stations yet): three big ways to begin. */
    private void welcome() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        final AlertDialog[] dlg = new AlertDialog[1];
        String[][] opts = {
                {"ייבא את התחנות מהרדיו המקורי", "התחנות השמורות ברדיו נכנסות כרשימה"},
                {"סרוק עכשיו", "בערך דקה; התוצאה נשמרת כרשימה"},
                {"שחזר מגיבוי", "מקובץ שנשמר קודם"}};
        for (int i = 0; i < opts.length; i++) {
            final int k = i;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(dp(24), 0, dp(24), 0);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(16));
            bg.setColor(i == 0 ? (ACCENT & 0x00FFFFFF) | 0x33000000 : 0x14FFFFFF);
            if (i == 0) bg.setStroke(dp(2), ACCENT);
            b.setBackground(bg);
            b.addView(text(opts[i][0], 22, TEXT, true));
            b.addView(text(opts[i][1], 16, TEXT_DIM, false));
            b.setOnClickListener(v -> {
                dlg[0].dismiss();
                if (k == 0) ctl.importRadioList(() -> {
                    render();
                    toastDialog(store.stations.isEmpty() ? "לא נמצאו תחנות שמורות ברדיו. אפשר לסרוק." : "יובאו " + store.active().size() + " תחנות.");
                    askLocation();
                });
                else if (k == 1) { ctl.startScan(); askLocation(); }
                else startRestore();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(110));
            lp.bottomMargin = dp(12);
            box.addView(b, lp);
        }
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle("ברוך הבא. איך להתחיל?")
                .setView(box)
                .setNegativeButton("אחר כך", (d, w) -> askLocation())
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        LocationTracker.get().start(this);
    }

    private void applyTheme() {
        T = Theme.resolve(store);
        builtNight = Theme.isNight(store);
        BG_BOTTOM = T.background[T.background.length - 1];
        CARD = T.card;
        CARD_HI = T.cardHi;
        ACCENT = T.accent;
        ACCENT2 = T.accent2;
        TEXT = T.text;
        TEXT_DIM = T.dim;
        WARN = T.warn;
    }

    private void switchTheme(String id) {
        store.theme = id;
        store.save();
        rebuild();
    }

    /** Rebuilds the whole screen (theme, day/night or button count changed). */
    void rebuild() {
        if (skin != null) skin.setActive(false);
        applyTheme();
        buildUi();
        render();
        if (skin != null) skin.setActive(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ctl.addUi(this);
        core.setForeground(true);
        core.takeAudio();
        if (builtNight != Theme.isNight(store)) rebuild();
        render();
        if (skin != null) skin.setActive(true);
    }

    @Override
    protected void onPause() {
        if (skin != null) { skin.setActive(false); skin.leave(); }
        ctl.removeUi(this);
        core.setForeground(false);
        store.saveNow();
        super.onPause();
    }

    /** Back on the main screen closes the radio, as in the stock app. Home keeps it playing. */
    @Override
    public void onBackPressed() {
        if (store.backKeepsPlaying) { moveTaskToBack(true); return; }
        core.radioOff();
        finish();
    }

    @Override public void onStateChanged() { scheduleRender(); }

    @Override public void onStatus(String text) { scheduleRender(); }

    private void scheduleRender() {
        if (renderPending) return;
        renderPending = true;
        getWindow().getDecorView().postDelayed(() -> { renderPending = false; render(); }, 120);
    }

    // =============================================================
    // layout
    // =============================================================

    private void buildUi() {
        // The final-spec main screen, the same layout in every theme.
        if (true) {
            skin = new MainScreen(this, ctl, T);
            setContentView(skin.build());
            freqText = null;
            return;
        }
        skin = null;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, T.background));
        root.setPadding(dp(14), dp(10), dp(14), dp(10));

        // ---- top: preset lists ----
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        listBar = new LinearLayout(this);
        hs.addView(listBar);
        top.addView(hs, new LinearLayout.LayoutParams(0, -2, 1f));
        statusText = text("", 15, WARN, false);
        top.addView(statusText);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(52)));

        // ---- middle ----
        LinearLayout mid = new LinearLayout(this);
        mid.setPadding(0, dp(8), 0, dp(8));
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));

        // now playing card
        LinearLayout now = new LinearLayout(this);
        now.setOrientation(LinearLayout.VERTICAL);
        now.setGravity(Gravity.CENTER_HORIZONTAL);
        now.setPadding(dp(16), dp(12), dp(16), dp(12));
        now.setBackground(round(CARD, dp(T.radius), 0));
        nowCard = now;
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -1, 1.05f);
        nlp.setMarginEnd(dp(12));
        mid.addView(now, nlp);

        LinearLayout badges = new LinearLayout(this);
        badges.setGravity(Gravity.CENTER);
        bandBadge = badge("FM", ACCENT);
        rdsBadge = badge("RDS", ACCENT2);
        badges.addView(bandBadge);
        badges.addView(space(dp(8)));
        badges.addView(rdsBadge);
        now.addView(badges);

        LinearLayout freqRow = new LinearLayout(this);
        freqRow.setGravity(Gravity.CENTER | Gravity.BOTTOM);
        freqRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        freqText = text("---", T.freqSize, TEXT, false);
        freqText.setTypeface(T.freqFace);
        unitText = text("MHz", 20, TEXT_DIM, false);
        unitText.setPadding(dp(6), 0, 0, dp(T.freqSize / 5));
        freqRow.addView(freqText);
        freqRow.addView(unitText);

        nameText = text("", T.nameSize, ACCENT, false);
        nameText.setTypeface(T.nameFace);
        nameText.setSingleLine(true);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (T.nameFirst) {
            now.addView(nameText);
            now.addView(freqRow);
        } else {
            now.addView(freqRow);
            now.addView(nameText);
        }

        rtText = text("", 14, TEXT_DIM, false);
        rtText.setSingleLine(true);
        rtText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        now.addView(rtText);

        altRow = new LinearLayout(this);
        altRow.setGravity(Gravity.CENTER);
        altRow.setPadding(0, dp(6), 0, dp(6));
        now.addView(altRow, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout ctrl = new LinearLayout(this);
        ctrl.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ctrl.setGravity(Gravity.CENTER);
        ctrl.addView(roundBtn("⏮", () -> core.seek(false)));
        ctrl.addView(roundBtn("◀", () -> ctl.stepTenth(false)));
        ctrl.addView(roundBtn("▶", () -> ctl.stepTenth(true)));
        ctrl.addView(roundBtn("⏭", () -> core.seek(true)));
        now.addView(ctrl);

        LinearLayout ctrl2 = new LinearLayout(this);
        ctrl2.setGravity(Gravity.CENTER);
        ctrl2.setPadding(0, dp(8), 0, 0);
        ctrl2.addView(pill("בנד", () -> core.setBand((core.band + 1) % 3)));
        ctrl2.addView(space(dp(10)));
        ctrl2.addView(pill("הקלד תדר", this::askFrequency));
        now.addView(ctrl2);

        // preset grid
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(grid, new LinearLayout.LayoutParams(0, -1, 1.45f));

        // ---- bottom bar ----
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        scanBtn = pill("סריקה חכמה", () -> {
            confirmScan();
            render();
        });
        bottom.addView(scanBtn);
        bottom.addView(space(dp(10)));
        bottom.addView(pill("כל התחנות", this::showDirectory));
        bottom.addView(space(dp(10)));
        bottom.addView(pill("הגדרות", this::showSettings));
        bottom.addView(space(dp(10)));
        bottom.addView(pill("עוד…", this::moreMenu));
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(56)));

        setContentView(root);
    }

    // =============================================================
    // render
    // =============================================================

    private void render() {
        if (ctl.scanResult != null && !ctl.scanning && scanDialog == null) offerScanList();
        if (skin != null) { skin.render(); return; }
        if (freqText == null) return;
        Store.Station cur = ctl.currentStation();

        freqText.setText(RadioCore.formatFreq(core.freq));
        unitText.setText(core.freq > 0 ? RadioCore.unit(core.freq) : "");
        bandBadge.setText(core.band == 2 ? "AM" : "FM" + (core.band + 1));
        rdsBadge.setVisibility(core.pi != 0 || !core.ps.isEmpty() ? View.VISIBLE : View.INVISIBLE);

        String name = cur != null ? cur.label() : core.ps;
        if (!core.connected) {
            name = "אין חיבור לרדיו";
            nameText.setTextColor(WARN);
        } else {
            nameText.setTextColor(ACCENT);
        }
        nameText.setText(name);
        rtText.setText(core.rt);
        if (T.posterCards && cur != null) {
            int c = cur.colorValue();
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Theme.shade(c, 0.55f), CARD, CARD});
            g.setCornerRadius(dp(T.radius));
            nowCard.setBackground(g);
            if (core.connected) nameText.setTextColor(TEXT);
        } else {
            nowCard.setBackground(round(CARD, dp(T.radius), 0));
        }

        // alternative frequencies of the current station
        altRow.removeAllViews();
        if (cur != null && cur.freqs.size() > 1) {
            TextView lbl = text("תדרים: ", 15, TEXT_DIM, false);
            altRow.addView(lbl);
            for (Store.Freq f : cur.ranked()) {
                final int raw = f.raw;
                boolean on = raw == core.freq;
                TextView chip = text(RadioCore.formatFreq(raw), 16, on ? BG_BOTTOM : TEXT, on);
                chip.setPadding(dp(12), dp(4), dp(12), dp(4));
                chip.setBackground(round(on ? ACCENT2 : CARD_HI, dp(14), 0));
                chip.setOnClickListener(v -> ctl.tuneTo(raw, null));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.setMarginStart(dp(6));
                altRow.addView(chip, lp);
            }
        }

        // status
        statusText.setText(ctl.status);
        scanBtn.setText(ctl.scanning ? "עצור סריקה" : "סריקה חכמה");

        renderLists();
        renderGrid(cur);
    }

    private void renderLists() {
        listBar.removeAllViews();
        for (int i = 0; i < store.lists.size(); i++) {
            final int idx = i;
            boolean on = i == store.activeList;
            TextView chip = text(store.lists.get(i).name, 18, on ? BG_BOTTOM : TEXT, on);
            chip.setPadding(dp(18), dp(6), dp(18), dp(6));
            chip.setBackground(round(on ? ACCENT : CARD, dp(18), 0));
            chip.setOnClickListener(v -> { store.activeList = idx; store.save(); render(); });
            chip.setOnLongClickListener(v -> { listMenu(idx); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(dp(8));
            listBar.addView(chip, lp);
        }
        TextView add = text("+ רשימה חדשה", 16, ACCENT, false);
        add.setPadding(dp(14), dp(6), dp(14), dp(6));
        add.setBackground(round(Color.TRANSPARENT, dp(18), ACCENT));
        add.setOnClickListener(v -> addList());
        listBar.addView(add);
    }

    private AlertDialog scanDialog;

    /** After a scan: offer to keep everything it found as a new list. */
    private void offerScanList() {
        final List<String> found = ctl.scanResult;
        if (found.isEmpty()) { ctl.scanResult = null; return; }
        final EditText e = new EditText(this);
        e.setText("סריקה " + new java.text.SimpleDateFormat("d.M", java.util.Locale.US).format(new java.util.Date()));
        e.setSelectAllOnFocus(true);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        String more = "";
        scanDialog = new AlertDialog.Builder(this)
                .setTitle("נמצאו " + found.size() + " תחנות")
                .setMessage("לשמור את כולן כרשימה חדשה? הרשימות הקיימות לא ישתנו." + more
                        + " שמות התחנות יתמלאו לבד כשתשמע אותן.")
                .setView(f)
                .setPositiveButton("שמור כרשימה חדשה", (d, w) -> {
                    String name = e.getText().toString().trim();
                    ctl.saveScanAsLists(name.isEmpty() ? "סריקה" : name);
                    render();
                })
                .setNeutralButton("שמור כרשימה של האזור הזה", (d, w) -> {
                    String name = e.getText().toString().trim();
                    ctl.saveScanAsLists(name.isEmpty() ? "סריקה" : name);
                    String here = LocationTracker.get().area();
                    if (here != null) {
                        for (Store.PresetList o : store.lists) if (here.equals(o.area)) o.area = "";
                        store.active().area = here;
                        store.save();
                    }
                    render();
                })
                .setNegativeButton("לא עכשיו", (d, w) -> ctl.scanResult = null)
                .setOnCancelListener(d -> ctl.scanResult = null)
                .setOnDismissListener(d -> scanDialog = null)
                .show();
    }

    void addList() {
        askText("שם הרשימה החדשה", "רשימה " + (store.lists.size() + 1), s -> {
            Store.PresetList l = new Store.PresetList(s);
            store.lists.add(l);
            store.activeList = store.lists.size() - 1;
            store.save();
            render();
        });
    }

    private void renderGrid(Store.Station cur) {
        grid.removeAllViews();
        Store.PresetList list = store.active();
        int n = store.slotCount;
        int rows = n == 6 ? 2 : 3, cols = n / rows;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < cols; c++) {
                final int slot = r * cols + c;
                String id = list.get(slot);
                Store.Station st = id == null ? null : store.stations.get(id);
                boolean playing = st != null && cur != null && st.id.equals(cur.id);
                row.addView(slotView(slot, st, playing), cellParams());
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
    }

    private View slotView(final int slot, final Store.Station st, boolean playing) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(6), dp(4), dp(6), dp(4));
        boolean poster = T.posterCards && st != null;
        if (poster) {
            int c = st.colorValue();
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{c, Theme.shade(c, 0.45f), Theme.shade(c, 0.18f)});
            g.setCornerRadius(dp(T.radius - 4));
            if (playing) g.setStroke(dp(3), Color.WHITE);
            v.setBackground(g);
        } else if (st == null && T.posterCards) {
            v.setBackground(round(Color.TRANSPARENT, dp(T.radius - 4), Color.argb(90, 255, 255, 255)));
        } else {
            v.setBackground(round(playing ? CARD_HI : CARD, dp(T.radius - 2), playing ? ACCENT2 : 0));
        }

        int sub = poster ? Color.argb(200, 255, 255, 255) : TEXT_DIM;
        TextView num = text(String.valueOf(slot + 1), 12, sub, false);
        v.addView(num);
        if (st == null) {
            v.addView(text("+", 26, TEXT_DIM, false));
        } else {
            TextView name = text(st.label(), poster ? 22 : 19, poster ? Color.WHITE : playing ? ACCENT2 : TEXT, true);
            if (poster) {
                name.setTypeface(T.nameFace);
                name.setShadowLayer(dp(4), 0, dp(1), Color.argb(120, 0, 0, 0));
            }
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            v.addView(name);
            String f = RadioCore.formatFreq(st.bestFreq());
            if (st.freqs.size() > 1) f += "  •  " + st.freqs.size() + " תדרים";
            v.addView(text(f, 13, sub, false));
        }
        v.setOnClickListener(x -> {
            if (st != null) ctl.playSlot(slot);
            else slotMenu(slot, null);
        });
        v.setOnLongClickListener(x -> { slotMenu(slot, st); return true; });
        return v;
    }

    private LinearLayout.LayoutParams cellParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    // =============================================================
    // dialogs
    // =============================================================

    void slotMenu(final int slot, final Store.Station st) {
        List<String> items = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        if (core.freq > 0) {
            items.add("שמור כאן את מה שמתנגן עכשיו (" + RadioCore.formatFreq(core.freq) + ")");
            acts.add(() -> { ctl.saveCurrentTo(slot); render(); });
        }
        items.add("בחר תחנה מהרשימה המלאה");
        acts.add(() -> pickStation(s -> {
            store.active().set(slot, s.id);
            store.save();
            render();
        }));
        if (st != null) {
            items.add("שנה שם");
            acts.add(() -> askText("שם התחנה", st.label(), s -> { st.customName = s; store.save(); render(); }));
            items.add("נקה את הכפתור");
            acts.add(() -> withUndo("הכפתור נוקה", () -> store.active().set(slot, null)));
        }
        new AlertDialog.Builder(this)
                .setTitle("כפתור " + (slot + 1))
                .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .show();
    }

    void listMenu(final int idx) {
        final Store.PresetList l = store.lists.get(idx);
        final String here = LocationTracker.get().area();
        final String areaItem = !l.area.isEmpty() ? "להפסיק להפעיל לבד לפי אזור"
                : (here != null ? "להפעיל לבד כשאני באזור הזה" : "הפעלה לפי אזור (צריך מיקום)");
        String[] items = store.lists.size() > 1
                ? new String[]{"שנה שם", "שכפל", areaItem, "מחק"} : new String[]{"שנה שם", "שכפל", areaItem};
        new AlertDialog.Builder(this)
                .setTitle(l.name)
                .setItems(items, (d, w) -> {
                    if (w == 2) {
                        if (!l.area.isEmpty()) { l.area = ""; toastDialog("הרשימה לא תופעל יותר לבד."); }
                        else if (here != null) {
                            for (Store.PresetList o : store.lists) if (here.equals(o.area)) o.area = "";
                            l.area = here;
                            toastDialog("כשתגיע לאזור הזה (כ־10 ק״מ סביב המקום הנוכחי), הרשימה \"" + l.name + "\" תופעל לבד. כשתצא ממנו, תחזור הרשימה הקודמת.");
                        } else toastDialog("עדיין אין מיקום. נסה שוב כשה־GPS יקלוט.");
                        store.save();
                        return;
                    }
                    if (w == 3) w = 2; // "מחק" moved one down
                    if (w == 0) askText("שם הרשימה", l.name, s -> { l.name = s; store.save(); render(); });
                    else if (w == 1) {
                        Store.PresetList c = new Store.PresetList(l.name + " (עותק)");
                        c.slots.addAll(l.slots);
                        store.lists.add(c);
                        store.activeList = store.lists.size() - 1;
                        store.save();
                        render();
                    } else {
                        new AlertDialog.Builder(this)
                                .setMessage("למחוק את הרשימה \"" + l.name + "\"?")
                                .setPositiveButton("מחק", (d2, w2) -> withUndo("הרשימה נמחקה", () -> {
                                    store.lists.remove(idx);
                                    store.activeList = 0;
                                }))
                                .setNegativeButton("ביטול", null)
                                .show();
                    }
                })
                .show();
    }

    interface StationPick { void picked(Store.Station s); }

    private void pickStation(final StationPick cb) {
        final List<Store.Station> all = store.sortedStations();
        if (all.isEmpty()) {
            toastDialog("עדיין אין תחנות. הפעל \"סריקה חכמה\" או האזן לתחנות כדי שיתווספו אוטומטית.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("בחר תחנה")
                .setItems(describe(all), (d, w) -> cb.picked(all.get(w)))
                .show();
    }

    private String[] describe(List<Store.Station> all) {
        String[] names = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            Store.Station s = all.get(i);
            StringBuilder sb = new StringBuilder(s.label()).append("   —   ");
            List<Store.Freq> r = s.ranked();
            for (int j = 0; j < r.size(); j++) {
                if (j > 0) sb.append(" · ");
                sb.append(RadioCore.formatFreq(r.get(j).raw));
            }
            names[i] = sb.toString();
        }
        return names;
    }

    private boolean sortByFreq = false;

    void showDirectory() {
        final List<Store.Station> all = store.sortedStations();
        if (sortByFreq) java.util.Collections.sort(all, (x, y) -> Integer.compare(x.bestFreq(), y.bestFreq()));
        if (all.isEmpty()) {
            toastDialog("עדיין אין תחנות. הפעל \"סריקה חכמה\" או האזן לתחנות כדי שיתווספו אוטומטית.");
            return;
        }
        // Tap a row: it plays, the window stays open. "⋮" at the row's end: everything else.
        final android.widget.ListView lv = new android.widget.ListView(this);
        final float dp = getResources().getDisplayMetrics().density;
        final android.widget.BaseAdapter ad = new android.widget.BaseAdapter() {
            @Override public int getCount() { return all.size(); }
            @Override public Object getItem(int i) { return all.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                final Store.Station st = all.get(i);
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight((int) (64 * dp));
                TextView t = new TextView(MainActivity.this);
                t.setText(describe(java.util.Collections.singletonList(st))[0]);
                t.setTextSize(19);
                t.setPadding((int) (20 * dp), (int) (8 * dp), (int) (8 * dp), (int) (8 * dp));
                Store.Station cur = ctl.currentStation();
                boolean playing = cur != null && cur.id.equals(st.id);
                t.setTextColor(playing ? 0xFF35E0FF : 0xFFEEEEEE);
                t.setTypeface(null, playing ? Typeface.BOLD : Typeface.NORMAL);
                row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView more = new TextView(MainActivity.this);
                more.setText("⋮");
                more.setTextSize(28);
                more.setTextColor(0xFFCCCCCC);
                more.setGravity(Gravity.CENTER);
                more.setOnClickListener(v -> stationMenu(st, () -> {
                    if (!store.stations.containsKey(st.id)) all.remove(st);
                    notifyDataSetChanged();
                }));
                row.addView(more, new LinearLayout.LayoutParams((int) (72 * dp), (int) (64 * dp)));
                return row;
            }
        };
        lv.setAdapter(ad);
        lv.setOnItemClickListener((p, v, i, id) -> {
            ctl.play(all.get(i));
            lv.postDelayed(ad::notifyDataSetChanged, 1500);
        });
        new AlertDialog.Builder(this)
                .setTitle("כל התחנות (" + all.size() + ")")
                .setView(lv)
                .setNeutralButton(sortByFreq ? "מיון לפי שם" : "מיון לפי תדר", (d, w) -> {
                    sortByFreq = !sortByFreq;
                    showDirectory();
                })
                .setNegativeButton("סגור", null)
                .show();
    }

    void stationMenu(final Store.Station st) { stationMenu(st, null); }

    void stationMenu(final Store.Station st, final Runnable after) {
        String title = st.label();
        if (!st.aliases.isEmpty()) title += "  (גם: " + android.text.TextUtils.join(", ", st.aliases) + ")";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(new String[]{"הוסף לרשימה הנוכחית", "שנה שם", "מחק תחנה",
                        "צבע", "מזג עם תחנה אחרת (אותה תחנה בשני שמות)", "הפרד תדר לתחנה נפרדת"}, (d, w0) -> {
                    int w = w0 + 1;
                    if (w == 1) {
                        Store.PresetList l = store.active();
                        l.set(l.firstEmpty(), st.id);
                        store.save();
                        render();
                        toastDialog("נוספה לרשימה \"" + l.name + "\".");
                    } else if (w == 2) {
                        askText("שם התחנה", st.label(), s -> { st.customName = s; store.save(); render(); if (after != null) after.run(); });
                    } else if (w == 3) {
                        new AlertDialog.Builder(this)
                                .setMessage("למחוק את התחנה \"" + st.label() + "\"?")
                                .setPositiveButton("מחק", (d2, w2) -> { withUndo("התחנה נמחקה", () -> store.deleteStation(st.id)); if (after != null) after.run(); })
                                .setNegativeButton("ביטול", null)
                                .show();
                    } else if (w == 4) {
                        pickColor(st);
                    } else if (w == 5) {
                        mergeInto(st);
                    } else {
                        splitFreq(st);
                    }
                })
                .show();
    }

    private void pickColor(final Store.Station st) {
        String[] names = {"אוטומטי", "תכלת", "כתום", "ורוד", "סגול", "ירוק", "כחול", "אדום-כתום", "צהוב"};
        new AlertDialog.Builder(this)
                .setTitle("צבע ל" + st.label())
                .setItems(names, (d, w) -> {
                    st.color = w == 0 ? 0 : Store.PALETTE[w - 1];
                    store.save();
                    render();
                })
                .show();
    }

    private void mergeInto(final Store.Station st) {
        final List<Store.Station> others = store.sortedStations();
        others.remove(st);
        if (others.isEmpty()) { toastDialog("אין תחנות אחרות למזג."); return; }
        new AlertDialog.Builder(this)
                .setTitle("איזו תחנה היא בעצם " + st.label() + "?")
                .setItems(describe(others), (d, w) -> {
                    Store.Station o = others.get(w);
                    withUndo("מוזגו", () -> store.merge(st, o));
                    toastDialog("\"" + o.label() + "\" צורפה ל\"" + st.label() + "\". עכשיו יש לה " + st.freqs.size() + " תדרים.");
                    render();
                })
                .show();
    }

    private void splitFreq(final Store.Station st) {
        if (st.freqs.size() < 2) { toastDialog("לתחנה הזו יש תדר אחד בלבד."); return; }
        final List<Store.Freq> fs = st.ranked();
        String[] items = new String[fs.size()];
        for (int i = 0; i < fs.size(); i++) items[i] = RadioCore.formatFreq(fs.get(i).raw);
        new AlertDialog.Builder(this)
                .setTitle("איזה תדר לא שייך ל" + st.label() + "?")
                .setItems(items, (d, w) -> {
                    withUndo("התדר הופרד", () -> store.split(st, fs.get(w).raw));
                    render();
                })
                .show();
    }

    /** One settings page in sections (final spec): reception, display, control, data, advanced. */
    void showSettings() {
        new SettingsScreen(this, ctl, T).show();
    }

    void oldSettings() {
        String[] sections = {"קליטה", "תצוגה", "שליטה", "נתונים", "מתקדם"};
        new AlertDialog.Builder(this)
                .setTitle("הגדרות")
                .setItems(sections, (d, w) -> {
                    if (w == 0) receptionSettings();
                    else if (w == 1) displaySettings();
                    else if (w == 2) controlSettings();
                    else if (w == 3) dataSettings();
                    else moreMenu();
                })
                .setPositiveButton("סגור", null)
                .show();
    }

    private void receptionSettings() {
        String[] items = {
                "AF של הרדיו: מעבר אוטומטי לתדר חלופי של אותה תחנה",
                "REG: להישאר בגרסה האזורית של התחנה",
                "LOC: קליטה של תחנות חזקות בלבד",
                "בחירת תדר חכמה: מעבר לתדר חזק יותר של אותה תחנה (ניסיוני)"
        };
        boolean[] checked = {core.afOn(), core.regOn(), (core.statusFlags & 0x08) != 0, store.autoFollow};
        new AlertDialog.Builder(this)
                .setTitle("קליטה   ·   מיקום: " + LocationTracker.get().status)
                .setMultiChoiceItems(items, checked, (d, w, on) -> {
                    if (w == 0) ctl.setAfWanted(on);
                    else if (w == 1) core.setReg(on);
                    else if (w == 2) core.write(RadioCore.MSG_STATUS, 4, on ? 1 : 0);
                    else { store.autoFollow = on; store.save(); }
                })
                .setPositiveButton("סגור", null)
                .show();
    }

    private void displaySettings() {
        String[] dn = {"אוטומטי לפי השעה", "יום", "לילה"};
        String[] items = {
                "ערכת נושא: " + T.title,
                "יום / לילה: " + dn[store.dayNight],
                "אנימציות: " + (store.animations ? "פועלות" : "כבויות")
        };
        new AlertDialog.Builder(this)
                .setTitle("תצוגה")
                .setItems(items, (d, w) -> {
                    if (w == 0) chooseTheme();
                    else if (w == 1) new AlertDialog.Builder(this).setTitle("יום / לילה")
                            .setItems(dn, (d2, w2) -> { store.dayNight = w2; store.save(); rebuild(); }).show();
                    else { store.animations = !store.animations; store.save(); rebuild(); }
                })
                .setPositiveButton("סגור", null)
                .show();
    }

    private void controlSettings() {
        String[] items = {
                "מקשי ההגה: הבא/הקודם עוברים בין הכפתורים ברשימה",
                "בהדלקה: להפעיל את הרדיו ולחזור לתחנה האחרונה",
                "להציג את התחנה בבקרי המדיה של המערכת (ניסיוני)"
        };
        boolean[] checked = {store.wheelControl, store.autoResume, store.mediaSession};
        new AlertDialog.Builder(this)
                .setTitle("שליטה")
                .setMultiChoiceItems(items, checked, (d, w, on) -> {
                    if (w == 0) store.wheelControl = on;
                    else if (w == 1) store.autoResume = on;
                    else store.mediaSession = on;
                    store.save();
                })
                .setNeutralButton("מיפוי מקשי ההגה…", (d, w) -> startActivity(new Intent(this, KeysActivity.class)))
                .setPositiveButton("סגור", null)
                .show();
    }

    private void dataSettings() {
        String[] items = {"גיבוי התחנות והרשימות לקובץ", "שחזור מקובץ גיבוי", "מחק את כל התחנות שנלמדו"};
        new AlertDialog.Builder(this)
                .setTitle("נתונים")
                .setItems(items, (d, w) -> {
                    if (w == 0) doBackup();
                    else if (w == 1) startRestore();
                    else confirmDeleteAll();
                })
                .setPositiveButton("סגור", null)
                .show();
    }

    private void moreSettings() {
        String themeName = T.title;
        String[] dn = {"אוטומטי לפי השעה", "יום", "לילה"};
        String[] items = {
                "ערכת נושא: " + themeName,
                "יום / לילה: " + dn[store.dayNight],
                "מספר כפתורים: " + store.slotCount,
                "אנימציות: " + (store.animations ? "פועלות" : "כבויות"),
                "מקשי ההגה",
                "גיבוי התחנות והרשימות לקובץ",
                "שחזור מקובץ גיבוי",
                "מחק את כל התחנות שנלמדו"
        };
        new AlertDialog.Builder(this)
                .setTitle("עוד הגדרות")
                .setItems(items, (d, w) -> {
                    if (w == 0) chooseTheme();
                    else if (w == 1) new AlertDialog.Builder(this).setTitle("יום / לילה")
                            .setItems(dn, (d2, w2) -> { store.dayNight = w2; store.save(); rebuild(); }).show();
                    else if (w == 2) new AlertDialog.Builder(this).setTitle("מספר כפתורים")
                            .setItems(new String[]{"6", "9", "12"}, (d2, w2) -> {
                                store.slotCount = 6 + 3 * w2;
                                store.save();
                                rebuild();
                            }).show();
                    else if (w == 3) { store.animations = !store.animations; store.save(); if (skin != null) skin.setActive(true); }
                    else if (w == 4) startActivity(new Intent(this, KeysActivity.class));
                    else if (w == 5) doBackup();
                    else if (w == 6) startRestore();
                    else confirmDeleteAll();
                })
                .setPositiveButton("סגור", null)
                .show();
    }

    void chooseTheme() {
        String[] names = new String[Theme.ALL.length];
        for (int i = 0; i < names.length; i++) names[i] = Theme.ALL[i].title;
        new AlertDialog.Builder(this)
                .setTitle("ערכת נושא")
                .setItems(names, (d, w) -> switchTheme(Theme.ALL[w].id))
                .show();
    }

    void doBackup() {
        try {
            toastDialog("הגיבוי נשמר בקובץ:\n" + LogExport.backup(this));
        } catch (Exception e) {
            toastDialog("הגיבוי נכשל: " + e);
        }
    }

    void startRestore() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_RESTORE);
        } catch (Exception e) {
            toastDialog("אין במכשיר חלון לבחירת קבצים: " + e);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_RESTORE || res != RESULT_OK || data == null || data.getData() == null) return;
        final String json;
        try {
            json = LogExport.read(this, data.getData());
        } catch (Exception e) {
            toastDialog("לא הצלחתי לקרוא את הקובץ: " + e);
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("לשחזר מהגיבוי? כל התחנות, הרשימות וההגדרות הנוכחיות יוחלפו.")
                .setPositiveButton("שחזר", (d, w) -> {
                    try {
                        store.restore(json);
                        rebuild();
                        toastDialog("השחזור הושלם: " + store.stations.size() + " תחנות, " + store.lists.size() + " רשימות.");
                    } catch (Exception e) {
                        toastDialog("הקובץ אינו גיבוי תקין: " + e);
                    }
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    void confirmDeleteAll() {
        new AlertDialog.Builder(this)
                .setMessage("למחוק את כל התחנות? הרשימות יתרוקנו. כדאי לגבות קודם.")
                .setPositiveButton("מחק", (d2, w2) -> {
                    withUndo("כל התחנות נמחקו", () -> {
                        for (String id : new ArrayList<>(store.stations.keySet())) store.deleteStation(id);
                    });
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    void showLog() {
        ScrollView sv = new ScrollView(this);
        TextView t = text(core.getLog(), 12, Color.rgb(170, 230, 170), false);
        t.setGravity(Gravity.START);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setTextIsSelectable(true);
        t.setPadding(dp(12), dp(12), dp(12), dp(12));
        sv.addView(t);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this).setTitle("יומן תקשורת עם הרדיו").setView(sv)
                .setNeutralButton("שמור לקובץ", (d, w) -> exportLog())
                .setPositiveButton("סגור", null).show();
    }

    private void exportLog() {
        Diagnostics last = DiagActivity.diag;
        try {
            String where = LogExport.save(this, last != null && last.startedAt > 0 ? last.report() : null);
            toastDialog("היומן נשמר בקובץ:\n" + where);
        } catch (Exception e) {
            toastDialog("שמירת היומן נכשלה: " + e);
        }
    }

    void askFrequency() {
        askText("הקלד תדר (למשל 102.3)", "", s -> {
            try {
                double v = Double.parseDouble(s.trim());
                int raw = v < 200 ? (int) Math.round(v * 100) : (int) Math.round(v);
                core.takeAudio();
                ctl.tuneTo(raw, ok -> { if (!ok) toastDialog("לא הצלחתי להגיע לתדר " + s); });
            } catch (NumberFormatException e) {
                toastDialog("תדר לא תקין");
            }
        });
    }

    interface TextCb { void ok(String s); }

    // =============================================================
    // guide and updates
    // =============================================================

    void moreMenu() {
        String[] items = {"הקלד תדר", "אבחון הרדיו", "יומן תקשורת", "מדריך קצר", "בדוק אם יש גרסה חדשה"};
        // "מתקדם" in settings
        new AlertDialog.Builder(this)
                .setItems(items, (d, w) -> {
                    if (w == 0) askFrequency();
                    else if (w == 1) startActivity(new Intent(this, DiagActivity.class));
                    else if (w == 2) showLog();
                    else if (w == 3) showGuide();
                    else checkUpdate();
                })
                .show();
    }

    void showGuide() {
        String g = "מדריך קצר\n\n"
                + "• פס התדרים למעלה: גוררים כדי לכוון. הנקודות מסמנות תחנות מוכרות.\n\n"
                + "• החצים בצדדים: לחיצה קצרה מזיזה 0.1, לחיצה ארוכה מחפשת את התחנה הבאה.\n\n"
                + "• נגיעה בתדר שמתחת לשם התחנה: הקלדת תדר.\n\n"
                + "• התג \"עוד תדר\": עובר לתדר אחר של אותה תחנה. AF ו-LOC: נגיעה מדליקה או מכבה.\n\n"
                + "• רשימות: נגיעה מחליפה רשימה, לחיצה ארוכה משנה שם / משכפלת / מוחקת, \"+ רשימה\" מוסיף.\n\n"
                + "• כפתורי התחנות: לחיצה מנגנת, לחיצה ארוכה שומרת כאן את מה שמתנגן. "
                + "לחיצה ארוכה על הכפתור של התחנה שמתנגנת עכשיו: שינוי שם, ניקוי, בחירה מהרשימה. "
                + "החלקה הצידה או הנקודות: עוד עמודים.\n\n"
                + "• למטה: כל התחנות · סריקה · בנד · אקולייזר · הגדרות.\n\n"
                + "• אם משהו לא עובד: הגדרות ← מתקדם ← אבחון הרדיו ← שמור יומן לקובץ, ושלח את הקובץ מהתיקייה Download/TwRadio.";
        ScrollView sv = new ScrollView(this);
        TextView t = text(g, 17, Color.WHITE, false);
        t.setGravity(Gravity.START);
        t.setPadding(dp(20), dp(16), dp(20), dp(16));
        t.setLineSpacing(0, 1.15f);
        sv.addView(t);
        new AlertDialog.Builder(this).setView(sv).setPositiveButton("סגור", null).show();
    }

    static final String APK_URL = "https://github.com/dani860/tw-radio/releases/download/latest/TwRadio.apk";
    private static final String VERSION_URL = "https://raw.githubusercontent.com/dani860/tw-radio/main/app/build.gradle";

    /** Compares this version with the newest one on GitHub and offers the download link. */
    void checkUpdate() {
        final int mine;
        int v = 0;
        try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception ignored) { }
        mine = v;
        toastDialog("בודק אם יש גרסה חדשה…");
        new Thread(() -> {
            String result;
            int latest = -1;
            String name = "";
            try {
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(VERSION_URL).openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(8000);
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(con.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("versionCode")) latest = Integer.parseInt(line.replaceAll("[^0-9]", ""));
                    if (line.startsWith("versionName")) name = line.replaceAll(".*\"(.*)\".*", "$1");
                }
                r.close();
                result = null;
            } catch (Exception e) {
                result = "לא הצלחתי לבדוק (אין אינטרנט?): " + e.getMessage();
            }
            final String err = result;
            final int newest = latest;
            final String newestName = name;
            runOnUiThread(() -> {
                if (err != null) { toastDialog(err); return; }
                if (newest <= mine) { toastDialog("יש לך את הגרסה האחרונה."); return; }
                new AlertDialog.Builder(this)
                        .setMessage("יש גרסה חדשה: " + newestName + ". להוריד אותה עכשיו?\n"
                                + "(אם הבנייה שלה עוד רצה, ייתכן שיורד הקובץ הקודם – נסה שוב בעוד כמה דקות.)")
                        .setPositiveButton("הורד", (d, w) -> {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(APK_URL)));
                            } catch (Exception e) {
                                toastDialog("אין דפדפן במכשיר. הקישור:\n" + APK_URL);
                            }
                        })
                        .setNegativeButton("לא עכשיו", null)
                        .show();
            });
        }).start();
    }

    private void askText(String title, String initial, final TextCb cb) {
        final EditText e = new EditText(this);
        e.setText(initial);
        e.setSelectAllOnFocus(true);
        if (title.startsWith("הקלד תדר"))
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle(title).setView(f)
                .setPositiveButton("אישור", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (!s.isEmpty()) cb.ok(s);
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    void toastDialog(String msg) {
        new AlertDialog.Builder(this).setMessage(msg).setPositiveButton("אישור", null).show();
    }

    // =============================================================
    // view helpers
    // =============================================================

    // ---------------- undo ----------------
    private android.widget.PopupWindow undoBar;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * Runs a change that loses something (replace, clear, delete, merge) and shows a bar
     * "… · בטל" for 6 seconds; "בטל" puts everything back exactly as it was.
     */
    void withUndo(String msg, Runnable change) {
        final String before;
        try { before = store.toJson(); } catch (Exception e) { change.run(); render(); return; }
        change.run();
        store.save();
        render();
        showUndo(msg, before);
    }

    private void showUndo(String msg, final String snapshot) {
        if (undoBar != null) undoBar.dismiss();
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), 0, dp(8), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0222833);
        bg.setCornerRadius(dp(16));
        bar.setBackground(bg);
        TextView m = text(msg, 18, Color.WHITE, false);
        bar.addView(m, new LinearLayout.LayoutParams(-2, dp(72)));
        m.setGravity(Gravity.CENTER_VERTICAL);
        TextView b = text("בטל", 20, ACCENT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(24), 0, dp(24), 0);
        bar.addView(b, new LinearLayout.LayoutParams(-2, dp(72)));
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(bar, -2, -2, false);
        b.setOnClickListener(v -> {
            pw.dismiss();
            try { store.restore(snapshot); } catch (Exception ignored) { }
            render();
            Toast.makeText(this, "בוטל", Toast.LENGTH_SHORT).show();
        });
        undoBar = pw;
        try {
            pw.showAtLocation(getWindow().getDecorView(), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(120));
        } catch (Exception ignored) { return; }
        ui.postDelayed(() -> { if (undoBar == pw) { pw.dismiss(); undoBar = null; } }, 6000);
    }

    /** All frequencies of the playing station, big, with a quality meter; tap one to play it. */
    void showFrequencies() {
        final Store.Station st = ctl.currentStation();
        if (st == null) { toastDialog("לתחנה הזו עדיין אין תדרים נוספים."); return; }
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final TextView note = text("", 16, TEXT_DIM, false);
        final Runnable[] fill = new Runnable[1];
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("התדרים של " + st.label())
                .setView(new ScrollView(this) {{ addView(box); }})
                .setNeutralButton("בדוק את כולם", null)
                .setNegativeButton("סגור", null)
                .create();
        fill[0] = () -> {
            box.removeAllViews();
            for (final Store.Freq f : st.ranked()) {
                boolean on = f.raw == core.freq;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(20), 0, dp(20), 0);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(16));
                bg.setColor(on ? (ACCENT & 0x00FFFFFF) | 0x33000000 : 0x14FFFFFF);
                if (on) bg.setStroke(dp(2), ACCENT);
                row.setBackground(bg);
                TextView fq = text(RadioCore.formatFreq(f.raw), 34, TEXT, true);
                fq.setTextDirection(View.TEXT_DIRECTION_LTR);
                row.addView(fq, new LinearLayout.LayoutParams(0, -2, 1f));
                int b = Store.bars(f);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 5; i++) sb.append(i < b ? "▮" : "▯");
                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                info.addView(text(sb.toString(), 26, b >= 3 ? ACCENT : TEXT_DIM, false));
                String extra = (f.stereoAt > 0 ? "סטריאו · " : "") + (f.piMs > 0 ? "RDS תוך " + String.format(java.util.Locale.US, "%.1f", f.piMs / 1000f) + " ש׳" : "RDS לא נמדד");
                info.addView(text(on ? "מתנגן עכשיו · " + extra : extra, 15, TEXT_DIM, false));
                row.addView(info, new LinearLayout.LayoutParams(-2, -2));
                row.setOnClickListener(v -> ctl.tuneTo(f.raw, ok -> fill[0].run()));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(120));
                lp.bottomMargin = dp(12);
                box.addView(row, lp);
            }
            if (!st.ghosts.isEmpty()) {
                StringBuilder g = new StringBuilder("נשמע גם בתדרים הצמודים (הד של אותו משדר): ");
                for (int r : st.ghosts) g.append(RadioCore.formatFreq(r)).append("  ");
                box.addView(text(g.toString(), 14, TEXT_DIM, false));
            }
            note.setText(ctl.testing ? ctl.testingNote : "הפסים: איך התדר נקלט כאן, סטריאו, וכמה מהר מגיע השם.");
            box.addView(note);
        };
        fill[0].run();
        dlg.setOnShowListener(d -> dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (st.freqs.size() < 2) { toastDialog("לתחנה הזו יש תדר אחד בלבד."); return; }
            ctl.testAll(st, () -> { if (dlg.isShowing()) fill[0].run(); });
        }));
        dlg.show();
    }

    /** "This frequency has no name": pick which station it is (one tap, with undo). */
    void joinUnnamed() {
        final int raw = core.freq;
        String guess = Seed.guess(raw);
        final List<Store.Station> all = store.sortedStations();
        for (java.util.Iterator<Store.Station> it = all.iterator(); it.hasNext(); )
            if (it.next().find(raw) != null) it.remove();
        if (all.isEmpty()) { toastDialog("אין עדיין תחנות לחבר אליהן."); return; }
        new AlertDialog.Builder(this)
                .setTitle(RadioCore.formatFreq(raw) + " לא שולח שם. איזו תחנה זו?" + (guess != null ? "  (לפי הרשימה: " + guess + ")" : ""))
                .setItems(describe(all), (d, w) -> {
                    final Store.Station st = all.get(w);
                    withUndo(RadioCore.formatFreq(raw) + " חובר ל" + st.label(), () -> store.attachFreq(st, raw));
                })
                .setNeutralButton("לא עכשיו", (d, w) -> ctl.dismissJoin())
                .show();
    }

    /** Scanning stops what plays for about a minute: ask first, in plain words. */
    void confirmScan() {
        if (ctl.scanning) { ctl.stopScan(); return; }
        new AlertDialog.Builder(this)
                .setTitle("לסרוק עכשיו?")
                .setMessage("מה שמתנגן ייעצר לבערך דקה. הרשימות שלך לא ישתנו: התוצאה תוצע כרשימה חדשה.")
                .setPositiveButton("סרוק", (d, w) -> ctl.startScan())
                .setNegativeButton("ביטול", null)
                .show();
    }

    /** Long press on a button that holds another station: ask before replacing it. */
    void confirmReplace(final int slot, final Store.Station old) {
        final Store.Station now = ctl.currentStation();
        String nowName = now != null ? now.label() : RadioCore.formatFreq(core.freq);
        new AlertDialog.Builder(this)
                .setTitle("להחליף את " + old.label() + " ב־" + nowName + "?")
                .setPositiveButton("החלף", (d, w) -> withUndo("הוחלף: " + old.label() + " ← " + nowName,
                        () -> ctl.saveCurrentTo(slot)))
                .setNeutralButton("עוד אפשרויות", (d, w) -> slotMenu(slot, old))
                .setNegativeButton("ביטול", null)
                .show();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private static GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(3, stroke);
        return g;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        Typeface face = T != null ? T.bodyFace : Typeface.DEFAULT;
        t.setTypeface(bold ? Typeface.create(face, Typeface.BOLD) : face);
        return t;
    }

    private TextView badge(String s, int color) {
        TextView t = text(s, 13, color, true);
        t.setPadding(dp(10), dp(2), dp(10), dp(2));
        t.setBackground(round(Color.TRANSPARENT, dp(10), color));
        return t;
    }

    private View space(int w) {
        View v = new View(this);
        v.setLayoutParams(new ViewGroup.LayoutParams(w, 1));
        return v;
    }

    private TextView roundBtn(String s, Runnable r) {
        TextView t = text(s, 26, TEXT, false);
        t.setBackground(round(CARD_HI, dp(32), T.posterCards ? Color.argb(70, 255, 255, 255) : 0));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
        lp.setMargins(dp(8), 0, dp(8), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView pill(String s, Runnable r) {
        TextView t = text(s, 17, TEXT, false);
        t.setPadding(dp(22), dp(8), dp(22), dp(8));
        t.setBackground(round(CARD_HI, dp(22), 0));
        t.setOnClickListener(v -> r.run());
        return t;
    }
}
