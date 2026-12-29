package app.bloodypipe;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * The top of a channel's page or a playlist's, which scrolls away with its list: who it is, following or keeping it,
 * and what can be done with a playlist.
 */
final class Head {
    /** The list's header; it takes no room on other pages. */
    final View view;
    private final View body, doing;
    private final TabRow words;
    /** The field for a playlist's new name. */
    private final Naming renaming;
    private final TextView subscribe;
    /** Whether it is a playlist's. */
    private boolean playlist;
    /** For the words over a playlist. */
    private final Unhurried unhurried = new Unhurried();

    Head(ListView list) {
        Context context = list.getContext();
        view = LayoutInflater.from(context).inflate(R.layout.head, list, false);
        body = view.findViewById(R.id.body);
        subscribe = view.findViewById(R.id.subscribe);
        subscribe.setOnClickListener(v -> Brain.it.tell(playlist ? "keep" : "subscribe"));
        doing = view.findViewById(R.id.doing);
        words = view.findViewById(R.id.deeds);
        words.set(R.style.Word_Small, (i, word, on) -> {
            if (unhurried.tap()) Brain.it.tell("does", Integer.toString(i));
        });
        renaming = new Naming(view.findViewById(R.id.name), view.findViewById(R.id.renaming));
    }

    /** Shows Blood's head of the page; null on a page without one. */
    void show(JSONObject head) {
        ImageView face = view.findViewById(R.id.face);
        body.setVisibility(head == null ? View.GONE : View.VISIBLE);
        if (head == null) {
            Pictures.release(face);
            return;
        }
        ((TextView) view.findViewById(R.id.name)).setText(head.optString("name"));
        TextView subscribers = view.findViewById(R.id.subscribers);
        subscribers.setText(head.optString("about"));
        subscribers.setVisibility(subscribers.length() > 0 ? View.VISIBLE : View.GONE);
        playlist = head.optJSONArray("words").length() > 0;
        face.setVisibility(playlist ? View.GONE : View.VISIBLE);
        if (playlist) Pictures.release(face);
        else Pictures.show(face, head.optString("image"));
        TextView owner = view.findViewById(R.id.owner);
        owner.setText(head.optString("channel"));
        owner.setVisibility(owner.length() > 0 ? View.VISIBLE : View.GONE);
        subscribe.setVisibility(playlist && head.isNull("keep") ? View.GONE : View.VISIBLE);
        if (playlist) subscribe.setText(head.optBoolean("keep") ? R.string.kept : R.string.keep);
        else subscribe.setText(head.optBoolean("followed") ? R.string.subscribed : R.string.subscribe);
        doing.setVisibility(playlist ? View.VISIBLE : View.GONE);
        words.show(head.optJSONArray("words"));
    }

    /** The field for the playlist's new name; null closes it. */
    void name(String name) {
        renaming.show(playlist ? name : null);
    }

    boolean isList() {
        return isShown() && playlist;
    }

    boolean isShown() {
        return body.getVisibility() == View.VISIBLE;
    }
}
