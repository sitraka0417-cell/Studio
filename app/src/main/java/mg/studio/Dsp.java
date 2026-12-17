package mg.studio;

import java.util.Arrays;

/** Fanodinana feo: Java madio, tsy mila library. */
public final class Dsp {
    public static final int SR = 44100;

    /** RBJ biquad. type: 0=high-pass, 1=peaking, 2=low shelf, 3=high shelf, 4=low-pass */
    public static double[] coef(int type, double freq, double q, double gainDb) {
        double w = 2 * Math.PI * freq / SR, cs = Math.cos(w), al = Math.sin(w) / (2 * q);
        double a = Math.pow(10, gainDb / 40);
        double b0, b1, b2, a0, a1, a2;
        switch (type) {
            case 0:
                b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = b0;
                a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al;
                break;
            case 1:
                b0 = 1 + al * a; b1 = -2 * cs; b2 = 1 - al * a;
                a0 = 1 + al / a; a1 = -2 * cs; a2 = 1 - al / a;
                break;
            case 2: {
                double sq = 2 * Math.sqrt(a) * al;
                b0 = a * ((a + 1) - (a - 1) * cs + sq);
                b1 = 2 * a * ((a - 1) - (a + 1) * cs);
                b2 = a * ((a + 1) - (a - 1) * cs - sq);
                a0 = (a + 1) + (a - 1) * cs + sq;
                a1 = -2 * ((a - 1) + (a + 1) * cs);
                a2 = (a + 1) + (a - 1) * cs - sq;
                break;
            }
            case 3: {
                double sq = 2 * Math.sqrt(a) * al;
                b0 = a * ((a + 1) + (a - 1) * cs + sq);
                b1 = -2 * a * ((a - 1) + (a + 1) * cs);
                b2 = a * ((a + 1) + (a - 1) * cs - sq);
                a0 = (a + 1) - (a - 1) * cs + sq;
                a1 = 2 * ((a - 1) - (a + 1) * cs);
                a2 = (a + 1) - (a - 1) * cs - sq;
                break;
            }
            default:
                b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = b0;
                a0 = 1 + al; a1 = -2 * cs; a2 = 1 - al;
                break;
        }
        return new double[]{b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0};
    }

