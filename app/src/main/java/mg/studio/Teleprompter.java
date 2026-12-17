package mg.studio;

import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.ScrollView;
import android.widget.TextView;

/** Lyrics / lahatsoratra mihodina ho azy rehefa mihira na mamaky. */
public final class Teleprompter extends ScrollView {
    private final TextView tv;
    private final float dp;
    private boolean scrolling;
    private float speed = 30, acc;
    private long last;
    private final Runnable step = new Runnable() {
        @Override
        public void run() {
            if (!scrolling) return;
            long now = SystemClock.uptimeMillis();
            acc += speed * dp * (now - last) / 1000f;
            last = now;
            int d = (int) acc;
            if (d > 0) {
                scrollBy(0, d);
                acc -= d;
            }
            postOnAnimation(this);
        }
    };

    public Teleprompter(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        tv = new TextView(c);
        tv.setTextSize(24);
        tv.setTextColor(0xFFFFFFFF);
        tv.setGravity(Gravity.CENTER_HORIZONTAL);
        tv.setLineSpacing(0, 1.25f);
        tv.setPadding((int) (16 * dp), (int) (90 * dp), (int) (16 * dp), (int) (300 * dp));
        addView(tv);
        setBackgroundColor(0xCC000012);
        setVerticalScrollBarEnabled(false);
    }

    public void setText(String s) { tv.setText(s); }

    public void setSpeed(int dpPerSecond) { speed = Math.max(1, dpPerSecond); }

    public boolean isScrolling() { return scrolling; }

    public void start() {
        if (scrolling) return;
        scrolling = true;
        acc = 0;
        last = SystemClock.uptimeMillis();
        postOnAnimation(step);
    }

    public void stop() { scrolling = false; }

    public void reset() { scrollTo(0, 0); }
}
