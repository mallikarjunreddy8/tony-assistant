package com.tony.assistant;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.util.ArrayList;
import java.util.List;

/** "Teach Tony my voice": the owner says "Tony" 5 times; Tony keeps a voice fingerprint (on the phone only). */
public class VoiceEnrollActivity extends Activity implements RecognitionListener {
    private static final int NEEDED = 6;
    private final List<double[]> samples = new ArrayList<>();
    private TextView big, small;
    private Recognizer recognizer;
    private SpeechService speech;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xFF0A0F1C);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        big = new TextView(this);
        big.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        big.setTextColor(0xFFE8F1FF);
        big.setGravity(Gravity.CENTER);
        small = new TextView(this);
        small.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        small.setTextColor(0xFF8091AD);
        small.setGravity(Gravity.CENTER);
        small.setPadding(0, pad / 2, 0, pad);
        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false);
        close.setOnClickListener(v -> finish());
        box.addView(big);
        box.addView(small);
        box.addView(close);
        setContentView(box);
    }

    @Override protected void onResume() {
        super.onResume();
        WakeService.pauseIfRunning(); // this screen uses the microphone now
        if (WakeService.sharedModel == null || WakeService.speakerModel == null) {
            big.setText("Please wait");
            small.setText("Turn on hands-free first, wait a few seconds, then open this again.");
            return;
        }
        update();
        try {
            recognizer = new Recognizer(WakeService.sharedModel, 16000f, "[\"" + name().toLowerCase(java.util.Locale.ROOT) + "\", \"[unk]\"]");
            recognizer.setSpeakerModel(WakeService.speakerModel);
            speech = new SpeechService(recognizer, 16000f);
            speech.startListening(this);
        } catch (Exception e) {
            small.setText("The microphone is busy. Close other apps that use it and try again.");
        }
    }

    @Override protected void onPause() {
        if (speech != null) { speech.stop(); speech.shutdown(); speech = null; }
        if (recognizer != null) { recognizer.close(); recognizer = null; }
        WakeService.resumeIfRunning();
        super.onPause();
    }

    private String name() { return new Prefs(this).assistantName(); }

    private void update() {
        if (samples.size() >= NEEDED) return;
        big.setText("Say \"" + name() + "\"  (" + (samples.size() + 1) + " of " + NEEDED + ")");
        small.setText("Speak normally, like you usually call " + name() + ". Only your voice will open " + name() + " afterwards.");
    }

    // ---- Vosk callbacks (main thread) ----

    @Override public void onPartialResult(String hypothesis) {}

    @Override public void onResult(String json) { take(json); }

    @Override public void onFinalResult(String json) { take(json); }

    @Override public void onError(Exception e) { small.setText("Microphone problem: " + e.getMessage()); }

    @Override public void onTimeout() {}

    private void take(String json) {
        if (samples.size() >= NEEDED) return;
        String text;
        try { text = new JSONObject(json).optString("text"); } catch (Exception e) { return; }
        if (!(" " + text + " ").contains(" " + name().toLowerCase(java.util.Locale.ROOT) + " ")) return;
        double[] v = VoicePrint.vector(json);
        if (v == null) { small.setText("I heard you but couldn't get your voice. Say " + name() + " a little longer."); return; }
        samples.add(v);
        Log.i("TonyVoice", "sample " + samples.size());
        if (samples.size() < NEEDED) { update(); return; }
        String threshold = VoicePrint.teach(this, samples);
        big.setText("Done! ✓");
        small.setText("Only your voice opens " + name() + " now. If Tony ignores you too often, lower the strictness in settings. (match level " + threshold + ")");
        Voice.say(this, "Got it. Now only your voice opens me.", null);
    }
}
