package app.bloodpipe;

import android.content.Context;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.util.Linkify;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A list of videos, channels and playlists; the history's and the playlists' have headings between them. On the video's page also
 * of its chapters or comments.
 */
final class Videos extends BaseAdapter {
    private JSONArray all = new JSONArray();
    /** What came while a row was dragged. */
    private JSONArray waiting;
    private boolean frozen;
    /** When "forget all" was tapped last. */
    private long tapped;
    /** Which chapter is playing, or -1. */
    private int here = -1;

    /** The row of the chapter playing, or the first. */
    int here() {
        return Math.max(0, here);
    }

    void here(int i) {
        if (i == here) return;
        here = i;
        notifyDataSetChanged();
    }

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
        if (!kind.isEmpty() && !kind.equals("watched") && !kind.equals("file") && !kind.equals("coming") && !kind.equals("halted")) return false;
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
        return 6;
    }

    @Override public int getItemViewType(int i) {
        switch (getItem(i).optString("kind")) {
            case "channel": return 1;
            case "day": return 2;
            case "chapter": return 3;
            case "comment": return 4;
            case "said": return 5;
            default: return 0;
        }
    }

    @Override public boolean areAllItemsEnabled() {
        return false;
    }

    /** A heading is not tapped, and of what is said only a failure, to try again. */
    @Override public boolean isEnabled(int i) {
        int type = getItemViewType(i);
        return type != 2 && (type != 5 || getItem(i).optString("id").equals("failed"));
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
        int[] layouts = {R.layout.video, R.layout.channel, R.layout.day, R.layout.chapter, R.layout.comment, R.layout.said};
        if (row == null) row = LayoutInflater.from(list.getContext()).inflate(layouts[type], list, false);
        JSONObject video = getItem(i);
        String title = video.optString("title");
        ((TextView) row.findViewById(R.id.title)).setText(title);
        if (type == 3) {
            TextView about = row.findViewById(R.id.about);
            about.setText(video.optString("about"));
            int color = list.getContext().getColor(i == here ? R.color.accent : R.color.night_soft);
            ((TextView) row.findViewById(R.id.title)).setTextColor(color);
            about.setTextColor(color);
            row.setStateDescription(i == here ? list.getContext().getString(R.string.playing) : null);
            return row;
        }
        if (type == 4) {
            comment(row, video);
            return row;
        }
        if (type == 5) {
            String said = video.optString("id");
            ((TextView) row).setText(said.equals("loading") ? R.string.loading : said.equals("none") ? R.string.nothing : R.string.failed);
            return row;
        }
        if (type == 2) {
            TextView all = row.findViewById(R.id.all);
            write(all, video.optString("about"));
            // "pause all" beside the downloads coming, a total beside those here, else "forget all".
            String day = video.optString("id");
            all.setOnClickListener(v -> {
                long now = SystemClock.uptimeMillis();
                // Nobody has read the question after a double tap.
                if (now - tapped > ViewConfiguration.getDoubleTapTimeout()) Brain.it.tell(day.equals("coming") ? "pause_all" : "forget_all");
                tapped = now;
            });
            all.setClickable(!day.equals("kept"));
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
            button(row, kind, video.optString("id"), title, video.optInt("seen"));
        }
        return row;
    }

    /** At the row's right: forgetting one watched, pausing one coming or going on with it. */
    private static void button(View row, String kind, String id, String title, int done) {
        ImageButton button = row.findViewById(R.id.forget);
        Context context = row.getContext();
        boolean coming = kind.equals("coming"), halted = kind.equals("halted");
        button.setVisibility(coming || halted || kind.equals("watched") ? View.VISIBLE : View.GONE);
        button.setImageResource(coming ? R.drawable.strip_pause : halted ? R.drawable.strip_play : R.drawable.forget);
        button.setContentDescription(context.getString(coming ? R.string.pause_one : halted ? R.string.resume_one : R.string.forget, title));
        button.setOnClickListener(v -> Brain.it.tell(coming || halted ? "toggle" : "unwatch", id));
        // The line on the picture says here how much of it has come.
        if ((coming || halted) && done > 0) row.findViewById(R.id.image).setContentDescription(context.getString(R.string.downloaded_part, done));
    }

    private static void comment(View row, JSONObject comment) {
        Linked text = row.findViewById(R.id.text);
        SpannableString words = Linked.timed(comment.optString("text"), comment.optJSONArray("times"));
        Linkify.addLinks(words, Linkify.WEB_URLS);
        text.setMaxLines(comment.optBoolean("whole") ? Integer.MAX_VALUE : 6);
        text.setText(words);
        TextView about = row.findViewById(R.id.about), replies = row.findViewById(R.id.replies);
        write(replies, comment.optString("replies"));
        write(about, comment.optString("about"));
        // The replies stand by this line, though it says nothing.
        if (replies.getVisibility() == View.VISIBLE) about.setVisibility(View.VISIBLE);
        String id = comment.optString("id");
        replies.setOnClickListener(v -> Brain.it.tell("replies", id));
    }

    /** A line with nothing to say takes no room. */
    private static void write(TextView line, String words) {
        line.setText(words);
        line.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
