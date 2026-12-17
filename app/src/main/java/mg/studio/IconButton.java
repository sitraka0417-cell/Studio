package mg.studio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/** Bouton miloko misy icône, araka ny design Gasy Studio. */
public final class IconButton extends View {
    public static final int PLAY = 0, STOP = 1, RECORD = 2, START = 3, VIDEO = 4, PLUS = 5, CUT = 6, UNDO = 7,
            REDO = 8, FX = 9, VOLUME = 10, PAN = 11, MUTE = 12, SOLO = 13, EXPORT = 14, CLOCK = 15, FOLDER = 16, BRAND = 17;

    private final int icon, color;
    private String label, emoji;
    private boolean active;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    public IconButton(Context c, int icon, String label, int color) {
        super(c);
        this.icon = icon;
        this.label = label;
        this.color = color;
        dp = c.getResources().getDisplayMetrics().density;
        setClickable(true);
        setContentDescription(label);
    }

    public IconButton(Context c, String emoji, String label, int color) {
        this(c, -1, label, color);
        this.emoji = emoji;
    }

    public void setActive(boolean a) {
        active = a;
        invalidate();
    }

    public void setLabel(String s) {
        label = s;
        invalidate();
    }

    @Override
    public void setPressed(boolean p) {
        super.setPressed(p);
        setAlpha(p ? 0.6f : 1f);
    }

