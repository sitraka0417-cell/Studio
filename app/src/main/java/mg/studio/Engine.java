package mg.studio;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.List;

/** Mamerina ny mix sy mandraikitra miaraka. */
public final class Engine {
    private final Project project;
    private volatile boolean running;
    private volatile int position;
    private Thread player, recorder;
    private File recFile;
    private int recStart;
    public volatile long audioStartNanos;

    public Engine(Project p) { project = p; }

    public boolean isRunning() { return running; }
    public boolean isRecording() { return recFile != null; }
    public int position() { return position; }

    @SuppressLint("MissingPermission")
    public void start(final int from, boolean record) {
        stop();
        final List<Project.Clip> list = project.snapshot();
        for (Project.Clip c : list) project.data(c.file);
        final int end = project.length();
        position = from;
        final AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(Dsp.SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(16384, AudioTrack.getMinBufferSize(Dsp.SR,
                        AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
                .build();
        AudioRecord rec = null;
        if (record) {
            int min = AudioRecord.getMinBufferSize(Dsp.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Dsp.SR,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, 32768));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                rec.release();
                track.release();
                throw new IllegalStateException("Tsy afaka mampiasa micro");
            }
            recFile = project.newFile(".pcm");
            recStart = from;
        }
        running = true;
        if (rec != null) {
            final AudioRecord r = rec;
            final File file = recFile;
            r.startRecording();
            audioStartNanos = System.nanoTime();
            recorder = new Thread(() -> {
                short[] in = new short[1024];
                byte[] out = new byte[4096];
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(file))) {
                    while (running) {
                        int n = r.read(in, 0, in.length);
                        if (n <= 0) continue;
                        for (int i = 0; i < n; i++) {
                            out[i * 4] = out[i * 4 + 2] = (byte) in[i];
                            out[i * 4 + 1] = out[i * 4 + 3] = (byte) (in[i] >> 8);
                        }
                        os.write(out, 0, n * 4);
                    }
                } catch (Exception e) {
                    running = false;
                } finally {
                    r.stop();
                    r.release();
                }
            });
            recorder.start();
        }
        final boolean recording = record;
        player = new Thread(() -> {
            short[] buf = new short[2048];
            int pos = from;
            track.play();
            while (running && (recording || pos < end)) {
                project.mix(list, pos, 1024, buf);
                track.write(buf, 0, buf.length);
                pos += 1024;
                position = pos;
            }
            track.stop();
            track.release();
            if (!recording) running = false;
        });
        player.start();
    }

    /** Mampiato; raha nandraikitra dia mamerina ilay clip vaovao. */
    public Project.Clip stop() {
        running = false;
        try {
            if (player != null) player.join();
            if (recorder != null) recorder.join();
        } catch (InterruptedException ignored) {
        }
        player = recorder = null;
        Project.Clip clip = null;
        if (recFile != null) {
            if (recFile.length() > 4L * Dsp.SR / 2) {
                clip = project.add(recFile, "Feo " + (project.clips.size() + 1), recStart);
                clip.from = Math.min(clip.to - 1, project.latencyMs * Dsp.SR / 1000);
                project.save();
            } else recFile.delete();
            recFile = null;
        }
        return clip;
    }
}
