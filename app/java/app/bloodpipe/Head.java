package app.bloodpipe;

import android.content.Context;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * The top of a channel's page or a playlist's, which scrolls away with its list: who it is, following or keeping it,
 * and a channel's groups or what can be done with a playlist.
 */
final class Head {
    /** The list's header; it takes no room on other pages. */
    final View view;
    private final View body, grouping, doing;
    private final TabRow groups, words;
    /** The fields for a new group's name and for a playlist's new one. */
    private final Naming grouped, renaming;
    private final TextView subscribe;
    /** Whether it is a playlist's. */
    private boolean playlist;
    /** When a word over a playlist was tapped last. */
    private long tapped;

    Head(ListView list) {
        Context context = list.getContext();
        view = LayoutInflater.from(context).inflate(R.layout.head, list, false);
        body = view.findViewById(R.id.body);
        grouping = view.findViewById(R.id.grouping);
        groups = view.findViewById(R.id.groups);
        groups.set(R.style.Word_Small, (i, word, in) -> Brain.it.tell("group", word));
        subscribe = view.findViewById(R.id.subscribe);
        subscribe.setOnClickListener(v -> Brain.it.tell(playlist ? "keep" : "subscribe"));
        doing = view.findViewById(R.id.doing);
        words = view.findViewById(R.id.deeds);
        words.set(R.style.Word_Small, (i, word, on) -> {
            long now = SystemClock.uptimeMillis();
            // Nobody has read "delete?" after a double tap.
            if (now - tapped > ViewConfiguration.getDoubleTapTimeout()) Brain.it.tell("does", Integer.toString(i));
            tapped = now;
        });
        renaming = new Naming(view.findViewById(R.id.name), view.findViewById(R.id.renaming), "named");
        View add = view.findViewById(R.id.add);
        add.setOnClickListener(v -> Brain.it.tell("new_group"));
        grouped = new Naming(add, view.findViewById(R.id.naming), "join");
    }

    /** Shows Blood's head of the page; null on a page without one. */
    void show(JSONObject head) {
        body.setVisibility(head == null ? View.GONE : View.VISIBLE);
        if (head == null) return;
        ((TextView) view.findViewById(R.id.name)).setText(head.optString("name"));
        TextView subscribers = view.findViewById(R.id.subscribers);
        subscribers.setText(head.optString("about"));
        subscribers.setVisibility(subscribers.length() > 0 ? View.VISIBLE : View.GONE);
        playlist = head.optJSONArray("words").length() > 0;
        ImageView face = view.findViewById(R.id.face);
        face.setVisibility(playlist ? View.GONE : View.VISIBLE);
        Pictures.show(face, head.optString("image"));
        TextView owner = view.findViewById(R.id.owner);
        owner.setText(head.optString("channel"));
        owner.setVisibility(owner.length() > 0 ? View.VISIBLE : View.GONE);
        boolean followed = head.optBoolean("followed");
        subscribe.setVisibility(playlist && head.isNull("keep") ? View.GONE : View.VISIBLE);
        if (playlist) subscribe.setText(head.optBoolean("keep") ? R.string.kept : R.string.keep);
        else subscribe.setText(followed ? R.string.subscribed : R.string.subscribe);
        grouping.setVisibility(followed ? View.VISIBLE : View.GONE);
        groups.show(head.optJSONArray("groups"));
        doing.setVisibility(playlist ? View.VISIBLE : View.GONE);
        words.show(head.optJSONArray("words"));
    }

    /** The field for a name, a new group's or the playlist's own; null closes it. */
    void name(String name) {
        renaming.show(playlist ? name : null);
        grouped.show(playlist ? null : name);
    }

    boolean isList() {
        return isShown() && playlist;
    }

    boolean isShown() {
        return body.getVisibility() == View.VISIBLE;
    }
}
