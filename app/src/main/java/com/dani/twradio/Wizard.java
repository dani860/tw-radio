package com.dani.twradio;

import android.content.Intent;
import android.os.Build;
import android.widget.EditText;
import android.widget.LinearLayout;

/**
 * The first start, in six short steps, each with "הבא" and a way to skip:
 *  1. welcome and name   2. check of the unit and a log for the developer
 *  3. permissions, each with its reason   4. stations: Israeli only? and which scan
 *  5. a list that turns on by itself in this area   6. the look, then three tips.
 * The built-in stations are already there before step 1, so a skipped scan still leaves
 * named stations in "כל התחנות". Can be run again from Settings → עזרה ונתונים.
 */
final class Wizard {
    static final int REQ_DIAG = 41, REQ_PERM = 42;

    private final MainActivity a;
    private final Store store;
    private final Controller ctl;
    private int step = 0;

    /** Waiting for something outside a dialog (the overlay screen, a scan). */
    private boolean waitOverlay, waitScan, sawScanning;
    private long scanAsked;

    Wizard(MainActivity a, Controller ctl) {
        this.a = a;
        this.ctl = ctl;
        this.store = ctl.store;
    }

    boolean running() { return step > 0; }

    void start() { step = 0; next(); }

    void next() {
        step++;
        switch (step) {
            case 1: welcome(); break;
            case 2: check(); break;
            case 3: permissions(); break;
            case 4: stations(); break;
            case 5: area(); break;
            case 6: look(); break;
            default: finish();
        }
    }

    private void finish() {
        step = 0;
        store.wizardDone = true;
        store.tipsPending = true;   // the tips come on a later start, not right after six steps
        store.save();
        a.render();
    }

    private String title(String s) { return step <= 6 ? s + "  ·  " + step + " מתוך 6" : s; }

    // ---------- 1 ----------
    private void welcome() {
        final EditText name = new EditText(a);
        name.setHint("השם שלך (לא חובה)");
        name.setText(store.userName);
        name.setSingleLine(true);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(Glass.dp(a, 24), Glass.dp(a, 4), Glass.dp(a, 24), 0);
        box.addView(name, new LinearLayout.LayoutParams(-1, -2));
        new Glass.Builder(a)
                .setTitle(title("ברוך הבא לרדיו"))
                .setMessage("כמה צעדים קצרים, ואפשר לנסוע: בדיקה של המכשיר, הרשאות, תחנות, ומראה.\n\n"
                        + "התחנות הישראליות המוכרות כבר שמורות באפליקציה, עם השמות וכל התדרים שלהן.")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("הבא", (d, w) -> {
                    store.userName = name.getText().toString().trim();
                    store.save();
                    next();
                })
                .setNeutralButton("שחזור מגיבוי", (d, w) -> { finish(); a.startRestore(); })
                .setNegativeButton("דלג על הכל", (d, w) -> finish())
                .show();
    }

    // ---------- 2 ----------
    private void check() {
        RadioCore core = ctl.core;
        String msg = (core.connected
                ? "הרדיו של המכשיר מחובר (" + core.linkName() + ").\n\n"
                : "האפליקציה עדיין לא מצליחה להתחבר לרדיו במכשיר הזה. כדאי מאוד לשלוח יומן, כדי שהמפתח יוכל להתאים אותה.\n\n")
                + "בדיקה קצרה (כחצי דקה) בודקת איך הרדיו מגיב, ושומרת יומן למפתח. "
                + "ביומן: סוג המכשיר, תגובות הרדיו, התחנות שנקלטו ואזור כללי (לא כתובת). "
                + "בסוף תבחר איפה לשמור אותו או איך לשלוח.";
        new Glass.Builder(a)
                .setTitle(title("בדיקת המכשיר"))
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("לבדוק", (d, w) -> a.startActivityForResult(
                        new Intent(a, DiagActivity.class).putExtra(DiagActivity.EXTRA_FIRST, true), REQ_DIAG))
                .setNegativeButton("דלג", (d, w) -> next())
                .show();
    }

    /** Back from the check. */
    void onActivityResult(int req) { if (req == REQ_DIAG && step == 2) next(); }

