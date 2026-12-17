package com.tony.assistant;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tony's panel on the lock screen (the assistant panel cannot draw there). Safe things work while
 * locked; anything private asks the user to unlock first, then continues.
 */
public class LockActivity extends Activity {
    static volatile boolean visible;

    /** Allowed without unlocking. */
    private static final EnumSet<Parser.Type> SAFE = EnumSet.of(
            Parser.Type.TIME, Parser.Type.DATE, Parser.Type.BATTERY, Parser.Type.WEATHER, Parser.Type.CALC,
            Parser.Type.JOKE, Parser.Type.HELLO, Parser.Type.WHO, Parser.Type.HELP, Parser.Type.THANKS,
            Parser.Type.COIN, Parser.Type.DICE, Parser.Type.FLASH_ON, Parser.Type.FLASH_OFF,
            Parser.Type.VOLUME_UP, Parser.Type.VOLUME_DOWN, Parser.Type.MUTE, Parser.Type.MEDIA,
            Parser.Type.ALARM, Parser.Type.TIMER, Parser.Type.ASK, Parser.Type.CALL_CONTROL);

    private static Brain BRAIN;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    private Actions actions;
    private SpeechRecognizer recognizer;
    private boolean listening;
    private int speechRetries; // quiet retries after a speech-service hiccup
    private int turn;
    private int misses;
    private TextView heard, reply;
    private View glow;
    private ObjectAnimator glowAnim;

    static void open(Context c) {
        c.startActivity(new Intent(c, LockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    static boolean phoneLocked(Context c) {
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        return km != null && km.isKeyguardLocked();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.session_panel);
        actions = Actions.shared(this);
        BRAIN = Brain.get(this);
        Voice.init(this);
        heard = findViewById(R.id.heard);
        reply = findViewById(R.id.reply);
        glow = findViewById(R.id.glow);
        ((TextView) findViewById(R.id.open_app)).setText(new Prefs(this).assistantName().substring(0, 1).toUpperCase(Locale.ROOT));
        findViewById(R.id.scrim).setOnClickListener(v -> finish());
        findViewById(R.id.card).setOnClickListener(v -> {});
        findViewById(R.id.panel_mic).setOnClickListener(v -> { if (listening) stopListening(); else listen(); });
        findViewById(R.id.open_app).setOnClickListener(v -> unlockThen(() ->
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))));
        glowAnim = ObjectAnimator.ofFloat(glow, View.ALPHA, 0.25f, 1f);
        glowAnim.setDuration(700);
        glowAnim.setRepeatMode(ValueAnimator.REVERSE);
        glowAnim.setRepeatCount(ValueAnimator.INFINITE);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        start();
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        WakeService.pauseIfRunning();
        start();
    }

    @Override protected void onPause() {
        visible = false;
        turn++;
        main.removeCallbacksAndMessages(null);
        stopListening();
        WakeService.resumeIfRunning();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        super.onDestroy();
    }

    private void start() {
        misses = 0;
        turn++;
        main.removeCallbacksAndMessages(null);
        heard.setText("");
        reply.setText("");
        main.postDelayed(this::listen, 250);
    }

    // ---------------- listening ----------------

