package com.tony.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Answers general questions. Everything here is free:
 *  1. If the user saved a free Google Gemini API key, ask Gemini (real conversation).
 *  2. Otherwise (or if Gemini fails) look the topic up on Wikipedia (no key needed).
 *  3. If nothing is found, return null so the caller can open a web search.
 * Call from a background thread.
 */
final class Brain {
    private static final String UA = "TonyAssistant/1.0 (Android voice assistant)";
    /** Tony's personality and what it knows about now and the user. */
    private static String system(Prefs prefs) {
        String now = new java.text.SimpleDateFormat("EEEE d MMMM yyyy, h:mm a", java.util.Locale.ENGLISH).format(new java.util.Date());
        StringBuilder s = new StringBuilder()
                .append("You are ").append(prefs.assistantName()).append(", a warm, witty and helpful voice assistant living on the user's Android phone in India. ")
                .append("You are having a spoken conversation: reply in one to three short, natural sentences unless the user asks for detail. ")
                .append("Remember what was said earlier in this conversation and use it for follow-up questions. ")
                .append("Reply in the same language the user used (Hindi in Devanagari, Telugu in Telugu script, and so on; English if they used English or Hinglish). ")
                .append("Ask a short question back when it helps the conversation. Never use markdown, lists, emojis or links. ")
                .append("Never invent live information (weather, news, prices, scores): say the user can ask, for example: weather in Hyderabad. ")
                .append("If the user asks you to do something on the phone that you cannot do in this chat, say briefly how they can ask you (for example: say open WhatsApp). ")
                .append("Now it is ").append(now).append(". ");
        if (!prefs.userName().isEmpty()) s.append("The user's name is ").append(prefs.userName()).append(". ");
        if (!prefs.city().isEmpty()) s.append("The user lives in ").append(prefs.city()).append(". ");
        String lang = prefs.language();
        if (!lang.isEmpty() && !lang.startsWith("en")) s.append("The user prefers to talk in language code ").append(lang).append(". ");
        return s.toString();
    }

    /** Last turns of conversation: {role, text}. Shared by every screen and kept across restarts. */
    private final Deque<String[]> history = new ArrayDeque<>();
    private static Brain shared;
    private android.content.SharedPreferences store;
    private static android.content.Context ctxForApps;

    /** The one Brain of the app (same memory in the panel, lock screen and app). */
    static synchronized Brain get(android.content.Context c) {
        if (shared == null) {
            shared = new Brain();
            ctxForApps = c.getApplicationContext();
            shared.store = c.getApplicationContext().getSharedPreferences("tony_memory", android.content.Context.MODE_PRIVATE);
            try {
                JSONArray a = new JSONArray(shared.store.getString("history", "[]"));
                for (int i = 0; i < a.length(); i++)
                    shared.history.addLast(new String[]{a.getJSONArray(i).getString(0), a.getJSONArray(i).getString(1)});
            } catch (Exception ignored) {}
        }
        return shared;
    }

    /** Adds a finished exchange (also commands Tony carried out), so follow-ups make sense. */
    synchronized void note(String said, String reply) {
        if (said == null || reply == null || said.isEmpty() || reply.isEmpty()) return;
        String[] last = history.peekLast();
        if (last != null && last[0].equals("model") && last[1].equals(reply)) return; // already stored by the chat
        remember("user", said);
        remember("model", reply);
    }
    String lastError;

    String answer(String question, Prefs prefs) {
        lastError = null;
        String key = prefs.geminiKey();
        if (!key.isEmpty() || !prefs.backupKey().isEmpty()) {
            android.util.Log.i("Tony", "asking the AI");
            try {
                String a = gemini(question, key, prefs.geminiModel(), prefs);
                if (a != null && !a.isEmpty()) return a;
            } catch (Exception e) {
                lastError = "Gemini: " + e.getMessage();
            }
        }
        try {
            return wikipedia(question);
        } catch (Exception e) {
            if (lastError == null) lastError = "Wikipedia: " + e.getMessage();
            return null;
        }
    }

