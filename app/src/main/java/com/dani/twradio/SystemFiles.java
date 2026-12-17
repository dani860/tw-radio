package com.dani.twradio;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * For the developer: saves the unit's own radio apps (its radio and the service behind it)
 * into one zip the user places where they choose, so their way of opening the sound, RDS
 * and scanning can be read. System apps' files are readable by any app; nothing is changed.
 */
final class SystemFiles {
    private SystemFiles() { }

    static final int REQ_SAVE = 31;

    /** Radio-related packages of this unit that exist, by name. */
    static List<String> packages(Activity a) {
        PackageManager pm = a.getPackageManager();
        List<String> out = new ArrayList<>();
        for (String p : Platform.radioPackages()) {
            try { pm.getApplicationInfo(p, 0); out.add(p); } catch (Exception ignored) { }
        }
        return out;
    }

    static void start(Activity a) {
        List<String> pk = packages(a);
        if (pk.isEmpty()) {
            new Glass.Builder(a).setMessage("לא נמצאה במכשיר הזה אפליקציית רדיו מוכרת.").setPositiveButton("אישור", null).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, "twradio-system-" + android.os.Build.MODEL.replaceAll("[^A-Za-z0-9_-]", "_") + ".zip");
        try {
            a.startActivityForResult(i, REQ_SAVE);
        } catch (Exception e) {
            new Glass.Builder(a).setMessage("לא נפתח חלון השמירה: " + e.getMessage()).setPositiveButton("אישור", null).show();
        }
    }

    /** After the place was chosen: write the zip in the background, with a progress line. */
    static void save(final Activity a, final Uri to) {
        final android.app.AlertDialog wait = new Glass.Builder(a).setMessage("שומר את קבצי הרדיו של המכשיר…").setCancelable(false).show();
        new Thread(() -> {
            String err = null;
            long total = 0;
            int files = 0;
            PackageManager pm = a.getPackageManager();
            try (OutputStream os = a.getContentResolver().openOutputStream(to); ZipOutputStream zip = new ZipOutputStream(os)) {
                StringBuilder list = new StringBuilder();
                for (String p : packages(a)) {
                    ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                    List<String> paths = new ArrayList<>();
                    paths.add(ai.sourceDir);
                    if (ai.splitSourceDirs != null) for (String s : ai.splitSourceDirs) paths.add(s);
                    String ver = "?";
                    try { ver = pm.getPackageInfo(p, 0).versionName; } catch (Exception ignored) { }
                    list.append(p).append("  ").append(ver).append("  ").append(ai.sourceDir).append('\n');
                    for (String path : paths) {
                        File f = new File(path);
                        if (!f.canRead()) { list.append("   cannot read ").append(path).append('\n'); continue; }
                        zip.putNextEntry(new ZipEntry(p + "/" + f.getName()));
                        try (InputStream in = new FileInputStream(f)) {
                            byte[] b = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(b)) > 0) { zip.write(b, 0, n); total += n; }
                        }
                        zip.closeEntry();
                        files++;
                        final String msg = "שומר את קבצי הרדיו של המכשיר… " + (total / (1024 * 1024)) + " MB";
                        a.runOnUiThread(() -> wait.setMessage(msg));
                    }
                }
                zip.putNextEntry(new ZipEntry("list.txt"));
                zip.write(list.toString().getBytes("UTF-8"));
                zip.closeEntry();
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final String e2 = err;
            final int nf = files;
            final long mb = total / (1024 * 1024);
            a.runOnUiThread(() -> {
                wait.dismiss();
                new Glass.Builder(a)
                        .setMessage(e2 == null ? "נשמרו " + nf + " קבצים (" + mb + " MB). שלח את הקובץ למפתח." : "השמירה לא הצליחה: " + e2)
                        .setPositiveButton("אישור", null).show();
            });
        }).start();
    }
}
