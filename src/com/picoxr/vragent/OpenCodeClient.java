package com.picoxr.vragent;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal OpenCode Go client (OpenAI-compatible chat completions with tool
 * calling).
 *
 * Base: https://opencode.ai/inference/go
 * Models: GET /v1/models
 * Chat:   POST /v1/chat/completions (stream=true)
 * Usage:  GET /v1/usage
 */
public final class OpenCodeClient {

    private static final String TAG = "VrAgentApi";
    public static final String BASE = "https://opencode.ai/inference/go";
    public static final String USER_AGENT = "PicoVrAgent/1.3.0";

    public static final class Message {
        public final String role;
        public final String content;
        /** Multimodal content parts (text + image_url), or null. */
        public final JSONArray contentParts;
        /** Serialised JSON array for assistant tool_calls, or null. */
        public final String toolCallsJson;
        /** For role=tool: the matching call id. */
        public final String toolCallId;

        public Message(String role, String content) {
            this(role, content, null, null);
        }

        /** Transient multimodal message (never persisted). */
        public Message(String role, JSONArray contentParts) {
            this.role = role;
            this.content = "";
            this.contentParts = contentParts;
            this.toolCallsJson = null;
            this.toolCallId = null;
        }

        public Message(String role, String content, String toolCallsJson, String toolCallId) {
            this.role = role;
            this.content = content == null ? "" : content;
            this.contentParts = null;
            this.toolCallsJson = toolCallsJson;
            this.toolCallId = toolCallId;
        }

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("role", role);
            if (contentParts != null) {
                o.put("content", contentParts);
            } else {
                o.put("content", content);
            }
            if (toolCallsJson != null && !toolCallsJson.isEmpty()) {
                o.put("tool_calls", new JSONArray(toolCallsJson));
            }
            if (toolCallId != null) {
                o.put("tool_call_id", toolCallId);
            }
            return o;
        }

