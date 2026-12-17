package com.tony.assistant;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/** App-wide text-to-speech, so Tony keeps talking after the pop-up panel closes. */
final class Voice {
    private Voice() {}

    private static TextToSpeech tts;
    private static boolean ready;
    private static String pending;
    private static Runnable onDone;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void init(Context c) {
        if (tts != null) return;
        tts = new TextToSpeech(c.getApplicationContext(), code -> {
            if (code != TextToSpeech.SUCCESS) return;
            int r = tts.setLanguage(Locale.getDefault());
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { tts.setLanguage(Locale.US); english = Locale.US; }
            tts.setPitch(0.95f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { finished(); }
                @Override public void onError(String id) { finished(); }
            });
            ready = true;
            if (pending != null) { String p = pending; pending = null; speakNow(p); }
        });
    }

    /** Speaks text; done (may be null) runs on the main thread when speech ends. */
    static void say(Context c, String text, Runnable done) {
        init(c);
        onDone = done;
        if (ready) speakNow(text); else pending = text;
    }

    static void stop() {
        pending = null;
        onDone = null;
        if (tts != null) tts.stop();
    }

    /** Time until which Tony's own voice may still be heard by the microphone. */
    static volatile long quietUntil;

    static boolean speakingRecently() { return (tts != null && tts.isSpeaking()) || System.currentTimeMillis() < quietUntil; }

    private static void speakNow(String text) {
        quietUntil = System.currentTimeMillis() + 1500 + text.length() * 90L; // rough length of the speech
        tts.setLanguage(localeFor(text));
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tony");
    }

    /** Hindi, Telugu, Tamil... answers are spoken with a voice for that script. */
    static Locale localeFor(String text) {
        for (int i = 0; i < text.length(); i++) {
            Character.UnicodeBlock b = Character.UnicodeBlock.of(text.charAt(i));
            if (b == Character.UnicodeBlock.DEVANAGARI) return new Locale("hi", "IN");
            if (b == Character.UnicodeBlock.TELUGU) return new Locale("te", "IN");
            if (b == Character.UnicodeBlock.TAMIL) return new Locale("ta", "IN");
            if (b == Character.UnicodeBlock.KANNADA) return new Locale("kn", "IN");
            if (b == Character.UnicodeBlock.MALAYALAM) return new Locale("ml", "IN");
            if (b == Character.UnicodeBlock.BENGALI) return new Locale("bn", "IN");
            if (b == Character.UnicodeBlock.GUJARATI) return new Locale("gu", "IN");
            if (b == Character.UnicodeBlock.GURMUKHI) return new Locale("pa", "IN");
            if (b == Character.UnicodeBlock.ORIYA) return new Locale("or", "IN");
            if (b == Character.UnicodeBlock.ARABIC) return new Locale("ur", "IN");
        }
        return english;
    }

    private static Locale english = Locale.getDefault();

    private static void finished() {
        quietUntil = System.currentTimeMillis() + 1000; // echo margin after speaking
        Runnable r = onDone;
        onDone = null;
        if (r != null) MAIN.post(r);
    }
}
