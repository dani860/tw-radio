package com.dani.twradio;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Saves the radio log, diagnostics report and station backups as files in
 * Download/TwRadio, where any file manager or a USB stick copy can reach them.
 */
public final class LogExport {

    private LogExport() { }

    /** Saves the log; returns a human-readable location of the file. Throws on failure. */
    public static String save(Context c, String diagReport) throws Exception {
        long now = System.currentTimeMillis();
        return write(c, name(), "text/plain", build(c, diagReport, now));
    }

    /** The log as text, and the file name it would get. */
    public static String text(Context c, String diagReport) { return build(c, diagReport, System.currentTimeMillis()); }

    public static String name() {
        String model = (Build.MODEL == null ? "unit" : Build.MODEL).replaceAll("[^A-Za-z0-9_-]", "");
        return String.format(Locale.US, "twradio-log-%s-%tY%<tm%<td-%<tH%<tM%<tS.txt", model, System.currentTimeMillis());
    }

    /** Writes text to a place the user picked (Storage Access Framework). */
    public static void writeTo(Context c, Uri uri, String text) throws Exception {
        try (java.io.OutputStream os = c.getContentResolver().openOutputStream(uri)) {
            if (os == null) throw new java.io.IOException("cannot open");
            os.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Saves a backup of all stations, lists and settings as JSON. */
    public static String backup(Context c) throws Exception {
        long now = System.currentTimeMillis();
        String name = String.format(Locale.US, "twradio-backup-%tY%<tm%<td-%<tH%<tM.json", now);
        return write(c, name, "application/json", Store.get(c).toJson());
    }

    /** Writes a text file into Download/TwRadio (or the app's own folder before Android 10). */
    public static String write(Context c, String name, String mime, String text) throws Exception {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/TwRadio");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("insert failed");
            try (OutputStream os = c.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("open failed");
                os.write(data);
            }
            return "Download/TwRadio/" + name;
        }
        // Android 9 and older: the public Download/TwRadio when allowed (easy to find),
        // else the app's own folder (log 2026-12-16: on a friend's unit it landed on the USB stick)
        try {
            File pub = new File(android.os.Environment.getExternalStoragePublicDirectory(
                    android.os.Environment.DIRECTORY_DOWNLOADS), "TwRadio");
            if (pub.isDirectory() || pub.mkdirs()) {
                File f = new File(pub, name);
                try (FileOutputStream os = new FileOutputStream(f)) { os.write(data); }
                return "Download/TwRadio/" + name;
            }
        } catch (Exception ignored) { }
        File dir = new File(c.getExternalFilesDir(null), "files");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("mkdir failed");
        File f = new File(dir, name);
        try (FileOutputStream os = new FileOutputStream(f)) { os.write(data); }
        return f.getAbsolutePath();
    }

    /** Writes an automatic backup and deletes older automatic ones, keeping {@code keep}. */
    public static void autoBackup(Context c, String name, String json, int keep) throws Exception {
        write(c, name, "application/json", json);
        if (Build.VERSION.SDK_INT >= 29) {
            android.content.ContentResolver cr = c.getContentResolver();
            String sel = MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?";
            try (android.database.Cursor q = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME},
                    sel, new String[]{"twradio-auto-%"}, MediaStore.MediaColumns.DISPLAY_NAME + " DESC")) {
                int n = 0;
                while (q != null && q.moveToNext()) {
                    if (++n <= keep) continue;
                    Uri u = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, q.getLong(0));
                    try { cr.delete(u, null, null); } catch (Exception ignored) { }
                }
            }
        } else {
            File dir = new File(c.getExternalFilesDir(null), "files");
            File[] fs = dir.listFiles((d, n) -> n.startsWith("twradio-auto-"));
            if (fs != null && fs.length > keep) {
                java.util.Arrays.sort(fs, (a, b) -> b.getName().compareTo(a.getName()));
                for (int i = keep; i < fs.length; i++) //noinspection ResultOfMethodCallIgnored
                    fs[i].delete();
            }
        }
    }

    /** Reads a whole text file chosen by the user. */
    public static String read(Context c, Uri uri) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("open failed");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 5_000_000) throw new Exception("file too large");
            }
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String build(Context c, String diagReport, long now) {
        RadioCore core = RadioCore.get();
        Store store = Store.get(c);
        String ver = "?";
        long code = 0, installed = 0, updated = 0;
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            ver = pi.versionName;
            code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            installed = pi.firstInstallTime;
            updated = pi.lastUpdateTime;
        } catch (Exception ignored) { }
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "TwRadio %s · %tF %<tT%n", ver, now));
        sb.append("=== who ===\n");
        sb.append("user: ").append(store.userName.isEmpty() ? "-" : store.userName)
                .append(" · install id ").append(store.installId()).append('\n');
        sb.append(String.format(Locale.US, "app: %s (code %d) · installed %tF · updated %tF%n", ver, code, installed, updated));
        sb.append("=== unit ===\n");
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · brand ").append(Build.BRAND).append(" · board ").append(Build.BOARD)
                .append(" · hardware ").append(Build.HARDWARE).append('\n');
        sb.append("android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")")
                .append(" · build ").append(Build.DISPLAY).append('\n');
        sb.append(String.format(Locale.US, "screen: %dx%d · density %.2f · locale %s · time zone %s%n",
                dm.widthPixels, dm.heightPixels, dm.density, Locale.getDefault(), java.util.TimeZone.getDefault().getID()));
        sb.append(Platform.report(c));
        sb.append("link: ").append(core.linkName()).append('\n');
        sb.append("=== permissions ===\n");
        sb.append("location ").append(LocationTracker.permitted(c) ? "yes" : "no")
                .append(" · over other apps ").append(WakeReturn.canOpenFromBackground(c) ? "yes" : "no").append('\n');
        sb.append("=== settings ===\n");
        sb.append("theme ").append(store.theme).append(" · day/night ").append(store.dayNight)
                .append(" · AF wanted ").append(store.afWanted).append(" · Israeli only ").append(store.israelOnly)
                .append(" · back to app ").append(store.returnToApp).append(" · duck nav ").append(store.duckNav).append('\n');
        sb.append("=== data ===\n");
        int presets = 0;
        StringBuilder lists = new StringBuilder();
        for (int i = 0; i < store.lists.size(); i++) {
            Store.PresetList l = store.lists.get(i);
            int n = 0;
            for (int k = 0; k < l.size(); k++) if (l.get(k) != null) n++;
            presets += n;
            if (lists.length() > 0) lists.append(", ");
            lists.append(l.name).append(" (").append(n).append(')');
        }
        sb.append("stations ").append(store.stations.size()).append(" · buttons ").append(presets)
                .append(" · lists ").append(lists).append(" · directTune=").append(store.directTuneWorks).append('\n');
        sb.append("location: ").append(LocationTracker.get().status).append('\n');
        sb.append("=== radio now ===\n");
        sb.append(String.format(Locale.US, "connected=%b band=%d freq=%d ps=\"%s\" pi=%04X flags=0x%02X rds=0x%02X%n",
                core.connected, core.band, core.freq, core.ps, core.pi, core.statusFlags, core.rdsFlags));
        sb.append("level? a=").append(core.levelA).append(" b=").append(core.levelB).append('\n');
        sb.append("range: ").append(core.rangeInfo)
                .append(" · fm ").append(core.fmMin).append('-').append(core.fmMax).append(" step ").append(core.fmStep)
                .append(" · region ").append(core.region).append(" · rdsUpdates=").append(core.rdsUpdates).append('\n');
        sb.append("guard: radioOn=").append(core.radioOn).append(" sourceIsRadio=").append(core.sourceIsRadio)
                .append(" keepPlaying=").append(core.keepPlaying).append(" restores=").append(core.restores).append('\n');
        sb.append("messages: ").append(core.msgCount).append('\n');
        if (diagReport != null && !diagReport.isEmpty()) sb.append('\n').append(diagReport);
        sb.append("\n--- log ---\n").append(core.getLog());
        return sb.toString();
    }
}
