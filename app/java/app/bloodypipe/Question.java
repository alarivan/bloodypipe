package app.bloodypipe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.function.Consumer;

/**
 * "Choose your primary hand", asked by the water of a new installation: the words come up through its surface and stand
 * on it with their reflection, where the search will, and each half of the water is an answer. Tapped, they sink, a wave
 * runs out from that side, and the search and the settings' sign come up behind it.
 */
public final class Question extends FrameLayout {
    /** How long the water lies there alone, how long the words take to come, and what follows the answer. */
    private static final int ALONE_MS = 1000, COME_MS = 2000, GO_MS = 3000;

    private final float dp = getResources().getDisplayMetrics().density;
    private final TextPaint thin = new TextPaint(Paint.ANTI_ALIAS_FLAG), firm = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable redraw = this::invalidate;
    private final View asked = new View(getContext());
    private final View[] sides = {new View(getContext()), new View(getContext())};
    private final String[] answers = {getContext().getString(R.string.left), getContext().getString(R.string.right)};
    private Water water;
    private Surface surface;
    private EditText field;
    private ImageView settings;
    private Consumer<Boolean> answer;
    private Runnable after;
    private ValueAnimator moving;
    /** How far the words have come, and the answer been followed: each 0 to 1. */
    private float come, gone;
    private boolean going, chosen;
    /** The question on one line, or on two when it is large; and its size and that of the answers. */
    private String[] lines = {};
    private float size, large;
    /** Where the question stands, and the answers; and what of the foot is not the water's. */
    private float base, low;
    private int under;

