package app.bloodpipe;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import java.util.function.BooleanSupplier;

/**
 * The video's page on its way down into the strip at the foot, or up out of it: the picture shrinks to the strip's box,
 * the rest of the page goes down with it and fades, and the search shows behind. At the bottom Blood hears "small".
 *
 * <p>The SurfaceView is moved and scaled by itself: since Android 7 its surface follows that in the same frame. Alpha it
 * does not follow before Android 14, and one on a view around it never reaches the hole the surface shows through. So
 * the page as a whole only moves, and what stands beside the picture fades view by view.
 */
final class Sink {
    private static final int MS = 250;
    /** How far of the way, from either end, a finger let go slowly has to be to go on to the other. */
    private static final float ENOUGH = .25f;
    /** Faster than this, in dp a second, a flick says which way. */
    private static final int FLICK = 500;
    /** For this last part of the way the page fades. */
    private static final float FADE = .5f;

    private final VideoPage page;
    private final Strip strip;
    private final View picture, still;
    private final BooleanSupplier held;
    /** Hears when more or less of the search is to be seen. */
    private final Runnable shown;
    private final Rect box = new Rect();
    private ValueAnimator way;
    /** 0 where the page stands, 1 down in the strip. */
    private float at;
    /** Where the finger took it, and how far it has moved down since (px). */
    private float from, by;
    /** Whether a finger has it; and where it was sent before the page was there. */
    private boolean holding, sent;
    private int seen;

    /** @param held whether a video is held, so that "back" only lets go of it */
    Sink(VideoPage page, Strip strip, BooleanSupplier held, Runnable shown) {
        this.page = page;
        this.strip = strip;
        this.held = held;
        this.shown = shown;
        picture = page.findViewById(R.id.picture);
        still = page.findViewById(R.id.still);
        for (View v : new View[] {picture, still}) {
            v.setPivotX(0);
            v.setPivotY(0);
        }
    }

    /** Whether the search is to be seen around it. */
    boolean under() {
        return at > 0;
    }

    /** Whether it has gone down so far that Android's own signs stand on the search. */
    boolean past() {
        return at > .05f;
    }

    /** Whether it is on its way by itself, or down and waiting for Blood: then nothing on it is to be tapped. */
    boolean busy() {
        return !holding && (way != null || at > 0);
    }

    /** Whether a finger may take the page down now. */
    boolean may() {
        return !busy() && !held.getAsBoolean();
    }

    /** A finger takes the page. */
    void grab() {
        preview();
        holding = true;
        from = by = 0;
    }

    /** A finger takes the strip up: the page is asked for and follows once it is there. */
    void lift() {
        holding = true;
        sent = false;
        from = at = 1;
        by = 0;
        tellShown();
        Brain.it.tell("large");
    }

    void drag(float y) {
        if (!holding) return;
        by = y;
        apply();
    }

    /** @param speed downwards, px a second */
    void drop(float speed) {
        if (!holding) return;
        holding = false;
        float flick = FLICK * page.getResources().getDisplayMetrics().density;
        sent = Math.abs(speed) > flick ? speed > 0 : at - from > (from == 0 ? ENOUGH : -ENOUGH);
        if (page.isOpen()) settle(sent);
    }

    /** "back" from the page: down the same way. */
    void down() {
        if (held.getAsBoolean()) Brain.it.tell("small");
        else if (!holding && way == null && at == 0) {
            preview();
            settle(true);
        }
    }

    /** The page came out of the strip: from there it goes up, or follows the finger that lifted it. */
    void rise() {
        if (page.isFull()) {
            reset();
            return;
        }
        if (at == 0 && !holding) {
            // Tapped, not lifted.
            at = 1;
            sent = false;
        }
        preview();
        tellShown();
        if (!holding) settle(sent);
    }

    /** The page was laid out anew while on its way. */
    void laid() {
        if (at > 0) apply();
    }

    /** The page stands where it belongs again, at once: it was closed, turned or made another. */
    void reset() {
        if (way != null) {
            way.removeAllListeners();
            way.removeAllUpdateListeners();
            way.cancel();
            way = null;
        }
        holding = false;
        if (at != 0) {
            at = 0;
            stand(1, 0, 0);
        }
        tellShown();
    }

    /** The strip as it will be, under the page. */
    private void preview() {
        strip.preview(((TextView) page.findViewById(R.id.title)).getText(), ((TextView) page.findViewById(R.id.channel)).getText());
    }

    private void settle(boolean down) {
        float to = down ? 1 : 0;
        if (at == to) {
            arrived(down);
            return;
        }
        way = ValueAnimator.ofFloat(at, to).setDuration(MS);
        way.setInterpolator(new DecelerateInterpolator());
        way.addUpdateListener(a -> {
            at = (float) a.getAnimatedValue();
            apply();
        });
        way.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                way = null;
                arrived(down);
            }
        });
        way.start();
    }

    /** At the bottom the last frame goes with it, so that the strip does not fall back to the thumbnail. */
    private void arrived(boolean down) {
        if (!down) return;
        SurfaceView surface = (SurfaceView) picture;
        // Nothing to copy before the video's first frame.
        if (still.getVisibility() == View.VISIBLE || !surface.getHolder().getSurface().isValid() || picture.getHeight() == 0) {
            small();
            return;
        }
        int high = strip.box().getHeight();
        Bitmap frame = Bitmap.createBitmap(Math.max(1, high * picture.getWidth() / picture.getHeight()), Math.max(1, high), Bitmap.Config.ARGB_8888);
        PixelCopy.request(surface, frame, result -> {
            // Turned or closed meanwhile.
            if (at != 1) return;
            if (result == PixelCopy.SUCCESS) strip.expect(frame);
            small();
        }, picture.getHandler());
    }

    private void small() {
        // A video held in the list below meanwhile would take "small" for itself.
        Brain.it.tell("let_go");
        Brain.it.tell("small");
    }

    private void apply() {
        int w = picture.getWidth(), h = picture.getHeight();
        if (!page.isOpen() || w == 0 || h == 0) return;
        View to = strip.box();
        box.set(0, 0, to.getWidth(), to.getHeight());
        ((ViewGroup) page.getParent()).offsetDescendantRectToMyCoords(to, box);
        float scale = Math.min((float) box.width() / w, (float) box.height() / h);
        float x = box.exactCenterX() - w * scale / 2 - picture.getLeft(), y = box.exactCenterY() - h * scale / 2 - picture.getTop();
        // The picture's top stays with the finger.
        if (holding) at = Math.max(0, Math.min(1, from + by / Math.max(1, y)));
        stand(scale, x, y);
        tellShown();
    }

    /** As far as {@code at} of the way to where the picture is {@code scale} as large and {@code x}, {@code y} further. */
    private void stand(float scale, float x, float y) {
        page.setTranslationY(y * at);
        shrink(picture, scale, x);
        shrink(still, scale, x);
        float left = Math.min(1, (1 - at) / FADE);
        page.water(Math.round(255 * left));
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            if (v == picture || v == still) continue;
            // What lies on the picture does not shrink with it: it goes first.
            boolean on = v instanceof Captions || v instanceof Jump || v.getId() == R.id.why;
            v.setTransitionAlpha(on ? Math.max(0, 1 - 4 * at) : left);
        }
    }

    private void shrink(View v, float scale, float x) {
        v.setScaleX(1 + (scale - 1) * at);
        v.setScaleY(1 + (scale - 1) * at);
        v.setTranslationX(x * at);
    }

    private void tellShown() {
        int now = !under() ? 0 : past() ? 2 : 1;
        if (now == seen) return;
        seen = now;
        shown.run();
    }
}
