package mg.studio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Mampifangaro ny piste rehetra miaraka amin'ny effet, volume, pan sy master. Snapshot an'ny projet. */
public final class Mixer {
    private final Project project;
    private final Project.Clip[] clips;
    private final Project.Track[] tracks;
    private final String[] src;
    private final TrackFx[] fx;
    private final float master;
    private final boolean solo;
    private final int only, skip;
    private float[][] bufs;
    private float[] sum;
    private int expect = Integer.MIN_VALUE;
    public volatile float peak;
    public int pending;

    Mixer(Project p, int only) { this(p, only, -1); }

    Mixer(Project p, int only, int skip) {
        project = p;
        this.only = only;
        this.skip = skip;
        master = p.master;
        List<Project.Track> tl = new ArrayList<>();
        boolean s = false;
        for (Project.Track t : p.tracks) {
            tl.add(t.copy());
            s |= t.solo;
        }
        solo = s;
        tracks = tl.toArray(new Project.Track[0]);
        clips = new Project.Clip[p.clips.size()];
        src = new String[clips.length];
        String[] keys = new String[tracks.length];
        for (int i = 0; i < tracks.length; i++) keys[i] = Project.offlineKey(tracks[i]);
        for (int i = 0; i < clips.length; i++) {
            clips[i] = p.clips.get(i).copy();
            String k = keys[clips[i].track];
            if (k.isEmpty()) src[i] = clips[i].file;
            else {
                if (!p.isRendered(clips[i].file, k)) pending++;
                src[i] = p.renderedOr(clips[i].file, k);
            }
        }
        fx = new TrackFx[tracks.length];
        for (int i = 0; i < tracks.length; i++) {
            TrackFx f = new TrackFx(tracks[i].fx);
            fx[i] = f.isEmpty() ? null : f;
        }
    }

    public void preload() {
        for (String s : src) project.data(s);
    }

    private void reset() {
        for (TrackFx f : fx) if (f != null) f.reset();
    }

    /** Mameno out (stéréo, n frames) manomboka amin'ny frame 'pos'. */
    public void mix(int pos, int n, short[] out) {
        if (pos != expect) reset();
        expect = pos + n;
        int len = n * 2;
        if (sum == null || sum.length != len) {
            sum = new float[len];
            bufs = new float[tracks.length][len];
        }
        Arrays.fill(sum, 0);
        for (int ti = 0; ti < tracks.length; ti++) {
            Project.Track t = tracks[ti];
            boolean audible = ti != skip && (only >= 0 ? ti == only : !(t.mute || (solo && !t.solo)));
            if (!audible) continue;
            float[] acc = bufs[ti];
            boolean used = false;
            for (int ci = 0; ci < clips.length; ci++) {
                Project.Clip c = clips[ci];
                if (c.track != ti) continue;
                int a = Math.max(pos, c.start), b = Math.min(pos + n, c.end());
                if (a >= b) continue;
                if (!used) { Arrays.fill(acc, 0); used = true; }
                short[] d = project.data(src[ci]);
                int cl = c.length();
                for (int i = a; i < b; i++) {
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
            TrackFx f = fx[ti];
            if (!used) {
                if (f == null || !f.hasTail()) continue;
                Arrays.fill(acc, 0);
            }
            if (f != null) f.process(acc, n);
            float l = t.volume * Math.min(1f, 1f - t.pan), r = t.volume * Math.min(1f, 1f + t.pan);
            for (int i = 0; i < len; i += 2) {
                sum[i] += acc[i] * l;
                sum[i + 1] += acc[i + 1] * r;
            }
        }
        float pk = 0;
        for (int i = 0; i < len; i++) {
            float v = sum[i] / 32768f * master, av = Math.abs(v);
            if (av > 0.8f) v = Math.signum(v) * (0.8f + 0.2f * (float) Math.tanh((av - 0.8f) / 0.2f));
            pk = Math.max(pk, Math.abs(v));
            out[i] = (short) (v * 32767f);
        }
        peak = pk;
    }
}