    public Question(Context context, AttributeSet attributes) {
        super(context, attributes);
        setWillNotDraw(false);
        for (Paint p : new Paint[] {thin, firm, ring}) p.setColor(context.getColor(R.color.accent));
        for (Paint p : new Paint[] {thin, firm}) p.setTextAlign(Paint.Align.CENTER);
        thin.setTypeface(Typeface.create(Typeface.SANS_SERIF, 200, false));
        firm.setTypeface(Typeface.create(Typeface.SANS_SERIF, 300, false));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp);
        asked.setContentDescription(context.getString(R.string.primary_hand));
        asked.setAccessibilityHeading(true);
        addView(asked);
        for (int i = 0; i < 2; i++) {
            boolean left = i == 0;
            sides[i].setContentDescription(answers[i]);
            sides[i].setAccessibilityDelegate(new Spoken());
            sides[i].setOnClickListener(v -> tapped(left));
            addView(sides[i]);
        }
    }

    /**
     * @param field where the search will stand; not to be seen before
     * @param answer hears whether it is the left
     * @param after runs once the still page is there in its place
     */
    void set(Water water, Surface surface, EditText field, ImageView settings, Consumer<Boolean> answer, Runnable after) {
        this.water = water;
        this.surface = surface;
        this.field = field;
        this.settings = settings;
        this.answer = answer;
        this.after = after;
    }

    /** Whether the answer is being followed: until then the still page is not there yet. */
    boolean isGoing() {
        return going;
    }

    /** @param under how much of the foot is not the water's */
    void show(boolean on, int under) {
        if (on == (getVisibility() == VISIBLE) && under == this.under && field.getY() + field.getBaseline() == base) return;
        this.under = under;
        base = field.getY() + field.getBaseline();
        if (on) measure();
        requestLayout();
        if (on == (getVisibility() == VISIBLE)) {
            invalidate();
            return;
        }
        setVisibility(on ? VISIBLE : INVISIBLE);
        if (moving != null) moving.cancel();
        going = false;
        gone = come = 0;
        surface.setAlpha(1);
        water.wave(0, 0, 0, 0);
        if (on) run(ALONE_MS, COME_MS, t -> come = t, null);
        else water.asked(0, 0, 0);
    }

    private void tapped(boolean left) {
        if (going || come < .3f) return;
        going = true;
        chosen = left;
        surface.setAlpha(0);
        answer.accept(left);
        run(0, GO_MS, t -> gone = t, () -> {
            going = false;
            after.run();
        });
    }

    private void run(int wait, int ms, Consumer<Float> to, Runnable end) {
        if (moving != null) moving.cancel();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            to.accept(1f);
            invalidate();
            if (end != null) end.run();
            return;
        }
        moving = ValueAnimator.ofFloat(0, 1).setDuration(ms);
        moving.setStartDelay(wait);
        moving.setInterpolator(new LinearInterpolator());
        moving.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            to.accept(t);
            invalidate();
            if (t == 1 && end != null) end.run();
        });
        moving.start();
    }

    private float sp(float size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, getResources().getDisplayMetrics());
    }

    /** On one line where that takes little off its size, else on two; as large as fits. */
    private void measure() {
        if (getWidth() == 0) return;
        String whole = getContext().getString(R.string.primary_hand);
        float room = getWidth() - 48 * dp, wanted = sp(32);
        thin.setTextSize(wanted);
        float fits = wanted * room / thin.measureText(whole);
        lines = new String[] {whole};
        if (fits < .8f * wanted) {
            int half = whole.lastIndexOf(' ', whole.length() / 2);
            lines = new String[] {whole.substring(0, half), whole.substring(half + 1)};
            fits = wanted * room / Math.max(thin.measureText(lines[0]), thin.measureText(lines[1]));
        }
        size = Math.min(wanted, fits);
        thin.setTextSize(large = sp(40));
        large *= Math.min(1, (room / 2 - 24 * dp) / Math.max(thin.measureText(answers[0]), thin.measureText(answers[1])));
        low = base + (getHeight() - under - base) * .5f;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (field != null) measure();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, top = Math.round(base + 24 * dp), foot = Math.max(top, b - t - under);
        put(asked, 0, Math.max(0, Math.round(base - size * 1.2f * lines.length)), w, top);
        put(sides[0], 0, top, w / 2, foot);
        put(sides[1], w / 2, top, w, foot);
    }

    private static void put(View v, int l, int t, int r, int b) {
        v.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b - t, MeasureSpec.EXACTLY));
        v.layout(l, t, r, b);
    }

    /** Where an answer stands: near the thumb on its side, no further apart on a wide screen. */
    private float middle(boolean left) {
        return getWidth() / 2f + (left ? -1 : 1) * Math.min(getWidth(), 600 * dp) * .257f;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (size == 0) return;
        float t = Water.seconds();
        boolean still = !ValueAnimator.areAnimatorsEnabled();
        water.asked(base - size, low + 14 * dp, soft(come) * (1 - soft(gone * 2)));
        for (int i = 0; i < lines.length; i++) {
            word(canvas, lines[i], getWidth() / 2f, base - (lines.length - 1 - i) * size * 1.15f, size, .1f, 0, false, i == lines.length - 1, t);
        }
        for (int i = 0; i < 2; i++) {
            boolean mine = going && chosen == (i == 0);
            word(canvas, answers[i], middle(i == 0), low, large, .75f, mine ? .3f : 0, mine && gone < .4f, true, t);
        }
        if (!still) rings(canvas, t);
        if (going) {
            search(canvas);
            sign(canvas);
        }
        // The animations draw by themselves; at rest it is as slow as the water.
        if (moving == null || !moving.isRunning()) Water.again(this, redraw);
    }

    /** One that comes up through the surface, stands on it, and sinks: only what is over it is seen. */
    private void word(Canvas canvas, String word, float x, float y, float size, float wait, float stay, boolean firmly, boolean mirrored, float t) {
        float up = ease((come * 2 - wait) / 1.1f), sunk = going ? soft((gone * 2.4f - stay) / .95f) : 0;
        float surface = y + size * .27f, down = (1 - up * (1 - sunk)) * size * 1.3f;
        TextPaint paint = firmly ? firm : thin;
        paint.setTextSize(size);
        paint.setAlpha(255);
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), surface);
        canvas.drawText(word, x, y + down, paint);
        canvas.restore();
        if (!mirrored || up == 0 || down >= size) return;
        for (int i = 0; i < 9; i++) {
            canvas.save();
            canvas.clipRect(0, surface + (2 + i * 3.4f) * dp, getWidth(), surface + (4.2f + i * 3.4f) * dp);
            canvas.translate((float) Math.sin(t * .9f + i * .55f) * (.6f + i * .22f) * dp, 2 * surface);
            canvas.scale(1, -1);
            paint.setAlpha(Math.round(255 * up * (1 - sunk) * .34f * (1 - i / 11f)));
            canvas.drawText(word, x, y, paint);
            canvas.restore();
        }
    }

    /** They go out from both thumbs while it waits, and once, far, from the one that answered. */
    private void rings(Canvas canvas, float t) {
        float seen = soft(come * 2 - 1) * (1 - soft(gone * 3)), y = low + 6 * dp;
        for (int i = 0; i < 3; i++) {
            float p = (t * .16f + i / 3f) % 1;
            for (int side = 0; side < 2; side++) ring(canvas, middle(side == 0), y, (52 + p * 80) * dp, seen * .34f * (float) Math.sin(p * Math.PI));
            if (!going) continue;
            float far = ease(gone - i * .05f);
            ring(canvas, middle(chosen), y, far * 640 * dp, .55f * (1 - far) / (i + 1));
        }
        if (going) water.wave(middle(chosen), y, ease(gone) * 620 * dp, (chosen ? -1 : 1) * (1 - gone));
    }

    private void ring(Canvas canvas, float x, float y, float r, float alpha) {
        if (alpha <= 0) return;
        ring.setAlpha(Math.round(255 * alpha));
        canvas.drawOval(x - r, y - r * .3f, x + r, y + r * .3f, ring);
    }

    /** The search comes up in the question's place, and its reflection with it. */
    private void search(Canvas canvas) {
        float up = ease((gone - .42f) / .5f);
        surface.setAlpha(up);
        if (up == 0) return;
        TextPaint paint = field.getPaint();
        int color = paint.getColor();
        paint.setColor(getContext().getColor(R.color.accent));
        CharSequence hint = field.getHint();
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), base + 8 * dp);
        canvas.drawText(hint, 0, hint.length(), (getWidth() - paint.measureText(hint, 0, hint.length())) / 2, base + (1 - up) * 70 * dp, paint);
        canvas.restore();
        paint.setColor(color);
    }

    /** The settings' sign comes up on the side answered. */
    private void sign(Canvas canvas) {
        float t = (gone - .62f) / .36f;
        Drawable sign = settings.getDrawable();
        if (t <= 0 || sign == null) return;
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), settings.getY() + settings.getHeight() / 2f + 13 * dp);
        canvas.translate(settings.getX(), settings.getY() + (1 - ease(t)) * 30 * dp);
        sign.draw(canvas);
        canvas.restore();
    }

    private static float ease(float t) {
        float left = 1 - Math.max(0, Math.min(1, t));
        return 1 - left * left * left;
    }

    private static float soft(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    /** Says that an answer is a button. */
    private static final class Spoken extends View.AccessibilityDelegate {
        @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info);
            info.setClassName(android.widget.Button.class.getName());
        }
    }
}
