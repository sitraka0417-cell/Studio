package mg.studio;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.File;
import java.util.Arrays;

/** Mandraikitra sary + feo, miaraka amin'ny instru. */
public class VideoActivity extends Activity implements TextureView.SurfaceTextureListener {
    private Project project;
    private Engine engine;
    private TextureView view;
    private Button recButton;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private File videoFile;
    private boolean front = true, recording;
    private int orientation, startPos;
    private Teleprompter prompter;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Settings.load(this);
        project = Project.get(this);
        engine = new Engine(this, project);
        startPos = getIntent().getIntExtra("pos", 0);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        view = new TextureView(this);
        view.setSurfaceTextureListener(this);
        int w = getResources().getDisplayMetrics().widthPixels;
        root.addView(view, new FrameLayout.LayoutParams(w, w * 16 / 9, Gravity.CENTER));
        if (!project.lyrics.isEmpty()) {
            prompter = new Teleprompter(this);
            prompter.setText(project.lyrics);
            prompter.setSpeed(project.lyricsSpeed);
            root.addView(prompter, new FrameLayout.LayoutParams(-1, Math.round(200 * getResources().getDisplayMetrics().density), Gravity.TOP));
        }
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        recButton = new Button(this);
        recButton.setText("● Record");
        recButton.setOnClickListener(v -> { if (recording) finishRecording(); else startRecording(); });
        Button flip = new Button(this);
        flip.setText("⟲ Camera");
        flip.setOnClickListener(v -> {
            if (recording) return;
            front = !front;
            closeCamera();
            openCamera();
        });
        bar.addView(recButton);
        bar.addView(flip);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
    }

    private void fail(Exception e) {
        Toast.makeText(this, "Olana: " + e.getMessage(), Toast.LENGTH_LONG).show();
    }

    private void openCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 3);
            return;
        }
        try {
            CameraManager m = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String chosen = null;
            for (String id : m.getCameraIdList()) {
                CameraCharacteristics c = m.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                boolean isFront = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
                if (chosen == null || isFront == front) {
                    chosen = id;
                    orientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    if (isFront == front) break;
                }
            }
            m.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { camera = d; startSession(null); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); camera = null; }
                @Override public void onError(CameraDevice d, int error) { d.close(); camera = null; }
            }, handler);
        } catch (Exception e) {
            fail(e);
        }
    }

    @SuppressWarnings("deprecation")
    private void startSession(Surface record) {
        SurfaceTexture t = view.getSurfaceTexture();
        if (camera == null || t == null) return;
        try {
            t.setDefaultBufferSize(1280, 720);
            Surface preview = new Surface(t);
            CaptureRequest.Builder req = camera.createCaptureRequest(
                    record == null ? CameraDevice.TEMPLATE_PREVIEW : CameraDevice.TEMPLATE_RECORD);
            req.addTarget(preview);
            if (record != null) req.addTarget(record);
            camera.createCaptureSession(record == null ? Arrays.asList(preview) : Arrays.asList(preview, record),
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            session = s;
                            try {
                                s.setRepeatingRequest(req.build(), null, handler);
                                if (record != null) begin();
                            } catch (Exception e) {
                                fail(e);
                            }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            fail(new Exception("camera"));
                        }
                    }, handler);
        } catch (Exception e) {
            fail(e);
        }
    }

    @SuppressWarnings("deprecation")
    private void startRecording() {
        if (camera == null) return;
        try {
            project.push();
            videoFile = project.newFile(".mp4");
            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoSize(1280, 720);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(8000000);
            recorder.setOrientationHint(orientation);
            recorder.setOutputFile(videoFile.getPath());
            recorder.prepare();
            recButton.setEnabled(false);
            startSession(recorder.getSurface());
        } catch (Exception e) {
            fail(e);
        }
    }

    private void begin() {
        try {
            recorder.start();
            long videoStart = System.nanoTime();
            engine.start(startPos, true, false);
            project.videoStart = Math.max(0, startPos + (int) ((videoStart - engine.audioStartNanos) * Dsp.SR / 1000000000L));
            recording = true;
            recButton.setText("■ Ajanony");
            if (prompter != null) { prompter.reset(); prompter.start(); }
        } catch (Exception e) {
            fail(e);
        }
        recButton.setEnabled(true);
    }

    private void finishRecording() {
        recording = false;
        if (prompter != null) prompter.stop();
        engine.stop();
        try {
            recorder.stop();
            project.videoFile = videoFile.getName();
            project.save();
            Toast.makeText(this, "Voaray. Ahitsio ny mix dia Export > Video MP4", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            videoFile.delete();
            fail(e);
        }
        finish();
    }

    private void closeCamera() {
        if (session != null) session.close();
        if (camera != null) camera.close();
        session = null;
        camera = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (view.isAvailable() && camera == null) openCamera();
    }

    @Override
    protected void onPause() {
        if (recording) finishRecording();
        closeCamera();
        if (recorder != null) recorder.release();
        recorder = null;
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) { finish(); return; }
        if (view.isAvailable() && camera == null) openCamera();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { closeCamera(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }
}
