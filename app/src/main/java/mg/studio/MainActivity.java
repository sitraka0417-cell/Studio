package mg.studio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class MainActivity extends Activity implements Timeline.Listener {
    private static final int PICK = 1;
    private Project project;
    private Engine engine;
    private Timeline timeline;
    private TextView clock, total, info;
    private IconButton recButton;
    private boolean resume;
    private int pickTrack = -1;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (engine.isRunning()) timeline.follow(engine.position());
            else if (engine.isRecording()) stop();
            clock.setText(time(timeline.playhead));
            clock.setTextColor(engine.isRecording() ? 0xFFFF4D6D : 0xFFFFFFFF);
            total.setText(time(project.length()));
            Project.Clip c = timeline.selected;
            int t = timeline.selectedTrack;
            info.setText(c != null ? "🎵 " + c.name + "  •  " + time(c.length())
                    : t >= 0 && t < project.tracks.size() ? "🎚 " + project.tracks.get(t).name
                    : "Tsindrio: misafidy • Tazomy: mitarika clip");
            if (!engine.isRunning()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(this, 50);
        }
    };

    private static String time(int frames) {
        int s = frames / Dsp.SR;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        project = Project.get(getFilesDir());
        engine = new Engine(project);
        getWindow().setStatusBarColor(0xFF050814);
        getWindow().setNavigationBarColor(0xFF050814);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0A0F24);

        FrameLayout head = new FrameLayout(this);
        ImageView banner = new ImageView(this);
        banner.setImageResource(R.drawable.header);
        banner.setAdjustViewBounds(true);
        head.addView(banner, new FrameLayout.LayoutParams(-1, -2));
        View gear = new View(this);
        gear.setContentDescription("Réglages");
        gear.setOnClickListener(v -> settings());
        head.addView(gear, new FrameLayout.LayoutParams(px(60), px(60), Gravity.RIGHT | Gravity.TOP));
        root.addView(head);

        LinearLayout times = new LinearLayout(this);
        times.setGravity(Gravity.CENTER_VERTICAL);
        times.setPadding(px(10), px(2), px(10), px(2));
        TextView zero = label(14);
        zero.setText("0:00");
        clock = label(30);
        clock.setTypeface(Typeface.DEFAULT_BOLD);
        total = label(14);
        times.addView(zero, new LinearLayout.LayoutParams(0, -2, 1));
        times.addView(clock, new LinearLayout.LayoutParams(0, -2, 2));
        times.addView(total, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(times);
        info = label(12);
        info.setSingleLine(true);
        info.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(info);

        timeline = new Timeline(this);
        timeline.project = project;
        timeline.listener = this;
        root.addView(timeline, new LinearLayout.LayoutParams(-1, 0, 1));

        HorizontalScrollView tools = new HorizontalScrollView(this);
        LinearLayout chips = new LinearLayout(this);
        tools.addView(chips);
        root.addView(tools);
        chip(chips, "Afindra eto", () -> edit(c -> c.start = timeline.playhead));
        chip(chips, "Esory aloha", () -> edit(c -> {
            int d = timeline.playhead - c.start;
            if (d > 0 && d < c.length()) { c.from += d; c.start += d; }
        }));
        chip(chips, "Esory aoriana", () -> edit(c -> {
            int d = timeline.playhead - c.start;
            if (d > 0 && d < c.length()) c.to = c.from + d;
        }));
        chip(chips, "Kopia", () -> edit(c -> {
            Project.Clip n = c.copy();
            n.start = c.end();
            project.clips.add(n);
            timeline.select(n);
        }));
        chip(chips, "🗑 Fafao", () -> edit(c -> { project.clips.remove(c); timeline.selected = null; }));
        chip(chips, "◀ 10ms", () -> edit(c -> {
            if (c.start >= Dsp.SR / 100) c.start -= Dsp.SR / 100;
            else c.from = Math.min(c.to - 1, c.from + Dsp.SR / 100);
        }));
        chip(chips, "10ms ▶", () -> edit(c -> c.start += Dsp.SR / 100));
        chip(chips, "Zoom +", () -> timeline.zoom(1.6f));
        chip(chips, "Zoom −", () -> timeline.zoom(0.625f));

        LinearLayout r1 = row(root);
        button(r1, IconButton.PLAY, "Play", 0xFF1668E8, 1, this::play);
        button(r1, IconButton.STOP, "Stop", 0xFFD71F35, 1, this::stop);
        recButton = button(r1, IconButton.RECORD, "Record", 0xFF262C52, 1, this::record);
        button(r1, IconButton.START, "Début", 0xFF1E3163, 1, () -> { stop(); timeline.follow(0); });
        button(r1, IconButton.VIDEO, "Vidéo", 0xFF1E3163, 1, () -> {
            stop();
            project.targetTrack = -1;
            startActivity(new Intent(this, VideoActivity.class).putExtra("pos", timeline.playhead));
        });
        LinearLayout r2 = row(root);
        button(r2, IconButton.PLUS, "Audio", 0xFF6A1FD0, 1, () -> pick(-1));
        button(r2, IconButton.CUT, "Cut", 0xFF128A2E, 1, () -> edit(c -> {
            if (!project.split(c, timeline.playhead)) toast("Apetraho ao anatin'ilay clip ny curseur");
        }));
        button(r2, IconButton.UNDO, "Annuler", 0xFFCC7A00, 1, () -> history(false));
        button(r2, IconButton.REDO, "Rétablir", 0xFF7A1FC4, 1, () -> history(true));
        button(r2, IconButton.FX, "Effets", 0xFF1650C8, 1, this::effects);
        LinearLayout r3 = row(root);
        button(r3, IconButton.VOLUME, "Volume", 0xFF0E7C66, 1,
                () -> trackSlider("Volume %", 200, t -> Math.round(t.volume * 100), (t, x) -> t.volume = x / 100f));
        button(r3, IconButton.PAN, "Pan G/D", 0xFF1E3163, 1,
                () -> trackSlider("Pan (100 = afovoany)", 200, t -> Math.round(t.pan * 100) + 100, (t, x) -> t.pan = (x - 100) / 100f));
        button(r3, IconButton.MUTE, "Mute", 0xFFB3145A, 1, () -> track(t -> t.mute = !t.mute));
        button(r3, IconButton.SOLO, "Solo", 0xFF0B7F93, 1, () -> track(t -> t.solo = !t.solo));
        LinearLayout r4 = row(root);
        button(r4, IconButton.EXPORT, "Exporter", 0xFF6A1FD0, 1, this::export);
        button(r4, IconButton.CLOCK, "Latence", 0xFF128A2E, 1, this::latency);
        button(r4, IconButton.FOLDER, "Vaovao", 0xFF1650C8, 1, this::newProject);
        button(r4, IconButton.BRAND, "Gasy Studio", 0xFF141A38, 2, this::settings);

        setContentView(root);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}, 2);
    }

    private int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }

    private TextView label(int size) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(0xFFDCE4FF);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private LinearLayout row(LinearLayout root) {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(px(4), 0, px(4), 0);
        root.addView(l, new LinearLayout.LayoutParams(-1, px(56)));
        return l;
    }

    private IconButton button(LinearLayout row, int icon, String text, int color, int weight, Runnable action) {
        IconButton b = new IconButton(this, icon, text, color);
        b.setOnClickListener(v -> action.run());
        row.addView(b, new LinearLayout.LayoutParams(0, -1, weight));
        return b;
    }

    private void chip(LinearLayout row, String text, Runnable action) {
        TextView t = label(12);
        t.setText(text);
        t.setPadding(px(12), px(8), px(12), px(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1A2550);
        bg.setCornerRadius(px(14));
        t.setBackground(bg);
        t.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(px(3), px(3), px(3), px(3));
        row.addView(t, p);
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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void refresh() { timeline.validate(); }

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
        stop();
        // Ao amin'ny piste voafidy raha malalaka manomboka eto, raha tsy izany piste vaovao
        int target = timeline.selectedTrack;
        if (target >= project.tracks.size()) target = -1;
        for (Project.Clip c : project.clips)
            if (c.track == target && c.end() > timeline.playhead) { target = -1; break; }
        project.push();
        project.targetTrack = target;
        try {
            timeline.selected = null;
            timeline.recordFrom = timeline.playhead;
            timeline.recordTrack = target;
            engine.start(timeline.playhead, true);
            recButton.setLabel("Ajanony");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception e) {
            timeline.recordFrom = -1;
            toast(e.getMessage());
        }
    }

    private void stop() {
        Project.Clip c = engine.stop();
        timeline.recordFrom = -1;
        recButton.setLabel("Record");
        if (c != null) {
            timeline.select(c);
            timeline.playhead = c.start;
        }
        refresh();
    }

    @Override public void scrubStart() {
        resume = engine.isRunning() && !engine.isRecording();
        if (resume) engine.stop();
    }

    @Override public void scrubEnd() {
        if (resume && timeline.playhead < project.length()) engine.start(timeline.playhead, false);
        resume = false;
    }

    @Override public void beforeChange() { stop(); project.push(); }

    @Override public void changed() { project.save(); refresh(); }

    @Override public void addTrack() {
        stop();
        String[] items = {"🎙 Record (piste vaovao)", "📁 Upload audio / video", "➕ Piste foana"};
        new AlertDialog.Builder(this).setTitle("Ajouter piste").setItems(items, (d, which) -> {
            if (which == 0) { timeline.selectedTrack = -1; record(); }
            else if (which == 1) pick(-1);
            else {
                project.push();
                timeline.selectedTrack = project.addTrack("Piste " + (project.tracks.size() + 1));
                changed();
            }
        }).show();
    }

    @Override public void trackMenu(int index) {
        stop();
        Project.Track t = project.tracks.get(index);
        String[] items = {"🎙 Record eto", "📁 Upload audio eto", "Volume", "Pan G/D",
                t.mute ? "Esory ny Mute" : "Mute", t.solo ? "Esory ny Solo" : "Solo", "✏ Ovay anarana", "🗑 Fafao ilay piste"};
        new AlertDialog.Builder(this).setTitle(t.name).setItems(items, (d, which) -> {
            if (which == 0) record();
            else if (which == 1) pick(index);
            else if (which == 2) trackSlider("Volume %", 200, k -> Math.round(k.volume * 100), (k, x) -> k.volume = x / 100f);
            else if (which == 3) trackSlider("Pan (100 = afovoany)", 200, k -> Math.round(k.pan * 100) + 100, (k, x) -> k.pan = (x - 100) / 100f);
            else if (which == 4) track(k -> k.mute = !k.mute);
            else if (which == 5) track(k -> k.solo = !k.solo);
            else if (which == 6) rename(index);
            else {
                project.push();
                project.removeTrack(index);
                timeline.selected = null;
                timeline.selectedTrack = -1;
                changed();
            }
        }).show();
    }

    private void rename(int index) {
        EditText e = new EditText(this);
        e.setText(project.tracks.get(index).name);
        new AlertDialog.Builder(this).setTitle("Anaran'ny piste").setView(e)
                .setPositiveButton("OK", (d, w) -> {
                    project.push();
                    project.tracks.get(index).name = e.getText().toString();
                    changed();
                })
                .setNegativeButton("Aoka", null).show();
    }

    private interface Edit { void run(Project.Clip c); }
    private interface TrackEdit { void run(Project.Track t); }
    private interface Value { void set(int v); }
    private interface Read { int get(Project.Track t); }
    private interface Write { void set(Project.Track t, int v); }

    private boolean needSelection() {
        if (timeline.selected != null && project.clips.contains(timeline.selected)) return false;
        toast("Tsindrio aloha ny clip iray");
        return true;
    }

    private void edit(Edit e) {
        stop();
        if (needSelection()) return;
        project.push();
        e.run(timeline.selected);
        changed();
    }

    private boolean needTrack() {
        if (timeline.selectedTrack >= 0 && timeline.selectedTrack < project.tracks.size()) return false;
        toast("Tsindrio aloha ny piste iray");
        return true;
    }

    private void track(TrackEdit e) {
        stop();
        if (needTrack()) return;
        project.push();
        e.run(project.tracks.get(timeline.selectedTrack));
        changed();
    }

    private void trackSlider(String title, int max, Read read, Write write) {
        stop();
        if (needTrack()) return;
        sliderDialog(title, max, read.get(project.tracks.get(timeline.selectedTrack)),
                x -> track(t -> write.set(t, x)));
    }

    private void history(boolean redo) {
        stop();
        if (!(redo ? project.redo() : project.undo())) toast("Tsy misy intsony");
        // Ny clip dia noforonina indray
        timeline.selected = null;
        refresh();
    }

    private void latency() {
        sliderDialog("Latence micro (ms)", 500, project.latencyMs, x -> { project.latencyMs = x; project.save(); });
    }

    private void newProject() {
        new AlertDialog.Builder(this)
                .setMessage("Ho voafafa ny piste rehetra. Tohizana?")
                .setPositiveButton("Eny", (d, w) -> {
                    stop();
                    project.clear();
                    timeline.selected = null;
                    timeline.selectedTrack = -1;
                    timeline.follow(0);
                })
                .setNegativeButton("Tsia", null).show();
    }

    private void settings() {
        new AlertDialog.Builder(this).setTitle("Gasy Studio 2.0")
                .setMessage("• Kisaho ny tsipika manga na ny ora: mamindra ny curseur\n"
                        + "• Tsindrio ny clip: misafidy\n"
                        + "• Tarihina ilay voafidy (na tazomina): mamindra, na mankany amin'ny piste hafa\n"
                        + "• Tarihina ny sisiny: manafohy\n"
                        + "• Rantsan-tanana roa: zoom\n"
                        + "• Casque misy fil no tsara indrindra")
                .setPositiveButton("OK", null)
                .setNeutralButton("Latence", (d, w) -> latency()).show();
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
        Project.Clip c = timeline.selected;
        String[] items = {"Noise réduction", "Nettoyeur de voix", "Auto-tune", "Echo", "Reverb", "Averina ny original"};
        new AlertDialog.Builder(this).setTitle(c.name).setItems(items, (d, which) -> {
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
        project.push();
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
            String stamp = "gasystudio_" + System.currentTimeMillis();
            boolean video = which == 2;
            String ext = video ? ".mp4" : which == 0 ? ".m4a" : ".wav";
            background("Export…", () -> {
                File tmp = new File(getCacheDir(), "export" + ext);
                if (video) Media.mp4(project, new File(project.dir, project.videoFile), tmp);
                else if (which == 0) Media.m4a(project, 0, project.length(), tmp);
                else Media.wav(project, tmp);
                Media.publish(this, tmp, stamp + ext, video, video ? "video/mp4" : which == 0 ? "audio/mp4" : "audio/x-wav");
                tmp.delete();
            }, "Voatahiry ao amin'ny " + (video ? "Movies" : "Music") + "/Gasy Studio");
        }).show();
    }

    private void pick(int track) {
        stop();
        pickTrack = track;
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
                project.push();
                project.targetTrack = pickTrack;
                timeline.select(project.add(f, title, at));
                project.save();
                refresh();
            });
        }, null);
    }
}
