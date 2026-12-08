package com.dani.twradio;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.tw.john.TWUtil;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Test app for the TopWay (TS10) radio.
 * Talks to the MCU through android.tw.john.TWUtil, using the same message
 * IDs the stock com.tw.radio app uses.
 */
public class MainActivity extends Activity {

    // Message IDs (taken from the stock radio app)
    static final int MSG_RADIO_STATUS = 1025;   // 0x0401: commands / status
    static final int MSG_RADIO_PRESET = 1026;   // 0x0402: go to preset / preset list
    static final int MSG_RADIO_SETTING = 1028;  // 0x0404
    static final int MSG_RADIO_PS = 1029;       // 0x0405: RDS station name
    static final int MSG_RADIO_RT = 1030;       // 0x0406
    static final int MSG_SOURCE = 40448;        // 0x9E00: audio source
    static final int MSG_KEY = 40449;           // 0x9E01
    static final int MSG_ACTIVITY = 40465;      // 0x9E11: activity state

    private static final short[] IDS = {
            265, 266, 274, 513, 515, 769,
            1025, 1026, 1028, 1029, 1030,
            (short) 40448, (short) 40449
    };

    private TWUtil tw;
    private int band = 0;
    private int preset = 0;

    private TextView freqView, infoView, logView;
    private ScrollView logScroll;
    private final StringBuilder log = new StringBuilder();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private final Handler handler = new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message m) {
            onRadioMessage(m);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        connect();
    }

    // ---------- connection ----------

    private void connect() {
        try {
            tw = new TWUtil(1);
            int r = tw.open(IDS);
            if (r != 0) {
                addLog("open() החזיר " + r + " - ייתכן שאפליקציה אחרת כבר מחזיקה את החיבור");
            }
            tw.start();
            tw.addHandler("TwRadioTest", handler);
            addLog("מחובר ל-TWUtil");
        } catch (Throwable t) {
            tw = null;
            addLog("שגיאה בחיבור ל-TWUtil: " + t);
        }
    }

    private void send(String label, int what, int a1, int a2) {
        if (tw == null) { addLog("אין חיבור - " + label); return; }
        try {
            int r = tw.write(what, a1, a2);
            addLog("שלחתי: " + label + "  [" + what + ", " + a1 + ", " + a2 + "] -> " + r);
        } catch (Throwable t) {
            addLog("שגיאה בשליחה: " + t);
        }
    }

    private void send(String label, int what, int a1) {
        if (tw == null) { addLog("אין חיבור - " + label); return; }
        try {
            int r = tw.write(what, a1);
            addLog("שלחתי: " + label + "  [" + what + ", " + a1 + "] -> " + r);
        } catch (Throwable t) {
            addLog("שגיאה בשליחה: " + t);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tw != null) send("מצב פעיל", MSG_ACTIVITY, 192, 1);
    }

    @Override
    protected void onPause() {
        if (tw != null) send("מצב רקע", MSG_ACTIVITY, 192, 0);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (tw != null) {
            try {
                tw.removeHandler("TwRadioTest");
                tw.stop();
                tw.close();
            } catch (Throwable ignored) { }
        }
        super.onDestroy();
    }

    // ---------- incoming ----------

    private void onRadioMessage(Message m) {
        String obj = "";
        if (m.obj instanceof String) obj = " \"" + m.obj + "\"";
        else if (m.obj instanceof byte[]) obj = " bytes[" + ((byte[]) m.obj).length + "]";
        addLog("התקבל: what=" + m.what + " arg1=" + m.arg1 + " arg2=" + m.arg2 + obj);

        if (m.what == MSG_RADIO_STATUS) {
            switch (m.arg1) {
                case 1: band = m.arg2; break;
                case 2: freqView.setText(formatFreq(m.arg2)); break;
                case 4: preset = Math.max(0, m.arg2); break;
            }
            updateInfo(null);
        } else if (m.what == MSG_RADIO_PS && m.obj instanceof String) {
            updateInfo((String) m.obj);
        }
    }

    private String rdsName = "";

    private void updateInfo(String ps) {
        if (ps != null) rdsName = ps.trim();
        String bandName = band == 2 ? "AM" : "FM" + (band + 1);
        infoView.setText(bandName + "   תחנה " + (preset + 1) + "   " + rdsName);
    }

    /** Raw value is shown too, since the unit's frequency scale isn't confirmed yet. */
    private String formatFreq(int raw) {
        String nice;
        if (raw >= 6000) nice = String.format(Locale.US, "%.2f MHz", raw / 100.0);
        else nice = raw + " kHz";
        return nice + "  (" + raw + ")";
    }

    // ---------- UI ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(16, 16, 16, 16);
        root.setBackgroundColor(Color.rgb(18, 22, 30));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 1f));

        freqView = new TextView(this);
        freqView.setTextSize(42);
        freqView.setTextColor(Color.WHITE);
        freqView.setGravity(Gravity.CENTER);
        freqView.setText("---");
        left.addView(freqView);

        infoView = new TextView(this);
        infoView.setTextSize(20);
        infoView.setTextColor(Color.rgb(150, 200, 255));
        infoView.setGravity(Gravity.CENTER);
        left.addView(infoView);

        left.addView(row(
                btn("הפעל רדיו", () -> send("מקור = רדיו", MSG_SOURCE, 1)),
                btn("החלף בנד", () -> send("בנד", MSG_RADIO_STATUS, 5, (band + 1) % 3))));
        left.addView(row(
                btn("◀◀ חיפוש", () -> send("חיפוש למטה", MSG_RADIO_STATUS, 1, 0)),
                btn("חיפוש ▶▶", () -> send("חיפוש למעלה", MSG_RADIO_STATUS, 1, 1))));
        left.addView(row(
                btn("◀ צעד", () -> send("צעד למטה", MSG_RADIO_STATUS, 2, 0)),
                btn("צעד ▶", () -> send("צעד למעלה", MSG_RADIO_STATUS, 2, 1))));
        left.addView(row(
                btn("תחנה קודמת", () -> { preset = Math.max(0, preset - 1);
                    send("תחנה " + (preset + 1), MSG_RADIO_PRESET, preset, band); }),
                btn("תחנה הבאה", () -> { preset = Math.min(5, preset + 1);
                    send("תחנה " + (preset + 1), MSG_RADIO_PRESET, preset, band); })));
        left.addView(row(
                btn("סריקה", () -> send("סריקה", MSG_RADIO_STATUS, 0, 0)),
                btn("נקה יומן", () -> { log.setLength(0); logView.setText(""); })));

        logScroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextSize(12);
        logView.setTextColor(Color.rgb(180, 230, 180));
        logView.setTextDirection(TextView.TEXT_DIRECTION_LTR);
        logScroll.addView(logView);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        lp.setMarginStart(16);
        root.addView(logScroll, lp);

        setContentView(root);
        updateInfo(null);
    }

    private LinearLayout row(Button a, Button b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private Button btn(String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(18);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void addLog(String s) {
        log.append(time.format(new Date())).append("  ").append(s).append('\n');
        if (log.length() > 20000) log.delete(0, log.length() - 15000);
        if (logView != null) {
            logView.setText(log);
            logScroll.post(() -> logScroll.fullScroll(ScrollView.FOCUS_DOWN));
        }
    }
}
