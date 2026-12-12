package mg.studio;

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
import java.util.HashMap;
import java.util.List;

/** Piste multiple. Ny feo rehetra: PCM 16-bit stéréo 44100 Hz. Positions = frames. */
public final class Project {
    public static final class Clip {
        public String file, name, origFile;
        public int start, from, to, origFrom, origTo;
        public float volume = 1f, pan = 0f;
        public boolean mute, solo;
        public int track;

        public int length() { return to - from; }
        public int end() { return start + length(); }

        public Clip copy() {
            Clip c = new Clip();
            c.file = file; c.name = name; c.origFile = origFile;
            c.start = start; c.from = from; c.to = to; c.origFrom = origFrom; c.origTo = origTo;
            c.volume = volume; c.pan = pan; c.mute = mute; c.solo = solo; c.track = track;
            return c;
        }
    }

    public static final class Track {
        public String name;
        public float volume = 1f, pan = 0f;
        public boolean mute, solo;
    }

    public final List<Clip> clips = new ArrayList<>();
    public final List<Track> tracks = new ArrayList<>();
    /** Piste handraisana ny feo manaraka; -1 = piste vaovao. */
    public int targetTrack = -1;
    private final ArrayDeque<String> undoStack = new ArrayDeque<>(), redoStack = new ArrayDeque<>();
    public String videoFile;
    public int videoStart;
    public int latencyMs = 150;
    final File dir;
    private final HashMap<String, short[]> cache = new HashMap<>();
    private static Project instance;

    private Project(File dir) { this.dir = dir; }

    public static synchronized Project get(File base) {
        if (instance == null) {
            File d = new File(base, "project");
            d.mkdirs();
            instance = new Project(d);
            instance.load();
        }
        return instance;
    }

    public File newFile(String ext) {
        File f;
        long n = System.currentTimeMillis();
        do { f = new File(dir, "a" + (n++) + ext); } while (f.exists());
        return f;
    }

    public synchronized short[] data(String name) {
        short[] d = cache.get(name);
        if (d != null) return d;
        File f = new File(dir, name);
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
        cache.put(name, d);
        return d;
    }

    public Clip add(File pcm, String name, int start) {
        Clip c = new Clip();
        c.file = pcm.getName();
        c.name = name;
        c.start = Math.max(0, start);
        c.to = (int) (pcm.length() / 4);
        if (targetTrack >= 0 && targetTrack < tracks.size()) c.track = targetTrack;
        else c.track = addTrack(name);
        targetTrack = -1;
        clips.add(c);
        return c;
    }

