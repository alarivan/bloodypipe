package app.bloodypipe;

import android.graphics.Insets;
import android.graphics.Rect;
import android.view.View;
import android.view.WindowInsets;

import androidx.media3.common.Player;

/**
 * What a finger sliding up or down on the video's page does: out of fullscreen, downwards on the picture or the words
 * right under it, it takes the page down; in fullscreen it sets the brightness on the left and the volume on the right.
 */
final class Gesture implements Slide.To {
    /** This much of the screen's height is the whole range of brightness or volume. */
    private static final float RANGE = 2 / 3f;
    /** dp at the top and bottom left to Android's bars, where the phone says no more. */
    private static final int EDGE = 48;

    private final VideoPage page;
    private final VideoPage.Host host;
    private final Levels levels;
    /** Whether the slide under way takes the page down. */
    private boolean sinking;
    /** How far down the finger was last. */
    private float last;

    Gesture(VideoPage page, VideoPage.Host host) {
        this.page = page;
        this.host = host;
        levels = new Levels(host.getWindow(), page.findViewById(R.id.gauge));
    }

    @Override public boolean begins(float x, float y, boolean down) {
        if (page.findViewById(R.id.choices).getVisibility() == View.VISIBLE) return false;
        sinking = !page.isFull();
        if (sinking) {
            View details = page.findViewById(R.id.details);
            boolean title = details.getVisibility() == View.VISIBLE && details.getScrollY() == 0 && on(R.id.title, x, y);
            if (!down || !host.sink().may() || !(on(R.id.picture, x, y) || title || on(R.id.name, x, y))) return false;
            host.sink().grab();
            return true;
        }
        Player p = Playback.player();
        // The time line is dragged along, not slid on.
        if (p.getPlaybackState() == Player.STATE_ENDED || on(R.id.line, x, y)) return false;
        Insets system = page.getRootWindowInsets().getInsets(WindowInsets.Type.systemGestures());
        int edge = Math.round(EDGE * page.getResources().getDisplayMetrics().density);
        if (y < Math.max(system.top, edge) || y > page.getHeight() - Math.max(system.bottom, edge)) return false;
        last = 0;
        return levels.begin(x > page.getWidth() / 2f);
    }

    @Override public void moved(float y) {
        if (sinking) host.sink().drag(y);
        // Turned out of fullscreen with the finger still down.
        else if (page.isFull()) levels.move((last - y) / (page.getHeight() * RANGE));
        last = y;
    }

    @Override public void done(float speed) {
        if (sinking) host.sink().drop(speed);
        else levels.end();
    }

    private boolean on(int id, float x, float y) {
        View v = page.findViewById(id);
        if (v.getVisibility() != View.VISIBLE) return false;
        // What it has around it is there to be tapped, not slid on.
        Rect box = new Rect(0, v.getPaddingTop(), v.getWidth(), v.getHeight() - v.getPaddingBottom());
        page.offsetDescendantRectToMyCoords(v, box);
        return box.contains((int) x, (int) y);
    }
}
