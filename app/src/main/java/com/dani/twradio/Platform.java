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
    static final String TOPWAY = "TopWay", FYT = "FYT", MTC = "MTC", ANDROID = "Android radio", UNKNOWN = "לא ידוע";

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
            "com.navimods.radio"};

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
        if (tw) kind = TOPWAY;
        else if (fyt) {
            String t = prop("sys.fyt.radio_type");
            kind = FYT + (t.isEmpty() ? "" : " (type " + t + ")");
        } else if (mtc) kind = MTC;
        else if (bcRadio) kind = ANDROID;
        else kind = UNKNOWN;

        sb.append("kind: ").append(kind).append('\n');
        sb.append("props: ").append(props.isEmpty() ? "-" : String.join(" · ", props)).append('\n');
        sb.append("packages: ").append(pkgs.isEmpty() ? "-" : String.join(" ", pkgs)).append('\n');
        sb.append("classes: ").append(classes.isEmpty() ? "-" : String.join(" ", classes))
                .append(" · fytToolkit=").append(fytToolkit)
                .append(" · broadcastradio=").append(bcRadio).append('\n');
        report = sb.toString();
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
