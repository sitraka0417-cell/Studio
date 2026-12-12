package mg.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Piste, forme d'onde, tête de lecture. Tsindrio: misafidy. Kisaho: mandroso/miverina. */
public final class Timeline extends View {
    public Project project;
    public Project.Clip selected;
    public int playhead;
    public float pxPerSec = 40;
    private int scroll, downScroll;
    private float downX, downY;
    private boolean dragging;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;

    public Timeline(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
    }

    private float x(int frame) { return (frame - scroll) * pxPerSec * dp / Dsp.SR; }
    private int frames(float px) { return (int) (px / (pxPerSec * dp) * Dsp.SR); }
    private float row() { return 64 * dp; }
    private float top() { return 24 * dp; }

    @Override
    protected void onMeasure(int w, int h) {
        int rows = project == null ? 0 : project.clips.size();
        setMeasuredDimension(MeasureSpec.getSize(w), (int) Math.max(top() + rows * row() + row(), 360 * dp));
    }

    /** Manaraka ny lecture. */
    public void follow(int frame) {
        playhead = frame;
        if (x(frame) > getWidth() * 0.8f || x(frame) < 0) scroll = Math.max(0, frame - frames(getWidth() * 0.2f));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas g) {
        g.drawColor(0xFF12141A);
        paint.setTextSize(11 * dp);
        int step = pxPerSec < 20 ? 10 : 5;
        for (int s = 0; s < 3600; s += step) {
            float px = x(s * Dsp.SR);
            if (px < -40 * dp) continue;
            if (px > getWidth()) break;
            paint.setColor(0xFF3A3F4B);
            g.drawLine(px, 0, px, getHeight(), paint);
            paint.setColor(0xFF9AA0AE);
            g.drawText(s / 60 + ":" + String.format("%02d", s % 60), px + 3 * dp, 14 * dp, paint);
        }
        if (project == null) return;
        for (int i = 0; i < project.clips.size(); i++) {
            Project.Clip c = project.clips.get(i);
            float y = top() + i * row(), a = x(c.start), b = x(c.end());
            paint.setColor(c == selected ? 0xFF3D5AFE : c.mute ? 0xFF3A3F4B : 0xFF27506B);
            g.drawRect(a, y + 2 * dp, b, y + row() - 2 * dp, paint);
            short[] d = project.data(c.file);
            paint.setColor(0xFFBFE3FF);
            float mid = y + row() * 0.6f;
            for (float px = Math.max(0, a); px < Math.min(getWidth(), b); px += 2) {
                int f = c.from + frames(px - a);
                int end = Math.min(c.to, f + Math.max(1, frames(2)));
                int peak = 0;
                for (int k = f; k < end; k += 32)
                    if (k * 2 < d.length) peak = Math.max(peak, Math.abs(d[k * 2]));
                float h = peak / 32768f * row() * 0.34f;
                g.drawLine(px, mid - h, px, mid + h + 1, paint);
            }
            paint.setColor(0xFFFFFFFF);
            String label = c.name + "  " + Math.round(c.volume * 100) + "%" + (c.mute ? "  MUTE" : "") + (c.solo ? "  SOLO" : "");
            g.drawText(label, Math.max(a, 0) + 4 * dp, y + 14 * dp, paint);
        }
        paint.setColor(0xFFFF5A5F);
        g.drawRect(x(playhead), 0, x(playhead) + 2 * dp, getHeight(), paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downScroll = scroll;
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > 12 * dp) {
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    scroll = Math.max(0, downScroll - frames(e.getX() - downX));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging && Math.abs(e.getY() - downY) < 12 * dp && project != null) {
                    playhead = Math.max(0, scroll + frames(e.getX()));
                    int i = (int) ((e.getY() - top()) / row());
                    if (e.getY() > top() && i < project.clips.size()) selected = project.clips.get(i);
                    invalidate();
                }
                return true;
            default:
                return true;
        }
    }
}
