package com.dani.twradio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Updates from inside the app: reads version.json from the public releases repository (or,
 * until that exists, from the code repository), downloads the APK into the app's own cache
 * and opens Android's install screen. Android always asks "Install?" itself; the first time
 * it also asks to allow this app to install apps.
 */
final class Updater {
    private Updater() { }

    /** Where to look, in order: the releases repository first, the old place second. */
    static String[] bases() {
        return new String[]{
                "https://github.com/" + BuildConfig.RELEASES_REPO + "/releases/download/latest/",
                "https://github.com/dani860/tw-radio/releases/download/latest/"};
    }

    private static final String PREFS = "update";
    private static final long AUTO_EVERY = 12L * 3600_000L;

    static final class Info { int code; String name; String base; }

    /** The newest published version, or null (no network, nothing published). Off the main thread. */
    /** Why the last check failed, one line per place tried (for the dialog and the log). */
    static volatile String lastError = "";

    static Info latest() {
        StringBuilder why = new StringBuilder();
        for (String b : bases()) {
            try {
                String s = readText(b + "version.json");
                org.json.JSONObject j = new org.json.JSONObject(s);
                Info i = new Info();
                i.code = j.optInt("versionCode", -1);
                i.name = j.optString("versionName", "");
                i.base = b;
                if (i.code > 0) { lastError = ""; return i; }
                why.append(b).append(": no versionCode\n");
            } catch (Throwable e) {
                why.append(b.replace("https://github.com/", "").replace("/releases/download/latest/", ""))
                        .append(": ").append(e.getClass().getSimpleName()).append(' ').append(e.getMessage()).append('\n');
            }
        }
        lastError = why.toString().trim();
        try { RadioCore.get().log("update check failed:\n" + lastError); } catch (Throwable ignored) { }
        return null;
    }

    static int mine(Activity a) {
        try { return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    /** At start, at most twice a day: a quiet check that speaks only when there is something new. */
    static void autoCheck(final MainActivity a) {
        android.content.SharedPreferences sp = a.getSharedPreferences(PREFS, 0);
        long last = sp.getLong("checked", 0);
        if (System.currentTimeMillis() - last < AUTO_EVERY) return;
        sp.edit().putLong("checked", System.currentTimeMillis()).apply();
        check(a, true);
    }

    /** quiet = say nothing unless there is a newer version. */
    static void check(final MainActivity a, final boolean quiet) {
        if (!quiet) a.toastDialog("בודק אם יש גרסה חדשה…");
        new Thread(() -> {
            final Info i = latest();
            final int me = mine(a);
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (i == null) { if (!quiet) failed(a); return; }
                if (i.code <= me) { if (!quiet) a.toastDialog("יש לך את הגרסה האחרונה."); return; }
                new Glass.Builder(a)
                        .setTitle("יש גרסה חדשה")
                        .setMessage(i.name + "\n\nהעדכון יורד לתוך האפליקציה, ואז נפתח מסך ההתקנה של אנדרואיד. "
                                + "התחנות והרשימות נשמרות.")
                        .setPositiveButton("עדכן", (d, w) -> download(a, i))
                        .setNegativeButton("לא עכשיו", null)
                        .show();
            });
        }).start();
    }

