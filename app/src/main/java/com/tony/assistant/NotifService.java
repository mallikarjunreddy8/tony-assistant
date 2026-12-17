package com.tony.assistant;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Notification access: collects new messages (WhatsApp, SMS, Telegram, Instagram, Gmail...) so Tony can
 * read them aloud and reply through the notification's own reply button, and announces incoming calls
 * ("Call from Amma") so the user can say answer / speaker / decline. Everything stays on the phone.
 */
public class NotifService extends NotificationListenerService {
    private static final String TAG = "TonyNotif";
    private static volatile NotifService instance;

    /** A received message. */
    static final class Msg {
        String app, pkg, sender, text, key;
        long time;
        Notification.Action reply; // may be null
        boolean read;
    }

    /** The ringing call, if any. */
    static final class Ring {
        String name, app, key;
        Notification.Action answer, decline;
    }

    private static final List<Msg> messages = new ArrayList<>();
    private static volatile Ring ringing;
    /** Phone call state from WakeService: 0 idle, 1 ringing, 2 in a call. */
    static volatile int phoneState;
    /** After the user answered or declined, ignore call notifications until the phone is idle again. */
    private static volatile boolean handled;

    @Override public void onListenerConnected() { instance = this; }

    @Override public void onListenerDisconnected() { instance = null; }

