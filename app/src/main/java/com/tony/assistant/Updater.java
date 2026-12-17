package com.tony.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Updates Tony from GitHub Releases: the newest release has an asset named "Tony-<versionCode>.apk".
 * Checks a few times a day; when a newer version exists it shows a notification, downloads the APK
 * and hands it to Android's installer (the user confirms). Settings and keys are kept.
 */
final class Updater {
    private Updater() {}

    private static final String TAG = "TonyUpdate";
    private static final String CH = "updates";
    private static final long EVERY_MS = 6 * 3600_000L;
    private static final Pattern ASSET = Pattern.compile("Tony-(\\d+)\\.apk");

    static String repo() { return BuildConfig.UPDATE_REPO; }

    /** Background check, at most every 6 hours. */
    static void checkSometimes(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("tony", Context.MODE_PRIVATE);
        long last = p.getLong("update_checked", 0);
        if (System.currentTimeMillis() - last < EVERY_MS) return;
        p.edit().putLong("update_checked", System.currentTimeMillis()).apply();
        new Thread(() -> {
            try {
                Release r = latest();
                if (r != null && r.versionCode > BuildConfig.VERSION_CODE) notifyUpdate(c, r);
            } catch (Exception e) { Log.w(TAG, "check failed: " + e); }
        }).start();
    }

    /** "check for updates": returns what to say. Background thread. */
    static String checkNow(Context c) {
        if (repo().isEmpty()) return "Updates are not set up yet.";
        try {
            Release r = latest();
            if (r == null) return "I couldn't find any Tony release on GitHub.";
            if (r.versionCode <= BuildConfig.VERSION_CODE) return "Tony is up to date. You have version " + BuildConfig.VERSION_NAME + ".";
            install(c, r);
            return "Version " + r.name + " is available. Downloading it now; Android will ask you to confirm the install.";
        } catch (Exception e) {
            return "I couldn't check for updates. Are you online?";
        }
    }

    static final class Release {
        int versionCode;
        String name, url, notes;
    }

    static Release latest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + repo() + "/releases/latest").openConnection();
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "TonyAssistant");
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        if (c.getResponseCode() == 404) return null;
        JSONObject j = new JSONObject(Brain.readAll(c.getInputStream()));
        JSONArray assets = j.optJSONArray("assets");
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            Matcher m = ASSET.matcher(a.optString("name"));
            if (!m.matches()) continue;
            Release r = new Release();
            r.versionCode = Integer.parseInt(m.group(1));
            r.name = j.optString("name", j.optString("tag_name"));
            r.url = a.optString("browser_download_url");
            r.notes = j.optString("body", "");
            return r;
        }
        return null;
    }

    private static void notifyUpdate(Context c, Release r) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Tony updates", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        nm.notify(4, new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Tony update available: " + r.name)
                .setContentText(r.notes.isEmpty() ? "Tap to install." : r.notes)
                .setStyle(new Notification.BigTextStyle().bigText(r.notes.isEmpty() ? "Tap to install." : r.notes + "\nTap to install."))
                .setContentIntent(PendingIntent.getActivity(c, 4, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .build());
    }

    /** Downloads the APK and starts Android's installer. Background thread. */
    static void install(Context c, Release r) throws Exception {
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            // One time: allow Tony to install its own updates.
            c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Voice.say(c, "Please allow Tony to install updates, then say check for updates again.", null);
            return;
        }
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(params);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            HttpURLConnection d = (HttpURLConnection) new URL(r.url).openConnection(); // GitHub redirects to its file server
            d.setInstanceFollowRedirects(true);
            d.setRequestProperty("User-Agent", "TonyAssistant");
            d.setConnectTimeout(15000);
            d.setReadTimeout(60000);
            try (InputStream in = d.getInputStream(); OutputStream out = s.openWrite("tony.apk", 0, -1)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            Intent done = new Intent(c, UpdateReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
        }
    }
}
