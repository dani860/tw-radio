package com.dani.twradio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Screen that runs {@link Diagnostics} and shows each check's result. */
public class DiagActivity extends Activity implements Diagnostics.Listener {

    /** Kept across screen openings so the log export can include the last report. */
    static Diagnostics diag;

    private static final int BG = Color.rgb(10, 13, 20);
    private static final int CARD = Color.rgb(26, 32, 46);
    private static final int TEXT = Color.WHITE;
    private static final int DIM = Color.rgb(150, 162, 185);
    private static final int OK = Color.rgb(0, 200, 150);
    private static final int BAD = Color.rgb(255, 110, 90);
    private static final int RUN = Color.rgb(255, 185, 70);
    private static final int INFO = Color.rgb(100, 170, 255);

    private LinearLayout list;
    private TextView runBtn;
    private RadioCore core;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Glass.apply(Store.get(this));
        // Android 9 and older: ask to write to Download, so the log is easy to find
        if (android.os.Build.VERSION.SDK_INT < 29 && android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7);
        core = RadioCore.get();
        if (diag == null) diag = new Diagnostics(Controller.get(this));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackground(Glass.screenBackground(null));
        root.setPadding(dp(18), dp(12), dp(18), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("אבחון הרדיו", 24, TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        runBtn = pill("הפעל בדיקה", OK, () -> {
            if (diag.running) diag.cancel(); else diag.start();
        });
        top.addView(runBtn);
        top.addView(space(dp(10)));
        top.addView(pill("שמור יומן לקובץ", CARD, this::export));
        top.addView(space(dp(10)));
        top.addView(pill("סגור", CARD, this::finish));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(56)));

        TextView note = text("הבדיקה לוקחת כחצי דקה. היא זזה לתדרים סמוכים ומחפשת תחנה, ובסוף חוזרת לתדר שהיה. כדאי להריץ אותה כשמכוונים לתחנה עם שם (RDS).",
                14, DIM, false);
        note.setGravity(Gravity.START);
        note.setPadding(0, dp(4), 0, dp(8));
        root.addView(note);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        Glass.restyle(root);
        render();
        firstRun = getIntent().getBooleanExtra(EXTRA_FIRST, false);
        if (firstRun && !diag.running) root.postDelayed(diag::start, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        WakeReturn.get(this).onResume(this);
        diag.setListener(this);
        core.setForeground(true);
        core.takeAudio();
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
        diag.setListener(null);
        core.setForeground(false);
        super.onPause();
    }

    @Override public void onUpdate() { render(); }

    @Override public void onDone() {
        render();
        // first run: the check is done, now the log goes to the developer
        if (firstRun) { firstRun = false; export(); }
    }

