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
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements Timeline.Listener {
    private static final int PICK = 1, PICKV = 2;
    private static final String[] TABS = {"✂ Clip", "🎚 Piste", "📁 Projet", "⚙ Réglages"};
    private static final String[] NOTES = {"Do", "Do#", "Ré", "Ré#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};
    private Project project;
    private Engine engine;
    private Preview preview;
    private AudioManager am;
    private Timeline timeline;
    private TextView clock, total, info, projName;
    private Meter meter;
    private IconButton recButton;
    private Teleprompter prompter;
    private LinearLayout toolRow, tabRow;
    private int tab = 0, pickTrack = -1;
    private boolean resume, lyricsVisible;
    private CheckBox directBox;
    private SurfaceView vidView;
    private FrameLayout vidBox;
    private LinearLayout.LayoutParams vidBoxLp;
    private MediaPlayer vp;
    private FrameLayout.LayoutParams vidLp;
    private boolean vpReady, vpSurface, vidBig, vidShow = true;
    private String vpLoaded = "";
    private float vidAspect = 16f / 9f;
    private int vidEng = -1, vidTarget = -1;
    private long vidSeekAt;
    private volatile boolean rendering;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (engine.isRunning()) timeline.follow(engine.position());
            else if (engine.isRecording()) stop();
            else if (prompter.isScrolling()) prompter.stop();
            clock.setText(time(timeline.playhead));
            clock.setTextColor(engine.isRecording() ? 0xFFFF4D6D : 0xFFFFFFFF);
            total.setText(time(project.length()));
            meter.set(engine.isRecording() ? engine.inLevel() : engine.level());
            timeline.livePeaks = engine.isRecording() ? engine.peaks() : null;
            timeline.livePeakCount = engine.peakCount();
            timeline.liveOffset = engine.countInFrames();
            if (engine.isRecording()) engine.applyMonitor();
            syncVideo();
            Project.Clip c = timeline.selected;
            int t = timeline.selectedTrack;
            info.setText(engine.isRecording() && engine.peakCount() > 200 && engine.recMax() < 0.003f
                    ? "⚠ Tsy re ny feo avy amin'ny micro! Jereo ny micro voafidy (Réglages > Audio)"
                    : rendering ? "⏳ Eo am-panodinana ny effet (noise réduction / auto-tune)…"
                    : timeline.multiMode ? "☑ Sélection: " + timeline.multi.size() + " clip (tsindrio ny clip hanampy / hanala)"
                    : timeline.envMode ? "📈 Enveloppe: tsindrio = point vaovao • tarihina = mamindra • tazomy = mamafa"
                    : c != null ? "🎵 " + c.name + "  •  " + time(c.length())
                    : t >= 0 && t < project.tracks.size() ? "🎚 " + project.tracks.get(t).name
                    : "Tsindrio: misafidy • Tazomy: mitarika clip");
            if (!engine.isRunning()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(this, 40);
        }
    };

    private static String time(int frames) {
        int s = frames / Dsp.SR;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Settings.load(this);
        project = Project.get(this);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        engine = new Engine(this, project);
        preview = new Preview(this, project);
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
        gear.setOnClickListener(v -> { stop(); setTab(3); });
        head.addView(gear, new FrameLayout.LayoutParams(px(60), px(60), Gravity.RIGHT | Gravity.TOP));
        root.addView(head);

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(px(8), px(2), px(8), px(2));
        projName = label(13);
        projName.setSingleLine(true);
        projName.setEllipsize(TextUtils.TruncateAt.END);
        projName.setPadding(px(10), px(6), px(10), px(6));
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(0xFF1A2550);
        pbg.setCornerRadius(px(14));
        projName.setBackground(pbg);
        projName.setOnClickListener(v -> projects());
        clock = label(30);
        clock.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER);
        total = label(13);
        meter = new Meter(this);
        right.addView(total);
        right.addView(meter, new LinearLayout.LayoutParams(-1, px(8)));
        status.addView(projName, new LinearLayout.LayoutParams(0, -2, 1.2f));
        status.addView(clock, new LinearLayout.LayoutParams(0, -2, 1.1f));
        status.addView(right, new LinearLayout.LayoutParams(0, -2, 0.9f));
        root.addView(status);
        info = label(12);
        info.setSingleLine(true);
        info.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(info);
        vidView = new SurfaceView(this);
        vidView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                vpSurface = true;
                try { if (vp != null) vp.setDisplay(h); } catch (Exception ignored) { }
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) {
                vpSurface = false;
                try { if (vp != null) vp.setDisplay(null); } catch (Exception ignored) { }
            }
        });
        vidView.setOnClickListener(v -> { vidBig = !vidBig; sizeVideo(); });
        vidLp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER);
        vidBox = new FrameLayout(this);
        vidBox.setBackgroundColor(0xFF000000);
        vidBox.addView(vidView, vidLp);
        vidBoxLp = new LinearLayout.LayoutParams(-1, px(190));
        root.addView(vidBox, vidBoxLp);
        showVideo(false);

        FrameLayout stage = new FrameLayout(this);
        timeline = new Timeline(this);
        timeline.listener = this;
        stage.addView(timeline, new FrameLayout.LayoutParams(-1, -1));
        prompter = new Teleprompter(this);
        prompter.setVisibility(View.GONE);
        stage.addView(prompter, new FrameLayout.LayoutParams(-1, px(190), Gravity.TOP));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout r1 = new LinearLayout(this);
        r1.setPadding(px(4), 0, px(4), 0);
        root.addView(r1, new LinearLayout.LayoutParams(-1, px(56)));
        button(r1, IconButton.START, "Début", 0xFF1E3163, () -> { stop(); timeline.follow(0); });
        button(r1, IconButton.PLAY, "Play", 0xFF1668E8, this::play);
        button(r1, IconButton.STOP, "Stop", 0xFFD71F35, this::stop);
        recButton = button(r1, IconButton.RECORD, "Record", 0xFF262C52, this::record);
        button(r1, IconButton.VIDEO, "Vidéo", 0xFF1E3163, () -> {
            stop();
            project.targetTrack = -1;
            startActivity(new Intent(this, VideoActivity.class).putExtra("pos", timeline.playhead));
        });
        button(r1, IconButton.UNDO, "Annuler", 0xFFCC7A00, () -> history(false));
        button(r1, IconButton.REDO, "Rétablir", 0xFF7A1FC4, () -> history(true));

        tabRow = new LinearLayout(this);
        tabRow.setPadding(px(4), px(2), px(4), px(2));
        root.addView(tabRow);
        HorizontalScrollView tools = new HorizontalScrollView(this);
        tools.setHorizontalScrollBarEnabled(false);
        toolRow = new LinearLayout(this);
        toolRow.setPadding(px(4), 0, px(4), px(4));
        tools.addView(toolRow);
        root.addView(tools, new LinearLayout.LayoutParams(-1, px(62)));

        setContentView(root);
        applyProject();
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

    private IconButton button(LinearLayout row, int icon, String text, int color, Runnable action) {
        IconButton b = new IconButton(this, icon, text, color);
        b.setOnClickListener(v -> action.run());
        row.addView(b, new LinearLayout.LayoutParams(0, -1, 1));
        return b;
    }

    private IconButton tool(String emoji, String text, int color, Runnable action) {
        IconButton b = new IconButton(this, emoji, text, color);
        b.setOnClickListener(v -> action.run());
        toolRow.addView(b, new LinearLayout.LayoutParams(px(74), -1));
        return b;
    }

    private IconButton toolIcon(int icon, String text, int color, Runnable action) {
        IconButton b = new IconButton(this, icon, text, color);
        b.setOnClickListener(v -> action.run());
        toolRow.addView(b, new LinearLayout.LayoutParams(px(74), -1));
        return b;
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(18), px(12), px(18), px(4));
        return l;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ---------- Tab sy fitaovana ----------

    private void setTab(int t) {
        tab = t;
        tabRow.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int k = i;
            TextView c = label(13);
            c.setText(TABS[i]);
            c.setPadding(px(12), px(6), px(12), px(6));
            c.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(i == t ? 0xFF2F6BFF : 0xFF141B38);
            bg.setCornerRadius(px(14));
            c.setBackground(bg);
            c.setOnClickListener(v -> setTab(k));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
            p.setMargins(px(2), 0, px(2), 0);
            tabRow.addView(c, p);
        }
        buildTools();
    }

    private void buildTools() {
        toolRow.removeAllViews();
        Project.Track st = timeline.selectedTrack >= 0 && timeline.selectedTrack < project.tracks.size()
                ? project.tracks.get(timeline.selectedTrack) : null;
        if (tab == 0 && timeline.multiMode) {
            multiTools();
        } else if (tab == 0) {
            tool("☑", "Sélectionner", 0xFFCC7A00, this::toggleMulti);
            toolIcon(IconButton.CUT, "Cut", 0xFF128A2E, () -> edit(c -> {
                if (!project.split(c, timeline.playhead)) toast("Apetraho ao anatin'ilay clip ny curseur");
            }));
            tool("📋", "Kopia", 0xFF1650C8, () -> edit(c -> {
                Project.Clip n = c.copy();
                n.start = c.end();
                project.clips.add(n);
                timeline.select(n);
            }));
            tool("🗑", "Fafao", 0xFFB3145A, () -> edit(c -> { project.clips.remove(c); timeline.selected = null; }));
            tool("🎛", "Effets", 0xFF6A1FD0, () -> {
                stop();
                if (!needSelection()) rack(timeline.selected.track);
            });
            tool("🌅", "Fade", 0xFF0B7F93, this::fade);
            tool("🔊", "Gain", 0xFF0E7C66, this::clipGain);
            tool("🎼", "Tonalité", 0xFF7A1FC4, this::pitch);
            tool("⏱", "Tempo", 0xFFCC7A00, this::tempo);
            tool("⏮", "Esory aloha", 0xFF1E3163, () -> edit(c -> {
                int d = timeline.playhead - c.start;
                if (d > 0 && d < c.length()) { c.from += d; c.start += d; }
            }));
            tool("⏭", "Esory aoriana", 0xFF1E3163, () -> edit(c -> {
                int d = timeline.playhead - c.start;
                if (d > 0 && d < c.length()) c.to = c.from + d;
            }));
            tool("📍", "Afindra eto", 0xFF1E3163, () -> edit(c -> c.start = timeline.playhead));
            tool("◀", "−10 ms", 0xFF1E3163, () -> edit(c -> {
                if (c.start >= Dsp.SR / 100) c.start -= Dsp.SR / 100;
                else c.from = Math.min(c.to - 1, c.from + Dsp.SR / 100);
            }));
            tool("▶", "+10 ms", 0xFF1E3163, () -> edit(c -> c.start += Dsp.SR / 100));
            tool("↩", "Original", 0xFF444B6E, () -> edit(project::restore));
        } else if (tab == 1) {
            toolIcon(IconButton.VOLUME, "Volume", 0xFF0E7C66, () ->
                    trackSlider("Volume %", 200, t -> Math.round(t.volume * 100), (t, x) -> t.volume = x / 100f));
            toolIcon(IconButton.PAN, "Pan G/D", 0xFF1E3163, () ->
                    trackSlider("Pan (100 = afovoany)", 200, t -> Math.round(t.pan * 100) + 100, (t, x) -> t.pan = (x - 100) / 100f));
            tool(st != null && st.voice ? "🎤" : "🎵", "Karazana", 0xFF7A1FC4, () -> { stop(); if (!needTrack()) typeMenu(timeline.selectedTrack); });
            tool("🎛", "Effets", 0xFF6A1FD0, () -> { stop(); if (!needTrack()) rack(timeline.selectedTrack); });
            tool("📈", "Enveloppe", 0xFFCC7A00, this::envMenu).setActive(timeline.envMode);
            toolIcon(IconButton.MUTE, "Mute", 0xFFB3145A, () -> track(t -> t.mute = !t.mute)).setActive(st != null && st.mute);
            toolIcon(IconButton.SOLO, "Solo", 0xFF0B7F93, () -> track(t -> t.solo = !t.solo)).setActive(st != null && st.solo);
            tool("✨", "Presets", 0xFFCC7A00, () -> { stop(); if (!needTrack()) presets(timeline.selectedTrack); });
            tool("🎙", "Record eto", 0xFFD71F35, () -> { if (!needTrack()) record(); });
            tool("🎧", "Retour", 0xFF1650C8, this::toggleMonitor).setActive(Settings.monitor);
            tool("📁", "Upload eto", 0xFF6A1FD0, () -> { if (!needTrack()) pick(timeline.selectedTrack); });
            tool("＋", "Piste", 0xFF1650C8, this::addTrack);
            tool("✏", "Anarana", 0xFF1E3163, () -> { stop(); if (!needTrack()) rename(timeline.selectedTrack); });
            tool("🗑", "Fafao piste", 0xFFB3145A, () -> { stop(); if (!needTrack()) deleteTrack(timeline.selectedTrack); });
        } else if (tab == 2) {
            tool("📁", "Projets", 0xFF1650C8, this::projects);
            toolIcon(IconButton.EXPORT, "Exporter", 0xFF6A1FD0, this::export);
            tool("🎞", "Video", 0xFF7A1FC4, this::videoMenu).setActive(project.videoFile != null);
            tool("🎤", "Lyrics", 0xFF7A1FC4, this::lyrics);
            tool("👁", "Voir lyrics", 0xFF0B7F93, this::toggleLyrics).setActive(lyricsVisible);
            tool("🔁", "Loop", 0xFF128A2E, this::loopMenu).setActive(project.loopOn);
            tool("📌", "Marker", 0xFFCC7A00, this::markerMenu);
            tool("🎚", "Master", 0xFF0E7C66, () -> sliderDialog("Volume master %", 200, Math.round(project.master * 100), 0,
                    x -> { project.master = x / 100f; project.save(); }));
            tool("✏", "Anarana", 0xFF1E3163, this::renameProject);
        } else {
            tool("🎧", "Audio", 0xFF1650C8, this::audioSettings);
            tool("👂", "Retour", 0xFF0B7F93, this::toggleMonitor).setActive(Settings.monitor);
            tool("📏", "Latence", 0xFF128A2E, this::calibrate);
            tool("🎯", "Tuner", 0xFF7A1FC4, this::tuner);
            tool("🥁", "Metronome", 0xFFCC7A00, () -> { Settings.metronome = !Settings.metronome; Settings.save(this); buildTools(); })
                    .setActive(Settings.metronome);
            tool("♩", "BPM", 0xFF0B7F93, () -> sliderDialog("BPM", 220, project.bpm - 30, -30,
                    x -> { project.bpm = x + 30; project.save(); timeline.invalidate(); }));
            tool("🧲", "Snap", 0xFF1E3163, () -> { Settings.snap = !Settings.snap; Settings.save(this); buildTools(); })
                    .setActive(Settings.snap);
            tool("❓", "Aide", 0xFF444B6E, this::help);
        }
    }

    private void toggleMonitor() {
        Settings.monitor = !Settings.monitor;
        Settings.save(this);
        engine.applyMonitor();
        toast(Settings.monitor ? "Retour: mandeha. Re ao amin'ny casque ny feonao." : "Retour: tsy mandeha. Tsy re ao amin'ny casque ny feonao.");
        buildTools();
    }

    private void applyProject() {
        timeline.project = project;
        projName.setText("📁 " + project.name + " ▾");
        prompter.setText(project.lyrics);
        prompter.setSpeed(project.lyricsSpeed);
        prompter.setVisibility(lyricsVisible && !project.lyrics.isEmpty() ? View.VISIBLE : View.GONE);
        timeline.selected = null;
        timeline.multi.clear();
        timeline.selectedTrack = -1;
        for (int i = 0; i < project.tracks.size(); i++)
            if (project.tracks.get(i).name.startsWith("Voix")) { timeline.selectedTrack = i; break; }
        timeline.follow(0);
        setTab(tab);
        ensureRender();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        handler.post(tick);
    }

    @Override protected void onPause() {
        stop();
        project.save();
        handler.removeCallbacks(tick);
        releaseVideo();
        vpLoaded = "";
        super.onPause();
    }

    private void refresh() { timeline.validate(); }

    // ---------- Lecture / enregistrement ----------

    private void play() {
        stop();
        if (timeline.playhead >= project.length() + project.tail() && !project.loopOn) timeline.playhead = 0;
        try {
            engine.start(timeline.playhead, false);
        } catch (Exception e) {
            toast(e.getMessage());
            return;
        }
        if (engine.pending > 0) toast("⏳ Mbola eo am-panodinana ny noise réduction / auto-tune: tsy mbola henoina ireo");
        startPrompter();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void startPrompter() {
        if (prompter.getVisibility() != View.VISIBLE) return;
        if (timeline.playhead == 0) prompter.reset();
        prompter.start();
    }

    private void record() {
        if (engine.isRecording()) { stop(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        stop();
        int target = timeline.selectedTrack;
        if (target >= project.tracks.size()) target = -1;
        project.push();
        project.targetTrack = target;
        try {
            timeline.selected = null;
            timeline.recordFrom = timeline.playhead;
            timeline.recordTrack = target;
            engine.start(timeline.playhead, true);
            recButton.setLabel("Ajanony");
            startPrompter();
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Settings.monitor && !engine.monitoring())
                toast("Tsy mandre ny feonao: ampidiro ny casque (na safidio ny casque ao amin'ny Réglages > Audio)");
            else if (Settings.monitor && engine.directMonitor())
                toast(Retour.lastLowLatency ? "⚡ Retour direct mandeha (≈ " + Retour.lastLatencyMs + " ms)"
                        : "⚡ Retour direct mandeha (mode mahazatra: mety misy retard kely)");
        } catch (Exception e) {
            timeline.recordFrom = -1;
            toast(e.getMessage());
        }
    }

    private void stop() {
        preview.stop();
        Project.Clip c = engine.stop();
        prompter.stop();
        timeline.recordFrom = -1;
        recButton.setLabel("Record");
        if (c != null) {
            timeline.select(c);
            timeline.playhead = c.start;
            ensureRender();
        }
        refresh();
    }

    @Override public void scrubStart() {
        resume = engine.isRunning() && !engine.isRecording();
        if (resume) engine.stop();
    }

    @Override public void scrubEnd() {
        if (resume && timeline.playhead < project.length() + project.tail()) engine.start(timeline.playhead, false);
        resume = false;
    }

    @Override public void beforeChange() { stop(); project.push(); }

    @Override public void changed() {
        project.save();
        refresh();
        ensureRender();
        buildTools();
    }

    @Override public void picked(boolean clip) {
        if (tab <= 1) setTab(timeline.multiMode ? 0 : clip ? 0 : 1);
    }

    // ---------- Menu ----------

    private final class Opts {
        final List<String> names = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();

        Opts add(String n, Runnable a) {
            names.add(n);
            acts.add(a);
            return this;
        }

        void show(String title) {
            new AlertDialog.Builder(MainActivity.this).setTitle(title)
                    .setItems(names.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
        }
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
        sliderDialog(title, max, read.get(project.tracks.get(timeline.selectedTrack)), 0,
                x -> track(t -> write.set(t, x)));
    }

    private void history(boolean redo) {
        stop();
        if (!(redo ? project.redo() : project.undo())) toast("Tsy misy intsony");
        timeline.selected = null;
        refresh();
        ensureRender();
        buildTools();
    }

    // ---------- Piste ----------

    @Override public void addTrack() {
        stop();
        new Opts()
                .add("🎙 Record (piste vaovao)", () -> { timeline.selectedTrack = -1; record(); })
                .add("📁 Upload audio (na feon'ny video)", () -> pick(-1))
                .add("🎞 Upload video (hanaraka rehefa mandray feo)", this::pickVideo)
                .add("🎵 Piste Musique foana (tsy misy effet)", () -> {
                    project.push();
                    timeline.selectedTrack = project.addTrack("Piste " + (project.tracks.size() + 1));
                    changed();
                })
                .add("🎤 Piste Voix (effet par défaut ny projet)", () -> {
                    project.push();
                    int vi = project.addTrack("Voix " + (project.tracks.size() + 1));
                    Project.Track nt = project.tracks.get(vi);
                    nt.voice = true;
                    for (Fx f : Presets.chain(project.defaultPreset())) nt.fx.add(f);
                    timeline.selectedTrack = vi;
                    changed();
                })
                .add("✨ Piste misy preset (Hira, Rap, Poème...)", () -> {
                    project.push();
                    int ti = project.addTrack("Voix " + (project.tracks.size() + 1));
                    timeline.selectedTrack = ti;
                    changed();
                    presets(ti);
                })
                .show("Ajouter piste");
    }

    @Override public void trackMenu(int index) {
        stop();
        Project.Track t = project.tracks.get(index);
        new Opts()
                .add((t.voice ? "🎤 Karazana: Voix" : "🎵 Karazana: Musique") + " (ovaina)", () -> typeMenu(index))
                .add("🎛 Effets ny piste", () -> rack(index))
                .add("✨ Presets", () -> presets(index))
                .add("🎙 Record eto", this::record)
                .add("📁 Upload audio eto", () -> pick(index))
                .add("🔊 Volume", () -> trackSlider("Volume %", 200, k -> Math.round(k.volume * 100), (k, x) -> k.volume = x / 100f))
                .add("↔ Pan G/D", () -> trackSlider("Pan (100 = afovoany)", 200, k -> Math.round(k.pan * 100) + 100, (k, x) -> k.pan = (x - 100) / 100f))
                .add(t.mute ? "Esory ny Mute" : "Mute", () -> track(k -> k.mute = !k.mute))
                .add(t.solo ? "Esory ny Solo" : "Solo", () -> track(k -> k.solo = !k.solo))
                .add("✏ Ovay anarana", () -> rename(index))
                .add("🗑 Fafao ilay piste", () -> deleteTrack(index))
                .show(t.name);
    }

    private void typeMenu(int ti) {
        stop();
        if (ti < 0 || ti >= project.tracks.size()) return;
        final Project.Track t = project.tracks.get(ti);
        String def = Presets.NAMES[project.defaultPreset()];
        new Opts()
                .add((t.voice ? "" : "✓ ") + "🎵 Musique (tsy misy effet)", () -> setType(ti, false))
                .add((t.voice ? "✓ " : "") + "🎤 Voix (effet par défaut: " + def + ")", () -> setType(ti, true))
                .show("Karazan'ny piste: " + t.name);
    }

    private void setType(int ti, boolean voice) {
        final Project.Track t = project.tracks.get(ti);
        Runnable go = () -> {
            project.push();
            t.voice = voice;
            t.fx.clear();
            if (voice) for (Fx f : Presets.chain(project.defaultPreset())) t.fx.add(f);
            changed();
            toast(voice ? "🎤 Voix: napetraka ny effet par défaut (azo ovaina ao amin'ny 🎛 Effets)" : "🎵 Musique: nesorina ny effet");
        };
        if (!t.fx.isEmpty()) {
            new AlertDialog.Builder(this).setMessage("Hosoloina ny effet misy ao amin'ity piste ity. Tohizana?")
                    .setPositiveButton("Eny", (d, w) -> go.run())
                    .setNegativeButton("Tsia", null).show();
        } else {
            go.run();
        }
    }

    private void envMenu() {
        stop();
        Opts o = new Opts();
        o.add(timeline.envMode ? "⏹ Atsaharo ny mode enveloppe" : "📈 Alefaso ny mode enveloppe (volume miovaova)", () -> {
            if (!timeline.envMode && needTrack()) return;
            timeline.envMode = !timeline.envMode;
            if (timeline.envMode) {
                timeline.multiMode = false;
                timeline.multi.clear();
                toast("📈 Tsindrio ny piste hanampy point; tarihina ny point; tazomy ny point hamafa azy");
            }
            timeline.invalidate();
            buildTools();
        });
        if (timeline.selectedTrack >= 0 && timeline.selectedTrack < project.tracks.size()
                && !project.tracks.get(timeline.selectedTrack).env.isEmpty()) {
            o.add("🧹 Fafao ny point rehetra ao amin'ity piste ity", () -> track(t -> t.env.clear()));
        }
        o.show("📈 Enveloppe volume");
    }

    // ---------- Sélection clip maromaro ----------

    private interface MultiEdit { void run(List<Project.Clip> l); }

    private void toggleMulti() {
        stop();
        timeline.multiMode = !timeline.multiMode;
        timeline.multi.clear();
        if (timeline.multiMode) {
            timeline.envMode = false;
            if (timeline.selected != null) timeline.multi.add(timeline.selected);
            timeline.selected = null;
            toast("☑ Tsindrio ny clip hovidiana (ao anaty piste iray). Avy eo misafidia ny asa.");
        }
        timeline.invalidate();
        buildTools();
    }

    private void multiTools() {
        tool("☑", "Sélectionner", 0xFFCC7A00, this::toggleMulti).setActive(true);
        tool("✅", "Tout", 0xFF1E3163, () -> {
            int tr = !timeline.multi.isEmpty() ? timeline.multi.iterator().next().track : timeline.selectedTrack;
            if (tr < 0) { toast("Tsindrio aloha ny clip na ny piste"); return; }
            timeline.multi.clear();
            for (Project.Clip c : project.clips) if (c.track == tr) timeline.multi.add(c);
            timeline.invalidate();
        });
        tool("🔗", "Fusionner", 0xFF6A1FD0, this::multiMerge);
        tool("📋", "Kopia", 0xFF1650C8, () -> multiEdit(l -> {
            int a = Integer.MAX_VALUE, z = 0;
            for (Project.Clip c : l) { a = Math.min(a, c.start); z = Math.max(z, c.end()); }
            List<Project.Clip> made = new ArrayList<>();
            for (Project.Clip c : l) {
                Project.Clip n = c.copy();
                n.start = c.start + (z - a);
                project.clips.add(n);
                made.add(n);
            }
            timeline.multi.clear();
            timeline.multi.addAll(made);
        }));
        tool("🗑", "Fafao", 0xFFB3145A, () -> multiEdit(l -> {
            project.clips.removeAll(l);
            timeline.multi.clear();
        }));
        tool("🔊", "Gain", 0xFF0E7C66, this::multiGain);
        tool("🌅", "Fade", 0xFF0B7F93, this::multiFade);
        tool("📏", "Aligner", 0xFF1E3163, () -> multiEdit(l -> {
            int pos = l.get(0).start;
            for (Project.Clip c : l) { c.start = pos; pos = c.end(); }
        }));
        tool("📍", "Afindra eto", 0xFF1E3163, () -> multiEdit(l -> {
            int d = timeline.playhead - l.get(0).start;
            for (Project.Clip c : l) c.start = Math.max(0, c.start + d);
        }));
    }

    private void multiEdit(MultiEdit e) {
        stop();
        if (timeline.multi.isEmpty()) {
            toast("Tsindrio aloha ny clip iray na maromaro");
            return;
        }
        project.push();
        List<Project.Clip> l = new ArrayList<>(timeline.multi);
        l.sort((a, b) -> Integer.compare(a.start, b.start));
        e.run(l);
        changed();
    }

    private void multiGain() {
        stop();
        if (timeline.multi.isEmpty()) { toast("Tsindrio aloha ny clip"); return; }
        LinearLayout l = vbox();
        SeekBar a = seek(l, "Gain ny clip voafidy", 0, 300, 100, " %");
        new AlertDialog.Builder(this).setTitle("🔊 Gain (clip " + timeline.multi.size() + ")").setView(l)
                .setPositiveButton("OK", (d, w) -> multiEdit(list -> { for (Project.Clip c : list) c.gain = val(a) / 100f; }))
                .setNeutralButton("Normaliser", (d, w) -> multiEdit(list -> {
                    for (Project.Clip c : list) {
                        float pk = project.peak(c);
                        if (pk > 0.001f) c.gain = Math.min(8f, 0.9f / pk);
                    }
                }))
                .setNegativeButton("Aoka", null).show();
    }

    private void multiFade() {
        stop();
        if (timeline.multi.isEmpty()) { toast("Tsindrio aloha ny clip"); return; }
        LinearLayout l = vbox();
        SeekBar a = seek(l, "Fade in", 0, 3000, 0, " ms");
        SeekBar b = seek(l, "Fade out", 0, 3000, 0, " ms");
        new AlertDialog.Builder(this).setTitle("🌅 Fade (clip " + timeline.multi.size() + ")").setView(l)
                .setPositiveButton("OK", (d, w) -> {
                    int fi = val(a) * Dsp.SR / 1000, fo = val(b) * Dsp.SR / 1000;
                    multiEdit(list -> { for (Project.Clip c : list) { c.fadeIn = fi; c.fadeOut = fo; } });
                })
                .setNegativeButton("Aoka", null).show();
    }

    private void multiMerge() {
        stop();
        final List<Project.Clip> l = new ArrayList<>(timeline.multi);
        if (l.size() < 2) {
            toast("Safidio ny clip roa farafahakeliny (ao anaty piste iray)");
            return;
        }
        int a = Integer.MAX_VALUE, z = 0;
        for (Project.Clip c : l) { a = Math.min(a, c.start); z = Math.max(z, c.end()); }
        final int s0 = a, e0 = z;
        final File[] out = new File[1];
        background("Mampiray ny clip…", () -> out[0] = project.mergeWrite(l, s0, e0), null, () -> {
            project.push();
            Project.Clip m = project.mergeApply(l, out[0], s0, e0 - s0);
            timeline.multi.clear();
            timeline.multi.add(m);
            timeline.selectedTrack = m.track;
            project.save();
            refresh();
            ensureRender();
            buildTools();
            toast("🔗 Voafangaro ho clip iray ireo clip " + l.size());
        });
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

    private void deleteTrack(int index) {
        new AlertDialog.Builder(this).setMessage("Fafana ny piste sy ny clip ao anatiny?")
                .setPositiveButton("Eny", (d, w) -> {
                    project.push();
                    project.removeTrack(index);
                    timeline.selected = null;
                    timeline.selectedTrack = -1;
                    changed();
                })
                .setNegativeButton("Tsia", null).show();
    }

    // ---------- Rack effet ao amin'ny piste ----------

    private void rack(int ti) {
        stop();
        if (ti < 0 || ti >= project.tracks.size()) return;
        Project.Track t = project.tracks.get(ti);
        Opts m = new Opts();
        m.add("✨ Presets (hisolo ny effet rehetra)", () -> presets(ti));
        m.add("🔊 Henoy ny piste miaraka amin'ny effet", () -> previewTrack(ti));
        for (int i = 0; i < t.fx.size(); i++) {
            final int fi = i;
            Fx f = t.fx.get(i);
            m.add((f.on ? "● " : "○ ") + Fx.ICONS[f.type] + " " + Fx.NAMES[f.type] + "  —  " + f.summary(), () -> fxMenu(ti, fi));
        }
        m.add("＋ Ampio effet", () -> addFx(ti));
        if (!t.fx.isEmpty()) m.add("🗑 Esory ny effet rehetra", () -> {
            project.push();
            t.fx.clear();
            fxChanged();
            rack(ti);
        });
        m.show("🎛 Effets: " + t.name + "  (hiasa amin'ny feo rehetra ao)");
    }

    private void fxChanged() {
        project.save();
        ensureRender();
        timeline.invalidate();
        buildTools();
    }

    private void presets(int ti) {
        stop();
        Opts m = new Opts();
        for (int i = 0; i < Presets.NAMES.length; i++) {
            final int k = i;
            m.add(Presets.NAMES[i] + " — " + Presets.DESC[i], () -> {
                project.push();
                Project.Track t = project.tracks.get(ti);
                t.fx.clear();
                t.voice = true;
                for (Fx f : Presets.chain(k)) t.fx.add(f);
                fxChanged();
                rack(ti);
            });
        }
        m.show("✨ Preset ho an'ny " + project.tracks.get(ti).name);
    }

    private void addFx(int ti) {
        Project.Track t = project.tracks.get(ti);
        Opts m = new Opts();
        for (int type = 0; type < Fx.COUNT; type++) {
            final int ty = type;
            boolean has = false;
            for (Fx f : t.fx) has |= f.type == type;
            if (has) continue;
            m.add(Fx.ICONS[type] + " " + Fx.NAMES[type], () -> {
                project.push();
                t.fx.add(new Fx(ty));
                java.util.Collections.sort(t.fx, (a, b) -> Integer.compare(a.type, b.type));
                fxChanged();
                fxEdit(ti, t.fx.size() - 1 < 0 ? 0 : indexOf(t, ty));
            });
        }
        if (m.names.isEmpty()) { toast("Efa ao daholo ny effet"); rack(ti); return; }
        m.show("＋ Ampio effet");
    }

    private int indexOf(Project.Track t, int type) {
        for (int i = 0; i < t.fx.size(); i++) if (t.fx.get(i).type == type) return i;
        return 0;
    }

    private void fxMenu(int ti, int fi) {
        Project.Track t = project.tracks.get(ti);
        Fx f = t.fx.get(fi);
        new Opts()
                .add("✏ Ovay ny réglage", () -> fxEdit(ti, fi))
                .add(f.on ? "⏸ Atsahatra (bypass)" : "▶ Alefaso indray", () -> {
                    project.push();
                    f.on = !f.on;
                    fxChanged();
                    rack(ti);
                })
                .add("🗑 Esory", () -> {
                    project.push();
                    t.fx.remove(fi);
                    fxChanged();
                    rack(ti);
                })
                .add("◀ Miverina", () -> rack(ti))
                .show(Fx.ICONS[f.type] + " " + Fx.NAMES[f.type]);
    }

    private List<Fx> chainOf(Project.Track t) {
        List<Fx> l = new ArrayList<>();
        for (Fx f : t.fx) l.add(f.copy());
        return l;
    }

    /** Mifidy ampahany 5 segondra amin'ny piste dia mihodina miaraka amin'ny effet. */
    private boolean startPreview(int ti, boolean withOthers, List<Fx> chain) {
        stop();
        int from = timeline.playhead;
        Project.Clip c = null;
        for (Project.Clip k : project.clips) if (k.track == ti && from >= k.start && from < k.end()) c = k;
        if (c == null)
            for (Project.Clip k : project.clips) if (k.track == ti && (c == null || k.start < c.start)) c = k;
        if (c == null) { toast("Tsy misy feo ao amin'ity piste ity"); return false; }
        if (from < c.start || c.end() - from < Dsp.SR) from = c.start;
        int len = Math.min(Dsp.SR * 5, c.end() - from);
        if (len < Dsp.SR / 4 || !preview.start(ti, from, len, withOthers, chain)) {
            toast("Foana ny ampahany voafidy: apetaho ny curseur eo amin'ny feo");
            return false;
        }
        return true;
    }

    private void previewTrack(int ti) {
        if (!startPreview(ti, true, chainOf(project.tracks.get(ti)))) { rack(ti); return; }
        new AlertDialog.Builder(this).setTitle("🔊 Prévisualisation")
                .setMessage("Mihodina ny ampahany 5 segondra amin'ny piste, miaraka amin'ny effet rehetra.")
                .setPositiveButton("■ Atsaharo", null)
                .setOnDismissListener(d -> { preview.stop(); rack(ti); }).show();
    }

    private void fxEdit(int ti, int fi) {
        Project.Track t = project.tracks.get(ti);
        if (fi < 0 || fi >= t.fx.size()) { rack(ti); return; }
        Fx f = t.fx.get(fi);
        LinearLayout l = vbox();
        List<SeekBar> bars = new ArrayList<>();
        final boolean[] playing = {false};
        final CheckBox with = new CheckBox(this);
        final CheckBox bypass = new CheckBox(this);
        final Runnable[] refresh = new Runnable[1];
        final Runnable debounce = () -> {
            handler.removeCallbacks(refresh[0]);
            handler.postDelayed(refresh[0], 200);
        };
        // Chaîne ho an'ny prévisualisation: ity effet ity miaraka amin'ny réglage ankehitriny
        final java.util.function.Supplier<List<Fx>> chain = () -> {
            List<Fx> c = chainOf(t);
            float[] p = new float[f.p.length];
            for (int i = 0; i < p.length; i++) p[i] = val(bars.get(i));
            Fx e = new Fx(f.type, p);
            e.on = !bypass.isChecked();
            c.set(fi, e);
            return c;
        };
        refresh[0] = () -> { if (playing[0]) preview.update(chain.get()); };
        for (int i = 0; i < f.p.length; i++)
            bars.add(seek(l, Fx.LABELS[f.type][i], Fx.RANGE[f.type][i][0], Fx.RANGE[f.type][i][1], Math.round(f.p[i]), Fx.UNITS[f.type][i], debounce));

        TextView head = label(13);
        head.setGravity(Gravity.LEFT);
        head.setText("🔊 Prévisualisation (ampahany 5 segondra, mihatsara mivantana rehefa mamindra slider)");
        l.addView(head);
        with.setText("Miaraka amin'ny piste hafa (instru)");
        with.setTextColor(0xFFDCE4FF);
        with.setChecked(true);
        bypass.setText("Tsy misy ity effet ity (fampitahana)");
        bypass.setTextColor(0xFFDCE4FF);
        Button toggle = flat("▶ Henoy", null);
        toggle.setOnClickListener(v -> {
            if (playing[0]) {
                preview.stop();
                playing[0] = false;
                toggle.setText("▶ Henoy");
            } else if (startPreview(ti, with.isChecked(), chain.get())) {
                playing[0] = true;
                toggle.setText("■ Atsaharo");
            }
        });
        with.setOnCheckedChangeListener((b, c) -> {
            if (playing[0]) startPreview(ti, c, chain.get());
        });
        bypass.setOnCheckedChangeListener((b, c) -> { if (playing[0]) preview.update(chain.get()); });
        l.addView(toggle);
        l.addView(with);
        l.addView(bypass);
        if (f.offline()) {
            TextView n = label(11);
            n.setText("Ny noise réduction sy auto-tune dia mila segondra vitsy vao re ny fiovana. Averina atao eo ambadika ho azy rehefa OK.");
            l.addView(n);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this).setTitle(Fx.ICONS[f.type] + " " + Fx.NAMES[f.type]).setView(sv)
                .setPositiveButton("OK", (d, w) -> {
                    project.push();
                    for (int i = 0; i < f.p.length; i++) f.p[i] = val(bars.get(i));
                    f.on = true;
                    fxChanged();
                    rack(ti);
                })
                .setNegativeButton("Aoka", (d, w) -> rack(ti))
                .setOnDismissListener(d -> {
                    handler.removeCallbacks(refresh[0]);
                    preview.stop();
                }).show();
    }

    // ---------- Effet an'ny clip (fade, gain, tonalité, tempo) ----------

    private void fade() {
        stop();
        if (needSelection()) return;
        Project.Clip c = timeline.selected;
        LinearLayout l = vbox();
        SeekBar a = seek(l, "Fade in", 0, 3000, c.fadeIn * 1000 / Dsp.SR, " ms");
        SeekBar b = seek(l, "Fade out", 0, 3000, c.fadeOut * 1000 / Dsp.SR, " ms");
        new AlertDialog.Builder(this).setTitle("🌅 Fade").setView(l)
                .setPositiveButton("OK", (d, w) -> {
                    int fi = val(a) * Dsp.SR / 1000, fo = val(b) * Dsp.SR / 1000;
                    edit(cl -> { cl.fadeIn = fi; cl.fadeOut = fo; });
                })
                .setNegativeButton("Aoka", null).show();
    }

    private void clipGain() {
        stop();
        if (needSelection()) return;
        Project.Clip c = timeline.selected;
        LinearLayout l = vbox();
        SeekBar a = seek(l, "Gain ny clip", 0, 300, Math.round(c.gain * 100), " %");
        new AlertDialog.Builder(this).setTitle("🔊 Gain").setView(l)
                .setPositiveButton("OK", (d, w) -> edit(cl -> cl.gain = val(a) / 100f))
                .setNeutralButton("Normaliser", (d, w) -> edit(cl -> {
                    float pk = project.peak(cl);
                    if (pk > 0.001f) cl.gain = Math.min(8f, 0.9f / pk);
                }))
                .setNegativeButton("Aoka", null).show();
    }

    private interface Fx2 { float[][] run(float[][] st); }

    private void applyStereo(Fx2 fx) {
        stop();
        if (needSelection()) return;
        Project.Clip c = timeline.selected;
        project.push();
        background("Eo am-panodinana ny feo…", () -> {
            float[][] r = fx.run(project.stereo(c));
            project.replaceStereo(c, r[0], r[1]);
            project.save();
        }, "Vita (azo averina ny original: Clip > Original)", null);
    }

    private void pitch() {
        stop();
        if (needSelection()) return;
        sliderDialog("Tonalité (semitons)", 24, 12, 12, x -> {
            if (x == 12) return;
            applyStereo(st -> Dsp.transpose(st, x - 12));
        });
    }

    private void tempo() {
        stop();
        if (needSelection()) return;
        sliderDialog("Hafainganana % (100 = tsy miova)", 150, 50, -50, x -> {
            if (x + 50 == 100) return;
            applyStereo(st -> Dsp.stretch(st, 100.0 / (x + 50)));
        });
    }

    // ---------- Dialogs ----------

    private SeekBar seek(LinearLayout parent, String title, int min, int max, int value, String unit) {
        return seek(parent, title, min, max, value, unit, null);
    }

    private SeekBar seek(LinearLayout parent, String title, int min, int max, int value, String unit, Runnable change) {
        TextView t = label(13);
        t.setGravity(Gravity.LEFT);
        t.setText(title + ": " + value + unit);
        SeekBar s = new SeekBar(this);
        s.setMax(max - min);
        s.setProgress(Math.max(0, Math.min(max - min, value - min)));
        s.setTag(min);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean u) {
                t.setText(title + ": " + (p + min) + unit);
                if (u && change != null) change.run();
            }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
        parent.addView(t);
        parent.addView(s);
        return s;
    }

    private int val(SeekBar s) { return (Integer) s.getTag() + s.getProgress(); }

    private void sliderDialog(String title, int max, int value, int offset, Value v) {
        LinearLayout l = vbox();
        SeekBar s = seek(l, title, -offset, max - offset, value - offset, "");
        new AlertDialog.Builder(this).setTitle(title).setView(l)
                .setPositiveButton("OK", (d, w) -> v.set(val(s) + offset))
                .setNegativeButton("Aoka", null).show();
    }

    private interface Job { void run() throws Exception; }

    @SuppressWarnings("deprecation")
    private void background(String message, Job job, String success, Runnable after) {
        ProgressDialog d = ProgressDialog.show(this, null, message, true, false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            String result = success;
            boolean ok = true;
            try {
                job.run();
            } catch (Throwable e) {
                ok = false;
                result = e instanceof OutOfMemoryError ? "Tsy ampy ny memory: fohezo ny clip" : "Tsy nety: " + e.getMessage();
            }
            String text = result;
            boolean good = ok;
            handler.post(() -> {
                if (!isDestroyed()) d.dismiss();
                refresh();
                ensureRender();
                if (text != null) toast(text);
                if (good && after != null) after.run();
            });
        }).start();
    }

    /** Mamoaka ny noise réduction sy auto-tune eo ambadika. */
    private void ensureRender() {
        if (rendering || project.pending().isEmpty()) return;
        rendering = true;
        final Project p = project;
        new Thread(() -> {
            try {
                while (true) {
                    List<Project.Job> jobs = p.pending();
                    if (jobs.isEmpty()) break;
                    for (Project.Job j : jobs) p.render(j);
                }
            } catch (Throwable e) {
                String msg = e instanceof OutOfMemoryError ? "Tsy ampy ny memory ho an'ny effet" : "Tsy nety ny effet: " + e.getMessage();
                handler.post(() -> toast(msg));
            } finally {
                rendering = false;
                handler.post(() -> timeline.invalidate());
            }
        }).start();
    }

    // ---------- Projet maromaro ----------

    private void projects() {
        stop();
        project.save();
        List<Project.Info> list = Project.list(this);
        Opts m = new Opts();
        m.add("＋ Projet vaovao", this::newProject);
        SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.US);
        for (Project.Info i : list) {
            m.add((i.id.equals(project.id) ? "● " : "") + i.name + "   " + time(i.frames) + "   " + f.format(new Date(i.modified)),
                    () -> projectMenu(i));
        }
        m.show("📁 Ny projet-nao (voatahiry ho azy)");
    }

    private void projectMenu(Project.Info i) {
        new Opts()
                .add("📂 Sokafy", () -> switchTo(Project.open(this, i.id)))
                .add("✏ Ovay anarana", () -> promptName("Anarana vaovao", i.name, n -> {
                    if (i.id.equals(project.id)) { project.rename(n); projName.setText("📁 " + n + " ▾"); }
                    else Project.renameById(this, i.id, n);
                }))
                .add("📋 Kopia", () -> background("Mamerina…", () -> Project.duplicate(this, i.id, i.name + " (kopia)"), "Vita", this::projects))
                .add("🗑 Fafao", () -> new AlertDialog.Builder(this).setMessage("Hofafana tanteraka ny \"" + i.name + "\"?")
                        .setPositiveButton("Eny", (d, w) -> {
                            boolean current = i.id.equals(project.id);
                            Project.delete(this, i.id);
                            if (current) {
                                List<Project.Info> rest = Project.list(this);
                                switchTo(rest.isEmpty() ? Project.create(this, "Projet 1", 5) : Project.open(this, rest.get(0).id));
                            } else projects();
                        })
                        .setNegativeButton("Tsia", null).show())
                .show(i.name);
    }

    private interface Name { void ok(String n); }

    private void promptName(String title, String def, Name cb) {
        EditText e = new EditText(this);
        e.setText(def);
        e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle(title).setView(e)
                .setPositiveButton("OK", (d, w) -> {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty()) cb.ok(n);
                })
                .setNegativeButton("Aoka", null).show();
    }

    private void renameProject() {
        promptName("Anaran'ny projet", project.name, n -> { project.rename(n); projName.setText("📁 " + n + " ▾"); });
    }

    private void newProject() {
        Opts m = new Opts();
        for (int i = 0; i < Project.KINDS.length; i++) {
            final int k = i;
            m.add(Project.KINDS[i], () -> promptName("Anaran'ny projet", "Projet " + (Project.list(this).size() + 1),
                    n -> switchTo(Project.create(this, n, k))));
        }
        m.show("Karazana projet (misy effet vonona)");
    }

    private void switchTo(Project p) {
        stop();
        project.save();
        project = p;
        preview.stop();
        engine = new Engine(this, p);
        preview = new Preview(this, p);
        applyProject();
    }

    // ---------- Loop, marker, lyrics ----------

    private void loopMenu() {
        stop();
        new Opts()
                .add("A = eto (fiandohan'ny loop)", () -> { project.loopStart = timeline.playhead; if (project.loopEnd <= project.loopStart) project.loopEnd = project.loopStart + Dsp.SR * 4; project.save(); timeline.invalidate(); })
                .add("B = eto (faran'ny loop)", () -> { if (timeline.playhead > project.loopStart) { project.loopEnd = timeline.playhead; project.save(); timeline.invalidate(); } else toast("B tsy maintsy aorian'ny A"); })
                .add(project.loopOn ? "⏹ Atsaharo ny loop" : "🔁 Alefaso ny loop", () -> { project.loopOn = !project.loopOn; project.save(); buildTools(); timeline.invalidate(); })
                .add("Loop = clip voafidy", () -> { if (!needSelection()) { project.loopStart = timeline.selected.start; project.loopEnd = timeline.selected.end(); project.loopOn = true; project.save(); buildTools(); timeline.invalidate(); } })
                .add("🗑 Esory ny loop", () -> { project.loopOn = false; project.loopStart = project.loopEnd = 0; project.save(); buildTools(); timeline.invalidate(); })
                .show("🔁 Loop");
    }

    private void markerMenu() {
        stop();
        Opts m = new Opts();
        m.add("＋ Ampio marker eto", () -> {
            project.markers.add(timeline.playhead);
            java.util.Collections.sort(project.markers);
            project.save();
            timeline.invalidate();
        });
        m.add("🗑 Fafao ny marker akaiky indrindra", () -> {
            int best = -1;
            for (int i = 0; i < project.markers.size(); i++)
                if (best < 0 || Math.abs(project.markers.get(i) - timeline.playhead) < Math.abs(project.markers.get(best) - timeline.playhead)) best = i;
            if (best >= 0) { project.markers.remove(best); project.save(); timeline.invalidate(); }
        });
        for (int i = 0; i < project.markers.size(); i++) {
            final int pos = project.markers.get(i);
            m.add("📌 " + (i + 1) + "  —  " + time(pos), () -> timeline.follow(pos));
        }
        m.show("📌 Marker");
    }

    private void lyrics() {
        stop();
        LinearLayout l = vbox();
        EditText e = new EditText(this);
        e.setText(project.lyrics);
        e.setHint("Soraty eto ny tononkira / ny lahatsoratra...");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(6);
        e.setGravity(Gravity.TOP);
        l.addView(e);
        SeekBar s = seek(l, "Hafainganan'ny fihodinana", 5, 120, project.lyricsSpeed, "");
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this).setTitle("🎤 Lyrics / Lahatsoratra").setView(sv)
                .setPositiveButton("OK", (d, w) -> {
                    project.lyrics = e.getText().toString();
                    project.lyricsSpeed = val(s);
                    project.save();
                    lyricsVisible = !project.lyrics.isEmpty();
                    prompter.setText(project.lyrics);
                    prompter.setSpeed(project.lyricsSpeed);
                    prompter.setVisibility(lyricsVisible ? View.VISIBLE : View.GONE);
                    prompter.reset();
                    buildTools();
                })
                .setNegativeButton("Aoka", null).show();
    }

    private void toggleLyrics() {
        if (project.lyrics.isEmpty()) { lyrics(); return; }
        lyricsVisible = !lyricsVisible;
        prompter.setVisibility(lyricsVisible ? View.VISIBLE : View.GONE);
        buildTools();
    }

    // ---------- Audio: entrée / sortie, casque / appareil ----------

    private String deviceName(int id, boolean input) {
        if (id < 0) return "Auto";
        AudioDeviceInfo d = Devices.find(am, id, input);
        return d == null ? "Auto (tsy hita ilay voafidy)" : Devices.label(d);
    }

    private void pickDevice(boolean input, Runnable done) {
        List<AudioDeviceInfo> devs = Devices.list(am, input);
        String[] names = new String[devs.size() + 1];
        names[0] = "Auto (ny téléphone no misafidy)";
        for (int i = 0; i < devs.size(); i++) names[i + 1] = Devices.label(devs.get(i));
        new AlertDialog.Builder(this).setTitle(input ? "Entrée (micro)" : "Sortie (écoute)")
                .setItems(names, (d, w) -> {
                    int id = w == 0 ? -1 : devs.get(w - 1).getId();
                    if (input) Settings.inputId = id; else Settings.outputId = id;
                    Settings.save(this);
                    done.run();
                }).show();
    }

    private Button flat(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    private void audioSettings() {
        stop();
        LinearLayout l = vbox();
        final AlertDialog[] dlg = new AlertDialog[1];
        Runnable reopen = () -> { if (dlg[0] != null) dlg[0].dismiss(); audioSettings(); };

        LinearLayout quick = new LinearLayout(this);
        Button hp = flat("🎧 Casque", v -> {
            if (Devices.useHeadset(am)) { Settings.save(this); reopen.run(); }
            else toast("Tsy hita ny casque. Ampidiro aloha.");
        });
        Button ap = flat("📱 Appareil", v -> { Devices.useDevice(am); Settings.save(this); reopen.run(); });
        quick.addView(hp, new LinearLayout.LayoutParams(0, -2, 1));
        quick.addView(ap, new LinearLayout.LayoutParams(0, -2, 1));
        l.addView(quick);

        TextView t1 = label(12);
        t1.setGravity(Gravity.LEFT);
        t1.setText("Entrée (micro): " + deviceName(Settings.inputId, true));
        l.addView(t1);
        l.addView(flat("Ovay ny micro", v -> pickDevice(true, reopen)));
        TextView t2 = label(12);
        t2.setGravity(Gravity.LEFT);
        t2.setText("Sortie (henoina): " + deviceName(Settings.outputId, false));
        l.addView(t2);
        l.addView(flat("Ovay ny sortie", v -> pickDevice(false, reopen)));

        CheckBox mon = new CheckBox(this);
        mon.setText("Retour: mandre ny feonao ao amin'ny casque rehefa mandray feo (azo ovaina foana rehefa mandray feo)");
        mon.setTextColor(0xFFDCE4FF);
        mon.setChecked(Settings.monitor);
        l.addView(mon);
        directBox = new CheckBox(this);
        directBox.setText("⚡ Retour direct (haingana indrindra, tsy misy effet). Esory ny tick raha te hihaino ny feonao miaraka amin'ny effet (tara kokoa)");
        directBox.setTextColor(0xFFDCE4FF);
        directBox.setChecked(Settings.monitorMode == 0);
        l.addView(directBox);
        SeekBar monVol = seek(l, "Volume ny retour (feonao ao amin'ny casque)", 0, 100, Settings.monitorPct, " %");
        CheckBox met = new CheckBox(this);
        met.setText("Metronome");
        met.setTextColor(0xFFDCE4FF);
        met.setChecked(Settings.metronome);
        l.addView(met);
        SeekBar count = seek(l, "Count-in (mesure alohan'ny record)", 0, 2, Settings.countIn, "");
        SeekBar bpm = seek(l, "BPM", 30, 250, project.bpm, "");
        SeekBar gain = seek(l, "Gain micro", 20, 400, Settings.gainPct, " %");
        SeekBar lat = seek(l, "Latence (ms)", 0, 500, Settings.latencyMs, " ms");
        l.addView(flat("📏 Mandrefy ho azy ny latence", v -> {
            apply(mon, met, count, bpm, gain, lat, monVol);
            dlg[0].dismiss();
            calibrate();
        }));
        TextView tip = label(11);
        tip.setText("Soso-kevitra: casque misy fil no tsara indrindra. Ny Bluetooth dia mahatonga latence lehibe.");
        l.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        dlg[0] = new AlertDialog.Builder(this).setTitle("🎧 Audio").setView(sv)
                .setPositiveButton("OK", (d, w) -> apply(mon, met, count, bpm, gain, lat, monVol))
                .setNegativeButton("Aoka", null).create();
        dlg[0].show();
    }

    private void apply(CheckBox mon, CheckBox met, SeekBar count, SeekBar bpm, SeekBar gain, SeekBar lat, SeekBar monVol) {
        Settings.monitor = mon.isChecked();
        if (directBox != null) Settings.monitorMode = directBox.isChecked() ? 0 : 1;
        Settings.monitorPct = val(monVol);
        Settings.metronome = met.isChecked();
        Settings.countIn = val(count);
        Settings.gainPct = val(gain);
        Settings.latencyMs = val(lat);
        Settings.save(this);
        project.bpm = val(bpm);
        project.save();
        timeline.invalidate();
        buildTools();
    }

    private void calibrate() {
        stop();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        new AlertDialog.Builder(this).setTitle("📏 Mandrefy ny latence")
                .setMessage("Ataovy mafy ny volume. Apetaho akaikin'ny micro ny haut-parleur (na ny casque rehefa ampiasaina). Hisy feo \"tik\" efatra ho re.")
                .setPositiveButton("Atombohy", (d, w) -> {
                    final int[] r = {-1};
                    background("Mandrefy…", () -> r[0] = engine.calibrate(), null, () -> {
                        if (r[0] >= 0) {
                            Settings.latencyMs = r[0];
                            Settings.save(this);
                            toast("Latence: " + r[0] + " ms");
                        } else toast("Tsy re ny feo. Ampitomboy ny volume ary akaiky kokoa ny micro.");
                    });
                })
                .setNegativeButton("Aoka", null).show();
    }

    // ---------- Tuner ----------

    private void tuner() {
        stop();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        TextView note = label(48);
        note.setText("—");
        TextView cents = label(16);
        cents.setText("Mihirà na mitsoka...");
        LinearLayout l = vbox();
        l.addView(note);
        l.addView(cents);
        final boolean[] on = {true};
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("🎯 Tuner").setView(l)
                .setPositiveButton("Akatony", null).create();
        dlg.setOnDismissListener(d -> on[0] = false);
        dlg.show();
        final float gain = Settings.gainPct / 100f;
        new Thread(() -> {
            AudioRecord r = null;
            try {
                int min = AudioRecord.getMinBufferSize(Dsp.SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                r = new AudioRecord(MediaRecorder.AudioSource.MIC, Dsp.SR, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16384));
                AudioDeviceInfo dev = Devices.find(am, Settings.inputId, true);
                if (dev != null) r.setPreferredDevice(dev);
                r.startRecording();
                short[] buf = new short[8192];
                float[] x = new float[8192];
                while (on[0]) {
                    int got = 0;
                    while (got < buf.length && on[0]) {
                        int n = r.read(buf, got, buf.length - got);
                        if (n <= 0) { Thread.sleep(20); break; }
                        got += n;
                    }
                    if (got < buf.length) continue;
                    for (int i = 0; i < x.length; i++) x[i] = Math.max(-1f, Math.min(1f, buf[i] / 32768f * gain));
                    float[] per = Dsp.periods(x, 4096);
                    float t = per[1] > 0 ? per[1] : per[0];
                    if (t <= 0) continue;
                    double midi = 69 + 12 * Math.log(Dsp.SR / t / 440.0) / Math.log(2);
                    long near = Math.round(midi);
                    int c = (int) Math.round((midi - near) * 100);
                    String name = NOTES[(int) (((near % 12) + 12) % 12)] + (near / 12 - 1);
                    handler.post(() -> {
                        note.setText(name);
                        note.setTextColor(Math.abs(c) < 10 ? 0xFF2DFF8A : 0xFFFFFFFF);
                        cents.setText((c > 0 ? "+" : "") + c + " cents" + (Math.abs(c) < 10 ? "  ✓" : c > 0 ? "  ▼ ambany kokoa" : "  ▲ ambony kokoa"));
                    });
                }
            } catch (Exception ignored) {
            } finally {
                if (r != null) {
                    try { r.stop(); } catch (Exception ignored) { }
                    r.release();
                }
            }
        }).start();
    }

    // ---------- Export ----------

    private String fileBase() {
        return "Gasy_" + project.name.replaceAll("[^\\p{L}\\p{N}]+", "_") + "_"
                + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
    }

    private void export() {
        stop();
        if (project.clips.isEmpty()) { toast("Tsy mbola misy feo"); return; }
        Opts m = new Opts();
        m.add("🎵 M4A 192k (tsara)", () -> doExport(0));
        m.add("📱 M4A 128k (maivana, ho an'ny WhatsApp)", () -> doExport(1));
        m.add("🎼 WAV (kalitao ambony)", () -> doExport(2));
        if (project.videoFile != null) m.add("🎬 Video MP4 (sary + mix)", () -> doExport(3));
        if (project.loopOn && project.loopEnd > project.loopStart) m.add("🔁 M4A: ny loop ihany", () -> doExport(4));
        m.add("🎚 Piste tsirairay (WAV)", () -> doExport(5));
        m.show("Exporter");
    }

    private void doExport(int mode) {
        project.save();
        String base = fileBase();
        Uri[] res = new Uri[1];
        String[] mime = {"audio/mp4"};
        int[] count = {0};
        boolean video = mode == 3;
        background("Export…", () -> {
            int len = project.length() + project.tail();
            File tmp = new File(getCacheDir(), "export.tmp");
            if (mode == 3) {
                Media.mp4(project, new File(project.dir, project.videoFile), tmp);
                mime[0] = "video/mp4";
                res[0] = Media.publish(this, tmp, base + ".mp4", true, "video/mp4");
                count[0] = 1;
            } else if (mode == 5) {
                mime[0] = "audio/x-wav";
                for (int i = 0; i < project.tracks.size(); i++) {
                    Media.wav(project.mixer(i), len, tmp);
                    res[0] = Media.publish(this, tmp, base + "_" + project.tracks.get(i).name.replaceAll("[^\\p{L}\\p{N}]+", "_") + ".wav", false, "audio/x-wav");
                    count[0]++;
                }
            } else if (mode == 2) {
                mime[0] = "audio/x-wav";
                Media.wav(project.mixer(-1), len, tmp);
                res[0] = Media.publish(this, tmp, base + ".wav", false, "audio/x-wav");
                count[0] = 1;
            } else {
                int from = mode == 4 ? project.loopStart : 0;
                int total = mode == 4 ? project.loopEnd - project.loopStart : len;
                Media.m4a(project.mixer(-1), from, total, mode == 1 ? 128000 : 192000, tmp);
                res[0] = Media.publish(this, tmp, base + ".m4a", false, "audio/mp4");
                count[0] = 1;
            }
            tmp.delete();
        }, null, () -> afterExport(res[0], mime[0], video ? "Movies/Gasy Studio" : "Music/Gasy Studio", count[0]));
    }

    private void afterExport(Uri uri, String mime, String where, int count) {
        new AlertDialog.Builder(this).setTitle("✅ Vita")
                .setMessage(count + " fichier voatahiry ao amin'ny " + where)
                .setPositiveButton("📤 Mizara", (d, w) -> {
                    Intent s = new Intent(Intent.ACTION_SEND);
                    s.setType(mime);
                    s.putExtra(Intent.EXTRA_STREAM, uri);
                    s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(s, "Mizara"));
                })
                .setNegativeButton("OK", null).show();
    }

    // ---------- Upload ----------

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
        if (request == PICKV) {
            if (result == RESULT_OK && data != null && data.getData() != null) importVideo(data.getData());
            return;
        }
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
                ensureRender();
                buildTools();
            });
        }, null, null);
    }

    // ---------- Video manaraka ----------

    private void pickVideo() {
        stop();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        startActivityForResult(i, PICKV);
    }

    private void importVideo(Uri uri) {
        final int at = timeline.playhead;
        final File[] got = new File[1];
        background("Mampiditra video…", () -> {
            File f = project.newFile(".mp4");
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 java.io.OutputStream os = new java.io.FileOutputStream(f)) {
                if (in == null) throw new java.io.IOException("Tsy azo vakiana");
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            MediaMetadataRetriever mr = new MediaMetadataRetriever();
            boolean ok;
            try {
                mr.setDataSource(f.getPath());
                ok = "yes".equals(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO));
            } catch (RuntimeException e) {
                ok = false;
            } finally {
                mr.release();
            }
            if (!ok) {
                f.delete();
                throw new IllegalStateException("Tsy video azo vakiana ity rakitra ity");
            }
            got[0] = f;
        }, null, () -> {
            project.push();
            project.videoFile = got[0].getName();
            project.videoStart = at;
            project.save();
            vidShow = true;
            buildTools();
            toast("🎞 Tafiditra ny video. Manomboka amin'ny " + time(at) + " izy ary manaraka ny curseur rehefa Play na Record.");
        });
    }

    private void videoMenu() {
        stop();
        Opts o = new Opts().add("📁 Upload video (hanaraka ny curseur rehefa mandray feo)", this::pickVideo);
        if (project.videoFile != null) {
            o.add(vidShow ? "🙈 Afeno ny video" : "👁 Asehoy ny video", () -> { vidShow = !vidShow; buildTools(); });
            o.add("📍 Atombo eo amin'ny curseur ny fanombohan'ny video", () -> {
                project.push();
                project.videoStart = timeline.playhead;
                project.save();
                toast("Manomboka amin'ny " + time(timeline.playhead) + " ny video");
            });
            o.add("🗑 Esory ny video", () -> {
                project.push();
                project.videoFile = null;
                project.save();
                buildTools();
            });
        }
        o.show("🎞 Video");
    }

    private void releaseVideo() {
        vpReady = false;
        MediaPlayer m = vp;
        vp = null;
        if (m != null) {
            try { m.release(); } catch (Exception ignored) { }
        }
    }

    private void loadVideo() {
        releaseVideo();
        String name = vidShow ? project.videoFile : null;
        vpLoaded = name;
        vidEng = -1;
        vidTarget = -1;
        if (name == null) {
            showVideo(false);
            return;
        }
        File f = new File(project.dir, name);
        if (!f.exists()) {
            showVideo(false);
            return;
        }
        showVideo(true);
        try {
            MediaPlayer m = new MediaPlayer();
            vp = m;
            m.setDataSource(f.getPath());
            m.setVolume(0f, 0f);
            m.setOnVideoSizeChangedListener((mp, w, h) -> {
                if (w > 0 && h > 0) {
                    vidAspect = w / (float) h;
                    sizeVideo();
                }
            });
            m.setOnPreparedListener(mp -> {
                vpReady = true;
                vidEng = -1;
                vidTarget = -1;
            });
            m.setOnErrorListener((mp, what, extra) -> {
                vpReady = false;
                return true;
            });
            if (vpSurface) m.setDisplay(vidView.getHolder());
            m.prepareAsync();
        } catch (Exception e) {
            releaseVideo();
            showVideo(false);
            toast("Tsy azo vakiana ny video");
        }
    }

    private void showVideo(boolean on) {
        int v = on ? View.VISIBLE : View.GONE;
        if (vidBox != null) vidBox.setVisibility(v);
        if (vidView != null) vidView.setVisibility(v);
        if (on) sizeVideo();
    }

    /** Ny video dia manana faritra manokana eo ambony, feno ny sakany; ny piste eo ambaniny. */
    private void sizeVideo() {
        if (vidBox == null) return;
        int bw = getResources().getDisplayMetrics().widthPixels;
        int bh = px(vidBig ? 300 : 190);
        int w, h;
        if (vidAspect >= bw / (float) bh) {
            w = bw;
            h = Math.round(bw / vidAspect);
        } else {
            h = bh;
            w = Math.round(bh * vidAspect);
        }
        vidBoxLp.height = bh;
        vidBox.setLayoutParams(vidBoxLp);
        vidLp.width = w;
        vidLp.height = h;
        vidView.setLayoutParams(vidLp);
    }

    /** Mampitovy ny video amin'ny curseur / ny feo (Play, Record, scrub). */
    private void syncVideo() {
        String want = vidShow ? project.videoFile : null;
        if (!java.util.Objects.equals(want, vpLoaded)) loadVideo();
        MediaPlayer m = vp;
        if (m == null || !vpReady) return;
        try {
            boolean run = engine.isRunning();
            int pos = run ? engine.position() : timeline.playhead;
            int ms = (int) ((pos - (long) project.videoStart) * 1000L / Dsp.SR);
            int dur = m.getDuration();
            boolean moving = run && pos != vidEng;
            vidEng = pos;
            long now = SystemClock.uptimeMillis();
            if (moving && ms >= 0 && ms < dur) {
                vidTarget = -1;
                if (!m.isPlaying()) {
                    m.seekTo(ms);
                    m.start();
                    vidSeekAt = now;
                } else if (now - vidSeekAt > 700 && Math.abs(m.getCurrentPosition() - ms) > 250) {
                    m.seekTo(ms);
                    vidSeekAt = now;
                }
            } else {
                if (m.isPlaying()) m.pause();
                int target = Math.max(0, Math.min(ms, Math.max(0, dur - 1)));
                if (target != vidTarget) {
                    vidTarget = target;
                    m.seekTo(target, MediaPlayer.SEEK_CLOSEST);
                }
            }
        } catch (IllegalStateException ignored) {
        }
    }

    private void help() {
        new AlertDialog.Builder(this).setTitle("❓ Fanazavana")
                .setMessage("• Kisaho ny tsipika manga na ny ora: mamindra ny curseur\n"
                        + "• Tsindrio ny clip: misafidy. Tarihina: mamindra (na mankany amin'ny piste hafa)\n"
                        + "• Tarihina ny sisiny: manafohy\n"
                        + "• Rantsan-tanana roa: zoom\n"
                        + "• Tsindrio ny anaran'ny piste: menu (effet, record, volume...)\n"
                        + "• 🎛 Effets: mihatra amin'ny feo rehetra ao amin'ny piste; azo ovaina, atsahatra na esorina\n"
                        + "• Ny fiovan'ny effet dia re rehefa Play indray\n"
                        + "• Hamindra clip: tazomy kely (long-press) dia tarihina\n"
                        + "• ☑ Sélectionner: misafidy clip maromaro ao anaty piste iray (Fusionner, Kopia, Gain, Fade, Aligner...)\n"
                        + "• 🎤/🎵 Karazana piste: Voix (effet par défaut ny projet) na Musique\n"
                        + "• 📈 Enveloppe: volume miovaova amin'ny fotoana (tsindrio = point, tarihina, tazomy = mamafa)\n"
                        + "• 🎞 Projet > Video: upload video, manaraka ny curseur rehefa Play/Record (tsindrio ny video: lehibe/kely)\n"
                        + "• 🎧 Retour: azo atao mandeha/tsy mandeha na dia mandray feo aza\n"
                        + "• Casque misy fil no tsara indrindra; ataovy ao amin'ny Réglages > Audio ny Casque / Appareil")
                .setPositiveButton("OK", null).show();
    }
}