    public int addTrack(String name) {
        Track t = new Track();
        t.name = name;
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

    public float[] mono(Clip c) {
        short[] d = data(c.file);
        float[] m = new float[c.length()];
        for (int i = 0; i < m.length; i++) m[i] = (d[(c.from + i) * 2] + d[(c.from + i) * 2 + 1]) / 65536f;
        return m;
    }

    /** Mitahiry ny vokatry ny effet ho fichier vaovao; voatahiry ny original. */
    public void replace(Clip c, float[] mono) throws IOException {
        File f = newFile(".pcm");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(f))) {
            byte[] b = new byte[4];
            for (float v : mono) {
                int s = Math.round(Math.max(-1f, Math.min(1f, v)) * 32767f);
                b[0] = b[2] = (byte) s;
                b[1] = b[3] = (byte) (s >> 8);
                out.write(b);
            }
        }
        if (c.origFile == null) { c.origFile = c.file; c.origFrom = c.from; c.origTo = c.to; }
        c.file = f.getName();
        c.from = 0;
        c.to = mono.length;
    }

    public void restore(Clip c) {
        if (c.origFile == null) return;
        c.file = c.origFile; c.from = c.origFrom; c.to = c.origTo; c.origFile = null;
    }

    public boolean split(Clip c, int pos) {
        if (pos <= c.start || pos >= c.end()) return false;
        Clip b = c.copy();
        int cut = c.from + (pos - c.start);
        b.from = cut; b.start = pos; b.origFile = null;
        c.to = cut; c.origFile = null;
        clips.add(clips.indexOf(c) + 1, b);
        return true;
    }

    public int length() {
        int n = 0;
        for (Clip c : clips) n = Math.max(n, c.end());
        return n;
    }

    public List<Clip> snapshot() {
        List<Clip> l = new ArrayList<>();
        for (Clip c : clips) {
            Clip n = c.copy();
            Track t = tracks.get(c.track);
            n.volume = t.volume; n.pan = t.pan; n.mute = t.mute; n.solo = t.solo;
            l.add(n);
        }
        return l;
    }

    /** Mampifangaro frames [pos, pos+n) ao anaty out (stéréo). */
    public void mix(List<Clip> list, int pos, int n, short[] out) {
        float[] acc = new float[n * 2];
        boolean solo = false;
        for (Clip c : list) solo |= c.solo;
        for (Clip c : list) {
            if (c.mute || (solo && !c.solo)) continue;
            int a = Math.max(pos, c.start), b = Math.min(pos + n, c.end());
            if (a >= b) continue;
            short[] d = data(c.file);
            float l = c.volume * Math.min(1f, 1f - c.pan), r = c.volume * Math.min(1f, 1f + c.pan);
            for (int i = a; i < b; i++) {
                int s = (c.from + i - c.start) * 2, o = (i - pos) * 2;
                acc[o] += d[s] * l;
                acc[o + 1] += d[s + 1] * r;
            }
        }
        for (int i = 0; i < n * 2; i++) {
            float v = acc[i] / 32768f, av = Math.abs(v);
            if (av > 0.8f) v = Math.signum(v) * (0.8f + 0.2f * (float) Math.tanh((av - 0.8f) / 0.2f));
            out[i] = (short) (v * 32767f);
        }
    }

    private String state() {
        try {
            JSONArray t = new JSONArray();
            for (Track k : tracks) {
                JSONObject o = new JSONObject();
                o.put("name", k.name); o.put("vol", k.volume); o.put("pan", k.pan);
                o.put("mute", k.mute); o.put("solo", k.solo);
                t.put(o);
            }
            JSONArray a = new JSONArray();
            for (Clip c : clips) {
                JSONObject o = new JSONObject();
                o.put("file", c.file); o.put("name", c.name); o.put("orig", c.origFile == null ? "" : c.origFile);
                o.put("start", c.start); o.put("from", c.from); o.put("to", c.to);
                o.put("ofrom", c.origFrom); o.put("oto", c.origTo); o.put("track", c.track);
                a.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("tracks", t);
            root.put("clips", a);
            root.put("video", videoFile == null ? "" : videoFile);
            root.put("vstart", videoStart);
            root.put("latency", latencyMs);
            return root.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void restoreState(String json, boolean settings) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray t = root.optJSONArray("tracks");
            JSONArray a = root.getJSONArray("clips");
            tracks.clear();
            clips.clear();
            if (t != null) for (int i = 0; i < t.length(); i++) {
                JSONObject o = t.getJSONObject(i);
                Track k = tracks.get(addTrack(o.getString("name")));
                k.volume = (float) o.getDouble("vol"); k.pan = (float) o.getDouble("pan");
                k.mute = o.getBoolean("mute"); k.solo = o.getBoolean("solo");
            }
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Clip c = new Clip();
                c.file = o.getString("file"); c.name = o.getString("name");
                c.origFile = o.getString("orig").isEmpty() ? null : o.getString("orig");
                c.start = o.getInt("start"); c.from = o.getInt("from"); c.to = o.getInt("to");
                c.origFrom = o.getInt("ofrom"); c.origTo = o.getInt("oto");
                if (t != null) c.track = o.getInt("track");
                else {
                    // Projet version 1: piste iray isaky ny clip
                    c.track = addTrack(c.name);
                    Track k = tracks.get(c.track);
                    k.volume = (float) o.getDouble("vol"); k.pan = (float) o.getDouble("pan");
                    k.mute = o.getBoolean("mute"); k.solo = o.getBoolean("solo");
                }
                clips.add(c);
            }
            videoFile = root.getString("video").isEmpty() ? null : root.getString("video");
            videoStart = root.getInt("vstart");
            if (settings) latencyMs = root.getInt("latency");
        } catch (Exception ignored) {
        }
    }

    /** Antsoina ALOHAN'ny fanovana. */
    public void push() {
        undoStack.push(state());
        while (undoStack.size() > 60) undoStack.removeLast();
        redoStack.clear();
    }

    public boolean undo() {
        if (undoStack.isEmpty()) return false;
        redoStack.push(state());
        restoreState(undoStack.pop(), false);
        save();
        return true;
    }

    public boolean redo() {
        if (redoStack.isEmpty()) return false;
        undoStack.push(state());
        restoreState(redoStack.pop(), false);
        save();
        return true;
    }

    public void save() {
        try {
            Files.write(new File(dir, "project.json").toPath(), state().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private void load() {
        try {
            File f = new File(dir, "project.json");
            if (f.exists()) restoreState(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), true);
        } catch (Exception ignored) {
        }
    }

    public void clear() {
        clips.clear();
        tracks.clear();
        undoStack.clear();
        redoStack.clear();
        targetTrack = -1;
        cache.clear();
        videoFile = null;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        save();
    }
}
