package app.bloodypipe;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.net.Uri;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityManager;
import android.widget.AbsListView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.CueGroup;

import org.json.JSONArray;
import org.json.JSONObject;

/** A video on night water: the picture above, what moves it near the thumb. In fullscreen the picture is everything. */
final class VideoPage extends ViewGroup implements Player.Listener {
    interface Host {
        /** @param wide whether the picture is wider than high */
        void full(boolean on, boolean wide);

        /** Into Android's popup, shaped as the picture standing at {@code from}. */
        void popup(float shape, Rect from);

        void start(Intent other);

        /** The way of this page down into the strip and back. */
        Sink sink();

        Window getWindow();
    }

    private static final int JUMP = 10;
    /** How long the controls stay in fullscreen. */
    private static final int SHOWN_MS = 3000;
    /** The same once a video starts or goes on. */
    private static final int STARTED_MS = 600;
    /** A stop to load shorter than this shows no controls: a jump is over before. */
    private static final int STALL_MS = 1000;
    /** How much is left of the arrow when it was not used for a moment. */
    private static final float FAINT = .8f;
    /** Past this, "previous" has the start to go back to; Blood counts the same five seconds. */
    private static final int BEGUN_MS = 6000;

    private final float dp = getResources().getDisplayMetrics().density;
    private final Paint water = new Paint();
    private final SurfaceView picture;
    private final ImageView still;
    private final Jump jump;
    /** Darkens the picture a little in fullscreen while the controls show. */
    private final View shade;
    private final TextView name, why, at, length;
    /** What it is about, scrolling between the channel and the controls. */
    private final ScrollView details;
    /** The channel, under the name. */
    private final View byline;
    /** The words above the time line, and what the open one lists where the details are. */
    private final TabRow words;
    private final DragList list;
    private final Videos rows = new Videos();
    /** Over the queue's rows: "2 of 4", "shuffle" and "repeat". */
    private final View queueHead, newPlaylist;
    private final TabRow queueWords;
    private final Naming naming;
    private final ImageButton previous, next;
    /** Whether there is a queue, one in it before this video, and whether playlists' lines stand as the choices. */
    private boolean queued, behind, picking, typing;
    /** Whether "new playlist" stands under those lines. */
    private boolean adding;
    private String word = "";
    private boolean wordy;
    /** What can be done with the video, under the words; and the arrow that opens and closes both. */
    private final ViewGroup tools;
    private final Drawer drawer;
    private final View sheet;
    private final ImageButton fold;
    private boolean unfolded;
    /** What was last asked of the menu, or said of it by Blood: a second tap may come before the answer to the first. */
    private boolean wanted;
    private final Runnable faint;
    /** How long the comments were when more was asked for: once for each length. */
    private int askedAt;
    /** Whether the list was scrolled by hand for this video: before that its comments stand at their start. */
    private boolean scrolled;
    private final Line line;
    /** The lines at the end of what the channel wrote. */
    private final LinearLayout facts;
    /** The name of the chapter now playing, under the time line. */
    private final TextView chapter;
    private JSONArray chapters = new JSONArray();
    private final ImageButton back, pause, choose, full;
    private final View popup;
    private final boolean popups;
    private final Choices choices;
    private final Captions captions;
    /** Darkens the side the choices stand on in fullscreen. */
    private final View dim;
    /** How the choices and the playlists' lines come and go. */
    private final Motion menu;
    private final PlayPause sign;
    private final GestureDetector taps;
    private Slide slide;
    private final Runnable tick = this::time;
    private final Runnable sink = () -> reveal(false);
    private final Runnable stalled = () -> reveal(true);
    private Host host;
    private Insets edge = Insets.NONE;
    private String link = "";
    /** The video's own, empty until it is known; a share never takes "Loading…" for it. */
    private String title = "";
    /** Which opening of a video this shows; 0 while closed. */
    private long id;
    private boolean isFull, isPopup, dragging, choosing, revealed = true;
    /** The next time it plays it was begun, and has not just caught up after a jump. */
    private boolean starting;
    private float shape = 16 / 9f;
    /** Whether this video's shape is still to be heard. */
    private boolean unsized;

