package mg.studio;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/** Import, export WAV / M4A / MP4. */
public final class Media {

    /** Mamadika fichier audio na video ho PCM stéréo 44100. */
    public static void decode(Context ctx, Uri uri, File out) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
            ex.setDataSource(ctx, uri, null);
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
                    ex.selectTrack(i);
                    fmt = f;
                    break;
                }
            }
            if (fmt == null) throw new IOException("Tsy misy feo ilay fichier");
            int rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean isFloat = false;
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            double next = 0;
            long seen = 0;
            float prevL = 0, prevR = 0;
            byte[] b = new byte[4];
            while (!outDone) {
                if (!inDone) {
                    int i = codec.dequeueInputBuffer(10000);
                    if (i >= 0) {
                        int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                } else if (o >= 0) {
                    ByteBuffer buf = codec.getOutputBuffer(o);
                    buf.position(info.offset);
                    buf.limit(info.offset + info.size);
                    buf.order(ByteOrder.nativeOrder());
                    int size = isFloat ? 4 : 2;
                    int frames = info.size / (size * ch);
                    for (int f = 0; f < frames; f++) {
                        float l = 0, r = 0;
                        for (int c = 0; c < ch; c++) {
                            float v = isFloat ? buf.getFloat() : buf.getShort() / 32768f;
                            if (c == 0) l = r = v;
                            else if (c == 1) r = v;
                        }
                        while (next <= seen) {
                            float t = seen == 0 ? 1 : (float) (next - (seen - 1));
                            put(b, prevL + (l - prevL) * t, prevR + (r - prevR) * t);
                            os.write(b);
                            next += (double) rate / Dsp.SR;
                        }
                        prevL = l;
                        prevR = r;
                        seen++;
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }

    private static void put(byte[] b, float l, float r) {
        int a = (int) (Math.max(-1f, Math.min(1f, l)) * 32767);
        int c = (int) (Math.max(-1f, Math.min(1f, r)) * 32767);
        b[0] = (byte) a; b[1] = (byte) (a >> 8);
        b[2] = (byte) c; b[3] = (byte) (c >> 8);
    }

    private static byte[] bytes(short[] s, int count) {
        ByteBuffer b = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.asShortBuffer().put(s, 0, count);
        return b.array();
    }

    public static void wav(Mixer p, int total, File out) throws IOException {
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()).putInt(36 + total * 4).put("WAVEfmt ".getBytes());
            h.putInt(16).putShort((short) 1).putShort((short) 2).putInt(Dsp.SR).putInt(Dsp.SR * 4);
            h.putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt(total * 4);
            os.write(h.array());
            short[] buf = new short[8192];
            for (int pos = 0; pos < total; pos += 4096) {
                int n = Math.min(4096, total - pos);
                p.mix(pos, n, buf);
                os.write(bytes(buf, n * 2));
            }
        }
    }

    /** AAC ao anaty M4A, manomboka amin'ny frame 'from', 'total' frames. */
    public static void m4a(Mixer p, int from, int total, int bitrate, File out) throws IOException {
        MediaFormat fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Dsp.SR, 2);
        fmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaMuxer mux = null;
        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            short[] buf = new short[2048];
            int done = 0, track = -1;
            boolean inDone = false, outDone = false;
            while (!outDone) {
                if (!inDone) {
                    int i = codec.dequeueInputBuffer(10000);
                    if (i >= 0) {
                        long pts = done * 1000000L / Dsp.SR;
                        int n = Math.min(1024, total - done);
                        if (n <= 0) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            p.mix(from + done, n, buf);
                            ByteBuffer in = codec.getInputBuffer(i);
                            in.clear();
                            in.put(bytes(buf, n * 2));
                            codec.queueInputBuffer(i, 0, n * 4, pts, 0);
                            done += n;
                        }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(codec.getOutputFormat());
                    mux.start();
                } else if (o >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0)
                        mux.writeSampleData(track, codec.getOutputBuffer(o), info);
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
            mux.stop();
        } finally {
            codec.release();
            if (mux != null) mux.release();
        }
    }

    /** Sary avy amin'ny camera + feo avy amin'ny mix. */
    public static void mp4(Project p, File video, File out) throws IOException {
        MediaMetadataRetriever meta = new MediaMetadataRetriever();
        meta.setDataSource(video.getPath());
        long ms = Long.parseLong(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        String rot = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
        meta.release();
        File audio = new File(out.getParentFile(), "tmp_audio.m4a");
        m4a(p.mixer(-1), p.videoStart, (int) (ms * Dsp.SR / 1000), 192000, audio);
        MediaExtractor v = new MediaExtractor(), a = new MediaExtractor();
        MediaMuxer mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            v.setDataSource(video.getPath());
            a.setDataSource(audio.getPath());
            int vi = findTrack(v, "video/"), ai = findTrack(a, "audio/");
            v.selectTrack(vi);
            a.selectTrack(ai);
            int vt = mux.addTrack(v.getTrackFormat(vi));
            int at = mux.addTrack(a.getTrackFormat(ai));
            if (rot != null) mux.setOrientationHint(Integer.parseInt(rot));
            mux.start();
            copy(v, mux, vt);
            copy(a, mux, at);
            mux.stop();
        } finally {
            mux.release();
            v.release();
            a.release();
            audio.delete();
        }
    }

    private static int findTrack(MediaExtractor e, String prefix) {
        for (int i = 0; i < e.getTrackCount(); i++) {
            String mime = e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return 0;
    }

    private static void copy(MediaExtractor ex, MediaMuxer mux, int track) {
        ByteBuffer buf = ByteBuffer.allocate(4 << 20);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long first = -1;
        while (true) {
            int n = ex.readSampleData(buf, 0);
            if (n < 0) break;
            long t = ex.getSampleTime();
            if (first < 0) first = t;
            int flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
            info.set(0, n, Math.max(0, t - first), flags);
            mux.writeSampleData(track, buf, info);
            ex.advance();
        }
    }

    /** Mametraka ny fichier ao amin'ny Music/Studio na Movies/Studio. */
    public static Uri publish(Context ctx, File f, String name, boolean video, String mime) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, video ? "Movies/Gasy Studio" : "Music/Gasy Studio");
        Uri base = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        Uri uri = cr.insert(base, v);
        if (uri == null) throw new IOException("Tsy afaka mitahiry");
        try (InputStream in = new FileInputStream(f); OutputStream os = cr.openOutputStream(uri)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        return uri;
    }
}
