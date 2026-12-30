package mg.studio;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Arrays;

/** Mamerina ny mix, mandraikitra, mandre ny feo ao amin'ny casque, metronome, loop. */
public final class Engine {
    private static final int MASK = (1 << 15) - 1;
    private final AudioManager am;
    private final Project project;
    private volatile boolean running;
    private volatile int position;
    private volatile float level, inLevel;
    private volatile boolean monitoring;
    private volatile float[] peaks = new float[4096];
    private volatile int peakN, recCountIn;
    private volatile float recMax;
    private int accN, accPk;
    private Thread player, recorder;
    private File recFile;
    private int recStart, recSkip;
    public volatile long audioStartNanos;
    public volatile int pending;
    private final short[] ring = new short[MASK + 1];
    private volatile long ringW, ringR;
    private int clickLeft;
    private volatile boolean direct, monOk;
    private double clickPhase, clickHz;

    public Engine(Context c, Project p) {
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        project = p;
    }

    public boolean isRunning() { return running; }
    public boolean isRecording() { return recFile != null; }
    public boolean monitoring() { return monitoring; }
    public boolean directMonitor() { return direct; }

    /** Ataovy mihatra avy hatrany ny on/off sy ny volume an'ny retour (rehefa mandray feo). */
    public void applyMonitor() {
        monitoring = monOk && Settings.monitor;
        if (direct) Retour.set(Settings.monitor, Settings.monitorPct / 100f);
    }
    public int position() { return position; }
    public float level() { return level; }
    public float inLevel() { return inLevel; }

    private static short sat(int v) { return (short) Math.max(-32768, Math.min(32767, v)); }

    static AudioTrack newTrack(AudioManager am, boolean lowLatency, int block) {
        int min = AudioTrack.getMinBufferSize(Dsp.SR, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(Dsp.SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min, block * 8))
                .setPerformanceMode(lowLatency ? AudioTrack.PERFORMANCE_MODE_LOW_LATENCY : AudioTrack.PERFORMANCE_MODE_NONE)
                .build();
        AudioDeviceInfo od = Devices.find(am, Settings.outputId, false);
        if (od != null) t.setPreferredDevice(od);
        return t;
    }

