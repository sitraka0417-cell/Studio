package mg.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Mpandrefy haavon'ny feo. */
public final class Meter extends View {
    private float level;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public Meter(Context c) { super(c); }

    public void set(float v) {
        if (Math.abs(v - level) > 0.01f) {
            level = v;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas g) {
        float w = getWidth(), h = getHeight();
        r.set(0, 0, w, h);
        paint.setShader(null);
        paint.setColor(0xFF141B38);
        g.drawRoundRect(r, h / 2, h / 2, paint);
        float f = Math.min(1f, (float) Math.sqrt(Math.max(0f, level)));
        if (f <= 0.02f) return;
        paint.setShader(new LinearGradient(0, 0, w, 0, new int[]{0xFF2DE1C2, 0xFFFFC107, 0xFFFF3B5C},
                new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        r.set(0, 0, w * f, h);
        g.drawRoundRect(r, h / 2, h / 2, paint);
        paint.setShader(null);
    }
}