    public VideoPage(Context context, AttributeSet attributes) {
        super(night(context), attributes);
        setWillNotDraw(false);
        // For a screen reader or a keyboard; a finger's taps go to `taps`.
        setOnClickListener(v -> {
            if (isFull) reveal(!revealed);
        });
        setContentDescription(context.getString(R.string.video));
        LayoutInflater.from(getContext()).inflate(R.layout.page, this);
        picture = findViewById(R.id.picture);
        still = findViewById(R.id.still);
        jump = findViewById(R.id.jump);
        shade = findViewById(R.id.shade);
        name = findViewById(R.id.name);
        details = findViewById(R.id.details);
        byline = findViewById(R.id.byline);
        why = findViewById(R.id.why);
        line = findViewById(R.id.line);
        facts = findViewById(R.id.facts);
        chapter = findViewById(R.id.chapter);
        chapter.setOnClickListener(v -> Brain.it.tell("chapters"));
        at = findViewById(R.id.at);
        length = findViewById(R.id.length);
        back = findViewById(R.id.back);
        pause = findViewById(R.id.pause);
        sign = new PlayPause(pause, false);
        full = findViewById(R.id.full);
        choose = findViewById(R.id.choose);
        choices = findViewById(R.id.choices);
        captions = findViewById(R.id.captions);
        dim = findViewById(R.id.side);
        popup = findViewById(R.id.popup);
        popups = context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        popup.setOnClickListener(v -> {
            Rect from = new Rect();
            picture.getGlobalVisibleRect(from);
            closeMenu();
            host.popup(shape, from);
        });

        fold = findViewById(R.id.fold);
        fold.setOnClickListener(v -> unfold(!wanted));
        fold.setOnTouchListener(new Aside(line));
        Spot.behind(fold);
        faint = () -> fold.animate().alpha(FAINT).setDuration(600);
        tools = findViewById(R.id.tools);
        for (int i = 0; i < tools.getChildCount(); i++) {
            TextView tool = (TextView) tools.getChildAt(i);
            // Five in a row: with very large letters their names would not fit.
            tool.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(tool.getTextSize(), px(17)));
        }
        drawer = findViewById(R.id.drawer);
        sheet = findViewById(R.id.sheet);
        // What it covers is not tapped through it.
        sheet.setOnClickListener(v -> {
            Brain.it.tell("let_go");
            closeMenu();
        });
        words = findViewById(R.id.page_tabs);
        words.set(R.style.Word_Small, (i, text, open) -> Brain.it.tell("read", Integer.toString(i)));
        list = findViewById(R.id.page_list);
        list.setAdapter(rows);
        list.setRecyclerListener(Videos::recycle);
        list.drags(rows);
        list.setOnItemClickListener((l, row, i, id) -> {
            JSONObject item = rows.getItem(i);
            // A chapter is only a place in what plays.
            if (item.optString("kind").equals("chapter")) Playback.player().seekTo(item.optLong("id") * 1000);
            else if (item.optString("kind").equals("thread")) Brain.it.tell("more_replies", item.optString("under"));
            else Brain.it.tell("take", item.optString("id"));
        });
        list.setOnItemLongClickListener((l, row, i, id) -> Videos.hold(rows.getItem(i)));
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView l, int now) {
                scrolled |= now != SCROLL_STATE_IDLE;
                // A held video is let go.
                if (now == SCROLL_STATE_TOUCH_SCROLL) Brain.it.tell("scrolled");
            }

            @Override public void onScroll(AbsListView l, int first, int shown, int total) {
                if (!word.equals("comments") || total == askedAt || first + shown < total - 6) return;
                askedAt = total;
                Brain.it.tell("read_on");
            }
        });
        queueHead = findViewById(R.id.queue_head);
        queueWords = findViewById(R.id.queue_words);
        queueWords.set(R.style.Word_Small, (i, text, on) -> Brain.it.tell("order", Integer.toString(i)));
        newPlaylist = findViewById(R.id.new_playlist);
        naming = Naming.playlist(newPlaylist);
        menu = new Motion(choices, dim, (ViewGroup) newPlaylist, details, byline, list, queueHead);
        previous = findViewById(R.id.previous);
        next = findViewById(R.id.next);
        previous.setOnClickListener(v -> {
            Playback.previous();
            reveal(true);
        });
        next.setOnClickListener(v -> {
            Brain.it.tell("next");
            reveal(true);
        });
        findViewById(R.id.plus).setOnClickListener(v -> Brain.it.tell("add"));

        back.setOnClickListener(v -> back());
        choose.setOnClickListener(v -> Brain.it.tell("choices"));
        choices.phone = () -> host.start(new Intent(Settings.ACTION_CAPTIONING_SETTINGS));
        findViewById(R.id.share).setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                    .putExtra(Intent.EXTRA_SUBJECT, title);
            // Not back to this app.
            host.start(Intent.createChooser(send, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                    new ComponentName[] {new ComponentName(context, MainActivity.class)}));
            closeMenu();
        });
        // The browser itself: a plain address could come back to this app.
        findViewById(R.id.browser).setOnClickListener(v -> {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE);
            // Who opens any address at all.
            view.setSelector(new Intent(Intent.ACTION_VIEW, Uri.parse("https:")).addCategory(Intent.CATEGORY_BROWSABLE));
            host.start(view);
            closeMenu();
        });
        full.setOnClickListener(v -> host.full(!isFull, shape > 1));
        for (View v : new View[] {byline, findViewById(R.id.visit)}) v.setOnClickListener(w -> Brain.it.tell("channel"));
        name.setOnClickListener(v -> {
            name.setMaxLines(name.getMaxLines() > 1 ? 1 : Integer.MAX_VALUE);
            reveal(true);
        });
        why.setOnClickListener(v -> Brain.it.tell("retry"));
        pause.setOnClickListener(v -> {
            Brain.it.tell("let_go");
            Playback.toggle();
            // In a call a tap may change only what it shows.
            time();
            // Once it plays, they follow that.
            if (!Playback.on(Playback.player())) reveal(true);
        });
        line.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int seconds, boolean byHand) {
                // A finger that held the line of the video before is no more than resting on it.
                if (!byHand || !dragging && bar.isPressed()) return;
                at.setText(clock(seconds));
                mark(seconds);
                // A screen reader or a keyboard moves it without dragging.
                if (!dragging) Playback.player().seekTo(seconds * 1000L);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
                removeCallbacks(sink);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (dragging) Playback.player().seekTo(bar.getProgress() * 1000L);
                dragging = false;
                reveal(true);
            }
        });
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                // Beside a held video, the playlists' lines or the menu.
                Brain.it.tell("let_go");
                if (!isFull) closeMenu();
                if (isFull) reveal(!revealed);
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (e.getX() > getWidth() * .6f) jump(JUMP);
                else if (e.getX() < getWidth() * .4f) jump(-JUMP);
                return true;
            }
        });
    }

    /** The page is always dark, and so are the rows of the lists when they stand on it. */
    private static Context night(Context context) {
        Configuration dark = new Configuration();
        dark.uiMode = context.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK | Configuration.UI_MODE_NIGHT_YES;
        // 0 leaves the phone's.
        dark.fontScale = 0;
        ContextThemeWrapper wrapped = new ContextThemeWrapper(context, R.style.App);
        wrapped.applyOverrideConfiguration(dark);
        return wrapped;
    }

    void set(Host host) {
        this.host = host;
        slide = new Slide(getContext(), new Gesture(this, host));
    }

    boolean isOpen() {
        return id != 0;
    }

    boolean isFull() {
        return isFull;
    }

    /** One not known yet counts: what was asked for stays while the next one loads. */
    boolean tall() {
        return unsized || shape <= 1;
    }

    /**
     * Shows what Blood says is playing; null closes the page. {@code lines} are the playlists to put a video in, or what
     * can be kept of it, null while neither is; {@code add} and {@code keep} say whether "new playlist" and "download"
     * stand under them, and {@code typed} is what the field for a new playlist holds, null while closed. {@code depth} is
     * how deep among the menu the lines or choices lie.
     */
    void show(JSONObject playing, JSONArray lines, int depth, String typed, boolean add, boolean keep) {
        if (playing == null) {
            close();
            return;
        }
        JSONObject video = playing.optJSONObject("video");
        boolean another = id != playing.optLong("id");
        if (another) {
            open(playing.optLong("id"), video.optString("image"));
        }
        link = playing.optString("link");
        // A link does not say its name before YouTube does.
        String called = video.optString("title");
        title = called;
        write(name, called.isEmpty() && playing.optString("state").equals("loading") ? getContext().getString(R.string.loading) : called);
        // Rows of the lists have these ids too.
        write(byline.findViewById(R.id.channel), video.optString("channel"));
        write(byline.findViewById(R.id.about), video.optString("about"));
        describe(playing.optString("text"), playing.optJSONArray("times"));
        footnotes(playing.optJSONArray("facts"));
        chapters = playing.optJSONArray("chapters");
        line.gaps(chapters);
        // Nothing to share before there is an address.
        findViewById(R.id.share).setVisibility(link.isEmpty() ? INVISIBLE : VISIBLE);
        findViewById(R.id.browser).setVisibility(link.isEmpty() ? INVISIBLE : VISIBLE);
        findViewById(R.id.plus).setVisibility(link.isEmpty() ? INVISIBLE : VISIBLE);
        String state = playing.optString("state"), reason = playing.optString("why");
        boolean failed = state.equals("failed");
        popup.setVisibility(popups && !failed ? VISIBLE : GONE);
        if (failed && reason.isEmpty()) why.setText(R.string.failed);
        else if (failed) why.setText(reason);
        why.setVisibility(failed && !isPopup ? VISIBLE : GONE);
        // Read over the still picture, faint.
        still.setImageAlpha(failed ? 50 : 255);
        if (failed) still.setVisibility(VISIBLE);
        pause.setEnabled(!failed);
        choose.setEnabled(!failed);
        choose.setImageAlpha(failed ? 80 : 255);
        JSONArray tabs = playing.optJSONArray("tabs");
        // Those that go are seen out.
        if (tabs.length() > 0 || playing.optBoolean("unfolded")) {
            words.show(tabs);
            findViewById(R.id.page_words).setVisibility(tabs.length() > 0 ? VISIBLE : GONE);
        }
        // A file or one that failed does not say whose it is; while it loads its place is kept, so nothing moves under the finger.
        findViewById(R.id.visit).setVisibility(!playing.optString("channel_id").isEmpty() ? VISIBLE : state.equals("loading") ? INVISIBLE : GONE);
        String open = playing.optString("word");
        boolean turned = another || !open.equals(word);
        if (turned) list.callOff();
        // Replies were closed: at this length more may be asked for again.
        if (playing.optJSONArray("rows").length() < rows.rows()) askedAt = 0;
        if (!turned && scrolled && open.equals("comments")) Anchor.set(list, rows, playing.optJSONArray("rows"));
        else rows.set(playing.optJSONArray("rows"));
        if (!turned && !scrolled && list.isInTouchMode() && open.equals("comments")) list.setSelectionFromTop(0, 0);
        if (turned) {
            askedAt = 0;
            // The queue and the chapters open at the one playing, clear of the faded edge.
            int at = open.equals("chapters") ? rows.here() : rows.marked();
            list.setSelectionFromTop(at, at > 0 ? px(20) : 0);
        }
        JSONArray options = lines != null ? lines : playing.optJSONArray("choices");
        boolean chosen = lines != null || options.length() > 0, named = lines != null && typed != null;
        menu.fill(chosen ? options : null, depth);
        JSONObject queue = playing.optJSONObject("queue");
        behind = queue != null && queue.optBoolean("previous");
        if (queue != null) {
            write(findViewById(R.id.place), queue.optString("place"));
            queueWords.show(queue.optJSONArray("words"));
            next.setEnabled(queue.optBoolean("next"));
            next.setImageAlpha(next.isEnabled() ? 255 : 80);
        }
        // A foot that goes keeps its words.
        if (lines != null) newPlaylist.findViewById(R.id.download).setVisibility(keep ? VISIBLE : GONE);
        boolean wordy = tabs.length() > 0, menued = playing.optBoolean("unfolded");
        wanted = menued;
        if (choosing != chosen || picking != (lines != null) || adding != add || typing != named || queued != (queue != null) || turned || this.wordy != wordy || unfolded != menued) {
            // Only then are they called for; other words below the picture change nothing about them.
            boolean call = another || choosing != chosen;
            choosing = chosen;
            picking = lines != null;
            adding = add;
            typing = named;
            queued = queue != null;
            // Shown anew, the row starts at its first word.
            if (wordy && !this.wordy) words.post(words::seeOpen);
            this.wordy = wordy;
            unfolded = menued;
            word = open;
            arrange();
            if (call) reveal(true);
        }
        naming.show(picking ? typed : null);
        time();
    }

    /** What the channel wrote, the times in it underlined to jump there, and the addresses. */
    private void describe(String words, JSONArray times) {
        TextView text = findViewById(R.id.text);
        if (words.contentEquals(text.getText())) return;
        SpannableString marked = Linked.timed(words, times);
        Linked.web(marked);
        text.setText(marked);
        text.setMovementMethod(LinkMovementMethod.getInstance());
    }

    /** Writes the facts into the lines standing there. */
    private void footnotes(JSONArray all) {
        while (facts.getChildCount() > all.length()) facts.removeViewAt(facts.getChildCount() - 1);
        while (facts.getChildCount() < all.length()) LayoutInflater.from(getContext()).inflate(R.layout.fact, facts);
        for (int i = 0; i < all.length(); i++) {
            View row = facts.getChildAt(i);
            write(row.findViewById(R.id.title), all.optJSONObject(i).optString("name"));
            write(row.findViewById(R.id.about), all.optJSONObject(i).optString("value"));
        }
    }

    /** Names the chapter playing at this second, under the line and in the list. */
    private void mark(int second) {
        int i = -1;
        while (i + 1 < chapters.length() && chapters.optJSONObject(i + 1).optLong("at") <= second) i++;
        write(chapter, i < 0 ? "" : chapters.optJSONObject(i).optString("title"));
        rows.here(i);
    }

    /** Writes words where they changed, so what is being read or scrolled stays put. */
    private static void write(TextView v, String words) {
        if (!words.contentEquals(v.getText())) v.setText(words);
    }

    private void open(long id, String image) {
        // The way down was the video's before.
        if (isOpen()) host.sink().reset();
        this.id = id;
        askedAt = 0;
        scrolled = false;
        name.setMaxLines(1);
        details.scrollTo(0, 0);
        still.setVisibility(VISIBLE);
        Pictures.show(still, image);
        shape = 16 / 9f;
        unsized = true;
        line.setProgress(0);
        sign.forget();
        attach();
        starting = !Playback.player().isPlaying();
        setVisibility(VISIBLE);
    }

    private void close() {
        if (!isOpen()) return;
        detach();
        id = 0;
        host.sink().reset();
        // Back again, the open word starts where it should.
        word = "";
        wordy = unfolded = wanted = false;
        drawer.stand(false, false);
        removeCallbacks(sink);
        if (isFull) host.full(false, true);
        menu.drop();
        setVisibility(GONE);
    }

    private void attach() {
        Player p = Playback.player();
        p.removeListener(this);
        p.addListener(this);
        // The still stays until the picture comes here.
        p.setVideoSurfaceView(picture);
        captions.show(p.getCurrentCues().cues);
        onVideoSizeChanged(p.getVideoSize());
    }

    /** The page or the screen goes away; the player stays, unless the video was closed. */
    void detach() {
        Pictures.release(still);
        removeCallbacks(tick);
        removeCallbacks(stalled);
        Player p = Playback.player();
        if (!isOpen() || p == null) return;
        p.removeListener(this);
        p.clearVideoSurfaceView(picture);
    }

    /** Writes on the strip what it will say, while this page is on its way down to it. */
    void preview(Strip strip) {
        // A menu on its way out is not left half way.
        menu.end();
        strip.preview(name.getText(), ((TextView) byline.findViewById(R.id.channel)).getText());
    }

    /** The strip's last frame, on the way up from it until the picture comes. */
    void lastFrame(Bitmap frame) {
        Pictures.frame(still, frame);
    }

    /** How much of the page's water is left while it goes down, of 255. */
    void water(int alpha) {
        water.setAlpha(alpha);
        invalidate();
    }

    /** The screen is left: what it shows will be gone on the way back. */
    void unseen() {
        if (isOpen()) still.setVisibility(VISIBLE);
    }

    /** In Android's popup the picture is everything, and there is nothing to tap. */
    void setPopup(boolean on) {
        if (isPopup == on) return;
        if (on) host.sink().reset();
        isPopup = on;
        // The pause button rests only on a video that failed.
        why.setVisibility(on || pause.isEnabled() ? GONE : VISIBLE);
        arrange();
        reveal(true);
        invalidate();
    }

    void setFull(boolean on) {
        if (isFull == on) return;
        if (on) host.sink().reset();
        else ((Gauge) findViewById(R.id.gauge)).hide();
        isFull = on;
        full.setImageResource(on ? R.drawable.small : R.drawable.full);
        full.setContentDescription(getContext().getString(on ? R.string.small : R.string.full));
        tones(on);
        // Over a bright picture the thin letters need a little more than the shade.
        for (TextView v : new TextView[] {name, at, length, chapter}) v.setShadowLayer(on ? px(3) : 0, 0, 0, 0xFF000000);
        // There it only says where one is.
        chapter.setClickable(!on);
        arrange();
        reveal(true);
        invalidate();
    }

    /**
     * On the fullscreen's dark shade, signs and words are the look's light text, and only the time line keeps the accent.
     * The title is light on the page too.
     */
    private void tones(boolean full) {
        Context look = getContext();
        int light = look.getColor(R.color.night_text), ink = full ? light : look.getColor(R.color.accent);
        for (TextView v : new TextView[] {at, length, chapter}) v.setTextColor(full ? light : look.getColor(R.color.night_soft));
        for (ImageButton b : new ImageButton[] {back, previous, next, choose, this.full}) {
            b.setImageTintList(full ? ColorStateList.valueOf(light) : null);
        }
        why.setTextColor(ink);
        sign.color(ink);
        jump.color(ink);
        choices.light(full);
    }

    /** What stands where follows from fullscreen and whether the choices are open. */
    private void arrange() {
        boolean reading = !isFull && !choosing && !isPopup;
        byline.setVisibility(reading ? VISIBLE : INVISIBLE);
        details.setVisibility(reading && word.equals("about") ? VISIBLE : INVISIBLE);
        list.setVisibility(reading && !word.isEmpty() && !word.equals("about") ? VISIBLE : INVISIBLE);
        queueHead.setVisibility(reading && word.equals("queue") ? VISIBLE : INVISIBLE);
        // What goes down stays as it is; a held video has words alone. Where other things take its place it is gone at once.
        boolean up = reading && (wordy || unfolded);
        if (up) tools.setVisibility(unfolded ? VISIBLE : GONE);
        drawer.stand(up, reading);
        // What it covers is not to be found under it.
        for (View v : new View[] {list, details, queueHead}) {
            v.setImportantForAccessibility(unfolded ? IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        }
        // A held video's words stand where it would; and a link that was none has nothing to offer but the queue.
        boolean arrow = reading && (unfolded || !wordy) && (queued || !link.isEmpty());
        fold.setVisibility(arrow ? VISIBLE : INVISIBLE);
        fold.setStateDescription(getContext().getString(unfolded ? R.string.expanded : R.string.collapsed));
        removeCallbacks(faint);
        fold.setImageResource(unfolded ? R.drawable.shut : R.drawable.up);
        fold.animate().alpha(1).setDuration(180);
        if (arrow && !unfolded) postDelayed(faint, SHOWN_MS);
        menu.stand(choosing && !isPopup, isFull && !isPopup, picking && adding && !isFull && !isPopup);
        // Android's popup is no place to watch it leave.
        if (isPopup) menu.end();
        controls();
        requestLayout();
    }

    /** A finger opens the menu or closes it, and has it from here. */
    void slideMenu() {
        drawer.grab();
        // What is in it comes from Blood.
        unfold(true);
    }

    void slideMenu(float y) {
        drawer.drag(y);
    }

    /** @param speed downwards, px a second */
    void dropMenu(float speed) {
        // Fullscreen, the popup or a closed page took it from the finger.
        if (!drawer.held()) return;
        boolean up = drawer.drop(speed);
        drawer.stand(up, true);
        unfold(up);
    }

    private void unfold(boolean open) {
        wanted = open;
        Brain.it.tell("unfold", open ? "open" : "shut");
    }

    boolean unfolded() {
        return wanted;
    }

    private void closeMenu() {
        if (wanted) unfold(false);
    }

    void setEdge(Insets edge) {
        this.edge = edge;
        requestLayout();
    }

    void back() {
        // The playlists' lines go as the choices do.
        if (choosing) Brain.it.tell("choices_back");
        else if (isFull) host.full(false, shape > 1);
        else if (wanted) closeMenu();
        else host.sink().down();
    }

    private void jump(int seconds) {
        Player p = Playback.player();
        if (!p.isCurrentMediaItemSeekable()) return;
        long to = Math.max(0, p.getCurrentPosition() + seconds * 1000L), end = p.getDuration();
        long now = p.getCurrentTimeline().getWindow(p.getCurrentMediaItemIndex(), new Timeline.Window()).getDefaultPositionMs();
        // Past what a live stream has sent there is nothing to see yet.
        if (p.isCurrentMediaItemLive() && to >= now) p.seekToDefaultPosition();
        else p.seekTo(end == C.TIME_UNSET ? to : Math.min(to, end));
        jump.show(seconds);
        time();
    }

    /** In fullscreen the controls show for a moment; otherwise, and while choosing, they stay. */
    private void reveal(boolean show) {
        reveal(show, SHOWN_MS);
    }

    private void reveal(boolean show, int moment) {
        removeCallbacks(sink);
        revealed = show || !isFull || choosing;
        controls();
        // The captions make way for the controls.
        if (isFull) requestLayout();
        if (!isFull || choosing || dragging || !revealed || !Playback.player().isPlaying()) return;
        // Longer for who asked the phone for more time.
        postDelayed(sink, getContext().getSystemService(AccessibilityManager.class)
                .getRecommendedTimeoutMillis(moment, AccessibilityManager.FLAG_CONTENT_CONTROLS));
    }

    /** Which of the controls stand there, while they are revealed. */
    private void controls() {
        for (View v : new View[] {shade, name, line, at, length, chapter, back, previous, pause, next, choose, full}) {
            boolean seen = revealed;
            if (v == shade) seen &= isFull;
            // On the page it heads the choices or a list; in fullscreen the choices take its room, and the middle.
            // While a name is typed its field may stand where the title would.
            else if (v == name) seen &= !typing && !(isFull && choosing);
            else if (v == pause) seen &= !(isFull && choosing);
            else if (v == previous || v == next) seen &= queued && !(isFull && choosing);
            seen &= !isPopup;
            float to = seen ? 1 : 0;
            // Unseen, it is not there to be tapped.
            if (to > 0) v.setVisibility(VISIBLE);
            v.animate().alpha(to).setDuration(200).withEndAction(to > 0 ? null : () -> v.setVisibility(INVISIBLE));
        }
        if (revealed && isOpen()) time();
    }

    private void time() {
        removeCallbacks(tick);
        if (!isOpen()) return;
        Player p = Playback.player();
        boolean live = p.isCurrentMediaItemLive(), known = !live && p.getDuration() != C.TIME_UNSET;
        int now = (int) (p.getCurrentPosition() / 1000), end = known ? Math.round(p.getDuration() / 1000f) : 0;
        // A line that rests hears no more of the finger on it.
        if (!known) dragging = false;
        if (!dragging) {
            line.setMax(Math.max(1, end));
            line.setProgress(known ? now : 0);
            write(at, live ? getContext().getString(R.string.live) : clock(now));
            mark(now);
            CharSequence named = chapter.getText();
            line.setStateDescription(live ? at.getText() : clock(now) + " / " + clock(end) + (named.length() == 0 ? "" : ", " + named));
        }
        write(length, known ? clock(end) : "");
        boolean begun = p.getPlaybackState() != Player.STATE_IDLE;
        // Back to the start of one begun, or else to the one before.
        long here = p.getCurrentPosition();
        previous.setEnabled(behind || pause.isEnabled() && here >= BEGUN_MS);
        previous.setImageAlpha(previous.isEnabled() ? 255 : 80);
        chapter.setVisibility(chapter.length() > 0 && revealed && !isPopup ? VISIBLE : INVISIBLE);
        line.setEnabled(known);
        line.getThumb().mutate().setAlpha(known ? 255 : 0);
        boolean waiting = p.getPlaybackState() == Player.STATE_BUFFERING || p.getPlaybackState() == Player.STATE_IDLE;
        // Idle: not begun, or broken off.
        boolean on = Playback.on(p);
        sign.show(on, begun);
        // Faint while there is nothing to pause yet.
        pause.setImageAlpha(waiting ? 80 : 255);
        picture.setKeepScreenOn(on);
        // The sound goes on without the screen; then there is nothing to move.
        if (p.isPlaying() && revealed && getWindowVisibility() == VISIBLE) postDelayed(tick, 500);
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) time();
    }

    static String clock(int s) {
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    @Override public void onEvents(Player player, Player.Events events) {
        time();
    }

    @Override public void onIsPlayingChanged(boolean playing) {
        removeCallbacks(stalled);
        // Over the picture just jumped to, the shade would come for three seconds.
        if (!playing && !revealed && Playback.player().getPlaybackState() == Player.STATE_BUFFERING) postDelayed(stalled, STALL_MS);
        else reveal(revealed || !playing, playing && starting ? STARTED_MS : SHOWN_MS);
        if (playing) starting = false;
        // Stopped to load, it only catches up.
        else if (Playback.player().getPlaybackState() == Player.STATE_READY) starting = true;
    }

    @Override public void onPlaybackStateChanged(int now) {
        // Over or broken off, it is begun anew, also when it was loading just before.
        if (now == Player.STATE_IDLE || now == Player.STATE_ENDED) starting = true;
    }

    @Override public void onPlayWhenReadyChanged(boolean ready, int why) {
        if (ready) starting = true;
    }

    @Override public void onVideoSizeChanged(VideoSize size) {
        if (size.width == 0 || size.height == 0) return;
        shape = size.width * size.pixelWidthHeightRatio / size.height;
        unsized = false;
        requestLayout();
        // After a tall video in the queue the screen is turned for a wide one; it stays so for a tall one after that.
        if (isFull && !isPopup && shape > 1 && getHeight() > getWidth()) host.full(true, true);
    }

    @Override public void onCues(CueGroup cues) {
        captions.show(cues.cues);
    }

    @Override public void onRenderedFirstFrame() {
        still.setVisibility(GONE);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        // While it is on its way, nothing on it is to be tapped.
        return slide.touch(e) || host.sink().busy();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        boolean was = slide.begun();
        if (slide.touch(e)) {
            // What began to slide is no tap any more.
            if (!was) {
                MotionEvent over = MotionEvent.obtain(e);
                over.setAction(MotionEvent.ACTION_CANCEL);
                taps.onTouchEvent(over);
                over.recycle();
            }
            return true;
        }
        return host.sink().busy() || taps.onTouchEvent(e) || super.onTouchEvent(e);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        water.setShader(new LinearGradient(0, 0, 0, h, getContext().getColor(R.color.night_top), getContext().getColor(R.color.night_bottom), Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (isFull || isPopup) canvas.drawColor(0xFF000000);
        else canvas.drawPaint(water);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t, side = px(24);
        int left = edge.left + side, right = w - edge.right - side;
        if (isPopup) {
            picture(0, 0, w, h);
            captions.fit(picture.getWidth(), picture.getHeight());
            put(captions, picture.getLeft(), picture.getTop(), picture.getRight(), picture.getBottom());
            return;
        }
        if (isFull) {
            picture(0, 0, w, h);
            for (View v : new View[] {jump, shade, findViewById(R.id.gauge)}) put(v, 0, 0, w, h);
            put(dim, Hand.left ? 0 : Math.max(0, w - edge.right - px(480)), 0, Hand.left ? Math.min(w, edge.left + px(480)) : w, h);
            dim.setScaleX(Hand.left ? -1 : 1);
            // Under the line there is room for the chapter's name.
            int top = edge.top + px(36), foot = h - edge.bottom - px(52);
            middle(back, left + px(8), top);
            int high = height(name, right - left - px(44));
            // Its first line beside the arrow, however many there are.
            int above = top - px(12) - name.getLayout().getLineBottom(0) / 2;
            put(name, left + px(44), above, right, above + high);
            openable();
            middle(pause, w / 2, h / 2);
            middle(previous, w / 2 - px(88), h / 2);
            middle(next, w / 2 + px(88), h / 2);
            // The time line runs beside the two at the hand's side.
            middle(full, Hand.left ? left + px(8) : right - px(8), foot);
            middle(choose, Hand.left ? left + px(60) : right - px(60), foot);
            int from = left + (Hand.left ? px(100) : 0), to = right - (Hand.left ? 0 : px(100));
            int a = px(64), atHigh = height(at, a);
            put(at, from, foot - atHigh / 2, from + a, foot + atHigh / 2);
            height(length, a);
            put(length, to - length.getMeasuredWidth(), foot - atHigh / 2, to, foot + atHigh / 2);
            put(line, from + px(44), foot - px(24), to - px(52), foot + px(24));
            int middle = (from + px(44) + to - px(52)) / 2;
            below(chapter, middle, foot + px(16), right - left - px(196), px(36));
            // Only while chosen, here and below: on their way out they stay where they stood.
            // On the left they begin under the way back.
            if (choosing && Hand.left) put(choices, left, top + px(32), left + px(270), foot - px(28));
            else if (choosing) put(choices, right - px(270), edge.top + px(8), right, foot - px(28));
        } else {
            // On a wide upright screen only the picture takes all of it.
            int over = Math.max(0, (w - edge.left - edge.right - px(640)) / 2);
            int from = edge.left + over, to = w - edge.right - over;
            left += over;
            right -= over;
            // A tall picture takes at most half the page; a third of a short one, or to leave the choices their room.
            int high = Math.min(Math.round((w - edge.left - edge.right) / shape), !choosing && h > px(560) ? h / 2 : h / 3), y = edge.top + high;
            picture(edge.left, edge.top, w - edge.right, y);
            put(jump, 0, edge.top, w, y);
            // From below: the buttons, the times, the line, and the words when they are shown, close to each other.
            int foot = h - edge.bottom - px(40), times = foot - px(46);
            // The menu ends at the time line.
            sheet.setPadding(from, px(18), w - to, px(24));
            // As wide as it will be: the drawer may find nothing new and leave it as it is measured here.
            sheet.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            put(drawer, 0, times - px(18) - sheet.getMeasuredHeight(), w, times - px(18));
            int end = times - px(28);
            int under = y + px(16), titleHigh = height(name, right - left) - px(24), byHigh = height(byline, right - left);
            int headed = under + titleHigh + byHigh;
            put(byline, left, under + titleHigh, right, under + titleHigh + byHigh);
            put(details, from, headed, to, Math.max(headed, end));
            int listed = headed + (word.equals("queue") ? px(48) : 0);
            put(queueHead, left, headed, right, headed + px(48));
            put(list, from, listed, to, Math.max(listed, end));
            // At the foot of the lines, where the words are.
            put(newPlaylist, from, times - px(90), to, times - px(42));
            // Its padding is only there to be tapped.
            put(name, left, under - px(12), right, under + titleHigh + px(12));
            openable();
            if (choosing) put(choices, left, under + titleHigh, right, Math.max(under + titleHigh, times - px(picking && adding ? 98 : 56)));
            int both = left + right;
            if (queued) {
                // Six in a row, 48dp each; pause in the middle where there is room.
                int mid = turned(w / 2, both), end6 = right - px(4), after = Math.min(mid + px(50), end6 - px(96)), middle = Math.min(mid, after - px(48));
                int before = 2 * middle - after;
                narrow(back, turned(Math.min(left + px(16), before - px(48)), both), foot);
                // Previous stays before next.
                narrow(previous, Hand.left ? both - after : before, foot);
                narrow(pause, turned(middle, both), foot);
                narrow(next, Hand.left ? both - before : after, foot);
                narrow(choose, turned((after + end6) / 2, both), foot);
                narrow(full, turned(end6, both), foot);
            } else {
                middle(back, turned(left + px(36), both), foot);
                middle(pause, w / 2, foot);
                middle(choose, turned(right - px(96), both), foot);
                middle(full, turned(right - px(36), both), foot);
            }
            // The line runs edge to edge; its padding is room for the dot.
            put(line, left - line.getPaddingLeft(), times - px(42), right + line.getPaddingRight(), times + px(6));
            high = height(at, right - left);
            put(at, left, times, right, times + high);
            height(length, right - left);
            put(length, right - length.getMeasuredWidth(), times, right, times + high);
            // The arrow between them, down to where the buttons' signs begin; the chapter beside the time, up to its sign.
            // Its sign stands close under the line, and what is touched of it reaches further down than up.
            middle(fold, w / 2, times + px(12));
            int beside = left + Math.round(at.getPaint().measureText(at.getText(), 0, at.length())) + px(2);
            height(chapter, Math.max(0, w / 2 - px(12) - beside));
            put(chapter, beside, times, beside + chapter.getMeasuredWidth(), times + px(32));
        }
        int low = picture.getBottom(), near = picture.getLeft(), far = picture.getRight();
        if (isFull && revealed) low = Math.min(low, h - edge.bottom - px(76));
        if (isFull && choosing && Hand.left) near = Math.max(near, choices.getRight());
        else if (isFull && choosing) far = Math.min(far, choices.getLeft());
        captions.fit(picture.getWidth(), picture.getHeight());
        put(captions, near, picture.getTop(), Math.max(near, far), low - px(8));
        // A tall picture would leave it little room in fullscreen. There the buttons stand in the middle, and it below them.
        int rim = Math.max(edge.left, edge.right), from = isFull ? rim : picture.getLeft(), to = isFull ? w - rim : picture.getRight();
        int high = height(why, to - from);
        int y = isFull ? h / 2 + px(20) : (picture.getTop() + picture.getBottom() - high) / 2;
        // Too long for that, it would lie under the time line: it has the place of pause, and in a queue the others at its sides.
        if (isFull && why.getVisibility() == VISIBLE && y + high - why.getPaddingBottom() > h - edge.bottom - px(76)) {
            put(pause, 0, 0, 0, 0);
            if (queued) {
                middle(previous, from + px(40), h / 2);
                middle(next, to - px(40), h / 2);
                from += px(72);
                to -= px(72);
                high = height(why, to - from);
            }
            y = (h - high) / 2;
        }
        put(why, from, y, to, y + high);
        host.sink().laid();
    }

    /** The picture as large as the box allows. */
    private void picture(int l, int t, int r, int b) {
        int w = Math.min(r - l, Math.round((b - t) * shape)), h = Math.min(b - t, Math.round((r - l) / shape));
        int x = l + (r - l - w) / 2, y = t + (b - t - h) / 2;
        put(picture, x, y, x + w, y + h);
        put(still, x, y, x + w, y + h);
    }

    /** The name is tapped only where there is more of it to open, or to close; else it is as what lies behind it. */
    private void openable() {
        boolean whole = name.getLineCount() > 1, more = whole || name.getLayout().getEllipsisCount(0) > 0;
        name.setClickable(more);
        name.setStateDescription(more ? getContext().getString(whole ? R.string.expanded : R.string.collapsed) : null);
    }

    /** Where what stands at {@code x} for the right hand stands for this one, between edges that make {@code both}. */
    private static int turned(int x, int both) {
        return Hand.left ? both - x : x;
    }

    private void middle(View v, int x, int y) {
        int w = v.getLayoutParams().width, h = v.getLayoutParams().height;
        put(v, x - w / 2, y - h / 2, x + w / 2, y + h / 2);
    }

    /** A button among many: 48dp wide. */
    private void narrow(View v, int x, int y) {
        int h = v.getLayoutParams().height;
        put(v, x - px(24), y - h / 2, x + px(24), y + h / 2);
    }

    /** Below the line, whose dot is held with a finger that reaches further down than it. */
    private static void below(View v, int middle, int top, int room, int high) {
        v.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY));
        int w = v.getMeasuredWidth();
        put(v, middle - w / 2, top, middle - w / 2 + w, top + high);
    }

    private static void put(View v, int l, int t, int r, int b) {
        v.measure(MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b - t, MeasureSpec.EXACTLY));
        v.layout(l, t, r, b);
    }

    private static int height(View v, int width) {
        v.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return v.getMeasuredHeight();
    }

    private int px(float d) {
        return Math.round(d * dp);
    }
}
