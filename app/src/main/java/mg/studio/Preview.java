package mg.studio;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Prévisualisation: mihodina ny ampahany 5 segondra amin'ny piste miaraka amin'ny effet, mihatsara mivantana. */
public final class Preview {
    private final AudioManager am;
    private final Project project;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile short[] data;
    private volatile int gen;
    private Thread thread;
    private float[] dry;
    private short[] others;
    private int frames;
    private static final int TAIL = Dsp.SR;

    public Preview(Context c, Project p) {
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        project = p;
    }

    public boolean isRunning() { return running; }

    /** Mamerina false raha foana ny feo ao amin'ny ampahany. */
    public boolean start(int ti, int from, int len, boolean withOthers, List<Fx> chain) {
        stop();
        float[] d = project.dry(ti, from, len);
        boolean any = false;
        for (float v : d) if (v != 0) { any = true; break; }
        if (!any) return false;
        dry = d;
        frames = len;
        others = null;
        if (withOthers) {
            Mixer m = project.mixerWithout(ti);
            m.preload();
            short[] o = new short[(len + TAIL) * 2];
            m.mix(from, len + TAIL, o);
            others = o;
        }
        data = null;
        running = true;
        update(chain);
        thread = new Thread(() -> {
            AudioTrack t = Engine.newTrack(am, false, 1024);
            short[] chunk = new short[2048];
            int idx = 0;
            t.play();
            while (running) {
                short[] cur = data;
                if (cur == null) {
                    Arrays.fill(chunk, (short) 0);
                    t.write(chunk, 0, chunk.length);
                    continue;
                }
                if (idx >= cur.length) idx = 0;
                int n = Math.min(chunk.length, cur.length - idx);
                System.arraycopy(cur, idx, chunk, 0, n);
                t.write(chunk, 0, n);
                idx += n;
            }
            try { t.stop(); } catch (Exception ignored) { }
            t.release();
        });
        thread.start();
        return true;
    }

    /** Averina kajiana amin'ny réglage vaovao (ny asa taloha dia tsy raharahaina). */
    public void update(List<Fx> chain) {
        final List<Fx> copy = new ArrayList<>();
        for (Fx f : chain) copy.add(f.copy());
        final int g = ++gen;
        worker.execute(() -> {
            if (!running) return;
            try {
                short[] r = render(copy);
                if (g == gen && running) data = r;
            } catch (Throwable ignored) {
            }
        });
    }

    public void stop() {
        running = false;
        gen++;
        try {
            if (thread != null) thread.join();
        } catch (InterruptedException ignored) {
        }
        thread = null;
    }

    private short[] render(List<Fx> chain) {
        int n = frames + TAIL;
        float[] a = new float[n * 2];
        System.arraycopy(dry, 0, a, 0, Math.min(dry.length, a.length));
        boolean off = false;
        for (Fx f : chain) off |= f.on && f.offline();
        if (off) {
            float[] m = new float[frames];
            for (int i = 0; i < frames; i++) m[i] = (dry[2 * i] + dry[2 * i + 1]) / 65536f;
            m = Project.applyOffline(m, chain);
            for (int i = 0; i < frames && i < m.length; i++) {
                a[2 * i] = m[i] * 32768f;
                a[2 * i + 1] = m[i] * 32768f;
            }
        }
        TrackFx fx = new TrackFx(chain);
        if (!fx.isEmpty()) fx.process(a, n);
        short[] out = new short[n * 2];
        for (int i = 0; i < n * 2; i++) {
            float v = a[i] + (others != null ? others[i] : 0);
            float x = v / 32768f, ax = Math.abs(x);
            if (ax > 0.8f) x = Math.signum(x) * (0.8f + 0.2f * (float) Math.tanh((ax - 0.8f) / 0.2f));
            out[i] = (short) (x * 32767f);
        }
        return out;
    }
}