    private void listen() {
        main.removeCallbacksAndMessages(null);
        Voice.stop();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            reply.setText("Please unlock and allow the microphone for Tony.");
            return;
        }
        if (recognizer == null) {
            recognizer = Speech.create(this);
            if (recognizer == null) { reply.setText("No speech recognizer found."); return; }
            recognizer.setRecognitionListener(new Listener());
        }
        Intent i = Speech.intent();
        listening = true;
        heard.setText("Listening...");
        heard.setAlpha(0.6f);
        if (!actions.waitingForAnswer() && !new Prefs(this).live()) reply.setText("");
        glowAnim.start();
        recognizer.startListening(i);
    }

    private void stopListening() {
        if (!listening) return;
        listening = false;
        if (recognizer != null) recognizer.cancel();
        glowAnim.cancel();
        glow.setAlpha(0.35f);
    }

    private class Listener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle p) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rms) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onError(int error) {
            stopListening();
            if (error == SpeechRecognizer.ERROR_CLIENT) return;
            if (Speech.retryable(error) && speechRetries++ < 2) {
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                main.postDelayed(LockActivity.this::listen, 400);
                return;
            }
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) silence();
            else if (keepTalking()) {
                heard.setText(Speech.message(error));
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                main.postDelayed(() -> { if (!listening && !isFinishing()) listen(); }, 2000);
            } else reply.setText(Speech.message(error));
        }
        @Override public void onResults(Bundle results) {
            speechRetries = 0;
            stopListening();
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && !list.get(0).trim().isEmpty()) handle(list.get(0));
            else silence();
        }
        @Override public void onPartialResults(Bundle partial) {
            ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && !list.get(0).isEmpty()) { heard.setText(list.get(0)); heard.setAlpha(1f); }
        }
        @Override public void onEvent(int type, Bundle p) {}
    }

    // ---------------- answering ----------------

    /** Live conversation: keep listening until "done" / "bye", while the screen is on. */
    private boolean keepTalking() {
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        return new Prefs(this).live() && (pm == null || pm.isInteractive());
    }

    private void silence() {
        if (keepTalking()) {
            misses++;
            heard.setText(misses >= 3 ? "Still here. Say \"done\" to close." : "I'm listening...");
            heard.setAlpha(0.6f);
            main.postDelayed(() -> { if (!listening && !isFinishing()) listen(); }, misses > 10 ? 1500 : 300);
        } else {
            reply.setText(misses > 1 ? "Bye for now." : "I didn't catch that. Tap the mic to try again.");
            closeLater(2500);
        }
    }

    private void handle(String said) {
        misses = 0;
        if (Parser.isGoodbye(said) && !actions.waitingForAnswer()) {
            heard.setText(said);
            reply.setText("Bye!");
            Voice.say(this, "Bye!", null);
            closeLater(1200);
            return;
        }
        heard.setText(said);
        heard.setAlpha(1f);
        // An answer to Tony's own question belongs to a command that was already allowed.
        boolean safe = actions.waitingForAnswer() || allSafe(Parser.parseAll(said), new Prefs(this).lockCalls());
        if (phoneLocked(this) && !safe) {
            reply.setText("Please unlock your phone first.");
            Voice.say(this, "Please unlock your phone first.", null);
            unlockThen(() -> run(said));
            return;
        }
        run(said);
    }

    private static boolean allSafe(List<Parser.Command> steps, boolean callsAndSms) {
        for (Parser.Command c : steps) {
            if (SAFE.contains(c.type)) continue;
            if (callsAndSms && (c.type == Parser.Type.CALL || c.type == Parser.Type.SMS
                    || c.type == Parser.Type.READ_MESSAGES || c.type == Parser.Type.REPLY)) continue; // like Siri
            return false;
        }
        return true;
    }

    private void run(String said) {
        final int myTurn = turn;
        final StringBuilder shown = new StringBuilder();
        Runner.handle(this, actions, BRAIN, WORKER, said, new Runner.Ui() {
            @Override public void step(String r) {
                if (shown.length() > 0) shown.append('\n');
                shown.append(r);
                reply.setText(shown);
            }
            @Override public void thinking() { reply.setText(shown.length() > 0 ? shown + "\nThinking..." : "Thinking..."); }
            @Override public void progress(String t) { reply.setText(shown.length() > 0 ? shown + "\n" + t : t); }
            @Override public void finished(String all, boolean launched, boolean expectsAnswer) {
                if (expectsAnswer) {
                    Voice.say(LockActivity.this, all, () -> { if (myTurn == turn) listen(); });
                } else if (launched) {
                    Voice.say(LockActivity.this, all, null);
                    finish();
                } else if (new Prefs(LockActivity.this).live()) {
                    Voice.say(LockActivity.this, all, () -> { if (myTurn == turn) listen(); });
                } else {
                    Voice.say(LockActivity.this, all, () -> { if (myTurn == turn) closeLater(2500); });
                }
            }
        });
    }

    /** Shows the fingerprint / PIN screen; runs next after the phone is unlocked. */
    private void unlockThen(Runnable next) {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km == null || !km.isKeyguardLocked()) { next.run(); return; }
        km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { main.postDelayed(next, 300); }
            @Override public void onDismissCancelled() { reply.setText("Okay, cancelled."); closeLater(2000); }
            @Override public void onDismissError() { reply.setText("Please unlock your phone and try again."); }
        });
    }

    private void closeLater(long ms) {
        final int myTurn = turn;
        main.postDelayed(() -> { if (myTurn == turn && !listening) finish(); }, ms);
    }
}
