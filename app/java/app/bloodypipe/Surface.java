package app.bloodypipe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.widget.EditText;

/** The water's surface where the search stands: its reflection, and over results the haze they sink into. */
final class Surface extends View {
    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint haze = new Paint();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint paint = new TextPaint();
    private final Runnable redraw = this::invalidate;
    private EditText field;
    /** 0 on the empty page, 1 over results. */
    private float down;
    private int top;
    /** On the pages over the search: the haze alone, without the word. */
    private boolean bare;

    public Surface(Context context, AttributeSet attributes) {
        super(context, attributes);
        line.setColor(context.getColor(R.color.accent));
        line.setStrokeWidth(dp);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    void set(EditText field, float down, int top, boolean bare) {
        this.field = field;
        this.down = down;
        this.top = top;
        this.bare = bare;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (field == null || field.getLayout() == null) return;
        float base = field.getY() + field.getBaseline();
        if (down > 0) {
            int alpha = Math.round(255 * down);
            int above = getContext().getColor(R.color.water_top), below = getContext().getColor(R.color.water_bottom);
            haze.setAlpha(alpha);
            haze.setShader(new LinearGradient(0, top * .7f, 0, top + 14 * dp, above, above & 0xFFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, getWidth(), top + 14 * dp, haze);
            haze.setShader(new LinearGradient(0, base - 100 * dp, 0, base - 30 * dp, below & 0xFFFFFF, below, Shader.TileMode.CLAMP));
            canvas.drawRect(0, base - 100 * dp, getWidth(), getHeight(), haze);
            if (bare) return;
            line.setAlpha(Math.round(100 * down));
            float half = 88 * dp;
            canvas.drawLine(getWidth() / 2f - half, base + 6 * dp, getWidth() / 2f + half, base + 6 * dp, line);
        }
        reflection(canvas, base);
        // On the empty page it sways; over results it is still.
        if (down < 1) Water.again(this, redraw);
    }

    /** The words again, upside down under themselves and cut into strips that sway. */
    private void reflection(Canvas canvas, float base) {
        CharSequence words = field.length() > 0 ? field.getText() : field.getHint();
        paint.set(field.getPaint());
        paint.setColor(field.getCurrentTextColor());
        words = TextUtils.ellipsize(words, paint, field.getWidth(), TextUtils.TruncateAt.END);
        float water = base + (8 - down) * dp, t = Water.seconds();
        float step = (4 - down) * dp;
        int strips = Math.round(15 - 8 * down);
        float x = (getWidth() - paint.measureText(words, 0, words.length())) / 2;
        for (int i = 0; i < strips; i++) {
            canvas.save();
            canvas.clipRect(0, water + 2 * dp + i * step, getWidth(), water + 2 * dp + (i + .65f) * step);
            canvas.translate((float) Math.sin((down < 1 ? t * .9f : 0) + i * .55f) * (.6f + i * .22f) * dp, 2 * water);
            canvas.scale(1, -1);
            paint.setAlpha(Math.round(255 * .34f * (1 - i / (strips + 2f))));
            canvas.drawText(words, 0, words.length(), x, base, paint);
            canvas.restore();
        }
    }
}
