package mg.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** Toy ny BandLab: piste, clip azo tarihina sy fohezina, curseur azo akisaka, grid, loop, marker. */
public final class Timeline extends View {
    public interface Listener {
        void scrubStart();
        void scrubEnd();
        void beforeChange();
        void changed();
        void addTrack();
        void trackMenu(int track);
        void picked(boolean clip);
    }

    private static final int NONE = 0, PAN = 1, SCRUB = 2, MOVE = 3, LEFT = 4, RIGHT = 5, ZOOM = 6, ENV = 7;

    public Project project;
    public Listener listener;
    public Project.Clip selected;
    public int selectedTrack = -1;
    public boolean multiMode, envMode;
    public final java.util.LinkedHashSet<Project.Clip> multi = new java.util.LinkedHashSet<>();
    private int envIdx = -1;
    public int playhead;
    public int recordFrom = -1, recordTrack = -1;
    public float[] livePeaks;
    public int livePeakCount, liveOffset;
    private float pxPerSec = 40;
    private int scroll;
    private float scrollY;
    private int mode = NONE, downScroll, downStart, downFrom, downTo, downTrack;
    private float downX, downY, downScrollY;
    private boolean moved, changedSent;
    private Project.Clip hit;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private final float dp;
    private final ScaleGestureDetector pinch;
    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (mode != PAN || moved || hit == null) return;
            select(hit);
            listener.picked(true);
            mode = MOVE;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            invalidate();
        }
    };

    private final Runnable envLong = new Runnable() {
        @Override
        public void run() {
            Project.Track t = envTrack();
            if (mode != ENV || moved || t == null || envIdx < 0 || envIdx >= t.env.size()) return;
            listener.beforeChange();
            t.env.remove(envIdx);
            envIdx = -1;
            mode = NONE;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            listener.changed();
            invalidate();
        }
    };

    public Timeline(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom(d.getScaleFactor());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    public void zoom(float factor) {
        pxPerSec = Math.max(4, Math.min(500, pxPerSec * factor));
        scroll = Math.max(0, playhead - frames((getWidth() - left()) / 2f));
        invalidate();
    }

    private float left() { return 76 * dp; }
    private float ruler() { return 28 * dp; }
    private float row() { return 66 * dp; }
    private float x(int frame) { return left() + (frame - scroll) * pxPerSec * dp / Dsp.SR; }
    private int frames(float px) { return (int) (px / (pxPerSec * dp) * Dsp.SR); }
    private float y(int track) { return ruler() + track * row() - scrollY; }
    private double beat() { return 60.0 / Math.max(30, project.bpm) * Dsp.SR; }

    private int snapGrid(int f) {
        if (!Settings.snap) return f;
        double b = beat();
        if (b * pxPerSec * dp / Dsp.SR < 10 * dp) return f;
        return (int) Math.round(Math.round(f / b) * b);
    }

    /** Manaraka ny lecture. */
    public void follow(int frame) {
        playhead = frame;
        if (x(frame) > getWidth() * 0.85f || x(frame) < left())
            scroll = Math.max(0, frame - frames((getWidth() - left()) * 0.2f));
        invalidate();
    }

    public void select(Project.Clip c) {
        selected = c;
        if (c != null) selectedTrack = c.track;
    }

    /** Aorian'ny undo na famafana. */
    public void validate() {
        if (selected != null && !project.clips.contains(selected)) selected = null;
        multi.retainAll(project.clips);
        if (selectedTrack >= project.tracks.size()) selectedTrack = project.tracks.size() - 1;
        invalidate();
    }

    private String time(int s) { return s / 60 + ":" + String.format("%02d", s % 60); }

    @Override
    protected void onDraw(Canvas g) {
        g.drawColor(0xFF070B1A);
        if (project == null) return;
        int w = getWidth(), h = getHeight();
        int step = pxPerSec < 10 ? 30 : pxPerSec < 25 ? 10 : pxPerSec < 90 ? 5 : 1;
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(dp);

        g.save();
        g.clipRect(left(), 0, w, h);
        double beat = beat();
        if (beat * pxPerSec * dp / Dsp.SR >= 12 * dp) {
            for (long k = (long) Math.floor(scroll / beat); ; k++) {
                float px = x((int) (k * beat));
                if (px > w) break;
                if (px < left()) continue;
                paint.setColor(k % 4 == 0 ? 0xFF2A3868 : 0xFF121A34);
                g.drawLine(px, ruler(), px, h, paint);
            }
        }
        paint.setTextSize(10 * dp);
        for (int s = scroll / Dsp.SR / step * step; x(s * Dsp.SR) < w; s += step) {
            paint.setColor(0xFF1C2747);
            g.drawLine(x(s * Dsp.SR), 0, x(s * Dsp.SR), h, paint);
            paint.setColor(0xFF8C9AC4);
            g.drawText(time(s), x(s * Dsp.SR) + 3 * dp, 13 * dp, paint);
        }
        if (project.loopEnd > project.loopStart) {
            paint.setColor(project.loopOn ? 0x2200E5A0 : 0x1190A0C0);
            g.drawRect(x(project.loopStart), ruler(), x(project.loopEnd), h, paint);
            paint.setColor(project.loopOn ? 0xFF00E5A0 : 0xFF90A0C0);
            g.drawRect(x(project.loopStart), 0, x(project.loopEnd), 4 * dp, paint);
        }
        for (int m = 0; m < project.markers.size(); m++) {
            float px = x(project.markers.get(m));
            paint.setColor(0xFFFFC107);
            g.drawRect(px, 0, px + 2 * dp, ruler(), paint);
            g.drawText(String.valueOf(m + 1), px + 4 * dp, 25 * dp, paint);
        }
        g.clipRect(left(), ruler(), w, h);
        for (Project.Clip c : project.clips) drawClip(g, c);
        if (recordFrom >= 0) {
            int t = recordTrack >= 0 ? recordTrack : project.tracks.size();
            paint.setColor(0x99FF2D55);
            rect.set(x(recordFrom), y(t) + 3 * dp, x(Math.max(playhead, recordFrom)), y(t) + row() - 3 * dp);
            g.drawRoundRect(rect, 8 * dp, 8 * dp, paint);
            if (livePeaks != null) {
                paint.setColor(0xFFFFFFFF);
                float mid = y(t) + row() * 0.5f;
                float x0 = Math.max(left(), x(recordFrom)), x1 = Math.min(getWidth(), x(Math.max(playhead, recordFrom)));
                for (float px = x0; px < x1; px += 2) {
                    long j = (long) frames(px - x(recordFrom)) + liveOffset;
                    int i0 = (int) (j / 441), i1 = i0 + Math.max(1, frames(2) / 441);
                    float pk = 0;
                    for (int i = Math.max(0, i0); i < i1 && i < livePeakCount && i < livePeaks.length; i++) pk = Math.max(pk, livePeaks[i]);
                    float amp = (float) Math.sqrt(pk) * row() * 0.42f;
                    g.drawLine(px, mid - amp, px, mid + amp + 1, paint);
                }
            }
        }
        drawEnv(g);
        g.restore();

        g.save();
        g.clipRect(0, ruler(), w, h);
        boolean solo = false;
        for (Project.Track t : project.tracks) solo |= t.solo;
        for (int i = 0; i < project.tracks.size(); i++) {
            Project.Track t = project.tracks.get(i);
            float top = y(i);
            paint.setColor(i == selectedTrack ? 0xFF1E3A8A : 0xFF111A36);
            g.drawRect(0, top + dp, left() - 2 * dp, top + row() - dp, paint);
            paint.setColor(0xFF24305A);
            g.drawLine(0, top + row(), w, top + row(), paint);
            paint.setColor(solo && !t.solo || t.mute ? 0xFF6B7392 : 0xFFFFFFFF);
            paint.setTextSize(11 * dp);
            int n = paint.breakText(t.name, true, left() - 32 * dp, null);
            g.drawText(t.name.substring(0, n), 6 * dp, top + 20 * dp, paint);
            g.drawText(t.voice ? "🎤" : "🎵", left() - 26 * dp, top + 20 * dp, paint);
            paint.setTextSize(10 * dp);
            paint.setColor(0xFF8C9AC4);
            g.drawText(Math.round(t.volume * 100) + "%  ⋮", 6 * dp, top + 36 * dp, paint);
            int on = 0;
            for (Fx f : t.fx) if (f.on) on++;
            if (on > 0) {
                paint.setColor(0xFFB38CFF);
                g.drawText("🎛 " + on, 6 * dp, top + 52 * dp, paint);
            }
            paint.setColor(0xFFFF4D8D);
            if (t.mute) g.drawText("MUTE", 34 * dp, top + 52 * dp, paint);
            paint.setColor(0xFF2DE1C2);
            if (t.solo) g.drawText("SOLO", 34 * dp, top + 36 * dp, paint);
        }
        float addTop = y(project.tracks.size());
        paint.setColor(0xFF16224A);
        rect.set(6 * dp, addTop + 8 * dp, w - 6 * dp, addTop + 48 * dp);
        g.drawRoundRect(rect, 12 * dp, 12 * dp, paint);
        paint.setColor(0xFF7FB2FF);
        paint.setTextSize(14 * dp);
        g.drawText("＋  Ajouter piste", 18 * dp, addTop + 33 * dp, paint);
        if (project.clips.isEmpty()) {
            paint.setColor(0xFF8C9AC4);
            paint.setTextAlign(Paint.Align.CENTER);
            g.drawText("Ajouter piste: record na upload audio", w / 2f, Math.max(addTop + 90 * dp, h * 0.6f), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
        g.restore();

        float px = x(playhead);
        if (px >= left() && px <= w) {
            paint.setColor(0xFF3FA9FF);
            g.drawRect(px - dp, 0, px + dp, h, paint);
            g.drawCircle(px, ruler() - 9 * dp, 9 * dp, paint);
        }
    }

    private Project.Track envTrack() {
        return selectedTrack >= 0 && selectedTrack < project.tracks.size() ? project.tracks.get(selectedTrack) : null;
    }

    private float envY(int ti, float g) {
        float top = y(ti) + 8 * dp, hh = row() - 16 * dp;
        return top + hh * (1f - Math.max(0f, Math.min(2f, g)) / 2f);
    }

    private float envG(int ti, float py) {
        float top = y(ti) + 8 * dp, hh = row() - 16 * dp;
        float g = Math.max(0f, Math.min(2f, (1f - (py - top) / hh) * 2f));
        g = Math.round(g * 100f) / 100f;
        return Math.abs(g - 1f) < 0.04f ? 1f : g;
    }

    private int envHit(float px, float py) {
        Project.Track t = envTrack();
        if (t == null) return -1;
        int best = -1;
        float bd = 26 * dp;
        for (int i = 0; i < t.env.size(); i++) {
            Project.Pt p = t.env.get(i);
            float d = (float) Math.hypot(px - x(p.t), py - envY(selectedTrack, p.g));
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    private void drawEnv(Canvas g) {
        Project.Track t = envTrack();
        if (!envMode || t == null) return;
        int ti = selectedTrack;
        float top = y(ti);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x22FFD54F);
        g.drawRect(left(), top, getWidth(), top + row(), paint);
        float y1 = envY(ti, 1f);
        paint.setColor(0x66FFFFFF);
        paint.setStrokeWidth(dp);
        g.drawLine(left(), y1, getWidth(), y1, paint);
        paint.setColor(0xFFFFD54F);
        paint.setStrokeWidth(2 * dp);
        if (t.env.isEmpty()) {
            g.drawLine(left(), y1, getWidth(), y1, paint);
        } else {
            float px0 = left(), py0 = envY(ti, t.env.get(0).g);
            for (Project.Pt p : t.env) {
                float px1 = x(p.t), py1 = envY(ti, p.g);
                g.drawLine(px0, py0, px1, py1, paint);
                px0 = px1;
                py0 = py1;
            }
            g.drawLine(px0, py0, getWidth(), py0, paint);
        }
        paint.setStrokeWidth(dp);
        paint.setTextSize(11 * dp);
        for (int i = 0; i < t.env.size(); i++) {
            Project.Pt p = t.env.get(i);
            float cx = x(p.t), cy = envY(ti, p.g);
            boolean act = i == envIdx && mode == ENV;
            paint.setColor(0xFFFFD54F);
            g.drawCircle(cx, cy, (act ? 10 : 6) * dp, paint);
            if (act) {
                paint.setColor(0xFFFFFFFF);
                g.drawText(Math.round(p.g * 100) + "%", cx + 12 * dp, cy - 8 * dp, paint);
            }
        }
    }

    private void toggleMulti(Project.Clip c) {
        if (!multi.isEmpty() && multi.iterator().next().track != c.track) multi.clear();
        if (!multi.remove(c)) multi.add(c);
        selected = null;
        selectedTrack = c.track;
    }

    private void drawClip(Canvas g, Project.Clip c) {
        float top = y(c.track), a = x(c.start), b = x(c.end());
        if (b < left() || a > getWidth() || top > getHeight() || top + row() < 0) return;
        boolean multiSel = multi.contains(c);
        boolean sel = c == selected || multiSel;
        rect.set(a, top + 3 * dp, b, top + row() - 3 * dp);
        paint.setColor(multiSel ? 0xFFB86B00 : sel ? 0xFF2F6BFF : 0xFF14467E);
        g.drawRoundRect(rect, 8 * dp, 8 * dp, paint);
        short[] d = project.data(c.file);
        paint.setColor(0xFF9FD4FF);
        float mid = top + row() * 0.58f;
        for (float px = Math.max(left(), a); px < Math.min(getWidth(), b); px += 2) {
            int f = c.from + frames(px - a);
            int end = Math.min(c.to, f + Math.max(1, frames(2)));
            int peak = 0;
            for (int k = f; k < end; k += 24)
                if (k >= 0 && k * 2 < d.length) peak = Math.max(peak, Math.abs(d[k * 2]));
            float amp = Math.min(row() * 0.4f, peak / 32768f * c.gain * row() * 0.34f);
            g.drawLine(px, mid - amp, px, mid + amp + 1, paint);
        }
        if (c.fadeIn > 0 || c.fadeOut > 0) {
            paint.setColor(0x88000000);
            if (c.fadeIn > 0) {
                float fw = Math.min(b - a, x(c.start + c.fadeIn) - a);
                path.reset();
                path.moveTo(a, top + 3 * dp);
                path.lineTo(a + fw, top + 3 * dp);
                path.lineTo(a, top + row() - 3 * dp);
                path.close();
                g.drawPath(path, paint);
            }
            if (c.fadeOut > 0) {
                float fw = Math.min(b - a, b - x(c.end() - c.fadeOut));
                path.reset();
                path.moveTo(b, top + 3 * dp);
                path.lineTo(b - fw, top + 3 * dp);
                path.lineTo(b, top + row() - 3 * dp);
                path.close();
                g.drawPath(path, paint);
            }
        }
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(10 * dp);
        g.save();
        g.clipRect(rect);
        g.drawText(c.name, Math.max(a, left()) + 10 * dp, top + 15 * dp, paint);
        g.restore();
        if (sel) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * dp);
            g.drawRoundRect(rect, 8 * dp, 8 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(dp);
            if (!multiSel) {
                g.drawRect(a, mid - 14 * dp, a + 6 * dp, mid + 14 * dp, paint);
                g.drawRect(b - 6 * dp, mid - 14 * dp, b, mid + 14 * dp, paint);
            }
        }
    }

    private Project.Clip clipAt(float px, float py) {
        if (px < left() || py < ruler()) return null;
        for (int i = project.clips.size() - 1; i >= 0; i--) {
            Project.Clip c = project.clips.get(i);
            if (px >= x(c.start) && px <= x(c.end()) && py >= y(c.track) && py < y(c.track) + row()) return c;
        }
        return null;
    }

    private void change() {
        if (changedSent) return;
        changedSent = true;
        listener.beforeChange();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (project == null) return false;
        pinch.onTouchEvent(e);
        float px = e.getX(), py = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(longPress);
                finish();
                mode = ZOOM;
                return true;
            case MotionEvent.ACTION_DOWN:
                downX = px;
                downY = py;
                downScroll = scroll;
                downScrollY = scrollY;
                moved = changedSent = false;
                hit = clipAt(px, py);
                envIdx = -1;
                if (envMode && recordFrom < 0 && envTrack() != null && px >= left() && py >= y(selectedTrack)
                        && py < y(selectedTrack) + row() && Math.abs(px - x(playhead)) >= 14 * dp) {
                    int hi = envHit(px, py);
                    if (hi >= 0) {
                        envIdx = hi;
                        mode = ENV;
                        postDelayed(envLong, 650);
                        invalidate();
                        return true;
                    }
                }
                mode = PAN;
                boolean recording = recordFrom >= 0;
                boolean editing = !recording && !envMode && !multiMode;
                if (editing && selected != null && hit == selected && Math.abs(px - x(selected.start)) < 18 * dp) mode = LEFT;
                else if (editing && selected != null && hit == selected && Math.abs(px - x(selected.end())) < 18 * dp) mode = RIGHT;
                else if (!recording && px >= left() && (py < ruler() || Math.abs(px - x(playhead)) < 14 * dp)) mode = SCRUB;
                else if (editing && hit != null) postDelayed(longPress, 450);
                if (mode == SCRUB) {
                    listener.scrubStart();
                    playhead = Math.max(0, scroll + frames(px - left()));
                    invalidate();
                } else if (mode != PAN) {
                    hit = selected;
                }
                if (hit != null) {
                    downStart = hit.start;
                    downFrom = hit.from;
                    downTo = hit.to;
                    downTrack = hit.track;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == ZOOM || mode == NONE) return true;
                if (!moved && Math.hypot(px - downX, py - downY) < 8 * dp) return true;
                moved = true;
                int delta = frames(px - downX);
                if (mode == ENV) {
                    removeCallbacks(envLong);
                    Project.Track et = envTrack();
                    if (et == null || envIdx < 0 || envIdx >= et.env.size()) return true;
                    change();
                    Project.Pt p = et.env.get(envIdx);
                    int fr = Math.max(0, scroll + frames(px - left()));
                    int lo = envIdx > 0 ? et.env.get(envIdx - 1).t + 1 : 0;
                    int hi2 = envIdx < et.env.size() - 1 ? et.env.get(envIdx + 1).t - 1 : Integer.MAX_VALUE;
                    p.t = Math.max(lo, Math.min(hi2, fr));
                    p.g = envG(selectedTrack, py);
                    invalidate();
                    return true;
                }
                if (mode == PAN) {
                    removeCallbacks(longPress);
                    scroll = Math.max(0, downScroll - delta);
                    float max = Math.max(0, ruler() + (project.tracks.size() + 1) * row() - getHeight());
                    scrollY = Math.max(0, Math.min(max, downScrollY - (py - downY)));
                } else if (mode == SCRUB) {
                    if (px > getWidth() - 24 * dp) scroll += frames(8 * dp);
                    if (px < left() + 24 * dp) scroll = Math.max(0, scroll - frames(8 * dp));
                    playhead = Math.max(0, scroll + frames(px - left()));
                } else if (selected != null) {
                    change();
                    if (mode == MOVE) {
                        int start = Math.max(0, downStart + delta);
                        int snap = frames(8 * dp);
                        if (Math.abs(start - playhead) < snap) start = playhead;
                        else if (start < snap) start = 0;
                        else start = snapGrid(start);
                        selected.start = start;
                        int t = downTrack + Math.round((py - downY) / row());
                        selected.track = Math.max(0, Math.min(project.tracks.size() - 1, t));
                        selectedTrack = selected.track;
                    } else if (mode == LEFT) {
                        int d = snapGrid(downStart + delta) - downStart;
                        d = Math.max(Math.max(-downFrom, -downStart), Math.min(d, downTo - downFrom - Dsp.SR / 20));
                        selected.from = downFrom + d;
                        selected.start = downStart + d;
                    } else {
                        int total = project.data(selected.file).length / 2;
                        int d = snapGrid(downStart + (downTo - downFrom) + delta) - downStart;
                        selected.to = Math.max(downFrom + Dsp.SR / 20, Math.min(total, downFrom + d));
                    }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                removeCallbacks(envLong);
                if (!moved && mode != SCRUB && mode != ZOOM && mode != ENV) tap(px, py);
                finish();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                removeCallbacks(envLong);
                finish();
                return true;
            default:
                return true;
        }
    }

    private void finish() {
        int was = mode;
        mode = NONE;
        if (was == SCRUB) listener.scrubEnd();
        if (changedSent) {
            changedSent = false;
            listener.changed();
        }
        invalidate();
    }

    private void tap(float px, float py) {
        if (py < ruler() || recordFrom >= 0) return;
        int t = (int) ((py - ruler() + scrollY) / row());
        if (envMode && envTrack() != null && px >= left() && py >= y(selectedTrack) && py < y(selectedTrack) + row()) {
            Project.Track et = envTrack();
            listener.beforeChange();
            int fr = Math.max(0, scroll + frames(px - left()));
            int at = 0;
            while (at < et.env.size() && et.env.get(at).t < fr) at++;
            Project.Pt np = new Project.Pt();
            np.t = fr;
            np.g = envG(selectedTrack, py);
            et.env.add(at, np);
            listener.changed();
            invalidate();
            return;
        }
        float addTop = y(project.tracks.size());
        if (py >= addTop && py < addTop + 56 * dp) {
            listener.addTrack();
        } else if (px < left()) {
            if (t < project.tracks.size()) {
                selectedTrack = t;
                selected = null;
                listener.trackMenu(t);
            }
        } else if (hit != null && multiMode) {
            toggleMulti(hit);
            listener.picked(true);
        } else if (hit != null) {
            select(hit);
            listener.picked(true);
        } else {
            selected = null;
            if (t < project.tracks.size()) {
                selectedTrack = t;
                listener.picked(false);
            }
            listener.scrubStart();
            playhead = Math.max(0, scroll + frames(px - left()));
            listener.scrubEnd();
        }
        invalidate();
    }
}
