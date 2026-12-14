package com.visioncraft.waai.engine;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Cloud AI: Google Gemini, Groq, or any OpenAI-compatible server (OpenRouter, Ollama on a PC). */
@SuppressWarnings("unchecked")
public class Ai {
    public static final String GEMINI_DEFAULT = "gemini-3.5-flash-lite";
    public static final String GROQ_DEFAULT = "openai/gpt-oss-120b";
    public static final String GROQ_URL = "https://api.groq.com/openai/v1";
    public static final String GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta";

    public static boolean configured(Map<String, Object> cfg) {
        String p = Json.str(cfg, "aiProvider", "none");
        if (p.equals("none")) return false;
        if (p.equals("openai")) return !Json.str(cfg, "aiBaseUrl", "").isEmpty();
        return !Json.str(cfg, "aiKey", "").trim().isEmpty();
    }
    public static String model(Map<String, Object> cfg) {
        String m = Json.str(cfg, "aiModel", "").trim();
        if (!m.isEmpty()) return m;
        String p = Json.str(cfg, "aiProvider", "gemini");
        return p.equals("groq") ? GROQ_DEFAULT : p.equals("openai") ? "llama3.2" : GEMINI_DEFAULT;
    }

    /** history: list of {role: "user"|"assistant", text}. Returns the reply text. */
    public String chat(Map<String, Object> cfg, String system, List<String[]> history) throws Exception {
        String p = Json.str(cfg, "aiProvider", "gemini"), key = Json.str(cfg, "aiKey", "").trim();
        if (p.equals("gemini")) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("system_instruction", one("parts", Collections.singletonList(one("text", system))));
            List<Object> contents = new ArrayList<>();
            for (String[] h : history) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("role", h[0].equals("user") ? "user" : "model");
                c.put("parts", Collections.singletonList(one("text", h[1])));
                contents.add(c);
            }
            body.put("contents", contents);
            Map<String, Object> gen = new LinkedHashMap<>(); gen.put("temperature", 0.4); gen.put("maxOutputTokens", 700);
            body.put("generationConfig", gen);
            String url = GEMINI_URL + "/models/" + URLEncoder.encode(model(cfg), "UTF-8").replace("%2F", "/") + ":generateContent?key=" + URLEncoder.encode(key, "UTF-8");
            Map<String, Object> r = Json.obj(http("POST", url, Json.stringify(body), null));
            List<Object> cands = Json.list(r, "candidates");
            if (cands.isEmpty()) throw new IOException("Gemini returned no answer" + (r.containsKey("promptFeedback") ? " (blocked)" : ""));
            StringBuilder b = new StringBuilder();
            for (Object part : Json.list(Json.map((Map<String, Object>) cands.get(0), "content"), "parts")) {
                Map<String, Object> pm = (Map<String, Object>) part;
                if (!Json.bool(pm, "thought", false)) b.append(Json.str(pm, "text", ""));
            }
            return b.toString().trim();
        }
        String base = p.equals("groq") ? GROQ_URL : Json.str(cfg, "aiBaseUrl", "").replaceAll("/+$", "");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model(cfg));
        List<Object> msgs = new ArrayList<>();
        msgs.add(two("role", "system", "content", system));
        for (String[] h : history) msgs.add(two("role", h[0].equals("user") ? "user" : "assistant", "content", h[1]));
        body.put("messages", msgs); body.put("temperature", 0.4); body.put("max_tokens", 1200);
        Map<String, Object> r = Json.obj(http("POST", base + "/chat/completions", Json.stringify(body), key.isEmpty() ? null : "Bearer " + key));
        List<Object> ch = Json.list(r, "choices");
        if (ch.isEmpty()) throw new IOException("AI returned no answer");
        String t = Json.str(Json.map((Map<String, Object>) ch.get(0), "message"), "content", "");
        return t.replaceAll("(?s)<think>.*?</think>", "").trim();
    }

    /** Model names the key can use (for the Settings screen). */
    public List<String> models(Map<String, Object> cfg) throws Exception {
        String p = Json.str(cfg, "aiProvider", "gemini"), key = Json.str(cfg, "aiKey", "").trim();
        List<String> out = new ArrayList<>();
        if (p.equals("gemini")) {
            Map<String, Object> r = Json.obj(http("GET", GEMINI_URL + "/models?pageSize=200&key=" + URLEncoder.encode(key, "UTF-8"), null, null));
            for (Object o : Json.list(r, "models")) {
                Map<String, Object> m = (Map<String, Object>) o;
                if (Json.list(m, "supportedGenerationMethods").contains("generateContent")) {
                    String n = Json.str(m, "name", "").replace("models/", "");
                    if (n.startsWith("gemini") && !n.matches(".*(tts|image|audio|live|embedding|vision|robotics|transcribe).*")) out.add(n);
                }
            }
        } else {
            String base = p.equals("groq") ? GROQ_URL : Json.str(cfg, "aiBaseUrl", "").replaceAll("/+$", "");
            Map<String, Object> r = Json.obj(http("GET", base + "/models", null, key.isEmpty() ? null : "Bearer " + key));
            for (Object o : Json.list(r, "data")) {
                String id = Json.str((Map<String, Object>) o, "id", "");
                if (!id.matches(".*(whisper|tts|guard|embed|playai|orpheus).*")) out.add(id);
            }
        }
        Collections.sort(out);
        return out;
    }

    private static Map<String, Object> one(String k, Object v) { Map<String, Object> m = new LinkedHashMap<>(); m.put(k, v); return m; }
    private static Map<String, Object> two(String k, Object v, String k2, Object v2) { Map<String, Object> m = one(k, v); m.put(k2, v2); return m; }

    protected String http(String method, String url, String body, String auth) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(20000); c.setReadTimeout(60000);
        c.setRequestProperty("Content-Type", "application/json");
        if (auth != null) c.setRequestProperty("Authorization", auth);
        if (body != null) { c.setDoOutput(true); try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); } }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = in == null ? "" : Store.readAll(in);
        if (code >= 400) {
            String msg = text;
            try { Map<String, Object> e = Json.obj(text); Object er = e.get("error"); if (er instanceof Map) msg = Json.str((Map<String, Object>) er, "message", text); else if (er != null) msg = String.valueOf(er); } catch (Exception ignored) {}
            if (code == 429) msg = "Free limit reached for now (" + msg + ")";
            throw new IOException("AI error " + code + ": " + (msg.length() > 220 ? msg.substring(0, 220) : msg));
        }
        return text;
    }
}
