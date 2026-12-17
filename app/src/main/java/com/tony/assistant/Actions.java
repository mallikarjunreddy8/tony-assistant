package com.tony.assistant;

import android.Manifest;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Runs phone commands. Each method returns what Tony should say. */
final class Actions {
    private final Context a;
    /** True when the last command opened another app or screen. */
    boolean launched;
    private static final Random RANDOM = new Random();

    Actions(Context context) { a = context; }

    private static Actions shared;

    /** One Actions for the app, so a question asked on one screen can be answered on another. */
    static synchronized Actions shared(Context c) {
        if (shared == null) shared = new Actions(c.getApplicationContext());
        return shared;
    }

    // ---------------- follow-up questions ("What should I write?") ----------------

    interface FollowUp { String answer(String said); }

    /** Slow work (AI writing) for Runner to run in the background; cleared at each new command. */
    java.util.concurrent.Callable<String> job;

    /** Set when Tony asked a question and waits for the user's next words. */
    FollowUp pending;
    /** The open question wants free text (message, email, letter): then new commands are NOT recognised in the answer. */
    boolean freeText;

    /** The AI agent waiting for the user's answer or yes/no. */
    Agent agent;

    void waitForAgent(Agent a) {
        agent = a;
        askedAt = System.currentTimeMillis();
        pending = said -> null; // the answer goes to the agent (see Runner)
    }

    /** When Tony last asked a question; questions older than 90 seconds are forgotten. */
    long askedAt;

    /** Drops an open question the user walked away from (they used other apps meanwhile). */
    void expireOldQuestion() {
        if (pending != null && askedAt > 0 && System.currentTimeMillis() - askedAt > 90_000) {
            android.util.Log.i("Tony", "old question expired");
            pending = null;
            agent = null;
            freeText = false;
        }
    }

    boolean waitingForAnswer() { return pending != null; }

    /** Feeds the user's reply to the open question. */
    String answer(String said) {
        freeText = false;
        launched = false;
        privateReply = false;
        FollowUp f = pending;
        pending = null;
        if (f == null) return null;
        String s = said == null ? "" : said.trim();
        if (s.toLowerCase(Locale.ROOT).matches("^(?:cancel|stop|never ?mind|forget it|leave it|no thanks?)\\.?$"))
            return "Okay, cancelled.";
        try { return f.answer(s); } catch (Exception e) { return "Sorry, that didn't work."; }
    }

