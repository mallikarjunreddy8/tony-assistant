package com.tony.assistant;

import android.content.Context;
import android.content.SharedPreferences;

/** Small settings store. */
final class Prefs {
    static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getSharedPreferences("tony", Context.MODE_PRIVATE);
        Brain.backupKey = backupKey();
        Speech.language = language();
        Parser.setNames(assistantName());
    }

    /** Groq key for the backup AI (optional). */
    String backupKey() { return p.getString("backup_key", "").trim(); }
    void setBackupKey(String k) { p.edit().putString("backup_key", k.trim()).apply(); Brain.backupKey = k.trim(); }

    /** Any AI available (Gemini or the backup). */
    boolean hasAi() { return !geminiKey().isEmpty() || !backupKey().isEmpty(); }

    String geminiKey() { return p.getString("gemini_key", "").trim(); }
    String geminiModel() {
        String m = p.getString("gemini_model", "").trim();
        // Old default saved by earlier versions, or a model Google retired: use the current one.
        if (m.isEmpty() || m.equals("gemini-2.5-flash") || m.equals(Brain.retired)) m = Brain.replacement != null ? Brain.replacement : DEFAULT_MODEL;
        return m;
    }
    boolean wakeWord() { return p.getBoolean("wake_word", false); }
    boolean firstRunDone() { return p.getBoolean("first_run_done_v2", false); }

    void setGemini(String key, String model) { p.edit().putString("gemini_key", key.trim()).putString("gemini_model", model.trim()).apply(); }
    void setWakeWord(boolean on) { p.edit().putBoolean("wake_word", on).apply(); }
    void setFirstRunDone() { p.edit().putBoolean("first_run_done_v2", true).apply(); }

    /** Siri-style: calls and SMS work without unlocking (on by default). */
    boolean lockCalls() { return p.getBoolean("lock_calls", true); }
    void setLockCalls(boolean on) { p.edit().putBoolean("lock_calls", on).apply(); }

    /** Live conversation: keep listening after each answer (on by default). */
    boolean live() { return p.getBoolean("live", true); }
    void setLiveMode(boolean on) { p.edit().putBoolean("live", on).apply(); }

    /** The user's name, used to sign letters and emails. */
    String userName() { return p.getString("user_name", "").trim(); }
    void setUserName(String n) { p.edit().putString("user_name", n.trim()).apply(); }

    /** Talking language, e.g. "hi-IN", "te-IN"; empty = phone language. */
    String language() { return p.getString("language", "").trim(); }
    void setLanguage(String l) { p.edit().putString("language", l).apply(); Speech.language = l; Speech.noLanguage = false; }

    /** Say "Call from ..." when a call rings (off unless the user turns it on). */
    boolean announceCalls() { return p.getBoolean("announce_calls_v2", false); }
    void setAnnounceCalls(boolean on) { p.edit().putBoolean("announce_calls_v2", on).apply(); }

    // ---- "only my voice" ----
    boolean ownerOnly() { return p.getBoolean("owner_only", false); }
    void setOwnerOnly(boolean on) { p.edit().putBoolean("owner_only", on).apply(); }
    float voiceThreshold() { return p.getFloat("voice_threshold", 0.5f) + p.getFloat("voice_strictness", 0f); }
    void setVoiceStrictness(float s) { p.edit().putFloat("voice_strictness", s).apply(); }
    float voiceStrictness() { return p.getFloat("voice_strictness", 0f); }
    double[] ownerVoice() {
        try {
            org.json.JSONArray a = new org.json.JSONArray(p.getString("owner_voice", ""));
            double[] v = new double[a.length()];
            for (int i = 0; i < v.length; i++) v[i] = a.getDouble(i);
            return v.length == 0 ? null : v;
        } catch (Exception e) { return null; }
    }
    void setOwnerVoice(double[] v, double threshold) {
        org.json.JSONArray a = new org.json.JSONArray();
        for (double x : v) try { a.put(x); } catch (Exception ignored) {}
        p.edit().putString("owner_voice", a.toString()).putFloat("voice_threshold", (float) threshold).putBoolean("owner_only", true).apply();
    }

    /** The assistant's name on this phone (wake word too), default Tony. */
    String assistantName() { String n = p.getString("assistant_name", "").trim(); return n.isEmpty() ? "Tony" : n; }
    void setAssistantName(String n) { p.edit().putString("assistant_name", n.trim()).apply(); Parser.setNames(n); }

    String city() { return p.getString("city", "").trim(); }
    void setCity(String c) { p.edit().putString("city", c.trim()).apply(); }

    /** Notes, newest last, one per line. */
    String notes() { return p.getString("notes", ""); }
    void setNotes(String n) { p.edit().putString("notes", n).apply(); }
}
