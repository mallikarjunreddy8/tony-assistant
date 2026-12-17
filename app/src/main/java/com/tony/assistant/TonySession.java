package com.tony.assistant;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.voice.VoiceInteractionSession;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tony's pop-up panel, shown over any app (like Gemini's overlay) when Tony is the default assistant.
 * Opens on "Tony" (wake word), a long-press of the power button, or the assistant gesture.
 */
final class TonySession extends VoiceInteractionSession {
    static volatile boolean showing;

    private static Brain BRAIN;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Shared between panel openings, so an open question ("What should I write?") survives. */
    private static Actions actions;
    private SpeechRecognizer recognizer;
    private boolean listening;
    private int speechRetries; // quiet retries after a speech-service hiccup
    private int turn; // ignores late answers after the panel was closed / reopened
    private int misses; // times nothing was heard in a row (live conversation)

    /** A live conversation is going on: it lasts until the user says "done" / "bye" (or presses back). */
    static volatile boolean liveActive;
    /** Tony is still doing what was asked (an app opening on top must not end the conversation). */
    private static volatile boolean working;
    private static boolean steppingAside;
    private static String lastAnswer = "";
    private static final Handler RESHOW = new Handler(Looper.getMainLooper());

    private TextView heard, reply;
    private View glow, mic, card;
    private ObjectAnimator glowAnim;

    TonySession(Context c) { super(c); }

    @Override public void onCreate() {
        super.onCreate();
        if (actions == null) actions = Actions.shared(getContext());
        BRAIN = Brain.get(getContext());
        Voice.init(getContext());
    }