    private String gemini(String question, String key, String model, Prefs prefs) throws Exception {
        JSONArray contents = new JSONArray();
        for (String[] turn : history) contents.put(content(turn[0], turn[1]));
        contents.put(content("user", question));
        JSONObject body = new JSONObject()
                .put("system_instruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", system(prefs)))))
                .put("contents", contents);
        String answer = generate(key, model, body).replaceAll("[*#_`]", "").trim();
        remember("user", question);
        remember("model", answer);
        return answer;
    }

    private static final String COMMANDS =
            "call Ravi | call Ravi on speaker | call 9876543210 on Airtel | video call Chintu | audio call Chintu | "
            + "message Ravi saying I am late | whatsapp Chintu saying hello | email Priya about the meeting | "
            + "open Instagram | play Believer on Spotify | play Arijit songs on YouTube | pause | next song | "
            + "navigate to Charminar | find petrol pump near me | set an alarm for 6:30 am | set a timer for 5 minutes | "
            + "remind me to take medicine at 9 pm | remind me in 10 minutes to drink water | add meeting with Ravi tomorrow at 5 pm | "
            + "turn on the flashlight | volume up | set volume to 40 percent | brightness 50 percent | turn on do not disturb | silent mode | "
            + "turn on wifi | open battery settings | weather in Hyderabad tomorrow | note buy milk | read my notes | "
            + "write a leave letter to my manager for two days | make a pdf of my notes | translate good morning to Hindi | "
            + "take a selfie | take a photo | show my photos | search cricket score | read my notifications | "
            + "tap Send | scroll down | go back | go home | type hello | take a screenshot | answer the call on speaker | end call";

    /** The last few exchanges as text ("User: ... / Tony: ..."). */
    synchronized String recent() {
        StringBuilder r = new StringBuilder();
        for (String[] t : history) r.append(t[0].equals("model") ? "Tony: " : "User: ").append(t[1]).append('\n');
        return r.toString();
    }

    /**
     * Understands a free-form request in one AI call. Returns {kind, text}:
     * "command" = a sentence in Tony's command language, "agent" = a phone task needing the screen agent,
     * "reply" = a spoken chat answer. Background thread.
     */
    String[] understand(String said, Prefs prefs) throws Exception {
        StringBuilder recent = new StringBuilder();
        synchronized (this) { for (String[] t : history) recent.append(t[0].equals("model") ? "Tony: " : "User: ").append(t[1]).append('\n'); }
        String p = system(prefs) + "\n\nTony can run these built-in commands (examples, any names and values work):\n" + COMMANDS
                + "\nMore built-in commands: search shoes in Flipkart | find biryani on Swiggy | install Instagram | uninstall Candy Crush | WhatsApp app info"
                + "\nApps installed on this phone: " + Apps.names(ctxForApps) + "\n"
                + "\nSeveral commands can be joined with \" and then \".\n\n"
                + (recent.length() > 0 ? "Recent conversation:\n" + recent + "\n" : "")
                + "The user just said: \"" + said + "\"\n\n"
                + "Decide and reply with JSON only:\n"
                + "Use a command ONLY if it clearly does exactly what the user asked; if not sure, choose agent.\n"
                + "IMPORTANT: never guess live facts (weather, time, date, battery, news, the user's notes, calculations): use the built-in command that gets the real answer.\n"
                + "{\"kind\":\"command\",\"text\":\"...\"} if one or more built-in commands do what the user wants. Write them in English in the example style, "
                + "use real names from the request or the recent conversation (him or her = the person mentioned before), keep message texts in the user's words.\n"
                + "{\"kind\":\"agent\",\"text\":\"short task\"} if the user wants something DONE or FOUND on the phone or inside any app that the built-in commands cannot do (e.g. find the Android version, like a post, book a cab, change an app setting, check my Amazon orders). Never just explain how to do it: choose agent.\n"
                + "{\"kind\":\"reply\",\"text\":\"your spoken answer\"} for questions, chat and anything else.";
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", p)))))
                .put("generationConfig", new JSONObject().put("temperature", 0.2).put("responseMimeType", "application/json"));
        String out = generate(prefs.geminiKey(), prefs.geminiModel(), body).trim();
        int a = out.indexOf('{'), b = out.lastIndexOf('}');
        JSONObject j = new JSONObject(a >= 0 && b > a ? out.substring(a, b + 1) : out);
        String kind = j.optString("kind", "reply"), text = j.optString("text", "").replaceAll("[*#_`]", "").trim();
        // The user asked to DO something on the phone: always let the screen agent do it, never just explain.
        if (kind.equals("reply") && Parser.isAction(said) && !Parser.isQuestion(said) && ctxForApps != null && Agent.ready(ctxForApps)) {
            kind = "agent";
            text = said;
        }
        if (kind.equals("reply")) { remember("user", said); remember("model", text); }
        android.util.Log.i("Tony", "understood \"" + said + "\" as " + kind + ": " + text);
        return new String[]{kind, text};
    }

    /** Writes or rewrites a document with Gemini. Returns {title, text}. Background thread. */
    static String[] write(Prefs prefs, String kind, String topic, String oldText, String change) throws Exception {
        String ask = oldText == null
                ? "Write a " + kind + " about: " + topic + ".\n"
                : "Here is a " + kind + ":\n---\n" + oldText + "\n---\nRewrite it with this change: " + change + ".\n";
        String today = new java.text.SimpleDateFormat("EEEE d MMMM yyyy", java.util.Locale.ENGLISH).format(new java.util.Date());
        ask += "Today is " + today + ". Work out real dates from words like tomorrow or two days instead of leaving date placeholders. "
                + (prefs.userName().isEmpty() ? "" : "The sender's name is " + prefs.userName() + ". ");
        ask += "The user lives in India. Use plain text only (no markdown, no asterisks), ready to send. "
                + "For letters and emails include a greeting and sign-off and use [Your Name] where the sender's name goes. "
                + "Reply with JSON only: {\"title\": \"short title or email subject\", \"text\": \"the full text\"}";
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", ask)))))
                .put("generationConfig", new JSONObject().put("temperature", 0.6).put("responseMimeType", "application/json"));
        String out = generate(prefs.geminiKey(), prefs.geminiModel(), body).trim();
        int a = out.indexOf('{'), b = out.lastIndexOf('}');
        JSONObject j = new JSONObject(a >= 0 && b > a ? out.substring(a, b + 1) : out);
        return new String[]{j.optString("title", kind), j.optString("text", "").replace("**", "")};
    }

    /** A model Google retired, and the one it told us to use instead (found at run time). */
    static volatile String retired, replacement;

    /** Calls Gemini generateContent and returns the text of the first answer. */
    /** Calls Gemini; when it is busy (503/429/500) or the network hiccups, retries and then tries another model. */
    /** Groq key for the backup AI (set by Prefs). */
    static volatile String backupKey = "";
    /** Gemini said "busy" recently: until then, ask the backup first. */
    private static volatile long busyUntil;

    static String generate(String key, String model, JSONObject body) throws Exception {
        boolean backup = backupKey != null && !backupKey.isEmpty();
        if (backup && (key == null || key.isEmpty() || System.currentTimeMillis() < busyUntil)) {
            try { return viaBackup(body); }
            catch (Exception e) { android.util.Log.w("Tony", "backup AI failed: " + e); if (key == null || key.isEmpty()) throw e; }
        }
        Exception last = null;
        try {
            return generateOnce(key, model, body);
        } catch (BusyException | java.io.IOException e) {
            last = e;
            busyUntil = System.currentTimeMillis() + 5 * 60_000L;
            android.util.Log.w("Tony", "AI " + model + " failed: " + e);
        }
        if (backup) {
            try { return viaBackup(body); }
            catch (Exception e) { last = e; android.util.Log.w("Tony", "backup AI failed: " + e); }
        }
        // Still busy: try other free Gemini models on this key.
        for (String other : otherModels(key, model).subList(0, Math.min(2, otherModels(key, model).size()))) {
            try {
                String out = generateOnce(key, other, body);
                if (replacement == null) { retired = model; replacement = other; } // remember the one that worked
                return out;
            } catch (BusyException | java.io.IOException e) {
                last = e;
                android.util.Log.w("Tony", "AI fallback " + other + " failed: " + e);
            }
        }
        throw new Exception("BUSY " + (last == null ? "" : last.getMessage()));
    }

    /** Sends a Gemini-style request to the backup AI. */
    private static String viaBackup(JSONObject body) throws Exception {
        String system = "";
        JSONObject si = body.optJSONObject("system_instruction");
        if (si != null) system = si.getJSONArray("parts").getJSONObject(0).optString("text");
        StringBuilder prompt = new StringBuilder();
        JSONArray contents = body.getJSONArray("contents");
        for (int i = 0; i < contents.length(); i++) {
            JSONObject t = contents.getJSONObject(i);
            String text = t.getJSONArray("parts").getJSONObject(0).optString("text");
            if (contents.length() > 1) prompt.append("model".equals(t.optString("role")) ? "Assistant: " : "User: ");
            prompt.append(text).append("\n");
        }
        JSONObject cfg = body.optJSONObject("generationConfig");
        boolean json = cfg != null && "application/json".equals(cfg.optString("responseMimeType"));
        return Backup.chat(backupKey, system, prompt.toString().trim(), json);
    }

    /** Thrown for "try again later" answers. */
    static final class BusyException extends Exception {
        BusyException(String m) { super(m); }
    }

    private static java.util.List<String> cachedModels;

    /** Flash models this key can use (cheap and free-tier friendly), excluding the one given. */
    private static synchronized java.util.List<String> otherModels(String key, String not) {
        if (cachedModels == null) {
            cachedModels = new java.util.ArrayList<>();
            try {
                HttpURLConnection c = open("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200");
                c.setRequestProperty("x-goog-api-key", key);
                JSONArray ms = new JSONObject(read(c.getInputStream())).getJSONArray("models");
                for (int i = 0; i < ms.length(); i++) {
                    JSONObject m = ms.getJSONObject(i);
                    String name = m.optString("name").replace("models/", "");
                    if (!name.startsWith("gemini") || !name.contains("flash") || name.contains("image") || name.contains("tts")
                            || name.contains("live") || name.contains("audio") || name.contains("embedding")) continue;
                    if (!m.optJSONArray("supportedGenerationMethods").toString().contains("generateContent")) continue;
                    cachedModels.add(name);
                }
            } catch (Exception ignored) {}
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String m : cachedModels) if (!m.equals(not) && out.size() < 3) out.add(m);
        return out;
    }

    private static String generateOnce(String key, String model, JSONObject body) throws Exception {
        String url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
        HttpURLConnection c = open(url);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("x-goog-api-key", key);
        try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        String text = read(code < 400 ? c.getInputStream() : c.getErrorStream());
        if (code >= 400) {
            String msg = text;
            try { msg = new JSONObject(text).getJSONObject("error").getString("message"); } catch (Exception ignored) {}
            // Google retired this model and named the new one: switch to it and try again once.
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("use (?:models\\/)?(gemini[\\w.\\-]+)").matcher(msg);
            if (code == 404 && m.find() && !m.group(1).equals(model)) {
                retired = model;
                replacement = m.group(1);
                return generateOnce(key, replacement, body);
            }
            if (code == 503 || code == 429 || code == 500 || code == 502 || code == 504) throw new BusyException(code + " " + msg);
            throw new Exception(code + " " + msg);
        }
        JSONArray parts = new JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length(); i++) sb.append(parts.getJSONObject(i).optString("text"));
        return sb.toString();
    }

    private synchronized void remember(String role, String text) {
        history.addLast(new String[]{role, text.length() > 600 ? text.substring(0, 600) : text});
        while (history.size() > 12) history.removeFirst();
        if (store != null) {
            JSONArray a = new JSONArray();
            for (String[] t : history) a.put(new JSONArray().put(t[0]).put(t[1]));
            store.edit().putString("history", a.toString()).apply();
        }
    }

    private static JSONObject content(String role, String text) throws Exception {
        return new JSONObject().put("role", role)
                .put("parts", new JSONArray().put(new JSONObject().put("text", text)));
    }

    /** Finds the best Wikipedia article for the question and returns its first sentences. */
    private static String wikipedia(String question) throws Exception {
        String topic = question.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[?!.]", " ")
                .replaceFirst("^\\s*(?:tell me |do you know |can you tell me )?(?:about |who (?:is|was|are|were) |what (?:is|are|was|were) (?:a |an |the )?|where (?:is|are) |define |meaning of |explain )", "")
                .trim();
        if (topic.isEmpty()) return null;
        String search = "https://en.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=1&srsearch="
                + URLEncoder.encode(topic, "UTF-8");
        JSONArray hits = new JSONObject(get(search)).getJSONObject("query").getJSONArray("search");
        if (hits.length() == 0) return null;
        String title = hits.getJSONObject(0).getString("title");
        String summary = "https://en.wikipedia.org/api/rest_v1/page/summary/"
                + URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20");
        String extract = new JSONObject(get(summary)).optString("extract", "").trim();
        if (extract.isEmpty()) return null;
        // keep it short for speaking: first two sentences
        String[] sentences = extract.split("(?<=[.!?])\\s+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sentences.length && i < 2; i++) sb.append(sentences[i]).append(' ');
        return sb.toString().trim();
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        return c;
    }

    static String get(String url) throws Exception {
        HttpURLConnection c = open(url);
        int code = c.getResponseCode();
        if (code >= 400) throw new Exception("HTTP " + code);
        return read(c.getInputStream());
    }

    static String readAll(InputStream in) throws Exception { return read(in); }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = s.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }
}
