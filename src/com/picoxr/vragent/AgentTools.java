package com.picoxr.vragent;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.util.Base64;
import android.util.Log;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tool definitions and execution for the agent.
 *
 * <p>SAFE tools run immediately. DESTRUCTIVE tools must be confirmed by the
 * user in the UI before {@link #execute} is called.</p>
 */
public final class AgentTools {

    private static final String TAG = "VrAgentTools";
    private static final int MAX_APPS = 120;
    /** In-memory image from read_screen, consumed by the UI (never persisted). */
    private static volatile String sPendingImage;

    private AgentTools() { }

    /** Returns and clears the base64 image captured by read_screen. */
    public static String consumePendingImage() {
        String s = sPendingImage;
        sPendingImage = null;
        return s;
    }

    /** Used by skill tools that produce an image (e.g. app_screen). */
    static void setPendingImage(String base64) {
        sPendingImage = base64;
    }

    public static boolean isDestructive(Context ctx, String name) {
        if ("run_command".equals(name)) {
            return ctx == null || SettingsStore.commandConfirm(ctx);
        }
        if (SkillManager.isDestructive(name)) return true;
        return "uninstall_app".equals(name)
                || "clear_app_data".equals(name)
                || "reboot".equals(name)
                || "shutdown".equals(name)
                || "write_setting".equals(name)
                || "delete_file".equals(name);
    }

    /** Legacy overload (no settings context): run_command is treated as confirmed. */
    public static boolean isDestructive(String name) {
        return isDestructive(null, name);
    }

    public static String describe(String name, JSONObject args) {
        if (SkillManager.hasTool(name)) return SkillManager.describe(name, args);
        String app = args == null ? "" : args.optString("app", args.optString("package", ""));
        if ("uninstall_app".equals(name)) return "卸载应用：" + app;
        if ("clear_app_data".equals(name)) return "清除应用数据：" + app;
        if ("reboot".equals(name)) return "重启设备";
        if ("shutdown".equals(name)) return "关机";
        if ("write_setting".equals(name)) {
            return "修改系统设置：" + args.optString("namespace")
                    + "/" + args.optString("key") + " = " + args.optString("value");
        }
        if ("delete_file".equals(name)) return "删除文件：" + args.optString("path");
        if ("run_command".equals(name)) {
            return "执行命令：" + (args == null ? "" : args.optString("command"));
        }
        return name + " " + (args == null ? "" : args.toString());
    }

    public static List<OpenCodeClient.ToolDef> definitions(Context ctx) {
        List<OpenCodeClient.ToolDef> out = new ArrayList<OpenCodeClient.ToolDef>();

        out.add(new OpenCodeClient.ToolDef("list_apps",
                "List launchable apps on the headset (label | package).",
                schema(new JSONObject(), new String[]{})));

        JSONObject appArg = props("app", "App name (Chinese or English) or Android package name");
        out.add(new OpenCodeClient.ToolDef("open_app",
                "Open/launch an app by name or package. For '设置' on this headset "
                        + "prefer com.picovr.settings over com.android.settings.",
                schema(appArg, new String[]{"app"})));
        out.add(new OpenCodeClient.ToolDef("close_app",
                "Force-stop/close an app by name or package (normal control).",
                schema(appArg, new String[]{"app"})));

        JSONObject mediaArg = props("action",
                "One of: play_pause, play, pause, next, previous, stop");
        out.add(new OpenCodeClient.ToolDef("media_control",
                "Control the current media playback (play/pause/next/previous/stop).",
                schema(mediaArg, new String[]{"action"})));

        JSONObject volProps = props("action", "One of: up, down, set, mute, unmute");
        try { volProps.put("level", prop("integer", "Volume level 0-100 (for action=set)")); }
        catch (Throwable ignored) { }
        out.add(new OpenCodeClient.ToolDef("volume",
                "Change media volume, or read it with action=up/down/set.",
                schema(volProps, new String[]{"action"})));

        JSONObject urlArg = props("url", "http(s) URL");
        out.add(new OpenCodeClient.ToolDef("open_url",
                "Open a URL in the headset browser.",
                schema(urlArg, new String[]{"url"})));

        JSONObject queryArg = props("query", "Search query");
        out.add(new OpenCodeClient.ToolDef("web_search",
                "Search the web now and return the top results (title, URL, snippet) as text. "
                        + "Use fetch_url to read a result in detail.",
                schema(queryArg, new String[]{"query"})));

        JSONObject fetchArg = props("url", "http(s) URL to read");
        out.add(new OpenCodeClient.ToolDef("fetch_url",
                "Fetch a web page and return its readable text (first ~4000 chars).",
                schema(fetchArg, new String[]{"url"})));

        out.add(new OpenCodeClient.ToolDef("current_app",
                "Show which app/window is currently in front.",
                schema(new JSONObject(), new String[]{})));

        out.add(new OpenCodeClient.ToolDef("get_time",
                "Current date, time and timezone.",
                schema(new JSONObject(), new String[]{})));

        out.add(new OpenCodeClient.ToolDef("get_battery",
                "Battery level and charging state.",
                schema(new JSONObject(), new String[]{})));

        out.add(new OpenCodeClient.ToolDef("screenshot",
                "Save a screenshot to a file for the user (you cannot see it), using the same "
                        + "system screenshot engine as the headset screenshot button "
                        + "(monocular wide-angle 1920x1920 JPEG in Pictures/Screenshots). "
                        + "Use read_screen if you need to read what is on screen.",
                schema(new JSONObject(), new String[]{})));

        out.add(new OpenCodeClient.ToolDef("read_screen",
                "Look at the current screen: uses the system screenshot engine "
                        + "(monocular wide-angle 1920x1920), attaches a downscaled temporary image "
                        + "to the model and deletes the temp file immediately after capture.",
                schema(new JSONObject(), new String[]{})));

        JSONObject cmdProps = props("command", "Shell command to execute");
        try {
            cmdProps.put("root", prop("boolean",
                    "Use root shell (su -c), default true. Set false for /system/bin/sh."));
            cmdProps.put("timeout", prop("integer",
                    "Timeout in milliseconds, default 15000, min 1000, max 120000"));
        } catch (Throwable ignored) { }
        out.add(new OpenCodeClient.ToolDef("run_command",
                "Execute a shell command on the headset and return its stdout/stderr. "
                        + "Uses root shell (su -c) by default. If 'confirm before running commands' "
                        + "is enabled in Settings, the user must confirm before execution.",
                schema(cmdProps, new String[]{"command"})));

        JSONObject winProps = props("action", "left, right, up, down or center");
        try {
            winProps.put("app", prop("string",
                    "Target package (default: the agent panel com.picoxr.vragent)"));
            winProps.put("step", prop("number", "Movement step, default 0.06"));
        } catch (Throwable ignored) { }
        out.add(new OpenCodeClient.ToolDef("window_control",
                "Move an overlay window/panel in VR space (left/right/up/down/center).",
                schema(winProps, new String[]{"action"})));

        JSONObject imeTextArg = props("text",
                "Text to insert (UTF-8/Chinese supported). Tap the target field first.");
        out.add(new OpenCodeClient.ToolDef("ime_text",
                "Insert text into the currently focused input field via the system iFlytek IME. "
                        + "Tap the field first; submit with app_input action=key keycode=66.",
                schema(imeTextArg, new String[]{"text"})));

        // ---- destructive (require confirmation) ----
        out.add(new OpenCodeClient.ToolDef("uninstall_app",
                "DESTRUCTIVE: uninstall an app. The user must confirm.",
                schema(props("app", "App name or package"), new String[]{"app"})));

        out.add(new OpenCodeClient.ToolDef("clear_app_data",
                "DESTRUCTIVE: clear all data of an app. The user must confirm.",
                schema(props("app", "App name or package"), new String[]{"app"})));

        JSONObject rebootProps = props("mode", "system (default), recovery or bootloader");
        out.add(new OpenCodeClient.ToolDef("reboot",
                "DESTRUCTIVE: reboot the headset. The user must confirm.",
                schema(rebootProps, new String[]{})));

        out.add(new OpenCodeClient.ToolDef("shutdown",
                "DESTRUCTIVE: power off the headset. The user must confirm.",
                schema(new JSONObject(), new String[]{})));

        JSONObject setProps = props("namespace", "system, secure or global");
        try {
            setProps.put("key", prop("string", "Setting key"));
            setProps.put("value", prop("string", "New value"));
        } catch (Throwable ignored) { }
        out.add(new OpenCodeClient.ToolDef("write_setting",
                "DESTRUCTIVE: write an Android settings entry. The user must confirm.",
                schema(setProps, new String[]{"namespace", "key", "value"})));

        out.add(new OpenCodeClient.ToolDef("delete_file",
                "DESTRUCTIVE: delete a file or directory under /sdcard. The user must confirm.",
                schema(props("path", "Absolute path"), new String[]{"path"})));

        out.addAll(SkillManager.definitions(ctx));
        return out;
    }

    /** Internal control tool; always available, even when companion tools are off. */
    public static OpenCodeClient.ToolDef companionDefinition() {
        JSONObject p = props("action",
                "One of: enter, exit, pause, resume, mute, unmute");
        try {
            p.put("seconds", prop("integer",
                    "For action=mute: temporary mute duration in seconds; 0/omitted = until unmuted"));
        } catch (Throwable ignored) { }
        return new OpenCodeClient.ToolDef("companion_control",
                "Control companion mode from natural language. Use it when the user asks you "
                        + "to accompany them (play a game, watch a show, chat together), to stop/pause, "
                        + "or to mute/unmute proactive comments. Do not wait for exact fixed phrases. "
                        + "For a new companion session, open the requested app first, then call action=enter.",
                schema(p, new String[]{"action"}));
    }

    public static String execute(Context ctx, String name, JSONObject args) {
        args = args == null ? new JSONObject() : args;
        try {
            if ("list_apps".equals(name)) return listApps(ctx);
            if ("open_app".equals(name)) return openApp(ctx, args.optString("app"));
            if ("close_app".equals(name)) return closeApp(ctx, args.optString("app"));
            if ("media_control".equals(name)) return mediaControl(ctx, args.optString("action"));
            if ("volume".equals(name)) return volume(ctx, args);
            if ("open_url".equals(name)) return openUrl(ctx, args.optString("url"));
            if ("web_search".equals(name)) return webSearch(args.optString("query"));
            if ("fetch_url".equals(name)) return fetchUrl(args.optString("url"));
            if ("current_app".equals(name)) return currentApp();
            if ("get_time".equals(name)) return getTime();
            if ("get_battery".equals(name)) return getBattery(ctx);
            if ("screenshot".equals(name)) return screenshot(ctx);
            if ("read_screen".equals(name)) return readScreen(ctx);
            if ("run_command".equals(name)) return runCommand(args);
            if ("window_control".equals(name)) return windowControl(ctx, args);
            if ("ime_text".equals(name)) return imeText(ctx, args.optString("text"));
            if ("companion_control".equals(name)) return companionControl(args);

            if ("uninstall_app".equals(name)) return uninstallApp(ctx, args.optString("app"));
            if ("clear_app_data".equals(name)) return clearAppData(ctx, args.optString("app"));
            if ("reboot".equals(name)) return reboot(args.optString("mode", "system"));
            if ("shutdown".equals(name)) return su("reboot -p", 5000);
            if ("write_setting".equals(name)) {
                return writeSetting(args.optString("namespace"),
                        args.optString("key"), args.optString("value"));
            }
            if ("delete_file".equals(name)) return deleteFile(args.optString("path"));

            String skill = SkillManager.execute(ctx, name, args);
            if (skill != null) return skill;

            return "ERROR: unknown tool " + name;
        } catch (Throwable t) {
            Log.e(TAG, "tool " + name + " failed", t);
            return "ERROR: " + t;
        }
    }

    // ---------------- SAFE tools ----------------

    private static String companionControl(JSONObject args) {
        String action = args.optString("action", "").trim().toLowerCase();
        int seconds = args.optInt("seconds", 0);
        AgentOverlay overlay = AgentOverlay.get();
        if (overlay == null) return "ERROR: agent UI not ready";
        return overlay.requestCompanionAction(action, seconds);
    }

    private static String listApps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        final List<String[]> rows = new ArrayList<String[]>();
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            String label = ri.loadLabel(pm).toString();
            if ("com.picovr.settings".equals(pkg)) label = "设置 (PICO)";
            else if ("com.android.settings".equals(pkg)) label = "设置 (Android 原生)";
            rows.add(new String[]{label, pkg});
        }
        Collections.sort(rows, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) {
                return a[0].compareToIgnoreCase(b[0]);
            }
        });
        StringBuilder sb = new StringBuilder();
        int n = Math.min(rows.size(), MAX_APPS);
        for (int k = 0; k < n; k++) {
            sb.append(rows.get(k)[0]).append(" | ").append(rows.get(k)[1]).append('\n');
        }
        if (rows.size() > n) sb.append("... (").append(rows.size() - n).append(" more)");
        return sb.toString();
    }

    private static String openApp(Context ctx, String query) {
        String pkg = resolvePackage(ctx, query);
        if (pkg == null) return "ERROR: app not found: " + query + "\n" + suggest(ctx, query);
        if (isAppOpen(ctx, pkg)) {
            return "OK: " + pkg + Lang.t(ctx,
                    " 已经在运行/窗口可见，未重复启动",
                    " already running/visible; not relaunched");
        }
        PackageManager pm = ctx.getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) return "ERROR: " + pkg + " has no launchable activity";
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(launch);
        return "OK: opened " + pkg;
    }

    /** True when the app is already foreground or has a visible 2D/VR window. */
    private static boolean isAppOpen(Context ctx, String pkg) {
        try {
            String current = currentApp();
            if (current != null && current.contains(pkg)) return true;
            String windows = su("dumpsys window windows 2>/dev/null | grep -m1 '"
                    + pkg + "'", 5000);
            if (windows != null && !windows.trim().isEmpty()) return true;
            return open2DWindows().contains(pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Packages with an open PICO 2D virtual display (NS_APP[pkg]). */
    private static List<String> open2DWindows() {
        List<String> out = new ArrayList<String>();
        try {
            String dump = su("dumpsys display 2>/dev/null", 8000);
            if (dump == null) return out;
            int idx = 0;
            while ((idx = dump.indexOf("NS_APP[", idx)) >= 0) {
                int end = dump.indexOf(']', idx);
                if (end < 0) break;
                String pkg = dump.substring(idx + 7, end);
                if (!pkg.isEmpty() && !out.contains(pkg)) out.add(pkg);
                idx = end + 1;
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private static volatile String sForegroundHint;
    private static volatile long sForegroundAt;

    /** Compact foreground/visible-window hint for the model (cached ~3s). */
    public static String foregroundHint(Context ctx) {
        long now = System.currentTimeMillis();
        String cached = sForegroundHint;
        if (cached != null && now - sForegroundAt < 3000) return cached;
        try {
            String act = su("dumpsys activity activities 2>/dev/null | grep -m1 -E "
                    + "'mResumedActivity|topResumedActivity'", 6000);
            String win = currentApp();
            List<String> twoD = open2DWindows();
            StringBuilder sb = new StringBuilder();
            if (act != null && !act.trim().isEmpty()) sb.append(act.trim());
            if (win != null && !win.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(" | ");
                sb.append(win.trim());
            }
            if (!twoD.isEmpty()) {
                sb.append(" | visible2D=");
                for (int i = 0; i < twoD.size() && i < 8; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(twoD.get(i));
                }
            }
            String hint = sb.length() == 0 ? "unknown" : sb.toString();
            if (hint.length() > 600) hint = hint.substring(0, 600);
            sForegroundHint = hint;
            sForegroundAt = now;
            return hint;
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static String closeApp(Context ctx, String query) {
        String pkg = resolvePackage(ctx, query);
        if (pkg == null) return "ERROR: app not found: " + query;
        if (pkg.equals(ctx.getPackageName())) return "ERROR: refusing to close myself";
        return su("am force-stop " + pkg, 8000) + "\nclosed " + pkg;
    }

    private static String mediaControl(Context ctx, String action) {
        int code;
        if ("play_pause".equals(action)) code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        else if ("play".equals(action)) code = KeyEvent.KEYCODE_MEDIA_PLAY;
        else if ("pause".equals(action)) code = KeyEvent.KEYCODE_MEDIA_PAUSE;
        else if ("next".equals(action)) code = KeyEvent.KEYCODE_MEDIA_NEXT;
        else if ("previous".equals(action)) code = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        else if ("stop".equals(action)) code = KeyEvent.KEYCODE_MEDIA_STOP;
        else return "ERROR: unknown action " + action;
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "ERROR: no AudioManager";
        long now = android.os.SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now,
                KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now,
                KeyEvent.ACTION_UP, code, 0));
        return "OK: media " + action;
    }

    private static String volume(Context ctx, JSONObject args) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return "ERROR: no AudioManager";
        String action = args.optString("action", "");
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if ("up".equals(action)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
        else if ("down".equals(action)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
        else if ("mute".equals(action)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
        else if ("unmute".equals(action)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
        else if ("set".equals(action)) {
            int level = Math.max(0, Math.min(100, args.optInt("level", 50)));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, level * max / 100,
                    AudioManager.FLAG_SHOW_UI);
        } else return "ERROR: unknown action " + action;
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        return "OK: volume " + (max == 0 ? 0 : cur * 100 / max) + "%";
    }

    private static String openUrl(Context ctx, String url) {
        if (url == null || url.isEmpty()) return "ERROR: empty url";
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(i);
            return "OK: opened " + url;
        } catch (Throwable t) {
            return "ERROR: no app can open URLs (" + t + ")";
        }
    }

    /**
     * Real web search: fetch the HTML result page and return titles/URLs/
     * snippets as text, so the model can answer with current information.
     * DuckDuckGo first, Bing as fallback.
     */
    private static String webSearch(String query) {
        if (query == null || query.trim().isEmpty()) return "ERROR: empty query";
        String q = query.trim();
        String out = searchBingRss(q);
        if (out == null) out = searchDuckDuckGo(q);
        if (out == null) out = searchBing(q);
        if (out == null) return "ERROR: web search failed (network blocked?)";
        return out;
    }

    /** Bing RSS is much more stable than scraping the HTML result page. */
    private static String searchBingRss(String query) {
        try {
            String url = "https://www.bing.com/search?q="
                    + URLEncoder.encode(query, "UTF-8") + "&format=rss";
            String xml = httpGet(url);
            if (xml == null) return null;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "(?s)<item>(.*?)</item>").matcher(xml);
            StringBuilder sb = new StringBuilder("Search results for: " + query + "\n");
            int n = 0;
            while (m.find() && n < 6) {
                String block = m.group(1);
                String title = xmlTag(block, "title");
                String link = xmlTag(block, "link");
                String desc = xmlTag(block, "description");
                String date = xmlTag(block, "pubDate");
                if (title.isEmpty() || link.isEmpty()) continue;
                n++;
                sb.append(n).append(". ").append(title).append('\n')
                        .append(link).append('\n');
                if (!desc.isEmpty()) sb.append(desc).append('\n');
                if (!date.isEmpty()) sb.append(date).append('\n');
                sb.append('\n');
            }
            return n == 0 ? null : sb.toString().trim();
        } catch (Throwable t) {
            Log.w(TAG, "bing rss failed", t);
            return null;
        }
    }

    private static String xmlTag(String block, String tag) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?s)<" + tag + ">(.*?)</" + tag + ">").matcher(block);
        if (!m.find()) return "";
        return unescapeXml(m.group(1));
    }

    private static String unescapeXml(String s) {
        String r = s.replaceAll("(?s)<[^>]+>", " ");
        return r.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&#39;", "'").replace("&amp;", "&")
                .replaceAll("\\s+", " ").trim();
    }

    private static String searchDuckDuckGo(String query) {
        try {
            String url = "https://html.duckduckgo.com/html/?q="
                    + URLEncoder.encode(query, "UTF-8");
            String html = httpGet(url);
            if (html == null) return null;
            java.util.regex.Pattern block = java.util.regex.Pattern.compile(
                    "(?s)class=\"result__body\".*?class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?</h2>\\s*(?:<a class=\"result__snippet\"[^>]*>)?(.*?)(?:</a>|</div>)");
            java.util.regex.Matcher m = block.matcher(html);
            StringBuilder sb = new StringBuilder("Search results for: " + query + "\n");
            int n = 0;
            while (m.find() && n < 6) {
                String href = decodeDdgHref(m.group(1));
                String title = stripHtml(m.group(2));
                String snippet = stripHtml(m.group(3));
                if (title.isEmpty() || href.isEmpty()) continue;
                n++;
                sb.append(n).append(". ").append(title).append('\n')
                        .append(href).append('\n');
                if (!snippet.isEmpty()) sb.append(snippet).append('\n');
                sb.append('\n');
            }
            return n == 0 ? null : sb.toString().trim();
        } catch (Throwable t) {
            Log.w(TAG, "ddg search failed", t);
            return null;
        }
    }

    private static String searchBing(String query) {
        try {
            String url = "https://www.bing.com/search?q="
                    + URLEncoder.encode(query, "UTF-8") + "&setlang=zh-cn";
            String html = httpGet(url);
            if (html == null) return null;
            java.util.regex.Pattern block = java.util.regex.Pattern.compile(
                    "(?s)<li class=\"b_algo\".*?<h2[^>]*>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?(?:<p[^>]*>(.*?)</p>)?.*?</li>");
            java.util.regex.Matcher m = block.matcher(html);
            StringBuilder sb = new StringBuilder("Search results for: " + query + "\n");
            int n = 0;
            while (m.find() && n < 6) {
                String href = m.group(1);
                String title = stripHtml(m.group(2));
                String snippet = stripHtml(m.group(3));
                if (title.isEmpty() || href.isEmpty()) continue;
                n++;
                sb.append(n).append(". ").append(title).append('\n')
                        .append(href).append('\n');
                if (!snippet.isEmpty()) sb.append(snippet).append('\n');
                sb.append('\n');
            }
            return n == 0 ? null : sb.toString().trim();
        } catch (Throwable t) {
            Log.w(TAG, "bing search failed", t);
            return null;
        }
    }

    private static String httpGet(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/122.0 Safari/537.36");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 800000) {
                bos.write(buf, 0, n);
                total += n;
            }
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    private static String decodeDdgHref(String href) {
        try {
            String h = href;
            int i = h.indexOf("uddg=");
            if (i >= 0) {
                String enc = h.substring(i + 5);
                int amp = enc.indexOf('&');
                if (amp >= 0) enc = enc.substring(0, amp);
                h = java.net.URLDecoder.decode(enc, "UTF-8");
            }
            if (h.startsWith("//")) h = "https:" + h;
            return h;
        } catch (Throwable t) {
            return href;
        }
    }

    private static String stripHtml(String s) {
        if (s == null) return "";
        String r = s.replaceAll("(?s)<[^>]+>", " ");
        r = r.replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&hellip;", "…").replace("&#x27;", "'");
        return r.replaceAll("\\s+", " ").trim();
    }

    private static String fetchUrl(String url) {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            return "ERROR: only http(s) URLs";
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            InputStream in = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
            if (in == null) return "ERROR: HTTP " + code;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 600000) {
                bos.write(buf, 0, n);
                total += n;
            }
            in.close();
            String html = new String(bos.toByteArray(), "UTF-8");
            String text = htmlToText(html);
            if (text.length() > 4000) text = text.substring(0, 4000) + "\n...(truncated)";
            return text;
        } catch (Throwable t) {
            return "ERROR: fetch failed: " + t;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    private static String currentApp() {
        String out = su("dumpsys window | grep -m1 -E 'mCurrentFocus|mFocusedApp'", 8000);
        if (out == null || out.trim().isEmpty()) {
            out = su("dumpsys activity activities | grep -m1 mResumedActivity", 8000);
        }
        return out == null || out.trim().isEmpty() ? "unknown" : out.trim();
    }

    private static String getTime() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", Locale.getDefault());
        return f.format(new Date()) + "  (" + java.util.TimeZone.getDefault().getID() + ")";
    }

    private static String getBattery(Context ctx) {
        try {
            Intent i = ctx.registerReceiver(null, new android.content.IntentFilter(
                    Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return "unknown";
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int pct = scale > 0 ? level * 100 / scale : level;
            String st = status == BatteryManager.BATTERY_STATUS_CHARGING ? "charging"
                    : status == BatteryManager.BATTERY_STATUS_FULL ? "full"
                    : status == BatteryManager.BATTERY_STATUS_DISCHARGING ? "discharging" : "idle";
            return pct + "% (" + st + ")";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static String screenshot(Context ctx) {
        // Same path as the headset's system screenshot button: system capture
        // service saves a monocular right-eye wide-angle 1920x1920 JPEG into
        // Pictures/Screenshots with toast and shutter sound.
        String path = SystemScreenshot.captureDefault(ctx);
        if (path == null) {
            return "ERROR: system screenshot failed (is screen capture busy/protected?)";
        }
        return "OK: " + path;
    }

    /**
     * Capture the screen into memory as a downscaled JPEG and delete the temp
     * file immediately. Uses the system screenshot engine (monocular wide-angle
     * 1920x1920) instead of raw screencap (which returns a side-by-side stereo
     * eye buffer). The image is handed to the model on the next request.
     */
    private static String readScreen(Context ctx) {
        byte[] jpeg = captureScreenJpeg(ctx, 1280, 80);
        if (jpeg == null || jpeg.length == 0) return "ERROR: screenshot failed";
        sPendingImage = Base64.encodeToString(jpeg, Base64.NO_WRAP);
        return "OK: screenshot captured (" + (jpeg.length / 1024)
                + " KB, system monocular wide-angle), attached to the next message; "
                + "temp file deleted.";
    }

    private static byte[] captureScreenJpeg(Context ctx, int maxWidth, int quality) {
        java.io.File dir = ctx.getExternalFilesDir(null);
        if (dir == null) dir = ctx.getCacheDir();
        java.io.File f = new java.io.File(dir,
                "screen-" + System.currentTimeMillis() + ".jpg");
        Bitmap bmp = null;
        Bitmap scaled = null;
        try {
            String got = SystemScreenshot.captureToFile(ctx, f, true);
            if (got == null || !f.exists()) {
                Log.w(TAG, "system screenshot failed, falling back to screencap");
                return captureLegacyScreenJpeg(ctx, maxWidth, quality);
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            bmp = BitmapFactory.decodeFile(got, opts);
            if (bmp == null) return captureLegacyScreenJpeg(ctx, maxWidth, quality);
            int w = Math.min(maxWidth, bmp.getWidth());
            int h = bmp.getHeight() * w / bmp.getWidth();
            scaled = Bitmap.createScaledBitmap(bmp, w, h, true);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            Log.e(TAG, "captureScreenJpeg failed", t);
            return null;
        } finally {
            if (scaled != null) scaled.recycle();
            if (bmp != null && bmp != scaled) bmp.recycle();
            try { f.delete(); } catch (Throwable ignored) { }
        }
    }

    /** Fallback for when the system screenshot service is unavailable. */
    private static byte[] captureLegacyScreenJpeg(Context ctx, int maxWidth, int quality) {
        java.io.File f = new java.io.File(ctx.getCacheDir(),
                "screen-" + System.currentTimeMillis() + ".png");
        Bitmap bmp = null;
        Bitmap scaled = null;
        try {
            su("screencap -p " + quote(f.getAbsolutePath()), 10000);
            if (!f.exists()) return null;
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), probe);
            if (probe.outWidth <= 0) return null;
            int sample = 1;
            while (probe.outWidth / sample > maxWidth * 2) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (bmp == null) return null;
            Bitmap src = bmp;
            if (bmp.getWidth() >= bmp.getHeight() * 1.8) {
                int side = bmp.getHeight();
                src = Bitmap.createBitmap(bmp, bmp.getWidth() - side, 0, side, side);
            }
            int w = Math.min(maxWidth, src.getWidth());
            int h = src.getHeight() * w / src.getWidth();
            scaled = Bitmap.createScaledBitmap(src, w, h, true);
            if (src != bmp && src != scaled) src.recycle();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            Log.e(TAG, "captureLegacyScreenJpeg failed", t);
            return null;
        } finally {
            if (scaled != null) scaled.recycle();
            if (bmp != null && bmp != scaled) bmp.recycle();
            try { f.delete(); } catch (Throwable ignored) { }
        }
    }

    private static final int CMD_OUTPUT_LIMIT = 8000;

    private static String runCommand(JSONObject args) {
        String cmd = args.optString("command", "");
        if (cmd == null || cmd.trim().isEmpty()) return "ERROR: command is empty";
        boolean root = args.optBoolean("root", true);
        int timeout = args.optInt("timeout", 15000);
        if (timeout < 1000) timeout = 1000;
        if (timeout > 120000) timeout = 120000;
        String out = root ? su(cmd, timeout) : sh(cmd, timeout);
        if (out == null) out = "";
        if (out.length() > CMD_OUTPUT_LIMIT) {
            out = out.substring(0, CMD_OUTPUT_LIMIT) + "\n...(truncated)";
        }
        return out.isEmpty() ? "OK" : out;
    }

    private static String windowControl(Context ctx, JSONObject args) {
        String action = args.optString("action", "");
        float step = (float) args.optDouble("step", 0.06);
        float dx = 0, dy = 0;
        boolean center = false;
        if ("left".equals(action)) dx = -step;
        else if ("right".equals(action)) dx = step;
        else if ("up".equals(action)) dy = step;
        else if ("down".equals(action)) dy = -step;
        else if ("center".equals(action)) center = true;
        else return "ERROR: unknown action " + action;
        Intent i = new Intent("com.picoxr.winbridge.CMD");
        i.putExtra("pkg", args.optString("app", "com.picoxr.vragent"));
        i.putExtra("dx", dx);
        i.putExtra("dy", dy);
        i.putExtra("center", center);
        ctx.sendBroadcast(i);
        return "OK: window " + action;
    }

    private static String imeText(Context ctx, String text) {
        if (text == null || text.isEmpty()) return "ERROR: text is empty";
        Intent i = new Intent(ImeVoiceBridge.ACTION_COMMIT);
        i.setPackage("com.iflytek.inputmethod.pico");
        i.putExtra("text", text);
        ctx.sendBroadcast(i);
        return "OK: sent to IME (tap the target field first)";
    }

    // ---------------- DESTRUCTIVE tools ----------------

    private static String uninstallApp(Context ctx, String query) {
        String pkg = resolvePackage(ctx, query);
        if (pkg == null) return "ERROR: app not found: " + query;
        if (pkg.equals(ctx.getPackageName())) return "ERROR: refusing to uninstall myself";
        return su("pm uninstall --user 0 " + pkg, 60000);
    }

    private static String clearAppData(Context ctx, String query) {
        String pkg = resolvePackage(ctx, query);
        if (pkg == null) return "ERROR: app not found: " + query;
        if (pkg.equals(ctx.getPackageName())) return "ERROR: refusing to clear my own data";
        return su("pm clear " + pkg, 30000);
    }

    private static String reboot(String mode) {
        String arg = "reboot";
        if ("recovery".equals(mode)) arg = "reboot recovery";
        else if ("bootloader".equals(mode)) arg = "reboot bootloader";
        su(arg, 3000);
        return "OK: reboot requested";
    }

    private static String writeSetting(String ns, String key, String value) {
        if (!"system".equals(ns) && !"secure".equals(ns) && !"global".equals(ns)) {
            return "ERROR: namespace must be system/secure/global";
        }
        if (key == null || key.isEmpty()) return "ERROR: empty key";
        return su("settings put " + ns + " " + key + " " + quote(value), 10000);
    }

    private static String deleteFile(String path) {
        if (path == null || path.isEmpty() || "/".equals(path)) return "ERROR: invalid path";
        if (!path.startsWith("/sdcard/") && !path.startsWith("/storage/")
                && !path.startsWith("/data/local/tmp/")) {
            return "ERROR: only /sdcard, /storage and /data/local/tmp are allowed";
        }
        return su("rm -rf -- " + quote(path), 15000);
    }

    // ---------------- helpers ----------------

    static String resolvePackage(Context ctx, String query) {
        if (query == null) return null;
        String q = query.trim();
        if (q.isEmpty()) return null;
        PackageManager pm = ctx.getPackageManager();
        if (q.contains(".")) {
            try {
                pm.getPackageInfo(q, 0);
                return q;
            } catch (Throwable ignored) { }
        }
        String norm = q.toLowerCase(Locale.ROOT).replace(" ", "");
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        String exact = null;
        String startsWith = null;
        String preferredStarts = null;
        String contains = null;
        for (ResolveInfo ri : list) {
            String label = ri.loadLabel(pm).toString();
            String pkg = ri.activityInfo.packageName;
            String ln = label.toLowerCase(Locale.ROOT).replace(" ", "");
            boolean pico = pkg.contains("picovr") || pkg.contains("pico");
            if (ln.equals(norm)) {
                // Prefer PICO's own app when labels collide (e.g. 设置).
                if (pico) return pkg;
                if (exact == null) exact = pkg;
            } else if (ln.startsWith(norm)) {
                if (pico && preferredStarts == null) preferredStarts = pkg;
                else if (startsWith == null) startsWith = pkg;
            } else if (ln.contains(norm)) {
                if (contains == null) contains = pkg;
            }
        }
        if (exact != null) return exact;
        if (preferredStarts != null) return preferredStarts;
        return startsWith != null ? startsWith : contains;
    }

    private static String suggest(Context ctx, String query) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder("close matches: ");
        int n = 0;
        for (ResolveInfo ri : list) {
            String label = ri.loadLabel(pm).toString();
            if (label.toLowerCase(Locale.ROOT).contains(q)
                    || ri.activityInfo.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                sb.append(label).append(" (").append(ri.activityInfo.packageName).append("), ");
                if (++n >= 8) break;
            }
        }
        return n == 0 ? "no similar app" : sb.toString();
    }

    static String su(String cmd, int timeoutMs) {
        return exec(new String[]{"su", "-c", cmd}, timeoutMs);
    }

    static String sh(String cmd, int timeoutMs) {
        return exec(new String[]{"/system/bin/sh", "-c", cmd}, timeoutMs);
    }

    private static String exec(String[] argv, int timeoutMs) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process fp = p;
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        BufferedReader r = new BufferedReader(new InputStreamReader(
                                fp.getInputStream()));
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    } catch (Throwable ignored) { }
                }
            });
            reader.start();
            if (timeoutMs > 0) {
                if (!p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    p.destroy();
                    reader.join(300);
                    return "ERROR: timeout";
                }
            } else {
                p.waitFor();
            }
            reader.join(800);
            String out = sb.toString().trim();
            if (out.isEmpty()) {
                try {
                    if (p.exitValue() != 0) return "ERROR: exit " + p.exitValue();
                } catch (Throwable ignored) { }
                return "OK";
            }
            return out;
        } catch (Throwable t) {
            if (p != null) p.destroy();
            return "ERROR: shell failed: " + t;
        }
    }

    private static String quote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String htmlToText(String html) {
        String s = html;
        s = s.replaceAll("(?is)<script.*?</script>", " ");
        s = s.replaceAll("(?is)<style.*?</style>", " ");
        s = s.replaceAll("(?is)<head.*?</head>", " ");
        s = s.replaceAll("(?s)<!--.*?-->", " ");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</p>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ");
        s = s.replaceAll("\\n\\s*\\n+", "\n");
        return s.trim();
    }

    private static JSONObject schema(JSONObject properties, String[] required) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", "object");
            o.put("properties", properties);
            JSONArray r = new JSONArray();
            for (String s : required) r.put(s);
            o.put("required", r);
            return o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    private static JSONObject props(String name, String desc) {
        JSONObject p = new JSONObject();
        try {
            p.put(name, prop("string", desc));
        } catch (Throwable ignored) { }
        return p;
    }

    private static JSONObject prop(String type, String desc) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            o.put("description", desc);
            return o;
        } catch (Throwable t) {
            return new JSONObject();
        }
    }
}