    /** Returns the reply, or null when the command needs an online answer (ASK). */
    String run(Parser.Command c) {
        freeText = false;
        launched = false;
        privateReply = false;
        pending = null;
        job = null;
        switch (c.type) {
            case WRITE: return write(c.text, c.target, false);
            case UPDATE:
                job = () -> Updater.checkNow(a);
                return null;
            case READ_MESSAGES: return readMessages(c.target, c.text);
            case REPLY: return replyTo(c.target, c.text);
            case CALL_CONTROL:
                if (NotifService.ringing() != null && (c.a == 1 || c.a == 2)) return NotifService.act(a, c.a == 1, c.b == 1);
                return callControl(c.a, c.b == 1);
            case LANGUAGE: {
                String code = Parser.LANGS.get(c.target);
                new Prefs(a).setLanguage(code.equals("en") ? "en-IN" : code + "-IN");
                return code.equals("en") ? "Okay, let's talk in English." : "Okay, I'll listen and reply in " + capital(c.target) + ". Say speak in English to switch back.";
            }
            case ROUTE: return route(c);
            case PHONE_INFO: return phoneInfo(c.target);
            case APP_SEARCH: return appSearch(c.target, c.text);
            case APP_INSTALL: return appInstall(c.target);
            case APP_UNINSTALL: return appUninstall(c.target);
            case APP_INFO: return appInfo(c.target);
            case RENAME: {
                String n = capital(c.target);
                new Prefs(a).setAssistantName(n);
                WakeService.restartListening();
                return "Okay, my name is " + n + " now. Say " + n + " to call me.";
            }
            case MY_NAME: {
                String n = capital(c.target);
                StringBuilder sb = new StringBuilder();
                for (String w : n.split(" ")) if (!w.isEmpty()) sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
                new Prefs(a).setUserName(sb.toString().trim());
                return "Nice to meet you, " + sb.toString().trim() + ". I'll use your name in letters and emails.";
            }
            case PDF: return pdfCommand(c.target);
            case EMAIL: return email(c.target, null, c.text);
            case WEATHER: return weather(c);
            case NAVIGATE: return navigate(c.target, c.a == 1);
            case NOTE_ADD: return addNote(c.target);
            case NOTES_READ: return readNotes();
            case NOTES_CLEAR: return clearNotes();
            case CAMERA: return camera(c.a == 1);
            case TRANSLATE: return translate(c.target, c.text);
            case NEWS: return web("https://news.google.com/", "Here are today's headlines.");
            case COIN: return RANDOM.nextBoolean() ? "It's heads." : "It's tails.";
            case DICE: return "You rolled a " + (1 + RANDOM.nextInt(6)) + ".";
            case CALC: return c.target;
            case MUSIC: return music(c.target, c.text);
            case MEDIA: return media(c.a);
            case CLOCK: return clock(c.a, c.target);
            case BRIGHTNESS: return brightness(c.a);
            case VOLUME_SET: return volumeTo(c.a);
            case DND: return dnd(c.a == 1);
            case RINGER: return ringer(c.a);
            case SETTINGS_PAGE: return settingsPage(c.target);
            case CALENDAR: return calendar(c.target, c.a, c.b);
            case TAP: case SCROLL: case TYPE: case BACK: case HOME: case RECENTS: case NOTIFICATIONS:
            case QUICK_SETTINGS: case SCREENSHOT: case LOCK: case READ_SCREEN:
                return screen(c);
            case OPEN_APP: return openApp(c.target);
            case SEARCH: return web("https://www.google.com/search?q=" + Uri.encode(c.target), "Searching for " + c.target);
            case YOUTUBE: return youtube(c.target);
            case CALL: return call(c.target, c.a == 1, c.text);
            case SMS: return message(c, false);
            case WHATSAPP: return message(c, true);
            case WHATSAPP_CALL: {
                String r = whatsappCall(c.target, c.a == 1);
                if (c.b == 1 && r.contains("on WhatsApp")) {
                    ScreenService s = ScreenService.get();
                    if (s == null) return r + " Tap the speaker button in WhatsApp.";
                    // Press WhatsApp's speaker button once the call screen is up.
                    MAIN.postDelayed(() -> { if (s.tapExact("com.whatsapp", "Speaker", "Speaker on", "Turn speaker on", "Audio") == null) Voice.say(a, "Please tap the speaker button.", null); }, 6000);
                    return r + " I'll turn on the speaker.";
                }
                return r;
            }
            case FLASH_ON: return torch(true);
            case FLASH_OFF: return torch(false);
            case VOLUME_UP: return volume(AudioManager.ADJUST_RAISE, "Volume up.");
            case VOLUME_DOWN: return volume(AudioManager.ADJUST_LOWER, "Volume down.");
            case MUTE: return volume(AudioManager.ADJUST_MUTE, "Muted.");
            case ALARM: return alarm(c.a, c.b, c.text, c.target);
            case TIMER: return timer(c.a, c.text);
            case WIFI: return settings(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS,
                    "Here are your Wi-Fi controls.");
            case BLUETOOTH: return settings(Settings.ACTION_BLUETOOTH_SETTINGS, "Here is Bluetooth.");
            case BATTERY: return battery();
            case TIME: return "It's " + new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()) + ".";
            case DATE: return "Today is " + new SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(new Date()) + ".";
            case JOKE:
                if (!ai()) return pick(JOKES);
                job = () -> { String j = Brain.get(a).answer("Tell me one short, clean, new joke.", new Prefs(a)); return j == null ? pick(JOKES) : j; };
                return null;
            case HELLO: return pick(new String[]{"Hello! What can I do for you?", "Hi there. I'm listening.", "Hey! How can I help?"});
            case WHO: return "I'm " + new Prefs(a).assistantName() + ", your personal voice assistant. I can open apps, make calls, send messages, control your phone and answer questions.";
            case HELP: return "Try: call Amma on speaker. Open WhatsApp and message Ravi. Compose an email to Priya. "
                    + "What is the weather. Navigate to the railway station. Remind me to take medicine at 9 pm. "
                    + "Note buy milk. What is 15 percent of 2000. Translate good morning to Hindi. Take a selfie. "
                    + "You can say several things at once, like: turn on the flashlight and set a timer for 5 minutes.";
            case THANKS: return pick(new String[]{"You're welcome!", "Any time.", "Happy to help."});
            case ASK: {
                String r = appFromSentence(c.target); // "see my inbox in gmail" -> open Gmail
                if (r != null) return r;
                r = tapIfOnScreen(c.target); // "Chintu" while the chat list is open -> tap it
                if (r != null) return r;
                // Only give information when it was asked for ("what is", "meaning of", "?").
                // With a Gemini key, Tony can chat about anything, so let it answer.
                if (!Parser.isQuestion(c.target) && !new Prefs(a).hasAi())
                    return "Sorry, I didn't get that. Please say it another way. To let me do any task, add a free Gemini key in Tony settings.";
                return null;
            }
            default: return null;
        }
    }

    // ---------------- apps & web ----------------

    private static final java.util.regex.Pattern WANTS_APP = java.util.regex.Pattern.compile(
            "\\b(?:see|show|check|open|read|view|look|go|launch|start|use|my|in|on)\\b");

    /**
     * For sentences the parser didn't understand: if the user asks to see/check/open something and
     * names an installed app ("just see my inbox in Gmail"), open that app. Returns null otherwise,
     * so real questions ("what is YouTube") still get an answer.
     */
    private String appFromSentence(String text) {
        if (text == null) return null;
        String s = " " + text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ") + " ";
        boolean justName = s.trim().split(" ").length <= 3; // "Gmail", "Google Maps": just an app name
        if (s.matches("^ (?:what|who|why|how|when|where|which|is|are|do|does|can|tell) .*") || (!justName && !WANTS_APP.matcher(s).find())) return null;
        PackageManager pm = a.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        ResolveInfo best = null;
        String bestLabel = null;
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
            String label = String.valueOf(r.loadLabel(pm));
            String l = label.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
            if (l.length() < 3 || r.activityInfo.packageName.equals(a.getPackageName())) continue;
            if (s.contains(" " + l + " ") && (bestLabel == null || l.length() > bestLabel.length())) {
                best = r; bestLabel = label;
            }
        }
        if (best == null) return null;
        Intent launch = pm.getLaunchIntentForPackage(best.activityInfo.packageName);
        if (launch == null) launch = new Intent(main).setClassName(best.activityInfo.packageName, best.activityInfo.name);
        start(launch);
        return "Opening " + bestLabel + ".";
    }

    private String openApp(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        if (n.matches("(?:the |my )?(?:call|calls|calling|phone|dialer|dialler|dial ?pad|keypad|contacts?)(?: app)?")) {
            if (start(new Intent(Intent.ACTION_DIAL))) return "Opening the phone.";
        }
        if (n.matches("(?:the |my )?(?:messages?|sms|text messages?|messaging)(?: app)?")) {
            String pkg = android.provider.Telephony.Sms.getDefaultSmsPackage(a);
            Intent sms = pkg == null ? null : a.getPackageManager().getLaunchIntentForPackage(pkg);
            if (sms != null && start(sms)) return "Opening messages.";
        }
        PackageManager pm = a.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        List<String> labels = new ArrayList<>();
        for (ResolveInfo r : apps) labels.add(String.valueOf(r.loadLabel(pm)));
        int i = Match.best(name, labels, 55);
        if (i < 0) {
            String tapped = tapIfOnScreen(name); // "open Chintu" inside WhatsApp -> tap the chat
            if (tapped != null) return tapped;
            return web("https://play.google.com/store/search?q=" + Uri.encode(name) + "&c=apps",
                    "I couldn't find " + name + " on your phone. Here it is on the Play Store.");
        }
        ResolveInfo r = apps.get(i);
        Intent launch = pm.getLaunchIntentForPackage(r.activityInfo.packageName);
        if (launch == null) launch = new Intent(main).setClassName(r.activityInfo.packageName, r.activityInfo.name);
        start(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return "Opening " + labels.get(i) + ".";
    }

    private String youtube(String what) {
        Intent i = new Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", what)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (start(i)) return "Playing " + what + " on YouTube.";
        return web("https://www.youtube.com/results?search_query=" + Uri.encode(what), "Searching YouTube for " + what);
    }

    String web(String url, String say) {
        start(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return say;
    }

    private String settings(String action, String say) {
        if (!start(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) start(new Intent(Settings.ACTION_SETTINGS));
        return say;
    }

    private boolean start(Intent i) {
        try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); launched = true; return true; } catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    // ---------------- calls & messages ----------------

    static final class Contact {
        final String name, number;
        Contact(String name, String number) { this.name = name; this.number = number; }
    }

    private boolean granted(String permission) {
        return a.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private List<Contact> contacts() {
        List<Contact> out = new ArrayList<>();
        if (!granted(Manifest.permission.READ_CONTACTS)) return out;
        String[] cols = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (Cursor c = a.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
            while (c != null && c.moveToNext()) {
                if (c.getString(0) != null && c.getString(1) != null) out.add(new Contact(c.getString(0), c.getString(1)));
            }
        }
        return out;
    }

    private static List<String> names(List<Contact> list) {
        List<String> n = new ArrayList<>();
        for (Contact c : list) n.add(c.name);
        return n;
    }

    private static boolean isNumber(String s) { return s.replaceAll("[\\s+()-]", "").matches("\\d{3,15}"); }

    private String call(String who, boolean speaker) { return call(who, speaker, null); }

    private String call(String who, boolean speaker, String sim) {
        who = person(who);
        String number, name;
        if (isNumber(who)) { number = who.replaceAll("\\s", ""); name = who; lastContact = number; }
        else {
            List<Contact> list = contacts();
            if (list.isEmpty() && !granted(Manifest.permission.READ_CONTACTS))
                return "I need permission to read your contacts. Please allow it in Tony's settings.";
            int i = Match.best(who, names(list), 55);
            if (i < 0) {
                // Not a contact: ask what to do instead of giving up.
                final String asked = who;
                pending = said -> {
                    String s = said.toLowerCase(Locale.ROOT).trim();
                    if (s.matches("^(?:search|look it up|find it|google it|search online|yes)\\b.*"))
                        return web("https://www.google.com/search?q=" + Uri.encode(asked + " phone number"),
                                "Here is the number for " + asked + ". Tap it to call.");
                    return call(said.replaceFirst("(?i)^(?:call |dial )", ""), speaker);
                };
                return "I couldn't find " + who + " in your contacts. Say a name or number, or say search and I'll look it up online.";
            }
            number = list.get(i).number; name = list.get(i).name;
            lastContact = name;
        }
        Uri uri = Uri.parse("tel:" + Uri.encode(number));
        if (granted(Manifest.permission.CALL_PHONE)) {
            try {
                // placeCall can start the call with the loudspeaker already on.
                android.telecom.TelecomManager tm = (android.telecom.TelecomManager) a.getSystemService(Context.TELECOM_SERVICE);
                Bundle extras = new Bundle();
                extras.putBoolean(android.telecom.TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker);
                android.telecom.PhoneAccountHandle simHandle = sim == null ? null : findSim(tm, sim);
                if (simHandle != null) extras.putParcelable(android.telecom.TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, simHandle);
                tm.placeCall(uri, extras);
                launched = true;
                return "Calling " + name + (sim != null && simHandle != null ? " from " + simLabel : "") + (speaker ? " on speaker." : ".")
                        + (sim != null && simHandle == null ? " I couldn't find the " + sim + " SIM, so your default SIM is used." : "");
            } catch (SecurityException e) {
                Intent i = new Intent(Intent.ACTION_CALL, uri)
                        .putExtra(android.telecom.TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker);
                if (start(i)) return "Calling " + name + (speaker ? " on speaker." : ".");
            }
        }
        start(new Intent(Intent.ACTION_DIAL, uri));
        return "Here's the dialer for " + name + ". Tap call.";
    }

    private String simLabel = "";

    /** The last person Tony called or messaged, for "call him", "message her", "call back". */
    private String lastContact;

    private String person(String who) {
        if (who == null) return null;
        if (lastContact != null && who.trim().toLowerCase(Locale.ROOT).matches("(?:him|her|them|back|again|him back|her back|them back|that person|the same person|same person|last person|same number|that number)"))
            return lastContact;
        return who;
    }

    /** SIM by carrier name ("airtel") or slot ("sim 2", "second sim"). Null if not found. */
    private android.telecom.PhoneAccountHandle findSim(android.telecom.TelecomManager tm, String sim) {
        if (!granted(Manifest.permission.READ_PHONE_STATE)) return null;
        try {
            List<android.telecom.PhoneAccountHandle> all = tm.getCallCapablePhoneAccounts();
            String s = sim.toLowerCase(Locale.ROOT);
            int slot = s.matches(".*(?:2|two|second|2nd).*") ? 1 : s.matches(".*(?:1|one|first|1st).*") ? 0 : -1;
            if (slot >= 0 && slot < all.size()) {
                android.telecom.PhoneAccount pa = tm.getPhoneAccount(all.get(slot));
                simLabel = pa == null ? "SIM " + (slot + 1) : String.valueOf(pa.getLabel());
                return all.get(slot);
            }
            String carrier = s.replace("vodafone", "vi").replace("idea", "vi");
            for (android.telecom.PhoneAccountHandle h : all) {
                android.telecom.PhoneAccount pa = tm.getPhoneAccount(h);
                String label = pa == null ? "" : (pa.getLabel() + " " + pa.getShortDescription()).toLowerCase(Locale.ROOT);
                if (label.contains(carrier) || (carrier.equals("vi") && label.matches(".*\\b(?:vi|vodafone|idea)\\b.*"))) {
                    simLabel = String.valueOf(pa.getLabel());
                    return h;
                }
            }
        } catch (SecurityException ignored) {}
        return null;
    }

    /**
     * Opens the SMS app or WhatsApp with the message already typed. The user presses Send,
     * so nothing is ever sent without them seeing it first.
     */
    private String message(Parser.Command c, boolean whatsapp) {
        String who = person(c.target), text = c.text;
        List<Contact> list = contacts();
        Contact to = null;
        if (isNumber(who)) to = new Contact(who, who);
        else if (text == null) {
            // "ravi kumar i am late": try the longest leading words that match a contact.
            String[] w = who.split(" ");
            for (int k = Math.min(3, w.length); k >= 1 && to == null; k--) {
                String name = String.join(" ", java.util.Arrays.copyOfRange(w, 0, k));
                int i = Match.best(name, names(list), 70);
                if (i >= 0) {
                    to = list.get(i);
                    text = String.join(" ", java.util.Arrays.copyOfRange(w, k, w.length)).trim();
                    if (text.isEmpty()) text = null;
                }
            }
        } else {
            int i = Match.best(who, names(list), 55);
            if (i >= 0) to = list.get(i);
        }
        final Parser.Type type = whatsapp ? Parser.Type.WHATSAPP : Parser.Type.SMS;
        final String keepText = text;
        if (to == null) {
            if (!granted(Manifest.permission.READ_CONTACTS))
                return "I need permission to read your contacts. Please allow it in Tony's settings.";
            // Ask again instead of giving up.
            pending = said -> message(new Parser.Command(type, said, keepText, -1, -1), whatsapp);
            return "I couldn't find " + (who == null ? "that person" : who) + " in your contacts. Who should I send it to?";
        }
        lastContact = to.name;
        if (text == null) {
            // Ask what to write, then continue.
            final String name = to.name;
            freeText = true;
            pending = said -> message(new Parser.Command(type, name, said, -1, -1), whatsapp);
            return "What should I say to " + to.name + "?";
        }
        if (whatsapp) {
            String digits = to.number.replaceAll("[^\\d+]", "");
            if (!digits.startsWith("+") && digits.length() == 10) digits = "91" + digits; // assume India for 10-digit numbers
            digits = digits.replace("+", "");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + digits + "?text=" + Uri.encode(text)))
                    .setPackage("com.whatsapp");
            if (!start(i)) {
                i.setPackage("com.whatsapp.w4b");
                if (!start(i)) return "WhatsApp is not installed.";
            }
            return offerToSend("WhatsApp message for " + to.name + " is ready.", "send");
        }
        if (LockActivity.phoneLocked(a) && new Prefs(a).lockCalls() && granted(Manifest.permission.SEND_SMS)) {
            // Locked phone, like Siri: read it back, send directly on yes.
            final Contact dest = to;
            final String body = text;
            pending = said -> {
                if (said.toLowerCase(Locale.ROOT).matches("^(?:yes|yeah|yep|yup|sure|ok|okay|send|send it|do it|go ahead|haan|ha)\\b.*")) {
                    return sendSms(dest, body);
                }
                return "Okay, I didn't send it.";
            };
            return "Send \"" + text + "\" to " + to.name + "?";
        }
        Intent sms = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(to.number))).putExtra("sms_body", text);
        if (!start(sms)) return "I couldn't open your messages app.";
        return offerToSend("Message for " + to.name + " is ready.", "send");
    }

    /** Sends an SMS directly (used on the lock screen after the user said yes). */
    private String sendSms(Contact to, String body) {
        try {
            android.telephony.SmsManager sms = Build.VERSION.SDK_INT >= 31
                    ? a.getSystemService(android.telephony.SmsManager.class) : android.telephony.SmsManager.getDefault();
            java.util.ArrayList<String> parts = sms.divideMessage(body);
            sms.sendMultipartTextMessage(to.number, null, parts, null, null);
            return "Sent to " + to.name + ".";
        } catch (Exception e) {
            return "I couldn't send the message. " + (e.getMessage() == null ? "" : e.getMessage());
        }
    }

    // ---------------- music ----------------

    private static final java.util.Map<String, String[]> MUSIC_PKG = new java.util.HashMap<>();
    static {
        MUSIC_PKG.put("spotify", new String[]{"com.spotify.music", "Spotify"});
        MUSIC_PKG.put("youtube music", new String[]{"com.google.android.apps.youtube.music", "YouTube Music"});
        MUSIC_PKG.put("jiosaavn", new String[]{"com.jio.media.jiobeats", "JioSaavn"});
        MUSIC_PKG.put("jio saavn", new String[]{"com.jio.media.jiobeats", "JioSaavn"});
        MUSIC_PKG.put("saavn", new String[]{"com.jio.media.jiobeats", "JioSaavn"});
        MUSIC_PKG.put("gaana", new String[]{"com.gaana", "Gaana"});
        MUSIC_PKG.put("wynk", new String[]{"com.bsbportal.music", "Wynk Music"});
        MUSIC_PKG.put("wynk music", new String[]{"com.bsbportal.music", "Wynk Music"});
        MUSIC_PKG.put("amazon music", new String[]{"com.amazon.mp3", "Amazon Music"});
        MUSIC_PKG.put("apple music", new String[]{"com.apple.android.music", "Apple Music"});
    }

    private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Plays a song / artist / playlist in a music app. Empty query = just start playing. */
    private String music(String query, String app) {
        String[] info = MUSIC_PKG.get(app);
        if (info == null) return openApp(app);
        String pkg = info[0], name = info[1];
        if (a.getPackageManager().getLaunchIntentForPackage(pkg) == null)
            return web("https://play.google.com/store/apps/details?id=" + pkg, name + " is not installed. Here it is on the Play Store.");
        if (query == null || query.isEmpty()) {
            // Open the app, then press Play (works like the play button on headphones).
            start(a.getPackageManager().getLaunchIntentForPackage(pkg));
            MAIN.postDelayed(() -> mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY), 3000);
            return "Playing music on " + name + ".";
        }
        Intent play = new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .setPackage(pkg)
                .putExtra(android.app.SearchManager.QUERY, query)
                .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
        if (start(play)) return "Playing " + query + " on " + name + ".";
        if (pkg.equals("com.spotify.music") && start(new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(query)))))
            return "Here is " + query + " on Spotify. Say tap, and the song name, to play it.";
        start(a.getPackageManager().getLaunchIntentForPackage(pkg));
        return "Opened " + name + ".";
    }

    /** 0 pause, 1 play, 2 next, 3 previous: works with whatever app is playing. */
    private String media(int what) {
        int key = what == 0 ? android.view.KeyEvent.KEYCODE_MEDIA_PAUSE : what == 1 ? android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                : what == 2 ? android.view.KeyEvent.KEYCODE_MEDIA_NEXT : android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        mediaKey(key);
        return what == 0 ? "Paused." : what == 1 ? "Playing." : what == 2 ? "Next song." : "Previous song.";
    }

    private void mediaKey(int key) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key));
        am.dispatchMediaKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, key));
    }

    // ---------------- writing: letters, documents, PDFs ----------------

    /** The last thing Tony wrote, so "make a PDF of it" or "email it" works later too. */
    private String draftKind, draftTitle, draftText;

    private void setDraft(String kind, String title, String text) {
        draftKind = kind; draftTitle = title; draftText = text;
    }

    private boolean ai() { return new Prefs(a).hasAi(); }

    /** "write a leave letter to my manager". Without the AI the user dictates the text. */
    private String write(String kind, String topic, boolean thenPdf) {
        final String k = kind == null ? "document" : kind;
        if (!ai()) {
            freeText = true;
            pending = said -> {
                setDraft(k, capital(k), said);
                return thenPdf ? pdf(draftTitle, draftText) : menu("Got it.");
            };
            return "Tell me what to write, and I'll type it for you.";
        }
        if (topic == null || topic.trim().isEmpty()) {
            freeText = true;
            pending = said -> write(k, said, thenPdf);
            return "What should the " + k + " be about?";
        }
        job = () -> {
            String[] d = Brain.write(new Prefs(a), k, topic, null, null);
            setDraft(k, d[0], d[1]);
            return thenPdf ? pdf(draftTitle, draftText) : menu("Here is your " + k + ": " + d[0] + ".");
        };
        return null;
    }

    /** Shows what can be done with the draft and waits for the user's choice. */
    private String menu(String intro) {
        freeText = true;
        pending = this::draftAnswer;
        return intro + " Say read it, change something, make a PDF, email it, send it on WhatsApp, copy it, or done.";
    }

    private String draftAnswer(String said) {
        String s = Parser.clean(said);
        java.util.regex.Matcher to = java.util.regex.Pattern.compile("\\bto (.+)$").matcher(s);
        String who = to.find() ? to.group(1).replaceAll("\\s*\\b(?:on|by|via) (?:whatsapp|email|e mail|mail|gmail|sms)\\b", "").trim() : null;
        if (s.matches("^(?:read|read it|read it out|read it again|what did you write|show it|read the \\w+)$")) {
            freeText = true;
            pending = this::draftAnswer;
            return draftText + " ... What next?";
        }
        if (s.matches(".*\\bpdf\\b.*")) return pdf(draftTitle, draftText);
        if (s.matches("^(?:email|mail|gmail|send it by (?:email|mail)|send (?:it |this )?(?:as an? )?(?:email|mail)|e mail).*")
                || s.matches(".*\\b(?:by|via|on|through) (?:email|e mail|mail|gmail)\\b.*"))
            return email(who, draftTitle, draftText);
        if (s.matches(".*\\bwhatsapp\\b.*"))
            return message(new Parser.Command(Parser.Type.WHATSAPP, who == null ? "" : who, draftText, -1, -1), true);
        if (s.matches("^(?:sms|text|message|send it as (?:a )?(?:sms|text|message)|send (?:it )?(?:by )?sms).*"))
            return message(new Parser.Command(Parser.Type.SMS, who == null ? "" : who, draftText, -1, -1), false);
        if (s.matches("^(?:share|share it|share this)$")) {
            start(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, draftTitle).putExtra(Intent.EXTRA_TEXT, draftText), "Share"));
            return "Choose where to share it.";
        }
        if (s.matches("^(?:copy|copy it|copy this|copy the text)$")) {
            android.content.ClipboardManager cb = a.getSystemService(android.content.ClipboardManager.class);
            cb.setPrimaryClip(android.content.ClipData.newPlainText(draftTitle, draftText));
            return "Copied. You can paste it anywhere.";
        }
        if (s.matches("^(?:done|ok|okay|fine|good|perfect|save|save it|keep it|that'?s (?:good|fine|all)|thanks|thank you|no)$"))
            return "Okay, your " + draftKind + " is saved. Say make a PDF or email it any time.";
        // Anything else is a change: "make it shorter", "add that I'll be back on Monday".
        if (!ai()) {
            if (s.startsWith("add ")) {
                draftText = draftText + "\n" + said.trim().substring(4);
                return menu("Added.");
            }
            return menu("Without a Gemini key I can only add text: say add, then the words.");
        }
        job = () -> {
            String[] d = Brain.write(new Prefs(a), draftKind, null, draftText, said);
            setDraft(draftKind, d[0], d[1]);
            return menu("Updated.");
        };
        return null;
    }

    /** "make a pdf", "make a pdf of my notes", "make a pdf about solar energy". */
    private String pdfCommand(String what) {
        String w = what == null ? "" : what.trim();
        if (w.matches("(?:my |all my |the )?notes?")) {
            String notes = new Prefs(a).notes();
            if (notes.isEmpty()) return "You have no notes yet.";
            return pdf("My notes", notes);
        }
        if (w.isEmpty() || w.matches("(?:it|this|that|the letter|the draft|the text|the document|the email|what you wrote)")) {
            if (draftText != null) return pdf(draftTitle, draftText);
            freeText = true;
            pending = said -> pdf("Note", said);
            return "What should the PDF say? Say it and I'll put it in the PDF.";
        }
        if (ai()) return write("document", w, true);
        return pdf(capital(w), w);
    }

    private String pdf(String title, String text) {
        try {
            Uri uri = Pdf.save(a, title, text);
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            start(view);
            return "Your PDF " + title + " is saved in Downloads, in the Tony folder.";
        } catch (Exception e) {
            return "I couldn't make the PDF. " + (e.getMessage() == null ? "" : e.getMessage());
        }
    }

    private static String capital(String s) {
        return s == null || s.isEmpty() ? "Document" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---------------- reading and replying to messages ----------------

    /** Set when the reply contains private message text: then it is not kept in the AI memory. */
    boolean privateReply;
    private NotifService.Msg lastRead;

    private String readMessages(String from, String app) {
        if (!NotifService.isOn(a)) {
            start(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            return "To read your messages, turn on notification access for Tony, then ask again.";
        }
        String appName = app == null ? null : app.matches("sms|text") ? "messag" : app.matches("email") ? "gmail" : app;
        List<NotifService.Msg> list = NotifService.unread(person(from), appName);
        if (list.isEmpty()) {
            return from != null ? "No new messages from " + person(from) + "." : "You have no new messages.";
        }
        privateReply = true;
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, list.size() - 5);
        sb.append(list.size() == 1 ? "One new message. " : list.size() + " new messages. ");
        String lastSender = null;
        for (int i = start; i < list.size(); i++) {
            NotifService.Msg m = list.get(i);
            m.read = true;
            if (!m.sender.equals(lastSender)) sb.append(m.sender).append(m.app.isEmpty() ? "" : " on " + m.app).append(": ");
            sb.append(m.text).append(". ");
            lastSender = m.sender;
            lastRead = m;
        }
        for (int i = 0; i < start; i++) list.get(i).read = true;
        if (lastRead != null) lastContact = lastRead.sender;
        pending = said -> {
            String s = Parser.clean(said);
            if (s.matches("^(?:reply|answer|respond)\\b.*")) {
                Parser.Command c = Parser.parse(said);
                return replyTo(c.target, c.text);
            }
            if (s.matches("^(?:next|more|read more|continue|read again|again|repeat)$")) return readMessages(null, null);
            return "Okay.";
        };
        return sb.append("Say reply and your message, or done.").toString();
    }

    private String replyTo(String who, String text) {
        NotifService.Msg m = who == null ? lastRead : NotifService.latestFrom(person(who));
        if (m == null && who == null) m = NotifService.latestFrom(null);
        final NotifService.Msg target = m;
        if (target == null) {
            if (who != null) return message(new Parser.Command(Parser.Type.SMS, who, text, -1, -1), false);
            return "Whom should I reply to? Say reply to, a name, and your message.";
        }
        if (text == null || text.trim().isEmpty()) {
            freeText = true;
            pending = said -> replyTo(target.sender, said);
            return "What should I reply to " + target.sender + "?";
        }
        pending = said -> {
            if (!Parser.clean(said).matches("^(?:yes|yeah|yep|yup|sure|ok|okay|send|send it|do it|go ahead|haan|ha)\\b.*"))
                return "Okay, I didn't send it.";
            if (NotifService.reply(a, target, text)) { lastContact = target.sender; return "Sent to " + target.sender + "."; }
            // No reply button (old notification): send it the normal way.
            boolean wa = target.pkg.startsWith("com.whatsapp");
            return message(new Parser.Command(wa ? Parser.Type.WHATSAPP : Parser.Type.SMS, target.sender, text, -1, -1), wa);
        };
        return "Reply to " + target.sender + (target.app.isEmpty() ? "" : " on " + target.app) + ": " + text + ". Send it?";
    }

    // ---------------- Google Maps routes (remembered, so stops can be added later) ----------------

    private String rOrigin = "", rDest = "", rMode = "driving", rAvoid = "";
    private final List<String> rStops = new ArrayList<>();

    private String route(Parser.Command c) {
        switch (c.a) {
            case 0: { // new route
                rDest = c.target; rOrigin = ""; rStops.clear(); rMode = "driving"; rAvoid = "";
                for (String part : c.text.split(";")) {
                    String[] kv = part.split("=", 2);
                    if (kv.length < 2 || kv[1].isEmpty()) continue;
                    if (kv[0].equals("from")) rOrigin = kv[1];
                    if (kv[0].equals("via")) for (String v : kv[1].split("\\|")) if (!v.trim().isEmpty()) rStops.add(v.trim());
                    if (kv[0].equals("mode")) rMode = mode(kv[1]);
                }
                return showRoute(false, "");
            }
            case 1: if (rDest.isEmpty()) return noRoute(); rStops.add(c.target); return showRoute(false, "Added a stop at " + title(c.target) + ". ");
            case 2: {
                if (rDest.isEmpty()) return noRoute();
                List<String> left = new ArrayList<>();
                for (String st : rStops) if (Match.score(c.target, st) < 60) left.add(st);
                if (left.size() == rStops.size()) return "There is no stop called " + c.target + ". Your stops: " + (rStops.isEmpty() ? "none" : String.join(", ", rStops)) + ".";
                rStops.clear(); rStops.addAll(left);
                return showRoute(false, "Removed the stop " + c.target + ". ");
            }
            case 3: if (rDest.isEmpty() && rOrigin.isEmpty()) return navigate(c.target, false); rDest = c.target; return showRoute(false, "New destination " + title(c.target) + ". ");
            case 4: if (rDest.isEmpty()) return noRoute(); rOrigin = c.target; return showRoute(false, "Starting from " + title(c.target) + ". ");
            case 5: {
                if (rDest.isEmpty()) return noRoute();
                if (c.target.startsWith("avoid ")) { String av = c.target.substring(6).replaceAll("s$|y$", ""); rAvoid = av.startsWith("toll") ? "tolls" : av.startsWith("highway") ? "highways" : "ferries"; return showRoute(false, "Avoiding " + rAvoid + ". "); }
                rMode = mode(c.target.substring(5)); return showRoute(false, "");
            }
            case 6: if (rDest.isEmpty()) return noRoute(); return showRoute(true, "");
            default: {
                if (rDest.isEmpty()) return noRoute();
                pending = said -> {
                    Parser.Command k = Parser.parse(said);
                    if (k.type == Parser.Type.ROUTE) return route(k);
                    return "Okay.";
                };
                return "Your route: " + (rOrigin.isEmpty() ? "from here" : "from " + rOrigin) + (rStops.isEmpty() ? ", no stops" : ", stops at " + String.join(", ", rStops))
                        + ", to " + rDest + ". Say add a stop at, remove the stop, or change destination to.";
            }
        }
    }

    /** "saloora road" -> "Saloora Road". */
    private static String title(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split(" ")) if (!w.isEmpty()) b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        return b.toString().trim();
    }

    private static String mode(String m) {
        m = m.trim();
        if (m.matches("bike|motorbike|scooter|two wheeler")) return "two-wheeler";
        if (m.matches("walk|walking|foot")) return "walking";
        if (m.matches("bus|train|transit|metro")) return "transit";
        if (m.matches("cycle|cycling|bicycle")) return "bicycling";
        return "driving";
    }

    private String noRoute() { return "There is no route yet. Say, for example: set navigation from Saloora to Nizamabad."; }

    /** Opens Google Maps with the whole route (origin, stops, destination, mode, avoid). */
    private String showRoute(boolean startNow, String prefix) {
        StringBuilder u = new StringBuilder("https://www.google.com/maps/dir/?api=1");
        if (!rOrigin.isEmpty()) u.append("&origin=").append(Uri.encode(rOrigin));
        u.append("&destination=").append(Uri.encode(rDest));
        if (!rStops.isEmpty()) u.append("&waypoints=").append(Uri.encode(String.join("|", rStops)));
        u.append("&travelmode=").append(rMode.equals("two-wheeler") ? "driving" : rMode);
        if (!rAvoid.isEmpty()) u.append("&avoid=").append(rAvoid);
        if (startNow) u.append("&dir_action=navigate");
        Intent maps = new Intent(Intent.ACTION_VIEW, Uri.parse(u.toString())).setPackage("com.google.android.apps.maps");
        if (!start(maps) && !start(new Intent(Intent.ACTION_VIEW, Uri.parse(u.toString())))) return "I couldn't open Google Maps.";
        if (rMode.equals("two-wheeler")) tapTwoWheelerSoon();
        List<String> stopNames = new ArrayList<>();
        for (String st : rStops) stopNames.add(title(st));
        String desc = (rOrigin.isEmpty() ? "" : " from " + title(rOrigin)) + (rStops.isEmpty() ? "" : " via " + String.join(", ", stopNames)) + " to " + title(rDest);
        if (startNow) return prefix + "Starting navigation" + desc + ".";
        return prefix + "Route" + desc + (rMode.equals("driving") ? "" : " by " + rMode.replace("-", " ")) + ". Say add a stop, avoid tolls, or start navigation.";
    }

    /** Maps links have no two-wheeler mode: press the two-wheeler tab with screen control. */
    private void tapTwoWheelerSoon() {
        ScreenService s = ScreenService.get();
        if (s != null) MAIN.postDelayed(() -> s.tapExact("com.google.android.apps.maps", "Two-wheeler mode", "Two-wheeler", "Motorcycle mode", "Two wheeler"), 3500);
    }

    private String phoneInfo(String what) {
        if (what.equals("android")) return "This phone runs Android " + Build.VERSION.RELEASE + ".";
        if (what.equals("model")) return "This is a " + Build.MANUFACTURER.substring(0, 1).toUpperCase(Locale.ROOT) + Build.MANUFACTURER.substring(1) + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ".";
        android.os.StatFs st = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
        long free = st.getAvailableBytes(), total = st.getTotalBytes();
        return String.format(Locale.ROOT, "%.1f GB free of %.0f GB.", free / 1e9, total / 1e9);
    }

    // ---------------- installed apps ----------------

    /** "search shoes in Flipkart": the app's own search link, else open it and let the agent search. */
    private String appSearch(String appName, String words) {
        Apps.App app = Apps.find(a, appName);
        if (app == null) // "find hotels in goa": not an app, so a normal web search
            return web("https://www.google.com/search?q=" + Uri.encode(words + " in " + appName), "Searching for " + words + " in " + appName + ".");
        Intent i = Apps.searchIntent(app, words);
        if (i != null && start(i)) return "Searching " + app.label + " for " + words + ".";
        Intent open = a.getPackageManager().getLaunchIntentForPackage(app.pkg);
        if (open == null || !start(open)) return "I couldn't open " + app.label + ".";
        if (Agent.ready(a)) {
            // Let the screen agent use the app's own search box.
            final String task = "In the " + app.label + " app (already open), search for: " + words;
            MAIN.postDelayed(() -> Agent.start(a, this, java.util.concurrent.Executors.newSingleThreadExecutor(), task, new Agent.Ui() {
                @Override public void progress(String t) { android.util.Log.i("Tony", "app search: " + t); }
                @Override public void done(String say, boolean expectsAnswer) { Voice.say(a, say, null); }
            }), 2500);
            return "Opening " + app.label + " to search for " + words + ".";
        }
        return "Opened " + app.label + ". Tap its search box and type " + words + ".";
    }

    private String appInstall(String name) {
        Apps.App app = Apps.find(a, name);
        if (app != null) return "You already have " + app.label + ". Say open " + app.label + ".";
        Intent store = new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(name) + "&c=apps"));
        if (!start(store)) return web("https://play.google.com/store/search?q=" + Uri.encode(name) + "&c=apps", "Here is " + name + " on the Play Store.");
        return "Here is " + name + " on the Play Store. Tap Install.";
    }

    private String appUninstall(String name) {
        Apps.App app = Apps.find(a, name);
        if (app == null) return "I couldn't find an app called " + name + ".";
        // Android asks the user to confirm; Tony never removes apps by itself.
        if (start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg)))) return "Android will ask you to confirm uninstalling " + app.label + ".";
        start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)));
        return "Here is " + app.label + ". Tap Uninstall.";
    }

    private String appInfo(String name) {
        Apps.App app = Apps.find(a, name);
        if (app == null) return "I couldn't find an app called " + name + ".";
        start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)));
        return "Here is " + app.label + ". Storage, permissions, notifications, force stop and clear cache are on this page.";
    }

    // ---------------- daily basics ----------------

    /** 0 turn off alarm(s) ("all", "H:M" or next), 1 snooze, 2 cancel timer. */
    private String clock(int what, String which) {
        if (what == 2) {
            if (start(new Intent(AlarmClock.ACTION_DISMISS_TIMER))) return "Timer cancelled.";
            // Xiaomi Clock has no "cancel timer" request: open the timers and press Stop / Reset.
            start(new Intent(AlarmClock.ACTION_SHOW_TIMERS));
            ScreenService s = ScreenService.get();
            if (s == null) return "Here are your timers. Tap stop or reset.";
            launched = true;
            MAIN.postDelayed(() -> {
                String hit = s.tapExact("com.android.deskclock", "Cancel timer", "Stop timer", "Stop", "Reset", "Cancel", "Delete");
                if (hit == null) hit = s.tapExact(null, "Cancel timer", "Stop timer", "Delete timer", "Stop", "Reset", "Cancel", "Delete");
                android.util.Log.i("Tony", "timer stop: " + hit + (hit == null ? " | " + s.idsOnScreen() : ""));
                if (hit == null) Voice.say(a, "Please tap stop.", null);
            }, 1800);
            return "Stopping the timer.";
        }
        ScreenService sc = ScreenService.get();
        if (what == 3) { // switch saved alarm(s) back on
            int h = -1, m = -1;
            if (which != null && which.contains(":")) { h = Integer.parseInt(which.split(":")[0]); m = Integer.parseInt(which.split(":")[1]); }
            else if (!"all".equals(which)) { start(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); launched = true; return "Which alarm? Say for example: turn on the 6 AM alarm."; }
            if (sc == null) {
                if (h < 0) { start(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); launched = true; return "Here are your alarms. Turn on screen control so I can switch them for you."; }
                return alarm(h, m, null, null);
            }
            final int fh = h, fm = m;
            final String name = h < 0 ? "All alarms" : "The " + (h % 12 == 0 ? 12 : h % 12) + ":" + String.format(Locale.ROOT, "%02d", m) + (h < 12 ? " AM" : " PM") + " alarm";
            if (!start(new Intent(AlarmClock.ACTION_SHOW_ALARMS))) return "I couldn't reach the clock app.";
            launched = true;
            MAIN.postDelayed(new Runnable() {
                int tries, done;
                @Override public void run() {
                    int n = sc.setAlarmSwitches(fh, fm, true);
                    if (done > 0 && n <= 0) return;
                    if (n < 0 && tries++ < 4) { sc.scroll("down"); MAIN.postDelayed(this, 900); return; }
                    if (n < 0 && fh >= 0) { Voice.say(a, alarm(fh, fm, null, null), null); return; } // no such alarm yet: make one
                    if (n < 0) { Voice.say(a, "I couldn't find any alarms.", null); return; }
                    if (n > 0 && done++ < 20 && fh < 0) MAIN.postDelayed(this, 1200); // "all": one by one
                    android.util.Log.i("Tony", "alarm on " + fh + ":" + fm + " -> " + n);
                }
            }, 1500);
            return name + (fh < 0 ? " are" : " is") + " on.";
        }
        if (what == 0 && sc != null && !alarmRinging()) {
            // Most clock apps only "dismiss" a ringing alarm; to switch a saved alarm off, flip its switch on the alarm list.
            int h = -1, m = -1;
            if (which != null && which.contains(":")) { h = Integer.parseInt(which.split(":")[0]); m = Integer.parseInt(which.split(":")[1]); }
            else if (!"all".equals(which)) {
                android.app.AlarmManager am = (android.app.AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
                android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
                if (next == null) return "You have no alarm switched on.";
                java.util.Calendar c = java.util.Calendar.getInstance();
                c.setTimeInMillis(next.getTriggerTime());
                h = c.get(java.util.Calendar.HOUR_OF_DAY);
                m = c.get(java.util.Calendar.MINUTE);
            }
            final int fh = h, fm = m;
            final String name = h < 0 ? "All alarms" : "The " + (h % 12 == 0 ? 12 : h % 12) + ":" + String.format(Locale.ROOT, "%02d", m) + (h < 12 ? " AM" : " PM") + " alarm";
            if (!start(new Intent(AlarmClock.ACTION_SHOW_ALARMS))) return "I couldn't reach the clock app.";
            launched = true;
            MAIN.postDelayed(new Runnable() {
                int tries, changedSoFar;
                @Override public void run() {
                    int n = sc.setAlarmSwitches(fh, fm, false);
                    if (changedSoFar > 0 && n <= 0) return; // all matching alarms are off now
                    if (n < 0 && tries++ < 4) { sc.scroll("down"); MAIN.postDelayed(this, 900); return; } // it may be further down the list
                    if (n < 0) Voice.say(a, "I couldn't find that alarm in the list.", null);
                    else if (n == 0) Voice.say(a, (fh < 0 ? "All alarms were" : name + " was") + " already off.", null);
                    android.util.Log.i("Tony", "alarm off " + fh + ":" + fm + " -> " + n);
                    if (n > 0) {
                        // Repeating alarms: some clocks ask "turn off once / turn off this repeating alarm". Then do the next matching alarm.
                        MAIN.postDelayed(() -> sc.tapExact(null, "Turn off this repeating alarm", "Turn off repeating alarm"), 800);
                        if (changedSoFar++ < 20) { tries = 99; MAIN.postDelayed(this, 1800); }
                    }
                }
            }, 1500);
            return name + (fh < 0 ? " are" : " is") + " turned off.";
        }
        String action = what == 0 ? AlarmClock.ACTION_DISMISS_ALARM : AlarmClock.ACTION_SNOOZE_ALARM;
        Intent i = new Intent(action);
        String said = "Alarm turned off.";
        if (what == 0) {
            if ("all".equals(which)) {
                i.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_ALL);
                said = "All alarms turned off.";
            } else if (which != null && which.contains(":")) {
                int h = Integer.parseInt(which.split(":")[0]), m = Integer.parseInt(which.split(":")[1]);
                i.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_TIME)
                        .putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m);
                said = "The " + (h % 12 == 0 ? 12 : h % 12) + ":" + String.format(Locale.ROOT, "%02d", m) + (h < 12 ? " AM" : " PM") + " alarm is turned off.";
            } else {
                i.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT);
                said = "Your next alarm is turned off.";
            }
        }
        if (!start(i)) return "I couldn't reach the clock app.";
        return what == 0 ? said : "Snoozed.";
    }

    /** True while an alarm is sounding. */
    private boolean alarmRinging() {
        android.media.AudioManager am = (android.media.AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return false;
        for (android.media.AudioPlaybackConfiguration p : am.getActivePlaybackConfigurations())
            if (p.getAudioAttributes().getUsage() == android.media.AudioAttributes.USAGE_ALARM) return true;
        return false;
    }

    /** level 0..100, -1 = darker, -2 = brighter. */
    private String brightness(int level) {
        if (!Settings.System.canWrite(a)) {
            start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.getPackageName())));
            return "Please allow Tony to modify system settings, then ask again.";
        }
        android.content.ContentResolver cr = a.getContentResolver();
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        int max = 255;
        try {
            int id = a.getResources().getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android");
            if (id != 0) max = Math.max(255, a.getResources().getInteger(id));
        } catch (Exception ignored) {}
        int now = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, max / 2);
        int pct = level >= 0 ? level : Math.max(0, Math.min(100, Math.round(now * 100f / max) + (level == -2 ? 25 : -25)));
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, Math.max(1, Math.round(pct * max / 100f)));
        return "Brightness " + pct + " percent.";
    }

    private String volumeTo(int pct) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(pct * max / 100f), AudioManager.FLAG_SHOW_UI);
        return "Volume " + pct + " percent.";
    }

    private String dnd(boolean on) {
        android.app.NotificationManager nm = a.getSystemService(android.app.NotificationManager.class);
        if (!nm.isNotificationPolicyAccessGranted()) {
            start(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            return "Please allow Do Not Disturb access for Tony, then ask again.";
        }
        nm.setInterruptionFilter(on ? android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY : android.app.NotificationManager.INTERRUPTION_FILTER_ALL);
        return on ? "Do not disturb is on." : "Do not disturb is off.";
    }

    /** 0 silent, 1 vibrate, 2 ring. */
    private String ringer(int mode) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        try {
            am.setRingerMode(mode == 0 ? AudioManager.RINGER_MODE_SILENT : mode == 1 ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
        } catch (SecurityException e) {
            start(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
            return "Please allow Do Not Disturb access for Tony, then ask again.";
        }
        return mode == 0 ? "Silent mode." : mode == 1 ? "Vibrate mode." : "Ring mode.";
    }

    private String settingsPage(String what) {
        String w = what.toLowerCase(Locale.ROOT);
        String action;
        if (w.matches("battery")) action = Intent.ACTION_POWER_USAGE_SUMMARY;
        else if (w.matches("display|screen")) action = Settings.ACTION_DISPLAY_SETTINGS;
        else if (w.matches("sound")) action = Settings.ACTION_SOUND_SETTINGS;
        else if (w.matches("storage")) action = Settings.ACTION_INTERNAL_STORAGE_SETTINGS;
        else if (w.matches("apps?")) action = Settings.ACTION_APPLICATION_SETTINGS;
        else if (w.matches("location")) action = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        else if (w.matches("security|privacy")) action = Settings.ACTION_SECURITY_SETTINGS;
        else if (w.matches("accessibility")) action = Settings.ACTION_ACCESSIBILITY_SETTINGS;
        else if (w.matches("notification")) action = Settings.ACTION_APP_NOTIFICATION_SETTINGS;
        else if (w.matches("mobile data|data|network|internet")) action = Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : Settings.ACTION_DATA_ROAMING_SETTINGS;
        else if (w.matches("hotspot")) action = Settings.ACTION_WIRELESS_SETTINGS;
        else if (w.matches("airplane|flight")) action = Settings.ACTION_AIRPLANE_MODE_SETTINGS;
        else if (w.matches("developer")) action = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS;
        else if (w.matches("date")) action = Settings.ACTION_DATE_SETTINGS;
        else if (w.matches("language|keyboard")) action = Settings.ACTION_LOCALE_SETTINGS;
        else if (w.matches("nfc")) action = Settings.ACTION_NFC_SETTINGS;
        else action = Settings.ACTION_DEVICE_INFO_SETTINGS;
        Intent i = new Intent(action);
        if (w.matches("notification")) i = new Intent(Settings.ACTION_SETTINGS);
        return settings(i.getAction(), "Here are the " + what + " settings.");
    }

    /** Opens the calendar's new-event screen filled in. minutes = time of day (-1 none), day = 0 today, 1 tomorrow. */
    private String calendar(String title, int minutes, int day) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.add(java.util.Calendar.DAY_OF_YEAR, Math.max(0, day));
        if (minutes >= 0) {
            cal.set(java.util.Calendar.HOUR_OF_DAY, minutes / 60);
            cal.set(java.util.Calendar.MINUTE, minutes % 60);
            cal.set(java.util.Calendar.SECOND, 0);
        }
        Intent i = new Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.Events.TITLE, title)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, cal.getTimeInMillis())
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, cal.getTimeInMillis() + 3600_000L);
        if (minutes < 0) i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY, true);
        if (!start(i)) return "I couldn't find a calendar app.";
        String when = (day == 1 ? " tomorrow" : day == 2 ? " the day after tomorrow" : " today")
                + (minutes >= 0 ? " at " + ((minutes / 60) % 12 == 0 ? 12 : (minutes / 60) % 12) + ":" + String.format(Locale.ROOT, "%02d", minutes % 60) + (minutes < 720 ? " AM" : " PM") : "");
        return "New event " + title + when + ". Check it and tap save.";
    }

    // ---------------- screen control ----------------

    /** Wait so Tony's own panel is gone and the app on screen is ready. */
    private static final long SCREEN_DELAY_MS = 900;

    private String screen(Parser.Command c) {
        ScreenService s = ScreenService.get();
        if (s == null)
            return "To do that, turn on Tony screen control: open Tony, settings, then Screen control.";
        launched = true; // closes Tony's panel first, so the tap goes to the app below
        switch (c.type) {
            case BACK: later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)); return "Going back.";
            case HOME: later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)); return "Going home.";
            case RECENTS: later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS)); return "Here are your recent apps.";
            case NOTIFICATIONS: later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)); return "Here are your notifications.";
            case QUICK_SETTINGS: later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)); return "Here are quick settings.";
            case SCREENSHOT:
                if (Build.VERSION.SDK_INT < 28) return "Screenshots need Android 9 or newer.";
                later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT));
                return "Taking a screenshot.";
            case LOCK:
                if (Build.VERSION.SDK_INT < 28) return "Locking needs Android 9 or newer.";
                later(() -> s.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN));
                return "Locking the phone.";
            case SCROLL:
                later(() -> s.scroll(c.target));
                return "Scrolling " + c.target + ".";
            case TYPE:
                later(() -> { if (!s.type(c.target)) Voice.say(a, "I couldn't find a text box to type in.", null); });
                return "Typing " + c.target + ".";
            case READ_SCREEN: {
                launched = false;
                String text = s.read();
                return text.isEmpty() ? "I can't see any text on the screen." : text;
            }
            default: { // TAP
                later(() -> { if (s.tap(c.target) == null) Voice.say(a, "I couldn't find " + c.target + " on the screen.", null); });
                return "Tapping " + c.target + ".";
            }
        }
    }

    /** If the words are the name of something on screen, tap it. Null when not. */
    private String tapIfOnScreen(String words) {
        ScreenService s = ScreenService.get();
        if (s == null || words == null) return null;
        String w = Parser.clean(words).replaceFirst("^(?:open|go to|show)(?: the)? ", "");
        if (w.isEmpty() || w.split(" ").length > 4 || !s.sees(w)) return null;
        return screen(Parser.Command.of(Parser.Type.TAP, w));
    }

    private static void later(Runnable r) { MAIN.postDelayed(r, SCREEN_DELAY_MS); }

    /**
     * After a message or email is filled in: with screen control on, ask "Should I send it?" and
     * press Send on yes. Without it, the user presses Send.
     */
    private String offerToSend(String readyText, String tapWord) {
        if (ScreenService.get() == null) return readyText + " Tap send.";
        pending = said -> {
            String y = said.toLowerCase(Locale.ROOT);
            if (y.matches("^(?:yes|yeah|yep|yup|sure|ok|okay|send|send it|do it|go ahead|haan|ha)\\b.*")) {
                ScreenService s = ScreenService.get();
                if (s == null) return "Screen control is off, so please tap send yourself.";
                launched = true;
                MAIN.postDelayed(() -> {
                    String hit = s.tap(tapWord);
                    if (hit == null && !tapWord.equals("send")) hit = s.tap("send");
                    Voice.say(a, hit != null ? "Sent." : "I couldn't find the send button. Please tap it.", null);
                }, SCREEN_DELAY_MS);
                return "Sending.";
            }
            return "Okay, I didn't send it. You can edit it and tap send yourself.";
        };
        return readyText + " Should I send it?";
    }

    // ---------------- everyday life ----------------

    /** Command to run right after a follow-up answer (e.g. weather once Tony knows the city). */
    Parser.Command resume;

    /** Network work for WEATHER; called on a background thread by Runner. */
    String slow(Parser.Command c) {
        if (c.type == Parser.Type.WEATHER) {
            String city = c.target != null ? c.target : new Prefs(a).city();
            try { return Weather.report(city, c.a == 1); }
            catch (Exception e) { return "I couldn't get the weather right now. Are you online?"; }
        }
        return null;
    }

    private String weather(Parser.Command c) {
        Prefs prefs = new Prefs(a);
        if (c.target != null) {
            if (prefs.city().isEmpty()) prefs.setCity(c.target); // first city mentioned becomes "home"
            return null; // fetched online by Runner via slow()
        }
        if (!prefs.city().isEmpty()) {
            return null; // fetched online for the saved city
        }
        pending = said -> {
            String city = said.replaceFirst("(?i)^(?:i'?m |i am |i live )?(?:in |at )?", "").trim();
            prefs.setCity(city);
            resume = new Parser.Command(Parser.Type.WEATHER, city, null, c.a, -1);
            return null;
        };
        return "Which city are you in?";
    }

    private String navigate(String place, boolean nearby) {
        if (!nearby) {
            // "go to settings" means the app, not a place.
            PackageManager pm = a.getPackageManager();
            List<String> labels = new ArrayList<>();
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
                labels.add(String.valueOf(r.loadLabel(pm)));
            int i = Match.best(place, labels, 85);
            if (i >= 0) return openApp(place);
        }
        if (nearby) {
            Intent maps = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place + " near me")));
            if (start(maps)) return "Here are " + place + " places near you.";
            return web("https://www.google.com/maps/search/" + Uri.encode(place + " near me"), "Here are " + place + " places near you.");
        }
        Intent nav = new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))
                .setPackage("com.google.android.apps.maps");
        if (start(nav)) return "Starting navigation to " + place + ".";
        return web("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(place), "Here are directions to " + place + ".");
    }

    private String addNote(String text) {
        Prefs prefs = new Prefs(a);
        String date = new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date());
        String line = date + ": " + text.replace('\n', ' ');
        prefs.setNotes(prefs.notes().isEmpty() ? line : prefs.notes() + "\n" + line);
        return "Noted: " + text + ".";
    }

    private String readNotes() {
        String all = new Prefs(a).notes();
        if (all.isEmpty()) return "You have no notes. Say: note, followed by what to remember.";
        String[] lines = all.split("\n");
        StringBuilder sb = new StringBuilder(lines.length == 1 ? "You have one note. " : "You have " + lines.length + " notes. ");
        for (int i = Math.max(0, lines.length - 5); i < lines.length; i++) sb.append(lines[i].replaceFirst("^[^:]+: ", "")).append(". ");
        if (lines.length > 5) sb.append("Those are the latest five.");
        return sb.toString().trim();
    }

    private String clearNotes() {
        if (new Prefs(a).notes().isEmpty()) return "You have no notes.";
        pending = said -> {
            if (said.toLowerCase(Locale.ROOT).matches("^(?:yes|yeah|yep|sure|ok|okay|do it|delete|clear)(?: .*)?$")) {
                new Prefs(a).setNotes("");
                return "All notes deleted.";
            }
            return "Okay, I kept your notes.";
        };
        return "Delete all your notes? Say yes or no.";
    }

    private String camera(boolean selfie) {
        Intent cam = new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        if (selfie) {
            cam.putExtra("android.intent.extras.CAMERA_FACING", 1)
               .putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
               .putExtra("android.intent.extra.USE_FRONT_CAMERA", true);
        }
        if (!start(cam)) return "I couldn't open the camera.";
        ScreenService s = ScreenService.get();
        if (s != null) {
            // Press the shutter after a short countdown.
            MAIN.postDelayed(() -> { if (s.tap("shutter") == null) Voice.say(a, "Please tap the white button to take the photo.", null); }, 4000);
            return "Smile! Taking the photo in 3, 2, 1.";
        }
        return selfie ? "Front camera ready. Smile!" : "Camera ready. Tap the white button.";
    }

    private String translate(String text, String language) {
        String code = Parser.LANGS.get(language);
        if (code == null) return "Sorry, I don't know the language " + language + " yet.";
        return web("https://translate.google.com/?sl=auto&tl=" + code + "&op=translate&text=" + Uri.encode(text),
                "Here is " + text + " in " + language + ".");
    }

    // ---------------- email (Gmail) ----------------

    /**
     * Writes an email step by step, asking for whatever is missing: who, subject, message.
     * Then opens Gmail's compose screen filled in. The user presses Send.
     */
    private String email(String who, String subject, String body) {
        if (who == null || who.trim().isEmpty()) {
            pending = said -> email(said, subject, body);
            return "Who should I send the email to?";
        }
        String address = Parser.spokenEmail(who);
        String name = address != null ? address : who;
        if (address == null) {
            String[] found = contactEmail(who);
            if (found == null) {
                if (!granted(Manifest.permission.READ_CONTACTS))
                    return "I need permission to read your contacts. Please allow it in Tony's settings.";
                pending = said -> email(said, subject, body);
                return "I couldn't find an email address for " + who + ". Say a contact name or spell the address, like ravi at gmail dot com.";
            }
            name = found[0];
            address = found[1];
        }
        final String to = address, toName = name;
        if (subject == null && new Prefs(a).hasAi()) {
            // With the AI: just say what it is about, Tony writes the subject and the email.
            if (body == null) {
                freeText = true;
                pending = said -> email(to, null, said);
                return "Email to " + toName + ". What should it say? Tell me briefly and I'll write it.";
            }
            final String topic = body;
            job = () -> {
                String[] d = Brain.write(new Prefs(a), "email", topic + " (the email is to " + toName + ")", null, null);
                setDraft("email", d[0], d[1]);
                return email(to, d[0], d[1]);
            };
            return null;
        }
        if (subject == null) {
            freeText = true;
            pending = said -> email(to, said.matches("(?i)^(?:skip|no subject|none|nothing)$") ? "" : said, body);
            return "Email to " + toName + ". What's the subject? Say skip for none.";
        }
        if (body == null) {
            freeText = true;
            pending = said -> email(to, subject, said);
            return "What should I write?";
        }
        Intent mail = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                .putExtra(Intent.EXTRA_EMAIL, new String[]{to})
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, body);
        Intent gmail = new Intent(mail).setPackage("com.google.android.gm");
        if (!start(gmail) && !start(mail)) return "I couldn't find an email app.";
        return offerToSend("Your email to " + toName + " is ready in Gmail.", "send");
    }

    /** {name, email} of the best matching contact, or null. */
    private String[] contactEmail(String who) {
        if (!granted(Manifest.permission.READ_CONTACTS)) return null;
        List<String> names = new ArrayList<>(), mails = new ArrayList<>();
        try (Cursor c = a.getContentResolver().query(ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Email.DISPLAY_NAME, ContactsContract.CommonDataKinds.Email.ADDRESS},
                null, null, null)) {
            while (c != null && c.moveToNext()) {
                if (c.getString(0) == null || c.getString(1) == null) continue;
                names.add(c.getString(0));
                mails.add(c.getString(1));
            }
        }
        int i = Match.best(who, names, 55);
        return i < 0 ? null : new String[]{names.get(i), mails.get(i)};
    }

    /**
     * Starts a WhatsApp voice/video call. WhatsApp adds "Voice call" / "Video call" rows to each
     * WhatsApp contact; opening such a row with WhatsApp starts the call.
     */
    private String whatsappCall(String who, boolean video) {
        who = person(who);
        if (!granted(Manifest.permission.READ_CONTACTS))
            return "I need permission to read your contacts. Please allow it in Tony's settings.";
        String mime = video ? "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
                : "vnd.android.cursor.item/vnd.com.whatsapp.voip.call";
        List<Long> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        try (Cursor c = a.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data._ID, ContactsContract.Data.DISPLAY_NAME},
                ContactsContract.Data.MIMETYPE + "=?", new String[]{mime}, null)) {
            while (c != null && c.moveToNext()) {
                if (c.getString(1) == null) continue;
                ids.add(c.getLong(0));
                names.add(c.getString(1));
            }
        }
        int i = Match.best(who, names, 55);
        // Newer WhatsApp ignores the contact "call" shortcut from other apps, so with screen control
        // Tony opens the chat and presses WhatsApp's own call button instead.
        if (i >= 0 && ScreenService.get() == null) {
            Intent call = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://com.android.contacts/data/" + ids.get(i)), mime)
                    .setPackage("com.whatsapp");
            if (start(call)) {
                lastContact = names.get(i);
                confirmWhatsAppCall(video, 2500);
                return (video ? "Video calling " : "Calling ") + names.get(i) + " on WhatsApp.";
            }
        }
        // Fallback: open the chat, then press WhatsApp's call button (with screen control).
        Parser.Command chat = new Parser.Command(Parser.Type.WHATSAPP, who, "", -1, -1);
        String r = message(chat, true);
        pending = null; // never offer to send an empty chat message here
        if (r.startsWith("WhatsApp message for")) {
            ScreenService s = ScreenService.get();
            if (s == null) return "I opened the chat. Tap the " + (video ? "video" : "call") + " button.";
            MAIN.postDelayed(() -> {
                String hit = video ? s.tapExact("com.whatsapp", "Video call", "Video call button")
                        : s.tapExact("com.whatsapp", "Voice call", "Audio call", "Voice call button", "Call");
                if (hit == null) Voice.say(a, "Please tap the " + (video ? "video" : "call") + " button.", null);
                else confirmWhatsAppCall(video, 2000);
            }, 3000);
            return (video ? "Video calling " : "Calling ") + who + " on WhatsApp.";
        }
        return r;
    }

    /** WhatsApp sometimes asks "Start voice call?": press its Call button (exact name only, never "End call"). */
    private void confirmWhatsAppCall(boolean video, long afterMs) {
        ScreenService s = ScreenService.get();
        if (s == null) return;
        MAIN.postDelayed(() -> s.tapExact("com.whatsapp", "Call", "Start call", video ? "Video call" : "Voice call"), afterMs);
    }

    /** Presses the speaker button of the call screen (phone or WhatsApp) a moment after answering. */
    private void speakerSoon(long ms) {
        MAIN.postDelayed(NotifService::speakerOn, ms);
    }

    /** 0 end, 1 answer, 2 decline, 3 mute, 4 switch camera, 5 camera on/off, 6 speaker. */
    private String callControl(int what, boolean speaker) {
        android.telecom.TelecomManager tm = (android.telecom.TelecomManager) a.getSystemService(Context.TELECOM_SERVICE);
        boolean canAnswer = granted(Manifest.permission.ANSWER_PHONE_CALLS);
        try {
            if (what == 1 && canAnswer) {
                tm.acceptRingingCall();
                if (speaker) speakerSoon(2000);
                return speaker ? "Answering on speaker." : "Answering.";
            }
            if ((what == 0 || what == 2) && canAnswer && Build.VERSION.SDK_INT >= 28 && tm.isInCall() && tm.endCall())
                return what == 0 ? "Call ended." : "Call declined.";
        } catch (SecurityException ignored) {}
        // WhatsApp and other apps: press the button on screen.
        ScreenService s = ScreenService.get();
        if (s == null) return "Please allow phone call control in Tony's setup checklist, or turn on screen control.";
        String[] names;
        switch (what) {
            case 0: names = new String[]{"End call", "Leave call", "Hang up", "End"}; break;
            case 1: names = new String[]{"Answer", "Accept", "Swipe up to accept", "Pick up"}; break;
            case 2: names = new String[]{"Decline", "Reject", "Ignore"}; break;
            case 3: names = new String[]{"Mute", "Unmute", "Microphone", "Mute microphone"}; break;
            case 4: names = new String[]{"Switch camera", "Flip camera", "Camera switch"}; break;
            case 5: names = new String[]{"Turn off camera", "Turn on camera", "Camera", "Video"}; break;
            default: names = new String[]{"Speaker", "Speaker on", "Speaker off", "Turn speaker on", "Audio"}; break;
        }
        launched = true; // let Tony's panel get out of the way first
        MAIN.postDelayed(() -> { if (s.tapExact(null, names) == null) Voice.say(a, "I couldn't find that button.", null); }, 900);
        if (what == 1 && speaker) speakerSoon(2500);
        return what == 0 ? "Ending the call." : what == 1 ? "Answering." : what == 2 ? "Declining." : what == 3 ? "Mute." : what == 4 ? "Switching camera." : what == 5 ? "Camera." : "Speaker.";
    }

    // ---------------- phone controls ----------------

    private String torch(boolean on) {
        try {
            CameraManager cm = (CameraManager) a.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) {
                    cm.setTorchMode(id, on);
                    return on ? "Flashlight on." : "Flashlight off.";
                }
            }
            return "This phone has no flashlight I can use.";
        } catch (Exception e) {
            return "I couldn't switch the flashlight. The camera may be busy.";
        }
    }

    private String volume(int direction, String say) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        int steps = direction == AudioManager.ADJUST_MUTE ? 1 : 2;
        for (int i = 0; i < steps; i++) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, i == steps - 1 ? AudioManager.FLAG_SHOW_UI : 0);
        if (direction == AudioManager.ADJUST_RAISE) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
        return say;
    }

    /** Sets an alarm. With a message it is a reminder ("remind me to call Amma at 5 pm"). */
    private String alarm(int hour, int minute, String message) { return alarm(hour, minute, message, null); }

    /** days = "1234567" style (1 = Sunday) for repeating alarms, or null. */
    private String alarm(int hour, int minute, String message, String days) {
        if (hour < 0) {
            // No time given: ask for it.
            pending = said -> {
                String s = Parser.clean(said);
                int secs = Parser.duration(s);
                if (secs > 0) return timer(secs, message);
                int[] t = Parser.time(s);
                if (t[0] >= 0) return alarm(t[0], t[1], message);
                return alarm(-1, -1, message) + "";
            };
            return message != null ? "When should I remind you? Say a time like 5 pm, or in 10 minutes."
                    : "What time should I set the alarm for?";
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour).putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, message != null ? message : "Tony alarm").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (days != null && !days.isEmpty()) {
            ArrayList<Integer> list = new ArrayList<>();
            for (char ch : days.toCharArray()) list.add(ch - '0');
            i.putExtra(AlarmClock.EXTRA_DAYS, list);
        }
        if (!start(i)) return "I couldn't find a clock app.";
        String when = (hour % 12 == 0 ? 12 : hour % 12) + ":" + String.format(Locale.ROOT, "%02d", minute) + (hour < 12 ? " AM" : " PM");
        String repeat = days == null || days.isEmpty() ? "" : days.equals("1234567") ? " every day" : days.equals("23456") ? " on weekdays" : days.equals("17") ? " on weekends" : " every " + dayNames(days);
        if (days != null && !days.isEmpty() && message != null) return "Alarm " + message + " set for " + when + repeat + ".";
        return message != null ? "Okay, I'll remind you to " + message + " at " + when + "." : "Alarm set for " + when + repeat + ".";
    }

    private static String dayNames(String days) {
        String[] dn = {"", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
        List<String> out = new ArrayList<>();
        for (char ch : days.toCharArray()) out.add(dn[ch - '0']);
        return String.join(" and ", out);
    }

    /** Starts a timer. With a message it is a reminder ("remind me in 10 minutes to drink water"). */
    private String timer(int seconds, String message) {
        if (seconds <= 0) {
            pending = said -> {
                int secs = Parser.duration(Parser.clean(said));
                if (secs > 0) return timer(secs, message);
                return timer(-1, message);
            };
            return "For how long? Say something like 5 minutes.";
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, message != null ? message : "Tony timer").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!start(i)) return "I couldn't find a clock app.";
        int h = seconds / 3600, m = seconds % 3600 / 60, s = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (h > 0) sb.append(' ').append(h).append(h == 1 ? " hour" : " hours");
        if (m > 0) sb.append(' ').append(m).append(m == 1 ? " minute" : " minutes");
        if (s > 0) sb.append(' ').append(s).append(s == 1 ? " second" : " seconds");
        return message != null ? "Okay, I'll remind you to " + message + " in" + sb + "."
                : "Timer set for" + sb + ".";
    }

    private String battery() {
        BatteryManager bm = (BatteryManager) a.getSystemService(Context.BATTERY_SERVICE);
        int level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        // "plugged" is more reliable than isCharging() for slow USB charging.
        Intent st = a.registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean plugged = st != null && st.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        return "Battery is at " + level + " percent" + (plugged || bm.isCharging() ? " and charging." : ".");
    }

    // ---------------- fun ----------------

    private static final String[] JOKES = {
            "Why did the phone wear glasses? It lost its contacts.",
            "I told my Wi-Fi a joke. It didn't get the connection.",
            "Why was the computer cold? It left its Windows open.",
            "Why do programmers prefer dark mode? Because light attracts bugs.",
            "My battery and I have a lot in common. We both need a charge before we're any good in the morning.",
    };

    private static String pick(String[] options) { return options[RANDOM.nextInt(options.length)]; }
}