    @SuppressLint("MissingPermission")
    private AudioRecord newRecord() {
        int min = AudioRecord.getMinBufferSize(Dsp.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int source = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
                ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        AudioRecord r;
        try {
            r = new AudioRecord.Builder()
                    .setAudioSource(source)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(Dsp.SR)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(Math.max(min, 4096))
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Tsy afaka mampiasa micro");
        }
        if (r.getState() != AudioRecord.STATE_INITIALIZED) {
            r.release();
            throw new IllegalStateException("Tsy afaka mampiasa micro");
        }
        AudioDeviceInfo id = Devices.find(am, Settings.inputId, true);
        if (id != null) r.setPreferredDevice(id);
        return r;
    }

    public void start(int from, boolean record) { start(from, record, true); }

    public void start(final int from, final boolean record, boolean useCountIn) {
        stop();
        final Mixer mixer = project.mixer(-1);
        mixer.preload();
        pending = mixer.pending;
        final int end = project.length() + project.tail();
        final boolean loop = !record && project.loopOn && project.loopEnd > project.loopStart + Dsp.SR / 10;
        final boolean click = Settings.metronome;
        final double beat = 60.0 / Math.max(30, Math.min(300, project.bpm)) * Dsp.SR;
        final int countIn = record && useCountIn ? (int) (Settings.countIn * 4 * beat) : 0;
        final boolean mon = record && Devices.monitorSafe(am, Settings.outputId);
        monOk = mon;
        direct = false;
        monitoring = mon && Settings.monitor;
        TrackFx mf = null;
        if (mon && project.targetTrack >= 0 && project.targetTrack < project.tracks.size()) {
            Project.Track mt = project.tracks.get(project.targetTrack);
            if (!mt.fx.isEmpty()) {
                TrackFx f = new TrackFx(mt.fx);
                if (!f.isEmpty()) mf = f;
            }
        }
        final TrackFx monFx = mf;
        final int block = (record || mon) ? 512 : 1024;
        final AudioTrack track = newTrack(am, record || mon, block);
        AudioRecord rec = null;
        if (record) {
            try {
                rec = newRecord();
            } catch (RuntimeException e) {
                track.release();
                monitoring = false;
                throw e;
            }
            recFile = project.newFile(".pcm");
            recStart = from;
            recSkip = countIn + Settings.latencyMs * Dsp.SR / 1000;
        }
        if (mon && Settings.monitorMode == 0 && Retour.available()) {
            AudioDeviceInfo din = Devices.find(am, Settings.inputId, true);
            AudioDeviceInfo dout = Devices.find(am, Settings.outputId, false);
            int src = "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)) ? 9 : 6;
            direct = Retour.start(din != null ? din.getId() : 0, dout != null ? dout.getId() : 0, src);
            if (direct) Retour.set(Settings.monitor, Settings.monitorPct / 100f);
        }
        ringR = ringW;
        clickLeft = 0;
        peaks = new float[4096];
        peakN = 0;
        recMax = 0;
        accN = 0;
        accPk = 0;
        recCountIn = countIn;
        running = true;
        if (rec != null) {
            final AudioRecord r = rec;
            final File file = recFile;
            final float gain = Settings.gainPct / 100f;
            r.startRecording();
            audioStartNanos = System.nanoTime();
            recorder = new Thread(() -> {
                short[] in = new short[256];
                byte[] out = new byte[256 * 4];
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(file))) {
                    while (running) {
                        int n = r.read(in, 0, in.length);
                        if (n <= 0) continue;
                        long w = ringW;
                        int pk = 0;
                        for (int i = 0; i < n; i++) {
                            int v = Math.max(-32768, Math.min(32767, Math.round(in[i] * gain)));
                            pk = Math.max(pk, Math.abs(v));
                            accPk = Math.max(accPk, Math.abs(v));
                            if (++accN == 441) {
                                addPeak(accPk / 32768f);
                                accN = 0;
                                accPk = 0;
                            }
                            out[i * 4] = out[i * 4 + 2] = (byte) v;
                            out[i * 4 + 1] = out[i * 4 + 3] = (byte) (v >> 8);
                            if (mon && !direct && Settings.monitor) ring[(int) ((w + i) & MASK)] = (short) v;
                        }
                        if (mon && !direct && Settings.monitor) ringW = w + n;
                        inLevel = Math.max(pk / 32768f, inLevel * 0.85f);
                        os.write(out, 0, n * 4);
                    }
                } catch (Exception e) {
                    running = false;
                } finally {
                    try { r.stop(); } catch (Exception ignored) { }
                    r.release();
                }
            });
            recorder.start();
        }
        player = new Thread(() -> {
            short[] buf = new short[block * 2];
            float[] fxBuf = new float[block * 2];
            int tpos = from;
            long t = -countIn;
            track.play();
            while (running) {
                int n = block;
                if (t < 0) {
                    n = (int) Math.min(block, -t);
                    Arrays.fill(buf, 0, n * 2, (short) 0);
                } else {
                    if (loop && tpos + n > project.loopEnd) n = Math.max(1, project.loopEnd - tpos);
                    else if (!record && !loop && tpos >= end) break;
                    mixer.mix(tpos, n, buf);
                }
                long g = t < 0 ? from + t : tpos;
                if (click) clicks(buf, n, g, beat);
                if (mon && !direct && Settings.monitor) addMonitor(buf, n, monFx, fxBuf);
                int pk = 0;
                for (int i = 0; i < n * 2; i++) pk = Math.max(pk, Math.abs((int) buf[i]));
                level = Math.max(pk / 32768f, level * 0.85f);
                track.write(buf, 0, n * 2);
                if (t < 0) t += n;
                else {
                    t += n;
                    tpos += n;
                    if (loop && tpos >= project.loopEnd) tpos = project.loopStart;
                }
                position = t < 0 ? from : tpos;
            }
            try { track.stop(); } catch (Exception ignored) { }
            track.release();
            if (!record) running = false;
        });
        player.start();
    }

    private void clicks(short[] buf, int n, long g, double beat) {
        double next = (Math.floor((g - 1) / beat) + 1) * beat;
        for (int i = 0; i < n; i++) {
            if (g + i >= next) {
                long k = Math.round(next / beat);
                clickLeft = 2200;
                clickHz = Math.floorMod(k, 4L) == 0 ? 1600 : 1000;
                clickPhase = 0;
                next += beat;
            }
            if (clickLeft > 0) {
                double a = clickLeft / 2200.0;
                int v = (int) (Math.sin(clickPhase) * a * a * 14000);
                clickPhase += 2 * Math.PI * clickHz / Dsp.SR;
                clickLeft--;
                buf[2 * i] = sat(buf[2 * i] + v);
                buf[2 * i + 1] = sat(buf[2 * i + 1] + v);
            }
        }
    }

    /** Mampiditra ny feon'ny micro (miaraka amin'ny effet an'ny piste) ao amin'ny mix. */
    private void addMonitor(short[] buf, int n, TrackFx fx, float[] tmp) {
        float mv = Settings.monitorPct / 100f;
        long w = ringW, r = ringR;
        long avail = w - r;
        if (avail > 1024) { r = w - 512; avail = 512; }
        int m = (int) Math.min(avail, n);
        if (m <= 0) { ringR = r; return; }
        for (int i = 0; i < m; i++) {
            float v = ring[(int) ((r + i) & MASK)] * mv;
            tmp[2 * i] = v;
            tmp[2 * i + 1] = v;
        }
        if (fx != null) fx.process(tmp, m);
        for (int i = 0; i < m; i++) {
            buf[2 * i] = sat(buf[2 * i] + Math.round(tmp[2 * i]));
            buf[2 * i + 1] = sat(buf[2 * i + 1] + Math.round(tmp[2 * i + 1]));
        }
        ringR = r + m;
    }

    private void addPeak(float v) {
        int n = peakN;
        float[] p = peaks;
        if (n == p.length) {
            p = Arrays.copyOf(p, n * 2);
            peaks = p;
        }
        p[n] = v;
        peakN = n + 1;
        if (v > recMax) recMax = v;
    }

    /** Haavon'ny feo isaky ny 10 ms (ho an'ny graph mivantana). */
    public float[] peaks() { return peaks; }
    public int peakCount() { return peakN; }
    public int countInFrames() { return recCountIn; }
    public float recMax() { return recMax; }

    /** Mampiato; raha nandraikitra dia mamerina ilay clip vaovao. */
    public Project.Clip stop() {
        running = false;
        try {
            if (player != null) player.join();
            if (recorder != null) recorder.join();
        } catch (InterruptedException ignored) {
        }
        player = recorder = null;
        monitoring = false;
        Retour.stop();
        direct = false;
        monOk = false;
        Project.Clip clip = null;
        if (recFile != null) {
            if (recFile.length() > 4L * Dsp.SR / 2) {
                clip = project.add(recFile, "Feo " + (project.clips.size() + 1), recStart);
                clip.from = Math.min(clip.to - 1, recSkip);
                project.save();
            } else recFile.delete();
            recFile = null;
        }
        return clip;
    }

    /** Mandrefy ny latence (ms) manontolo: feo avy amin'ny haut-parleur/casque mankany amin'ny micro. -1 raha tsy re. */
    public int calibrate() {
        stop();
        final int sr = Dsp.SR, frames = sr * 3;
        AudioRecord rec = newRecord();
        final AudioTrack track = newTrack(am, true, 512);
        final short[] captured = new short[frames];
        final AudioRecord r = rec;
        r.startRecording();
        Thread reader = new Thread(() -> {
            int got = 0;
            while (got < frames) {
                int n = r.read(captured, got, Math.min(512, frames - got));
                if (n <= 0) break;
                got += n;
            }
        });
        reader.start();
        track.play();
        int[] clicks = {sr / 2, sr, sr * 3 / 2, sr * 2};
        short[] buf = new short[1024];
        for (int pos = 0; pos < frames; pos += 512) {
            for (int i = 0; i < 512; i++) {
                int f = pos + i;
                short v = 0;
                for (int c : clicks) if (f >= c && f < c + 360) v = (short) (Math.sin(2 * Math.PI * 1000 * (f - c) / sr) * 30000);
                buf[2 * i] = v;
                buf[2 * i + 1] = v;
            }
            track.write(buf, 0, buf.length);
        }
        try { reader.join(2500); } catch (InterruptedException ignored) { }
        try { r.stop(); } catch (Exception ignored) { }
        r.release();
        try { track.stop(); } catch (Exception ignored) { }
        track.release();
        int[] lags = new int[clicks.length];
        int count = 0;
        for (int c : clicks) {
            int end = Math.min(frames, c + sr * 4 / 10), peak = 0;
            for (int j = c; j < end; j++) peak = Math.max(peak, Math.abs((int) captured[j]));
            if (peak < 1200) continue;
            int thr = (int) (peak * 0.35);
            for (int j = c; j < end; j++)
                if (Math.abs((int) captured[j]) >= thr) { lags[count++] = j - c; break; }
        }
        if (count < 2) return -1;
        Arrays.sort(lags, 0, count);
        int med = lags[count / 2];
        return Math.max(0, Math.min(800, med * 1000 / sr));
    }
}
