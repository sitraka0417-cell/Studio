package mg.studio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Projet: piste, clip, effet isaky ny piste. Voatahiry ho azy. Feo rehetra: PCM 16-bit stéréo 44100 Hz. */
public final class Project {
    public static final String[] KINDS = {"🎤 Hira (chant)", "🎤 Rap", "📖 Poème", "🗣 Voix off", "🎧 Podcast", "📄 Projet foana"};
    public static final int[] KIND_PRESET = {0, 2, 3, 4, 5, -1};
    private static final String[][] KIND_TRACKS = {{"Instru", "Voix"}, {"Instru", "Voix"}, {"Fond musical", "Voix"},
            {"Voix"}, {"Voix 1", "Voix 2"}, {}};

    public static final class Clip {
        public String file, name, origFile;
        public int start, from, to, origFrom, origTo, track, fadeIn, fadeOut;
        public float gain = 1f;

        public int length() { return to - from; }
        public int end() { return start + length(); }

        public Clip copy() {
            Clip c = new Clip();
            c.file = file; c.name = name; c.origFile = origFile;
            c.start = start; c.from = from; c.to = to; c.origFrom = origFrom; c.origTo = origTo;
            c.track = track; c.fadeIn = fadeIn; c.fadeOut = fadeOut; c.gain = gain;
            return c;
        }
    }

    /** Teboka amin'ny enveloppe volume (frame, gain 0..2). */
    public static final class Pt {
        public int t;
        public float g = 1f;
    }

    public static final class Track {
        public String name;
        public float volume = 1f, pan = 0f;
        public boolean mute, solo, voice;
        public final List<Fx> fx = new ArrayList<>();
        public final List<Pt> env = new ArrayList<>();

        public Track copy() {
            Track t = new Track();
            t.name = name; t.volume = volume; t.pan = pan; t.mute = mute; t.solo = solo; t.voice = voice;
            for (Pt p : env) {
                Pt q = new Pt();
                q.t = p.t;
                q.g = p.g;
                t.env.add(q);
            }
            for (Fx f : fx) t.fx.add(f.copy());
            return t;
        }
    }

    public static final class Info {
        public String id, name;
        public long modified;
        public int frames;
    }

    /** Asa mavesatra (noise réduction, auto-tune) tsy maintsy atao eo ambadika. */
    public static final class Job {
        public String file, key;
        public List<Fx> fx;
    }

    public final List<Clip> clips = new ArrayList<>();
    public final List<Track> tracks = new ArrayList<>();
    public final List<Integer> markers = new ArrayList<>();
    public int targetTrack = -1;
    public String id, name = "Projet";
    public int kind = 5, bpm = 100, loopStart, loopEnd, lyricsSpeed = 30, videoStart;
    public boolean loopOn;
    public float master = 1f;
    public String lyrics = "", videoFile;
    final File dir;
    private final HashMap<String, short[]> cache = new HashMap<>();
    private final Map<String, String> rendered = new LinkedHashMap<>();
    private final ArrayDeque<String> undoStack = new ArrayDeque<>(), redoStack = new ArrayDeque<>();
    private static Project instance;

    private Project(File dir, String id) {
        this.dir = dir;
        this.id = id;
    }

    // ---------- Fitantanana ny projet maromaro ----------

    private static File root(Context c) {
        File r = new File(c.getFilesDir(), "projects");
        r.mkdirs();
        return r;
    }

    private static void remember(Context c, String id) {
        c.getSharedPreferences("gasy", 0).edit().putString("last", id).apply();
    }

    public static synchronized Project get(Context c) {
        if (instance != null) return instance;
        File old = new File(c.getFilesDir(), "project");
        File r = root(c);
        String[] have = r.list();
        if (old.isDirectory() && (have == null || have.length == 0)) old.renameTo(new File(r, "p_old"));
        String last = c.getSharedPreferences("gasy", 0).getString("last", null);
        if (last != null && new File(r, last).isDirectory()) return open(c, last);
        List<Info> l = list(c);
        return l.isEmpty() ? create(c, "Projet 1", 5) : open(c, l.get(0).id);
    }

