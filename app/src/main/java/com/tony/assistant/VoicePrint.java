package com.tony.assistant;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * "Only my voice": compares the voice that said "Tony" with the owner's voice fingerprint
 * (a Vosk x-vector, computed and kept on the phone only).
 */
final class VoicePrint {
    private VoicePrint() {}

    private static final String TAG = "TonyVoice";

    /** The speaker vector in a Vosk result, or null. */
    static double[] vector(String json) {
        try {
            JSONArray a = new JSONObject(json).optJSONArray("spk");
            if (a == null || a.length() == 0) return null;
            double[] v = new double[a.length()];
            for (int i = 0; i < v.length; i++) v[i] = a.getDouble(i);
            return v;
        } catch (Exception e) { return null; }
    }

    static double similarity(double[] a, double[] b) {
        if (a == null || b == null || a.length != b.length) return -1;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
        return na == 0 || nb == 0 ? -1 : dot / Math.sqrt(na * nb);
    }

    /** True when "only my voice" is off, or the voice is close enough to the owner's. */
    static boolean accept(Context c, String json) {
        Prefs p = new Prefs(c);
        if (!p.ownerOnly()) return true;
        double[] owner = p.ownerVoice();
        if (owner == null) return true; // not taught yet
        double[] v = vector(json);
        if (v == null) { Log.i(TAG, "no voice fingerprint in this result (too short): accepted"); return true; } // never lock the owner out
        double sim = similarity(owner, v);
        boolean ok = sim >= p.voiceThreshold();
        if (ok) learn(p, owner, v); // keep learning the owner's voice
        Log.i(TAG, String.format(java.util.Locale.ROOT, "voice similarity %.2f (needs %.2f): %s", sim, p.voiceThreshold(), ok ? "owner" : "someone else"));
        return ok;
    }

    /** Moves the stored fingerprint a little toward an accepted sample (5%). */
    private static void learn(Prefs p, double[] owner, double[] v) {
        double nv = 0;
        for (double x : v) nv += x * x;
        nv = Math.sqrt(nv);
        if (nv == 0) return;
        double[] m = new double[owner.length];
        for (int i = 0; i < m.length; i++) m[i] = owner[i] * 0.95 + v[i] / nv * 0.05;
        p.setOwnerVoice(m, p.voiceThreshold() - p.voiceStrictness());
    }

    /** Averages the samples into the owner's fingerprint and picks a threshold that fits them. */
    static String teach(Context c, List<double[]> samples) {
        int n = samples.get(0).length;
        double[] mean = new double[n];
        for (double[] s : samples) {
            double norm = 0;
            for (double x : s) norm += x * x;
            norm = Math.sqrt(norm);
            for (int i = 0; i < n; i++) mean[i] += s[i] / norm / samples.size();
        }
        double worst = 1;
        for (double[] s : samples) worst = Math.min(worst, similarity(mean, s));
        double threshold = Math.max(0.20, Math.min(0.60, worst - 0.15)); // forgiving: short words give rough fingerprints
        new Prefs(c).setOwnerVoice(mean, threshold);
        Log.i(TAG, String.format(java.util.Locale.ROOT, "taught: %d samples, worst %.2f, threshold %.2f", samples.size(), worst, threshold));
        return String.format(java.util.Locale.ROOT, "%.2f", threshold);
    }
}
