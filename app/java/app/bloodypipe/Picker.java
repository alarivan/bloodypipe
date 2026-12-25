package app.bloodypipe;

import android.view.View;
import android.view.ViewGroup;

import org.json.JSONArray;

/** Over the search page: the playlists' lines to put a video in, and "new playlist" at the foot. */
final class Picker {
    private final View veil, foot, download;
    private final Choices lines;
    private final Naming naming;
    private final Motion motion;
    /** Whether the lines stand; on their way out they no longer do. */
    private boolean open;

    Picker(View root) {
        veil = root.findViewById(R.id.veil);
        lines = root.findViewById(R.id.lines);
        foot = root.findViewById(R.id.new_playlist);
        naming = Naming.playlist(foot);
        download = foot.findViewById(R.id.download);
        veil.setOnClickListener(v -> Brain.it.tell("let_go"));
        motion = new Motion(lines, veil, (ViewGroup) foot);
    }

    /**
     * @param all the lines, null while no video is put anywhere
     * @param depth how deep among the menu they lie
     * @param add whether "new playlist" stands at the foot
     * @param name what its field holds, null while closed
     * @param keep whether "download" stands beside it
     */
    void show(JSONArray all, int depth, boolean add, String name, boolean keep) {
        open = all != null;
        motion.fill(all, depth);
        motion.stand(open, true, add);
        // A tap meant for what is under it goes through while it leaves.
        veil.setClickable(open);
        // A foot that goes keeps its words.
        if (add) download.setVisibility(keep ? View.VISIBLE : View.GONE);
        naming.show(add ? name : null);
    }

    boolean isOpen() {
        return open;
    }

    /** @param low where the foot's middle stands, in a page {@code height} high whose first {@code top} are Android's */
    void place(float low, int height, int top) {
        // On their way out they stay where they stood, though the small video comes back under them.
        if (lines.going && lines.getVisibility() == View.VISIBLE) return;
        foot.setTranslationY(low - foot.getHeight() / 2f);
        ViewGroup.MarginLayoutParams room = (ViewGroup.MarginLayoutParams) lines.getLayoutParams();
        int under = height - Math.round(low - 36 * lines.getResources().getDisplayMetrics().density);
        if (room.bottomMargin == under && room.topMargin == top) return;
        room.bottomMargin = under;
        room.topMargin = top;
        lines.requestLayout();
    }
}
