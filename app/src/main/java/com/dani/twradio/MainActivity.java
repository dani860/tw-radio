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

    private boolean renderPending;
    private MainScreen skin;
    private boolean builtNight;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.systemNight = systemNight(getResources().getConfiguration());
        installCrashCatcher();
        startForegroundService(new Intent(this, RadioService.class));
        core = RadioCore.get();
        core.setContext(this);
        core.connect();
        ctl = Controller.get(this);
        store = ctl.store;
        wizard = new Wizard(this, ctl);
        applyTheme();
        buildUi();
        render();
        if (store.loadProblem != null) { toastDialog(store.loadProblem); store.loadProblem = null; }
        if (showLastCrash()) return;
        if (!store.diagOffered) {
            // a new install: the first-start steps (an older install already had its welcome)
            store.diagOffered = true;
            store.save();
            wizard.start();
            return;
        }
        try {
            // The welcome comes once, and only on a unit with a radio (not on a PC emulator).
            android.content.SharedPreferences sp = getSharedPreferences("radio", MODE_PRIVATE);
            if (store.stations.isEmpty() && core.connected && !sp.getBoolean("welcomed", false)) {
                sp.edit().putBoolean("welcomed", true).apply();
                welcome();
            } else if (store.returnToApp && !store.overlayAsked && !WakeReturn.canOpenFromBackground(this)) {
                // without this permission Android does not let the radio come back by itself
                // when the car starts, and the stock radio stays on the screen
                store.overlayAsked = true;
                store.save();
                new Glass.Builder(this)
                        .setTitle("שהרדיו הזה יעלה כשמניעים")
                        .setMessage("כשמניעים את הרכב המערכת פותחת את הרדיו המקורי. כדי שהרדיו הזה יחזור לבד למסך, צריך לאשר לו פעם אחת \"הצגה מעל אפליקציות אחרות\".")
                        .setPositiveButton("לאשר", (d, w) -> {
                            try {
                                startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:" + getPackageName())));
                            } catch (Exception e) {
                                toastDialog("אפשר לאשר ידנית: הגדרות ← אפליקציות ← רדיו ← הצגה מעל אפליקציות אחרות.");
                            }
                        })
                        .setNegativeButton("לא עכשיו", null)
                        .show();
            } else if (store.tipsPending && store.wizardDone) {
                store.tipsPending = false;
                store.save();
                wizard.tips();
            } else askLocation();
            Updater.autoCheck(this);
        } catch (Exception e) {
            core.log("start: " + e);
        }
    }

    /**
     * First start: offer a short check of this unit and to send its log to the developer,
     * so every kind of car unit can be supported. Asked once.
     */
    private void offerDiagnostics() {
        store.diagOffered = true;
        store.save();
        final android.widget.EditText name = new android.widget.EditText(this);
        name.setHint("השם שלך (לא חובה)");
        name.setSingleLine(true);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(24), dp(4), dp(24), 0);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));
        new Glass.Builder(this)
                .setView(box)
                .setTitle("שליחת יומן אבחון למפתח")
                .setMessage("כדי שהרדיו יעבוד טוב גם במולטימדיה שלך, כדאי להריץ בדיקה קצרה (כחצי דקה) ולשלוח למפתח את היומן.\n\n"
                        + "ביומן: סוג המכשיר, איך הרדיו הגיב, התחנות שנקלטו ואזור כללי (לא כתובת). "
                        + "בסוף תבחר איפה לשמור אותו (למשל דיסק און קי) או איך לשלוח.")
                .setPositiveButton("להריץ בדיקה", (d, w) -> {
                    store.userName = name.getText().toString().trim();
                    store.save();
                    startActivity(new Intent(this, DiagActivity.class).putExtra(DiagActivity.EXTRA_FIRST, true));
                })
                .setNegativeButton("לא עכשיו", (d, w) -> askLocation())
                .show();
    }

    /** If the app crashes, the details are kept and shown (and can be copied) on the next start. */
    private void installCrashCatcher() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (prev != null && prev.getClass().getName().startsWith("com.dani")) return;
        final android.content.SharedPreferences sp = getSharedPreferences("crash", MODE_PRIVATE);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                java.io.StringWriter w = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(w));
                String v = "?";
                try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
                sp.edit().putString("last", "גרסה " + v + " · " + t.getName() + "\n" + w).commit();
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private boolean showLastCrash() {
        final android.content.SharedPreferences sp = getSharedPreferences("crash", MODE_PRIVATE);
        final String c = sp.getString("last", null);
        if (c == null) return false;
        sp.edit().remove("last").apply();
        ScrollView sv = new ScrollView(this);
        TextView t = text(c, 12, TEXT, false);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setTextIsSelectable(true);
        t.setPadding(dp(16), dp(8), dp(16), dp(8));
        sv.addView(t);
        new Glass.Builder(this)
                .setTitle("האפליקציה נסגרה בפעם הקודמת בגלל תקלה")
                .setView(sv)
                .setPositiveButton("העתק", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", c));
                    Toast.makeText(this, "הועתק. אפשר להדביק בצ'אט.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("סגור", null)
                .show();
        return true;
    }

    /** Location is asked for with one sentence saying what it is for. */
    private void askLocation() {
        if (LocationTracker.permitted(this)) { LocationTracker.get().start(this); return; }
        new Glass.Builder(this)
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
            bg.setColor(i == 0 ? (ACCENT & 0x00FFFFFF) | 0x33000000 : Glass.WASH);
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
        dlg[0] = new Glass.Builder(this)
                .setTitle("ברוך הבא. איך להתחיל?")
                .setView(box)
                .setNegativeButton("אחר כך", (d, w) -> askLocation())
                .show();
    }

    /** The first-start steps; also run again from Settings → עזרה ונתונים. */
    Wizard wizard;
    /** This screen is in front (Jancar opens the stock radio for a moment only then). */
    static volatile boolean shown;

    void startWizard() { wizard.start(); }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        LocationTracker.get().start(this);
        if (req == Wizard.REQ_PERM && wizard != null) wizard.afterPermissions();
    }

    private void applyTheme() {
        T = Theme.resolve(store);
        builtNight = Theme.isNight(store);
        // Dialogs are dark; a light theme (day, transistor) lends them only its accent.
        Theme d = android.graphics.Color.luminance(T.background[0]) > 0.5f || T == Theme.LCD_T ? Theme.MODERN_NIGHT : T;
        BG_BOTTOM = d.background[d.background.length - 1];
        CARD = d.card;
        CARD_HI = d.cardHi;
        ACCENT = T == Theme.LCD_T ? d.accent : T.accent;
        ACCENT2 = d.accent2;
        TEXT = d.text;
        TEXT_DIM = d.dim;
        WARN = d.warn;
        // every pop-up and secondary screen takes the look of the chosen theme
        Glass.apply(store);
        BG_BOTTOM = Glass.skin.bg1;
        CARD = Glass.WASH;
        CARD_HI = (Glass.CYAN & 0x00FFFFFF) | 0x24000000;
        ACCENT = Glass.CYAN;
        ACCENT2 = Glass.VIOLET;
        TEXT = Glass.INK;
        TEXT_DIM = Glass.DIM;
        WARN = Glass.skin.dark ? Glass.AMBER : 0xFFB45A00;
    }

    void switchTheme(String id) {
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
        WakeReturn.get(this).onResume(this);
        shown = true;
        if (wizard != null) wizard.onResume();
        Updater.onResume(this);
        if (core.simulation()) Toast.makeText(this, "מצב סימולציה: רדיו מדומה, לא אמיתי", Toast.LENGTH_SHORT).show();
        ctl.addUi(this);
        core.setForeground(true);
        core.takeAudio();
        NavDuck.get(this).apply(store);
        Theme.systemNight = systemNight(getResources().getConfiguration());
        if (builtNight != Theme.isNight(store)) rebuild();
        render();
        if (skin != null) skin.setActive(true);
    }

    /** The screen went dark or light (the system's night mode): follow it if asked to. */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        Theme.systemNight = systemNight(c);
        if (skin != null && builtNight != Theme.isNight(store)) rebuild();
    }

    static boolean systemNight(android.content.res.Configuration c) {
        return (c.uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onPause() {
        shown = false;
        if (skin != null) { skin.setActive(false); skin.leave(); }
        ctl.removeUi(this);
        core.setForeground(false);
        store.saveNow();
        super.onPause();
    }

    @Override
    protected void onStop() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        WakeReturn.get(this).onStop(this, pm == null || pm.isInteractive());
        super.onStop();
    }

    /** Back on the main screen closes the radio, as in the stock app. Home keeps it playing. */
    @Override
    public void onBackPressed() {
        if (store.backKeepsPlaying) { moveTaskToBack(true); return; }
        core.radioOff();
        NavDuck.get(this).release();
        WakeReturn.get(this).onClosed();
        finish();
    }

    @Override public void onStateChanged() { scheduleRender(); }

    @Override public void onStatus(String text) { scheduleRender(); }

    @Override public void onAutoJoined(String message, String before) {
        if (before != null) showUndo(message, before);
        else toast(message);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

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
        skin = new MainScreen(this, ctl, T);
        setContentView(skin.build());
    }

    // =============================================================
    // render
    // =============================================================

    void render() {
        if (ctl.scanResult != null && !ctl.scanning && scanDialog == null) offerScanList();
        if (wizard != null) wizard.tick(scanDialog != null);
        if (skin != null) skin.render();
        askHere();
    }

    // ---------------- "is this כאן מורשת?" ----------------

    private android.widget.PopupWindow askBar;
    private String askedKey;
    private final java.util.Set<String> askedNow = new java.util.HashSet<>();
    private final Runnable askLater = this::askHere;

    /**
     * A station known only from the built-in map, and nothing from the air confirms it: after
     * 4 seconds on the frequency a small bar asks "is this X?". Yes = confirmed here; no = in
     * this area this frequency is not X. The answer holds for the area (about a city), so the
     * question comes again only in another area. A matching station code answers by itself.
     */
    private void askHere() {
        RadioCore core = ctl.core;
        Store.Station st = ctl.currentStation();
        int raw = core.freq;
        if (askBar != null && (st == null || !(Store.snap(raw) + "@" + st.id).equals(askedKey))) { askBar.dismiss(); askBar = null; }
        if (!core.connected || raw <= 0 || ctl.scanning || ctl.busy || st == null || st.builtIn.isEmpty() || !shown) return;
        if (store.answered(st, raw)) return;
        if ("?".equals(Store.zone())) return;                 // no place known: an answer would hold everywhere
        if (core.pi != 0) {                                   // the air answers
            if (core.pi == st.pi) store.answer(st, raw, true);
            return;
        }
        String key = Store.snap(raw) + "@" + st.id;
        if (askBar != null || askedNow.contains(key + "@" + Store.zone())) return;
        long since = android.os.SystemClock.elapsedRealtime() - core.lastFreqChange;
        if (since < 4000) { ui.removeCallbacks(askLater); ui.postDelayed(askLater, 4000 - since + 50); return; }
        askedNow.add(key + "@" + Store.zone());
        askedKey = key;
        showAsk(st, raw);
    }

    private void showAsk(final Store.Station st, final int raw) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), 0, dp(8), 0);
        Glass.Panel bg = new Glass.Panel(dp(16), Math.max(1, dp(1)));
        bar.setBackground(bg);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        String area = Store.zone();
        TextView m = Glass.text(this, "זה " + st.label() + "?" + ("?".equals(area) || area.startsWith("g") ? "" : "  ·  באזור " + area), 19, "regular", Glass.INK);
        m.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(m, new LinearLayout.LayoutParams(-2, dp(72)));
        TextView yes = Glass.text(this, "כן", 21, "semibold", Glass.accent(store));
        yes.setGravity(Gravity.CENTER);
        yes.setPadding(dp(28), 0, dp(28), 0);
        bar.addView(yes, new LinearLayout.LayoutParams(-2, dp(72)));
        View sep = new View(this);
        sep.setBackgroundColor(Glass.LINE);
        bar.addView(sep, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(36)));
        TextView no = Glass.text(this, "לא", 21, "semibold", Glass.INK);
        no.setGravity(Gravity.CENTER);
        no.setPadding(dp(28), 0, dp(28), 0);
        bar.addView(no, new LinearLayout.LayoutParams(-2, dp(72)));
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(bar, -2, -2, false);
        yes.setOnClickListener(v -> { pw.dismiss(); askBar = null; store.answer(st, raw, true); ctl.core.log("user: " + raw + " is " + st.label() + " in " + Store.zone()); render(); });
        no.setOnClickListener(v -> { pw.dismiss(); askBar = null; store.answer(st, raw, false); ctl.core.log("user: " + raw + " is not " + st.label() + " in " + Store.zone()); render(); });
        askBar = pw;
        try {
            // a small capsule at the top, so it never covers the station buttons
            pw.showAtLocation(getWindow().getDecorView(), Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, dp(92));
        } catch (Exception e) { askBar = null; return; }
        ui.postDelayed(() -> { if (askBar == pw) { pw.dismiss(); askBar = null; } }, 12000);
    }

    private AlertDialog scanDialog;

    /** After a scan: offer to keep everything it found as a new list. */
    /** After a scan: arranged by itself into the area's list, sorted by name; "בטל" undoes it. */
    private void offerScanList() {
        final List<String> found = ctl.scanResult;
        if (found == null || found.isEmpty()) { ctl.scanResult = null; return; }
        final int n = found.size();
        final String[] names = new String[store.lists.size()];
        for (int i = 0; i < names.length; i++) names[i] = store.lists.get(i).name;
        scanDialog = new Glass.Builder(this)
                .setTitle("הסריקה מצאה " + n + " תחנות")
                .setMessage("לשמור אותן ברשימה? הן יסודרו לפי התדר. גם אם לא, הן יופיעו ב\"כל התחנות\".")
                .setPositiveButton("רשימה חדשה", (d, w) -> askText("שם הרשימה",
                        "סריקה " + new java.text.SimpleDateFormat("d.M", java.util.Locale.US).format(new java.util.Date()),
                        s -> { ctl.organizeScan(-1, s); render(); }))
                .setNeutralButton("להוסיף לרשימה קיימת", (d, w) -> new Glass.Builder(this)
                        .setTitle("לאיזו רשימה?")
                        .setItems(names, (d2, i) -> { ctl.organizeScan(i, null); render(); })
                        .setOnCancelListener(x -> ctl.scanResult = null)
                        .show())
                .setNegativeButton("לא לשמור", (d, w) -> ctl.scanResult = null)
                .create();
        scanDialog.setOnDismissListener(x -> scanDialog = null);
        scanDialog.setOnCancelListener(x -> ctl.scanResult = null);
        scanDialog.show();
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

    // =============================================================
    // dialogs
    // =============================================================

    void slotMenu(final int slot, final Store.Station st) {
        List<CharSequence> items = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        Store.Station now = ctl.currentStation();
        boolean same = st != null && now != null && st.id.equals(now.id);
        if (core.freq > 0 && st != null && !same) {
            // first: replace what the button holds with what plays now (with undo)
            final String nowName = now != null ? now.label() : RadioCore.formatFreq(core.freq);
            items.add("להחליף ב־" + nowName + " (" + RadioCore.formatFreq(core.freq) + ")");
            acts.add(() -> withUndo("הוחלף: " + st.label() + " ← " + nowName, () -> ctl.saveCurrentTo(slot)));
        } else if (core.freq > 0 && st == null) {
            items.add("לשמור כאן את מה שמתנגן (" + RadioCore.formatFreq(core.freq) + ")");
            acts.add(() -> { ctl.saveCurrentTo(slot); render(); });
        }
        items.add("לבחור תחנה מהרשימה המלאה");
        acts.add(() -> pickStation(s -> {
            store.active().set(slot, s.id);
            store.save();
            render();
        }));
        if (st != null) {
            items.add("לשנות שם");
            acts.add(() -> askText("שם התחנה", st.label(), s -> { st.customName = s; store.save(); render(); }));
            items.add("התדרים של התחנה (הוספה והסרה)");
            acts.add(() -> showFrequencies(st));
            items.add("להזיז למקום אחר");
            acts.add(() -> moveSlot(slot));
            android.text.SpannableString rm = new android.text.SpannableString("להסיר מהכפתור");
            rm.setSpan(new android.text.style.ForegroundColorSpan(Glass.skin.dark ? 0xFFFF7A70 : 0xFFC0392B), 0, rm.length(), 0);
            items.add(rm);
            acts.add(() -> new Glass.Builder(this)
                    .setTitle("להסיר את " + st.label() + " מכפתור " + (slot + 1) + "?")
                    .setPositiveButton("להסיר", (d2, w2) -> clearSlot(slot))
                    .setNegativeButton("ביטול", null)
                    .show());
        }
        new Glass.Builder(this)
                .setTitle("כפתור " + (slot + 1) + (st != null ? " · " + st.label() : ""))
                .setItems(items.toArray(new CharSequence[0]), (d, w) -> acts.get(w).run())
                .show();
    }

    /** Moves a button: pick the place it goes to; the others move along. */
    void moveSlot(final int slot) {
        final Store.PresetList l = store.active();
        final int n = l.slots.size();
        if (n < 2) return;
        String[] places = new String[n];
        for (int i = 0; i < n; i++) {
            String id = l.slots.get(i);
            Store.Station s = id == null ? null : store.stations.get(id);
            places[i] = "מקום " + (i + 1) + (s != null ? " · " + s.label() : " · ריק") + (i == slot ? "  (כאן עכשיו)" : "");
        }
        new Glass.Builder(this)
                .setTitle("לאן להזיז?")
                .setItems(places, (d, to) -> {
                    if (to == slot) return;
                    String id = l.slots.remove(slot);
                    l.slots.add(Math.min(to, l.slots.size()), id);
                    store.save();
                    render();
                })
                .show();
    }

    void listMenu(final int idx) {
        final Store.PresetList l = store.lists.get(idx);
        final String here = LocationTracker.get().area();
        final String areaItem = !l.area.isEmpty() ? "להפסיק להפעיל לבד לפי אזור"
                : (here != null ? "להפעיל לבד כשאני באזור הזה" : "הפעלה לפי אזור (צריך מיקום)");
        String[] items = store.lists.size() > 1
                ? new String[]{"שנה שם", "שכפל", areaItem, "מחק"} : new String[]{"שנה שם", "שכפל", areaItem};
        new Glass.Builder(this)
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
                        new Glass.Builder(this)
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
        new Glass.Builder(this)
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
        if (store.stations.isEmpty()) {
            toastDialog("עדיין אין תחנות. הפעל \"סריקה חכמה\" או האזן לתחנות כדי שיתווספו אוטומטית.");
            return;
        }
        // full screen in the glass line: search, two columns of cards; tap plays, ⋮ for the rest
        new DirectoryScreen(this, ctl, sortByFreq).show();
    }


    void stationMenu(final Store.Station st) { stationMenu(st, null); }

    void stationMenu(final Store.Station st, final Runnable after) {
        String title = st.label();
        if (!st.aliases.isEmpty()) title += "  (גם: " + android.text.TextUtils.join(", ", st.aliases) + ")";
        new Glass.Builder(this)
                .setTitle(title)
                .setItems(new String[]{"הוסף לרשימה הנוכחית", "שנה שם", "מחק תחנה",
                        "צבע", "מזג עם תחנה אחרת (אותה תחנה בשני שמות)", "הפרד תדר לתחנה נפרדת", "התדרים של התחנה (הוספה והסרה)"}, (d, w0) -> {
                    int w = w0 + 1;
                    if (w == 7) { showFrequencies(st); return; }
                    if (w == 1) {
                        Store.PresetList l = store.active();
                        l.set(l.firstEmpty(), st.id);
                        store.save();
                        render();
                        toastDialog("נוספה לרשימה \"" + l.name + "\".");
                    } else if (w == 2) {
                        askText("שם התחנה", st.label(), s -> { st.customName = s; store.save(); render(); if (after != null) after.run(); });
                    } else if (w == 3) {
                        new Glass.Builder(this)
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
        new Glass.Builder(this)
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
        new Glass.Builder(this)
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
        new Glass.Builder(this)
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

    void chooseTheme() {
        final AlertDialog[] dl = new AlertDialog[1];
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        View g = ThemePicker.grid(this, ctl, store.theme, 4, t -> { if (dl[0] != null) dl[0].dismiss(); switchTheme(t.id); });
        g.setPadding(dp(20), dp(8), dp(20), dp(8));
        sv.addView(g);
        dl[0] = new Glass.Builder(this).setTitle("ערכת נושא").setView(sv).show();
        android.view.Window w = dl[0].getWindow();
        if (w != null) w.setLayout(Math.min(dp(900), (int) (getResources().getDisplayMetrics().widthPixels * 0.92f)), -2);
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
        if (wizard != null) wizard.onActivityResult(req);
        if (req == SystemFiles.REQ_SAVE) {
            if (res == RESULT_OK && data != null && data.getData() != null) SystemFiles.save(this, data.getData());
            return;
        }
        if (req != REQ_RESTORE || res != RESULT_OK || data == null || data.getData() == null) return;
        final String json;
        try {
            json = LogExport.read(this, data.getData());
        } catch (Exception e) {
            toastDialog("לא הצלחתי לקרוא את הקובץ: " + e);
            return;
        }
        new Glass.Builder(this)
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
        new Glass.Builder(this)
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
        Glass.Builder b = new Glass.Builder(this);
        b.setTitle("יומן תקשורת עם הרדיו").setView(sv)
                .setNeutralButton("שמור לקובץ", (d, w) -> exportLog())
                .setPositiveButton("סגור", null);
        if (LogSender.available()) b.setNegativeButton("שלח למפתח", (d, w) -> sendLog());
        b.show();
    }

    /** The log (with the last check, if any) goes to the developer over the internet. */
    void sendLog() {
        Diagnostics last = DiagActivity.diag;
        String text = LogExport.text(this, last != null && last.startedAt > 0 ? last.report() : null);
        toastDialog("שולח את היומן…");
        LogSender.send(this, text, err -> toastDialog(err == null ? "היומן נשלח למפתח. תודה!" : "השליחה לא הצליחה: " + err));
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
        new Glass.Builder(this)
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
                + "• התג \"תדר נוסף לתחנה\": עובר לתדר אחר של אותה תחנה. AF ו-LOC: נגיעה מדליקה או מכבה.\n\n"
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
        new Glass.Builder(this).setView(sv).setPositiveButton("סגור", null).show();
    }

    static final String APK_URL = "https://github.com/dani860/tw-radio/releases/download/latest/TwRadio.apk";
    /** Written by the build next to the APK, so only a version that really was built is offered. */
    private static final String VERSION_URL = "https://github.com/dani860/tw-radio/releases/download/latest/version.json";

    /** Compares this version with the newest one on GitHub and offers the download link. */
    /** Compares this version with the newest one published and offers to update inside the app. */
    void checkUpdate() { Updater.check(this, false); }

    private void askText(String title, String initial, final TextCb cb) {
        final EditText e = new EditText(this);
        e.setText(initial);
        e.setSelectAllOnFocus(true);
        if (title.startsWith("הקלד תדר"))
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        new Glass.Builder(this).setTitle(title).setView(f)
                .setPositiveButton("אישור", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (!s.isEmpty()) cb.ok(s);
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    void toastDialog(String msg) {
        new Glass.Builder(this).setMessage(msg).setPositiveButton("אישור", null).show();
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

    /**
     * Deleting a button leaves its place empty. The bar offers "בטל" and also "סגור רווח",
     * which moves the following buttons one place back, so there is no question to answer.
     */
    void clearSlot(final int slot) {
        final String before;
        try { before = store.toJson(); } catch (Exception e) { store.active().set(slot, null); store.save(); render(); return; }
        store.active().set(slot, null);
        store.save();
        render();
        showUndo("הכפתור נמחק", before, "סגור רווח", () -> {
            Store.PresetList l = store.active();
            if (slot < l.slots.size() && l.slots.get(slot) == null) l.slots.remove(slot);
            store.save();
            render();
        });
    }

    private void showUndo(String msg, final String snapshot) { showUndo(msg, snapshot, null, null); }

    private void showUndo(String msg, final String snapshot, String extraLabel, final Runnable extra) {
        if (undoBar != null) undoBar.dismiss();
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), 0, dp(8), 0);
        Glass.Panel bg = new Glass.Panel(dp(16), Math.max(1, dp(1)));
        bar.setBackground(bg);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView m = Glass.text(this, msg, 18, "regular", Glass.INK);
        bar.addView(m, new LinearLayout.LayoutParams(-2, dp(72)));
        m.setGravity(Gravity.CENTER_VERTICAL);
        TextView b = Glass.text(this, "בטל", 20, "semibold", Glass.accent(store));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(24), 0, dp(24), 0);
        bar.addView(b, new LinearLayout.LayoutParams(-2, dp(72)));
        TextView x = null;
        if (extra != null) {
            View sep = new View(this);
            sep.setBackgroundColor(Glass.LINE);
            bar.addView(sep, new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(36)));
            x = Glass.text(this, extraLabel, 20, "semibold", Glass.INK);
            x.setGravity(Gravity.CENTER);
            x.setPadding(dp(24), 0, dp(24), 0);
            bar.addView(x, new LinearLayout.LayoutParams(-2, dp(72)));
        }
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(bar, -2, -2, false);
        if (x != null) x.setOnClickListener(v -> { pw.dismiss(); if (undoBar == pw) undoBar = null; extra.run(); });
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
        ui.postDelayed(() -> { if (undoBar == pw) { pw.dismiss(); undoBar = null; } }, extra != null ? 9000 : 6000);
    }

    /** All frequencies of the playing station, big, with a quality meter; tap one to play it. */
    void showFrequencies() {
        Store.Station st = ctl.currentStation();
        if (st == null) { toastDialog("לתחנה הזו עדיין אין תדרים נוספים."); return; }
        showFrequencies(st);
    }

    /** All the station's frequencies: tap to play, ✕ to take one off, "+ הוסף תדר" to add. */
    void showFrequencies(final Store.Station st) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        final TextView note = text("", 16, TEXT_DIM, false);
        final Runnable[] fill = new Runnable[1];
        final AlertDialog dlg = new Glass.Builder(this)
                .setTitle("התדרים של " + st.label())
                .setView(new ScrollView(this) {{ addView(box); }})
                .setNeutralButton("בדוק את כולם", null)
                .setNegativeButton("✕", null)
                .create();
        fill[0] = () -> {
            box.removeAllViews();
            for (final Store.Freq f : st.ranked()) {
                // one compact row per frequency: the number, its reception, what is known about it
                // here, and two plain buttons. The playing one is outlined; one that is "not here"
                // is faded and offers "back".
                boolean on = f.raw == core.freq;
                final int ans = st.answerHere(f.raw);
                String zn = Store.zone();
                String where = "?".equals(zn) || zn.startsWith("g") ? "כאן" : "ב" + zn;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(18), dp(6), dp(10), dp(6));
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(14));
                bg.setColor(on ? (ACCENT & 0x00FFFFFF) | 0x26000000 : Glass.WASH);
                if (on) bg.setStroke(dp(2), ACCENT);
                row.setBackground(bg);
                TextView fq = text(RadioCore.formatFreq(f.raw), 28, ans < 0 ? TEXT_DIM : TEXT, true);
                fq.setTextDirection(View.TEXT_DIRECTION_LTR);
                row.addView(fq, new LinearLayout.LayoutParams(dp(110), -2));
                int b = Store.bars(f);
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < 5; k++) sb.append(k < b ? "▮" : "▯");
                LinearLayout info = new LinearLayout(this);
                info.setOrientation(LinearLayout.VERTICAL);
                String state = on ? "מתנגן עכשיו" : (ans > 0 ? "שלה " + where + " ✓" : (ans < 0 ? "לא שלה " + where : (f.mapOnly() ? "מהמפה · עוד לא נשמע " + where : "נקלט · לא נבדק " + where)));
                Integer disp = st.disputed.get(Store.snap(f.raw) + "@" + zn);
                if (ans > 0 && disp != null) state += " · נשמעה כאן גם תחנה אחרת";
                info.addView(text(state, 16, on || ans > 0 ? ACCENT : TEXT_DIM, on));
                info.addView(text(sb + (f.stereoAt > 0 ? "  סטריאו" : ""), 15, b >= 3 ? ACCENT : TEXT_DIM, false));
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, -2, 1f);
                il.setMarginStart(dp(10));
                row.addView(info, il);
                row.setOnClickListener(v -> ctl.tuneTo(f.raw, ok -> fill[0].run()));
                // "not here" / "back": the answer for this area only
                TextView here = text(ans < 0 ? "להחזיר" : "לא כאן", 16, ans < 0 ? ACCENT : TEXT, true);
                here.setGravity(Gravity.CENTER);
                here.setPadding(dp(14), 0, dp(14), 0);
                GradientDrawable hb = new GradientDrawable();
                hb.setCornerRadius(dp(12));
                hb.setStroke(Math.max(1, dp(2)), ans < 0 ? ACCENT : (TEXT_DIM & 0x00FFFFFF) | 0x88000000);
                here.setBackground(hb);
                here.setContentDescription(ans < 0 ? "להחזיר את התדר באזור הזה" : "התדר הזה לא של התחנה באזור הזה");
                here.setOnClickListener(v -> {
                    store.answer(st, f.raw, ans < 0);
                    ctl.core.log("user: " + f.raw + (ans < 0 ? " is " : " is not ") + st.label() + " in " + Store.zone() + " (frequencies list)");
                    fill[0].run();
                    render();
                });
                LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, dp(48));
                hl.setMarginStart(dp(8));
                row.addView(here, hl);
                TextView del = text("מחק", 16, TEXT_DIM, true);
                del.setGravity(Gravity.CENTER);
                del.setPadding(dp(14), 0, dp(14), 0);
                del.setContentDescription("להסיר את התדר מהתחנה לגמרי");
                del.setOnClickListener(v -> new Glass.Builder(this)
                        .setMessage("להסיר את " + RadioCore.formatFreq(f.raw) + " מ" + st.label() + " לגמרי (בכל הארץ)?")
                        .setPositiveButton("הסר", (d2, w2) -> { store.dropFreq(st, f.raw); fill[0].run(); render(); })
                        .setNegativeButton("ביטול", null).show());
                LinearLayout.LayoutParams dl2 = new LinearLayout.LayoutParams(-2, dp(48));
                dl2.setMarginStart(dp(4));
                row.addView(del, dl2);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(76));
                lp.bottomMargin = dp(8);
                box.addView(row, lp);
            }
            if (!st.ghosts.isEmpty()) {
                StringBuilder g = new StringBuilder("נשמע גם בתדרים הצמודים (הד של אותו משדר): ");
                for (int r : st.ghosts) g.append(RadioCore.formatFreq(r)).append("  ");
                box.addView(text(g.toString(), 14, TEXT_DIM, false));
            }
            TextView add = text("+  הוסף תדר", 19, ACCENT, true);
            add.setGravity(Gravity.CENTER);
            GradientDrawable ab = new GradientDrawable();
            ab.setCornerRadius(dp(16));
            ab.setStroke(Math.max(1, dp(2)), (ACCENT & 0x00FFFFFF) | 0x88000000);
            add.setBackground(ab);
            add.setOnClickListener(v -> askText("תדר להוסיף ל" + st.label() + " (למשל 102.3)", core.freq > 0 && st.find(core.freq) == null ? RadioCore.formatFreq(core.freq) : "", s2 -> {
                try {
                    double v2 = Double.parseDouble(s2.trim());
                    int raw = v2 < 200 ? (int) Math.round(v2 * 100) : (int) Math.round(v2);
                    store.attachFreq(st, raw);
                    fill[0].run();
                    render();
                } catch (NumberFormatException e) { toastDialog("תדר לא תקין"); }
            }));
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, dp(56));
            alp.bottomMargin = dp(12);
            box.addView(add, alp);
            note.setText(ctl.testing ? ctl.testingNote : "לחיצה על שורה: לנגן את התדר. \"לא כאן\" מוציא אותו רק באזור הזה.");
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
        // the station the national map expects here goes first
        if (guess != null)
            for (int i = 0; i < all.size(); i++)
                if (all.get(i).knowsName(guess) || all.get(i).label().equals(guess)) { all.add(0, all.remove(i)); break; }
        if (all.isEmpty()) { toastDialog("אין עדיין תחנות לחבר אליהן."); return; }
        new Glass.Builder(this)
                .setTitle(RadioCore.formatFreq(raw) + " לא שולח שם. איזו תחנה זו?" + (guess != null ? "  (כנראה " + guess + ")" : ""))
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
        new Glass.Builder(this)
                .setTitle("איזו סריקה?")
                .setMessage("הסריקה בודקת אילו תחנות נקלטות אצלך. תחנות ישראליות מוכרות כבר שמורות באפליקציה, "
                        + "ותדר שנמצא בסריקה מתחבר אליהן לבד.\n\n"
                        + "מהירה (כדקה וחצי): מוצאת את התדרים. מספיקה כמעט תמיד.\n\n"
                        + "עמוקה (3 עד 5 דקות): מחכה בכל תחנה לשם ולקוד שהיא משדרת. "
                        + "כך גם תחנות שלא מוכרות לאפליקציה יקבלו שם ויתחברו נכון, וכל תדר יתחבר לתחנה שלו בוודאות.\n\n"
                        + "הרשימות שלך לא ישתנו: בסוף תבחר אם לשמור את התוצאה.")
                .setPositiveButton("מהירה", (d, w) -> ctl.startScan(false))
                .setNeutralButton("עמוקה, עם שמות", (d, w) -> ctl.startScan(true))
                .setNegativeButton("ביטול", null)
                .show();
    }

    /** Long press on a button that holds another station: all its options, "replace" first. */
    void confirmReplace(final int slot, final Store.Station old) { slotMenu(slot, old); }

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
