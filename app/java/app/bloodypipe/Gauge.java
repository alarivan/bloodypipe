package app.bloodypipe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/** The sign for brightness or volume: a ring filled as far as it is, a sun or a speaker in it, and the number.
 * It stands on the finger's half of the picture. */
final class Gauge extends View {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** It only ever stands over the film in fullscreen: in the look's light text, as all there. */
    private final int ink;
    private final Runnable hide = () -> {
        up = false;
        animate().alpha(0).setDuration(200).withEndAction(() -> setVisibility(INVISIBLE));
    };
    /** Whether it stands there or is on its way in. */
    private boolean up;
    private Drawable sign;
    private int shown;
    private float level;
    private boolean right;
    private String words = "";

    public Gauge(Context context, AttributeSet attributes) {
        super(context, attributes);
        ink = context.getColor(R.color.night_text);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(Typeface.SANS_SERIF, 300, false));
        paint.setTextSize(14 * dp);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** @param level 0 to 1: how far the ring is filled */
    void show(int icon, float level, String words, boolean right) {
        if (icon != shown) {
            shown = icon;
            sign = getContext().getDrawable(icon).mutate();
            sign.setTint(ink);
        }
        this.level = level;
        this.words = words;
        this.right = right;
        removeCallbacks(hide);
        // Once: begun anew with every step of the finger, it would hardly get there.
        if (!up) {
            up = true;
            if (getVisibility() != VISIBLE) setAlpha(0);
            setVisibility(VISIBLE);
            animate().alpha(1).setDuration(100).withEndAction(null);
        }
        invalidate();
    }

    /** The finger is gone: a moment longer, then away. */
    void leave() {
        postDelayed(hide, 300);
    }

    /** Gone at once. */
    void hide() {
        removeCallbacks(hide);
        up = false;
        animate().cancel();
        setVisibility(INVISIBLE);
    }

    @Override protected void onDraw(Canvas canvas) {
        float x = getWidth() * (right ? .75f : .25f), y = getHeight() / 2f, ring = 44 * dp;
        // A dim disk of its own, so it can be read on any picture.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xA60C1317);
        canvas.drawCircle(x, y, 52 * dp, paint);
        paint.setColor(ink);
        canvas.drawText(words, x, y + 26 * dp, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp);
        paint.setAlpha(60);
        canvas.drawCircle(x, y, ring, paint);
        paint.setStrokeWidth(2 * dp);
        paint.setAlpha(255);
        canvas.drawArc(x - ring, y - ring, x + ring, y + ring, -90, 360 * level, false, paint);
        int half = Math.round(18 * dp), middle = Math.round(y - 8 * dp);
        sign.setBounds(Math.round(x) - half, middle - half, Math.round(x) + half, middle + half);
        sign.draw(canvas);
    }
}