    // ---------- 3 ----------
    private void permissions() {
        boolean loc = LocationTracker.permitted(a);
        boolean overlay = WakeReturn.canOpenFromBackground(a);
        if (loc && overlay) { next(); return; }
        StringBuilder m = new StringBuilder();
        if (!loc) m.append("מיקום: כדי לבחור בכל מקום את התדר שנקלט הכי טוב, ולהחליף רשימה לפי אזור. הוא לא נשלח לשום מקום.\n\n");
        if (!overlay) m.append("הצגה מעל אפליקציות אחרות: כדי שהרדיו יחזור למסך לבד כשמדליקים את הרכב.\n\n");
        if (Build.VERSION.SDK_INT < 29) m.append("אחסון: כדי לשמור יומן וגיבוי בתיקיית ההורדות.\n\n");
        m.append("אפשר לאשר גם אחר כך, בהגדרות.");
        new Glass.Builder(a)
                .setTitle(title("הרשאות"))
                .setMessage(m.toString().trim())
                .setCancelable(false)
                .setPositiveButton("לאשר", (d, w) -> {
                    java.util.List<String> p = new java.util.ArrayList<>();
                    if (!LocationTracker.permitted(a)) {
                        p.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
                        p.add(android.Manifest.permission.ACCESS_COARSE_LOCATION);
                    }
                    if (Build.VERSION.SDK_INT < 29) p.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
                    if (p.isEmpty()) afterPermissions();
                    else a.requestPermissions(p.toArray(new String[0]), REQ_PERM);
                })
                .setNegativeButton("דלג", (d, w) -> next())
                .show();
    }

