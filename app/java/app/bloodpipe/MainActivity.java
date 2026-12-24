package app.bloodpipe;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextWatcher;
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

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The search page: one word on still water, which sinks to the thumb when there are results to read. A video tapped
 * opens {@link VideoPage} over it.
 */
public final class MainActivity extends Activity implements Brain.Screen, VideoPage.Host {
    private final Videos videos = new Videos();
    private final Words words = new Words();
    private float dp;
    private View root, clear;
    private Water water;
    private Surface surface;
    private ListView results, wordList;
    private EditText field;
    private VideoPage page;
    private TextView message;
    /** The search shown, null before the first frame. */
    private String query;
    private String state = "";
    /** How long the list was when more was asked for: once for each length. */
    private int askedAt;
    private int top, bottom;
    private boolean hadKeyboard;
    private final Runnable stopTyping = this::putKeyboardAway;
    /** The line under the finger. */
    private String touched;
    /** Where the search stands: 0 in the middle of the water, 1 at the bottom. */
    private float down, sinksTo;
    private ValueAnimator sinking;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(R.layout.main);
        dp = getResources().getDisplayMetrics().density;
        Brain.it.start(getFilesDir());
        root = findViewById(R.id.root);
        water = findViewById(R.id.water);
        surface = findViewById(R.id.surface);
        results = findViewById(R.id.results);
        wordList = findViewById(R.id.words);
        field = findViewById(R.id.field);
        clear = findViewById(R.id.clear);
        message = findViewById(R.id.message);
        page = findViewById(R.id.page);
        page.set(this);