    public static synchronized Project open(Context c, String id) {
        Project p = new Project(new File(root(c), id), id);
        p.load();
        instance = p;
        remember(c, id);
        return p;
    }

    public static synchronized Project create(Context c, String name, int kind) {
        String id = "p" + System.currentTimeMillis();
        File d = new File(root(c), id);
        d.mkdirs();
        Project p = new Project(d, id);
        p.name = name;
        p.kind = kind;
        p.bpm = kind == 1 ? 90 : 100;
        for (String t : KIND_TRACKS[kind]) p.addTrack(t);
        int preset = KIND_PRESET[kind];
        if (preset >= 0)
            for (Track t : p.tracks)
                if (t.name.startsWith("Voix")) {
                    t.voice = true;
                    for (Fx f : Presets.chain(preset)) t.fx.add(f);
                }
        p.save();
        instance = p;
        remember(c, id);
        return p;
    }

    public static List<Info> list(Context c) {
        List<Info> l = new ArrayList<>();
        File[] ds = root(c).listFiles();
        if (ds != null) for (File d : ds) {
            File f = new File(d, "project.json");
            if (!f.exists()) continue;
            Info i = new Info();
            i.id = d.getName();
            i.modified = f.lastModified();
            try {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                i.name = o.optString("name", "Projet");
                JSONArray a = o.optJSONArray("clips");
                if (a != null) for (int j = 0; j < a.length(); j++) {
                    JSONObject k = a.getJSONObject(j);
                    i.frames = Math.max(i.frames, k.getInt("start") + k.getInt("to") - k.getInt("from"));
                }
            } catch (Exception e) {
                i.name = "Projet";
            }
            l.add(i);
        }
        Collections.sort(l, (a, b) -> Long.compare(b.modified, a.modified));
        return l;
    }

    public static synchronized void delete(Context c, String id) {
        deleteDir(new File(root(c), id));
        if (instance != null && instance.id.equals(id)) instance = null;
    }

    private static void deleteDir(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        d.delete();
    }

    public static void duplicate(Context c, String id, String newName) throws IOException {
        String nid = "p" + System.currentTimeMillis();
        File src = new File(root(c), id), dst = new File(root(c), nid);
        dst.mkdirs();
        File[] fs = src.listFiles();
        if (fs != null) for (File f : fs) Files.copy(f.toPath(), new File(dst, f.getName()).toPath());
        Project p = new Project(dst, nid);
        p.load();
        p.name = newName;
        p.save();
    }

    public static void renameById(Context c, String id, String n) {
        Project p = new Project(new File(root(c), id), id);
        p.load();
        p.name = n;
        p.save();
    }

    public void rename(String n) {
        name = n;
        save();
    }

    // ---------- Fichier ----------

    public File newFile(String ext) {
        File f;
        long n = System.currentTimeMillis();
        do { f = new File(dir, "a" + (n++) + ext); } while (f.exists());
        return f;
    }

    public synchronized short[] data(String file) {
        short[] d = cache.get(file);
        if (d != null) return d;
        File f = new File(dir, file);
        d = new short[(int) (f.length() / 4) * 2];
        byte[] buf = new byte[1 << 16];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            int done = 0;
            while (done < d.length) {
                int bytes = Math.min(buf.length, (d.length - done) * 2);
                in.readFully(buf, 0, bytes);
                ByteBuffer.wrap(buf, 0, bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(d, done, bytes / 2);
                done += bytes / 2;
            }
        } catch (IOException e) {
            return new short[d.length];
        }
        cache.put(file, d);
        return d;
    }

