package app.bloodypipe;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.util.Rational;
import android.view.OrientationEventListener;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The search page: one word on still water, which sinks to the thumb when there are results to read. Channels, lists,
 * the feed, the history and the playlists are shown in the same list, with their words at the foot, or in the history's
 * place the same field, to filter it. While a video is held the foot says what can be done with it. A video tapped opens {@link VideoPage} over it.
 */
public final class MainActivity extends Activity implements Brain.Screen, VideoPage.Host {
    private final Videos videos = new Videos();
    private final Words words = new Words();
    private float dp;
    private View root, clear, leave, foot, settings;
    private Water water;
    private Surface surface;
    private Question question;
    /** Whether a new installation was not told the hand yet: until then its still page is only that question. */
    private boolean unchosen;
    private TabRow tabs;
    private Head head;
    private DragList results;
    private ListView wordList;
    private Picker picker;
    /** Whether a video is held, a field for a name is open, and "new playlist" stands at the foot. */
    private boolean held, naming, adding;
    /** For the words of a held video. */
    private final Unhurried unhurried = new Unhurried();
    /** Whether the settings are open. */
    private boolean setting;
    private EditText field;
    private VideoPage page;
    private Strip strip;
    private Sink sink;
    /** Whether it was left, and whether the popup just was: closing the popup does both. */
    private boolean stopped, unpopped;
    /** Waits, after fullscreen was left by hand, for the phone to be held upright: then turning it counts again. */
    private OrientationEventListener upright;
    private TextView message;
    /** The search shown, null before the first frame. */
    private String query;
    /** Whether Blood remembers searches: where not, Android writes none down over the app's end. */
    private boolean searches = true;
    /** What was typed then: kept while the app lives, for a screen drawn anew. */
    private static String unsaved;
    /** Whether fullscreen was asked for, not only come of turning the phone, which turning back undoes. */
    private boolean asked;
    private String state = "";
    /** How long the list was when more was asked for: once for each length. */
    private int askedAt;
    private int left, top, right, bottom;
    private boolean hadKeyboard;
    private final Runnable stopTyping = () -> {
        putKeyboardAway();
        if (naming) Brain.it.tell("unname");
    };
    /** Whether a page lies over the search. */
    private boolean over;
    private boolean feedDays;
    private final BroadcastReceiver clockChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (feedDays) Brain.it.tell("shown");
        }
    };
    /** What the history is filtered by; null on every other page. */
    private String find;
    /** Whether "forget all" waits to be tapped again. */
    private boolean asking;
    /** The list shown, as Blood counts them, and where each one left was scrolled to, on a screen drawn anew too. */
    private long shown;
    private static final Map<Long, int[]> places = new HashMap<>();
    /** The line under the finger. */
    private String touched;
    /** Where the search stands: 0 in the middle of the water, 1 at the bottom. */
    private float down, sinksTo;
    private ValueAnimator sinking;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(Look.of(base));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        dp = getResources().getDisplayMetrics().density;
        Brain.it.start(this);
        root = findViewById(R.id.root);
        water = findViewById(R.id.water);
        surface = findViewById(R.id.surface);
        question = findViewById(R.id.question);
        results = findViewById(R.id.results);
        wordList = findViewById(R.id.words);
        field = findViewById(R.id.field);
        clear = findViewById(R.id.clear);
        leave = findViewById(R.id.leave);
        leave.setOnClickListener(v -> onBackPressed());
        message = findViewById(R.id.message);
        page = findViewById(R.id.page);
        page.set(this);
        strip = findViewById(R.id.strip);
        sink = new Sink(page, strip, () -> held, this::covered);
        strip.set(sink);
        // They outlive a change of look.
        writeBars();
        picker = new Picker(root);
        foot = findViewById(R.id.foot);
        settings = findViewById(R.id.settings);
        settings.setOnClickListener(v -> Brain.it.tell("settings"));
        question.set(water, surface, field, findViewById(R.id.settings), left -> Brain.it.tell("hand", left ? "left" : "right"), () -> arrange(false));
        handed();
        tabs = findViewById(R.id.tabs);
        tabs.set(R.style.Word, (i, word, open) -> {
            if (held && !unhurried.tap()) return;
            // The open one again: back to the top, where what is new will show.
            if (open) results.setSelection(0);
            Brain.it.tell("tab", Integer.toString(i));
        });

        head = new Head(results);
        results.addHeaderView(head.view, null, false);
        // For the field in the header.
        results.setItemsCanFocus(true);
        results.setAdapter(videos);
        results.setRecyclerListener(Videos::recycle);
        results.drags(videos);
        videos.tap = video -> {
            stopTyping.run();
            Brain.it.tell("play", video.optString("id"));
        };
        videos.hold = video -> {
            stopTyping.run();
            return Videos.hold(video);
        };
        results.setOnItemLongClickListener((list, row, i, id) -> videos.hold.test((JSONObject) list.getItemAtPosition(i)));
        results.setOnItemClickListener((list, row, i, id) -> videos.tap.accept((JSONObject) list.getItemAtPosition(i)));
        results.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView list, int now) {
                if (now == SCROLL_STATE_IDLE) return;
                stopTyping.run();
                if (asking || held) Brain.it.tell("scrolled");
                // The rest of the list did not come: a new scroll asks again.
                if (state.equals("failed")) Brain.it.tell("retry");
            }

            @Override public void onScroll(AbsListView list, int first, int shown, int total) {
                // The header counts too, on an empty list as well.
                if (videos.getCount() == 0 || videos.rows() == askedAt || first + shown < total - 6 || !state.equals("ready")) return;
                askedAt = videos.rows();
                Brain.it.tell("more");
            }
        });
        wordList.setAdapter(words);
        // The line meant is the one touched: others may take its place before the finger is up.
        wordList.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                int i = wordList.pointToPosition(Math.round(e.getX()), Math.round(e.getY()));
                touched = i < 0 ? null : words.getItem(i);
            }
            return false;
        });
        wordList.setOnItemClickListener((list, row, i, id) -> {
            search(touched == null ? words.getItem(i) : touched);
            touched = null;
        });
        // On the empty page all the water is the search field.
        water.setOnClickListener(v -> {
            if (!asks() && !over && query != null && query.isEmpty()) type();
        });
        water.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        message.setOnClickListener(v -> Brain.it.tell("retry"));
        clear.setOnClickListener(v -> {
            if (field.hasFocus()) field.setText("");
            else if (find != null) Brain.it.tell("typing");
            else search("");
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                place();
                if (field.hasFocus()) Brain.it.tell("typing", s.toString());
            }
        });
        field.setOnFocusChangeListener((v, typing) -> {
            if (typing) Brain.it.tell("typing", field.getText().toString());
            // Left without searching, it says again what is shown.
            else field.setText(said());
            arrange(true);
        });
        field.setOnEditorActionListener((v, action, key) -> {
            // The history is filtered already.
            if (find != null) putKeyboardAway();
            else search(field.getText().toString().trim());
            return true;
        });
        ((View) root.getParent()).setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            // The keyboard too: a new playlist is named at its foot.
            page.setEdge(bars);
            // The keyboard was put away: so is the typing. Turning the phone hides it too, but only for a moment.
            boolean keyboard = insets.isVisible(WindowInsets.Type.ime());
            if (keyboard) root.removeCallbacks(stopTyping);
            else if (hadKeyboard) root.postDelayed(stopTyping, 300);
            hadKeyboard = keyboard;
            top = bars.top;
            bottom = bars.bottom;
            // The water runs under the camera's cutout; what is read or tapped does not.
            int above = top + Math.round(4 * dp);
            boolean moved = above != results.getPaddingTop();
            results.setPadding(results.getPaddingLeft(), above, results.getPaddingRight(), results.getPaddingBottom());
            // A list at its start stays there; it counts with the new space only once laid out.
            if (moved) results.post(() -> {
                if (results.getFirstVisiblePosition() == 0) results.setSelection(0);
            });
            clear.setTranslationX(Hand.left ? bars.left : -bars.right);
            left = bars.left;
            right = bars.right;
            place();
            return WindowInsets.CONSUMED;
        });
        // The field too: it grows with its words, and stands by its middle.
        View.OnLayoutChangeListener resized = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) root.post(this::place);
        };
        root.addOnLayoutChangeListener(resized);
        field.addOnLayoutChangeListener(resized);
        foot.addOnLayoutChangeListener(resized);
        // Not before it has its new width: on taking that, the list goes back to the line it was at.
        results.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol && !page.isOpen()) results.post(this::reshape);
        });
        findViewById(R.id.new_playlist).addOnLayoutChangeListener(resized);
        strip.addOnLayoutChangeListener(resized);
        boolean fresh = Brain.it.isNew();
        String searched = saved == null ? "" : saved.getString("query", "");
        // Android ended the app while it was away: search again.
        if (saved != null && fresh) Brain.it.tell("restore", searched);
        // Started by its icon, with no search to come back to, sent or still typed: the app begins where it was asked to.
        boolean typing = saved != null && saved.getBoolean("typing");
        if (fresh && !typing && searched.isEmpty() && Intent.ACTION_MAIN.equals(getIntent().getAction())) Brain.it.tell("opens");
        // Swiped away and opened again, the process may be the same: it is a new start all the same.
        if (saved == null && Playback.player() == null) Playback.loud(1);
        // Before the link that started it, which joins the queue as any does.
        if (fresh) Brain.it.queued();
        if (saved == null) receive(getIntent());
    }

    @Override protected void onRestoreInstanceState(Bundle saved) {
        // A word being typed as Android ended the app: what is hidden does not take the focus back.
        boolean early = query == null;
        if (early) field.setVisibility(View.VISIBLE);
        super.onRestoreInstanceState(saved);
        if (unsaved != null) {
            field.setText(unsaved);
            if (field.hasFocus()) field.setSelection(field.length());
        }
        // Where nothing was written down, the field does not come back empty as one being typed in.
        if (early && field.length() == 0) root.requestFocus();
        if (early && !field.hasFocus()) field.setVisibility(View.INVISIBLE);
    }

    /** A video opened or shared from another app. */
    private void receive(Intent intent) {
        // Reopened from the recent apps, it brings its old link again.
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        // Shared text may be styled.
        CharSequence text = Intent.ACTION_SEND.equals(intent.getAction()) ? intent.getCharSequenceExtra(Intent.EXTRA_TEXT) : intent.getDataString();
        if (text == null) return;
        stopTyping.run();
        Brain.it.tell("link", text.toString());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }

    @Override public void start(Intent other) {
        try {
            startActivity(other);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.none, Toast.LENGTH_SHORT).show();
        }
    }

    @Override public void run(JSONObject errand) {
        Errands.run(this, errand);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request == Errands.FOLDER && result == RESULT_OK && data != null) Errands.chosen(this, data.getData());
    }

    @Override public void popup(float shape, Rect from) {
        // Android takes no shape wider or taller than 2.39 to 1.
        Rational within = new Rational(Math.round(Math.max(.42f, Math.min(2.38f, shape)) * 1000), 1000);
        enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(within).setSourceRectHint(from).build());
    }

    @Override public void onPictureInPictureModeChanged(boolean on, Configuration now) {
        super.onPictureInPictureModeChanged(on, now);
        page.setPopup(on);
        if (on) return;
        // Closed, the popup also leaves the screen, before this or after; made large, it comes to the front.
        if (stopped) Brain.it.tell("close");
        else unpopped = true;
    }

    @Override protected void onStart() {
        super.onStart();
        if (getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT) upright().enable();
        stopped = false;
        // A screen drawn anew in the popup is not told of it.
        page.setPopup(isInPictureInPictureMode());
        Playback.seen(true);
        Brain.it.watch(this);
        IntentFilter clock = new IntentFilter(Intent.ACTION_DATE_CHANGED);
        clock.addAction(Intent.ACTION_TIME_CHANGED);
        clock.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(clockChanged, clock, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(clockChanged, clock);
        // Another day may have begun.
        Brain.it.tell("shown");
    }

    /** Whether the app is in front to be seen and used: not in the popup. */
    private static boolean front;

    static boolean isFront() {
        return front;
    }

    @Override protected void onResume() {
        super.onResume();
        unpopped = false;
        front = true;
    }

    @Override protected void onPause() {
        front = false;
        super.onPause();
    }

    @Override protected void onStop() {
        unregisterReceiver(clockChanged);
        upright().disable();
        stopped = true;
        // The sound goes on; a new theme or language leaves the picture too only for a moment.
        if (!isChangingConfigurations()) {
            Playback.seen(false);
            page.unseen();
            if (unpopped) Brain.it.tell("close");
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        // Not before: a page unaware that its video was closed would ask a player that is gone.
        Brain.it.leave(this);
        sink.reset();
        page.detach();
        strip.detach();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        // What the history is filtered by would come back as a search; an empty field is nothing to come back to, unless
        // the screen is only drawn anew.
        if (find != null || field.length() == 0 && !isChangingConfigurations()) putKeyboardAway();
        field.setSaveEnabled(searches);
        unsaved = searches ? null : field.getText().toString();
        super.onSaveInstanceState(out);
        out.putString("query", searches ? query : "");
        out.putBoolean("typing", searches && field.hasFocus());
    }

    @Override public void show(JSONObject frame) throws JSONException {
        String look = frame.getString("look");
        // Drawn anew, in the look's colours.
        if (!look.equals(Look.now(this))) Look.change(this, look);
        String hand = frame.getString("hand");
        unchosen = hand.equals("ask");
        if (hand.equals("left") != Hand.left) {
            Hand.left = !Hand.left;
            handed();
        }
        String now = frame.getString("query"), filter = frame.isNull("find") ? null : frame.getString("find");
        state = frame.getString("state");
        over = frame.getBoolean("over");
        feedDays = frame.getBoolean("feed_days");
        asking = frame.getBoolean("asking");
        searches = frame.getBoolean("searches");
        held = frame.getBoolean("held");
        adding = frame.getBoolean("add");
        boolean keep = frame.getBoolean("download");
        setting = frame.getBoolean("setting");
        String name = frame.isNull("naming") ? null : frame.getString("naming");
        naming = name != null;
        JSONArray lines = frame.optJSONArray("lines");
        int depth = frame.getInt("depth");
        int count = frame.getJSONArray("videos").length();
        boolean started = true;
        if (!now.equals(query) || !Objects.equals(filter, find)) {
            started = query != null;
            query = now;
            find = filter;
            field.setHint(find == null ? R.string.search : R.string.search_history);
        }
        // A link that was pasted opened, and left the search as it was.
        if (!field.hasFocus() && !said().contentEquals(field.getText())) {
            field.setText(said());
            // One too long to fit shows its start.
            field.setSelection(0);
        }
        // Every new search passes through an empty list, one for the same words too.
        if (count == 0) askedAt = 0;
        boolean other = frame.getLong("page") != shown;
        JSONObject playing = frame.optJSONObject("playing");
        boolean small = playing != null && playing.optBoolean("small");
        list(frame.getLong("page"), frame.getString("lists"), playing != null && !small, frame.optJSONObject("head"), frame.getJSONArray("videos"));
        tabs.show(frame.getJSONArray("tabs"));
        if (other) tabs.post(tabs::seeOpen);
        if (words.set(frame.getJSONArray("words"), field.getText().toString())) toBest();
        boolean open = page.isOpen();
        // The small video made large comes up out of the strip, its last frame with it.
        boolean enlarged = playing != null && !small && strip.holds(playing.optLong("id"));
        Bitmap last = enlarged ? strip.frame() : null;
        // The new place takes the picture before the old one lets it go.
        if (small) strip.show(playing);
        page.show(small ? null : playing, lines, depth, name, adding, keep);
        if (!small) strip.show(null);
        // On the video's page it has its own.
        if (page.isOpen()) picker.show(null, 0, false, null, false);
        else picker.show(lines, depth, adding, name, keep);
        head.name(page.isOpen() || adding ? null : name);
        arrange(started);
        if (open != page.isOpen()) opened();
        // Closed, perhaps before the page it was asked for came.
        // Or a page sent up by a finger that a video by another number answered, which nothing would settle.
        if (playing == null || !open && page.isOpen() && !enlarged) sink.reset();
        else if (enlarged) {
            if (last != null) page.lastFrame(last);
            sink.rise();
        }
    }

    /** What is tapped most goes to the hand's side. */
    private void handed() {
        Hand.stand(settings, true, 0);
        Hand.stand(clear, true, 0);
        Hand.stand(leave, false, 0);
        clear.setTranslationX(Hand.left ? left : -right);
        strip.handed();
        videos.notifyDataSetChanged();
        words.notifyDataSetChanged();
    }

    /** Whether the still page is only the question, or still on its way from there. */
    private boolean asks() {
        return (unchosen || question.isGoing()) && !over && (query == null || query.isEmpty()) && !field.hasFocus();
    }

    /** How many videos stand side by side in the width there is. */
    private int across(String layout) {
        int wide = getResources().getConfiguration().screenWidthDp;
        return switch (layout) {
            case "rows" -> wide >= 600 ? 2 : 1;
            case "grid" -> Math.max(2, wide / 200);
            case "cards" -> Math.max(1, wide / 380);
            default -> 1;
        };
    }

    /** The width changed, as on turning: others may stand side by side now, and the video at the top stays there. */
    private void reshape() {
        int at = results.getFirstVisiblePosition(), across = across(videos.layout());
        View top = results.getChildAt(0);
        if (across == videos.across() || top == null) {
            videos.shape(videos.layout(), across);
            return;
        }
        // The header is the first position; above all rows it is -1.
        int row = at == 0 ? -1 : videos.first(at - 1), y = top.getTop() - results.getPaddingTop();
        results.callOff();
        videos.shape(videos.layout(), across);
        results.setSelectionFromTop(videos.line(row) + 1, y);
    }

    /** After a key of a real keyboard a list begins at the first it can select, which the header is not. */
    private void keyed() {
        if (!results.isInTouchMode()) results.post(() -> results.scrollListBy(-head.view.getHeight()));
    }

    /**
     * Fills the list. One left comes back where it was, and rows stay under the finger when others come above.
     *
     * @param covered whether the video page lies over it: then the lines stay as wide as they were, however the phone is
     *     turned, so that what was in sight is there on the way back
     */
    private void list(long next, String layout, boolean covered, JSONObject channel, JSONArray rows) {
        int at = results.getFirstVisiblePosition(), across = covered ? videos.across() : across(layout);
        boolean turned = next != shown, fresh = videos.getCount() == 0;
        // The rows in sight, and where each stands.
        String[] ids = new String[turned ? 0 : results.getChildCount()];
        int[] was = new int[ids.length];
        int[] ys = new int[Math.max(1, results.getChildCount())];
        for (int i = 0; i < results.getChildCount(); i++) {
            ys[i] = results.getChildAt(i).getTop() - results.getPaddingTop();
            // The header is the first position; the lines follow it.
            // Those not laid out anew since the last frame may stand past its end.
            if (turned || at + i == 0 || at + i > videos.getCount()) continue;
            was[i] = videos.first(at + i - 1);
            ids[i] = videos.getItem(at + i - 1).optString("id");
        }
        if (turned) {
            // By its row: lines may hold others by the time it is shown again.
            places.put(shown, new int[] {at == 0 ? -1 : videos.first(at - 1), ys[0]});
            shown = next;
            askedAt = 0;
            results.callOff();
        }
        head.show(channel);
        videos.shape(layout, across);
        videos.set(rows);
        if (turned) {
            int[] place = places.getOrDefault(next, new int[] {-1, 0});
            results.setSelectionFromTop(videos.line(place[0]) + 1, place[1]);
            if (place[0] < 0) keyed();
        } else if (fresh) {
            results.setSelectionFromTop(0, 0);
            keyed();
        } else if (at > 0) {
            for (int i = 0; i < ids.length; i++) {
                int row = videos.find(ids[i]);
                // Gone, or moved up as one just watched does: the row after it is held on to.
                if (row < 0 || row < was[i]) continue;
                int now = videos.line(row) + 1;
                if (now != at + i) results.setSelectionFromTop(now, ys[i]);
                break;
            }
        }
    }

    /** The video page came or went. */
    private void opened() {
        covered();
        if (page.isOpen()) turned(getResources().getConfiguration());
        else {
            upright().disable();
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }
    }

    /** More or less of the search is to be seen: covered, it rests, out of a screen reader's way too. */
    private void covered() {
        root.setVisibility(page.isOpen() && !sink.under() ? View.INVISIBLE : View.VISIBLE);
        writeBars();
        // The strip and what stands on it.
        place();
    }

    @Override public Sink sink() {
        return sink;
    }

    /** Android's own signs, dark on light water and light on all else. */
    private void writeBars() {
        boolean light = (!page.isOpen() || sink.past()) && getResources().getBoolean(R.bool.light);
        int both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(light ? both : 0, both);
    }

    @Override public void full(boolean on, boolean wide) {
        // A tablet is read either way up, and is left as it is held.
        boolean tablet = getResources().getConfiguration().smallestScreenWidthDp >= 600;
        asked = on;
        if (!on) setRequestedOrientation(tablet ? ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED : ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        else if (wide) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        // Held upright, the phone is free again to turn the video into fullscreen.
        if (!on && !tablet) upright().enable();
        else upright().disable();
        fill(on);
    }

    private void fill(boolean on) {
        // Left by any way, it is no longer asked for.
        if (!on) asked = false;
        page.setFull(on);
        Levels.full(getWindow(), on);
        WindowInsetsController bars = getWindow().getInsetsController();
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (on) bars.hide(WindowInsets.Type.systemBars());
        else bars.show(WindowInsets.Type.systemBars());
    }

    private OrientationEventListener upright() {
        if (upright == null) upright = new OrientationEventListener(this) {
            private long since;

            // What was seen before it was last left off says nothing of now.
            @Override public void enable() {
                since = 0;
                super.enable();
            }

            @Override public void onOrientationChanged(int degrees) {
                // Upright for a second first: Android takes a moment to see it too, and until then would turn back.
                // Only a changed angle is told, so a phone held still is found to have been upright once it turns again.
                long now = SystemClock.uptimeMillis();
                if (since != 0 && now - since >= 1000) {
                    since = 0;
                    disable();
                    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                } else if (degrees == ORIENTATION_UNKNOWN || degrees > 20 && degrees < 340) since = 0;
                else if (since == 0) since = now;
            }
        };
        return upright;
    }

    /** A phone turned on its side while a video plays shows it in fullscreen. */
    private void turned(Configuration now) {
        // The popup's own shape says nothing of how the phone is held.
        if (isInPictureInPictureMode()) return;
        if (now.orientation == Configuration.ORIENTATION_LANDSCAPE) fill(true);
        // A tall video asked for in fullscreen is free to be turned, and stays; a wide one the queue brought does not.
        else if (!(asked && page.tall()) && getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) fill(false);
        // Enlarged from the popup, a wide video may stand in a fullscreen that holds the phone upright.
        else if (page.isFull() && !page.tall() && getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT) full(true, true);
    }

    @Override public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        sink.reset();
        if (page.isOpen()) turned(now);
    }

    /** What the field says while it is not typed in. */
    private String said() {
        return find != null ? find : query;
    }

    /** Shows what belongs now: what to search for while typing, else what was found; the history stays while typed. */
    private void arrange(boolean slowly) {
        boolean typing = field.hasFocus() && find == null, searched = query != null && !query.isEmpty();
        int count = videos.getCount();
        boolean failed = count == 0 && state.equals("failed"), nothing = count == 0 && (searched || over) && state.equals("ready");
        // Invisible, not gone: a list never measured starts without its space at the top.
        results.setVisibility(!typing && (count > 0 || head.isShown()) ? View.VISIBLE : View.INVISIBLE);
        wordList.setVisibility(typing ? View.VISIBLE : View.INVISIBLE);
        // A held video's actions, "new playlist" or lines on a veil stand in its place.
        field.setVisibility(asks() || held || adding || setting || picker.isOpen() || over && find == null ? View.INVISIBLE : View.VISIBLE);
        message.setText(failed ? R.string.failed : find != null && find.isBlank() ? R.string.unwatched : R.string.nothing);
        // A playlist with nothing in it yet says so itself.
        message.setVisibility(!typing && (failed || nothing && !adding && !head.isList()) ? View.VISIBLE : View.GONE);
        message.setClickable(failed);
        sink(typing || searched || over ? 1 : 0, slowly && !over);
        place();
    }

    private void sink(float to, boolean slowly) {
        if (to == sinksTo) return;
        sinksTo = to;
        if (sinking != null) sinking.cancel();
        sinking = ValueAnimator.ofFloat(down, to).setDuration(slowly ? 500 : 0);
        sinking.setInterpolator(new DecelerateInterpolator(2));
        sinking.addUpdateListener(a -> {
            down = (float) a.getAnimatedValue();
            place();
        });
        sinking.start();
    }

    /** Puts the search where it stands now, above the keyboard, as large as its words allow. */
    private void place() {
        int height = root.getHeight(), room = field.getWidth();
        if (height == 0 || room == 0) return;
        // On a wide screen what is read stands in the middle, no wider than 600dp; videos side by side take it all.
        int spare = Math.max(0, (root.getWidth() - left - right - Math.round(600 * dp)) / 2);
        int side = videos.across() > 1 ? 0 : spare;
        strip.setPadding(left + spare, 0, right + spare, bottom);
        // The small video stands on the navigation bar, and what stood there stands on it, a little closer.
        boolean stripped = (strip.isOpen() || sink.under()) && !field.hasFocus() && !hadKeyboard && !picker.isOpen();
        strip.setVisibility(stripped ? View.VISIBLE : View.INVISIBLE);
        int under = stripped ? Math.max(bottom, strip.getHeight() - Math.round(16 * dp)) : bottom;
        // The list ends above what stands at its foot.
        int below = under + Math.round(120 * dp);
        if (results.getPaddingBottom() != below || results.getPaddingLeft() != left + side || results.getPaddingRight() != right + side) {
            results.setPadding(left + side, results.getPaddingTop(), right + side, below);
        }
        CharSequence words = field.length() > 0 ? field.getText() : field.getHint();
        float px = getResources().getDisplayMetrics().scaledDensity, small = 26 * px, large = 58 * px;
        TextPaint paint = new TextPaint(field.getPaint());
        paint.setTextSize(large);
        // Long words are written smaller, with a little room left for the caret; past the least size they scroll.
        float fits = Math.max(18 * px, large * .94f * room / Math.max(1, paint.measureText(words, 0, words.length())));
        small = Math.min(small, fits);
        large = Math.min(large, fits);
        float size = large + (small - large) * down;
        if (Math.abs(field.getTextSize() - size) > .5f) field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size);
        float middle = (height - under) * .42f, low = height - under - 56 * dp;
        float y = middle + (low - middle) * down;
        field.setTranslationY(y - field.getHeight() / 2f);
        clear.setTranslationY(y - clear.getHeight() / 2f);
        clear.setAlpha(down);
        clear.setVisibility(!held && !adding && !picker.isOpen() && (!over || find != null) && field.length() > 0 ? View.VISIBLE : View.GONE);
        // On the still page only, and at once: not when the search has risen back to its place.
        boolean asks = asks(), still = !asks && sinksTo == 0 && !over && query != null && query.isEmpty() && !field.hasFocus() && !held;
        settings.setTranslationY(low - settings.getHeight() / 2f);
        settings.setVisibility(still ? View.VISIBLE : View.INVISIBLE);
        // The sliders end where the settings' lines do. The words stand beside them; on a wide screen, in the middle.
        int in = Math.max(0, (root.getWidth() - left - right - Math.round((Choices.WIDEST + 48) * dp)) / 2);
        settings.setTranslationX(Hand.left ? left + in : -right - in);
        leave.setTranslationX(Hand.left ? -right : left);
        leave.setTranslationY(low - leave.getHeight() / 2f);
        leave.setVisibility(over && !field.hasFocus() && !hadKeyboard && !picker.isOpen() ? View.VISIBLE : View.INVISIBLE);
        int beside = Math.round(60 * dp);
        // Beside the way back the words stand in the middle too, while there is room.
        int free = root.getWidth() - left - right - beside - tabs.getWidth();
        int back = over || still && spare > 0 ? beside : 0, sign = still ? beside : over ? Math.max(0, Math.min(beside, free)) : 0;
        foot.setPadding(left + (Hand.left ? sign : back), 0, right + (Hand.left ? back : sign), 0);
        foot.setTranslationY(low - foot.getHeight() / 2f);
        foot.setVisibility(asks || field.hasFocus() || hadKeyboard || adding || setting || picker.isOpen() ? View.INVISIBLE : View.VISIBLE);
        picker.place(low, height, top);
        // The words end where the search begins, which grows with larger text.
        int end = height - Math.round(low - 30 * dp);
        if (wordList.getPaddingBottom() != end || wordList.getPaddingTop() != top || wordList.getPaddingLeft() != left + spare) {
            wordList.setPadding(left + spare, top, right + spare, end);
            // It counts with the new space only once laid out.
            wordList.post(this::toBest);
        }
        surface.setVisibility(query == null || asks && !question.isGoing() ? View.INVISIBLE : View.VISIBLE);
        question.show(asks && (!page.isOpen() || sink.under()), under);
        surface.set(field, down, top, held || over && find == null);
        water.set(down < 1 || (state.equals("loading") && videos.getCount() == 0 && !field.hasFocus()), middle + 32 * dp);
    }

    /** The best line is the last. */
    private void toBest() {
        wordList.setSelection(words.getCount() - 1);
    }

    private void type() {
        field.requestFocus();
        getSystemService(InputMethodManager.class).showSoftInput(field, 0);
    }

    private void putKeyboardAway() {
        if (!field.hasFocus()) return;
        root.requestFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
    }

    /** Searches; for nothing, goes back to the empty page. */
    private void search(String words) {
        putKeyboardAway();
        field.setText(words);
        Brain.it.tell("search", words);
    }

    @SuppressWarnings("deprecation") // The manifest keeps this one.
    @Override public void onBackPressed() {
        if (page.isOpen()) page.back();
        else if (held || naming || picker.isOpen()) Brain.it.tell("let_go");
        else if (field.hasFocus()) putKeyboardAway();
        else if (over) Brain.it.tell("back");
        else if (query == null || query.isEmpty()) super.onBackPressed();
        else search("");
    }
}
