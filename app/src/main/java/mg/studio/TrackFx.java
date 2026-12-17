package mg.studio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Effet mivantana (live) amin'ny piste. Feo stéréo mifandimby, ambaratonga ±32768. */
final class TrackFx {
    private interface Stage {
        void process(float[] a, int n);
        void reset();
    }

    private final List<Stage> stages = new ArrayList<>();
    private boolean tail;

    TrackFx(List<Fx> chain) {
        Fx[] by = new Fx[Fx.COUNT];
        for (Fx f : chain) if (f.on && !f.offline()) by[f.type] = f;
        if (by[Fx.HP] != null) stages.add(new Bq(new double[][]{Dsp.coef(0, by[Fx.HP].p[0], 0.707, 0)}));
        if (by[Fx.EQ] != null) {
            float[] g = by[Fx.EQ].p;
            List<double[]> c = new ArrayList<>();
            if (g[0] != 0) c.add(Dsp.coef(2, 100, 0.707, g[0]));
            if (g[1] != 0) c.add(Dsp.coef(1, 1000, 0.9, g[1]));
            if (g[2] != 0) c.add(Dsp.coef(3, 8000, 0.707, g[2]));
            if (!c.isEmpty()) stages.add(new Bq(c.toArray(new double[0][])));
        }
        if (by[Fx.GATE] != null) stages.add(new Gate(by[Fx.GATE].p[0]));
        if (by[Fx.COMP] != null) stages.add(new Comp(by[Fx.COMP].p[0], by[Fx.COMP].p[1], by[Fx.COMP].p[2]));
        if (by[Fx.GAIN] != null && by[Fx.GAIN].p[0] != 0) stages.add(new Amp(by[Fx.GAIN].p[0]));
        if (by[Fx.ECHO] != null) {
            stages.add(new Echo(by[Fx.ECHO].p[0], by[Fx.ECHO].p[1], by[Fx.ECHO].p[2]));
            tail = true;
        }
        if (by[Fx.REVERB] != null && by[Fx.REVERB].p[0] > 0) {
            stages.add(new Reverb(by[Fx.REVERB].p[0], by[Fx.REVERB].p[1]));
            tail = true;
        }
    }

    boolean isEmpty() { return stages.isEmpty(); }

    boolean hasTail() { return tail; }

    void process(float[] a, int n) {
        for (Stage s : stages) s.process(a, n);
    }

    void reset() {
        for (Stage s : stages) s.reset();
    }

    private static final class Bq implements Stage {
        final double[][] c;
        final double[][][] s;

        Bq(double[][] c) {
            this.c = c;
            s = new double[c.length][2][4];
        }

        public void process(float[] a, int n) {
            for (int k = 0; k < c.length; k++) {
                double[] q = c[k];
                for (int ch = 0; ch < 2; ch++) {
                    double[] st = s[k][ch];
                    double x1 = st[0], x2 = st[1], y1 = st[2], y2 = st[3];
                    for (int i = ch; i < n * 2; i += 2) {
                        double in = a[i];
                        double y = q[0] * in + q[1] * x1 + q[2] * x2 - q[3] * y1 - q[4] * y2;
                        x2 = x1; x1 = in; y2 = y1; y1 = y;
                        a[i] = (float) y;
                    }
                    st[0] = x1; st[1] = x2; st[2] = y1; st[3] = y2;
                }
            }
        }

        public void reset() {
            for (double[][] x : s) for (double[] y : x) Arrays.fill(y, 0);
        }
    }

    private static final class Gate implements Stage {
        final double th, rel = Math.exp(-1.0 / (0.08 * Dsp.SR));
        double env, g = 1;

        Gate(float db) { th = Math.pow(10, db / 20); }

        public void process(float[] a, int n) {
            for (int i = 0; i < n; i++) {
                double v = Math.max(Math.abs(a[2 * i]), Math.abs(a[2 * i + 1])) / 32768.0;
                env = Math.max(v, env * rel);
                double target = env > th ? 1 : 0.15;
                g += (target - g) * (target > g ? 0.02 : 0.0008);
                a[2 * i] *= (float) g;
                a[2 * i + 1] *= (float) g;
            }
        }

        public void reset() { env = 0; g = 1; }
    }

