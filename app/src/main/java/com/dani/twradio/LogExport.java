package com.dani.twradio;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Saves the radio log (and the last diagnostics report) as a text file in
 * Download/TwRadio, where any file manager or a USB stick copy can reach it.
 */
public final class LogExport {

    private LogExport() { }

    /** Returns a human-readable location of the saved file. Throws on failure. */
    public static String save(Context c, String diagReport) throws Exception {
        long now = System.currentTimeMillis();
        String name = String.format(Locale.US, "twradio-log-%tY%<tm%<td-%<tH%<tM%<tS.txt", now);
        byte[] data = build(c, diagReport, now).getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/TwRadio");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("insert failed");
            try (OutputStream os = c.getContentResolver().openOutputStream(uri)) {
                if (os == null) throw new Exception("open failed");
                os.write(data);
            }
            return "Download/TwRadio/" + name;
        }
        File dir = new File(c.getExternalFilesDir(null), "logs");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("mkdir failed");
        File f = new File(dir, name);
        try (FileOutputStream os = new FileOutputStream(f)) { os.write(data); }
        return f.getAbsolutePath();
    }

    private static String build(Context c, String diagReport, long now) {
        RadioCore core = RadioCore.get();
        Store store = Store.get(c);
        String ver = "?";
        try { ver = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception ignored) { }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "TwRadio %s · %tF %<tT%n", ver, now));
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · board ").append(Build.BOARD)
                .append(" · Android ").append(Build.VERSION.RELEASE)
                .append(" · build ").append(Build.DISPLAY).append('\n');
        sb.append(String.format(Locale.US, "radio: connected=%b band=%d freq=%d ps=\"%s\" pi=%04X flags=0x%02X rds=0x%02X%n",
                core.connected, core.band, core.freq, core.ps, core.pi, core.statusFlags, core.rdsFlags));
        sb.append("range(1030): ").append(core.rangeInfo).append('\n');
        sb.append("messages: ").append(core.msgCount).append('\n');
        sb.append("stations learned: ").append(store.stations.size())
                .append(" · directTune=").append(store.directTuneWorks).append('\n');
        if (diagReport != null && !diagReport.isEmpty()) sb.append('\n').append(diagReport);
        sb.append("\n--- log ---\n").append(core.getLog());
        return sb.toString();
    }
}