        public static Message fromJson(JSONObject o) {
            String tc = null;
            JSONArray arr = o.optJSONArray("tool_calls");
            if (arr != null && arr.length() > 0) tc = arr.toString();
            String id = o.has("tool_call_id") ? o.optString("tool_call_id", null) : null;
            return new Message(o.optString("role", "user"),
                    o.optString("content", ""), tc, id);
        }
    }

    public static final class ToolDef {
        public final String name;
        public final String description;
        public final JSONObject parameters;

        public ToolDef(String name, String description, JSONObject parameters) {
            this.name = name;
            this.description = description;
            this.parameters = parameters;
        }
    }

    public static final class ToolCall {
        public String id = "";
        public String name = "";
        public final StringBuilder arguments = new StringBuilder();

        public String args() {
            return arguments.toString();
        }
    }

    /** Cancels an in-flight streaming request. */
    public static final class Cancel {
        private volatile boolean cancelled;
        private volatile HttpURLConnection conn;

        public void cancel() {
            cancelled = true;
            HttpURLConnection c = conn;
            if (c != null) {
                try { c.disconnect(); } catch (Throwable ignored) { }
            }
        }

        public boolean isCancelled() {
            return cancelled;
        }

        private void attach(HttpURLConnection c) {
            conn = c;
            if (cancelled) {
                try { c.disconnect(); } catch (Throwable ignored) { }
            }
        }

        private void detach(HttpURLConnection c) {
            if (conn == c) conn = null;
        }
    }

    public interface Callback {
        void onDelta(String text);
        void onDone(String full, List<ToolCall> toolCalls, Throwable error);
    }

    private OpenCodeClient() { }

    public static void stream(final String apiKey, final String model,
                              final List<Message> messages, final String sessionId,
                              final List<ToolDef> tools, final String reasoningEffort,
                              final Cancel cancel, final Callback callback) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder full = new StringBuilder();
                List<ToolCall> calls = new ArrayList<ToolCall>();
                Throwable error = null;
                HttpURLConnection conn = null;
                try {
                    JSONArray arr = new JSONArray();
                    for (Message m : messages) arr.put(m.toJson());
                    JSONObject body = new JSONObject();
                    body.put("model", model);
                    body.put("messages", arr);
                    body.put("stream", true);
                    body.put("temperature", 0.7);
                    if (reasoningEffort != null && !reasoningEffort.isEmpty()
                            && !"default".equals(reasoningEffort)) {
                        body.put("reasoning_effort", reasoningEffort);
                        Log.i(TAG, "reasoning_effort=" + reasoningEffort
                                + " model=" + model);
                    }
                    if (tools != null && !tools.isEmpty()) {
                        JSONArray ta = new JSONArray();
                        for (ToolDef t : tools) {
                            JSONObject f = new JSONObject();
                            f.put("name", t.name);
                            f.put("description", t.description);
                            f.put("parameters", t.parameters);
                            JSONObject o = new JSONObject();
                            o.put("type", "function");
                            o.put("function", f);
                            ta.put(o);
                        }
                        body.put("tools", ta);
                        body.put("tool_choice", "auto");
                    }

                    conn = (HttpURLConnection) new URL(BASE + "/v1/chat/completions").openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(30000);
                    conn.setReadTimeout(180000);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setRequestProperty("Accept", "text/event-stream");
                    conn.setRequestProperty("User-Agent", USER_AGENT);
                    conn.setRequestProperty("x-opencode-session", sessionId);
                    if (cancel != null) cancel.attach(conn);

                    byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                    conn.setFixedLengthStreamingMode(data.length);
                    OutputStream os = conn.getOutputStream();
                    os.write(data);
                    os.flush();
                    os.close();

                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        String err = readAll(conn.getErrorStream());
                        throw new IllegalStateException("HTTP " + code + ": " + err);
                    }
                    InputStream in = conn.getInputStream();
                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8));
                    Map<Integer, ToolCall> callMap = new HashMap<Integer, ToolCall>();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (cancel != null && cancel.isCancelled()) break;
                        if (!line.startsWith("data:")) continue;
                        String payload = line.substring(5).trim();
                        if (payload.isEmpty()) continue;
                        if ("[DONE]".equals(payload)) break;
                        try {
                            JSONObject obj = new JSONObject(payload);
                            if (obj.has("error")) {
                                throw new IllegalStateException(obj.getJSONObject("error")
                                        .optString("message", obj.toString()));
                            }
                            JSONArray choices = obj.optJSONArray("choices");
                            if (choices == null || choices.length() == 0) continue;
                            JSONObject choice = choices.getJSONObject(0);
                            JSONObject delta = choice.optJSONObject("delta");
                            if (delta == null) continue;

                            String piece = delta.optString("content", "");
                            if (!piece.isEmpty()) {
                                full.append(piece);
                                callback.onDelta(piece);
                            }
                            JSONArray tcs = delta.optJSONArray("tool_calls");
                            if (tcs != null) {
                                for (int i = 0; i < tcs.length(); i++) {
                                    JSONObject tc = tcs.getJSONObject(i);
                                    int idx = tc.optInt("index", 0);
                                    ToolCall call = callMap.get(idx);
                                    if (call == null) {
                                        call = new ToolCall();
                                        callMap.put(idx, call);
                                    }
                                    String id = tc.optString("id", "");
                                    if (!id.isEmpty()) call.id = id;
                                    JSONObject fn = tc.optJSONObject("function");
                                    if (fn != null) {
                                        String n = fn.optString("name", "");
                                        if (!n.isEmpty()) call.name = n;
                                        String a = fn.optString("arguments", "");
                                        if (!a.isEmpty()) call.arguments.append(a);
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "bad SSE line: " + payload, t);
                        }
                    }
                    for (Integer k : callMap.keySet()) {
                        ToolCall c = callMap.get(k);
                        if (c != null) calls.add(c);
                    }
                } catch (Throwable t) {
                    error = t;
                    Log.e(TAG, "stream failed", t);
                } finally {
                    if (cancel != null) cancel.detach(conn);
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Throwable ignored) { }
                    }
                    callback.onDone(full.toString(), calls, error);
                }
            }
        }, "VrAgentApi").start();
    }

    public static List<String> fetchModels(String apiKey) {
        List<String> out = new ArrayList<String>();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BASE + "/v1/models").openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code + ": "
                        + readAll(conn.getErrorStream()));
            }
            String text = readAll(conn.getInputStream());
            JSONObject obj = new JSONObject(text);
            JSONArray arr = obj.optJSONArray("data");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject m = arr.getJSONObject(i);
                    String id = m.optString("id", "");
                    if (!id.isEmpty()) out.add(id);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "fetchModels failed", t);
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) { }
            }
        }
        return out;
    }

    public static String fetchUsage(String apiKey) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BASE + "/v1/usage").openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return "HTTP " + code + ": " + readAll(conn.getErrorStream());
            }
            return readAll(conn.getInputStream());
        } catch (Throwable t) {
            return "usage failed: " + t;
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Throwable ignored) { }
            }
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
