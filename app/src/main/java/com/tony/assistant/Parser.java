package com.tony.assistant;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns spoken or typed text into a Command. Pure Java (no Android), so it can be tested on a PC. */
public final class Parser {
    private Parser() {}

    public enum Type {
        OPEN_APP, SEARCH, YOUTUBE, CALL, SMS, WHATSAPP, WHATSAPP_CALL, EMAIL,
        FLASH_ON, FLASH_OFF, VOLUME_UP, VOLUME_DOWN, MUTE,
        ALARM, TIMER, WIFI, BLUETOOTH, BATTERY, TIME, DATE,
        WEATHER, NAVIGATE, NOTE_ADD, NOTES_READ, NOTES_CLEAR, CAMERA, TRANSLATE, NEWS, COIN, DICE, CALC,
        TAP, SCROLL, TYPE, BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, SCREENSHOT, LOCK, READ_SCREEN,
        MUSIC, MEDIA, CLOCK, BRIGHTNESS, VOLUME_SET, DND, RINGER, SETTINGS_PAGE, CALENDAR,
        WRITE, PDF, DRAFT_EDIT, MY_NAME, UPDATE, CALL_CONTROL, LANGUAGE, READ_MESSAGES, REPLY, RENAME,
        APP_SEARCH, APP_INSTALL, APP_UNINSTALL, APP_INFO, ROUTE, PHONE_INFO,
        JOKE, HELLO, WHO, HELP, THANKS, ASK
    }

    public static final class Command {
        public final Type type;
        /** App name, contact name, search words or question. */
        public final String target;
        /** Message text for SMS / WhatsApp (null = not split yet). */
        public final String text;
        /** ALARM: hour (-1 = none), TIMER: seconds (-1 = none). */
        public final int a;
        /** ALARM: minutes. */
        public final int b;

        Command(Type type, String target, String text, int a, int b) {
            this.type = type; this.target = target; this.text = text; this.a = a; this.b = b;
        }
        static Command of(Type t) { return new Command(t, null, null, -1, -1); }
        static Command of(Type t, String target) { return new Command(t, target, null, -1, -1); }

        @Override public String toString() {
            return type + "|" + target + "|" + text + "|" + a + "|" + b;
        }
    }

    /** The assistant's name(s), e.g. "tony" or "buddy" (set from Prefs). */
    static volatile String names = "tony";
    private static volatile Pattern WAKE = Pattern.compile("^(?:(?:hey|hi|ok|okay|hello)\\s+)?tony\\b[\\s,]*");

    static void setNames(String name) {
        String n = name == null || name.trim().isEmpty() ? "tony" : Pattern.quote(name.trim().toLowerCase(java.util.Locale.ROOT));
        names = n;
        WAKE = Pattern.compile("^(?:(?:hey|hi|ok|okay|hello)\\s+)?(?:" + n + ")\\b[\\s,]*");
    }
    private static final Pattern POLITE = Pattern.compile("^(?:please|can you|could you|would you|will you|i want you to|i want to)\\s+");

    static String clean(String raw) {
        String s = raw == null ? "" : raw.toLowerCase(java.util.Locale.ROOT).trim();
        s = s.replace('’', '\'')
             .replaceAll("\\ba\\.m\\.?", "am").replaceAll("\\bp\\.m\\.?", "pm")
             .replace("what's", "what is").replace("whats ", "what is ")
             .replace("wi-fi", "wifi").replace("wi fi", "wifi")
             .replace("whats app", "whatsapp").replace("what's app", "whatsapp")
             .replace("flash light", "flashlight")
             .replaceAll("\\bt a p\\b", "tap").replaceAll("^(?:tab|tapp|tape|tip|tub)\\s+(?!key|keys\\b)", "tap ")
             .replaceAll("[^a-z0-9:' +@.]", " ")
             .replaceAll("(?<![0-9])\\.|\\.(?![0-9])", " ")
             .replaceAll("\\s+", " ").trim();
        for (int i = 0; i < 3; i++) {
            s = WAKE.matcher(s).replaceFirst("");
            s = POLITE.matcher(s).replaceFirst("");
        }
        s = s.replaceAll("\\s+please$", "").trim();
        s = s.replaceAll("^(?:tab|tapp|tape|tip|tub)\\s+(?!key|keys\\b)", "tap "); // after "tony" was removed
        return s;
    }

    /** Keeps the user's original words (for questions), only removing the wake word. */
    static String stripWake(String raw) {
        String s = raw == null ? "" : raw.trim();
        return s.replaceFirst("(?i)^(?:(?:hey|hi|ok|okay|hello)\\s+)?(?:" + names + ")\\b[\\s,]*", "").trim();
    }

