package mg.studio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class MainActivity extends Activity {
    private static final int PICK = 1;
    private Project project;
    private Engine engine;
    private Timeline timeline;
    private TextView clock;
    private Button recButton;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (engine.isRunning()) timeline.follow(engine.position());
            else if (engine.isRecording()) stop();
            int s = timeline.playhead / Dsp.SR;
            clock.setText((engine.isRecording() ? "● REC  " : "") + String.format("%d:%02d", s / 60, s % 60));
            if (!engine.isRunning()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(this, 50);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        project = Project.get(getFilesDir());
        engine = new Engine(project);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF1B1E27);

        clock = new TextView(this);
        clock.setTextSize(28);
        clock.setTextColor(0xFFFFFFFF);
        clock.setGravity(Gravity.CENTER);
        root.addView(clock);

        timeline = new Timeline(this);
        timeline.project = project;
        ScrollView scroll = new ScrollView(this);
        scroll.addView(timeline);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout r1 = bar(root);
        button(r1, "▶ Play", v -> play());
        button(r1, "■ Stop", v -> stop());
        recButton = button(r1, "● Record", v -> record());
        button(r1, "⏮ Début", v -> { stop(); timeline.follow(0); });
        button(r1, "🎥 Video", v -> { stop(); startActivity(new Intent(this, VideoActivity.class).putExtra("pos", timeline.playhead)); });

        LinearLayout r2 = bar(root);
        button(r2, "+ Audio", v -> pick());
        button(r2, "✂ Cut", v -> edit(c -> { if (!project.split(c, timeline.playhead)) toast("Apetraho ao anatin'ny piste ny tsipika mena"); }));
        button(r2, "Esory ny eo aloha", v -> edit(c -> {
            int d = timeline.playhead - c.start;
            if (d > 0 && d < c.length()) { c.from += d; c.start += d; }
        }));
        button(r2, "Esory ny aoriana", v -> edit(c -> {
            int d = timeline.playhead - c.start;
            if (d > 0 && d < c.length()) c.to = c.from + d;
        }));
        button(r2, "Afindra eto", v -> edit(c -> c.start = timeline.playhead));
        button(r2, "◀ 10ms", v -> edit(c -> {
            if (c.start >= Dsp.SR / 100) c.start -= Dsp.SR / 100;
            else c.from = Math.min(c.to - 1, c.from + Dsp.SR / 100);
        }));
        button(r2, "10ms ▶", v -> edit(c -> c.start += Dsp.SR / 100));
        button(r2, "Kopia", v -> edit(c -> {
            Project.Clip n = c.copy();
            n.start = timeline.playhead;
            project.clips.add(n);
        }));
        button(r2, "Fafao", v -> edit(c -> { project.clips.remove(c); timeline.selected = null; }));

        LinearLayout r3 = bar(root);
        button(r3, "✨ Effets", v -> effects());
        button(r3, "Volume", v -> slider("Volume %", 200, Math.round(sel().volume * 100), x -> sel().volume = x / 100f));
        button(r3, "Pan G/D", v -> slider("Pan (100 = afovoany)", 200, Math.round(sel().pan * 100) + 100, x -> sel().pan = (x - 100) / 100f));
        button(r3, "Mute", v -> edit(c -> c.mute = !c.mute));
        button(r3, "Solo", v -> edit(c -> c.solo = !c.solo));
        button(r3, "Zoom +", v -> { timeline.pxPerSec = Math.min(400, timeline.pxPerSec * 2); timeline.invalidate(); });
        button(r3, "Zoom −", v -> { timeline.pxPerSec = Math.max(5, timeline.pxPerSec / 2); timeline.invalidate(); });

        LinearLayout r4 = bar(root);
        button(r4, "💾 Export", v -> export());
        button(r4, "Latence", v -> sliderDialog("Latence micro (ms)", 500, project.latencyMs, x -> { project.latencyMs = x; project.save(); }));
        button(r4, "Projet vaovao", v -> new AlertDialog.Builder(this)
                .setMessage("Ho voafafa ny piste rehetra. Tohizana?")
                .setPositiveButton("Eny", (d, w) -> { stop(); project.clear(); timeline.selected = null; timeline.follow(0); refresh(); })
                .setNegativeButton("Tsia", null).show());

        setContentView(root);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}, 2);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        stop();
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private LinearLayout bar(LinearLayout root) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        LinearLayout l = new LinearLayout(this);
        h.addView(l);
        root.addView(h);
        return l;
    }

    private Button button(LinearLayout row, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        row.addView(b);
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void refresh() {
        timeline.requestLayout();
        timeline.invalidate();
    }

    private void play() {
        stop();
        if (timeline.playhead >= project.length()) timeline.playhead = 0;
        engine.start(timeline.playhead, false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void record() {
        if (engine.isRecording()) { stop(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        try {
            engine.start(timeline.playhead, true);
            recButton.setText("■ Ajanony");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    private void stop() {
        Project.Clip c = engine.stop();
        recButton.setText("● Record");
        if (c != null) {
            timeline.selected = c;
            timeline.playhead = c.start;
            refresh();
        }
    }

    private interface Edit { void run(Project.Clip c); }
    private interface Value { void set(int v); }

    private Project.Clip sel() { return timeline.selected; }

    private boolean needSelection() {
        if (sel() != null && project.clips.contains(sel())) return false;
        toast("Tsindrio aloha ny piste iray");
        return true;
    }

    private void edit(Edit e) {
        stop();
        if (needSelection()) return;
        e.run(sel());
        project.save();
        refresh();
    }

    private void slider(String title, int max, int value, Value v) {
        stop();
        if (needSelection()) return;
        sliderDialog(title, max, value, x -> { v.set(x); project.save(); refresh(); });
    }

    private void sliderDialog(String title, int max, int value, Value v) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(40, 30, 40, 10);
        TextView t = new TextView(this);
        t.setText(String.valueOf(value));
        t.setGravity(Gravity.CENTER);
        SeekBar s = new SeekBar(this);
        s.setMax(max);
        s.setProgress(value);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean u) { t.setText(String.valueOf(p)); }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
        l.addView(t);
        l.addView(s);
        new AlertDialog.Builder(this).setTitle(title).setView(l)
                .setPositiveButton("OK", (d, w) -> v.set(s.getProgress()))
                .setNegativeButton("Aoka", null).show();
    }

    private interface Job { void run() throws Exception; }

    @SuppressWarnings("deprecation")
    private void background(String message, Job job, String success) {
        ProgressDialog d = ProgressDialog.show(this, null, message, true, false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String result = success;
            try {
                job.run();
            } catch (Throwable e) {
                result = "Tsy nety: " + e.getMessage();
            }
            String text = result;
            handler.post(() -> {
                if (!isDestroyed()) d.dismiss();
                refresh();
                if (text != null) toast(text);
            });
        }).start();
    }

    private void effects() {
        stop();
        if (needSelection()) return;
        String[] items = {"Noise réduction", "Nettoyeur de voix", "Auto-tune", "Echo", "Reverb", "Averina ny original"};
        new AlertDialog.Builder(this).setTitle(sel().name).setItems(items, (d, which) -> {
            Project.Clip c = sel();
            if (which == 0) sliderDialog("Herin'ny réduction %", 100, 60, x -> apply(c, m -> Dsp.denoise(m, 0.5f + x / 40f)));
            else if (which == 1) apply(c, m -> { Dsp.clean(m); return m; });
            else if (which == 2) autotune(c);
            else if (which == 3) sliderDialog("Echo (délai ms)", 800, 300, x -> apply(c, m -> Dsp.echo(m, Math.max(50, x), 0.35f)));
            else if (which == 4) sliderDialog("Reverb %", 100, 30, x -> apply(c, m -> Dsp.reverb(m, x / 100f)));
            else edit(project::restore);
        }).show();
    }

    private void autotune(Project.Clip c) {
        String[] keys = {"Do", "Do#", "Ré", "Ré#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};
        new AlertDialog.Builder(this).setTitle("Tonalité").setItems(keys, (d, key) ->
                new AlertDialog.Builder(this).setTitle("Gamme")
                        .setItems(new String[]{"Chromatique (tsy fantatro ny tonalité)", "Majeur", "Mineur"}, (d2, scale) ->
                                sliderDialog("Herin'ny auto-tune %", 100, 80, x -> apply(c, m -> Dsp.autotune(m, key, scale, x / 100f))))
                        .show()).show();
    }

    private interface Fx { float[] run(float[] mono); }

    private void apply(Project.Clip c, Fx fx) {
        background("Eo am-panodinana ny feo…", () -> {
            project.replace(c, fx.run(project.mono(c)));
            project.save();
        }, "Vita");
    }

    private void export() {
        stop();
        if (project.clips.isEmpty()) { toast("Tsy mbola misy feo"); return; }
        String[] items = project.videoFile == null ? new String[]{"Audio M4A", "Audio WAV"}
                : new String[]{"Audio M4A", "Audio WAV", "Video MP4 (sary + mix)"};
        new AlertDialog.Builder(this).setTitle("Export").setItems(items, (d, which) -> {
            String stamp = "studio_" + System.currentTimeMillis();
            boolean video = which == 2;
            String ext = video ? ".mp4" : which == 0 ? ".m4a" : ".wav";
            background("Export…", () -> {
                File tmp = new File(getCacheDir(), "export" + ext);
                if (video) Media.mp4(project, new File(project.dir, project.videoFile), tmp);
                else if (which == 0) Media.m4a(project, 0, project.length(), tmp);
                else Media.wav(project, tmp);
                Media.publish(this, tmp, stamp + ext, video, video ? "video/mp4" : which == 0 ? "audio/mp4" : "audio/x-wav");
                tmp.delete();
            }, "Voatahiry ao amin'ny " + (video ? "Movies" : "Music") + "/Studio");
        }).show();
    }

    private void pick() {
        stop();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
        startActivityForResult(i, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || result != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        String name = "Audio";
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        }
        String title = name;
        int at = timeline.playhead;
        background("Mampiditra…", () -> {
            File f = project.newFile(".pcm");
            Media.decode(this, uri, f);
            handler.post(() -> {
                timeline.selected = project.add(f, title, at);
                project.save();
                refresh();
            });
        }, null);
    }
}