        results.setAdapter(videos);
        results.setOnItemClickListener((list, row, i, id) -> {
            putKeyboardAway();
            Brain.it.tell("play", videos.getItem(i).optString("id"));
        });
        results.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView list, int now) {
                if (now == SCROLL_STATE_IDLE) return;
                putKeyboardAway();
                // The rest of the list did not come: a new scroll asks again.
                if (state.equals("failed")) Brain.it.tell("retry");
            }

            @Override public void onScroll(AbsListView list, int first, int shown, int total) {
                if (total == askedAt || first + shown < total - 6 || !state.equals("ready")) return;
                askedAt = total;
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
            if (query == null || query.isEmpty()) type();
        });
        water.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        message.setOnClickListener(v -> Brain.it.tell("retry"));
        clear.setOnClickListener(v -> {
            if (field.hasFocus()) field.setText("");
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
            else field.setText(query);
            arrange(true);
        });
        field.setOnEditorActionListener((v, action, key) -> {
            search(field.getText().toString().trim());
            return true;
        });
        ((View) root.getParent()).setOnApplyWindowInsetsListener((v, insets) -> {
            page.setEdge(insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()));
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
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
            results.setPadding(bars.left, above, bars.right, bottom + Math.round(120 * dp));
            // A list at its start stays there; it counts with the new space only once laid out.
            if (moved) results.post(() -> {
                if (results.getFirstVisiblePosition() == 0) results.setSelection(0);
            });
            clear.setTranslationX(-bars.right);
            place();
            return WindowInsets.CONSUMED;
        });
        // The field too: it grows with its words, and stands by its middle.
        View.OnLayoutChangeListener resized = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) root.post(this::place);
        };
        root.addOnLayoutChangeListener(resized);
        field.addOnLayoutChangeListener(resized);
        // Android ended the app while it was away: search again.
        if (saved != null && Brain.it.isNew()) Brain.it.tell("restore", saved.getString("query", ""));
        if (saved == null) receive(getIntent());
    }

    /** A video opened or shared from another app. */
    private void receive(Intent intent) {
        // Reopened from the recent apps, it brings its old link again.
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        // Shared text may be styled.
        CharSequence text = Intent.ACTION_SEND.equals(intent.getAction()) ? intent.getCharSequenceExtra(Intent.EXTRA_TEXT) : intent.getDataString();
        if (text == null) return;
        putKeyboardAway();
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

    @Override protected void onStart() {
        super.onStart();
        Brain.it.watch(this);
    }

    @Override protected void onStop() {
        Brain.it.leave(this);
        // Until sound can go on in the background, leaving the app pauses; a new theme or language does not.
        if (page.isOpen() && !isChangingConfigurations()) Playback.get(this).pause();
        super.onStop();
    }

    @Override protected void onDestroy() {
        page.detach();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("query", query);
    }

    @Override public void show(JSONObject frame) throws JSONException {
        String now = frame.getString("query");
        state = frame.getString("state");
        int count = frame.getJSONArray("videos").length();
        boolean started = true;
        if (!now.equals(query)) {
            if (!field.hasFocus()) {
                field.setText(now);
                // One too long to fit shows its start.
                field.setSelection(0);
            }
            started = query != null;
            query = now;
        }
        // Every new search passes through an empty list, one for the same words too.
        if (count == 0) askedAt = 0;
        boolean fresh = videos.getCount() == 0;
        videos.set(frame.getJSONArray("videos"));
        if (fresh) results.setSelectionFromTop(0, 0);
        if (words.set(frame.getJSONArray("words"), field.getText().toString())) toBest();
        arrange(started);
        boolean open = page.isOpen();
        page.show(frame.optJSONObject("playing"));
        if (open != page.isOpen()) opened();
    }

    /** The video page came or went: under it the search rests, out of a screen reader's way too. */
    private void opened() {
        root.setVisibility(page.isOpen() ? View.INVISIBLE : View.VISIBLE);
        boolean light = !page.isOpen() && getResources().getBoolean(R.bool.light);
        int both = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(light ? both : 0, both);
        if (page.isOpen()) turned(getResources().getConfiguration());
        else setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    @Override public void full(boolean on, boolean wide) {
        if (!on) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
        else if (wide) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        fill(on);
    }

    private void fill(boolean on) {
        page.setFull(on);
        WindowInsetsController bars = getWindow().getInsetsController();
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (on) bars.hide(WindowInsets.Type.systemBars());
        else bars.show(WindowInsets.Type.systemBars());
    }

    /** A phone turned on its side while a video plays shows it in fullscreen. */
    private void turned(Configuration now) {
        if (now.orientation == Configuration.ORIENTATION_LANDSCAPE) fill(true);
        else if (getRequestedOrientation() == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) fill(false);
    }

    @Override public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        if (page.isOpen()) turned(now);
    }

    /** Shows what belongs now: what to search for while typing, else what was found. */
    private void arrange(boolean slowly) {
        boolean typing = field.hasFocus(), searched = query != null && !query.isEmpty();
        int count = videos.getCount();
        boolean failed = count == 0 && state.equals("failed"), nothing = count == 0 && searched && state.equals("ready");
        // Invisible, not gone: a list never measured starts without its space at the top.
        results.setVisibility(!typing && count > 0 ? View.VISIBLE : View.INVISIBLE);
        wordList.setVisibility(typing ? View.VISIBLE : View.INVISIBLE);
        message.setText(failed ? R.string.failed : R.string.nothing);
        message.setVisibility(!typing && (failed || nothing) ? View.VISIBLE : View.GONE);
        message.setClickable(failed);
        sink(typing || searched ? 1 : 0, slowly);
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
        float middle = (height - bottom) * .42f, foot = height - bottom - 56 * dp;
        float y = middle + (foot - middle) * down;
        field.setTranslationY(y - field.getHeight() / 2f);
        clear.setTranslationY(y - clear.getHeight() / 2f);
        clear.setAlpha(down);
        clear.setVisibility(field.length() > 0 ? View.VISIBLE : View.GONE);
        // The words end where the search begins, which grows with larger text.
        int end = height - Math.round(foot - 30 * dp);
        if (wordList.getPaddingBottom() != end || wordList.getPaddingTop() != top) {
            wordList.setPadding(0, top, 0, end);
            // It counts with the new space only once laid out.
            wordList.post(this::toBest);
        }
        surface.set(field, down, top);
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
        else if (field.hasFocus()) putKeyboardAway();
        else if (query == null || query.isEmpty()) super.onBackPressed();
        else search("");
    }
}
