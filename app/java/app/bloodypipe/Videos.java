package app.bloodypipe;

import android.content.Context;
import android.text.SpannableString;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * A list of videos, channels and playlists; the history's and the playlists' have headings between them. On the video's page also
 * of its chapters or comments. Videos may stand side by side, then a line of the list holds several; all else takes a line
 * of its own.
 */
final class Videos extends BaseAdapter {
    /** The type of a line said among a comment's replies, and of a line of videos side by side. */
    private static final int THREAD = 6;
    static final int BESIDE = 7;

    private JSONArray all = new JSONArray();
    /** `rows`, `grid`, `cards` or `own`, as Blood says. */
    private String layout = "rows";
    /** How many videos stand side by side. */
    private int across = 1;
    /** The first row of each line, and after the last line the end. */
    private int[] starts = {0};
    private int lines;
    /** What a tap on a video standing in a line with others does, and holding it: the list only knows its lines. */
    Consumer<JSONObject> tap;
    Predicate<JSONObject> hold;
    /** What came while a row was dragged. */
    private JSONArray waiting;
    private boolean frozen;
    /** For "forget all". */
    private final Unhurried unhurried = new Unhurried();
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
        changed();
    }

    /** Lays the videos out anew where this differs from before. */
    void shape(String layout, int across) {
        if (layout.equals(this.layout) && across == this.across) return;
        this.layout = layout;
        this.across = across;
        changed();
    }

    String layout() {
        return layout;
    }

    int across() {
        return across;
    }

    /** How many rows there are, however many lines they take. */
    int rows() {
        return all.length();
    }

    /** The line the row stands in; -1 for none. */
    int line(int row) {
        if (row < 0) return -1;
        int at = Arrays.binarySearch(starts, 0, lines, row);
        return at >= 0 ? at : -at - 2;
    }

    /** The first row of the line, or the end for one past the last. */
    int first(int line) {
        return starts[Math.min(line, lines)];
    }

    private void changed() {
        starts = new int[all.length() + 1];
        lines = 0;
        for (int i = 0; i < all.length(); lines++) {
            starts[lines] = i;
            int end = i + 1;
            if (beside(i)) while (end < all.length() && end < i + across && beside(end)) end++;
            i = end;
        }
        starts[lines] = all.length();
        notifyDataSetChanged();
    }

    /** Whether the row is a video that shares its line: not one of one's own playlist, nor a single row to a line. */
    private boolean beside(int i) {
        if (layout.equals("own") || layout.equals("rows") && across == 1) return false;
        String kind = row(i).optString("kind");
        return kind.isEmpty() || kind.equals("watched");
    }

    private JSONObject row(int i) {
        return all.optJSONObject(i);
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
            for (int i = 0; i < all.length(); i++) rows.add(row(i));
            rows.add(to, rows.remove(from));
            all = new JSONArray(rows);
        } else if (waiting != null) all = waiting;
        waiting = null;
        changed();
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
        for (int i = 0; i < all.length(); i++) if (row(i).optBoolean("mark")) return i;
        return 0;
    }

    /** Where the row with this id stands, or -1. */
    int find(String id) {
        for (int i = 0; i < all.length(); i++) if (row(i).optString("id").equals(id)) return i;
        return -1;
    }

    @Override public int getViewTypeCount() {
        return 8;
    }

    @Override public int getItemViewType(int i) {
        if (beside(starts[i])) return BESIDE;
        switch (getItem(i).optString("kind")) {
            case "channel": return 1;
            case "day": return 2;
            case "chapter": return 3;
            case "comment": return 4;
            case "said": return 5;
            case "thread": return THREAD;
            default: return 0;
        }
    }

    @Override public boolean areAllItemsEnabled() {
        return false;
    }

    /**
     * A heading is not tapped, and of what is said only a failure, to try again, and "more replies"; videos side by side
     * each take their own.
     */
    @Override public boolean isEnabled(int i) {
        int type = getItemViewType(i);
        if (type == 5 || type == THREAD) {
            String said = getItem(i).optString("id");
            return said.equals("failed") || said.equals("more");
        }
        return type != 2 && type != BESIDE;
    }

    /** The lines; with one row to each, its rows. */
    @Override public int getCount() {
        return lines;
    }

    /** The line's first row. */
    @Override public JSONObject getItem(int i) {
        return row(starts[i]);
    }

    @Override public long getItemId(int i) {
        return i;
    }

    @Override public View getView(int i, View row, ViewGroup list) {
        int type = getItemViewType(i);
        if (type == BESIDE) return videosBeside(i, (LinearLayout) row, list);
        int[] layouts = {R.layout.video, R.layout.channel, R.layout.day, R.layout.chapter, R.layout.comment, R.layout.said, R.layout.thread};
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
        if (type == 5 || type == THREAD) {
            String said = video.optString("id");
            ((TextView) row).setText(said.equals("loading") ? R.string.loading : said.equals("none") ? R.string.nothing
                    : said.equals("more") ? R.string.more_replies : R.string.failed);
            if (type == THREAD) ((TextView) row).setTextColor(list.getContext().getColor(isEnabled(i) ? R.color.accent : R.color.soft));
            return row;
        }
        if (type == 2) {
            TextView all = row.findViewById(R.id.all);
            write(all, video.optString("about"));
            // "pause all" beside the downloads coming, a total beside those here, else "forget all".
            String day = video.optString("id");
            all.setOnClickListener(v -> {
                if (unhurried.tap()) Brain.it.tell(day.equals("coming") ? "pause_all" : "forget_all");
            });
            // The total is only read.
            boolean total = day.equals("kept");
            all.setClickable(!total);
            all.setTextColor(list.getContext().getColor(total ? R.color.soft : R.color.accent));
            return row;
        }
        fill(row, video, i);
        return row;
    }

    static void recycle(View row) {
        if (row instanceof LinearLayout line && line.getTag() instanceof String) {
            for (int i = 0; i < line.getChildCount(); i++) Pictures.recycle(line.getChildAt(i).findViewById(R.id.image));
        } else Pictures.recycle(row.findViewById(R.id.image));
    }

    private View videosBeside(int i, LinearLayout line, ViewGroup list) {
        // One made for another layout holds other cells.
        if (line == null || !layout.equals(line.getTag()) || line.getChildCount() != across) {
            line = new LinearLayout(list.getContext());
            line.setTag(layout);
            line.setBaselineAligned(false);
            float dp = list.getResources().getDisplayMetrics().density;
            int edge = Math.round((layout.equals("grid") ? 14 : layout.equals("cards") ? 10 : 0) * dp);
            line.setPadding(edge, 0, edge, 0);
            int cell = layout.equals("grid") ? R.layout.cell : layout.equals("cards") ? R.layout.card : R.layout.video;
            for (int k = 0; k < across; k++) {
                View one = LayoutInflater.from(list.getContext()).inflate(cell, line, false);
                one.setForeground(list.getContext().getDrawable(R.drawable.pressed));
                line.addView(one, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
        }
        for (int k = 0; k < across; k++) {
            View cell = line.getChildAt(k);
            int at = starts[i] + k;
            cell.setVisibility(at < starts[i + 1] ? View.VISIBLE : View.INVISIBLE);
            if (at >= starts[i + 1]) {
                Pictures.release(cell.findViewById(R.id.image));
                continue;
            }
            JSONObject video = row(at);
            ((TextView) cell.findViewById(R.id.title)).setText(video.optString("title"));
            fill(cell, video, at);
            cell.setOnClickListener(v -> tap.accept(video));
            cell.setOnLongClickListener(v -> hold.test(video));
        }
        return line;
    }

    /** A video's, channel's or playlist's row, or a video's cell; {@code i} is its row. */
    private void fill(View view, JSONObject video, int i) {
        String channel = video.optString("channel"), about = video.optString("about");
        TextView by = view.findViewById(R.id.channel);
        // A card has one line for both.
        if (by != null) write(by, channel);
        else if (!channel.isEmpty()) about = about.isEmpty() ? channel : channel + " · " + about;
        TextView line = view.findViewById(R.id.about);
        // Why a download failed is read to its end.
        if (view instanceof Row) line.setMaxLines(video.optString("kind").equals("halted") ? Integer.MAX_VALUE : 1);
        write(line, about);
        ImageView image = view.findViewById(R.id.image);
        String large = video.optString("large"), small = video.optString("image"), kind = video.optString("kind");
        if (kind.equals("file")) Pictures.repin(small);
        Pictures.show(image, large.isEmpty() ? small : large, small);
        view.setActivated(video.optBoolean("mark"));
        // So a screen reader says it.
        view.setSelected(video.optBoolean("mark"));
        // One that left the list while a row was dragged may still stand aside.
        view.setTranslationY(0);
        view.setAlpha(1);
        if (image instanceof Thumbnail picture) picture.seen(video.optInt("seen"));
        if (view instanceof Row row) {
            boolean drag = video.optBoolean("drag"), playlist = kind.equals("playlist") || kind.equals("mine");
            row.findViewById(R.id.handle).setVisibility(drag ? View.VISIBLE : View.GONE);
            row.moves(drag && i > 0 ? () -> drop(i, i - 1) : null, drag && i < all.length() - 1 ? () -> drop(i, i + 1) : null);
            View stack = row.findViewById(R.id.stack);
            stack.setBackgroundResource(playlist ? R.drawable.stack : 0);
            stack.setPadding(0, playlist ? Math.round(4 * row.getResources().getDisplayMetrics().density) : 0, 0, 0);
        }
        if (view instanceof Row) Hand.side(view.findViewById(R.id.handle));
        if (view.findViewById(R.id.forget) != null) button(view, kind, video.optString("id"), video.optString("title"), video.optInt("seen"));
    }

    /** At the row's end by the hand: forgetting one watched, pausing one coming or going on with it. */
    private static void button(View row, String kind, String id, String title, int done) {
        ImageButton button = row.findViewById(R.id.forget);
        Hand.side(button);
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
        Linked.web(words);
        text.setMaxLines(comment.optBoolean("whole") ? Integer.MAX_VALUE : 6);
        text.setText(words);
        TextView about = row.findViewById(R.id.about), replies = row.findViewById(R.id.replies);
        write(replies, comment.optString("replies"));
        write(about, comment.optString("about"));
        // The replies stand by this line, though it says nothing.
        if (replies.getVisibility() == View.VISIBLE) about.setVisibility(View.VISIBLE);
        replies.setStateDescription(row.getContext().getString(comment.optBoolean("open") ? R.string.expanded : R.string.collapsed));
        // A reply stands further in, a line at its side.
        boolean reply = !comment.optString("under").isEmpty();
        row.setBackgroundResource(reply ? R.drawable.thread : 0);
        int side = Math.round(24 * row.getResources().getDisplayMetrics().density);
        row.setPaddingRelative(reply ? 2 * side : side, row.getPaddingTop(), side, row.getPaddingBottom());
        String id = comment.optString("id");
        replies.setOnClickListener(v -> Brain.it.tell("replies", id));
    }

    /** A line with nothing to say takes no room. */
    private static void write(TextView line, String words) {
        line.setText(words);
        line.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
