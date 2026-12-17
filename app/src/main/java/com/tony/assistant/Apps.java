package com.tony.assistant;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The apps installed on this phone, and how to search inside the popular ones. */
final class Apps {
    private Apps() {}

    static final class App {
        final String label, pkg;
        App(String label, String pkg) { this.label = label; this.pkg = pkg; }
    }

    private static List<App> cache;
    private static long cachedAt;

    /** Launcher apps (cached for 5 minutes). */
    static synchronized List<App> installed(Context c) {
        if (cache != null && System.currentTimeMillis() - cachedAt < 300_000) return cache;
        PackageManager pm = c.getPackageManager();
        List<App> out = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (r.activityInfo.packageName.equals(c.getPackageName())) continue;
            out.add(new App(String.valueOf(r.loadLabel(pm)), r.activityInfo.packageName));
        }
        cache = out;
        cachedAt = System.currentTimeMillis();
        return out;
    }

    /** "Swiggy, Zomato, WhatsApp, ..." for the AI. */
    static String names(Context c) {
        StringBuilder sb = new StringBuilder();
        for (App a : installed(c)) {
            if (sb.length() > 1800) break;
            if (sb.length() > 0) sb.append(", ");
            sb.append(a.label);
        }
        return sb.toString();
    }

    /** Best matching installed app, or null. */
    static App find(Context c, String name) {
        List<App> all = installed(c);
        List<String> labels = new ArrayList<>();
        for (App a : all) labels.add(a.label);
        int i = Match.best(name, labels, 60);
        return i < 0 ? null : all.get(i);
    }

    /** Search links that open an app's own search results. %s = the search words. */
    private static final Map<String, String> SEARCH = new HashMap<>();
    static {
        SEARCH.put("com.android.vending", "market://search?q=%s&c=apps");
        SEARCH.put("in.amazon.mShop.android.shopping", "https://www.amazon.in/s?k=%s");
        SEARCH.put("com.flipkart.android", "https://www.flipkart.com/search?q=%s");
        SEARCH.put("com.myntra.android", "https://www.myntra.com/%s");
        SEARCH.put("com.meesho.supply", "https://www.meesho.com/search?q=%s");
        SEARCH.put("in.swiggy.android", "https://www.swiggy.com/search?query=%s");
        SEARCH.put("com.application.zomato", "https://www.zomato.com/search?q=%s");
        SEARCH.put("com.google.android.apps.maps", "geo:0,0?q=%s");
        SEARCH.put("com.android.chrome", "https://www.google.com/search?q=%s");
        SEARCH.put("com.google.android.googlequicksearchbox", "https://www.google.com/search?q=%s");
        SEARCH.put("com.spotify.music", "spotify:search:%s");
        SEARCH.put("com.google.android.apps.youtube.music", "https://music.youtube.com/search?q=%s");
        SEARCH.put("com.google.android.youtube", "https://www.youtube.com/results?search_query=%s");
        SEARCH.put("com.linkedin.android", "https://www.linkedin.com/search/results/all/?keywords=%s");
        SEARCH.put("com.twitter.android", "https://twitter.com/search?q=%s");
        SEARCH.put("com.reddit.frontpage", "https://www.reddit.com/search/?q=%s");
        SEARCH.put("com.pinterest", "https://www.pinterest.com/search/pins/?q=%s");
        SEARCH.put("com.makemytrip", "https://www.makemytrip.com/");
        SEARCH.put("com.google.android.apps.photos", "https://photos.google.com/search/%s");
    }

    /** An intent that shows search results for the words inside that app, or null if unknown. */
    static Intent searchIntent(App app, String words) {
        String t = SEARCH.get(app.pkg);
        if (t == null) return null;
        String url = t.contains("%s") ? String.format(t, Uri.encode(words)) : t;
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(app.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
