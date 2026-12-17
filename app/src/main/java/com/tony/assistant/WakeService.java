package com.tony.assistant;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Listens for the word "Tony" fully offline (Vosk small English model) and opens Tony when heard.
 * Runs as a foreground service with a permanent notification, as Android requires for the microphone.
 */
public class WakeService extends Service implements RecognitionListener {
    private static final String TAG = "TonyWake";
    private static final String MODEL_ASSET = "vosk-small-en.zip";
    private static final String MODEL_VERSION = "vosk-model-small-en-us-0.15";
    /** Words the offline listener knows: the assistant's name, in-call commands and call words. */
    private String grammar() {
        String n = new Prefs(this).assistantName().toLowerCase(java.util.Locale.ROOT).replace("\"", "");
        String[] g = {n, "hey " + n, "answer", "accept", "decline", "speaker", "cut", "answer on speaker",
                n + " speaker", n + " speaker on", n + " speaker off", n + " mute", n + " mute off", n + " end call", n + " cut call", n + " cut", "[unk]"};
        org.json.JSONArray a = new org.json.JSONArray();
        for (String s : g) a.put(s);
        return a.toString();
    }

    /** The current name, as matched in results (" buddy "). */
    private String nameWord() { return " " + new Prefs(this).assistantName().toLowerCase(java.util.Locale.ROOT) + " "; }

    /** Name changed: rebuild the listener with the new word. */
    static void restartListening() {
        WakeService s = running;
        if (s == null) return;
        s.main.post(() -> { s.stopListening(); s.listen(); });
    }
    private static final String CH_RUN = "wake", CH_ALERT = "wake_alert";

    /** The running instance (same process), so the screen can pause it while it uses the mic. */
    static volatile WakeService running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Model model;
    /** Shared with the teach-your-voice screen. */
    static volatile Model sharedModel;
    static volatile org.vosk.SpeakerModel speakerModel;
    private Recognizer recognizer;
    private SpeechService speech;
    private boolean paused;