    /** The check failed: say why (the real error), the unit's date (a wrong clock breaks secure
     *  connections), and offer the download link in the browser. */
    private static void failed(final MainActivity a) {
        String date = new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.US).format(new java.util.Date());
        new Glass.Builder(a)
                .setTitle("הבדיקה לא הצליחה")
                .setMessage((String.valueOf(lastError).contains("Trust anchor") || String.valueOf(lastError).contains("CertPath")
                        ? "נראה שהאינטרנט כאן מסונן (נטפרי, רימון וכדומה): הסינון פותח חיבורים מאובטחים עם תעודה משלו, "
                        + "והמכשיר לא מכיר אותה. התקינו את תעודת הסינון במכשיר (באתר של חברת הסינון יש הדרכה לאנדרואיד: "
                        + "הגדרות ← אבטחה ← התקנת אישור ← אישור CA), ואז העדכון יעבוד מכאן.\n\n"
                        : "")
                        + "התאריך במכשיר: " + date + " (אם הוא לא נכון, החיבור המאובטח נכשל: כדאי לתקן בהגדרות המערכת).\n\n"
                        + "הסיבה הטכנית:\n" + lastError + "\n\nאפשר להוריד את הגרסה בדפדפן.")
                .setPositiveButton("פתח בדפדפן", (d, w) -> {
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(bases()[1] + "TwRadio.apk")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) { a.toastDialog("הדפדפן לא נפתח."); }
                })
                .setNegativeButton("סגור", null)
                .show();
    }

    private static void download(final MainActivity a, final Info i) {
        final AlertDialog wait = new Glass.Builder(a).setMessage("מוריד את העדכון…").setCancelable(false).show();
        new Thread(() -> {
            File f = apkFile(a);
            String err = null;
            try {
                fetch(i.base + "TwRadio.apk", f, pct -> a.runOnUiThread(() -> wait.setMessage("מוריד את העדכון… " + pct + "%")));
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String e2 = err;
            a.runOnUiThread(() -> {
                wait.dismiss();
                if (e2 != null) { a.toastDialog("ההורדה נכשלה: " + e2 + "\nאפשר לנסות שוב, או להוריד מהקישור בדפדפן."); return; }
                install(a);
            });
        }).start();
    }

    /** Opens Android's install screen for the downloaded file (asking first for the right to install). */
    static void install(final MainActivity a) {
        if (!apkFile(a).exists()) return;
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new Glass.Builder(a)
                    .setTitle("אישור חד-פעמי")
                    .setMessage("אנדרואיד צריך לאשר שהרדיו יתקין את העדכונים של עצמו. במסך שייפתח, סמן \"לאשר מהמקור הזה\", "
                            + "וחזור בכפתור \"חזור\". ההתקנה תתחיל לבד.")
                    .setPositiveButton("לפתוח", (d, w) -> {
                        a.getSharedPreferences(PREFS, 0).edit().putBoolean("installAfterAllow", true).apply();
                        try {
                            a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            a.toastDialog("לא נפתח מסך האישור. אפשר לאשר ידנית: הגדרות ← אפליקציות ← רדיו ← התקנת אפליקציות לא מוכרות.");
                        }
                    })
                    .setNegativeButton("ביטול", null)
                    .show();
            return;
        }
        try {
            Intent v = new Intent(Intent.ACTION_VIEW);
            v.setDataAndType(Uri.parse("content://" + UpdateFiles.AUTHORITY + "/TwRadio.apk"), "application/vnd.android.package-archive");
            v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(v);
        } catch (Exception e) {
            a.toastDialog("מסך ההתקנה לא נפתח: " + e.getMessage());
        }
    }

    /** Back in the app after the "allow" screen: go on with the install that waited for it. */
    static void onResume(MainActivity a) {
        android.content.SharedPreferences sp = a.getSharedPreferences(PREFS, 0);
        if (!sp.getBoolean("installAfterAllow", false)) return;
        sp.edit().remove("installAfterAllow").apply();
        if (Build.VERSION.SDK_INT < 26 || a.getPackageManager().canRequestPackageInstalls()) install(a);
    }

    static File apkFile(android.content.Context c) {
        File dir = new File(c.getCacheDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, "TwRadio.apk");
    }

    // ---------- network ----------

    private interface Progress { void at(int pct); }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        int code = c.getResponseCode();
        if (code >= 300 && code < 400) {                 // a redirect to another host (GitHub's file store)
            String to = c.getHeaderField("Location");
            c.disconnect();
            if (to == null) throw new Exception("HTTP " + code);
            return open(to);
        }
        if (code != 200) { c.disconnect(); throw new Exception("HTTP " + code); }
        return c;
    }

    private static String readText(String url) throws Exception {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static void fetch(String url, File to, Progress p) throws Exception {
        HttpURLConnection c = open(url);
        File tmp = new File(to.getPath() + ".part");
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            long total = c.getContentLengthLong(), got = 0;
            int last = -1, n;
            byte[] b = new byte[64 * 1024];
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n);
                got += n;
                int pct = total > 0 ? (int) (got * 100 / total) : -1;
                if (pct >= 0 && pct / 5 != last / 5) { last = pct; p.at(pct); }
            }
        } finally {
            c.disconnect();
        }
        if (tmp.length() < 100_000) throw new Exception("הקובץ שירד קטן מדי");
        if (to.exists() && !to.delete()) throw new Exception("cannot replace the old file");
        if (!tmp.renameTo(to)) throw new Exception("cannot save the file");
    }
}
