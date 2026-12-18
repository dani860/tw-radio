package com.dani.twradio;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Settings in the one clean line (see Glass): flat cards, no lines, with tabs on the side (right, in Hebrew order): one
 * subject on screen at a time, no long scroll. Same line as the main screen: glass
 * cards with a light rim, IBM Plex Sans Hebrew, one accent. The "מראה" tab holds the
 * personal look with a live, small copy of the main screen above it.
 */
final class SettingsScreen {
    private final MainActivity a;
    private final Store store;
    private final RadioCore core;
    private final Controller ctl;
    private final Theme T;
    private Dialog dlg;
    private LinearLayout rail, list;
    private FrameLayout previewBox;
    private View preview;
    /** A theme picked in "תצוגה": only the preview shows it; the main screen changes when Settings closes. */
    private String pickedTheme;
    /** Day / night changed: the main screen is rebuilt when Settings closes, not while it is open. */
    private boolean rebuildOnClose;

    private String shownTheme() { return pickedTheme != null ? pickedTheme : T.id; }

    /** The preview keeps the exact shape of the app's own area on this screen (e.g. 1280 × 600), only smaller. */
    private final class ScreenShaped extends FrameLayout {
        ScreenShaped() { super(a); }
        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            View screen = a.findViewById(android.R.id.content);
            float ratio = screen != null && screen.getWidth() > 0 ? screen.getHeight() / (float) screen.getWidth() : 600f / 1280f;
            int maxW = dp(720);
            if (w > maxW) w = maxW;
            int h = Math.round(w * ratio);
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    private void previewActive(boolean on) {
        if (preview instanceof BroadcastView) ((BroadcastView) preview).setActive(on);
        else if (preview instanceof ClassicView) ((ClassicView) preview).setActive(on);
    }

    private void previewRender() {
        if (preview instanceof BroadcastView) ((BroadcastView) preview).render();
        else if (preview instanceof ClassicView) ((ClassicView) preview).render();
        if (preview != null) preview.invalidate();
    }
    /** Kept between openings, so Settings reopens where it was (e.g. after a theme change). */
    private static int tab = 0;

    // Five subjects; every setting lives in exactly one of them.
    private static final String[] TABS = {"תחנות", "קליטה", "תצוגה", "רכב", "עזרה וגיבוי"};
    private static final String[] TAB_LINES = {"סריקה, תחנות מובנות, ישראליות", "AF, LOC, מעבר תדר", "ערכה, צבע, זוהר ותנועה",
            "הגה, הדלקה, הנמכה בניווט", "יומן, גיבוי, התחלה מחדש"};

    SettingsScreen(MainActivity a, Controller ctl, Theme t) {
        this.a = a;
        this.ctl = ctl;
        this.store = ctl.store;
        this.core = RadioCore.get();
        this.T = t;
    }

    private int dp(float v) { return Glass.dp(a, v); }

    private int accent() { return Glass.accent(store); }

    void show() {
        dlg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(Glass.screenBackground(store));
        root.setPadding(dp(28), dp(8), dp(28), dp(24));

        // header: title, close
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Glass.text(a, "הגדרות", 24, "semibold", Glass.INK);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = Glass.closeButton(a);
        close.setOnClickListener(v -> dlg.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, dp(80));
        hl.bottomMargin = dp(12);
        root.addView(head, hl);

        // body: tabs on the right, the chosen subject beside them
        LinearLayout body = new LinearLayout(a);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rail = new LinearLayout(a);
        rail.setOrientation(LinearLayout.VERTICAL);
        ScrollView railScroll = new ScrollView(a);
        railScroll.setVerticalScrollBarEnabled(false);
        railScroll.addView(rail);
        body.addView(railScroll, new LinearLayout.LayoutParams(dp(250), -1));

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(4), 0, dp(4), dp(8));
        sv.addView(list);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -1, 1f);
        cl.setMarginStart(dp(24));
        body.addView(sv, cl);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        fillRail();
        fill();
        dlg.setContentView(root);
        dlg.setOnDismissListener(d -> {
            if (reopening) return;
            previewActive(false);
            if (pickedTheme != null && !pickedTheme.equals(store.theme)) { a.switchTheme(pickedTheme); pickedTheme = null; rebuildOnClose = false; }
            else if (rebuildOnClose) { rebuildOnClose = false; a.rebuild(); }
            a.render();
        });
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    private boolean reopening;