    static void start(Context c) {
        c.startForegroundService(new Intent(c, WakeService.class));
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, WakeService.class));
    }

    /** Notification the user taps once to start hands-free again (when Android won't let Tony start it alone). */
    static void askToStart(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_ALERT, "Tony heard you", NotificationManager.IMPORTANCE_HIGH));
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        nm.notify(3, new Notification.Builder(c, CH_ALERT)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Tap to start Tony")
                .setContentText("Hands-free \"Tony\" needs one tap after a restart.")
                .setContentIntent(PendingIntent.getActivity(c, 3, i, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build());
    }

    /** While a call rings, make sure the listener runs (even if a Tony screen paused it). */
    static void callMode(boolean on) {
        WakeService s = running;
        if (s == null) return;
        if (on) s.resume();
    }

    static void pauseIfRunning() { WakeService s = running; if (s != null) s.pause(); }
    static void resumeIfRunning() { WakeService s = running; if (s != null) s.resume(); }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        paused = MainActivity.visible; // the open screen owns the mic; it resumes us when it closes
        watchCalls();
        channels();
        Notification n = new Notification.Builder(this, CH_RUN)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(new Prefs(this).assistantName() + " is ready")
                .setContentText("Say \"" + new Prefs(this).assistantName() + "\" to talk. Tap to open.")
                .setContentIntent(openTony(false))
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, n);

        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                File dir = unpackModel();
                Model m = new Model(dir.getAbsolutePath());
                sharedModel = m;
                try {
                    File spkDir = unpack("vosk-spk.zip", "vosk-model-spk-0.4");
                    speakerModel = new org.vosk.SpeakerModel(spkDir.getAbsolutePath());
                } catch (Exception e) { Log.w(TAG, "speaker model not loaded", e); }
                main.post(() -> { model = m; listen(); main.postDelayed(watchdog, 15000); });
            } catch (Exception e) {
                Log.e(TAG, "model load failed", e);
                main.post(this::stopSelf);
            }
        });
    }

    /** Safety net: if no Tony screen is open, make sure the wake listener is running. */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (paused && !MainActivity.visible && !TonySession.showing && !LockActivity.visible) {
                Log.i(TAG, "watchdog: resuming wake listener");
                paused = false;
                listen();
            } else if (!paused && speech == null && model != null) {
                listen();
            }
            Updater.checkSometimes(WakeService.this); // at most every 6 hours
            main.postDelayed(this, 15000);
        }
    };

    // ---- incoming phone calls: announce them (works without any notification) ----
    private Object callWatcher;

    @SuppressWarnings("deprecation")
    private void watchCalls() {
        if (checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        android.telephony.TelephonyManager tm = getSystemService(android.telephony.TelephonyManager.class);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                CallState cb = new CallState();
                tm.registerTelephonyCallback(getMainExecutor(), cb);
                callWatcher = cb;
            } else {
                android.telephony.PhoneStateListener l = new android.telephony.PhoneStateListener() {
                    @Override public void onCallStateChanged(int state, String number) { onPhoneState(state); }
                };
                tm.listen(l, android.telephony.PhoneStateListener.LISTEN_CALL_STATE);
                callWatcher = l;
            }
        } catch (Exception e) { Log.w(TAG, "call watch failed", e); }
    }

    private void onPhoneState(int state) {
        Log.i(TAG, "call state " + state);
        NotifService.phoneState = state;
        if (state == android.telephony.TelephonyManager.CALL_STATE_RINGING) {
            // give the call screen a moment to show the name
            main.postDelayed(() -> NotifService.phoneRinging(this), 700);
        } else {
            NotifService.phoneIdle();
        }
    }

    @android.annotation.TargetApi(31)
    private final class CallState extends android.telephony.TelephonyCallback implements android.telephony.TelephonyCallback.CallStateListener {
        @Override public void onCallStateChanged(int state) { onPhoneState(state); }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        running = null;
        stopListening();
        if (model != null) model.close();
        super.onDestroy();
    }

    void pause() { main.post(() -> { paused = true; stopListening(); }); }

    void resume() { main.post(() -> { paused = false; listen(); }); }

    private void listen() {
        if (paused || model == null || speech != null) return;
        try {
            recognizer = new Recognizer(model, 16000f, grammar());
            recognizer.setWords(true); // word confidences, used for call commands
            if (speakerModel != null) recognizer.setSpeakerModel(speakerModel); // voice fingerprint for "only my voice"
            speech = new SpeechService(recognizer, 16000f);
            speech.startListening(this);
        } catch (Exception e) {
            Log.e(TAG, "mic start failed", e);
            stopListening();
            main.postDelayed(this::listen, 5000); // mic busy (call, recorder...) - try again later
        }
    }

    private void stopListening() {
        if (speech != null) { speech.stop(); speech.shutdown(); speech = null; }
        if (recognizer != null) { recognizer.close(); recognizer = null; }
    }

    private void restartSoon() {
        stopListening();
        main.postDelayed(this::listen, 1000);
    }

    // ---- Vosk callbacks (main thread) ----

    @Override public void onPartialResult(String hypothesis) {}

    @Override public void onResult(String hypothesis) { check(hypothesis); }

    @Override public void onFinalResult(String hypothesis) { check(hypothesis); }

    @Override public void onError(Exception e) { Log.w(TAG, "listen error", e); restartSoon(); }

    @Override public void onTimeout() { restartSoon(); }

    private void check(String json) {
        String text;
        try { text = new JSONObject(json).optString("text"); } catch (Exception e) { return; }
        String t = " " + text + " ";
        if (NotifService.ringing() != null) {
            // A call is ringing: "answer", "speaker", "decline" work without saying Tony.
            // Only the exact phrase, never while Tony itself is talking, and only when the recognizer is sure.
            String w = text.trim();
            boolean sure = confidence(json) >= 0.85;
            if (Voice.speakingRecently()) { Log.i(TAG, "call word ignored (Tony speaking): " + w); return; }
            String r = null;
            if (sure) {
                if (w.equals("answer") || w.equals("accept")) r = NotifService.act(this, true, false);
                else if (w.equals("speaker") || w.equals("answer on speaker")) r = NotifService.act(this, true, true);
                else if (w.equals("decline") || w.equals("cut")) r = NotifService.act(this, false, false);
            }
            if (r != null) { Log.i(TAG, "call: " + r + " (heard \"" + w + "\")"); return; }
            if (!w.isEmpty() && !w.equals("[unk]")) Log.i(TAG, "call word not used: \"" + w + "\" sure=" + sure);
        }
        String me = nameWord();
        if (t.contains(me) && NotifService.phoneState != 2 && !wakeAllowed(text.trim(), json)) return; // music, TV or a sound-alike
        if (t.contains(me) && !VoicePrint.accept(this, json)) return; // "only my voice": someone else said the name
        if (NotifService.phoneState == 2 && t.contains(me)) {
            // In a call Google's speech recognizer gets no sound, so call commands are handled right here, silently.
            String w = text.trim();
            String done;
            if (w.contains("speaker off")) done = NotifService.speaker(this, false);
            else if (w.contains("speaker")) done = NotifService.speaker(this, true);
            else if (w.contains("mute off")) done = NotifService.mute(this, false);
            else if (w.contains("mute")) done = NotifService.mute(this, true);
            else if (w.contains("end call") || w.contains("cut")) done = NotifService.endCall(this);
            else done = "ignored (in a call, say Tony speaker, Tony mute or Tony end call)";
            Log.i(TAG, "in call: \"" + w + "\" -> " + done);
            return;
        }
        if (!t.contains(me)) return;
        Log.i(TAG, "wake word heard");
        paused = true;
        stopListening();
        wakeUp();
        // If the screen never opens (blocked by the system), start listening again after a while.
        main.postDelayed(() -> {
            if (paused && !MainActivity.visible && !TonySession.showing && !LockActivity.visible) { paused = false; listen(); }
        }, 15000);
    }

    /**
     * Filters false wake-ups: while music or video plays, only "hey <name>" said clearly counts;
     * otherwise the name must be recognised with fair confidence.
     */
    private boolean wakeAllowed(String said, String json) {
        String n = new Prefs(this).assistantName().toLowerCase(java.util.Locale.ROOT);
        double conf = confidence(json);
        boolean media = false;
        try { media = getSystemService(android.media.AudioManager.class).isMusicActive(); } catch (Exception ignored) {}
        boolean ok = media ? said.equals("hey " + n) && conf >= 0.85 : conf >= 0.75;
        if (!ok) Log.i(TAG, String.format(java.util.Locale.ROOT, "wake ignored: \"%s\" conf %.2f media %s", said, conf, media));
        return ok;
    }

    /** Average word confidence from a Vosk result (needs setWords(true)); 1 when unknown. */
    private static double confidence(String json) {
        try {
            org.json.JSONArray words = new JSONObject(json).optJSONArray("result");
            if (words == null || words.length() == 0) return 1;
            double sum = 0;
            for (int i = 0; i < words.length(); i++) sum += words.getJSONObject(i).optDouble("conf", 1);
            return sum / words.length();
        } catch (Exception e) { return 1; }
    }

    private void wakeUp() {
        // Locked phone: the assistant panel cannot show there, so use Tony's lock-screen panel.
        if (LockActivity.phoneLocked(this)) {
            try { LockActivity.open(this); return; } catch (Exception e) { Log.w(TAG, "lock panel failed", e); }
        }
        // Best: Tony is the default digital assistant -> pop-up panel over any app, like Gemini.
        try {
            if (TonyInteractionService.showPanel()) return;
        } catch (Exception e) {
            Log.w(TAG, "panel failed", e);
        }
        // Opening a screen from the background needs "Display over other apps"
        // (and on Xiaomi/HyperOS also "Display pop-up windows while running in background").
        if (Settings.canDrawOverlays(this)) {
            try {
                startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_LISTEN, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (Exception e) {
                Log.w(TAG, "could not open screen", e);
            }
        }
        // Always also show a heads-up notification as a backup.
        Notification n = new Notification.Builder(this, CH_ALERT)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Yes? I'm listening")
                .setContentText("Tap to talk to Tony")
                .setContentIntent(openTony(true))
                .setFullScreenIntent(openTony(true), true)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_CALL)
                .setTimeoutAfter(15000)
                .build();
        getSystemService(NotificationManager.class).notify(2, n);
    }

    private PendingIntent openTony(boolean listen) {
        Intent i = new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_LISTEN, listen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(this, listen ? 1 : 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void channels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_RUN, "Wake word", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CH_ALERT, "Tony heard you", NotificationManager.IMPORTANCE_HIGH));
    }

    /** Unzips the model from the APK once (about 70 MB unpacked). */
    private File unpackModel() throws Exception { return unpack(MODEL_ASSET, MODEL_VERSION); }

    private File unpack(String asset, String version) throws Exception {
        File root = new File(getFilesDir(), "vosk");
        File dir = new File(root, version);
        File done = new File(root, version + ".ok");
        if (done.exists()) return dir;
        String rootPath = root.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(getAssets().open(asset))) {
            byte[] buf = new byte[65536];
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                File f = new File(root, e.getName());
                if (!f.getCanonicalPath().startsWith(rootPath)) throw new SecurityException("bad zip entry");
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(f)) {
                    for (int n; (n = zip.read(buf)) > 0; ) out.write(buf, 0, n);
                }
            }
        }
        done.createNewFile();
        return dir;
    }
}
