package com.dani.twradio;

import android.content.Context;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * "Send to the developer": the log becomes a new issue in the private reports repository,
 * through a key of the owner that may only open issues there (a fine-grained key for that one repository).
 * A long log goes as the issue plus comments. At most one send every 3 minutes.
 */
final class LogSender {
    private LogSender() { }

    interface Done { void done(String error); }   // null = sent

    private static final long GAP = 3 * 60_000L;
    private static final int PART = 60_000;          // GitHub takes up to 65,536 characters per text

    static boolean available() {
        return !BuildConfig.REPORTS_REPO.isEmpty() && !BuildConfig.REPORTS_KEY.isEmpty();
    }

    private static String key() {
        String r = new String(android.util.Base64.decode(BuildConfig.REPORTS_KEY, android.util.Base64.DEFAULT), StandardCharsets.UTF_8);
        return new StringBuilder(r).reverse().toString();
    }

    /** Seconds to wait before the next send is allowed, 0 = now. */
    static int waitSeconds(Context c) {
        long last = c.getSharedPreferences("update", 0).getLong("logSent", 0);
        long left = last + GAP - System.currentTimeMillis();
        return left > 0 ? (int) (left / 1000) + 1 : 0;
    }

    /** Sends in the background; {@code done} runs on the main thread. */
    static void send(final android.app.Activity a, final String text, final Done done) {
        if (!available()) { done.done("השליחה לא פעילה בגרסה הזו"); return; }
        int w = waitSeconds(a);
        if (w > 0) { done.done("נשלח יומן לפני רגע. אפשר לשלוח שוב בעוד " + ((w + 59) / 60) + " דקות."); return; }
        a.getSharedPreferences("update", 0).edit().putLong("logSent", System.currentTimeMillis()).apply();
        new Thread(() -> {
            String err = null;
            try {
                Store s = Store.get(a);
                String who = s.userName.isEmpty() ? "ללא שם" : s.userName;
                String ver = "?";
                try { ver = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName; } catch (Exception ignored) { }
                String title = "יומן · " + who + " · " + android.os.Build.MODEL + " · " + ver;
                java.util.List<String> parts = new java.util.ArrayList<>();
                for (int i = 0; i < text.length(); i += PART) parts.add(text.substring(i, Math.min(text.length(), i + PART)));
                if (parts.isEmpty()) parts.add("(ריק)");
                org.json.JSONObject issue = new org.json.JSONObject();
                issue.put("title", title);
                issue.put("body", fence(parts.get(0), 1, parts.size()));
                org.json.JSONObject made = post("https://api.github.com/repos/" + BuildConfig.REPORTS_REPO + "/issues", issue);
                int n = made.getInt("number");
                for (int i = 1; i < parts.size(); i++) {
                    org.json.JSONObject c = new org.json.JSONObject();
                    c.put("body", fence(parts.get(i), i + 1, parts.size()));
                    post("https://api.github.com/repos/" + BuildConfig.REPORTS_REPO + "/issues/" + n + "/comments", c);
                }
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
                a.getSharedPreferences("update", 0).edit().remove("logSent").apply();   // a failed send does not count
            }
            final String e2 = err;
            a.runOnUiThread(() -> done.done(e2));
        }).start();
    }

    private static String fence(String part, int i, int n) {
        return (n > 1 ? "חלק " + i + " מתוך " + n + "\n\n" : "") + "```\n" + part.replace("```", "'''") + "\n```";
    }

    private static org.json.JSONObject post(String url, org.json.JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Authorization", "Bearer " + key());
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("User-Agent", "TwRadio");
        byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream o = c.getOutputStream()) { o.write(b); }
        int code = c.getResponseCode();
        java.io.InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String reply = "";
        if (in != null) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            reply = bo.toString("UTF-8");
        }
        c.disconnect();
        if (code == 401 || code == 403) throw new Exception("השרת סירב (" + code + "). ייתכן שהמפתח פג תוקף.");
        if (code >= 400) throw new Exception("HTTP " + code);
        return new org.json.JSONObject(reply);
    }
}
