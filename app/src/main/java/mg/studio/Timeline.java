package mg.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** Toy ny BandLab: piste, clip azo tarihina sy fohezina, curseur azo akisaka. */
public final class Timeline extends View {
    public interface Listener {
        void scrubStart();
        void scrubEnd();
        void beforeChange();
        void changed();
        void addTrack();
        void trackMenu(int track);
    }

    private static final int NONE = 0, PAN = 1, SCRUB = 2, MOVE = 3, LEFT = 4, RIGHT = 5, ZOOM = 6;

    public Project project;
    public Listener listener;
    public Project.Clip selected;
    public int selectedTrack = -1;
    public int playhead;
    public int recordFrom = -1, recordTrack = -1;
    private float pxPerSec = 40;
    private int scroll;
    private float scrollY;
    private int mode = NONE, downScroll, downStart, downFrom, downTo, downTrack;
    private float downX, downY, downScrollY;
    private boolean moved, changedSent;
    private Project.Clip hit;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float dp;
    private final ScaleGestureDetector pinch;
    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            if (mode != PAN || moved || hit == null) return;
            select(hit);
            mode = MOVE;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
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
        paint.setTextSize(10 * dp);
        for (int s = scroll / Dsp.SR / step * step; x(s * Dsp.SR) < w; s += step) {
            paint.setColor(0xFF1C2747);
            g.drawLine(x(s * Dsp.SR), 0, x(s * Dsp.SR), h, paint);
            paint.setColor(0xFF8C9AC4);
            g.drawText(time(s), x(s * Dsp.SR) + 3 * dp, 13 * dp, paint);
        }
        g.clipRect(left(), ruler(), w, h);
        for (Project.Clip c : project.clips) drawClip(g, c);
        if (recordFrom >= 0) {
            int t = recordTrack >= 0 ? recordTrack : project.tracks.size();
            paint.setColor(0x99FF2D55);
            rect.set(x(recordFrom), y(t) + 3 * dp, x(Math.max(playhead, recordFrom)), y(t) + row() - 3 * dp);
            g.drawRoundRect(rect, 8 * dp, 8 * dp, paint);
        }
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
            int n = paint.breakText(t.name, true, left() - 12 * dp, null);
            g.drawText(t.name.substring(0, n), 6 * dp, top + 20 * dp, paint);
            paint.setTextSize(10 * dp);
            paint.setColor(0xFF8C9AC4);
            g.drawText(Math.round(t.volume * 100) + "%  ⋮", 6 * dp, top + 37 * dp, paint);
            paint.setColor(0xFFFF4D8D);
            if (t.mute) g.drawText("MUTE", 6 * dp, top + 55 * dp, paint);
            paint.setColor(0xFF2DE1C2);
            if (t.solo) g.drawText("SOLO", 42 * dp, top + 55 * dp, paint);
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

    private void drawClip(Canvas g, Project.Clip c) {
        float top = y(c.track), a = x(c.start), b = x(c.end());
        if (b < left() || a > getWidth() || top > getHeight() || top + row() < 0) return;
        boolean sel = c == selected;
        rect.set(a, top + 3 * dp, b, top + row() - 3 * dp);
        paint.setColor(sel ? 0xFF2F6BFF : 0xFF14467E);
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
            float amp = peak / 32768f * row() * 0.34f;
            g.drawLine(px, mid - amp, px, mid + amp + 1, paint);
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
            g.drawRect(a, mid - 14 * dp, a + 6 * dp, mid + 14 * dp, paint);
            g.drawRect(b - 6 * dp, mid - 14 * dp, b, mid + 14 * dp, paint);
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
                mode = PAN;
                boolean recording = recordFrom >= 0;
                if (!recording && selected != null && hit == selected && Math.abs(px - x(selected.start)) < 18 * dp) mode = LEFT;
                else if (!recording && selected != null && hit == selected && Math.abs(px - x(selected.end())) < 18 * dp) mode = RIGHT;
                else if (!recording && px >= left() && (py < ruler() || Math.abs(px - x(playhead)) < 14 * dp)) mode = SCRUB;
                else if (!recording && hit != null && hit == selected) mode = MOVE;
                else if (!recording && hit != null) postDelayed(longPress, 350);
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
                        // Miraikitra amin'ny curseur sy amin'ny fiandohana
                        int snap = frames(8 * dp);
                        if (Math.abs(start - playhead) < snap) start = playhead;
                        else if (start < snap) start = 0;
                        selected.start = start;
                        int t = downTrack + Math.round((py - downY) / row());
                        selected.track = Math.max(0, Math.min(project.tracks.size() - 1, t));
                        selectedTrack = selected.track;
                    } else if (mode == LEFT) {
                        int d = Math.max(Math.max(-downFrom, -downStart), Math.min(delta, downTo - downFrom - Dsp.SR / 20));
                        selected.from = downFrom + d;
                        selected.start = downStart + d;
                    } else {
                        int total = project.data(selected.file).length / 2;
                        selected.to = Math.max(downFrom + Dsp.SR / 20, Math.min(total, downTo + delta));
                    }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (!moved && mode != SCRUB && mode != ZOOM) tap(px, py);
                finish();
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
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
        float addTop = y(project.tracks.size());
        if (py >= addTop && py < addTop + 56 * dp) {
            listener.addTrack();
        } else if (px < left()) {
            if (t < project.tracks.size()) {
                selectedTrack = t;
                selected = null;
                listener.trackMenu(t);
            }
        } else if (hit != null) {
            select(hit);
        } else {
            selected = null;
            if (t < project.tracks.size()) selectedTrack = t;
            listener.scrubStart();
            playhead = Math.max(0, scroll + frames(px - left()));
            listener.scrubEnd();
        }
        invalidate();
    }
}