    static boolean isOn(Context c) {
        if (instance != null) return true;
        String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName() + "/");
    }

    static boolean connected() { return instance != null; }

    static Ring ringing() { return ringing; }

    // ---------------- receiving ----------------

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn.getPackageName().equals(getPackageName())) return;
            Notification n = sbn.getNotification();
            Bundle x = n.extras;
            if (Notification.CATEGORY_CALL.equals(n.category) || x.containsKey("android.callType")) {
                StringBuilder acts = new StringBuilder();
                if (n.actions != null) for (Notification.Action a : n.actions) acts.append(a.title).append(" | ");
                Log.i(TAG, "call notification from " + sbn.getPackageName() + ": " + x.getCharSequence(Notification.EXTRA_TITLE) + " actions: " + acts);
                onCall(sbn, n);
                return;
            }
            if (!Notification.CATEGORY_MESSAGE.equals(n.category) && !isMessagingApp(sbn.getPackageName())) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            addMessages(sbn, n);
        } catch (Exception e) {
            Log.w(TAG, "notification skipped", e);
        }
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        Ring r = ringing;
        if (r != null && r.key.equals(sbn.getKey())) {
            ringing = null; // answered, declined or missed
            restoreRinger();
        }
        if (sbn.getPackageName().startsWith("com.whatsapp") && phoneState == 0 && Notification.CATEGORY_CALL.equals(sbn.getNotification().category))
            handled = false;
    }

    private static boolean isMessagingApp(String pkg) {
        return pkg.matches("com\\.whatsapp(\\.w4b)?|org\\.telegram\\.messenger.*|com\\.google\\.android\\.apps\\.messaging|"
                + "com\\.android\\.mms|com\\.samsung\\.android\\.messaging|com\\.instagram\\.android|com\\.facebook\\.orca|"
                + "com\\.google\\.android\\.gm|com\\.snapchat\\.android|com\\.discord|com\\.microsoft\\.teams|com\\.Slack");
    }

    private void addMessages(StatusBarNotification sbn, Notification n) {
        Bundle x = n.extras;
        String app = label(sbn.getPackageName());
        Notification.Action reply = replyAction(n);
        CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence convo = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        Parcelable[] ms = x.getParcelableArray(Notification.EXTRA_MESSAGES);
        List<Msg> add = new ArrayList<>();
        if (ms != null && ms.length > 0) {
            for (Parcelable p : ms) {
                if (!(p instanceof Bundle)) continue;
                Bundle b = (Bundle) p;
                CharSequence text = b.getCharSequence("text");
                CharSequence from = b.getCharSequence("sender");
                Object person = b.get("sender_person");
                if (from == null && android.os.Build.VERSION.SDK_INT >= 28 && person instanceof android.app.Person) from = ((android.app.Person) person).getName();
                if (text == null) continue;
                Msg m = new Msg();
                m.sender = clean(from != null ? (convo != null ? from + " in " + convo : from.toString()) : String.valueOf(title));
                m.text = text.toString();
                m.time = b.getLong("time", sbn.getPostTime());
                add.add(m);
            }
        } else {
            CharSequence text = x.getCharSequence(Notification.EXTRA_TEXT);
            if (title == null || text == null) return;
            if (text.toString().matches("(?i)\\d+ new messages?|checking for new messages.*")) return;
            Msg m = new Msg();
            m.sender = clean(title.toString());
            m.text = text.toString();
            m.time = sbn.getPostTime();
            add.add(m);
        }
        synchronized (messages) {
            for (Msg m : add) {
                m.app = app; m.pkg = sbn.getPackageName(); m.key = sbn.getKey(); m.reply = reply;
                boolean dup = false;
                for (Msg o : messages) if (o.pkg.equals(m.pkg) && o.sender.equals(m.sender) && o.text.equals(m.text)) {
                    o.reply = reply; o.key = m.key; dup = true; // keep the newest reply button
                }
                if (!dup) messages.add(m);
            }
            while (messages.size() > 40) messages.remove(0);
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s*\\(\\d+ (?:new )?messages?\\)$", "").replaceAll("\\u200e|\\u200f", "").trim();
    }

    private static Notification.Action replyAction(Notification n) {
        if (n.actions == null) return null;
        for (Notification.Action a : n.actions)
            if (a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) return a;
        return null;
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) { return pkg; }
    }

    // ---------------- reading & replying ----------------

    /** Unread messages, newest last, optionally only from a sender or an app. Marks them read. */
    static List<Msg> unread(String from, String app) {
        List<Msg> out = new ArrayList<>();
        synchronized (messages) {
            for (Msg m : messages) {
                if (m.read) continue;
                if (from != null && Match.score(from, m.sender) < 60) continue;
                if (app != null && !m.app.toLowerCase(Locale.ROOT).contains(app.toLowerCase(Locale.ROOT))) continue;
                out.add(m);
            }
        }
        return out;
    }

    /** The newest message from a sender (any read state), for "reply to Ravi". */
    static Msg latestFrom(String from) {
        synchronized (messages) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                Msg m = messages.get(i);
                if (from == null || Match.score(from, m.sender) >= 60) return m;
            }
        }
        return null;
    }

    /** Sends a reply through the notification's own reply button. */
    static boolean reply(Context c, Msg m, String text) {
        if (m == null || m.reply == null) return false;
        try {
            RemoteInput[] inputs = m.reply.getRemoteInputs();
            Intent fill = new Intent();
            Bundle results = new Bundle();
            for (RemoteInput ri : inputs) results.putCharSequence(ri.getResultKey(), text);
            RemoteInput.addResultsToIntent(inputs, fill, results);
            m.reply.actionIntent.send(c, 0, fill);
            return true;
        } catch (PendingIntent.CanceledException e) {
            return false;
        }
    }

    // ---------------- incoming calls ----------------

    private void onCall(StatusBarNotification sbn, Notification n) {
        Bundle x = n.extras;
        // Only ringing calls have an Answer button; ongoing calls only have Hang up.
        Notification.Action answer = null, decline = null;
        if (n.actions != null) for (Notification.Action a : n.actions) {
            String t = String.valueOf(a.title).toLowerCase(Locale.ROOT);
            if (t.matches(".*\\b(?:answer|accept|pick up)\\b.*")) answer = a;
            else if (t.matches(".*\\b(?:decline|reject|dismiss|hang up|end)\\b.*")) decline = a;
        }
        if (answer == null) return;
        if (!new Prefs(this).announceCalls()) return; // announcing is off: Tony stays out of the way
        boolean phoneCall = !sbn.getPackageName().startsWith("com.whatsapp");
        if (handled) return; // this call was already answered or declined
        if (phoneCall && phoneState != 1) return; // only while the phone is really ringing
        Ring old = ringing;
        if (old != null && old.key.equals(sbn.getKey())) return; // same call, updated
        if (old != null && old.key.equals("phone")) { old.answer = answer; old.decline = decline; return; } // already announced
        Ring r = new Ring();
        r.key = sbn.getKey();
        r.answer = answer;
        r.decline = decline;
        CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
        r.name = title == null ? "unknown number" : title.toString().replaceAll("(?i)^incoming (?:voice |video )?call( from)?\\s*", "");
        r.app = sbn.getPackageName().startsWith("com.whatsapp") ? "WhatsApp" : "";
        ringing = r;
        if (!new Prefs(this).announceCalls()) return;
        quietRinger();
        String say = "Call from " + r.name + (r.app.isEmpty() ? "" : " on " + r.app) + "."; // no command words: Tony must not hear itself
        Voice.say(this, say, null);
        WakeService.callMode(true);
    }

    /** A normal phone call started ringing (from the phone's call state, works without any notification). */
    static void phoneRinging(Context c) {
        if (!new Prefs(c).announceCalls()) return; // announcing is off
        if (ringing != null || handled) return; // already announced (e.g. from the notification) or handled
        Ring r = new Ring();
        r.key = "phone";
        r.app = "";
        r.name = callerName(c);
        ringing = r;
        if (!new Prefs(c).announceCalls()) return;
        NotifService s = instance;
        if (s != null) s.quietRinger();
        Voice.say(c, "Call from " + r.name + ".", null);
        WakeService.callMode(true);
    }

    /** The phone call stopped ringing (answered, declined or missed). */
    static void phoneIdle() {
        Ring r = ringing;
        if (r != null && r.key.equals("phone")) { ringing = null; restoreRinger(); }
        if (phoneState == 0) handled = false; // ready for the next call
    }

    /** Caller name: from the call notification, else from the call screen, else "an unknown number". */
    private static String callerName(Context c) {
        NotifService s = instance;
        if (s != null) {
            try {
                for (StatusBarNotification sbn : s.getActiveNotifications()) {
                    Notification n = sbn.getNotification();
                    if (!Notification.CATEGORY_CALL.equals(n.category)) continue;
                    CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TITLE);
                    if (t != null && t.length() > 0 && !t.toString().matches("(?i).*(?:incoming|calling|call)\\s*$"))
                        return t.toString();
                    CharSequence tx = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                    if (tx != null && tx.length() > 0) return tx.toString();
                }
            } catch (Exception ignored) {}
        }
        ScreenService sc = ScreenService.get();
        if (sc != null) {
            String text = sc.read(); // the call screen shows the name or number first
            for (String part : text.split("\\. ")) {
                String p = part.trim();
                if (p.length() > 1 && !p.matches("(?i).*(?:incoming|calling|swipe|answer|decline|remind|message|mobile|hd|volte|\\d{1,2}:\\d{2}).*")) return p;
            }
        }
        return "an unknown number";
    }

    /** "answer" (speaker = turn speaker on) or "decline", by the user's voice. */
    static String act(Context c, boolean answerIt, boolean speaker) {
        Ring r = ringing;
        if (r == null) return null;
        if (r.key.equals("phone") && phoneState != 1) { ringing = null; return null; } // not ringing any more: never touch an active call
        try {
            if (answerIt) {
                if (r.answer != null) r.answer.actionIntent.send();
                else telecom(c, true);
                if (speaker) new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(NotifService::speakerOn, 2000);
            } else if (r.decline != null) {
                r.decline.actionIntent.send();
            } else if (!telecom(c, false)) return "I can't decline this call.";
        } catch (PendingIntent.CanceledException e) {
            return "The call is gone.";
        } finally {
            ringing = null;
            handled = true; // no second announcement for this call
            restoreRinger();
            WakeService.callMode(false);
        }
        return answerIt ? (speaker ? "Answering on speaker." : "Answering.") : "Declined.";
    }

    /** In-call speaker on/off for the voice command. */
    static String speaker(Context c, boolean on) {
        NotifService s = instance;
        if (s != null) {
            try {
                for (StatusBarNotification sbn : s.getActiveNotifications()) {
                    Notification n = sbn.getNotification();
                    if (!Notification.CATEGORY_CALL.equals(n.category) || n.actions == null) continue;
                    for (Notification.Action a : n.actions) {
                        String t = String.valueOf(a.title).toLowerCase(Locale.ROOT);
                        if (on ? t.contains("speaker") : (t.contains("earpiece") || t.contains("phone"))) { a.actionIntent.send(); return on ? "speaker on" : "speaker off"; }
                    }
                }
            } catch (Exception e) { Log.w(TAG, "speaker button failed", e); }
        }
        ScreenService sc = ScreenService.get();
        if (sc != null && sc.tapExact(null, on ? new String[]{"Speaker", "Speaker on", "Turn speaker on"} : new String[]{"Speaker", "Speaker off", "Earpiece", "Turn speaker off"}) != null)
            return "speaker tapped";
        return on ? "speaker already on or no button" : "speaker already off or no button";
    }

    /** Mutes / unmutes the microphone in the call. */
    static String mute(Context c, boolean on) {
        try {
            c.getSystemService(AudioManager.class).setMicrophoneMute(on);
            return on ? "muted" : "unmuted";
        } catch (Exception e) {
            ScreenService sc = ScreenService.get();
            return sc != null && sc.tapExact(null, "Mute", "Unmute", "Microphone") != null ? "mute tapped" : "mute failed";
        }
    }

    static String endCall(Context c) { return telecom(c, false) ? "call ended" : "could not end the call"; }

    /** Turns on the speaker of the current call: the call notification's Speaker button, else the screen button. */
    static void speakerOn() {
        NotifService s = instance;
        if (s != null) {
            try {
                for (StatusBarNotification sbn : s.getActiveNotifications()) {
                    Notification n = sbn.getNotification();
                    if (!Notification.CATEGORY_CALL.equals(n.category) || n.actions == null) continue;
                    for (Notification.Action a : n.actions)
                        if (String.valueOf(a.title).toLowerCase(Locale.ROOT).contains("speaker")) { a.actionIntent.send(); return; }
                }
            } catch (Exception e) { Log.w(TAG, "speaker button failed", e); }
        }
        ScreenService sc = ScreenService.get();
        if (sc != null) sc.tapExact(null, "Speaker", "Speaker on", "Turn speaker on", "Loudspeaker", "Audio");
    }

    /** Android's own call control (needs the "answer and end calls" permission). */
    private static boolean telecom(Context c, boolean answer) {
        try {
            android.telecom.TelecomManager tm = c.getSystemService(android.telecom.TelecomManager.class);
            if (answer) { tm.acceptRingingCall(); return true; }
            return android.os.Build.VERSION.SDK_INT >= 28 && tm.endCall();
        } catch (SecurityException e) {
            Log.w(TAG, "no permission to control calls", e);
            return false;
        }
    }

    private static int savedRing = -1;

    /** Turns the ringtone down so the announcement can be heard (restored afterwards). */
    private void quietRinger() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            savedRing = am.getStreamVolume(AudioManager.STREAM_RING);
            am.setStreamVolume(AudioManager.STREAM_RING, Math.max(1, savedRing / 3), 0);
        } catch (Exception ignored) { savedRing = -1; }
    }

    private static void restoreRinger() {
        NotifService s = instance;
        if (s == null || savedRing < 0) return;
        try { s.getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_RING, savedRing, 0); } catch (Exception ignored) {}
        savedRing = -1;
    }
}