    private void render() {
        if (list == null) return;
        runBtn.setText(diag.running ? "עצור" : "הפעל בדיקה");
        list.removeAllViews();
        for (Diagnostics.Item it : diag.items) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            row.setBackground(round(CARD, dp(14), 0));

            int color = colorOf(it.state);
            TextView st = text(label(it.state), 14, color, true);
            st.setPadding(dp(10), dp(3), dp(10), dp(3));
            st.setBackground(round(Color.TRANSPARENT, dp(10), color));
            row.addView(st, new LinearLayout.LayoutParams(dp(86), -2));

            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.setPadding(dp(14), 0, 0, 0);
            TextView t = text(it.title, 18, TEXT, true);
            t.setGravity(Gravity.START);
            txt.addView(t);
            if (!it.detail.isEmpty()) {
                TextView d = text(it.detail, 14, DIM, false);
                d.setGravity(Gravity.START);
                d.setTextIsSelectable(true);
                txt.addView(d);
            }
            row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, 0, 0, dp(8));
            list.addView(row, lp);
        }
    }

    static final String EXTRA_FIRST = "firstRun";
    private static final int REQ_SAVE = 21;
    private boolean firstRun;
    private String pendingText;

    /** Saving the log: a place the user picks, the Download folder, or sharing it. */
    private void export() {
        final String text = LogExport.text(this, diag.startedAt > 0 ? diag.report() : null);
        final boolean online = LogSender.available();
        String[] items = online
                ? new String[]{"שלח למפתח עכשיו (דרך האינטרנט)", "שמור במקום שאבחר (למשל דיסק און קי)", "שמור בתיקיית ההורדות", "שלח / שתף (וואטסאפ, מייל, בלוטות׳…)"}
                : new String[]{"שמור במקום שאבחר (למשל דיסק און קי)", "שמור בתיקיית ההורדות", "שלח / שתף (וואטסאפ, מייל, בלוטות׳…)"};
        new Glass.Builder(this)
                .setTitle(firstRun ? "שליחת היומן למפתח" : "שמירת היומן")
                .setItems(items, (d, w) -> {
                    if (online) w--;
                    if (w < 0) sendOnline(text);
                    else if (w == 0) pickPlace(text);
                    else if (w == 1) saveDownloads();
                    else share(text);
                })
                .show();
    }

    private void sendOnline(String text) {
        final android.app.AlertDialog wait = new Glass.Builder(this).setMessage("שולח את היומן…").setCancelable(false).show();
        LogSender.send(this, text, err -> {
            wait.dismiss();
            new Glass.Builder(this)
                    .setMessage(err == null ? "היומן נשלח למפתח. תודה!" : "השליחה לא הצליחה: " + err + "\nאפשר לשמור לקובץ במקום.")
                    .setPositiveButton("אישור", null).show();
        });
    }

    private void pickPlace(String text) {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TITLE, LogExport.name());
            pendingText = text;
            startActivityForResult(i, REQ_SAVE);
        } catch (Exception e) {
            // some units have no file picker: fall back to the Download folder
            saveDownloads();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SAVE || res != RESULT_OK || data == null || data.getData() == null || pendingText == null) return;
        String msg;
        try {
            LogExport.writeTo(this, data.getData(), pendingText);
            msg = "היומן נשמר. אפשר לשלוח אותו למפתח.";
        } catch (Exception e) {
            msg = "שמירת היומן נכשלה: " + e;
        }
        pendingText = null;
        new Glass.Builder(this).setMessage(msg).setPositiveButton("אישור", null).show();
    }

    private void share(String text) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "יומן אבחון רדיו · " + android.os.Build.MODEL);
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "שליחת היומן"));
        } catch (Exception e) {
            new Glass.Builder(this).setMessage("אין במכשיר אפליקציה לשליחה. אפשר לשמור את היומן לקובץ.")
                    .setPositiveButton("אישור", null).show();
        }
    }

    private void saveDownloads() {
        String msg;
        try {
            String where = LogExport.save(this, diag.startedAt > 0 ? diag.report() : null);
            msg = "היומן נשמר בקובץ:\n" + where;
        } catch (Exception e) {
            msg = "שמירת היומן נכשלה: " + e;
        }
        new Glass.Builder(this).setMessage(msg).setPositiveButton("אישור", null).show();
    }

    private static String label(Diagnostics.State s) {
        switch (s) {
            case RUN: return "בודק…";
            case PASS: return "תקין";
            case FAIL: return "לא עובד";
            case INFO: return "מידע";
            default: return "ממתין";
        }
    }

    private static int colorOf(Diagnostics.State s) {
        switch (s) {
            case RUN: return RUN;
            case PASS: return OK;
            case FAIL: return BAD;
            case INFO: return INFO;
            default: return DIM;
        }
    }

    // ---------- view helpers ----------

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
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView pill(String s, int bg, Runnable r) {
        TextView t = text(s, 17, TEXT, true);
        t.setPadding(dp(20), dp(8), dp(20), dp(8));
        t.setBackground(round(bg, dp(22), 0));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private View space(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, 1));
        return v;
    }
}
