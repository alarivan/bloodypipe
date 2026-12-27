package app.bloodypipe;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;

import org.json.JSONObject;

/** The video made small: still moving, over the foot of the lists, with a hairline that says how far it is. */
public final class Strip extends LinearLayout implements Player.Listener {
    /** The picture's box, as the layout has it. */
    private static final float SHAPE = 85 / 48f;

    /** Not a SurfaceView, whose corners cannot be rounded. */
    private final TextureView picture;
    private final ImageView still;
    private final ProgressBar line;
    private final ImageButton pause;
    private final PlayPause sign;
    private final Runnable tick = this::time;
    /** Which opening of a video this shows; 0 while there is none. */
    private long id;
    /** The page's last frame, on the way down from it until the picture comes. */
    private Bitmap frame;
    private Slide slide;

    public Strip(Context context, AttributeSet attributes) {
        super(context, attributes);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.strip, this);
        picture = findViewById(R.id.strip_picture);
        still = findViewById(R.id.strip_still);
        line = findViewById(R.id.strip_line);
        pause = findViewById(R.id.strip_pause);
        sign = new PlayPause(pause, true);
        setOnClickListener(v -> Brain.it.tell("large"));
        findViewById(R.id.strip_close).setOnClickListener(v -> Brain.it.tell("close"));
        pause.setOnClickListener(v -> {
            // A tap beside a held video lets it go.
            Brain.it.tell("let_go");
            Playback.toggle();
            // In a call a tap may change only what it shows.
            time();
        });
    }

    /** Its buttons stand on the hand's side; the picture stays before the words. */
    void handed() {
        float dp = getResources().getDisplayMetrics().density;
        View close = findViewById(R.id.strip_close);
        LinearLayout row = (LinearLayout) close.getParent();
        row.removeView(pause);
        row.removeView(close);
        row.addView(pause, Hand.left ? 0 : -1);
        row.addView(close, Hand.left ? 0 : -1);
        int near = Math.round(8 * dp), far = Math.round(20 * dp);
        row.setPadding(Hand.left ? near : far, 0, Hand.left ? far : near, 0);
        ((LayoutParams) box().getLayoutParams()).leftMargin = Hand.left ? Math.round(6 * dp) : 0;
    }

    boolean isOpen() {
        return id != 0;
    }

    boolean holds(long opening) {
        return id == opening;
    }

    /** Slid up, the strip takes the page with it; a tap does the same without the finger. */
    void set(Sink sink) {
        slide = new Slide(getContext(), new Slide.To() {
            @Override public boolean begins(float x, float y, boolean down) {
                // One that failed would be closed, were it let fall again.
                if (down || !pause.isEnabled() || sink.busy()) return false;
                sink.lift();
                return true;
            }

            @Override public void moved(float y) {
                sink.drag(y);
            }

            @Override public void done(float speed) {
                sink.drop(speed);
            }
        });
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        return slide.touch(e);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        return slide.touch(e) || super.onTouchEvent(e);
    }

    /** The picture's box, where the page's picture goes. */
    View box() {
        return (View) picture.getParent();
    }

    /** Stands under the page on its way here: what it will say, its box left to the page's picture. */
    void preview(CharSequence title, CharSequence channel) {
        ((TextView) findViewById(R.id.strip_title)).setText(title);
        ((TextView) findViewById(R.id.strip_channel)).setText(channel);
        box().setVisibility(INVISIBLE);
        line.setVisibility(INVISIBLE);
        sign.show(Playback.on(Playback.player()), false);
        pause.setImageAlpha(waiting(Playback.player()) ? 80 : 255);
    }

    /** Whether there is nothing to pause yet, as the page has it. */
    private static boolean waiting(Player p) {
        return p.getPlaybackState() == Player.STATE_IDLE || p.getPlaybackState() == Player.STATE_BUFFERING;
    }

    void expect(Bitmap frame) {
        this.frame = frame;
    }

    /** What the small picture shows now, shaped as the video; null before it does. */
    Bitmap frame() {
        VideoSize size = Playback.player().getVideoSize();
        if (still.getVisibility() == VISIBLE || size.height == 0) return null;
        return picture.getBitmap(Math.round(360 * size.width * size.pixelWidthHeightRatio / size.height), 360);
    }

    /** Shows the small video Blood says is playing; null for none. */
    void show(JSONObject playing) {
        if (playing == null) {
            detach();
            id = 0;
            return;
        }
        JSONObject video = playing.optJSONObject("video");
        box().setVisibility(VISIBLE);
        line.setVisibility(VISIBLE);
        if (id != playing.optLong("id")) {
            id = playing.optLong("id");
            sign.forget();
            still.setVisibility(VISIBLE);
            Pictures.show(still, video.optString("image"));
            if (frame != null) Pictures.frame(still, frame);
            frame = null;
            attach();
        }
        kept = playing.optString("state").equals("kept") ? playing : null;
        boolean failed = playing.optString("state").equals("failed");
        String why = playing.optString("why");
        ((TextView) findViewById(R.id.strip_title)).setText(video.optString("title"));
        // What went wrong while it was small; a tap leads to where it can be tried again.
        ((TextView) findViewById(R.id.strip_channel)).setText(!failed ? video.optString("channel")
                : why.isEmpty() ? getContext().getString(R.string.failed) : why);
        pause.setEnabled(!failed);
        time();
    }

    private void attach() {
        Player p = Playback.player();
        p.removeListener(this);
        p.addListener(this);
        p.setVideoTextureView(picture);
        onVideoSizeChanged(p.getVideoSize());
    }

    /** The strip or the screen goes away; the player stays, unless the video was closed. */
    void detach() {
        removeCallbacks(tick);
        Player p = Playback.player();
        if (!isOpen() || p == null) return;
        p.removeListener(this);
        p.clearVideoTextureView(picture);
    }

    /** The video that waits from before the app ended, or null. */
    private JSONObject kept;

    private void time() {
        removeCallbacks(tick);
        if (!isOpen()) return;
        Player p = Playback.player();
        boolean known = !p.isCurrentMediaItemLive() && p.getDuration() != C.TIME_UNSET;
        // One that waits has no player to ask: where it was left is said instead.
        line.setMax(kept != null ? Math.max(1, kept.optInt("length")) : known ? (int) Math.max(1, p.getDuration() / 1000) : 1);
        line.setProgress(kept != null ? kept.optInt("start") : known ? (int) (p.getCurrentPosition() / 1000) : 0);
        sign.show(Playback.on(p), p.getPlaybackState() != Player.STATE_IDLE);
        // Faint where there is nothing to pause: given up, or not sounding yet. One kept from before, a tap takes up.
        pause.setImageAlpha(!pause.isEnabled() || kept == null && waiting(p) ? 80 : 255);
        // The sound goes on without the screen; then there is nothing to move.
        if (p.isPlaying() && getWindowVisibility() == VISIBLE) postDelayed(tick, 500);
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) time();
    }

    @Override public void onEvents(Player player, Player.Events events) {
        time();
    }

    /** The picture fills its box, cut where it is shaped otherwise, as the thumbnail is. */
    @Override public void onVideoSizeChanged(VideoSize size) {
        if (size.width == 0 || size.height == 0) return;
        float shape = size.width * size.pixelWidthHeightRatio / size.height;
        picture.setScaleX(Math.max(1, shape / SHAPE));
        picture.setScaleY(Math.max(1, SHAPE / shape));
    }

    @Override public void onRenderedFirstFrame() {
        still.setVisibility(View.GONE);
    }
}
