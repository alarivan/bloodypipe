package app.bloodypipe;

import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * A menu's coming and going: its lines rise a little and fade in, those nearest the thumb first, and leave the same way,
 * quicker, while what shades the page and what stands at its foot fade along. Lines a level deeper slide in from the
 * right, back from the left. What is seen can be tapped, and what is on its way out no longer.
 */
final class Motion {
    private static final int IN_MS = 220, OUT_MS = 140, LEVEL_MS = 180;
    /** How long one line takes to come, and how long after the one below it, at most. */
    private static final int LINE_MS = 150, APART_MS = 20;

    private final Choices lines;
    private final View shade;
    private final ViewGroup foot;
    /** What shows where the lines go, and comes back as they do. */
    private final View[] under;
    private final ValueAnimator moving = new ValueAnimator();
    /** The lines in sight, the lowest first, and how long each waits for the one below. */
    private final List<View> rising = new ArrayList<>();
    private float apart;
    private boolean open, footed;
    /** 0 while there is nothing of the menu to see, 1 when it stands. */
    private float there;
    private int depth;
    /** Whether Blood has these lines no longer: they are cleared once out of sight. */
    private boolean over;

    Motion(Choices lines, View shade, ViewGroup foot, View... under) {
        this.lines = lines;
        this.shade = shade;
        this.foot = foot;
        this.under = under;
        moving.setInterpolator(new LinearInterpolator());
        moving.addUpdateListener(a -> {
            there = (float) a.getAnimatedValue();
            apply();
            if (!open && there == 0) gone();
        });
    }

    /** @param all the lines as Blood has them, null while it has none: those standing stay for the way out */
    void fill(JSONArray all, int depth) {
        over = all == null;
        if (over) return;
        int was = this.depth;
        this.depth = depth;
        lines.show(all);
        if (open && depth != was) slide(depth > was ? 1 : -1);
    }

    /** @param shaded whether the shade belongs to the menu here; @param footed whether the foot stands now */
    void stand(boolean open, boolean shaded, boolean footed) {
        boolean turned = open != this.open;
        this.open = open;
        this.footed = footed;
        lines.going = !open;
        if (open) lines.setVisibility(View.VISIBLE);
        boolean leaving = !open && there > 0;
        shade.setVisibility(shaded && (open || leaving) ? View.VISIBLE : View.INVISIBLE);
        // One that goes with the lines is seen out, but not tapped.
        boolean trails = leaving && !footed && foot.getVisibility() == View.VISIBLE;
        foot.setVisibility(footed || trails ? View.VISIBLE : View.INVISIBLE);
        for (int i = 0; i < foot.getChildCount(); i++) foot.getChildAt(i).setClickable(!trails);
        if (!turned) {
            apply();
            return;
        }
        rest(lines.getChildAt(0));
        if (!soft()) {
            moving.cancel();
            there = open ? 1 : 0;
            apply();
            if (!open) gone();
        } else if (open) {
            // Which are in sight is known then, and making them takes nothing off the way.
            laidOut(this::go);
        } else {
            go();
        }
    }

    /** Ends what is under way at once. */
    void end() {
        if (moving.isStarted()) moving.end();
    }

    /** The page goes: nothing of the menu is left for its next time. */
    void drop() {
        fill(null, 0);
        stand(false, false, false);
        end();
    }

    private void go() {
        moving.cancel();
        settle();
        ViewGroup all = (ViewGroup) lines.getChildAt(0);
        for (int i = all.getChildCount() - 1; i >= 0; i--) {
            View line = all.getChildAt(i);
            if (line.getVisibility() == View.VISIBLE && line.getBottom() > lines.getScrollY()
                    && line.getTop() < lines.getScrollY() + lines.getHeight()) rising.add(line);
        }
        apart = rising.size() < 2 ? 0 : Math.min(APART_MS, (IN_MS - LINE_MS) / (rising.size() - 1f));
        moving.setFloatValues(there, open ? 1 : 0);
        moving.setDuration(Math.round(open ? IN_MS * (1 - there) : OUT_MS * there));
        moving.start();
        // Not a frame as it stands laid out before it begins.
        apply();
    }

    private void apply() {
        float rise = 14 * lines.getResources().getDisplayMetrics().density;
        for (int i = 0; i < rising.size(); i++) {
            float come = eased((there * IN_MS - i * apart) / LINE_MS);
            rising.get(i).setAlpha(come);
            rising.get(i).setTranslationY((1 - come) * rise);
        }
        float all = eased(there);
        shade.setAlpha(all);
        // One that stands without the menu is not its to fade.
        foot.setAlpha(footed && !open ? 1 : all);
        for (View v : under) v.setAlpha(1 - all);
    }

    private static float eased(float t) {
        float left = 1 - Math.max(0, Math.min(1, t));
        return 1 - left * left;
    }

    /** The lines stand as they are laid out again. */
    private void settle() {
        for (View line : rising) {
            line.setAlpha(1);
            line.setTranslationY(0);
        }
        rising.clear();
    }

    private static void rest(View all) {
        all.animate().cancel();
        all.setAlpha(1);
        all.setTranslationX(0);
    }

    private void gone() {
        settle();
        lines.setVisibility(View.INVISIBLE);
        shade.setVisibility(View.INVISIBLE);
        if (!footed) foot.setVisibility(View.INVISIBLE);
        if (over) lines.show(new JSONArray());
    }

    /** @param from 1 from the right, -1 from the left */
    private void slide(int from) {
        end();
        // All that is in the lines' place moves as one.
        View all = lines.getChildAt(0);
        rest(all);
        if (!soft()) return;
        all.setTranslationX(from * 24 * lines.getResources().getDisplayMetrics().density);
        // Not from nothing: no moment is blank.
        all.setAlpha(.3f);
        laidOut(() -> all.animate().translationX(0).alpha(1).setDuration(LEVEL_MS).setInterpolator(new DecelerateInterpolator()));
    }

    /** Runs before the lines are next drawn. */
    private void laidOut(Runnable then) {
        lines.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                lines.getViewTreeObserver().removeOnPreDrawListener(this);
                then.run();
                return true;
            }
        });
        lines.invalidate();
    }

    /** Whether there is anyone to see it move, and the phone has animations on. */
    private boolean soft() {
        View page = (View) lines.getParent();
        return ValueAnimator.areAnimatorsEnabled() && page.isLaidOut() && page.isShown() && lines.getWindowVisibility() == View.VISIBLE;
    }
}