    public static void biquad(float[] x, int type, double freq, double q, double gainDb) {
        double[] k = coef(type, freq, q, gainDb);
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < x.length; i++) {
            double in = x[i];
            double y = k[0] * in + k[1] * x1 + k[2] * x2 - k[3] * y1 - k[4] * y2;
            x2 = x1; x1 = in; y2 = y1; y1 = y;
            x[i] = (float) y;
        }
    }

    public static void gate(float[] x, double thresholdDb) {
        double th = Math.pow(10, thresholdDb / 20), env = 0, g = 1;
        double rel = Math.exp(-1.0 / (0.08 * SR));
        for (int i = 0; i < x.length; i++) {
            env = Math.max(Math.abs(x[i]), env * rel);
            double target = env > th ? 1 : 0.15;
            g += (target - g) * (target > g ? 0.02 : 0.0008);
            x[i] *= (float) g;
        }
    }

    public static void compress(float[] x, double thresholdDb, double ratio) {
        double env = 0;
        double att = Math.exp(-1.0 / (0.005 * SR)), rel = Math.exp(-1.0 / (0.12 * SR));
        for (int i = 0; i < x.length; i++) {
            double v = Math.abs(x[i]);
            double c = v > env ? att : rel;
            env = c * env + (1 - c) * v;
            double db = 20 * Math.log10(env + 1e-9);
            if (db > thresholdDb) x[i] *= (float) Math.pow(10, (thresholdDb - db) * (1 - 1 / ratio) / 20);
        }
    }

    public static void normalize(float[] x, float peak) {
        float m = 0;
        for (float v : x) m = Math.max(m, Math.abs(v));
        if (m < 0.001f) return;
        float g = Math.min(peak / m, 8f);
        for (int i = 0; i < x.length; i++) x[i] *= g;
    }

    public static void clean(float[] x) {
        biquad(x, 0, 90, 0.707, 0);
        biquad(x, 1, 300, 1.0, -3);
        biquad(x, 1, 3500, 0.9, 3);
        biquad(x, 1, 10000, 0.7, 2);
        gate(x, -45);
        compress(x, -18, 3);
        normalize(x, 0.9f);
    }

    static void fft(float[] re, float[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = 2 * Math.PI / len * (inverse ? 1 : -1);
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, b = a + len / 2;
                    float vr = (float) (re[b] * cr - im[b] * ci), vi = (float) (re[b] * ci + im[b] * cr);
                    re[b] = re[a] - vr; im[b] = im[a] - vi;
                    re[a] += vr; im[a] += vi;
                    double nr = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = nr;
                }
            }
        }
        if (inverse) for (int i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
    }

    /** Spectral gating. Ny tabataba dia tombanana avy amin'ireo ampahany mangina indrindra. */
    public static float[] denoise(float[] x, float amount) {
        final int n = 2048, hop = 512;
        float[] win = new float[n];
        for (int i = 0; i < n; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / n));
        int frames = x.length / hop + 4;
        float[] energy = new float[frames];
        for (int f = 0; f < frames; f++) {
            int s = (f - 3) * hop;
            double e = 0;
            for (int i = 0; i < n; i++) {
                int p = s + i;
                if (p >= 0 && p < x.length) e += x[p] * x[p];
            }
            energy[f] = (float) e;
        }
        float[] sorted = energy.clone();
        Arrays.sort(sorted);
        float limit = sorted[frames / 10 + Math.min(3, frames - frames / 10 - 1)];
        float[] noise = new float[n / 2 + 1];
        float[] re = new float[n], im = new float[n];
        int count = 0;
        for (int f = 3; f < frames - 4; f++) {
            if (energy[f] > limit || energy[f] <= 0) continue;
            load(x, (f - 3) * hop, win, re, im);
            fft(re, im, false);
            for (int k = 0; k <= n / 2; k++) noise[k] += (float) Math.hypot(re[k], im[k]);
            count++;
        }
        if (count == 0) return x.clone();
        for (int k = 0; k <= n / 2; k++) noise[k] /= count;

        float[] out = new float[x.length];
        float[] prev = new float[n / 2 + 1];
        Arrays.fill(prev, 1f);
        for (int f = 0; f < frames; f++) {
            int s = (f - 3) * hop;
            load(x, s, win, re, im);
            fft(re, im, false);
            for (int k = 0; k <= n / 2; k++) {
                float mag = (float) Math.hypot(re[k], im[k]) + 1e-9f;
                float g = Math.max(0.08f, 1f - amount * noise[k] / mag);
                g = g > prev[k] ? g : 0.6f * prev[k] + 0.4f * g;
                prev[k] = g;
                re[k] *= g; im[k] *= g;
                if (k > 0 && k < n / 2) { re[n - k] *= g; im[n - k] *= g; }
            }
            fft(re, im, true);
            for (int i = 0; i < n; i++) {
                int p = s + i;
                if (p >= 0 && p < out.length) out[p] += re[i] * win[i] / 1.5f;
            }
        }
        return out;
    }

    private static void load(float[] x, int s, float[] win, float[] re, float[] im) {
        for (int i = 0; i < re.length; i++) {
            int p = s + i;
            re[i] = p >= 0 && p < x.length ? x[p] * win[i] : 0;
            im[i] = 0;
        }
    }

    /** YIN amin'ny signal nahena in-4. Mamerina ny période (samples) isaky ny hop, 0 = tsy misy nota. */
    static float[] periods(float[] x, int hop) {
        final int d = 4, w = 512, minT = 11, maxT = 160;
        float[] low = new float[x.length / d];
        for (int i = 0; i < low.length; i++)
            low[i] = (x[i * d] + x[i * d + 1] + x[i * d + 2] + x[i * d + 3]) / 4f;
        float[] res = new float[x.length / hop + 1];
        float[] cm = new float[maxT + 2];
        for (int f = 0; f < res.length; f++) {
            int s = f * hop / d;
            if (s + w + maxT + 2 >= low.length) break;
            double energy = 0;
            for (int i = 0; i < w; i++) energy += low[s + i] * low[s + i];
            if (energy / w < 1e-5) continue;
            double sum = 0;
            cm[0] = 1;
            for (int t = 1; t <= maxT + 1; t++) {
                double diff = 0;
                for (int i = 0; i < w; i++) {
                    float v = low[s + i] - low[s + i + t];
                    diff += v * v;
                }
                sum += diff;
                cm[t] = sum > 0 ? (float) (diff * t / sum) : 1;
            }
            for (int t = minT; t <= maxT; t++) {
                if (cm[t] < 0.15f) {
                    while (t < maxT && cm[t + 1] < cm[t]) t++;
                    float a = cm[t - 1], b = cm[t], c = cm[t + 1], den = a - 2 * b + c;
                    float shift = den != 0 ? 0.5f * (a - c) / den : 0;
                    res[f] = (t + shift) * d;
                    break;
                }
            }
        }
        return res;
    }

    static double nearest(double midi, int key, boolean[] scale) {
        double best = midi, dist = 99;
        for (int n = (int) midi - 3; n <= (int) midi + 3; n++) {
            if (!scale[((n - key) % 12 + 12) % 12]) continue;
            if (Math.abs(n - midi) < dist) { dist = Math.abs(n - midi); best = n; }
        }
        return best;
    }

    /** scale: 0=chromatique, 1=majeur, 2=mineur. strength 0..1. TD-PSOLA. */
    public static float[] autotune(float[] x, int key, int scale, float strength) {
        boolean[] notes = new boolean[12];
        int[][] sets = {{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}, {0, 2, 4, 5, 7, 9, 11}, {0, 2, 3, 5, 7, 8, 10}};
        for (int i : sets[scale]) notes[i] = true;
        final int hop = 512, unvoiced = 220;
        float[] per = periods(x, hop);

        int[] marks = new int[x.length / 40 + 2];
        int m = 0;
        for (int p = 0; p < x.length && m < marks.length; ) {
            marks[m++] = p;
            float t = per[Math.min(per.length - 1, p / hop)];
            if (t <= 0) { p += unvoiced; continue; }
            int from = p + (int) (t * 0.8f), to = Math.min(x.length - 1, p + (int) (t * 1.2f));
            int best = p + (int) t;
            float bv = -2;
            for (int i = from; i <= to; i++) if (x[i] > bv) { bv = x[i]; best = i; }
            p = Math.max(best, p + 20);
        }

        float[] out = new float[x.length], norm = new float[x.length];
        int a = 0;
        double s = 0, ratio = 1;
        while (s < x.length && m > 0) {
            while (a + 1 < m && Math.abs(marks[a + 1] - s) <= Math.abs(marks[a] - s)) a++;
            float t = per[Math.min(per.length - 1, marks[a] / hop)];
            double target = 1;
            if (t > 0) {
                double midi = 69 + 12 * Math.log(SR / t / 440.0) / Math.log(2);
                target = Math.pow(2, (nearest(midi, key, notes) - midi) * strength / 12);
            } else t = unvoiced;
            ratio += (target - ratio) * (0.15 + 0.85 * strength * strength);
            int half = (int) t;
            int center = (int) s;
            for (int i = -half; i < half; i++) {
                int src = marks[a] + i, dst = center + i;
                if (src < 0 || src >= x.length || dst < 0 || dst >= x.length) continue;
                float wv = (float) (0.5 + 0.5 * Math.cos(Math.PI * i / half));
                out[dst] += x[src] * wv;
                norm[dst] += wv;
            }
            s += Math.max(20, t / ratio);
        }
        for (int i = 0; i < out.length; i++) out[i] = norm[i] > 0.2f ? out[i] / norm[i] : out[i];
        return out;
    }

    public static float[] echo(float[] x, int delayMs, float feedback) {
        int d = SR * delayMs / 1000;
        float[] out = Arrays.copyOf(x, x.length + d * 4);
        for (int i = d; i < out.length; i++) out[i] += out[i - d] * feedback;
        return out;
    }

    public static float[] reverb(float[] x, float wet) {
        float[] out = Arrays.copyOf(x, x.length + SR * 3 / 2);
        float[] sum = new float[out.length];
        for (int delay : new int[]{1557, 1617, 1491, 1422, 1277, 1356}) {
            float[] buf = new float[delay];
            float store = 0;
            for (int i = 0, p = 0; i < out.length; i++) {
                float y = buf[p];
                store = y * 0.75f + store * 0.25f;
                buf[p] = out[i] + store * 0.82f;
                sum[i] += y / 6f;
                if (++p == delay) p = 0;
            }
        }
        for (int delay : new int[]{556, 441, 341}) {
            float[] buf = new float[delay];
            for (int i = 0, p = 0; i < sum.length; i++) {
                float b = buf[p], y = b - sum[i];
                buf[p] = sum[i] + b * 0.5f;
                sum[i] = y;
                if (++p == delay) p = 0;
            }
        }
        for (int i = 0; i < out.length; i++) out[i] += sum[i] * wet;
        return out;
    }

    /** Time-stretch WSOLA. ratio > 1 = lava kokoa (miadana). Ny canal rehetra mitovy ny fanitsiana. */
    public static float[][] stretch(float[][] x, double ratio) {
        int ch = x.length, n = x[0].length;
        final int win = 2048, hs = win / 2, tol = 512;
        double ha = hs / ratio;
        int fin = Math.max(1, (int) (n * ratio));
        int outLen = fin + win;
        float[][] out = new float[ch][outLen];
        float[] w = new float[win];
        for (int i = 0; i < win; i++) w[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / win));
        float[] g = new float[n];
        for (int i = 0; i < n; i++) {
            float s = 0;
            for (int c = 0; c < ch; c++) s += x[c][i];
            g[i] = s / ch;
        }
        int dn = n / 4;
        float[] g4 = new float[dn];
        for (int i = 0; i < dn; i++) g4[i] = (g[4 * i] + g[4 * i + 1] + g[4 * i + 2] + g[4 * i + 3]) / 4f;
        final int win4 = win / 4, tolD = tol / 4;
        int prev = 0;
        for (int k = 0; ; k++) {
            int outPos = k * hs;
            if (outPos >= fin) break;
            int nominal = (int) Math.round(k * ha);
            int pos = nominal;
            if (k > 0) {
                int target = prev + hs;
                int tl = target / 4, nl = nominal / 4;
                if (tl + win4 <= dn) {
                    double best = -1e30;
                    int bd = 0;
                    for (int d = -tolD; d <= tolD; d++) {
                        int cand = nl + d;
                        if (cand < 0 || cand + win4 > dn) continue;
                        double c = 0;
                        for (int i = 0; i < win4; i++) c += g4[cand + i] * g4[tl + i];
                        if (c > best) { best = c; bd = d; }
                    }
                    pos = (nl + bd) * 4;
                    if (target + win <= n) {
                        best = -1e30;
                        int bp = pos;
                        for (int e = -4; e <= 4; e++) {
                            int cand = pos + e;
                            if (cand < 0 || cand + win > n) continue;
                            double c = 0;
                            for (int i = 0; i < win; i += 2) c += g[cand + i] * g[target + i];
                            if (c > best) { best = c; bp = cand; }
                        }
                        pos = bp;
                    }
                }
            }
            if (pos < 0) pos = 0;
            if (pos >= n) break;
            int len = Math.min(win, n - pos);
            for (int c = 0; c < ch; c++)
                for (int i = 0; i < len && outPos + i < outLen; i++) out[c][outPos + i] += x[c][pos + i] * w[i];
            prev = pos;
        }
        float[][] res = new float[ch][];
        for (int c = 0; c < ch; c++) res[c] = Arrays.copyOf(out[c], fin);
        return res;
    }

    public static float[] resample(float[] y, double rate) {
        int m = Math.max(1, (int) (y.length / rate));
        float[] o = new float[m];
        for (int i = 0; i < m; i++) {
            double p = i * rate;
            int a = (int) p;
            if (a >= y.length) break;
            float f = (float) (p - a), v0 = y[a], v1 = a + 1 < y.length ? y[a + 1] : 0;
            o[i] = v0 + (v1 - v0) * f;
        }
        return o;
    }

    /** Manova ny tonalité (semitons) nefa mitazona ny halavan'ny feo. */
    public static float[][] transpose(float[][] x, double semitones) {
        double r = Math.pow(2, semitones / 12);
        float[][] s = stretch(x, r);
        float[][] o = new float[x.length][];
        for (int c = 0; c < x.length; c++) o[c] = resample(s[c], r);
        return o;
    }

    /** Mitady ny tonalité sy gamme (1 = majeur, 2 = mineur). */
    public static int[] detectKey(float[] x) {
        float[] per = periods(x, 512);
        double[] hist = new double[12];
        for (float t : per) {
            if (t <= 0) continue;
            double midi = 69 + 12 * Math.log(SR / t / 440.0) / Math.log(2);
            hist[(int) (((Math.round(midi) % 12) + 12) % 12)]++;
        }
        int[] major = {0, 2, 4, 5, 7, 9, 11}, minor = {0, 2, 3, 5, 7, 8, 10};
        double best = -1e18;
        int bk = 0, bs = 1;
        for (int s = 1; s <= 2; s++)
            for (int k = 0; k < 12; k++) {
                boolean[] in = new boolean[12];
                for (int d : s == 1 ? major : minor) in[(k + d) % 12] = true;
                double score = 0;
                for (int p = 0; p < 12; p++) score += in[p] ? hist[p] : -hist[p];
                score += hist[k] * 0.5 + hist[(k + 7) % 12] * 0.25;
                if (score > best + 1e-9) { best = score; bk = k; bs = s; }
            }
        return new int[]{bk, bs};
    }
}
