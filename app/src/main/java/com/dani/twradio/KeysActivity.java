package com.dani.twradio;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.TreeSet;

/**
 * Steering-wheel key mapping: press a key on the wheel, then choose what it does.
 * Only keys that the head unit forwards to radio apps (message 40449) show up here.
 */
public class KeysActivity extends Activity {

    private static final int BG = Color.rgb(10, 13, 20);
    private static final int CARD = Color.rgb(26, 32, 46);
    private static final int DIM = Color.rgb(150, 162, 185);
    private static final int ACCENT = Color.rgb(53, 224, 255);

    private Controller ctl;
    private LinearLayout list;
    private TextView hint;
    private boolean listening = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Glass.apply(Store.get(this));
        ctl = Controller.get(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(Glass.screenBackground(ctl.store));
        root.setPadding(dp(18), dp(12), dp(18), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text("מקשי ההגה", 24, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(pill("לחץ כאן ואז על מקש בהגה", () -> { listening = true; render(); }));
        top.addView(space());
        top.addView(pill("ברירת מחדל", () -> new Glass.Builder(this)
                .setMessage("להחזיר את כל המקשים להגדרה הרגילה?")
                .setPositiveButton("כן", (d, w) -> { ctl.store.keyMap.clear(); ctl.store.save(); render(); })
                .setNegativeButton("ביטול", null).show()));
        top.addView(space());
        top.addView(pill("סגור", this::finish));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        hint = text("", 15, DIM, false);
        hint.setGravity(Gravity.START);
        hint.setPadding(0, dp(6), 0, dp(8));
        root.addView(hint);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        Glass.restyle(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        WakeReturn.get(this).onResume(this);
        ctl.keyLearner = code -> {
            if (!listening) return false; // not listening: the key acts normally
            learned(code);
            return true;
        };
        render();
    }

    @Override
    protected void onStop() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        WakeReturn.get(this).onStop(this, pm == null || pm.isInteractive());
        super.onStop();
    }

    @Override
    protected void onPause() {
        ctl.keyLearner = null;
        super.onPause();
    }

    private void learned(int code) {
        listening = false;
        render();
        choose(code);
    }

    private void choose(final int code) {
        String[] labels = new String[Controller.ACTIONS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = Controller.ACTIONS[i][1];
        new Glass.Builder(this)
                .setTitle("מה יעשה מקש " + code + "?")
                .setItems(labels, (d, w) -> {
                    ctl.store.keyMap.put(code, Controller.ACTIONS[w][0]);
                    ctl.store.save();
                    render();
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    private static String label(String action) {
        if (action == null) return "לא מוגדר";
        for (String[] a : Controller.ACTIONS) if (a[0].equals(action)) return a[1];
        return action;
    }

    private void render() {
        hint.setText(listening
                ? "ממתין… לחץ עכשיו על המקש בהגה."
                : "לחץ על שורה כדי לשנות את הפעולה, או על הכפתור למעלה ואז על מקש בהגה כדי להוסיף מקש. "
                + "מקשים שהמערכת לא מעבירה לאפליקציות רדיו (למשל עוצמת שמע) לא יופיעו.");
        hint.setTextColor(listening ? ACCENT : DIM);
        list.removeAllViews();
        TreeSet<Integer> codes = new TreeSet<>(ctl.store.keyMap.keySet());
        for (int c : new int[]{3, 4, 9, 10}) codes.add(c);
        for (final int code : codes) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            GradientDrawable g = new GradientDrawable();
            g.setColor(CARD);
            g.setCornerRadius(dp(14));
            row.setBackground(g);
            TextView k = text("מקש " + code, 18, Color.WHITE, true);
            row.addView(k, new LinearLayout.LayoutParams(dp(120), -2));
            boolean custom = ctl.store.keyMap.containsKey(code);
            TextView a = text(label(ctl.actionFor(code)) + (custom ? "" : "  (רגיל)"), 18, custom ? ACCENT : DIM, false);
            a.setGravity(Gravity.START);
            row.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(v -> choose(code));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, 0, 0, dp(8));
            list.addView(row, lp);
        }
        Glass.restyle(list);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView pill(String s, Runnable r) {
        TextView t = text(s, 16, Color.WHITE, true);
        t.setPadding(dp(18), dp(8), dp(18), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(22));
        t.setBackground(g);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private View space() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        return v;
    }
}
