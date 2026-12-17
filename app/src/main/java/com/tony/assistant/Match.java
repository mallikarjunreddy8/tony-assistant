package com.tony.assistant;

import java.util.List;
import java.util.Locale;

/** Fuzzy name matching for apps and contacts. Pure Java, testable on a PC. */
public final class Match {
    private Match() {}

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** 0..100, higher is better. */
    public static int score(String query, String name) {
        String q = norm(query), n = norm(name);
        if (q.isEmpty() || n.isEmpty()) return 0;
        if (q.equals(n)) return 100;
        for (String w : name.toLowerCase(Locale.ROOT).split("[\\s._-]+"))
            if (norm(w).equals(q)) return 85;
        if (n.startsWith(q) && q.length() >= 3) return 75;
        if (n.contains(q) && q.length() >= 4) return 65;
        if (q.contains(n) && n.length() >= 4) return 62; // "google maps" -> "Maps"
        int d = distance(q, n);
        int allowed = Math.max(1, Math.min(q.length(), n.length()) / 4);
        if (d <= allowed) return 60 - d;
        return 0;
    }

    /** Index of the best name with score >= minScore, or -1. */
    public static int best(String query, List<String> names, int minScore) {
        int best = -1, top = minScore - 1;
        for (int i = 0; i < names.size(); i++) {
            int sc = score(query, names.get(i));
            if (sc > top || (sc == top && best >= 0 && names.get(i).length() < names.get(best).length())) {
                top = sc; best = i;
            }
        }
        return best;
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}
