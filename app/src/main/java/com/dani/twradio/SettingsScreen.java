package com.dani.twradio;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * One full-screen settings page: big rows (72 dp+), one short line each, switches on the
 * side. Replaces the nested pop-up menus, so it can be used at a glance while parked.
 */
final class SettingsScreen {
    private final MainActivity a;
    private final Store store;
    private final RadioCore core;
    private final Controller ctl;
    private final Theme T;
    private Dialog dlg;
    private LinearLayout list;

    SettingsScreen(MainActivity a, Controller ctl, Theme t) {
        this.a = a;
        this.ctl = ctl;
        this.store = ctl.store;
        this.core = RadioCore.get();
        this.T = t;
    }

    private int dp(float v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }

    void show() {
        dlg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(T.background[T.background.length - 1]);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(24), 0, dp(12), 0);
        TextView title = text("הגדרות", 28, T.text, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text("סגור", 22, T.accent, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(28), 0, dp(28), 0);
        close.setOnClickListener(v -> dlg.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(-2, dp(72)));
        root.addView(head, new LinearLayout.LayoutParams(-1, dp(80)));

        ScrollView sv = new ScrollView(a);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(24), 0, dp(24), dp(24));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        fill();
        dlg.setContentView(root);
        dlg.setOnDismissListener(d -> a.render());
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    private void refresh() { list.removeAllViews(); fill(); }

    private void fill() {
        section("קליטה");
        toggle("AF של הרדיו", "הרדיו עובר לבד לתדר אחר של אותה תחנה", core.afOn(), on -> ctl.setAfWanted(on));
        toggle("LOC: תחנות חזקות בלבד", "כבוי = הסריקה מוצאת גם תחנות חלשות", (core.statusFlags & 0x08) != 0,
                on -> core.write(RadioCore.MSG_STATUS, 4, on ? 1 : 0));
        toggle("REG: גרסה אזורית", "להישאר בגרסה האזורית של התחנה", core.regOn(), on -> core.setReg(on));
        toggle("מעבר אוטומטי לתדר חזק יותר", "כשהקליטה אובדת, האפליקציה עוברת לתדר אחר של התחנה", store.autoFollow,
                on -> { store.autoFollow = on; store.save(); });

        section("תצוגה");
        String[] dn = {"אוטומטי לפי השעה", "יום", "לילה"};
        action("ערכת נושא", T.title, () -> { dlg.dismiss(); a.chooseTheme(); });
        action("יום / לילה", dn[store.dayNight], () -> {
            store.dayNight = (store.dayNight + 1) % 3;
            store.save();
            dlg.dismiss();
            a.rebuild();
        });
        toggle("אנימציות", "תנועה עדינה בכפתורים ובמעברים", store.animations, on -> { store.animations = on; store.save(); });

        section("שליטה");
        toggle("מקשי ההגה עוברים בין הכפתורים", "הבא / הקודם = הכפתור הבא ברשימה", store.wheelControl,
                on -> { store.wheelControl = on; store.save(); });
        action("מיפוי מקשי ההגה", "לבחור מה עושה כל מקש", () -> a.startActivity(new Intent(a, KeysActivity.class)));
        toggle("בהדלקה: לחזור לתחנה האחרונה", "הרדיו נדלק עם הרכב, על מה שהתנגן", store.autoResume,
                on -> { store.autoResume = on; store.save(); });
        toggle("\"חזור\" משאיר את הרדיו דולק", "כבוי = \"חזור\" מכבה את הרדיו, כמו ברדיו המקורי", store.backKeepsPlaying,
                on -> { store.backKeepsPlaying = on; store.save(); });
        toggle("צבע לפי התחנה", "בערכת \"שידור\": התחנה שמתנגנת צובעת את הזוהר בצבע שלה", store.stationColors,
                on -> { store.stationColors = on; store.save(); });

        section("נתונים");
        action("גיבוי עכשיו", "קובץ בתיקייה Download/TwRadio (גיבוי אוטומטי נעשה כל יום)", () -> a.doBackup());
        action("שחזור מגיבוי", "כל התחנות והרשימות יוחלפו בגיבוי", () -> { dlg.dismiss(); a.startRestore(); });
        action("מחיקת כל התחנות", "אפשר לבטל מיד אחרי", () -> { dlg.dismiss(); a.confirmDeleteAll(); });

        section("מתקדם");
        action("אבחון הרדיו", "בדיקה של כל הפקודות מול הרדיו", () -> a.startActivity(new Intent(a, DiagActivity.class)));
        action("יומן תקשורת", "לשמירה ולשליחה כשמשהו לא עובד", () -> a.showLog());
        action("מדריך קצר", "איך משתמשים בכל דבר במסך", () -> a.showGuide());
        action("בדיקת גרסה חדשה", "גרסה " + versionName(), () -> a.checkUpdate());
    }

    // ---------------- rows ----------------
    interface OnToggle { void set(boolean on); }

    private void section(String name) {
        TextView t = text(name, 18, T.accent, true);
        t.setPadding(dp(4), dp(24), dp(4), dp(8));
        list.addView(t);
    }

    private LinearLayout row(String title, String line) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(80));
        r.setPadding(dp(20), dp(10), dp(20), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(T.card);
        r.setBackground(bg);
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(text(title, 21, T.text, true));
        if (line != null && !line.isEmpty()) txt.addView(text(line, 16, T.dim, false));
        r.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        list.addView(r, lp);
        return r;
    }

    private void toggle(String title, String line, boolean on, OnToggle cb) {
        LinearLayout r = row(title, line);
        final Switch sw = new Switch(a);
        sw.setChecked(on);
        sw.setScaleX(1.4f);
        sw.setScaleY(1.4f);
        sw.setOnCheckedChangeListener((b, v) -> cb.set(v));
        r.addView(sw, new LinearLayout.LayoutParams(dp(90), dp(56)));
        r.setOnClickListener(v -> sw.toggle());
    }

    private void action(String title, String value, Runnable r) {
        LinearLayout row = row(title, value);
        TextView arrow = text("‹", 30, T.dim, false);
        row.addView(arrow, new LinearLayout.LayoutParams(-2, -2));
        row.setOnClickListener(v -> r.run());
    }

    private String versionName() {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
}