    private static int shade(int c, float f) {
        int red = Math.min(255, (int) (((c >> 16) & 255) * f));
        int green = Math.min(255, (int) (((c >> 8) & 255) * f));
        int blue = Math.min(255, (int) ((c & 255) * f));
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    @Override
    protected void onDraw(Canvas g) {
        float w = getWidth(), h = getHeight();
        r.set(2 * dp, 2 * dp, w - 2 * dp, h - 2 * dp);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, 0, h, shade(color, 1.25f), shade(color, 0.6f), Shader.TileMode.CLAMP));
        g.drawRoundRect(r, 14 * dp, 14 * dp, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * dp);
        paint.setColor(icon == BRAND ? 0xFFFFB300 : shade(color, 1.6f));
        g.drawRoundRect(r, 14 * dp, 14 * dp, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextAlign(Paint.Align.CENTER);
        if (icon == BRAND) {
            draw(g, BRAND, w * 0.2f, h / 2, h * 0.24f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(Math.min(15 * dp, w * 0.11f));
            g.drawText(label, w * 0.62f, h / 2 + 5 * dp, paint);
            return;
        }
        if (emoji != null) {
            paint.setTextSize(h * 0.34f);
            g.drawText(emoji, w / 2, h * 0.52f, paint);
        } else draw(g, icon, w / 2, h * 0.38f, h * 0.18f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(10.5f * dp);
        g.drawText(label, w / 2, h - 9 * dp, paint);
        if (active) {
            paint.setColor(0xFF2DFF8A);
            g.drawCircle(w - 10 * dp, 10 * dp, 4.5f * dp, paint);
        }
    }

    private void line(Canvas g, float x1, float y1, float x2, float y2) {
        g.drawLine(x1, y1, x2, y2, paint);
    }

    private void draw(Canvas g, int kind, float x, float y, float s) {
        paint.setColor(0xFFFFFFFF);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(2.5f * dp);
        paint.setStrokeCap(Paint.Cap.ROUND);
        path.reset();
        switch (kind) {
            case PLAY:
                path.moveTo(x - s * .7f, y - s); path.lineTo(x + s, y); path.lineTo(x - s * .7f, y + s); path.close();
                g.drawPath(path, paint);
                break;
            case STOP:
                g.drawRect(x - s * .8f, y - s * .8f, x + s * .8f, y + s * .8f, paint);
                break;
            case RECORD:
                paint.setColor(0xFFFF2D55);
                g.drawCircle(x, y, s, paint);
                break;
            case START:
                g.drawRect(x - s, y - s * .8f, x - s * .65f, y + s * .8f, paint);
                path.moveTo(x + s, y - s * .8f); path.lineTo(x - s * .5f, y); path.lineTo(x + s, y + s * .8f); path.close();
                g.drawPath(path, paint);
                break;
            case VIDEO:
                g.drawRect(x - s * 1.2f, y - s * .8f, x + s * .4f, y + s * .8f, paint);
                path.moveTo(x + s * .5f, y); path.lineTo(x + s * 1.3f, y - s * .7f); path.lineTo(x + s * 1.3f, y + s * .7f); path.close();
                g.drawPath(path, paint);
                break;
            case PLUS:
                line(g, x - s, y, x + s, y);
                line(g, x, y - s, x, y + s);
                break;
            case CUT:
                line(g, x - s * .5f, y + s * .4f, x + s, y - s);
                line(g, x - s * .5f, y - s * .4f, x + s, y + s);
                paint.setStyle(Paint.Style.STROKE);
                g.drawCircle(x - s * .75f, y + s * .7f, s * .35f, paint);
                g.drawCircle(x - s * .75f, y - s * .7f, s * .35f, paint);
                break;
            case UNDO:
            case REDO: {
                float m = kind == UNDO ? 1 : -1;
                paint.setStyle(Paint.Style.STROKE);
                path.moveTo(x - m * s, y - s * .2f);
                path.quadTo(x + m * s * 1.3f, y - s, x + m * s * .7f, y + s);
                g.drawPath(path, paint);
                line(g, x - m * s, y - s * .2f, x - m * s * .3f, y - s);
                line(g, x - m * s, y - s * .2f, x - m * s * .1f, y + s * .3f);
                break;
            }
            case FX: {
                float[] a = {.4f, .8f, 1.2f, .7f, .35f};
                for (int i = 0; i < 5; i++) {
                    float px = x + (i - 2) * s * .5f;
                    line(g, px, y - s * a[i], px, y + s * a[i]);
                }
                break;
            }
            case VOLUME:
            case MUTE:
                path.moveTo(x - s, y - s * .4f); path.lineTo(x - s * .5f, y - s * .4f); path.lineTo(x + s * .1f, y - s);
                path.lineTo(x + s * .1f, y + s); path.lineTo(x - s * .5f, y + s * .4f); path.lineTo(x - s, y + s * .4f);
                path.close();
                g.drawPath(path, paint);
                if (kind == VOLUME) {
                    line(g, x + s * .5f, y - s * .4f, x + s * .5f, y + s * .4f);
                    line(g, x + s, y - s * .8f, x + s, y + s * .8f);
                } else {
                    line(g, x + s * .4f, y - s * .4f, x + s * 1.2f, y + s * .4f);
                    line(g, x + s * 1.2f, y - s * .4f, x + s * .4f, y + s * .4f);
                }
                break;
            case PAN:
                paint.setStyle(Paint.Style.STROKE);
                g.drawCircle(x, y, s, paint);
                line(g, x, y, x + s * .6f, y - s * .6f);
                break;
            case SOLO:
                paint.setStyle(Paint.Style.STROKE);
                g.drawRect(x - s, y - s, x + s * .3f, y + s * .3f, paint);
                paint.setStyle(Paint.Style.FILL);
                g.drawRect(x - s * .3f, y - s * .3f, x + s, y + s, paint);
                break;
            case EXPORT:
                line(g, x, y + s * .3f, x, y - s);
                line(g, x, y - s, x - s * .55f, y - s * .45f);
                line(g, x, y - s, x + s * .55f, y - s * .45f);
                line(g, x - s, y + s * .2f, x - s, y + s);
                line(g, x - s, y + s, x + s, y + s);
                line(g, x + s, y + s, x + s, y + s * .2f);
                break;
            case CLOCK:
                paint.setStyle(Paint.Style.STROKE);
                g.drawCircle(x, y, s, paint);
                line(g, x, y, x, y - s * .6f);
                line(g, x, y, x + s * .5f, y);
                break;
            case FOLDER:
                g.drawRect(x - s * 1.1f, y - s * .5f, x + s * 1.1f, y + s * .8f, paint);
                g.drawRect(x - s * 1.1f, y - s * .9f, x - s * .1f, y - s * .5f, paint);
                break;
            default:
                paint.setColor(0xFFFFB300);
                paint.setStyle(Paint.Style.STROKE);
                r.set(x - s, y - s, x + s, y + s);
                g.drawArc(r, 180, 180, false, paint);
                paint.setStyle(Paint.Style.FILL);
                g.drawRect(x - s * 1.15f, y - s * .1f, x - s * .6f, y + s * .9f, paint);
                g.drawRect(x + s * .6f, y - s * .1f, x + s * 1.15f, y + s * .9f, paint);
                break;
        }
    }
}