    private static final class Comp implements Stage {
        final double thr, ratio, makeup, att = Math.exp(-1.0 / (0.005 * Dsp.SR)), rel = Math.exp(-1.0 / (0.12 * Dsp.SR));
        double env;

        Comp(float thr, float ratio, float makeupDb) {
            this.thr = thr;
            this.ratio = Math.max(1, ratio);
            this.makeup = Math.pow(10, makeupDb / 20);
        }

        public void process(float[] a, int n) {
            for (int i = 0; i < n; i++) {
                double v = Math.max(Math.abs(a[2 * i]), Math.abs(a[2 * i + 1])) / 32768.0;
                double c = v > env ? att : rel;
                env = c * env + (1 - c) * v;
                double db = 20 * Math.log10(env + 1e-9), gain = makeup;
                if (db > thr) gain *= Math.pow(10, (thr - db) * (1 - 1 / ratio) / 20);
                a[2 * i] *= (float) gain;
                a[2 * i + 1] *= (float) gain;
            }
        }

        public void reset() { env = 0; }
    }

    private static final class Amp implements Stage {
        final float g;

        Amp(float db) { g = (float) Math.pow(10, db / 20); }

        public void process(float[] a, int n) {
            for (int i = 0; i < n * 2; i++) a[i] *= g;
        }

        public void reset() { }
    }

    private static final class Echo implements Stage {
        final float[][] buf;
        final float fb, mix;
        int p;

        Echo(float ms, float fbPct, float mixPct) {
            buf = new float[2][Math.max(100, (int) (ms * Dsp.SR / 1000))];
            fb = Math.min(0.9f, fbPct / 100f);
            mix = mixPct / 100f;
        }

        public void process(float[] a, int n) {
            int len = buf[0].length;
            for (int i = 0; i < n; i++) {
                for (int ch = 0; ch < 2; ch++) {
                    float in = a[2 * i + ch], d = buf[ch][p];
                    buf[ch][p] = in + fb * d;
                    a[2 * i + ch] = in + mix * d;
                }
                if (++p == len) p = 0;
            }
        }

        public void reset() {
            Arrays.fill(buf[0], 0);
            Arrays.fill(buf[1], 0);
            p = 0;
        }
    }

    private static final class Reverb implements Stage {
        static final int[] C = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617}, A = {556, 441, 341, 225};
        final float[][] comb = new float[8][], ap = new float[4][];
        final int[] cp = new int[8], app = new int[4];
        final float[] store = new float[8];
        final float fb, inGain, wet;

        Reverb(float wetPct, float sizePct) {
            float sz = sizePct / 100f;
            fb = 0.74f + 0.2f * sz;
            inGain = 1f - fb;
            wet = wetPct / 100f * 1.2f;
            float sc = 0.7f + 0.6f * sz;
            for (int j = 0; j < 8; j++) comb[j] = new float[Math.max(50, (int) (C[j] * sc))];
            for (int j = 0; j < 4; j++) ap[j] = new float[A[j]];
        }

        public void process(float[] a, int n) {
            for (int i = 0; i < n; i++) {
                float x = (a[2 * i] + a[2 * i + 1]) * 0.5f * inGain, sum = 0;
                for (int j = 0; j < 8; j++) {
                    float[] b = comb[j];
                    int p = cp[j];
                    float y = b[p];
                    store[j] = y * 0.75f + store[j] * 0.25f;
                    b[p] = x + store[j] * fb;
                    sum += y;
                    if (++p == b.length) p = 0;
                    cp[j] = p;
                }
                sum /= 8f;
                for (int j = 0; j < 4; j++) {
                    float[] b = ap[j];
                    int p = app[j];
                    float bb = b[p], y = bb - sum;
                    b[p] = sum + bb * 0.5f;
                    sum = y;
                    if (++p == b.length) p = 0;
                    app[j] = p;
                }
                a[2 * i] += sum * wet;
                a[2 * i + 1] += sum * wet;
            }
        }

        public void reset() {
            for (float[] b : comb) Arrays.fill(b, 0);
            for (float[] b : ap) Arrays.fill(b, 0);
            Arrays.fill(cp, 0);
            Arrays.fill(app, 0);
            Arrays.fill(store, 0);
        }
    }
}
