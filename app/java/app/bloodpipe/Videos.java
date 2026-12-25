package app.bloodpipe;

import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A list of videos, channels and playlists; the history's and the playlists' have headings between them. */
final class Videos extends BaseAdapter {
    private JSONArray all = new JSONArray();
    /** What came while a row was dragged. */
    private JSONArray waiting;
    private boolean frozen;
    /** When "forget all" was tapped last. */
    private long tapped;

    void set(JSONArray videos) {
        if (frozen) {
            waiting = videos;
            return;
        }
        all = videos;
        notifyDataSetChanged();
    }

    /** While a row is dragged, the rows stay as they are. */
    void freeze() {
        frozen = true;
    }

    /** The row at {@code from} was let go at {@code to}: shown so at once, and told to Blood. */
    void drop(int from, int to) {
        frozen = false;
        if (from != to) {
            Brain.it.tell("move", getItem(from).optString("id") + " " + getItem(to).optString("id"));
            List<JSONObject> rows = new ArrayList<>();
            for (int i = 0; i < all.length(); i++) rows.add(getItem(i));
            rows.add(to, rows.remove(from));
            all = new JSONArray(rows);
        } else if (waiting != null) all = waiting;
        waiting = null;
        notifyDataSetChanged();
    }

    /** A row of a list was held; true when it is a video, which can be. */
    static boolean hold(Object row) {
        JSONObject video = (JSONObject) row;
        if (video == null) return false;
        String kind = video.optString("kind");
        if (!kind.isEmpty() && !kind.equals("watched")) return false;
        Brain.it.tell("hold", video.optString("id"));
        return true;
    }

    /** The first row tinted, or the first of all. */
    int marked() {
        for (int i = 0; i < all.length(); i++) if (getItem(i).optBoolean("mark")) return i;
        return 0;
    }

    /** Where the row with this id stands, or -1. */
    int find(String id) {
        for (int i = 0; i < all.length(); i++) if (getItem(i).optString("id").equals(id)) return i;
        return -1;
    }

    @Override public int getViewTypeCount() {
        return 3;
    }

    @Override public int getItemViewType(int i) {
        String kind = getItem(i).optString("kind");
        return kind.equals("channel") ? 1 : kind.equals("day") ? 2 : 0;
    }

    @Override public boolean areAllItemsEnabled() {
        return false;
    }

    /** A heading is not tapped. */
    @Override public boolean isEnabled(int i) {
        return getItemViewType(i) != 2;
    }

    @Override public int getCount() {
        return all.length();
    }

    @Override public JSONObject getItem(int i) {
        return all.optJSONObject(i);
    }

    @Override public long getItemId(int i) {
        return i;
    }

    @Override public View getView(int i, View row, ViewGroup list) {
        int type = getItemViewType(i);
        int layout = type == 2 ? R.layout.day : type == 1 ? R.layout.channel : R.layout.video;
        if (row == null) row = LayoutInflater.from(list.getContext()).inflate(layout, list, false);
        JSONObject video = getItem(i);
        String title = video.optString("title");
        ((TextView) row.findViewById(R.id.title)).setText(title);
        if (type == 2) {
            TextView all = row.findViewById(R.id.all);
            write(all, video.optString("about"));
            all.setOnClickListener(v -> {
                long now = SystemClock.uptimeMillis();
                // Nobody has read the question after a double tap.
                if (now - tapped > ViewConfiguration.getDoubleTapTimeout()) Brain.it.tell("forget_all");
                tapped = now;
            });
            return row;
        }
        write(row.findViewById(R.id.channel), video.optString("channel"));
        write(row.findViewById(R.id.about), video.optString("about"));
        Pictures.show(row.findViewById(R.id.image), video.optString("image"));
        row.setActivated(video.optBoolean("mark"));
        // So a screen reader says it.
        row.setSelected(video.optBoolean("mark"));
        // One that left the list while a row was dragged may still stand aside.
        row.setTranslationY(0);
        row.setAlpha(1);
        if (type == 0) {
            String kind = video.optString("kind");
            boolean drag = video.optBoolean("drag"), playlist = kind.equals("playlist") || kind.equals("mine");
            row.findViewById(R.id.handle).setVisibility(drag ? View.VISIBLE : View.GONE);
            ((Row) row).moves(drag && i > 0 ? () -> drop(i, i - 1) : null, drag && i < getCount() - 1 ? () -> drop(i, i + 1) : null);
            View stack = row.findViewById(R.id.stack);
            stack.setBackgroundResource(playlist ? R.drawable.stack : 0);
            stack.setPadding(0, playlist ? Math.round(4 * row.getResources().getDisplayMetrics().density) : 0, 0, 0);
            ((Thumbnail) row.findViewById(R.id.image)).seen(video.optInt("seen"));
            View forget = row.findViewById(R.id.forget);
            forget.setVisibility(kind.equals("watched") ? View.VISIBLE : View.GONE);
            forget.setContentDescription(list.getContext().getString(R.string.forget, title));
            String id = video.optString("id");
            forget.setOnClickListener(v -> Brain.it.tell("unwatch", id));
        }
        return row;
    }

    /** A line with nothing to say takes no room. */
    private static void write(TextView line, String words) {
        line.setText(words);
        line.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