    /** Location and storage answered; the overlay permission is its own system screen. */
    void afterPermissions() {
        if (step != 3) return;
        LocationTracker.get().start(a);
        if (WakeReturn.canOpenFromBackground(a)) { next(); return; }
        new Glass.Builder(a)
                .setTitle(title("חזרה לרדיו בהדלקה"))
                .setMessage("עכשיו ייפתח מסך של אנדרואיד. סמן שם את \"רדיו\", וחזור לכאן בכפתור \"חזור\".")
                .setCancelable(false)
                .setPositiveButton("לפתוח", (d, w) -> {
                    try {
                        waitOverlay = true;
                        a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + a.getPackageName())));
                    } catch (Exception e) {
                        waitOverlay = false;
                        next();
                    }
                })
                .setNegativeButton("דלג", (d, w) -> next())
                .show();
    }

    /** The app came back to the front (from the overlay screen). */
    void onResume() {
        if (waitOverlay && step == 3) { waitOverlay = false; next(); }
    }

    // ---------- 4 ----------
    private void stations() {
        new Glass.Builder(a)
                .setTitle(title("תחנות"))
                .setMessage("להציג רק תחנות ישראליות?\n\n"
                        + "תחנה שקוד השידור שלה רשום מחוץ לישראל לא תופיע בסריקה וברשימות. "
                        + "תחנה בלי קוד תמיד נשארת. אפשר לשנות בהגדרות.")
                .setCancelable(false)
                .setPositiveButton("כן, רק ישראליות", (d, w) -> { store.israelOnly = true; store.save(); scanChoice(); })
                .setNegativeButton("לא, הכל", (d, w) -> { store.israelOnly = false; store.save(); scanChoice(); })
                .show();
    }

    private void scanChoice() {
        if (!ctl.core.connected) {
            new Glass.Builder(a)
                    .setTitle(title("סריקה"))
                    .setMessage("הרדיו לא מחובר כרגע, אז אי אפשר לסרוק. התחנות המוכרות כבר נמצאות ב\"כל התחנות\", "
                            + "ואפשר לסרוק אחר כך מהכפתור \"סריקה\".")
                    .setCancelable(false)
                    .setPositiveButton("הבא", (d, w) -> next())
                    .show();
            return;
        }
        new Glass.Builder(a)
                .setTitle(title("סריקה"))
                .setMessage("הסריקה בודקת אילו תחנות נקלטות אצלך, וכל תדר שנמצא מתחבר לתחנה המוכרת שלו.\n\n"
                        + "מהירה (כדקה וחצי): מוצאת את התדרים. מספיקה כמעט תמיד.\n\n"
                        + "עמוקה (3 עד 5 דקות): מחכה בכל תחנה לשם ולקוד שהיא משדרת. "
                        + "כך גם תחנות שלא מוכרות לאפליקציה יקבלו שם, וכל תדר יתחבר לתחנה שלו בוודאות.\n\n"
                        + "בסוף תבחר אם לשמור את התוצאה כרשימת כפתורים.")
                .setCancelable(false)
                .setPositiveButton("מהירה", (d, w) -> scan(false))
                .setNeutralButton("עמוקה, עם שמות", (d, w) -> scan(true))
                .setNegativeButton("בלי סריקה", (d, w) -> next())
                .show();
    }

    private void scan(boolean deep) {
        waitScan = true;
        sawScanning = false;
        scanAsked = System.currentTimeMillis();
        ctl.startScan(deep);
    }

    /** Called on every screen update: goes on once the scan and its "save?" question are over. */
    void tick(boolean scanDialogOpen) {
        if (!waitScan || step != 4) return;
        if (ctl.scanning) { sawScanning = true; return; }
        boolean gaveUp = !sawScanning && System.currentTimeMillis() - scanAsked > 20000;
        if ((sawScanning || gaveUp) && !scanDialogOpen && ctl.scanResult == null) {
            waitScan = false;
            ctl.core.post(this::next, 400);
        }
    }

    // ---------- 5 ----------
    private void area() {
        final String here = LocationTracker.get().area();
        final Store.PresetList l = store.lists.isEmpty() ? null : store.active();
        if (here == null || l == null || l.size() == 0) { next(); return; }
        new Glass.Builder(a)
                .setTitle(title("רשימה לפי אזור"))
                .setMessage("להפעיל לבד את הרשימה \"" + l.name + "\" כשאתה באזור הזה (כ־10 ק״מ מכאן)?\n\n"
                        + "כך אפשר לבנות רשימה לבית, לעבודה או לעיר אחרת, וכל אחת עולה לבד כשמגיעים אליה. "
                        + "לרשימה אחרת: לחיצה ארוכה על שם הרשימה.")
                .setCancelable(false)
                .setPositiveButton("כן", (d, w) -> {
                    for (Store.PresetList o : store.lists) if (here.equals(o.area)) o.area = "";
                    l.area = here;
                    store.save();
                    next();
                })
                .setNegativeButton("לא עכשיו", (d, w) -> next())
                .show();
    }

    // ---------- 6 ----------
    private void look() {
        final android.app.AlertDialog[] dl = new android.app.AlertDialog[1];
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        android.view.View g = ThemePicker.grid(a, ctl, store.theme, 4, t -> {
            if (dl[0] != null) dl[0].dismiss();
            a.switchTheme(t.id);
            next();
        });
        int p = Glass.dp(a, 20);
        g.setPadding(p, Glass.dp(a, 8), p, Glass.dp(a, 8));
        sv.addView(g);
        dl[0] = new Glass.Builder(a)
                .setTitle(title("איך הרדיו ייראה?"))
                .setView(sv)
                .setCancelable(false)
                .setPositiveButton("להשאיר כך", (d, w) -> next())
                .show();
        android.view.Window w = dl[0].getWindow();
        if (w != null) w.setLayout(Math.min(Glass.dp(a, 900), (int) (a.getResources().getDisplayMetrics().widthPixels * 0.92f)), -2);
    }

    // ---------- tips ----------
    /** A few tips, once, on a start after the first-start steps (not right after them). */
    void tips() {
        new Glass.Builder(a)
                .setTitle("כמה דברים שכדאי לדעת")
                .setMessage("• לחיצה ארוכה על כפתור: שמירה, שינוי שם, הזזה ומחיקה.\n\n"
                        + "• לחיצה שנייה על התחנה שמתנגנת: עוברת לתדר הבא שלה, אם הקליטה חלשה.\n\n"
                        + "• מקשי ההגה \"הבא\" ו\"הקודם\": עוברים בין הכפתורים ברשימה.\n\n"
                        + "• לחיצה על מספרי התדר (לא על הכפתורים): כיוון ידני לכל תדר שתרצה.\n\n"
                        + "• \"עוד תדר\": עובר לתדר אחר של אותה תחנה. לחיצה ארוכה עליו: כל התדרים שלה.\n\n"
                        + "אפשר להריץ את ההתחלה הזו שוב: הגדרות ← עזרה ונתונים.")
                .setCancelable(false)
                .setPositiveButton("הבנתי", null)
                .show();
    }
}