    @Override public View onCreateContentView() {
        View v = getLayoutInflater().inflate(R.layout.session_panel, null);
        heard = v.findViewById(R.id.heard);
        reply = v.findViewById(R.id.reply);
        glow = v.findViewById(R.id.glow);
        mic = v.findViewById(R.id.panel_mic);
        card = v.findViewById(R.id.card);
        ((TextView) v.findViewById(R.id.open_app)).setText(new Prefs(getContext()).assistantName().substring(0, 1).toUpperCase(Locale.ROOT));
        v.findViewById(R.id.card).setOnClickListener(x -> {});
        mic.setOnClickListener(x -> { if (listening) stopListening(); else listen(); });
        v.findViewById(R.id.open_app).setOnClickListener(x -> {
            getContext().startActivity(new Intent(getContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            hide();
        });
        glowAnim = ObjectAnimator.ofFloat(glow, View.ALPHA, 0.25f, 1f);
        glowAnim.setDuration(700);
        glowAnim.setRepeatMode(ValueAnimator.REVERSE);
        glowAnim.setRepeatCount(ValueAnimator.INFINITE);
        return v;
    }

    @Override public void onShow(Bundle args, int flags) {
        super.onShow(args, flags);
        boolean keepGoing = args != null && args.getBoolean("continue") && liveActive;
        showing = true;
        misses = 0;
        turn++;
        WakeService.pauseIfRunning();
        main.removeCallbacksAndMessages(null);
        Voice.stop();
        if (keepGoing) {
            // Back after an app opened or a tap: same conversation, show the last answer.
            heard.setText("");
            reply.setText(lastAnswer);
        } else {
            liveActive = new Prefs(getContext()).live();
            heard.setText("");
            reply.setText("");
        }
        main.postDelayed(this::listen, 200);
    }

    /** Only the pill takes touches; the rest of the screen keeps working, so you can use the phone while Tony listens. */
    @Override public void onComputeInsets(Insets out) {
        super.onComputeInsets(out);
        if (card == null || card.getWidth() == 0) return;
        int[] at = new int[2];
        card.getLocationInWindow(at);
        out.contentInsets.set(0, 0, 0, 0);
        out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
        out.touchableRegion.set(at[0], at[1], at[0] + card.getWidth(), at[1] + card.getHeight());
    }

    @Override public void onHide() {
        // Ends the conversation only when the user closed it (back / "done"), not when an app Tony opened covered it.
        if (!steppingAside && !working) liveActive = false;
        steppingAside = false;
        showing = false;
        turn++;
        main.removeCallbacksAndMessages(null);
        stopListening();
        WakeService.resumeIfRunning();
        super.onHide();
    }

    @Override public void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        super.onDestroy();
    }

    // ---------------- listening ----------------

    private void listen() {
        main.removeCallbacksAndMessages(null);
        Voice.stop();
        if (getContext().checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            show("", "Please open the Tony app once and allow the microphone.");
            return;
        }
        if (recognizer == null) {
            recognizer = Speech.create(getContext());
            if (recognizer == null) { show("", "No speech recognizer found. Please update the Google app."); return; }
            recognizer.setRecognitionListener(new Listener());
        }
        Intent i = Speech.intent();
        listening = true;
        heard.setText("Listening...");
        heard.setAlpha(0.6f);
        if (actions == null || (!actions.waitingForAnswer() && !new Prefs(getContext()).live())) reply.setText(""); // keep the last answer visible
        glowAnim.start();
        recognizer.startListening(i);
    }

    private void stopListening() {
        if (!listening) return;
        listening = false;
        if (recognizer != null) recognizer.cancel();
        if (glowAnim != null) glowAnim.cancel();
        if (glow != null) glow.setAlpha(0.35f);
    }

    private class Listener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle p) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rms) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onError(int error) {
            stopListening();
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                silence();
            } else if (Speech.retryable(error) && speechRetries++ < 2) {
                // Speech service hiccup (e.g. 11 disconnected): new recognizer, listen again quietly.
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                main.postDelayed(TonySession.this::listen, 400);
            } else if (liveActive) {
                // Live: never give up. Show the problem, then listen again a bit later.
                if (error != SpeechRecognizer.ERROR_CLIENT) heard.setText(Speech.message(error));
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                final int myTurn = turn;
                main.postDelayed(() -> { if (myTurn == turn && showing && !listening) listen(); }, 2000);
            } else if (error != SpeechRecognizer.ERROR_CLIENT) show("", Speech.message(error));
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

    /** Nothing heard. In a live conversation, keep listening until "done" / "bye"; otherwise close. */
    private void silence() {
        if (liveActive) {
            misses++;
            heard.setText(misses >= 3 ? "Still here. Say \"done\" to close." : "I'm listening...");
            heard.setAlpha(0.6f);
            final int myTurn = turn;
            // After a long quiet spell, wait a little between tries to save battery.
            main.postDelayed(() -> { if (myTurn == turn && showing && !listening) listen(); }, misses > 10 ? 1500 : 300);
        } else {
            show("", misses > 1 ? "Bye for now. Say Tony when you need me." : "I didn't catch that. Tap the mic to try again.");
            hideLater(2500);
        }
    }

    private void handle(String said) {
        misses = 0;
        if (Parser.isGoodbye(said) && !actions.waitingForAnswer()) {
            show(said, "Bye! Say Tony when you need me.");
            Voice.say(getContext(), "Bye!", null);
            hideLater(1200);
            return;
        }
        final int myTurn = turn;
        final StringBuilder shown = new StringBuilder();
        show(said, "");
        working = true;
        // Every instruction in the sentence runs in order, even if an app opens on top of the panel.
        Runner.handle(getContext(), actions, BRAIN, WORKER, said, new Runner.Ui() {
            @Override public void step(String reply) {
                if (shown.length() > 0) shown.append('\n');
                shown.append(reply);
                show(said, shown.toString());
            }
            @Override public void thinking() { show(said, shown.length() > 0 ? shown + "\nThinking..." : "Thinking..."); }
            @Override public void progress(String t) { show(said, shown.length() > 0 ? shown + "\n" + t : t); }
            @Override public void finished(String all, boolean launched, boolean expectsAnswer) {
                working = false;
                if (myTurn != turn) {
                    // The panel was covered by an app Tony opened. In a live conversation, come back afterwards.
                    if (liveActive) { lastAnswer = all; comeBackAfter(all); }
                    else Voice.say(getContext(), all, null);
                    return;
                }
                if (expectsAnswer) {
                    // Tony asked a question: speak it, then listen for the answer.
                    Voice.say(getContext(), all, () -> { if (myTurn == turn) listen(); });
                } else if (launched && liveActive) {
                    // Live: step aside so the app (or the tap) can happen, then come back and keep listening.
                    lastAnswer = all;
                    steppingAside = true;
                    main.postDelayed(TonySession.this::hide, 300);
                    comeBackAfter(all);
                } else if (launched) {
                    // Another app opened: get out of the way and keep talking in the background.
                    Voice.say(getContext(), all, null);
                    main.postDelayed(TonySession.this::hide, 300);
                } else if (new Prefs(getContext()).live()) {
                    // Live conversation: answer, then keep listening for the next thing.
                    Voice.say(getContext(), all, () -> { if (myTurn == turn) listen(); });
                } else {
                    speakThenHide(all);
                }
            }
        });
    }

    /** Speaks, then shows the panel again in the same conversation (also if the speech never reports back). */
    private void comeBackAfter(String text) {
        final boolean[] done = {false};
        Runnable back = () -> {
            if (done[0]) return;
            done[0] = true;
            RESHOW.removeCallbacksAndMessages(null);
            RESHOW.postDelayed(() -> { if (liveActive && !showing) TonyInteractionService.showPanel(true); }, 1200);
        };
        Voice.say(getContext(), text, back);
        main.postDelayed(back, 2500 + 90L * text.length()); // backup in case the speech engine never says it finished
    }

    private void speakThenHide(String text) {
        final int myTurn = turn;
        Voice.say(getContext(), text, () -> { if (myTurn == turn) hideLater(2500); });
    }

    private void hideLater(long ms) {
        final int myTurn = turn;
        main.postDelayed(() -> { if (myTurn == turn && !listening) hide(); }, ms);
    }

    private void show(String said, String answer) {
        if (!said.isEmpty()) { heard.setText(said); heard.setAlpha(1f); }
        reply.setText(answer);
    }
}
