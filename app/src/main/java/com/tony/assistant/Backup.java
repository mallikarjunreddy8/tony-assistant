package com.tony.assistant;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Backup AI when Gemini is busy: Groq (free key from console.groq.com), OpenAI-style chat API.
 * The model is picked automatically from the account's model list. Background thread only.
 */
final class Backup {
    private Backup() {}

    private static final String BASE = "https://api.groq.com/openai/v1/";
    private static volatile String model;

    /** prompt = the whole request text; json = ask for a JSON object. */
    static String chat(String key, String system, String prompt, boolean json) throws Exception {
        if (model == null) model = pickModel(key);
        JSONArray messages = new JSONArray();
        if (system != null && !system.isEmpty()) messages.put(new JSONObject().put("role", "system").put("content", system));
        messages.put(new JSONObject().put("role", "user").put("content", prompt));
        JSONObject body = new JSONObject().put("model", model).put("messages", messages).put("temperature", json ? 0.1 : 0.6);
        if (json) body.put("response_format", new JSONObject().put("type", "json_object"));
        HttpURLConnection c = open(BASE + "chat/completions", key);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        String text = Brain.readAll(code < 400 ? c.getInputStream() : c.getErrorStream());
        if (code >= 400) {
            if (code == 404 || code == 400) model = null; // model gone: pick again next time
            throw new Exception("backup " + code + " " + text);
        }
        return new JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content");
    }

    /** A general chat model from the list: prefers big "versatile"/70b-style models, skips speech and guard models. */
    private static String pickModel(String key) throws Exception {
        HttpURLConnection c = open(BASE + "models", key);
        JSONArray data = new JSONObject(Brain.readAll(c.getInputStream())).getJSONArray("data");
        String best = null;
        int bestScore = -1;
        for (int i = 0; i < data.length(); i++) {
            String id = data.getJSONObject(i).optString("id");
            String l = id.toLowerCase();
            if (l.contains("whisper") || l.contains("guard") || l.contains("tts") || l.contains("audio") || l.contains("embed")
                    || l.contains("vision") || l.contains("compound") || l.contains("prompt")) continue;
            int score = 1;
            if (l.contains("versatile") || l.contains("70b") || l.contains("120b")) score += 3;
            if (l.contains("instruct") || l.contains("llama") || l.contains("gpt-oss") || l.contains("qwen")) score += 1;
            if (score > bestScore) { bestScore = score; best = id; }
        }
        if (best == null) throw new Exception("no backup model available");
        return best;
    }

    private static HttpURLConnection open(String url, String key) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Authorization", "Bearer " + key);
        return c;
    }
}
