package com.tony.assistant;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.List;

/**
 * Creates a Google speech recognizer. When Tony is the default assistant, Android makes Tony's own
 * (forwarding) recognition service the system default, so we always pick Google's service explicitly.
 */
final class Speech {
    private Speech() {}

    private static final String[] PREFERRED = {
            "com.google.android.googlequicksearchbox", "com.google.android.tts", "com.google.android.as"};

    /** Set when Google said our language is not available: then let it pick the language itself. */
    static volatile boolean noLanguage;

    /** Language chosen with "talk in Telugu" (set by Prefs users); empty = phone language. */
    static volatile String language = "";

    /** The listening request used everywhere. */
    static Intent intent() {
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        if (!noLanguage) i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, language != null && !language.isEmpty() ? language : java.util.Locale.getDefault().toLanguageTag());
        return i;
    }

    /**
     * Errors worth a quiet retry with a fresh recognizer: 3 audio, 4 server, 8 busy, 10 too many requests,
     * 11 server disconnected, 12/13 language (retried without a language).
     */
    static boolean retryable(int error) {
        if (error == 12 || error == 13) { noLanguage = true; return true; }
        return error == 3 || error == 4 || error == 8 || error == 10 || error == 11 || error == 1 || error == 2;
    }

    /** Plain words instead of error numbers. */
    static String message(int error) {
        switch (error) {
            case 1: case 2: return "Speech needs the internet right now. Please check your connection.";
            case 9: return "Tony needs the microphone permission.";
            case 6: case 7: return "I didn't hear anything. Tap the mic to try again.";
            default: return "I couldn't hear you properly. Tap the mic to try again.";
        }
    }

    /** Returns null when the phone has no speech recognizer. Call on the main thread. */
    static SpeechRecognizer create(Context c) {
        List<ResolveInfo> list = c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        ComponentName best = null;
        int bestRank = Integer.MAX_VALUE;
        for (ResolveInfo r : list) {
            String pkg = r.serviceInfo.packageName;
            if (pkg.equals(c.getPackageName())) continue;
            int rank = PREFERRED.length;
            for (int i = 0; i < PREFERRED.length; i++) if (PREFERRED[i].equals(pkg)) rank = i;
            if (rank < bestRank) { bestRank = rank; best = new ComponentName(pkg, r.serviceInfo.name); }
        }
        return best == null ? null : SpeechRecognizer.createSpeechRecognizer(c, best);
    }
}
