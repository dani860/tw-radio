package com.dani.twradio;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Which kind of car unit this is, as far as the radio goes. Only looks: reads system
 * properties, installed packages and classes, and never sends anything to any radio.
 *
 *   TopWay   android.tw.john.TWUtil (TS9, TS10, TS18 …): the one this app drives today
 *   FYT/SYU  com.syu.ms service, radio = module 1; sys.fyt.radio_type 1 MCU tuner,
 *            2 none, 3/4 FM chip run by the stock radio app
 *   MTC/HCT  Microntek (PX3/PX5/PX6/PX30), android.microntek.*
 *   Android  the standard broadcast-radio service (android.hardware.radio)
 */
final class Platform {
    static final String TOPWAY = "TopWay", FYT = "FYT", JANCAR = "Jancar", MTC = "MTC", ANDROID = "Android radio", UNKNOWN = "לא ידוע";

    private static String kind;
    private static String report;

    private static final String[] PROPS = {
            "ro.board.platform", "ro.product.board", "ro.product.manufacturer", "ro.product.model",
            "sys.fyt.radio_type", "persist.lsec.radio.ms_handler", "ro.fyt.uiid", "ro.build.fytmanufacturer",
            "ro.lsec.app.version", "sys.app_id", "ro.product.customer", "persist.sys.tw.platform",
            "ro.sw.platform", "ro.mtc.mcu.version", "ro.hct.customer"};

    private static final String[] PACKAGES = {
            "com.tw.radio", "com.tw.service", "com.syu.ms", "com.syu.radio", "com.syu.canbus",
            "com.microntek.radio", "android.microntek.service", "com.microntek.controlsettings",
            "com.hct.radio", "com.android.car.radio", "com.ts.radio", "com.teyes.radio",
            "com.navimods.radio", "com.jancar.services", "com.jancar.radio"};

    /** The radio-related packages this app knows of (for the developer's export of the unit's radio). */
    static String[] radioPackages() { return PACKAGES.clone(); }

    private static final String[] CLASSES = {
            "android.tw.john.TWUtil", "android.microntek.CarManager", "android.hardware.radio.RadioManager"};

    /** Short name for the screen: TopWay, FYT (type 3) … */
    static synchronized String kind(Context c) {
        if (kind == null) detect(c);
        return kind;
    }

    /** Everything found, line by line, for the log and the diagnostics. */
    static synchronized String report(Context c) {
        if (report == null) detect(c);
        return report;
    }

    private static void detect(Context c) {
        StringBuilder sb = new StringBuilder();
        List<String> props = new ArrayList<>();
        for (String k : PROPS) {
            String v = prop(k);
            if (!v.isEmpty()) props.add(k + "=" + v);
        }
        List<String> pkgs = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (String p : PACKAGES) {
            try { pm.getPackageInfo(p, 0); pkgs.add(p); } catch (Exception ignored) { }
        }
        List<String> classes = new ArrayList<>();
        for (String k : CLASSES) {
            try { Class.forName(k); classes.add(k.substring(k.lastIndexOf('.') + 1)); } catch (Throwable ignored) { }
        }
        boolean fytToolkit = false;
        try {
            Intent i = new Intent("com.syu.ms.toolkit");
            i.setPackage("com.syu.ms");
            fytToolkit = pm.resolveService(i, 0) != null;
        } catch (Throwable ignored) { }
        boolean bcRadio = false;
        try { bcRadio = pm.hasSystemFeature("android.hardware.broadcastradio"); } catch (Throwable ignored) { }

        boolean tw = classes.contains("TWUtil");
        boolean fyt = pkgs.contains("com.syu.ms") || !prop("sys.fyt.radio_type").isEmpty();
        boolean mtc = classes.contains("CarManager") || pkgs.contains("com.microntek.radio")
                || pkgs.contains("android.microntek.service");
        boolean jancar = pkgs.contains("com.jancar.services");
        if (tw) kind = TOPWAY;
        else if (jancar) kind = JANCAR;
        else if (fyt) {
            String t = prop("sys.fyt.radio_type");
            kind = FYT + (t.isEmpty() ? "" : " (type " + t + ")");
        } else if (mtc) kind = MTC;
        else if (bcRadio) kind = ANDROID;
        else kind = UNKNOWN;

        sb.append("kind: ").append(kind).append('\n');
        if (UNKNOWN.equals(kind)) sb.append(scan(c));
        sb.append("props: ").append(props.isEmpty() ? "-" : String.join(" · ", props)).append('\n');
        sb.append("packages: ").append(pkgs.isEmpty() ? "-" : String.join(" ", pkgs)).append('\n');
        sb.append("classes: ").append(classes.isEmpty() ? "-" : String.join(" ", classes))
                .append(" · fytToolkit=").append(fytToolkit)
                .append(" · broadcastradio=").append(bcRadio).append('\n');
        report = sb.toString();
    }

    /**
     * An unknown unit: list every installed package and system property that looks like
     * it has to do with the radio or the car's MCU, so the next step can be found from a log.
     */
    private static String scan(Context c) {
        StringBuilder sb = new StringBuilder();
        String[] words = {"radio", "fm", "tuner", "mcu", "car", "auto", "xy", "syu", "tw.", "hct", "microntek", "autochips",
                "ac8227", "canbus", "can.", "launcher", "jc", "yt", "service"};
        try {
            List<String> hits = new ArrayList<>();
            for (android.content.pm.PackageInfo pi : c.getPackageManager().getInstalledPackages(0)) {
                String n = pi.packageName.toLowerCase(java.util.Locale.ROOT);
                if (n.startsWith("com.google") || n.startsWith("com.android.providers")) continue;
                for (String w : words) if (n.contains(w)) { hits.add(pi.packageName); break; }
            }
            java.util.Collections.sort(hits);
            sb.append("related packages: ").append(hits.isEmpty() ? "-" : String.join(" ", hits)).append('\n');
        } catch (Throwable t) { sb.append("related packages: error ").append(t).append('\n'); }
        try {
            Process pr = Runtime.getRuntime().exec(new String[]{"getprop"});
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream()));
            List<String> lines = new ArrayList<>();
            String line;
            while ((line = r.readLine()) != null && lines.size() < 80) {
                String l = line.toLowerCase(java.util.Locale.ROOT);
                if (l.contains("radio") && l.contains("gsm")) continue;
                for (String w : new String[]{"radio", "fm", "tuner", "mcu", "xy", "syu", "autochips", "ac8227", "canbus", "customer", "platform", "hardware"})
                    if (l.contains(w)) { lines.add(line.trim()); break; }
            }
            r.close();
            sb.append("related props:\n");
            for (String l : lines) sb.append("  ").append(l).append('\n');
        } catch (Throwable t) { sb.append("related props: error ").append(t).append('\n'); }
        // a few hardware device nodes radio services use
        for (String dev : new String[]{"/dev/ttyMT1", "/dev/ttyMT2", "/dev/ttyMT3", "/dev/ttyS1", "/dev/ttyS3", "/dev/fm", "/dev/radio0", "/dev/mcu"}) {
            java.io.File f = new java.io.File(dev);
            if (f.exists()) sb.append("device ").append(dev).append(f.canRead() ? " (readable)" : "").append('\n');
        }
        return sb.toString();
    }

    private static String prop(String k) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class).invoke(null, k);
            return v == null ? "" : v.toString().trim();
        } catch (Throwable e) {
            return "";
        }
    }
}
