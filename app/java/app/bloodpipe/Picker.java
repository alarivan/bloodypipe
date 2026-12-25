package app.bloodpipe;

import android.view.View;
import android.view.ViewGroup;

import org.json.JSONArray;

/** Over the search page: the playlists' lines to put a video in, and "new playlist" at the foot. */
final class Picker {
    private final View veil, foot, download;
    private final Choices lines;
    private final Naming naming;

    Picker(View root) {
        veil = root.findViewById(R.id.veil);
        lines = root.findViewById(R.id.lines);
        foot = root.findViewById(R.id.new_playlist);
        naming = Naming.playlist(foot);
        download = foot.findViewById(R.id.download);
        veil.setOnClickListener(v -> Brain.it.tell("let_go"));
    }

    /**
     * @param all the lines, null while no video is put anywhere
     * @param add whether "new playlist" stands at the foot
     * @param name what its field holds, null while closed
     * @param keep whether "download" stands beside it
     */
    void show(JSONArray all, boolean add, String name, boolean keep) {
        veil.setVisibility(all != null ? View.VISIBLE : View.GONE);
        lines.setVisibility(all != null ? View.VISIBLE : View.GONE);
        lines.show(all != null ? all : new JSONArray());
        foot.setVisibility(add ? View.VISIBLE : View.GONE);
        download.setVisibility(keep ? View.VISIBLE : View.GONE);
        naming.show(add ? name : null);
    }

    boolean isOpen() {
        return veil.getVisibility() == View.VISIBLE;
    }

    /** @param low where the foot's middle stands, in a page {@code height} high whose first {@code top} are Android's */
    void place(float low, int height, int top) {
        foot.setTranslationY(low - foot.getHeight() / 2f);
        ViewGroup.MarginLayoutParams room = (ViewGroup.MarginLayoutParams) lines.getLayoutParams();
        int under = height - Math.round(low - 36 * lines.getResources().getDisplayMetrics().density);
        if (room.bottomMargin == under && room.topMargin == top) return;
        room.bottomMargin = under;
        room.topMargin = top;
        lines.requestLayout();
    }
}
