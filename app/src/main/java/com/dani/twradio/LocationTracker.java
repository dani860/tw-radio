package com.dani.twradio;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import java.util.Locale;

/**
 * Knows roughly where the car is, as a grid cell of about 2 km × 2 km.
 * Frequencies remember in which cells they were heard well, so the best
 * frequency of a station can be chosen for the current place.
 */
public final class LocationTracker implements LocationListener {

    /** Cell size in degrees: ~2 km north-south, ~2 km east-west around Israel's latitude. */
    private static final double CELL_LAT = 0.018, CELL_LON = 0.021;
    /** A fix older than this is ignored. */
    private static final long MAX_AGE_MS = 10 * 60 * 1000;

    private static LocationTracker instance;

    public static synchronized LocationTracker get() {
        if (instance == null) instance = new LocationTracker();
        return instance;
    }

    private boolean started = false;
    private int cy, cx;
    private long fixTime = 0;
    public String status = "לא הופעל";

    private LocationTracker() { }

    public static boolean permitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Starts listening; safe to call many times. */
    public void start(Context c) {
        if (started) return;
        if (!permitted(c)) { status = "אין הרשאת מיקום"; return; }
        LocationManager lm = (LocationManager) c.getApplicationContext().getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) { status = "אין שירות מיקום"; return; }
        try {
            boolean any = false;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                if (!lm.getAllProviders().contains(p)) continue;
                lm.requestLocationUpdates(p, 5000, 100, this, Looper.getMainLooper());
                Location last = lm.getLastKnownLocation(p);
                if (last != null) onLocationChanged(last);
                any = true;
            }
            started = any;
            status = any ? "ממתין למיקום" : "אין GPS";
            RadioCore.get().log("location: " + status);
        } catch (SecurityException e) {
            status = "אין הרשאת מיקום";
        } catch (Exception e) {
            status = "שגיאה: " + e;
        }
    }

    /** Current cell key like "1789:1648", or null when the position is unknown/old. */
    public String cell() {
        if (!valid()) return null;
        return key(cy, cx);
    }

    /** Keys of the current cell's 8 neighbours (empty when unknown). */
    public String[] neighbours() {
        if (!valid()) return new String[0];
        String[] r = new String[8];
        int n = 0;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++)
                if (dy != 0 || dx != 0) r[n++] = key(cy + dy, cx + dx);
        return r;
    }

    /** Last position (degrees), valid while {@link #valid()}. */
    public double lat, lon;

    /** Metres per second from the last fix, -1 when unknown. */
    public float speed = -1;

    /** A wider area (about 10 km) for "have we scanned around here?". */
    public String area() {
        if (!valid()) return null;
        return key(Math.floorDiv(cy, 5), Math.floorDiv(cx, 5));
    }

    public boolean parked() { return speed >= 0 && speed < 1.5f; }

    public boolean valid() {
        return fixTime > 0 && System.currentTimeMillis() - fixTime < MAX_AGE_MS;
    }

    static String key(int y, int x) { return y + ":" + x; }

    @Override
    public void onLocationChanged(Location l) {
        if (l == null) return;
        if (l.hasAccuracy() && l.getAccuracy() > 1500) return;
        int y = (int) Math.floor(l.getLatitude() / CELL_LAT);
        int x = (int) Math.floor(l.getLongitude() / CELL_LON);
        boolean moved = y != cy || x != cx || !valid();
        cy = y;
        cx = x;
        lat = l.getLatitude();
        lon = l.getLongitude();
        fixTime = System.currentTimeMillis();
        speed = l.hasSpeed() ? l.getSpeed() : -1;
        status = String.format(Locale.US, "משבצת %d:%d", y, x);
        if (moved) RadioCore.get().log("location: cell " + key(y, x));
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
}
