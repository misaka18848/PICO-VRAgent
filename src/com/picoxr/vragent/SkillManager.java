package com.picoxr.vragent;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hot-reloadable local skills.
 *
 * <p>Layout (under the app's external files dir):</p>
 *
 * <pre>
 * skills/
 *   app-control/
 *     SKILL.md        (YAML frontmatter: name, description; body = instructions)
 *     tools.json      (optional tool definitions + scripts)
 *     scripts/*.sh
 * </pre>
 *
 * <p>Skill scripts run through su by default. They receive the tool arguments
 * as SKILL_&lt;KEY&gt; environment variables plus SKILL_ARGS (raw JSON).
 * A script may print IMAGE_FILE:/path or IMAGE_BASE64:... to attach an image
 * to the next model request; the image file is deleted after it is read.</p>
 */
public final class SkillManager {

    private static final String TAG = "VrAgentSkills";
    private static final int MAX_SKILLS = 32;
    private static final int MAX_INSTRUCTION = 24000;
    private static final int MAX_OUTPUT = 60000;

    private static volatile List<Skill> sSkills = Collections.emptyList();
    private static volatile Map<String, Tool> sTools = Collections.emptyMap();
    private static volatile Context sContext;
    private static volatile boolean sLoaded;

    private SkillManager() { }

    static final class Skill {
        String id;
        File dir;
        String name;
        String description;
        String instructions;
        final List<Tool> tools = new ArrayList<Tool>();
    }

    static final class Tool {
        Skill skill;
        String name;
        String description;
        JSONObject parameters;
        String command;
        int timeoutMs;
        boolean destructive;
        boolean root;
    }

    // ---------------- loading ----------------

    /** Loads skills and installs the bundled app-control example on first run. */
    static synchronized List<Skill> load(Context c) {
        if (c == null) return sSkills;
        sContext = c.getApplicationContext();
        File root = skillsRoot(sContext);
        ensureDefaults(sContext, root);

        final List<Skill> list = new ArrayList<Skill>();
        final Map<String, Tool> tools = new HashMap<String, Tool>();
        final Set<String> names = new HashSet<String>();
        names.add("list_skills");
        names.add("read_skill");
        names.add("reload_skills");
        names.add("list_windows");

        scanDir(root, list, tools, names);
        // Optional shared directory; harmless if the app cannot read it.
        try {
            File shared = new File("/sdcard/PICO-VRAgent/skills");
            if (shared.isDirectory()) scanDir(shared, list, tools, names);
        } catch (Throwable ignored) { }

        sSkills = list;
        sTools = tools;
        sLoaded = true;
        Log.i(TAG, "loaded " + list.size() + " skill(s), " + tools.size()
                + " tool(s) from " + root);
        return list;
    }

    private static File skillsRoot(Context c) {
        File ext = c.getExternalFilesDir(null);
        File base = ext != null ? ext : c.getFilesDir();
        return new File(base, "skills");
    }

    private static void scanDir(File root, List<Skill> out, Map<String, Tool> tools,
                                Set<String> names) {
        File[] dirs;
        try {
            dirs = root.listFiles();
        } catch (Throwable t) {
            return;
        }
        if (dirs == null) return;
        Arrays.sort(dirs, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File d : dirs) {
            if (out.size() >= MAX_SKILLS) break;
            if (!d.isDirectory() || d.getName().startsWith(".")) continue;
            Skill s = parseSkill(d);
            if (s == null) continue;
            List<Tool> valid = new ArrayList<Tool>();
            for (Tool t : s.tools) {
                if (names.contains(t.name)) {
                    Log.w(TAG, "duplicate tool ignored: " + t.name + " (" + d.getName() + ")");
                    continue;
                }
                names.add(t.name);
                tools.put(t.name, t);
                valid.add(t);
            }
            s.tools.clear();
            s.tools.addAll(valid);
            out.add(s);
        }
    }

    private static Skill parseSkill(File dir) {
        File md = new File(dir, "SKILL.md");
        if (!md.isFile()) return null;
        String text = readText(md, 256000);
        if (text == null) return null;

        String name = dir.getName();
        String desc = "";
        String body = text;
        String[] lines = text.split("\n", -1);
        int i = 0;
        if (lines.length > 0 && "---".equals(lines[0].trim())) {
            i = 1;
            for (; i < lines.length; i++) {
                String ln = lines[i].trim();
                if ("---".equals(ln)) { i++; break; }
                int c = ln.indexOf(':');
                if (c <= 0) continue;
                String k = ln.substring(0, c).trim().toLowerCase(Locale.ROOT);
                String v = ln.substring(c + 1).trim();
                if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\""))
                        || (v.startsWith("'") && v.endsWith("'")))) {
                    v = v.substring(1, v.length() - 1);
                }
                if ("name".equals(k) && !v.isEmpty()) name = v;
                else if ("description".equals(k)) desc = v;
            }
            StringBuilder b = new StringBuilder();
            for (int j = i; j < lines.length; j++) {
                if (b.length() > 0) b.append('\n');
                b.append(lines[j]);
            }
            body = b.toString();
        }
        if (desc.isEmpty()) {
            for (String ln : body.split("\n")) {
                String t = ln.trim();
                if (!t.isEmpty() && !t.startsWith("#")) { desc = t; break; }
            }
        }

        Skill s = new Skill();
        s.id = dir.getName();
        s.dir = dir;
        s.name = name;
        s.description = desc.isEmpty() ? name : desc;
        s.instructions = body.trim();
        if (s.instructions.length() > MAX_INSTRUCTION) {
            s.instructions = s.instructions.substring(0, MAX_INSTRUCTION) + "\n...[truncated]";
        }

        File tf = new File(dir, "tools.json");
        if (tf.isFile()) parseTools(s, tf);
        return s;
    }

    private static void parseTools(Skill s, File tf) {
        try {
            JSONObject root = new JSONObject(readText(tf, 128000));
            JSONArray arr = root.optJSONArray("tools");
            if (arr == null) return;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String n = o.optString("name", "").trim();
                if (n.isEmpty() || !n.matches("[A-Za-z0-9_]+")) {
                    Log.w(TAG, "invalid tool name in " + tf + ": " + n);
                    continue;
                }
                String cmd = o.optString("command", "").trim();
                File script = new File(s.dir, cmd);
                if (cmd.isEmpty() || !isInside(s.dir, script) || !script.isFile()) {
                    Log.w(TAG, "missing script for " + n + ": " + cmd);
                    continue;
                }
                Tool t = new Tool();
                t.skill = s;
                t.name = n;
                t.description = o.optString("description", n);
                t.parameters = o.optJSONObject("parameters");
                if (t.parameters == null) t.parameters = emptySchema();
                t.command = cmd;
                t.timeoutMs = o.optInt("timeout", 15000);
                if (t.timeoutMs < 1000) t.timeoutMs = 15000;
                if (t.timeoutMs > 120000) t.timeoutMs = 120000;
                t.destructive = o.optBoolean("destructive", false);
                t.root = o.optBoolean("root", true);
                s.tools.add(t);
            }
        } catch (Throwable t) {
            Log.w(TAG, "bad tools.json in " + s.dir, t);
        }
    }

    // ---------------- prompt / tool defs ----------------

    static String prompt(Context c) {
        List<Skill> skills = load(c);
        if (skills.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\n\nLocal skills (hot-reloadable, directory: ")
                .append(skillsRoot(c)).append("):\n");
        for (Skill s : skills) {
            sb.append("- ").append(s.name).append(": ").append(s.description).append('\n');
        }
        sb.append("Call read_skill(name) for full instructions before using a skill. ")
                .append("Skill tools are listed with the other tools.\n");
        return sb.toString();
    }

    static List<OpenCodeClient.ToolDef> definitions(Context c) {
        List<Skill> skills = load(c);
        List<OpenCodeClient.ToolDef> out = new ArrayList<OpenCodeClient.ToolDef>();
        out.add(new OpenCodeClient.ToolDef("list_skills",
                "List locally installed skills (name, description, tools, path).",
                emptySchema()));
        out.add(new OpenCodeClient.ToolDef("read_skill",
                "Read the full SKILL.md instructions of a skill.",
                nameSchema()));
        out.add(new OpenCodeClient.ToolDef("reload_skills",
                "Rescan the local skills directory (use after adding/changing skill files).",
                emptySchema()));
        out.add(new OpenCodeClient.ToolDef("list_windows",
                "List open 2D app windows on this VR headset (package, displayId, size).",
                emptySchema()));
        for (Skill s : skills) {
            for (Tool t : s.tools) {
                out.add(new OpenCodeClient.ToolDef(t.name, t.description, t.parameters));
            }
        }
        return out;
    }

    // ---------------- execution ----------------

    /** Returns null when {@code name} is not a skill tool. */
    static String execute(Context c, String name, JSONObject args) {
        if (args == null) args = new JSONObject();
        if ("list_skills".equals(name)) return listSkills(c);
        if ("read_skill".equals(name)) return readSkill(c, args.optString("name"));
        if ("reload_skills".equals(name)) {
            return "OK: " + load(c).size() + " skill(s) loaded";
        }
        if ("list_windows".equals(name)) return listWindows();

        Tool t = findTool(c, name);
        if (t == null) return null;
        return runTool(c, t, args);
    }

    static boolean hasTool(String name) {
        if (sTools.containsKey(name)) return true;
        if (!sLoaded && sContext != null) load(sContext);
        return sTools.containsKey(name);
    }

    static boolean isDestructive(String name) {
        Tool t = sTools.get(name);
        if (t == null && !sLoaded && sContext != null) {
            load(sContext);
            t = sTools.get(name);
        }
        return t != null && t.destructive;
    }

    static String describe(String name, JSONObject args) {
        Tool t = sTools.get(name);
        if (t == null && !sLoaded && sContext != null) {
            load(sContext);
            t = sTools.get(name);
        }
        if (t == null) return name;
        return "技能 " + t.skill.name + "：" + t.name
                + (args == null ? "" : " " + args.toString());
    }

    private static Tool findTool(Context c, String name) {
        Tool t = sTools.get(name);
        if (t == null) {
            load(c);
            t = sTools.get(name);
        }
        return t;
    }

    private static String listSkills(Context c) {
        List<Skill> skills = load(c);
        StringBuilder sb = new StringBuilder("skills dir: ")
                .append(skillsRoot(c)).append('\n');
        if (skills.isEmpty()) return sb.append("no skills installed").toString();
        for (Skill s : skills) {
            sb.append("- ").append(s.name).append(" | ").append(s.description)
                    .append(" | ").append(s.tools.size()).append(" tool(s) | ")
                    .append(s.dir.getAbsolutePath()).append('\n');
        }
        return sb.toString().trim();
    }

    private static String listWindows() {
        String dump = AgentTools.su("dumpsys display", 8000);
        if (dump == null || dump.startsWith("ERROR")) {
            return "ERROR: dumpsys display failed: " + dump;
        }
        Pattern p = Pattern.compile(
                "NS_APP\\[([^\\]]+)\\], displayId (\\d+)\"[^\\n]*app (\\d+) x (\\d+)");
        Matcher m = p.matcher(dump);
        Set<String> seen = new HashSet<String>();
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String pkg = m.group(1);
            String id = m.group(2);
            if (!seen.add(pkg + "/" + id)) continue;
            sb.append("- ").append(pkg).append(" | display=").append(id)
                    .append(" | ").append(m.group(3)).append('x').append(m.group(4))
                    .append('\n');
        }
        return sb.length() == 0 ? "no open 2D app windows"
                : "open 2D app windows:\n" + sb.toString().trim();
    }

    private static String readSkill(Context c, String name) {
        List<Skill> skills = load(c);
        Skill found = null;
        for (Skill s : skills) {
            if (s.id.equalsIgnoreCase(name) || s.name.equalsIgnoreCase(name)) {
                found = s;
                break;
            }
        }
        if (found == null) return "ERROR: skill not found: " + name;
        StringBuilder sb = new StringBuilder(found.instructions);
        if (!found.tools.isEmpty()) {
            sb.append("\n\nTools in this skill:\n");
            for (Tool t : found.tools) {
                sb.append("- ").append(t.name).append(": ").append(t.description).append('\n');
            }
        }
        if (sb.length() > MAX_OUTPUT) {
            sb.setLength(MAX_OUTPUT);
            sb.append("\n...[truncated]");
        }
        return sb.toString();
    }

    private static String runTool(Context c, Tool t, JSONObject args) {
        StringBuilder cmd = new StringBuilder();
        cmd.append("cd ").append(quote(t.skill.dir.getAbsolutePath())).append(" && ");
        cmd.append("SKILL_ARGS=").append(quote(args.toString())).append(' ');
        cmd.append("SKILL_NAME=").append(quote(t.skill.id)).append(' ');
        cmd.append("SKILL_TOOL=").append(quote(t.name)).append(' ');
        cmd.append("SKILL_DIR=").append(quote(t.skill.dir.getAbsolutePath())).append(' ');
        String cache = c.getCacheDir().getAbsolutePath();
        cmd.append("SKILL_CACHE=").append(quote(cache)).append(' ');

        java.util.Iterator<String> keys = args.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            String v = args.optString(k, "");
            if ("app".equals(k) || "package".equals(k)) {
                String resolved = AgentTools.resolvePackage(c, v);
                if (resolved != null) v = resolved;
            }
            String env = "SKILL_" + k.toUpperCase(Locale.ROOT)
                    .replaceAll("[^A-Z0-9_]", "_");
            cmd.append(env).append('=').append(quote(v)).append(' ');
        }
        cmd.append("/system/bin/sh ")
                .append(quote(new File(t.skill.dir, t.command).getAbsolutePath()));

        String out = t.root
                ? AgentTools.su(cmd.toString(), t.timeoutMs)
                : AgentTools.sh(cmd.toString(), t.timeoutMs);
        return handleOutput(c, cache, out);
    }

    private static String handleOutput(Context c, String cache, String out) {
        if (out == null) return "OK";
        StringBuilder text = new StringBuilder();
        String imagePath = null;
        boolean imageAttached = false;
        for (String line : out.split("\n", -1)) {
            String ln = line.trim();
            if (ln.startsWith("IMAGE_FILE:") || ln.startsWith("IMAGE_FILE=")) {
                imagePath = ln.substring("IMAGE_FILE:".length()).trim();
            } else if (ln.startsWith("IMAGE_BASE64:") || ln.startsWith("IMAGE_BASE64=")) {
                String b64 = ln.substring("IMAGE_BASE64:".length()).trim();
                if (!b64.isEmpty()) {
                    AgentTools.setPendingImage(b64);
                    imageAttached = true;
                }
            } else {
                if (text.length() > 0) text.append('\n');
                text.append(line);
            }
        }
        if (imagePath != null) {
            File f = new File(imagePath);
            File cacheDir = new File(cache);
            String info = isInside(cacheDir, f) ? attachImage(f) : null;
            if (info != null) {
                text.append("\n[image attached: ").append(info).append(']');
                imageAttached = true;
            } else {
                text.append("\n[image attach failed: ").append(imagePath).append(']');
            }
        }
        if (text.length() == 0 && imageAttached) text.append("OK: image attached");
        if (text.length() > MAX_OUTPUT) {
            text.setLength(MAX_OUTPUT);
            text.append("\n...[truncated]");
        }
        String result = text.toString().trim();
        return result.isEmpty() ? "OK" : result;
    }

    private static String attachImage(File f) {
        Bitmap bmp = null;
        Bitmap scaled = null;
        try {
            bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bmp == null) return null;
            int w = Math.min(1280, bmp.getWidth());
            int h = Math.max(1, bmp.getHeight() * w / bmp.getWidth());
            scaled = Bitmap.createScaledBitmap(bmp, w, h, true);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 80, bos);
            AgentTools.setPendingImage(Base64.encodeToString(bos.toByteArray(),
                    Base64.NO_WRAP));
            return w + "x" + h;
        } catch (Throwable t) {
            Log.w(TAG, "attachImage failed", t);
            return null;
        } finally {
            if (scaled != null) scaled.recycle();
            if (bmp != null && bmp != scaled) bmp.recycle();
            try { f.delete(); } catch (Throwable ignored) { }
        }
    }

    // ---------------- helpers ----------------

    private static void ensureDefaults(Context c, File root) {
        try {
            root.mkdirs();
            String[] bundled = c.getAssets().list("skills");
            if (bundled == null) return;
            // Install any missing bundled skill without touching existing ones
            // (so new built-in skills are deployed on upgrade while keeping
            // user edits to previously installed skills).
            for (String name : bundled) {
                File dest = new File(root, name);
                if (dest.exists()) continue;
                copyAssetDir(c, "skills/" + name, dest);
                Log.i(TAG, "installed bundled skill: " + name);
            }
        } catch (Throwable t) {
            Log.w(TAG, "ensureDefaults failed", t);
        }
    }

    private static void copyAssetDir(Context c, String assetPath, File dest) {
        try {
            String[] children = c.getAssets().list(assetPath);
            if (children == null || children.length == 0) {
                InputStream in = c.getAssets().open(assetPath);
                OutputStream out = new FileOutputStream(dest);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                return;
            }
            dest.mkdirs();
            for (String child : children) {
                copyAssetDir(c, assetPath + "/" + child, new File(dest, child));
            }
        } catch (Throwable t) {
            Log.w(TAG, "copyAsset " + assetPath + " failed", t);
        }
    }

    private static String readText(File f, int max) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
                if (sb.length() > max) break;
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
    }

    private static boolean isInside(File dir, File f) {
        try {
            String d = dir.getCanonicalPath();
            String p = f.getCanonicalPath();
            return p.equals(d) || p.startsWith(d + File.separator);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String quote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static JSONObject emptySchema() {
        JSONObject o = new JSONObject();
        try {
            o.put("type", "object");
            o.put("properties", new JSONObject());
        } catch (Throwable ignored) { }
        return o;
    }

    private static JSONObject nameSchema() {
        JSONObject props = new JSONObject();
        JSONObject name = new JSONObject();
        try {
            name.put("type", "string");
            name.put("description", "Skill name or folder name");
            props.put("name", name);
            JSONObject o = new JSONObject();
            o.put("type", "object");
            o.put("properties", props);
            o.put("required", new JSONArray().put("name"));
            return o;
        } catch (Throwable ignored) { }
        return emptySchema();
    }
}
