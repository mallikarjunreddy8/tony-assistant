package com.tony.assistant;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    static final String EXTRA_LISTEN = "listen";
    static final String EXTRA_UPDATE = "update";
    static volatile boolean visible;

    private Prefs prefs;
    private Actions actions;
    private Brain brain;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextToSpeech tts;
    private boolean ttsReady;
    private SpeechRecognizer recognizer;
    private boolean listening;
    private int speechRetries; // quiet retries after a speech-service hiccup

    private LinearLayout chat;
    private ScrollView scroll;
    private TextView status;
    private View micButton;
    private View pulse;
    private ObjectAnimator pulseAnim;
    private EditText input;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        prefs = new Prefs(this);
        actions = Actions.shared(this);
        brain = Brain.get(this);

        chat = findViewById(R.id.chat);
        scroll = findViewById(R.id.scroll);
        status = findViewById(R.id.status);
        micButton = findViewById(R.id.mic);
        pulse = findViewById(R.id.pulse);
        input = findViewById(R.id.input);
        ImageButton settings = findViewById(R.id.settings);
        Button send = findViewById(R.id.send);

        micButton.setOnClickListener(v -> { if (listening) stopListening(); else startListening(); });
        send.setOnClickListener(v -> sendTyped());
        input.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEND || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER)) { sendTyped(); return true; }
            return false;
        });
        settings.setOnClickListener(v -> showSettings());

        pulseAnim = ObjectAnimator.ofFloat(pulse, View.ALPHA, 0.15f, 0.6f);
        pulseAnim.setDuration(600);
        pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnim.setRepeatCount(ValueAnimator.INFINITE);

        Voice.init(this);

        tony("Hi, I'm " + prefs.assistantName() + ". Tap the mic and talk to me, or type below. Say \"what can you do\" for ideas.");
        ((TextView) findViewById(R.id.title)).setText(prefs.assistantName().toUpperCase(Locale.ROOT));
        if (state == null && SetupActivity.needed(this)) startActivity(new Intent(this, SetupActivity.class)); // guided setup
        else askPermissions();
        if (prefs.wakeWord() && granted(Manifest.permission.RECORD_AUDIO)) WakeService.start(this);
        handleLaunch(getIntent());
        Updater.checkSometimes(this);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunch(intent);
    }

    private void handleLaunch(Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_UPDATE, false)) {
            intent.removeExtra(EXTRA_UPDATE);
            handle("check for updates"); // tapped the "update available" notification
            return;
        }
        if (intent != null && intent.getBooleanExtra(EXTRA_LISTEN, false)) {
            intent.removeExtra(EXTRA_LISTEN);
            main.postDelayed(this::startListening, 400);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        WakeService.pauseIfRunning(); // free the microphone for the normal speech recognizer
    }

    @Override protected void onPause() {
        visible = false;
        stopListening();
        WakeService.resumeIfRunning();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();

        worker.shutdownNow();
        super.onDestroy();
    }

    // ---------------- talking ----------------

    private void sendTyped() {
        stopListening(); // typing replaces talking
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        handle(text);
    }

    private void handle(String said) {
        user(said);
        if (Parser.isGoodbye(said) && !actions.waitingForAnswer()) { tony("Bye! Tap the mic when you need me."); return; }
        // Every instruction in the sentence runs, one after another. If Tony asks a question
        // ("What should I write?"), it listens again by itself after speaking.
        Runner.handle(this, actions, brain, worker, said, new Runner.Ui() {
            @Override public void step(String reply) { setStatus(""); bubble(reply, false); }
            @Override public void thinking() { setStatus("Thinking..."); }
            @Override public void progress(String t) { setStatus(t); }
            @Override public void finished(String all, boolean launched, boolean expectsAnswer) {
                if (all.isEmpty()) return;
                boolean again = (expectsAnswer || prefs.live()) && !launched && visible;
                Voice.say(MainActivity.this, all, again ? MainActivity.this::startListening : null);
            }
        });
    }

    private void speak(String text) {
        Voice.say(this, text, null);
    }

    private void startListening() {
        if (!visible) return; // left the app meanwhile: don't take the mic from the "Tony" listener
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        Voice.stop();
        WakeService.pauseIfRunning();
        if (recognizer == null) {
            recognizer = Speech.create(this);
            if (recognizer == null) {
                tony("Speech recognition isn't available. Please install or update the Google app.");
                return;
            }
            recognizer.setRecognitionListener(new Listener());
        }
        Intent i = Speech.intent();
        listening = true;
        setStatus("Listening...");
        pulseAnim.start();
        recognizer.startListening(i);
    }

    private void stopListening() {
        if (!listening) return;
        listening = false;
        if (recognizer != null) recognizer.cancel();
        pulseAnim.cancel();
        pulse.setAlpha(0f);
        setStatus("");
    }

    private class Listener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rms) {
            float s = 1f + Math.max(0f, Math.min(rms, 10f)) / 25f;
            pulse.setScaleX(s); pulse.setScaleY(s);
        }
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() { setStatus("..."); }
        @Override public void onError(int error) {
            stopListening();
            if (error == SpeechRecognizer.ERROR_CLIENT) return;
            if (Speech.retryable(error) && speechRetries++ < 2) {
                if (recognizer != null) { recognizer.destroy(); recognizer = null; }
                main.postDelayed(MainActivity.this::startListening, 400);
                return;
            }
            setStatus(Speech.message(error));
        }
        @Override public void onResults(Bundle results) {
            speechRetries = 0;
            stopListening();
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && !list.get(0).trim().isEmpty()) handle(list.get(0));
        }
        @Override public void onPartialResults(Bundle partial) {
            ArrayList<String> list = partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty() && !list.get(0).isEmpty()) setStatus(list.get(0));
        }
        @Override public void onEvent(int type, Bundle params) {}
    }

    // ---------------- chat UI ----------------

    private void user(String text) { bubble(text, true); }

    private void tony(String text) { bubble(text, false); speak(text); }

    private void bubble(String text, boolean mine) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(0xFFE8F1FF);
        t.setBackgroundResource(mine ? R.drawable.bubble_user : R.drawable.bubble_tony);
        int pad = dp(12);
        t.setPadding(pad, dp(9), pad, dp(9));
        t.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.topMargin = dp(6);
        if (mine) lp.leftMargin = dp(48); else lp.rightMargin = dp(48);
        chat.addView(t, lp);
        while (chat.getChildCount() > 60) chat.removeViewAt(0);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void setStatus(String s) { status.setText(s); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ---------------- permissions & settings ----------------

    private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        String[] wanted = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS};
        for (String p : wanted) if (!granted(p)) need.add(p);
        if (!need.isEmpty() && !prefs.firstRunDone()) requestPermissions(need.toArray(new String[0]), 2);
        prefs.setFirstRunDone();
    }

    private void showSettings() {
        int pad = dp(20);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, dp(8), pad, 0);

        box.addView(button("Setup checklist (what is on / off)", v -> startActivity(new Intent(this, SetupActivity.class))));
        box.addView(button("Check for updates (now version " + BuildConfig.VERSION_NAME + ")", v -> handle("check for updates")));

        box.addView(note("Assistant name (also the wake word):"));
        EditText nameField = new EditText(this);
        nameField.setSingleLine(true);
        nameField.setText(prefs.assistantName());
        box.addView(nameField);

        Switch wake = new Switch(this);
        wake.setText("Hands-free: say \"Tony\" to wake me");
        wake.setChecked(prefs.wakeWord());
        box.addView(wake);
        box.addView(note("Works offline. Uses a little battery and shows a notification."));

        Switch live = new Switch(this);
        live.setText("Live conversation");
        live.setChecked(prefs.live());
        box.addView(live);
        box.addView(note("Tony keeps listening after each answer, even after opening an app, until you say done or bye."));

        Switch ownVoice = new Switch(this);
        ownVoice.setText("Only my voice opens Tony");
        ownVoice.setChecked(prefs.ownerOnly() && prefs.ownerVoice() != null);
        box.addView(ownVoice);
        box.addView(button(prefs.ownerVoice() == null ? "Teach Tony my voice" : "Teach my voice again", v -> startActivity(new Intent(this, VoiceEnrollActivity.class))));
        android.widget.SeekBar strict = new android.widget.SeekBar(this);
        strict.setMax(30); // -0.15 .. +0.15
        strict.setProgress(Math.round(prefs.voiceStrictness() * 100) + 15);
        box.addView(note("Strictness: left = accepts more easily (if Tony ignores you), right = stricter (if others can open it)."));
        box.addView(strict);

        Switch announce = new Switch(this);
        announce.setText("Announce incoming calls (off)");
        announce.setChecked(prefs.announceCalls());
        box.addView(announce);
        box.addView(note("Tony says who is calling. Then say answer, speaker, or decline - no need to say Tony."));

        Switch lockCalls = new Switch(this);
        lockCalls.setText("Calls and SMS on lock screen (like Siri)");
        lockCalls.setChecked(prefs.lockCalls());
        box.addView(lockCalls);
        box.addView(note("When off, Tony asks you to unlock first. WhatsApp and email always need unlocking."));

        boolean isDefault = TonyInteractionService.isDefault(this);
        box.addView(note(isDefault
                ? "\n✓ Tony is your default assistant: it pops up over any app (say \"Tony\" or hold the power button)."
                : "\nTo pop up over any app like Gemini, make Tony the default digital assistant:"));
        if (!isDefault) box.addView(button("Make Tony the default assistant", v -> openAssistantSettings()));

        boolean screenOn = ScreenService.isOn(this);
        box.addView(note(screenOn
                ? "\n✓ Screen control is on: \"tap send\", \"scroll down\", \"type hello\", \"go back\", and Tony can press Send after you say yes."
                : "\nScreen control lets Tony press buttons, scroll and type for you. Turn on \"Tony screen control\" in Accessibility. "
                + "If Android says it is restricted: App info → ⋮ (top right) → Allow restricted settings, then try again."));
        if (!screenOn) {
            box.addView(button("Turn on screen control", v -> start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
            box.addView(button("App info (Allow restricted settings)", v ->
                    start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));
        }

        box.addView(button("Allow pop-up over other apps (for hands-free)", v ->
                start(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
        box.addView(button("App permissions / Autostart / pop-ups", v ->
                start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))));
        box.addView(button("Battery: set Tony to \"No restrictions\"", v ->
                start(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))));

        TextView brainTitle = note("\nAI agent and smarter chat (free): paste a Google Gemini API key. With it and screen control on, Tony can do ANY task in any app step by step. Without it Tony uses its built-in commands and Wikipedia.");
        box.addView(brainTitle);
        EditText key = new EditText(this);
        key.setHint("Gemini API key (optional)");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(prefs.geminiKey());
        box.addView(key);
        EditText model = new EditText(this);
        model.setHint("Model (default " + Prefs.DEFAULT_MODEL + ")");
        model.setSingleLine(true);
        model.setText(prefs.geminiModel());
        box.addView(model);
        box.addView(button("Get a free key (Google AI Studio)", v ->
                start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))));

        box.addView(note("\nBackup AI for 24/7 (optional, free): when Gemini is busy, Tony uses Groq. Paste a Groq API key."));
        EditText backup = new EditText(this);
        backup.setHint("Groq API key (optional)");
        backup.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        backup.setText(prefs.backupKey());
        box.addView(backup);
        box.addView(button("Get a free Groq key", v ->
                start(new Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")))));

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Tony settings")
                .setView(sv)
                .setPositiveButton("Save", (d, w) -> {
                    prefs.setGemini(key.getText().toString(), model.getText().toString());
                    prefs.setBackupKey(backup.getText().toString());
                    prefs.setLockCalls(lockCalls.isChecked());
                    prefs.setAnnounceCalls(announce.isChecked());
                    String newName = nameField.getText().toString().trim().replaceAll("[^A-Za-z ]", "");
                    if (!newName.isEmpty() && !newName.equalsIgnoreCase(prefs.assistantName())) { prefs.setAssistantName(newName); WakeService.restartListening(); }
                    prefs.setOwnerOnly(ownVoice.isChecked() && prefs.ownerVoice() != null);
                    prefs.setVoiceStrictness((strict.getProgress() - 15) / 100f);
                    prefs.setLiveMode(live.isChecked());
                    boolean on = wake.isChecked();
                    prefs.setWakeWord(on);
                    if (on) {
                        if (!granted(Manifest.permission.RECORD_AUDIO)) {
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
                        } else {
                            WakeService.start(this);
                            WakeService.pauseIfRunning();
                            if (!Settings.canDrawOverlays(this))
                                tony("Hands-free is on. For me to pop up from other apps, please allow \"Display over other apps\" in settings.");
                            else tony("Hands-free is on. Just say Tony.");
                        }
                    } else WakeService.stop(this);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (prefs.wakeWord() && granted(Manifest.permission.RECORD_AUDIO) && WakeService.running == null) {
            WakeService.start(this);
            WakeService.pauseIfRunning();
        }
    }

    private TextView note(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setAlpha(0.75f);
        return t;
    }

    private Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    /** Opens Android's "Default digital assistant app" page (falls back to the default-apps list). */
    private void openAssistantSettings() {
        tony("Choose Default digital assistant app, then pick Tony.");
        try { startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)); return; } catch (Exception ignored) {}
        start(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }

    private void start(Intent i) {
        try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }
}