    /** Settings drawn again in the new colours, on the same tab, keeping what was chosen. */
    private void restyle() {
        reopening = true;
        previewActive(false);
        SettingsScreen again = new SettingsScreen(a, ctl, T);
        again.pickedTheme = pickedTheme;
        again.rebuildOnClose = rebuildOnClose;
        again.show();
        a.getWindow().getDecorView().post(dlg::dismiss);
    }

    private void fillRail() {
        rail.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            boolean on = i == tab;
            LinearLayout t = new LinearLayout(a);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(20), dp(10), dp(20), dp(10));
            t.setMinimumHeight(dp(72));
            if (on) {
                // the chosen tab: a tint and a thin accent bar on its side
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(14));
                g.setColor((accent() & 0x00FFFFFF) | (Glass.skin.dark ? 0x2E000000 : 0x1F000000));
                GradientDrawable bar = new GradientDrawable();
                bar.setCornerRadius(dp(2));
                bar.setColor(accent());
                android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{g, bar});
                ld.setLayerGravity(1, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
                ld.setLayerWidth(1, dp(4));
                ld.setLayerHeight(1, dp(34));
                ld.setLayerInsetRight(1, dp(6));
                t.setBackground(ld);
            } else t.setBackground(null);
            TextView n = Glass.text(a, TABS[i], 19, on ? "semibold" : "medium", on ? Glass.INK : Glass.SOFT);
            t.addView(n);
            TextView l = Glass.text(a, TAB_LINES[i], 14, "regular", Glass.DIM);
            l.setPadding(0, dp(6), 0, 0);
            t.addView(l);
            t.setOnClickListener(v -> { tab = idx; fillRail(); fill(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(4);
            rail.addView(t, lp);
        }
    }

    private void fill() {
        list.removeAllViews();
        previewActive(false); preview = null;
        switch (tab) {
            case 0: stations(); break;
            case 1: reception(); break;
            case 2: look(); break;
            case 3: control(); divider(); sound(); break;
            default: advanced(); divider(); data();
        }
    }

    // ---------------------------------------------------------------- tabs
    private void look() {
        boolean broadcast = Theme.BROADCAST.equals(shownTheme());
        {
            // a live copy of the main screen, so each change shows at once, in the screen's own proportions
            previewBox = new ScreenShaped();
            previewBox.setBackground(Glass.panel(a, 18));
            previewBox.setPadding(dp(2), dp(2), dp(2), dp(2));
            if (broadcast) {
                BroadcastView bv = new BroadcastView(a, ctl);
                bv.setPreview(true);
                preview = bv;
            } else {
                ClassicView cv = new ClassicView(a, ctl, shownTheme(), Theme.isNight(store));
                cv.setPreview(true);
                preview = cv;
            }
            previewBox.addView(preview, new FrameLayout.LayoutParams(-1, -1));
            previewBox.setClipToOutline(true);
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
            pl.gravity = Gravity.CENTER_HORIZONTAL;
            pl.bottomMargin = dp(14);
            list.addView(previewBox, pl);
            previewRender();
            previewActive(true);
        }
        header("ערכת נושא");
        list.addView(ThemePicker.grid(a, ctl, shownTheme(), 4, t -> {
            if (t.id.equals(shownTheme())) return;
            // only the preview changes now; the screen behind follows when Settings closes
            pickedTheme = t.id;
            if (Theme.BASE.equals(t.id))
                android.widget.Toast.makeText(a, "אפשר לבחור כאן למטה שורה אחת של כפתורים במקום שתיים", android.widget.Toast.LENGTH_LONG).show();
            fill();
        }), new LinearLayout.LayoutParams(-1, -2));
        dialogColors();
        if (Theme.BASE.equals(shownTheme()))
            toggle("שורה אחת של כפתורים", "במקום שתי שורות: כפתורים גדולים יותר, פחות בכל מסך", store.baseOneRow,
                    on -> { store.baseOneRow = on; store.save(); rebuildOnClose = true; previewRender(); });
        divider();
        int dnNow = 0;
        for (int i = 0; i < Theme.DAY_NIGHT_ORDER.length; i++) if (Theme.DAY_NIGHT_ORDER[i] == store.dayNight) dnNow = i;
        choice("יום / לילה", "\"כמו המסך\" עוקב אחרי מצב הלילה של המערכת", Theme.DAY_NIGHT_NAMES, dnNow, v -> {
            store.dayNight = Theme.DAY_NIGHT_ORDER[v];
            store.save();
            rebuildOnClose = true;
            fill();
        });
        if (broadcast) {
            swatches("צבע הדגשה", "המחוג, הכפתור שמתנגן, הלשונית הפעילה",
                    new int[]{0xFF38E1FF, 0xFFFF9A3C, 0xFFA64BFF, 0xFF5BE39B, 0xFFFF5470, 0xFFF2F6FA},
                    new String[]{"תכלת", "ענבר", "סגול", "ירוק", "אדום", "לבן"});
            toggle("צבע לפי התחנה", "התחנה שמתנגנת צובעת את הזוהר בצבע שלה", store.stationColors,
                    on -> { store.stationColors = on; changed(); });
            choice("עוצמת הזוהר", "כמה אור יש מסביב לכפתורים ולמחוג", new String[]{"עדין", "רגיל", "חזק"},
                    store.glowLevel, v -> { store.glowLevel = v; changed(); });
            choice("תנועה", "האור שזז ברקע והמסגרת המשנה צבע", new String[]{"מלאה", "עדינה", "בלי תנועה"},
                    store.motion, v -> { store.motion = v; changed(); previewActive(true); });
            toggle("שמות ליד הסמלים", "\"הגדרות\", \"תחנות\", \"סריקה\" ליד הסמלים", store.iconLabels,
                    on -> { store.iconLabels = on; changed(); });
            toggle("כפתורים גדולים", "4 כפתורים במסך במקום 5, קל יותר ללחוץ בנסיעה", store.bigButtons,
                    on -> { store.bigButtons = on; changed(); });
            toggle("תדר גדול", "התדר במרכז המסך, עוד יותר גדול", store.bigFreq,
                    on -> { store.bigFreq = on; changed(); });
        } else {
            toggle("תנועה", "תנועה עדינה בכפתורים ובמעברים", store.animations, on -> { store.animations = on; store.save(); });
            note("ההתאמה האישית המלאה (צבע, זוהר, תנועה, גדלים) שייכת לערכת \"שידור\".");
        }
    }

    private static String[] marked(String[] opts, String cur) {
        String[] out = new String[opts.length];
        for (int i = 0; i < opts.length; i++) out[i] = (opts[i].equals(cur) ? "✓  " : "") + opts[i];
        return out;
    }

    private void reception() {
        toggle("מעבר לבד בין תדרי התחנה (AF)", "הרדיו עובר לבד לתדר אחר של אותה תחנה", core.afOn(), on -> ctl.setAfWanted(on));
        toggle("רק תחנות חזקות (LOC)", "כבוי = הסריקה מוצאת גם תחנות חלשות", (core.statusFlags & 0x08) != 0,
                on -> core.setLoc(on));
        toggle("להישאר בשידור האזורי (REG)", "להישאר בגרסה האזורית של התחנה", core.regOn(), on -> core.setReg(on));
        toggle("לעבור לבד לתדר חזק יותר", "כשהקליטה אובדת, האפליקציה עוברת לתדר אחר של התחנה", store.autoFollow,
                on -> { store.autoFollow = on; store.save(); });
        note("שם לתדר בלי שם מגיע ממפת התדרים הארצית לפי האזור שלך, ומסומן \"כנראה\" עד שהתחנה עצמה מאשרת.");
        // the area that the answers "זה X? כן / לא" are kept for
        String now = Store.zone();
        String shown = "?".equals(now) ? "לא ידוע (אין מיקום)" : (now.startsWith("g") ? "לפי המיקום" : now);
        java.util.List<String> names = new java.util.ArrayList<>();
        names.add("לפי המיקום");
        for (Seed.Region r : Seed.REGIONS) if (!names.contains(r.name)) names.add(r.name);
        final String[] opts = names.toArray(new String[0]);
        String cur = Store.manualZone == null || Store.manualZone.isEmpty() ? "לפי המיקום" : Store.manualZone;
        action("האזור שלי", "עכשיו: " + shown + ". לפיו נשמרות התשובות \"זה X? כן / לא\". נגיעה: לבחור אזור ביד", () ->
                new Glass.Builder(a)
                        .setTitle("האזור שלי")
                        .setItems(marked(opts, cur), (d, w) -> {
                            Store.manualZone = w == 0 ? "" : opts[w];
                            store.save();
                            fill();
                        })
                        .setNegativeButton("ביטול", null)
                        .show());
    }

    private void stations() {
        action("סריקה", "בודקת מה נקלט אצלך; כל תדר מתחבר לתחנה שלו", () -> { dlg.dismiss(); a.confirmScan(); });
        action("כל התחנות", "כולל התחנות המובנות. שם אפשר גם לבחור תחנות לרשימה חדשה", () -> { dlg.dismiss(); a.showDirectory(); });
        toggle("רק תחנות ישראליות", "לפי קוד התחנה (RDS): תחנה שרשומה מחוץ לישראל לא תופיע בסריקה וברשימות. תחנה בלי קוד תמיד נשארת", store.israelOnly,
                on -> { store.israelOnly = on; store.save(); });
        int gone = store.removedBuiltIn.size();
        action("להחזיר תחנות שמחקתי", gone == 0 ? "כל התחנות המובנות נמצאות" : gone + " תחנות מובנות נמחקו; להחזיר אותן",
                () -> {
                    store.restoreBuiltIn();
                    a.toastDialog("התחנות המובנות חזרו ל\"כל התחנות\".");
                    fill();
                });
        note("התחנות הישראליות המוכרות שמורות באפליקציה מההתחלה, עם השמות וכל התדרים. תחנה שמחקת לא חוזרת לבד.");
        note("רשימה לפי אזור: לחיצה ארוכה על שם הרשימה ← \"להפעיל לבד כשאני באזור הזה\".");
    }

    private void sound() {
        toggle("להנמיך בזמן הוראות ניווט", "כשאפליקציית ניווט משמיעה הנחיה, הרדיו יורד ואז חוזר", store.duckNav,
                on -> { store.duckNav = on; changed(); NavDuck.get(a).apply(store); });
        choice("כמה להנמיך", "עוצמת הרדיו בזמן ההנחיה, מתוך הרגילה", new String[]{"20%", "30%", "50%"},
                store.duckPercent <= 20 ? 0 : store.duckPercent >= 50 ? 2 : 1,
                v -> { store.duckPercent = v == 0 ? 20 : v == 2 ? 50 : 30; changed(); });
        note("זה עובד דרך עוצמת המערכת. אם ברדיו שלך גם ההנחיה עצמה נחלשת, אפשר לכבות כאן ולהשתמש בהגדרת \"עירבוב ניווט\" של הרדיו.");
    }

    private void control() {
        toggle("מקשי ההגה: תחנה הבאה וקודמת", "הבא / הקודם = הכפתור הבא ברשימה", store.wheelControl,
                on -> { store.wheelControl = on; store.save(); });
        action("מיפוי מקשי ההגה", "לבחור מה עושה כל מקש", () -> a.startActivity(new Intent(a, KeysActivity.class)));
        toggle("בהדלקת הרכב: לפתוח את הרדיו הזה", "אם היא הייתה על המסך כשכיבית את הרכב, היא תחזור במקום הרדיו המקורי", store.returnToApp,
                on -> {
                    store.returnToApp = on;
                    store.save();
                    if (on && !WakeReturn.canOpenFromBackground(a)) askOverlay();
                });
        if (store.returnToApp && !WakeReturn.canOpenFromBackground(a))
            action("לאשר \"הצגה מעל אפליקציות אחרות\"", "בלי האישור הזה אנדרואיד לא מרשה לאפליקציה לחזור לבד למסך", this::askOverlay);
        toggle("בהדלקת הרכב: התחנה האחרונה", "הרדיו נדלק עם הרכב, על מה שהתנגן", store.autoResume,
                on -> { store.autoResume = on; store.save(); });
        toggle("\"חזור\" לא מכבה את הרדיו", "כבוי = \"חזור\" מכבה את הרדיו, כמו ברדיו המקורי", store.backKeepsPlaying,
                on -> { store.backKeepsPlaying = on; store.save(); });
    }

    private void data() {
        action("גיבוי עכשיו", "קובץ בתיקייה Download/TwRadio (גיבוי אוטומטי נעשה כל יום)", () -> a.doBackup());
        action("שחזור מגיבוי", "כל התחנות והרשימות יוחלפו בגיבוי", () -> { dlg.dismiss(); a.startRestore(); });
        action("מחיקת כל התחנות", "אפשר לבטל מיד אחרי", () -> { dlg.dismiss(); a.confirmDeleteAll(); });
    }

    private void advanced() {
        action("השם שלך ביומנים", store.userName.isEmpty() ? "לא חובה: כדי שהמפתח ידע של מי היומן" : store.userName, () -> {
            android.widget.EditText e = new android.widget.EditText(a);
            e.setText(store.userName);
            e.setSingleLine(true);
            new Glass.Builder(a).setTitle("השם שלך ביומנים").setView(e)
                    .setPositiveButton("שמור", (d, w) -> { store.userName = e.getText().toString().trim(); store.save(); })
                    .setNegativeButton("ביטול", null).show();
        });
        toggle("סימולציה (למפתחים בלבד)", "רדיו מדומה עם תחנות, שמות וטקסט, לבדיקת המסכים במחשב בלי רדיו אמיתי. לא לרכב", RadioCore.get().simulation(),
                on -> RadioCore.get().setSimulation(on));
        action("בדיקת הרדיו", "בדיקה של כל הפקודות מול הרדיו", () -> a.startActivity(new Intent(a, DiagActivity.class)));
        action("יומן", "לשמירה ולשליחה כשמשהו לא עובד", () -> a.showLog());
        action("מדריך קצר", "איך משתמשים בכל דבר במסך", () -> a.showGuide());
        action("בדיקת גרסה חדשה", "גרסה " + versionName(), () -> a.checkUpdate());
        action("קבצי הרדיו של המכשיר (למפתח)", "למפתח: הרדיו המקורי והשירות שלו, בקובץ אחד (אפשר לדיסק און קי)", () -> SystemFiles.start(a));
        action("להריץ שוב את צעדי הפתיחה", "אשף הפתיחה: בדיקה, הרשאות, תחנות ומראה", () -> { dlg.dismiss(); a.startWizard(); });
    }

    private void askOverlay() {
        try {
            a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + a.getPackageName())));
        } catch (Exception e) {
            a.toastDialog("לא נפתח מסך האישור. אפשר לאשר ידנית: הגדרות ← אפליקציות ← רדיו ← הצגה מעל אפליקציות אחרות.");
        }
    }

    private void changed() {
        store.save();
        Glass.apply(store);
        previewRender();
    }

    // ---------------------------------------------------------------- rows
    interface OnToggle { void set(boolean on); }
    interface OnChoice { void set(int v); }

    private LinearLayout row(String title, String line) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(72));
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Glass.text(a, title, 17, "semibold", Glass.INK));
        if (line != null && !line.isEmpty()) {
            TextView l = Glass.text(a, line, 14, "regular", Glass.DIM);
            l.setPadding(0, dp(5), 0, 0);
            l.setLineSpacing(dp(2), 1f);
            txt.addView(l);
        }
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setBackground(rowFace());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(6);
        list.addView(r, lp);
        return r;
    }

    /** No lines between subjects: space instead. */
    private void divider() {
        View d = new View(a);
        list.addView(d, new LinearLayout.LayoutParams(-1, dp(18)));
    }

    /** A row is a flat card in the panel colour, a little darker while pressed. */
    private android.graphics.drawable.Drawable rowFace() {
        GradientDrawable up = new GradientDrawable();
        up.setCornerRadius(dp(14));
        up.setColor(Glass.FACE_TOP);
        GradientDrawable down = new GradientDrawable();
        down.setCornerRadius(dp(14));
        down.setColor(Glass.mix(Glass.FACE_TOP, Glass.skin.dark ? 0xFFFFFFFF : 0xFF000000, 0.07f));
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, down);
        s.addState(new int[]{}, up);
        return s;
    }

    private void header(String s) {
        TextView t = Glass.text(a, s, 14, "medium", Glass.DIM);
        t.setPadding(dp(16), dp(14), dp(16), dp(10));
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void toggle(String title, String line, boolean on, OnToggle cb) {
        LinearLayout r = row(title, line);
        final Toggle sw = new Toggle(a, on, accent());
        r.addView(sw, new LinearLayout.LayoutParams(dp(60), dp(34)));
        r.setOnClickListener(v -> { sw.on = !sw.on; sw.invalidate(); cb.set(sw.on); });
    }

    private void action(String title, String value, Runnable run) {
        LinearLayout r = row(title, value);
        r.addView(Glass.text(a, "‹", 26, "light", Glass.DIM), new LinearLayout.LayoutParams(-2, -2));
        r.setOnClickListener(v -> run.run());
    }

    private void choice(String title, String line, String[] options, int current, OnChoice cb) {
        LinearLayout r = row(title, line);
        // a segmented control: one track, the chosen part filled
        LinearLayout seg = new LinearLayout(a);
        seg.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(dp(12));
        track.setColor(Glass.skin.dark ? 0x14FFFFFF : 0x0F000000);
        seg.setBackground(track);
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        final TextView[] items = new TextView[options.length];
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            TextView t = Glass.text(a, options[i], 16, i == current ? "semibold" : "regular", i == current ? Glass.ACC_INK : Glass.DIM);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(16), 0, dp(16), 0);
            t.setBackground(segFace(i == current));
            t.setOnClickListener(v -> {
                for (int k = 0; k < items.length; k++) {
                    items[k].setBackground(segFace(k == idx));
                    items[k].setTextColor(k == idx ? Glass.ACC_INK : Glass.DIM);
                    items[k].setTypeface(Glass.font(a, k == idx ? "semibold" : "regular"));
                }
                cb.set(idx);
            });
            items[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(44));
            seg.addView(t, lp);
        }
        r.addView(seg, new LinearLayout.LayoutParams(-2, -2));
    }

    private android.graphics.drawable.Drawable segFace(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(on ? accent() : 0);
        return g;
    }

    /** The colour of the windows and of Settings: the theme's own, or one of these. At once. */
    private void dialogColors() {
        final int[] colors = {0, 0xFF2F6FE0, 0xFF0D8A80, 0xFFE0913A, 0xFF8A4BD6, 0xFFC2334A, 0xFF5A6B80};
        String[] names = {"של הערכה", "כחול", "טורקיז", "ענבר", "סגול", "אדום", "אפור"};
        LinearLayout r = row("צבע החלונות וההגדרות", "הערכה עצמה נשארת בצבעים שלה");
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < colors.length; i++) {
            final int col = colors[i];
            View d = new View(a);
            d.setContentDescription(names[i]);
            boolean on = store.dialogColor == col;
            if (col == 0) {
                // "the theme's own": half its accent, half its page
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Glass.CYAN, Glass.skin.dark ? 0xFF20262E : 0xFFF2F2F2});
                g.setShape(GradientDrawable.OVAL);
                if (on) g.setStroke(dp(4), Glass.INK); else g.setStroke(dp(1), Glass.DIM);
                d.setBackground(g);
            } else d.setBackground(swatch(col, on));
            d.setOnClickListener(v -> {
                store.dialogColor = col;
                changed();
                restyle();       // Settings itself takes the new colour now, not after closing
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
            if (i > 0) lp.setMarginStart(dp(8));
            box.addView(d, lp);
        }
        r.addView(box, new LinearLayout.LayoutParams(-2, -2));
    }

    private void swatches(String title, String line, int[] colors, String[] names) {
        LinearLayout r = row(title, line);
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER_VERTICAL);
        final View[] dots = new View[colors.length];
        for (int i = 0; i < colors.length; i++) {
            final int col = colors[i];
            View d = new View(a);
            d.setContentDescription(names[i]);
            d.setBackground(swatch(col, (store.accentColor | 0xFF000000) == col));
            d.setOnClickListener(v -> {
                store.accentColor = col;
                for (int k = 0; k < dots.length; k++) dots[k].setBackground(swatch(colors[k], colors[k] == col));
                changed();
                restyle();
            });
            dots[i] = d;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            if (i > 0) lp.setMarginStart(dp(10));
            box.addView(d, lp);
        }
        r.addView(box, new LinearLayout.LayoutParams(-2, -2));
    }

    private GradientDrawable swatch(int col, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(col);
        if (on) g.setStroke(dp(4), Glass.INK);
        return g;
    }

    private void note(String s) {
        TextView t = Glass.text(a, s, 14, "regular", Glass.DIM);
        t.setPadding(dp(16), dp(8), dp(16), dp(12));
        t.setLineSpacing(dp(3), 1f);
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private String versionName() {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** A glass switch: a capsule with a light knob; on = accent. */
    static final class Toggle extends View {
        boolean on;
        private final int accent;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Toggle(Context c, boolean on, int accent) {
            super(c);
            this.on = on;
            this.accent = accent;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            // a real switch: the track filled with the accent when on, a white knob
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? accent : (Glass.skin.dark ? 0x33FFFFFF : 0x29000000));
            c.drawRoundRect(0, 0, w, h, r, r, p);
            float kx = on ? w - r : r;   // the canvas is left-to-right; "on" sits on the left in Hebrew
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) kx = on ? r : w - r;
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(h / 10f, 0, h / 20f, 0x40000000);
            c.drawCircle(kx, r, r - h * 0.12f, p);
            p.clearShadowLayer();
        }
    }
}