    private static Matcher m(String regex, String s) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m : null;
    }

    private static boolean has(String s, String regex) {
        return Pattern.compile(regex).matcher(s).find();
    }

    // ---------------- several instructions in one sentence ----------------

    private static final String VERBS = "open|launch|start|call|dial|phone|ring|video call|message|text|sms|send|whatsapp|tell|compose|draft|email|"
            + "set|turn|switch|play|search|google|look up|find|wake|remind|mute|unmute|increase|decrease|lower|raise|"
            + "volume|flashlight|torch|show|go to|what|who|how|check|navigate|destination|directions|tap|tab|t a p|select|choose|pick|click|press|scroll|swipe|type|go back|go home|lock|read";
    private static final Pattern STEP_SPLIT = Pattern.compile(
            "(?:,\\s*(?:and\\s+)?(?:then\\s+)?|\\s+and\\s+then\\s+|\\s+then\\s+|\\s+and\\s+|\\s+after that\\s+|\\s+also\\s+)(?=(?:" + VERBS + ")\\b)",
            Pattern.CASE_INSENSITIVE);
    /** A message whose text has started: don't cut the text into commands. */
    private static final Pattern MESSAGE_TEXT = Pattern.compile(
            "^(?:.*\\b(?:message|text|sms|whatsapp|tell|send)\\b).*\\b(?:saying|say|that)\\b", Pattern.CASE_INSENSITIVE);
    /** "open whatsapp and ..." / "open youtube and ...": the next step happens inside that app. */
    static final Pattern MUSIC_APPS = Pattern.compile("youtube music|spotify|jio ?saavn|saavn|gaana|wynk(?: music)?|amazon music|apple music");
    private static final Pattern OPEN_APP_ONLY = Pattern.compile(
            "^(?:(?:hey|hi|ok|okay) )?(?:tony )?(?:please )?(?:open|launch|start|go to) (?:the )?(whatsapp|youtube music|youtube|spotify|jio ?saavn|saavn|gaana|wynk(?: music)?|amazon music|apple music|phone|dialer|contacts|google maps|maps|map|google|chrome|gmail|email|mail)(?: app)?$",
            Pattern.CASE_INSENSITIVE);

    /** Splits "turn on the flashlight and call amma then set a timer for 5 minutes" into steps. */
    public static java.util.List<Command> parseAll(String raw) {
        if (clean(raw).matches("^(?:read|tell me|check|what are|show)(?: me)?(?: all)?(?: my)?(?: new| latest| recent)? (?:notifications?|alerts)(?: please)?$|^(?:any|do i have any) (?:new )?(?:notifications?|messages)$")) {
            java.util.List<Command> two = new java.util.ArrayList<>();
            two.add(Command.of(Type.NOTIFICATIONS));
            two.add(Command.of(Type.READ_SCREEN));
            return two;
        }
        // A full message with its text ("open whatsapp select chintu chat and message hello") is one step.
        Command whole = parse(raw);
        if ((whole.type == Type.WHATSAPP || whole.type == Type.SMS) && whole.text != null)
            return new java.util.ArrayList<>(java.util.Collections.singletonList(whole));
        // "open <app> and <anything>": open the app first, then do the rest inside it.
        Matcher oa = Pattern.compile("^(?:(?:hey|hi|ok|okay) )?(?:" + names + "\\s+)?(?:please )?(?:open|launch|start|go to)(?: the| my)? ([a-z0-9 ]+?)(?: app| application)?(?:,)? (?:and then|and|then) (.+)$", Pattern.CASE_INSENSITIVE).matcher(raw == null ? "" : raw.trim());
        if (oa.find() && !OPEN_APP_ONLY.matcher(clean("open " + oa.group(1))).matches()) {
            java.util.List<Command> two = new java.util.ArrayList<>();
            String app = oa.group(1).toLowerCase(java.util.Locale.ROOT).trim();
            two.add(Command.of(Type.OPEN_APP, app));
            for (Command k : parseAll(oa.group(2))) // anything Tony has no rule for is done inside that app by the screen agent
                two.add(k.type == Type.ASK ? new Command(Type.ASK, k.target, "inapp:" + app, -1, -1) : k);
            return two;
        }
        Command cam = camera(clean(raw == null ? "" : raw));
        if (cam != null) return new java.util.ArrayList<>(java.util.Collections.singletonList(cam));
        java.util.List<String> parts = new java.util.ArrayList<>();
        String rest = raw == null ? "" : raw.trim();
        while (true) {
            Matcher m = STEP_SPLIT.matcher(rest);
            int cut = -1, next = -1;
            while (m.find()) {
                String left = rest.substring(0, m.start());
                if (MESSAGE_TEXT.matcher(left).find()) break; // the rest is message text
                if (left.trim().split("\\s+").length < 1) continue;
                cut = m.start(); next = m.end();
                break;
            }
            if (cut < 0) { parts.add(rest); break; }
            parts.add(rest.substring(0, cut).trim());
            rest = rest.substring(next).trim();
        }
        java.util.List<Command> out = new java.util.ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            String p = parts.get(i);
            Matcher open = OPEN_APP_ONLY.matcher(clean(p));
            if (i + 1 < parts.size() && open.find()) {
                String app = open.group(1).toLowerCase(java.util.Locale.ROOT);
                String nextPart = parts.get(i + 1);
                String nl = clean(nextPart);
                boolean merge;
                if (app.equals("whatsapp")) merge = nl.matches("^(?:call|video call|voice call|ring|message|msg|text|send|tell|whatsapp|write).*");
                else if (app.equals("youtube")) merge = nl.matches("^(?:play|search|find|watch)\\b.*");
                else if (app.matches("gmail|email|mail")) merge = nl.matches("^(?:compose|write|send|draft|email|mail|new)\\b.*");
                else if (app.matches("phone|dialer|contacts")) merge = nl.matches("^(?:call|dial|ring|phone)\\b.*");
                else if (app.matches("google maps|maps|map")) merge = nl.matches("^(?:set|put|change|make|enter|add|navigate|directions|get directions|take me|drive|guide me|route|destination|go to|show|find|search)\\b.*");
                else if (MUSIC_APPS.matcher(app).matches()) merge = nl.matches("^(?:play|listen|put on|start|search)\\b.*");
                else merge = false;
                if (merge) {
                    // The next step opens the app itself ("open whatsapp and call chintu" = a WhatsApp call).
                    if (app.equals("whatsapp") && !nl.contains("whatsapp")) nextPart += " on whatsapp";
                    if (app.equals("youtube") && !nl.contains("youtube")) nextPart += " on youtube";
                    if (app.matches("gmail|email|mail") && !nl.matches(".*\\b(?:gmail|e ?mail|mail)\\b.*")) nextPart += " by email";
                    if (MUSIC_APPS.matcher(app).matches() && !nl.contains(app)) nextPart += " on " + app;
                    parts.set(i + 1, nextPart);
                    continue;
                }
            }
            // "turn on the flashlight and then turn it off": "it" is the thing named just before.
            Matcher it = Pattern.compile("^(?:please )?(turn|switch|put) (?:it|that|them|this) (on|off|back on)(?: again)?$").matcher(clean(p));
            if (it.find() && !out.isEmpty()) {
                String noun = nounOf(out.get(out.size() - 1).type);
                if (noun != null) { out.add(parse(it.group(1) + " " + it.group(2) + " " + noun)); continue; }
            }
            if (!clean(p).isEmpty() || parts.size() == 1) out.add(parse(p));
        }
        if (out.isEmpty()) out.add(parse(raw));
        return out;
    }

    /** "click picture", "take a photo", "click a selfie", "open camera and click a pic": camera + shutter. */
    private static final Pattern CAMERA_SAID = Pattern.compile(
            "^(?:(?:open|start|launch)(?: the| my)? camera(?: app)?,? (?:and then |and |then )?)?(?:please )?"
            + "(?:take|click|capture|snap|shoot)(?: a| me a| my| one| the| an)? "
            + "(?:photo|picture|pic|snap|photograph|selfie|image|snapshot)s?"
            + "(?: of me| (?:with|using|from) (?:the )?(?:front|back|rear|selfie) camera)?(?: please)?$");

    static Command camera(String s) {
        if (!CAMERA_SAID.matcher(s).find()) return null;
        boolean front = s.matches(".*\\b(?:selfie|my (?:photo|picture|pic)|of me|front)\\b.*");
        return new Command(Type.CAMERA, null, null, front ? 1 : 0, -1);
    }

    private static String nounOf(Type t) {
        switch (t) {
            case FLASH_ON: case FLASH_OFF: return "the flashlight";
            case WIFI: return "wifi";
            case BLUETOOTH: return "bluetooth";
            case DND: return "do not disturb";
            default: return null;
        }
    }

    public static Command parse(String raw) {
        String s = clean(raw);
        Matcher x;
        if (s.isEmpty()) return Command.of(Type.HELLO);
        Command cam = camera(s);
        if (cam != null) return cam;

        if ((x = m("^(?:open |show )?(.+?) (?:app info|app details|app settings|app storage|app permissions)$", s)) != null)
            return Command.of(Type.APP_INFO, x.group(1)); // before the WhatsApp rules: "whatsapp app info"

        // ---- "your name is buddy": the assistant's own name ----
        if ((x = m("^(?:your name is|your new name is|i will call you|i'll call you|call yourself|change your name to|from now on your name is|rename yourself to|be called) ([a-z]+)$", s)) != null)
            return Command.of(Type.RENAME, x.group(1));

        // ---- calculator: "what is 25 times 4", "15% of 2000", "100 / 8" ----
        String sum = calc(raw);
        if (sum != null) return Command.of(Type.CALC, sum);

        // "call chintu on speaker" -> remember speaker, remove the words so the name is clean.
        boolean speaker = false;
        if (has(s, "\\b(?:call|dial|phone|ring)\\b")) {
            String t = s.replaceAll("\\s*\\b(?:on|with|using|in)? ?(?:the )?(?:loud ?speaker|speaker ?phone|speaker)(?: mode)?\\b", "").trim();
            if (!t.equals(s)) { speaker = true; s = t; }
        }

        if ((x = m("^(?:my name is|call me|i am called|i'm called|remember my name is|my name's) ([a-z][a-z .]{1,40})$", s)) != null)
            return Command.of(Type.MY_NAME, x.group(1).trim());

        if (has(s, "^(?:check for |check |look for |any |install |get )?(?:the )?(?:new |latest )?updates?(?: for tony| tony| yourself| please)?$|^update (?:tony|yourself|the app)$|^(?:is there|do you have) (?:an? )?(?:new )?(?:update|version)"))
            return Command.of(Type.UPDATE);

        if ((x = m("^(?:talk|speak|reply|answer|chat|listen|switch|change(?: the)? language)(?: to me| with me)?(?: in| to| into)? ([a-z]+)(?: language)?(?: please)?$", s)) != null && LANGS.containsKey(x.group(1)))
            return Command.of(Type.LANGUAGE, x.group(1));

        // ---- writing: "write a leave letter to my manager", "make a pdf of my notes" ----
        if ((x = m("^(?:make|create|generate|save|export|convert|turn|put)(?: it| this| that| the (?:letter|draft|text|document))?(?: (?:as|to|into|in))?(?: an?)? pdf(?: (?:file|document))?(?: (?:of|with|from|about|on|for|containing|saying))?(?: (.+))?$", s)) != null
                || (x = m("^pdf(?: of| with| about)?(?: (.+))?$", s)) != null)
            return Command.of(Type.PDF, x.group(1));
        if ((x = m("^(?:write|draft|compose|create|make|prepare|type|generate)(?: me| for me)?(?: an?| the| my| one)? ((?:leave |sick leave |resignation |cover |complaint |recommendation |thank you |apology |formal |informal |love )?letter|application|leave application|essay|paragraph|speech|story|poem|resume|cv|complaint|request|report|post|caption|invitation|notice|note|document|summary|bio|description|whatsapp status|status)(?: (?:to|for|about|on|regarding|saying|that|asking|explaining) (.+)| (.+))?$", s)) != null)
            return new Command(Type.WRITE, x.group(2) != null ? x.group(2) : x.group(3), x.group(1), -1, -1);

        // ---- email (Gmail): "open gmail and compose a mail to ravi", "email priya saying ..." ----
        if (has(s, "\\b(?:gmail|e ?mail|mail)\\b") && !has(s, "^(?:check|see|show|read|view)\\b")) {
            String body = s.replaceAll("\\s*\\b(?:on|in|via|using|through|by) (?:gmail|e ?mail)\\b", "")
                    .replaceFirst("^(?:open|launch|start|go to) (?:the )?(?:gmail|e ?mail|mail)(?: app)? (?:and |then )*", "")
                    .trim();
            if ((x = m("^(?:compose|write|send|draft|create|make|start)(?: an?)?(?: new)? (?:e ?mail|mail|gmail|message|msg|letter)(?: to)?(?: (.+))?$", body)) != null
                    || (x = m("^(?:e ?mail|mail)(?: to)?(?: (.+))?$", body)) != null) {
                if (x.group(1) == null) return new Command(Type.EMAIL, null, null, -1, -1);
                return split(Type.EMAIL, x.group(1));
            }
        }

        // ---- reading and replying to messages (notification access) ----
        if ((x = m("^(?:read|check|tell me|show|play|any|do i have any|what are)(?: me| out)?(?: my| the| all| all my)?(?: new| latest| unread| recent| last)? ?(whatsapp|sms|text|telegram|instagram|gmail|email)? ?(?:messages?|texts?|chats?|mails?|emails?)(?: (?:from|by|of) (.+))?$", s)) != null
                && !(x.group(1) == null && s.matches("^(?:check|open|show)(?: my)? (?:mails?|emails?)$")))
            return new Command(Type.READ_MESSAGES, x.group(2), x.group(1), -1, -1);
        if ((x = m("^what did (.+?) (?:say|send|write|message|text)(?: me)?$", s)) != null
                || (x = m("^(?:any )?(?:new )?messages? from (.+)$", s)) != null)
            return new Command(Type.READ_MESSAGES, x.group(1), null, -1, -1);
        {
            Matcher r = Pattern.compile("^reply to (.+?) (?:saying|that|with|and say) (.+)$", Pattern.CASE_INSENSITIVE).matcher(stripWake(raw).trim());
            if (r.find()) return new Command(Type.REPLY, r.group(1).toLowerCase(java.util.Locale.ROOT), r.group(2), -1, -1);
            r = Pattern.compile("^reply(?: back)?(?: to (?:him|her|them|it))?(?: saying| that| with|:)? (.+)$", Pattern.CASE_INSENSITIVE).matcher(stripWake(raw).trim());
            if (r.find()) return new Command(Type.REPLY, null, r.group(1), -1, -1);
            if (s.matches("^reply(?: back)?(?: to (.+))?$")) return new Command(Type.REPLY, s.replaceFirst("^reply(?: back)?(?: to )?", "").trim().isEmpty() ? null : s.replaceFirst("^reply(?: back)?(?: to )?", "").trim(), null, -1, -1);
        }

        // ---- "video call chintu", "audio call ravi": WhatsApp calls; call controls while a call is on ----
        if ((x = m("^(?:make |start |place |do )?(?:a |an )?(?:whatsapp )?(video|audio|voice) call(?: to| with)? (.+?)(?: (?:on|via|using|in|through) whatsapp)?$", s)) != null)
            return new Command(Type.WHATSAPP_CALL, x.group(2), null, "video".equals(x.group(1)) ? 1 : 0, speaker ? 1 : -1);
        if (has(s, "^(?:end|cut|stop|close|finish|disconnect)(?: the| this| my)? (?:call|video call|phone call)$|^hang up(?: the call)?$|^disconnect$")) return new Command(Type.CALL_CONTROL, null, null, 0, -1);
        if (has(s, "^(?:answer|pick up|accept|receive|attend|lift)(?: the| this)?(?: call| phone)?(?: (?:on|in|with) (?:the )?(?:speaker|loudspeaker|speaker phone)(?: mode)?)?$"))
            return new Command(Type.CALL_CONTROL, null, null, 1, speaker || has(s, "speaker") ? 1 : -1);
        if (has(s, "^(?:decline|reject|ignore)(?: the| this)?(?: call)?$")) return new Command(Type.CALL_CONTROL, null, null, 2, -1);
        if (has(s, "^(?:mute|unmute)(?: the| my)? (?:call|mic|microphone)$|^(?:mute|unmute) me$")) return new Command(Type.CALL_CONTROL, null, null, 3, -1);
        if (has(s, "^(?:switch|flip|change|rotate)(?: the)? camera$")) return new Command(Type.CALL_CONTROL, null, null, 4, -1);
        if (has(s, "^(?:turn (?:off|on)|switch (?:off|on)|stop|start)(?: the| my)? (?:camera|video)$|^camera (?:off|on)$")) return new Command(Type.CALL_CONTROL, null, null, 5, -1);
        if (has(s, "^(?:turn on |switch on |put (?:it )?on |enable )?(?:the )?(?:speaker|loudspeaker|speaker phone)(?: on)?$|^speaker mode$")) return new Command(Type.CALL_CONTROL, null, null, 6, -1);

        // ---- messages (before "open"/"search") ----
        boolean whatsapp = s.contains("whatsapp");
        if (whatsapp) {
            String body = s.replaceAll("\\s*\\b(?:on|in|via|using) whatsapp\\b", "")
                    // "open whatsapp and message chintu ..." -> "message chintu ..."
                    .replaceFirst("^(?:open|launch|start|go to) whatsapp (?:and |then )*", "")
                    .trim();
            // "call chintu", "whatsapp video call to ravi" (after "on whatsapp" / "open whatsapp and" were removed). a=1 means video.
            if ((x = m("^(?:make |start |place )?(?:a )?(?:whatsapp )?(video |voice |audio )?(?:call|ring)(?: to)? (.+)$", body)) != null)
                return new Command(Type.WHATSAPP_CALL, x.group(2), null, "video ".equals(x.group(1)) ? 1 : 0, speaker ? 1 : -1);
            // "select chintu chat and message hello", "open chintu's chat and send hello"
            if ((x = m("^(?:select|open|go to|find)(?: the)? (.+?)(?:'s)? chat (?:and |then )*(?:send |type |write )?(?:a )?(?:message |msg |text )?(?:to (?:him |her |them )?)?(?:saying |say |that )?(.+)$", body)) != null)
                return new Command(Type.WHATSAPP, x.group(1), x.group(2), -1, -1);
            // "send hello to chintu"
            if ((x = m("^send (?!(?:a |an )?(?:whatsapp|message|msg|text)\\b)(.+) to (\\S+(?: \\S+)?)$", body)) != null)
                return new Command(Type.WHATSAPP, x.group(2), x.group(1), -1, -1);
            if ((x = m("^(?:send |write )?(?:a |an )?whatsapp(?: message| msg| text)?(?: to)? (.+)$", body)) != null
                    || (x = m("^(?:send |write )?(?:a |an )?(?:message|msg|text)(?: to)? (.+)$", body)) != null
                    || (x = m("^(?:tell|ask) (.+)$", body)) != null)
                return split(Type.WHATSAPP, x.group(1));
            if ((x = m("^(?:open |launch |start )?whatsapp$", s)) != null) return Command.of(Type.OPEN_APP, "whatsapp");
        }
        if ((x = m("^(?:send |write )?(?:a |an )?(?:sms|message|msg|text(?: message)?)(?: to)? (.+)$", s)) != null
                || (x = m("^(?:text|sms|message) (.+)$", s)) != null) {
            return split(Type.SMS, x.group(1));
        }
        if ((x = m("^tell (\\S+(?: \\S+)?) (?:that|saying) (.+)$", s)) != null)
            return new Command(Type.SMS, x.group(1), x.group(2), -1, -1);

        // ---- calls ----
        if ((x = m("^(?:open (?:the )?(?:phone|dialer|contacts)(?: app)? (?:and |then )+)?(?:make a |place a )?(?:call|phone|dial|ring)(?: up| to)? (.+?)(?: (?:on|for) (?:mobile|phone|me))?$", s)) != null)
        {
            String who = x.group(1).replaceFirst("^(?:to )", "");
            // "on airtel", "using sim 2", "with the second sim": which SIM to call from
            Matcher sim = Pattern.compile("\\s+(?:on|using|with|from|through|via)(?: the| my)? (airtel|jio|vi|vodafone|idea|bsnl|mtnl|sim ?(?:1|2|one|two)|(?:first|second|1st|2nd) sim)(?: sim| number| card)?$").matcher(who);
            String simName = null;
            if (sim.find()) { simName = sim.group(1); who = who.substring(0, sim.start()).trim(); }
            return new Command(Type.CALL, who, simName, speaker ? 1 : -1, -1);
        }

        // ---- routes in Google Maps: "set navigation from saloora to nizamabad", "add a stop at armoor" ----
        {
            String modes = "car|bike|motorbike|scooter|two wheeler|walk|walking|foot|bus|train|transit|metro|cycle|bicycle";
            Matcher r = Pattern.compile("^(?:set |start |begin |show |get |give me |find |open |plan )?(?:the |a |me |my )?(?:navigation|directions|route|way|path|drive|ride|trip)(?: from (.+?))? to (.+?)(?: via (.+?))?(?: (?:by|on|in) (?:a |the )?(" + modes + "))?$").matcher(s);
            boolean found = r.find();
            if (!found) {
                r = Pattern.compile("^(?:navigate|drive|go|take me|travel) from (.+?) to (.+?)(?: via (.+?))?(?: (?:by|on|in) (?:a |the )?(" + modes + "))?$").matcher(s);
                found = r.find();
            }
            if (found) return new Command(Type.ROUTE, r.group(2), "from=" + (r.group(1) == null ? "" : r.group(1)) + ";via=" + (r.group(3) == null ? "" : r.group(3).replaceAll(" and ", "|")) + ";mode=" + (r.group(4) == null ? "" : r.group(4)), 0, -1);
            if ((x = m("^(?:add|put|include)(?: a| another| one more)? stop(?: at| in| on)? (.+)$", s)) != null
                    || (x = m("^add (.+?) as (?:a |another )?stop$", s)) != null
                    || (x = m("^(?:go|stop|pass) (?:via|through) (.+)$", s)) != null)
                return new Command(Type.ROUTE, x.group(1), null, 1, -1);
            if ((x = m("^(?:remove|delete|skip|cancel)(?: the)? stop(?: at| in)? (.+)$", s)) != null) return new Command(Type.ROUTE, x.group(1), null, 2, -1);
            if ((x = m("^(?:change|update|make)(?: the| my)? destination(?: to| as)? (.+)$", s)) != null) return new Command(Type.ROUTE, x.group(1), null, 3, -1);
            if ((x = m("^(?:change|set|update|make)(?: the| my)? (?:starting point|start point|start|origin|source|from)(?: to| as)? (.+)$", s)) != null) return new Command(Type.ROUTE, x.group(1), null, 4, -1);
            if ((x = m("^avoid(?: the)? (tolls?|highways?|ferries|ferry)$", s)) != null) return new Command(Type.ROUTE, "avoid " + x.group(1), null, 5, -1);
            if ((x = m("^(?:go |travel |i will go |change to |switch to )?(?:by |on |in )(?:a |the )?(" + modes + ")(?: instead)?$|^(walking|cycling)(?: instead)?$", s)) != null)
                return new Command(Type.ROUTE, "mode " + (x.group(1) != null ? x.group(1) : x.group(2)), null, 5, -1);
            if (has(s, "^(?:edit|show|change|list|read)(?: the| my)? stops$")) return new Command(Type.ROUTE, null, null, 7, -1);
            if (has(s, "^(?:start|begin)(?: the)? (?:navigation|navigating|route|trip|driving|journey)$|^(?:let'?s go|start)$")) return new Command(Type.ROUTE, null, null, 6, -1);
        }

        // ---- facts about this phone, answered exactly ----
        if (has(s, "\\b(?:android|software|miui|hyper ?os) version\\b|\\bwhich android\\b")) return Command.of(Type.PHONE_INFO, "android");
        if (has(s, "\\b(?:storage|space|memory)\\b") && has(s, "\\b(?:free|left|available|how much|remaining|full)\\b")) return Command.of(Type.PHONE_INFO, "storage");
        if (has(s, "^(?:what|which) (?:phone|mobile|model|device) (?:is this|do i have|am i using)|\\bmy phone model\\b|\\bphone model\\b")) return Command.of(Type.PHONE_INFO, "model");
        if (has(s, "^(?:open |show )?(?:the )?about (?:phone|device)(?: settings)?$|\\bphone details\\b")) return Command.of(Type.SETTINGS_PAGE, "about phone");

        // ---- daily basics ----
        if (has(s, "^(?:stop|end|cancel|exit|close|quit)(?: the)? (?:navigation|directions|route|maps navigation)$"))
            return Command.of(Type.TAP, "stop navigation");
        if (has(s, "^(?:stop|dismiss|turn off|cancel|shut up)(?: the| my)? alarm$")) return new Command(Type.CLOCK, null, null, 0, -1);
        if (has(s, "^snooze(?: the| my)?(?: alarm)?$")) return new Command(Type.CLOCK, null, null, 1, -1);
        if (has(s, "^(?:stop|cancel|dismiss|turn off|delete)(?: the| my)? timer$")) return new Command(Type.CLOCK, null, null, 2, -1);
        if ((x = m("\\bbrightness\\b.*?(\\d{1,3}) ?(?:percent|%)", s)) != null) return new Command(Type.BRIGHTNESS, null, null, Math.min(100, Integer.parseInt(x.group(1))), -1);
        if (has(s, "\\bbrightness\\b|\\b(?:brighter|dimmer|darker)\\b")) {
            int lvl = has(s, "\\b(?:max|maximum|full|highest)\\b") ? 100 : has(s, "\\b(?:min|minimum|lowest|zero)\\b") ? 0
                    : has(s, "\\b(?:down|decrease|lower|reduce|less|dim|dimmer|darker|low)\\b") ? -1 : -2; // -1 down, -2 up
            return new Command(Type.BRIGHTNESS, null, null, lvl, -1);
        }
        if ((x = m("\\bvolume\\b.*?(\\d{1,3}) ?(?:percent|%)", s)) != null) return new Command(Type.VOLUME_SET, null, null, Math.min(100, Integer.parseInt(x.group(1))), -1);
        if (has(s, "\\b(?:max|maximum|full) volume\\b|\\bvolume (?:to )?(?:max|maximum|full)\\b")) return new Command(Type.VOLUME_SET, null, null, 100, -1);
        if (has(s, "\\b(?:do not disturb|dnd|don't disturb)\\b"))
            return new Command(Type.DND, null, null, has(s, "\\b(?:off|disable|stop|deactivate)\\b") ? 0 : 1, -1);
        if (has(s, "\\b(?:silent|vibrate|vibration|ring|ringer|normal|sound) mode\\b|^(?:put|set|keep|make)(?: the| my)? phone (?:on |to |in )?(?:silent|vibrate|vibration|ring|normal)\\b"))
            return new Command(Type.RINGER, null, null, has(s, "\\bsilent\\b") ? 0 : has(s, "\\bvibrat") ? 1 : 2, -1);
        if ((x = m("^(?:open|show|go to)?(?: the| my)? ?(battery|display|screen|sound|storage|apps?|location|security|privacy|accessibility|notification|network|internet|mobile data|data|hotspot|airplane|flight|developer|date|language|keyboard|about phone|update|nfc)(?: mode)?(?: settings?| page)?$", s)) != null
                && (has(s, "\\bsettings?\\b") || x.group(1).matches("hotspot|airplane|flight|mobile data|location|nfc")))
            return Command.of(Type.SETTINGS_PAGE, x.group(1));
        if (has(s, "^(?:turn (?:on|off)|enable|disable|switch (?:on|off)|open)(?: the| my)? (?:mobile data|data|hotspot|airplane mode|flight mode|location|gps|nfc)$"))
            return Command.of(Type.SETTINGS_PAGE, s.replaceFirst("^(?:turn (?:on|off)|enable|disable|switch (?:on|off)|open)(?: the| my)? ", "").replace(" mode", "").replace("gps", "location"));
        if (has(s, "^(?:show|open|see|view)(?: me)?(?: my| the)? (?:photos|pictures|pics|gallery|images|videos)$")) return Command.of(Type.OPEN_APP, "gallery");
        if ((x = m("^(?:add|create|make|schedule|set|put|save|book)(?: an?| the| my)? (?:event|meeting|appointment|calendar event|reminder in calendar|plan)(?: (?:called|named|for|about|with|to))? ?(.*)$", s)) != null) {
            String rest = x.group(1).trim();
            int[] t = time(rest);
            int day = has(rest, "\\bday after tomorrow\\b") ? 2 : has(rest, "\\btomorrow\\b") ? 1 : 0;
            String title = rest.replaceAll("\\b(?:day after tomorrow|tomorrow|today|tonight)\\b", "")
                    .replaceAll("\\b(?:at|on|for|from)?\\s*\\d{1,2}(?:[:. ]\\d{2})?\\s*(?:am|pm)?\\b", "")
                    .replaceAll("\\b(?:in the )?(?:morning|evening|afternoon|night)\\b", "")
                    .replaceAll("\\s+", " ").replaceAll("\\s+(?:at|on|for)$", "").trim();
            return new Command(Type.CALENDAR, title.isEmpty() ? "Meeting" : title, null, t[0] < 0 ? -1 : t[0] * 60 + t[1], day);
        }

        // ---- reminders: "remind me to call amma at 5 pm", "remind me in 10 minutes to drink water" ----
        if ((x = m("^(?:remind me|set (?:a )?reminder|add (?:a )?reminder|reminder)\\b(.*)$", s)) != null) {
            String r = x.group(1).trim().replaceFirst("^(?:to |that |for |about )", "");
            Matcher in = Pattern.compile("^(?:(.+?) )?(?:in|after) (.+?)(?: (?:to|that|for|about) (.+))?$").matcher(r);
            if (in.find() && duration(in.group(2)) > 0) {
                String what = in.group(1) != null ? in.group(1) : in.group(3);
                return new Command(Type.TIMER, null, what, duration(in.group(2)), -1);
            }
            Matcher at = Pattern.compile("^(?:(.+?) )?(?:at|by|on|for) (.+?)(?: (?:to|that|about) (.+))?$").matcher(r);
            if (at.find()) {
                int[] t = time(at.group(2));
                if (t[0] >= 0) {
                    String what = at.group(1) != null ? at.group(1) : at.group(3);
                    return new Command(Type.ALARM, null, what, t[0], t[1]);
                }
            }
            // No time yet: Tony will ask "When should I remind you?"
            return new Command(Type.ALARM, null, r.isEmpty() ? "reminder" : r, -1, -2);
        }

        // ---- timers / alarms ----
        if (has(s, "\\btimer\\b")) {
            return new Command(Type.TIMER, null, null, duration(s), -1);
        }
        if (has(s, "\\balarms?\\b") && has(s, "\\b(?:off|cancel|delete|remove|disable|stop|dismiss|clear|kill)\\b")) {
            // "turn off the 6 am alarm", "delete all alarms", "cancel my alarm"
            int[] t = time(s);
            String which = has(s, "\\ball\\b") ? "all" : t[0] >= 0 ? t[0] + ":" + t[1] : null;
            return new Command(Type.CLOCK, which, null, 0, -1);
        }
        if (has(s, "\\balarms?\\b") && has(s, "\\b(?:turn on|switch on|enable|activate|put on|turn back on|switch back on)\\b|\\balarms? (?:back )?on$|^turn (?:the |my )?.*alarms? (?:back )?on\\b")) {
            // "turn on the 6 am alarm", "enable all alarms": switch saved alarms back on (no duplicates)
            int[] t = time(s);
            String which = has(s, "\\ball\\b") ? "all" : t[0] >= 0 ? t[0] + ":" + t[1] : null;
            return new Command(Type.CLOCK, which, null, 3, -1);
        }
        if (has(s, "\\balarm\\b") || s.startsWith("wake me")) {
            int[] t = time(s);
            // repeating: "every day", "on weekdays", "every monday and friday"; label: "called gym", "for gym"
            String days = "";
            if (has(s, "\\b(?:every ?day|daily|all days)\\b")) days = "1234567";
            else if (has(s, "\\bweekdays?\\b|monday to friday")) days = "23456";
            else if (has(s, "\\bweekends?\\b")) days = "17";
            else {
                String[] dn = {"sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday"};
                if (has(s, "\\b(?:every|on)\\b")) for (int i = 0; i < 7; i++) if (has(s, "\\b" + dn[i] + "s?\\b")) days += (i + 1);
            }
            Matcher lb = Pattern.compile("\\b(?:called|named|labelled|labeled|label|for) ([a-z][a-z ]{1,30}?)(?: at| every| on| daily|$)").matcher(s);
            String label = lb.find() && time(lb.group(1))[0] < 0 && !lb.group(1).matches("\\d.*|tomorrow|today|morning|evening|night|the morning|the evening") ? lb.group(1) : null;
            return new Command(Type.ALARM, days.isEmpty() ? null : days, label, t[0], t[1]);
        }

        // ---- phone controls ----
        if (has(s, "\\b(?:flashlight|torch|flash)\\b")) {
            return has(s, "\\b(?:off|disable|stop|close)\\b") ? Command.of(Type.FLASH_OFF) : Command.of(Type.FLASH_ON);
        }
        if (has(s, "\\bunmute\\b")) return Command.of(Type.VOLUME_UP);
        if (has(s, "\\b(?:mute|silent|silence)\\b")) return Command.of(Type.MUTE);
        if (has(s, "\\bvolume\\b|\\blouder\\b|\\bquieter\\b|\\bsofter\\b")) {
            return has(s, "\\b(?:down|decrease|lower|reduce|quieter|softer|less|low)\\b")
                    ? Command.of(Type.VOLUME_DOWN) : Command.of(Type.VOLUME_UP);
        }
        if (has(s, "\\bwifi\\b")) return Command.of(Type.WIFI);
        if (has(s, "\\bbluetooth\\b")) return Command.of(Type.BLUETOOTH);
        if (has(s, "\\bbattery\\b") || has(s, "\\bhow much charge\\b")) return Command.of(Type.BATTERY);

        // "see my inbox", "check my emails" -> Gmail
        if (has(s, "^(?:just )?(?:see|show|check|read|open|view)(?: me)?(?: my)? (?:inbox|e ?mails?|mails?)\\b") && !has(s, "\\b(?:in|on) \\w+$"))
            return Command.of(Type.OPEN_APP, "gmail");

        // ---- screen control (needs Tony screen control turned on) ----
        if (has(s, "^(?:go |press |tap )?back(?: button)?$") || has(s, "^go to (?:the )?previous (?:screen|page)$")) return Command.of(Type.BACK);
        if (has(s, "^(?:go |press |tap )?(?:to )?(?:the )?home(?: screen| button)?$")) return Command.of(Type.HOME);
        if (has(s, "^(?:open |show )?(?:the )?(?:recent apps|recents|recent)$")) return Command.of(Type.RECENTS);
        if (has(s, "^(?:open |show |pull down |check )?(?:the |my )?notifications?(?: panel| bar)?$")) return Command.of(Type.NOTIFICATIONS);
        if (has(s, "^(?:open |show )?(?:the )?quick settings$")) return Command.of(Type.QUICK_SETTINGS);
        if (has(s, "^(?:take|capture|grab)(?: a)? screen ?shot$|^screen ?shot$")) return Command.of(Type.SCREENSHOT);
        if (has(s, "^lock(?: the| my)? (?:phone|screen|mobile)$|^lock it$")) return Command.of(Type.LOCK);
        if (has(s, "^(?:read|what is on|what's on|tell me what is on)(?: the| my)? screen$|^read (?:this|it)(?: out)?$")) return Command.of(Type.READ_SCREEN);
        if ((x = m("^(?:scroll|swipe|go|move)(?: the page| the screen| it)? (up|down|left|right)(?: please)?$", s)) != null)
            return Command.of(Type.SCROLL, x.group(1));
        if (has(s, "^scroll$|^next page$")) return Command.of(Type.SCROLL, "down");
        if (has(s, "^(?:send|press send|tap send|hit send|click send)(?: it| the message| message| this| that| now| it now| the text| the mail| the email)?(?: please)?$")) return Command.of(Type.TAP, "send");
        if ((x = m("^(?:tap|click|press|touch|hit|select|choose|pick)(?: on)?(?: the)? (.+?)(?: button| option| icon| tab)?$", s)) != null)
            return Command.of(Type.TAP, x.group(1)
                    .replaceAll("\\s+(?:in|on|at|from) (?:the )?(?:current|this|that)? ?(?:page|screen|window|app)$", "")
                    .replaceAll("^(?:the )?(?:wrong mark|wrong sign|cross mark|cross|x mark|x button|x|close mark|close icon|cut|cut mark)$", "close")
                    .replaceAll("^(?:the )?(?:white (?:round )?(?:button|circle)(?: for (?:photo|picture|pic))?|shutter(?: button)?|capture(?: button)?|camera button|photo button|click button)$", "shutter"));
        if ((x = m("^(?:type|enter|input)(?: in| the text)? (.+)$", stripWake(raw).toLowerCase(java.util.Locale.ROOT))) != null)
            return Command.of(Type.TYPE, stripWake(raw).substring(stripWake(raw).length() - x.group(1).length()));

        // ---- everyday life ----
        if (has(s, "\\b(?:weather|temperature|forecast|raining|rain|humidity|sky|sunny|cloudy|umbrella|hot outside|cold outside|how hot|how cold)\\b") && !has(s, "^(?:search|google|play)\\b")) {
            Matcher city = Pattern.compile("\\b(?:in|at|for|of) ([a-z][a-z ]*?)(?: today| tomorrow| now| right now| this week)?$").matcher(s);
            String c = city.find() ? city.group(1) : null;
            if (c != null && c.matches("(?:the|my|here|today|tomorrow|outside|city)")) c = null;
            return new Command(Type.WEATHER, c, null, has(s, "\\btomorrow\\b") ? 1 : 0, -1);
        }
        if ((x = m("^(?:set|put|change|make|enter|add)(?: the| my| a)? (?:destination|location|place|route)(?: to| as| for| at)? (?:the )?(.+)$", s)) != null
                || (x = m("^(?:destination|go to|take me to|drive to|directions for|navigation to|navigation for) (?:the )?(.+)$", s)) != null
                || (x = m("^(?:navigate|directions|get directions|take me|drive|guide me|route|show (?:me )?(?:the )?(?:way|route|directions))(?: me)?(?: to| for)? (?:the )?(.+)$", s)) != null
                || (x = m("^how (?:do i|can i|to) (?:go|get|reach|travel)(?: to)? (?:the )?(.+)$", s)) != null)
            return new Command(Type.NAVIGATE, x.group(1), null, 0, -1);
        if ((x = m("^(?:find|show|search|search for|where is|where are)(?: me)?(?: the| a| an)? (?:nearest |closest |nearby )?(.+?) (?:near me|nearby|around me|close by|around here)$", s)) != null
                || (x = m("^(?:find|show)(?: me)? (?:the )?(?:nearest|closest) (.+)$", s)) != null)
            return new Command(Type.NAVIGATE, x.group(1), null, 1, -1);
        if ((x = m("^(?:take|make|add|write|save)(?: a)? note(?: that| to|:)? (.+)$", s)) != null
                || (x = m("^note(?: down)?(?: that)? (.+)$", s)) != null
                || (x = m("^(?:remember|write down) (?:that )?(.+)$", s)) != null)
            return Command.of(Type.NOTE_ADD, x.group(1));
        if (has(s, "^(?:read|show|tell|list|open|what are|what is in|check)(?: me)?(?: all)?(?: my)? notes?$")
                || has(s, "^what did i (?:note|save|ask you to remember)")) return Command.of(Type.NOTES_READ);
        if (has(s, "^(?:clear|delete|remove|erase)(?: all)?(?: my)? notes?$")) return Command.of(Type.NOTES_CLEAR);
        if (has(s, "\\bselfie\\b")) return new Command(Type.CAMERA, null, null, 1, -1);
        if (has(s, "^(?:take|click|capture)(?: a| me a)? (?:photo|picture|pic|snap)")) return new Command(Type.CAMERA, null, null, 0, -1);
        if ((x = m("^translate (.+?) (?:to|into|in) ([a-z]+)$", s)) != null
                || (x = m("^how (?:do you|do i|to) say (.+?) in ([a-z]+)$", s)) != null
                || (x = m("^what is (.+?) in ([a-z]+)$", s)) != null && LANGS.containsKey(x.group(2)))
            return new Command(Type.TRANSLATE, x.group(1), x.group(2), -1, -1);
        if (has(s, "\\b(?:news|headlines)\\b") && !has(s, "^(?:search|google)\\b")) return Command.of(Type.NEWS);
        if (has(s, "\\b(?:flip|toss) (?:a )?coin\\b")) return Command.of(Type.COIN);
        if (has(s, "\\broll (?:a |the )?dice?\\b")) return Command.of(Type.DICE);

        // ---- music: "play arijit singh on spotify", "open spotify and play music", "pause", "next song" ----
        Matcher app = Pattern.compile("\\b(youtube music|spotify|jio ?saavn|saavn|gaana|wynk(?: music)?|amazon music|apple music)\\b").matcher(s);
        if (app.find()) {
            String name = app.group(1);
            String body = s.replaceAll("\\s*\\b(?:on|in|using|from|with) (?:the )?" + Pattern.quote(name) + "(?: app)?\\b", "")
                    .replaceFirst("^(?:open|launch|start|go to) (?:the )?" + Pattern.quote(name) + "(?: app)?(?: (?:and|then))*\\s*", "")
                    .trim();
            if ((x = m("^(?:play|listen to|put on|start playing|start|search(?: for)?)(?: some| the| my| a)?(?: (.+))?$", body)) != null) {
                String what = x.group(1) == null ? "" : x.group(1).trim();
                if (what.matches("^(?:music|songs?|something|anything|a song|some music|my music|my songs|playlist|my playlist)$")) what = "";
                return new Command(Type.MUSIC, what, name, -1, -1);
            }
            if (body.isEmpty() || body.equals(name)) return Command.of(Type.OPEN_APP, name);
        }
        if (has(s, "^(?:pause|stop)(?: the| this)?(?: music| song| songs| video| playback| playing| it| audio)?$")) return new Command(Type.MEDIA, null, null, 0, -1);
        if (has(s, "^(?:resume|continue|unpause|play)(?: the)?(?: music| song| songs| playback| it)?$|^play (?:some )?music$")) return new Command(Type.MEDIA, null, null, 1, -1);
        if (has(s, "^(?:next|skip)(?: the)?(?: song| track| music| video)?$|^play (?:the )?next(?: song| track)?$")) return new Command(Type.MEDIA, null, null, 2, -1);
        if (has(s, "^(?:previous|last|go back to the previous|play (?:the )?previous)(?: song| track)$|^previous$")) return new Command(Type.MEDIA, null, null, 3, -1);

        // ---- app management: "install instagram", "uninstall candy crush", "whatsapp app info" ----
        if ((x = m("^(?:install|download)(?: the)? (.+?)(?: app| application)?(?: from (?:the )?play ?store)?$", s)) != null && !has(s, "\\b(?:pdf|photo|video|file|song|movie)s?\\b"))
            return Command.of(Type.APP_INSTALL, x.group(1));
        if ((x = m("^uninstall(?: the)? (.+?)(?: app| application)?$", s)) != null
                || (x = m("^(?:remove|delete)(?: the)? (.+?) (?:app|application)$", s)) != null)
            return Command.of(Type.APP_UNINSTALL, x.group(1));
        if ((x = m("^(?:open |show )?(?:the )?(?:app info|info|details|storage|permissions|notifications settings)(?: of| for)? (.+?)(?: app)?$", s)) != null
                || (x = m("^(?:open |show )?(.+?) (?:app info|app details|app settings|storage|permissions)$", s)) != null
                || (x = m("^(?:clear(?: the)? cache|clear(?: the)? data|force stop|stop)(?: of| for)? (.+?)(?: app)?$", s)) != null && !has(s, "^stop(?: the)? (?:music|song|video|alarm|timer|navigation|call)"))
            return Command.of(Type.APP_INFO, x.group(1));

        // ---- search inside an app: "search shoes in flipkart", "find biryani on swiggy" ----
        if ((x = m("^(?:search|find|look for|look up|show me|browse)(?: for)? (.+?) (?:on|in|using|at) (?!google$|the web$|internet$|online$|youtube$)([a-z][a-z0-9 ]{1,25}?)(?: app)?$", s)) != null)
            return new Command(Type.APP_SEARCH, x.group(2), x.group(1), -1, -1);

        // ---- youtube / search / open ----
        if ((x = m("^(?:play|search|find|watch)(?: for)? (.+?) (?:on|in) youtube$", s)) != null
                || (x = m("^youtube (.+)$", s)) != null
                || (x = m("^(?:play)(?: the)? (?:song |video |music )?(.+)$", s)) != null)
            return Command.of(Type.YOUTUBE, x.group(1));
        if ((x = m("^(?:search|google|look up|search google)(?: for| about)? (.+?)(?: (?:on|in|using|with) google| on the web| online| on internet| on chrome| in chrome)?$", s)) != null)
            return Command.of(Type.SEARCH, x.group(1));
        if ((x = m("^(?:open|launch|start|run|go to|show)(?: the| my)? (.+?)(?: app| application)?$", s)) != null)
            return Command.of(Type.OPEN_APP, x.group(1));

        // ---- small talk / info ----
        if (has(s, "^(?:what is the |what |tell me the |current |what is )?time(?: is it| now| please)?$")
                || has(s, "^what time is it")) return Command.of(Type.TIME);
        if (has(s, "^(?:what is |tell me )?(?:the |today'?s |todays )?date(?: today)?$")
                || has(s, "^what day is (?:it|today)") || has(s, "^what is today'?s date")) return Command.of(Type.DATE);
        if (has(s, "\\bjoke\\b|make me laugh")) return Command.of(Type.JOKE);
        if (has(s, "^(?:hi|hello|hey|good morning|good afternoon|good evening|yo|namaste)(?: there| buddy)?$"))
            return Command.of(Type.HELLO);
        if (has(s, "who are you|what is your name|your name|who made you|who created you")) return Command.of(Type.WHO);
        if (has(s, "what can you do|^help$|how to use you|what do you do")) return Command.of(Type.HELP);
        if (has(s, "^(?:thank you|thanks|thank u|thx)\\b")) return Command.of(Type.THANKS);

        return Command.of(Type.ASK, stripWake(raw));
    }

    /** "ravi saying i am late" -> (ravi, i am late). Without a separator the text stays null. */
    private static Command split(Type t, String body) {
        body = body.replaceFirst("^to ", "").trim();
        Matcher x = m(t == Type.EMAIL ? "^(.+?) (?:saying|that|and say|and tell (?:him|her|them)|say|about|regarding|for|:) (.+)$"
                : "^(.+?) (?:saying|that|and say|and tell (?:him|her|them)|say|:) (.+)$", body);
        if (x != null) return new Command(t, x.group(1).trim(), x.group(2).trim(), -1, -1);
        return new Command(t, body, null, -1, -1);
    }

    /** "ravi dot kumar at gmail dot com" -> ravi.kumar@gmail.com, or null if it isn't an address. */
    static String spokenEmail(String s) {
        String e = s.toLowerCase(java.util.Locale.ROOT).trim()
                .replaceAll("\\s+at the rate\\s+|\\s+at\\s+", "@")
                .replaceAll("\\s+dot\\s+", ".")
                .replaceAll("\\s+underscore\\s+", "_")
                .replaceAll("\\s+(?:dash|hyphen)\\s+", "-")
                .replaceAll("\\s+", "");
        return e.matches("[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}") ? e : null;
    }

    /** "bye", "stop", "that's all": ends a live conversation. */
    public static boolean isGoodbye(String raw) {
        return clean(raw).matches("^(?:ok |okay |thanks |thank you )?(?:bye|bye bye|goodbye|good bye|see you|stop|stop listening|exit|close|quit|cancel|that'?s all|that is all|nothing|no thanks|no thank you|i'?m done|i am done|done|leave it|go to sleep|sleep)(?: tony)?(?: thanks| thank you)?$");
    }

    /** True for instructions to do something on the phone ("book a cab", "like the first post"), not chat. */
    public static boolean isAction(String raw) {
        String s = clean(raw);
        return s.matches("^(?:open|launch|start|close|go|send|share|post|upload|download|install|uninstall|delete|remove|clear|book|order|buy|pay|add|create|make|set|change|turn|switch|enable|disable|find|search|look|show|check|select|choose|pick|tap|click|press|type|write|reply|forward|save|copy|paste|follow|unfollow|like|subscribe|join|leave|block|unblock|mute|unmute|play|pause|stop|record|scan|take|edit|rename|move|schedule|cancel|accept|decline|login|log in|sign|fill|update|refresh|scroll|swipe|zoom|connect|disconnect|pair|navigate|call|message|text|email|mail)\\b.*");
    }

    /** True when the user wants information ("what is", "meaning of", "tell me about", a "?"). */
    public static boolean isQuestion(String raw) {
        String s = clean(raw);
        return (raw != null && raw.trim().endsWith("?"))
                || s.matches("^(?:what|whats|who|whom|whose|why|how|when|where|which|is|are|was|were|do|does|did|can|could|will|would|should|shall|define|explain|describe|tell me|tell about|give me|i want to know|do you know)\\b.*")
                || s.matches(".*\\b(?:meaning|means|mean|definition|define|explain|full form|stands for|history of|capital of|population of)\\b.*");
    }

    // ---------------- calculator ----------------

    /** "what is 25 times 4" -> "25 times 4 is 100." ; null when it isn't a sum. */
    static String calc(String raw) {
        String s = stripWake(raw).toLowerCase(java.util.Locale.ROOT).trim()
                .replace("what's", "what is").replaceAll("[?=]", " ").replace(",", "")
                .replaceFirst("^(?:what is|whats|calculate|compute|how much is|tell me|solve|work out|figure out|find)\\s+", "")
                .replaceAll("\\s+", " ").trim();
        s = digits(s);
        Matcher root = Pattern.compile("^(?:the )?(?:square root|root) of (\\d+(?:\\.\\d+)?)$").matcher(s);
        if (root.find()) {
            double v = Double.parseDouble(root.group(1));
            return "The square root of " + fmt(v) + " is " + fmt(Math.sqrt(v)) + ".";
        }
        s = s.replaceAll("\\s*(?:percent|%) of\\s*", " %of ")
             .replaceAll("\\bmultiplied by\\b|\\btimes\\b|\\binto\\b|(?<=\\d)\\s*[x×*]\\s*(?=\\d)", " * ")
             .replaceAll("\\bdivided by\\b|\\bover\\b|÷", " / ")
             .replaceAll("\\bplus\\b", " + ").replaceAll("\\bminus\\b", " - ")
             .replaceAll("\\bto the power of\\b|\\bpower\\b|\\^", " ^ ")
             .replaceAll("\\s+", " ").trim();
        Matcher m = Pattern.compile("^(-?\\d+(?:\\.\\d+)?) ?(\\+|-|\\*|/|%of|\\^) ?(-?\\d+(?:\\.\\d+)?)$").matcher(s);
        if (!m.find()) return null;
        double a = Double.parseDouble(m.group(1)), b = Double.parseDouble(m.group(3));
        String op = m.group(2);
        double r;
        String word;
        switch (op) {
            case "+": r = a + b; word = "plus"; break;
            case "-": r = a - b; word = "minus"; break;
            case "*": r = a * b; word = "times"; break;
            case "/": if (b == 0) return "You can't divide by zero."; r = a / b; word = "divided by"; break;
            case "%of": r = a * b / 100; word = "percent of"; break;
            default: r = Math.pow(a, b); word = "to the power of"; break;
        }
        return fmt(a) + " " + word + " " + fmt(b) + " is " + fmt(r) + ".";
    }

    private static String fmt(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return String.valueOf((long) v);
        return new java.math.BigDecimal(v).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /** Language name -> Google Translate code. */
    static final Map<String, String> LANGS = new HashMap<>();
    static {
        String[] l = {"english", "en", "hindi", "hi", "telugu", "te", "tamil", "ta", "kannada", "kn", "malayalam", "ml",
                "marathi", "mr", "bengali", "bn", "gujarati", "gu", "punjabi", "pa", "urdu", "ur", "odia", "or",
                "spanish", "es", "french", "fr", "german", "de", "arabic", "ar", "japanese", "ja", "chinese", "zh-CN",
                "korean", "ko", "russian", "ru", "italian", "it", "portuguese", "pt"};
        for (int i = 0; i < l.length; i += 2) LANGS.put(l[i], l[i + 1]);
    }

    // ---------------- numbers / time ----------------

    private static final Map<String, Integer> NUM = new HashMap<>();
    static {
        String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
                "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < ones.length; i++) NUM.put(ones[i], i);
        String[] tens = {"twenty", "thirty", "forty", "fifty"};
        for (int i = 0; i < tens.length; i++) NUM.put(tens[i], 20 + 10 * i);
    }

    /** Replaces number words with digits: "twenty five" -> "25", "a minute" -> "1 minute". */
    static String digits(String s) {
        String[] w = s.split(" ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < w.length; i++) {
            String word = w[i];
            Integer n = NUM.get(word);
            if (n != null && n >= 20 && i + 1 < w.length) {
                Integer u = NUM.get(w[i + 1]);
                if (u != null && u > 0 && u < 10) { n += u; i++; }
            }
            if (n == null && (word.equals("a") || word.equals("an")) && i + 1 < w.length
                    && w[i + 1].matches("(?:hour|minute|second|min|sec)s?")) n = 1;
            if (n == null && word.equals("half") && i + 2 < w.length && w[i + 1].matches("an?") && w[i + 2].startsWith("hour")) {
                out.append(" 30 minutes"); i += 2; continue;
            }
            out.append(' ').append(n != null ? String.valueOf(n) : word);
        }
        return out.toString().trim();
    }

    /** Seconds in "5 minutes", "1 hour 30 minutes", "ninety seconds". -1 when none. */
    static int duration(String s) {
        Matcher x = Pattern.compile("(\\d+)\\s*(hours?|hrs?|minutes?|mins?|seconds?|secs?)\\b").matcher(digits(s));
        int total = 0; boolean found = false;
        while (x.find()) {
            int n = Integer.parseInt(x.group(1));
            char u = x.group(2).charAt(0);
            total += u == 'h' ? n * 3600 : u == 'm' ? n * 60 : n;
            found = true;
        }
        return found ? total : -1;
    }

    /** {hour, minute} in 24h, or {-1,-1}. Understands "6:30 am", "7 pm", "seven thirty in the evening". */
    static int[] time(String s) {
        String d = digits(s);
        Matcher x = Pattern.compile("\\b(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(am|pm)?\\b").matcher(d);
        while (x.find()) {
            String after = d.substring(x.end()).trim();
            // skip durations such as "in 10 minutes"
            if (x.group(2) == null && x.group(3) == null && after.matches("^(?:hours?|minutes?|mins?|seconds?).*")) continue;
            int h = Integer.parseInt(x.group(1));
            int min = x.group(2) == null ? 0 : Integer.parseInt(x.group(2));
            if (h > 23 || min > 59) continue;
            boolean pm = "pm".equals(x.group(3)) || (x.group(3) == null && has(d, "\\b(?:evening|night|afternoon|tonight)\\b"));
            boolean am = "am".equals(x.group(3)) || (x.group(3) == null && has(d, "\\bmorning\\b"));
            if (pm && h < 12) h += 12;
            if (am && h == 12) h = 0;
            return new int[]{h, min};
        }
        return new int[]{-1, -1};
    }
}