    private File writePcm(float[] l, float[] r) throws IOException {
        File f = newFile(".pcm");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            byte[] b = new byte[4];
            for (int i = 0; i < l.length; i++) {
                int a = Math.round(Math.max(-1f, Math.min(1f, l[i])) * 32767f);
                int c = Math.round(Math.max(-1f, Math.min(1f, r[i])) * 32767f);
                b[0] = (byte) a; b[1] = (byte) (a >> 8);
                b[2] = (byte) c; b[3] = (byte) (c >> 8);
                out.write(b);
            }
        }
        return f;
    }

    // ---------- Piste sy clip ----------

    /** Preset par défaut ho an'ny piste Voix araka ny karazana projet. */
    public int defaultPreset() {
        return KIND_PRESET[Math.max(0, Math.min(KIND_PRESET.length - 1, kind))] >= 0 ? KIND_PRESET[kind] : 7;
    }

    /** Mamoron'ny rakitra PCM vaovao: clip voafidy mifangaro (tsy misy effet piste). */
    public File mergeWrite(List<Clip> sel, int s0, int e0) throws IOException {
        File f = newFile(".pcm");
        final int ch = 1 << 15;
        float[] acc = new float[ch * 2];
        byte[] b = new byte[ch * 4];
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            for (int pos = s0; pos < e0; pos += ch) {
                int n = Math.min(ch, e0 - pos);
                java.util.Arrays.fill(acc, 0, n * 2, 0f);
                for (Clip c : sel) {
                    int a = Math.max(pos, c.start), z = Math.min(pos + n, c.end());
                    if (a >= z) continue;
                    short[] d = data(c.file);
                    int cl = c.length();
                    for (int i = a; i < z; i++) {
                        int s = (c.from + i - c.start) * 2, o = (i - pos) * 2;
                        if (s < 0 || s + 1 >= d.length) continue;
                        float g = c.gain;
                        int rel = i - c.start, rem = cl - rel;
                        if (c.fadeIn > 0 && rel < c.fadeIn) g *= rel / (float) c.fadeIn;
                        if (c.fadeOut > 0 && rem < c.fadeOut) g *= rem / (float) c.fadeOut;
                        acc[o] += d[s] * g;
                        acc[o + 1] += d[s + 1] * g;
                    }
                }
                for (int i = 0; i < n * 2; i++) {
                    int v = Math.round(Math.max(-32768f, Math.min(32767f, acc[i])));
                    b[i * 2] = (byte) v;
                    b[i * 2 + 1] = (byte) (v >> 8);
                }
                out.write(b, 0, n * 4);
            }
        }
        return f;
    }

    /** Manolo ireo clip ireo amin'ny clip tokana (aorian'ny mergeWrite). */
    public Clip mergeApply(List<Clip> sel, File f, int s0, int total) {
        Clip m = new Clip();
        m.file = f.getName();
        m.name = "Fusion";
        m.start = s0;
        m.from = 0;
        m.to = total;
        m.track = sel.get(0).track;
        int idx = clips.size();
        for (Clip c : sel) idx = Math.min(idx, clips.indexOf(c) < 0 ? idx : clips.indexOf(c));
        clips.removeAll(sel);
        clips.add(Math.min(idx, clips.size()), m);
        return m;
    }

    public int addTrack(String n) {
        Track t = new Track();
        t.name = n;
        tracks.add(t);
        return tracks.size() - 1;
    }

    public void removeTrack(int index) {
        for (int i = clips.size() - 1; i >= 0; i--) {
            Clip c = clips.get(i);
            if (c.track == index) clips.remove(i);
            else if (c.track > index) c.track--;
        }
        tracks.remove(index);
    }

    public Clip add(File pcm, String n, int start) {
        Clip c = new Clip();
        c.file = pcm.getName();
        c.name = n;
        c.start = Math.max(0, start);
        c.to = (int) (pcm.length() / 4);
        if (targetTrack >= 0 && targetTrack < tracks.size()) c.track = targetTrack;
        else c.track = addTrack(n);
        targetTrack = -1;
        clips.add(c);
        return c;
    }

    public float[] mono(Clip c) {
        short[] d = data(c.file);
        float[] m = new float[c.length()];
        for (int i = 0; i < m.length; i++) m[i] = (d[(c.from + i) * 2] + d[(c.from + i) * 2 + 1]) / 65536f;
        return m;
    }

    public float[][] stereo(Clip c) {
        short[] d = data(c.file);
        float[][] s = new float[2][c.length()];
        for (int i = 0; i < s[0].length; i++) {
            s[0][i] = d[(c.from + i) * 2] / 32768f;
            s[1][i] = d[(c.from + i) * 2 + 1] / 32768f;
        }
        return s;
    }

    public float peak(Clip c) {
        short[] d = data(c.file);
        int m = 0;
        for (int i = c.from * 2; i < c.to * 2 && i < d.length; i++) m = Math.max(m, Math.abs((int) d[i]));
        return m / 32768f;
    }

    public void replaceStereo(Clip c, float[] l, float[] r) throws IOException {
        File f = writePcm(l, r);
        if (c.origFile == null) { c.origFile = c.file; c.origFrom = c.from; c.origTo = c.to; }
        c.file = f.getName();
        c.from = 0;
        c.to = l.length;
    }

    public void restore(Clip c) {
        if (c.origFile == null) return;
        c.file = c.origFile; c.from = c.origFrom; c.to = c.origTo; c.origFile = null;
    }

    public boolean split(Clip c, int pos) {
        if (pos <= c.start || pos >= c.end()) return false;
        Clip b = c.copy();
        int cut = c.from + (pos - c.start);
        b.from = cut; b.start = pos; b.origFile = null; b.fadeIn = 0;
        c.to = cut; c.origFile = null; c.fadeOut = 0;
        clips.add(clips.indexOf(c) + 1, b);
        return true;
    }

    public int length() {
        int n = 0;
        for (Clip c : clips) n = Math.max(n, c.end());
        return n;
    }

    /** Fotoana fanampiny ho an'ny reverb sy echo. */
    public int tail() {
        for (Track t : tracks)
            for (Fx f : t.fx) if (f.on && (f.type == Fx.ECHO || f.type == Fx.REVERB)) return Dsp.SR * 3;
        return 0;
    }

    public Mixer mixer(int only) { return new Mixer(this, only); }

    /** Mix an'ny piste rehetra afa-tsy ny piste iray (ho an'ny prévisualisation). */
    public Mixer mixerWithout(int skip) { return new Mixer(this, -1, skip); }

    /** Feo mitanjaka (tsy misy effet) an'ny piste, stéréo mifandimby, ambaratonga ±32768. */
    public float[] dry(int ti, int from, int n) {
        float[] acc = new float[n * 2];
        for (Clip c : clips) {
            if (c.track != ti) continue;
            int a = Math.max(from, c.start), b = Math.min(from + n, c.end());
            if (a >= b) continue;
            short[] d = data(c.file);
            int cl = c.length();
            for (int i = a; i < b; i++) {
                int s = (c.from + i - c.start) * 2, o = (i - from) * 2;
                if (s < 0 || s + 1 >= d.length) continue;
                float g = c.gain;
                int rel = i - c.start, rem = cl - rel;
                if (c.fadeIn > 0 && rel < c.fadeIn) g *= rel / (float) c.fadeIn;
                if (c.fadeOut > 0 && rem < c.fadeOut) g *= rem / (float) c.fadeOut;
                acc[o] += d[s] * g;
                acc[o + 1] += d[s + 1] * g;
            }
        }
        return acc;
    }

    /** Noise réduction sy auto-tune amin'ny feo mono (±1). */
    public static float[] applyOffline(float[] m, List<Fx> fx) {
        for (Fx f : fx) {
            if (!f.on || !f.offline()) continue;
            if (f.type == Fx.DENOISE) m = Dsp.denoise(m, 0.5f + f.p[0] / 40f);
            else if (f.type == Fx.AUTOTUNE) {
                int key = Math.round(f.p[0]), scale = Math.round(f.p[1]);
                if (key < 0) {
                    int[] k = Dsp.detectKey(m);
                    key = k[0];
                    scale = k[1];
                }
                m = Dsp.autotune(m, key, scale, f.p[2] / 100f);
            }
        }
        return m;
    }

    // ---------- Effet voaisa eo ambadika (noise réduction, auto-tune) ----------

    public static String offlineKey(Track t) {
        StringBuilder sb = new StringBuilder();
        for (Fx f : t.fx) {
            if (!f.on || !f.offline()) continue;
            sb.append(f.type);
            for (float v : f.p) sb.append(',').append(Math.round(v));
            sb.append(';');
        }
        return sb.toString();
    }

    public synchronized String renderedOr(String file, String key) {
        String r = rendered.get(file + "#" + key);
        return r != null && new File(dir, r).exists() ? r : file;
    }

    public synchronized boolean isRendered(String file, String key) {
        String r = rendered.get(file + "#" + key);
        return r != null && new File(dir, r).exists();
    }

    public synchronized List<Job> pending() {
        List<Job> jobs = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Clip c : clips) {
            if (c.track >= tracks.size()) continue;
            Track t = tracks.get(c.track);
            String key = offlineKey(t);
            if (key.isEmpty() || isRendered(c.file, key) || seen.contains(c.file + "#" + key)) continue;
            seen.add(c.file + "#" + key);
            Job j = new Job();
            j.file = c.file;
            j.key = key;
            j.fx = new ArrayList<>();
            for (Fx f : t.fx) if (f.on && f.offline()) j.fx.add(f.copy());
            jobs.add(j);
        }
        return jobs;
    }

    public void render(Job j) throws IOException {
        short[] d = data(j.file);
        float[] m = new float[d.length / 2];
        for (int i = 0; i < m.length; i++) m[i] = (d[2 * i] + d[2 * i + 1]) / 65536f;
        m = applyOffline(m, j.fx);
        File out = writePcm(m, m);
        synchronized (this) {
            rendered.put(j.file + "#" + j.key, out.getName());
        }
        save();
    }

    // ---------- Undo / Redo ----------

    private JSONObject stateJson() throws Exception {
        JSONArray t = new JSONArray();
        for (Track k : tracks) {
            JSONObject o = new JSONObject();
            o.put("name", k.name); o.put("vol", k.volume); o.put("pan", k.pan);
            o.put("mute", k.mute); o.put("solo", k.solo); o.put("voice", k.voice);
            JSONArray ea = new JSONArray();
            for (Pt p : k.env) {
                JSONArray pa = new JSONArray();
                pa.put(p.t);
                pa.put((double) p.g);
                ea.put(pa);
            }
            o.put("env", ea);
            JSONArray fa = new JSONArray();
            for (Fx f : k.fx) {
                JSONObject fo = new JSONObject();
                fo.put("t", f.type); fo.put("on", f.on);
                JSONArray pa = new JSONArray();
                for (float v : f.p) pa.put((double) v);
                fo.put("p", pa);
                fa.put(fo);
            }
            o.put("fx", fa);
            t.put(o);
        }
        JSONArray a = new JSONArray();
        for (Clip c : clips) {
            JSONObject o = new JSONObject();
            o.put("file", c.file); o.put("name", c.name); o.put("orig", c.origFile == null ? "" : c.origFile);
            o.put("start", c.start); o.put("from", c.from); o.put("to", c.to);
            o.put("ofrom", c.origFrom); o.put("oto", c.origTo); o.put("track", c.track);
            o.put("fin", c.fadeIn); o.put("fout", c.fadeOut); o.put("gain", c.gain);
            a.put(o);
        }
        JSONObject root = new JSONObject();
        root.put("tracks", t);
        root.put("clips", a);
        root.put("video", videoFile == null ? "" : videoFile);
        root.put("vstart", videoStart);
        return root;
    }

    private String state() {
        try {
            return stateJson().toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void restoreState(JSONObject root) throws Exception {
        tracks.clear();
        clips.clear();
        JSONArray t = root.optJSONArray("tracks");
        JSONArray a = root.getJSONArray("clips");
        if (t != null) for (int i = 0; i < t.length(); i++) {
            JSONObject o = t.getJSONObject(i);
            Track k = new Track();
            k.name = o.optString("name", "Piste");
            k.volume = (float) o.optDouble("vol", 1);
            k.pan = (float) o.optDouble("pan", 0);
            k.mute = o.optBoolean("mute");
            k.solo = o.optBoolean("solo");
            JSONArray ea = o.optJSONArray("env");
            if (ea != null) for (int j = 0; j < ea.length(); j++) {
                JSONArray pa = ea.getJSONArray(j);
                Pt p = new Pt();
                p.t = pa.getInt(0);
                p.g = (float) pa.getDouble(1);
                k.env.add(p);
            }
            JSONArray fa = o.optJSONArray("fx");
            if (fa != null) for (int j = 0; j < fa.length(); j++) {
                JSONObject fo = fa.getJSONObject(j);
                JSONArray pa = fo.getJSONArray("p");
                float[] p = new float[pa.length()];
                for (int q = 0; q < p.length; q++) p[q] = (float) pa.getDouble(q);
                int type = fo.getInt("t");
                if (type < 0 || type >= Fx.COUNT) continue;
                Fx f = new Fx(type, p);
                f.on = fo.optBoolean("on", true);
                k.fx.add(f);
            }
            k.voice = o.has("voice") ? o.optBoolean("voice") : (k.name.startsWith("Voix") || !k.fx.isEmpty());
            tracks.add(k);
        }
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Clip c = new Clip();
            c.file = o.getString("file");
            c.name = o.getString("name");
            c.origFile = o.optString("orig", "").isEmpty() ? null : o.getString("orig");
            c.start = o.getInt("start"); c.from = o.getInt("from"); c.to = o.getInt("to");
            c.origFrom = o.optInt("ofrom"); c.origTo = o.optInt("oto");
            c.fadeIn = o.optInt("fin"); c.fadeOut = o.optInt("fout");
            c.gain = (float) o.optDouble("gain", 1);
            if (t != null) c.track = Math.max(0, Math.min(tracks.size() - 1, o.getInt("track")));
            else {
                c.track = addTrack(c.name);
                Track k = tracks.get(c.track);
                k.volume = (float) o.optDouble("vol", 1);
                k.pan = (float) o.optDouble("pan", 0);
                k.mute = o.optBoolean("mute");
                k.solo = o.optBoolean("solo");
            }
            clips.add(c);
        }
        videoFile = root.optString("video", "").isEmpty() ? null : root.getString("video");
        videoStart = root.optInt("vstart");
    }

    /** Antsoina ALOHAN'ny fanovana. */
    public void push() {
        String s = state();
        if (s == null) return;
        undoStack.push(s);
        while (undoStack.size() > 80) undoStack.removeLast();
        redoStack.clear();
    }

    public boolean undo() {
        if (undoStack.isEmpty()) return false;
        redoStack.push(state());
        try { restoreState(new JSONObject(undoStack.pop())); } catch (Exception ignored) { }
        save();
        return true;
    }

    public boolean redo() {
        if (redoStack.isEmpty()) return false;
        undoStack.push(state());
        try { restoreState(new JSONObject(redoStack.pop())); } catch (Exception ignored) { }
        save();
        return true;
    }

    // ---------- Fitahirizana ----------

    public synchronized void save() {
        try {
            JSONObject r = stateJson();
            r.put("name", name); r.put("kind", kind); r.put("bpm", bpm); r.put("master", master);
            r.put("loopOn", loopOn); r.put("loopStart", loopStart); r.put("loopEnd", loopEnd);
            r.put("lyrics", lyrics); r.put("lspeed", lyricsSpeed);
            JSONArray m = new JSONArray();
            for (int v : markers) m.put(v);
            r.put("markers", m);
            JSONObject rc = new JSONObject();
            for (Map.Entry<String, String> e : rendered.entrySet()) rc.put(e.getKey(), e.getValue());
            r.put("rendered", rc);
            Files.write(new File(dir, "project.json").toPath(), r.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private void load() {
        try {
            File f = new File(dir, "project.json");
            if (!f.exists()) return;
            JSONObject r = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            restoreState(r);
            name = r.optString("name", "Projet");
            kind = Math.max(0, Math.min(KINDS.length - 1, r.optInt("kind", 5)));
            bpm = r.optInt("bpm", 100);
            master = (float) r.optDouble("master", 1);
            loopOn = r.optBoolean("loopOn");
            loopStart = r.optInt("loopStart");
            loopEnd = r.optInt("loopEnd");
            lyrics = r.optString("lyrics", "");
            lyricsSpeed = r.optInt("lspeed", 30);
            JSONArray m = r.optJSONArray("markers");
            if (m != null) for (int i = 0; i < m.length(); i++) markers.add(m.getInt(i));
            JSONObject rc = r.optJSONObject("rendered");
            if (rc != null) {
                java.util.Iterator<String> it = rc.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (new File(dir, rc.getString(k)).exists()) rendered.put(k, rc.getString(k));
                }
            }
        } catch (Exception ignored) {
        }
    }
}
