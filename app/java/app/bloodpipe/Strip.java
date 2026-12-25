package app.bloodpipe;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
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
    private final Runnable tick = this::time;
    /** Which opening of a video this shows; 0 while there is none. */
    private long id;

    public Strip(Context context, AttributeSet attributes) {
        super(context, attributes);
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.strip, this);
        picture = findViewById(R.id.strip_picture);
        still = findViewById(R.id.strip_still);
        line = findViewById(R.id.strip_line);
        pause = findViewById(R.id.strip_pause);
        setOnClickListener(v -> Brain.it.tell("large"));
        findViewById(R.id.strip_close).setOnClickListener(v -> Brain.it.tell("close"));
        pause.setOnClickListener(v -> {
            // A tap beside a held video lets it go.
            Brain.it.tell("let_go");
            Playback.toggle();
        });
    }

    boolean isOpen() {
        return id != 0;
    }

    /** Shows the small video Blood says is playing; null for none. */
    void show(JSONObject playing) {
        if (playing == null) {
            detach();
            id = 0;
            return;
        }
        JSONObject video = playing.optJSONObject("video");
        if (id != playing.optLong("id")) {
            id = playing.optLong("id");
            still.setVisibility(VISIBLE);
            Pictures.show(still, video.optString("image"));
            attach();
        }
        boolean failed = playing.optString("state").equals("failed");
        String why = playing.optString("why");
        ((TextView) findViewById(R.id.strip_title)).setText(video.optString("title"));
        // What went wrong while it was small; a tap leads to where it can be tried again.
        ((TextView) findViewById(R.id.strip_channel)).setText(!failed ? video.optString("channel")
                : why.isEmpty() ? getContext().getString(R.string.failed) : why);
        pause.setEnabled(!failed);
        pause.setImageAlpha(failed ? 80 : 255);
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

    private void time() {
        removeCallbacks(tick);
        if (!isOpen()) return;
        Player p = Playback.player();
        boolean known = !p.isCurrentMediaItemLive() && p.getDuration() != C.TIME_UNSET;
        line.setMax(known ? (int) Math.max(1, p.getDuration() / 1000) : 1);
        line.setProgress(known ? (int) (p.getCurrentPosition() / 1000) : 0);
        boolean on = Playback.on(p);
        pause.setImageResource(on ? R.drawable.strip_pause : R.drawable.strip_play);
        pause.setContentDescription(getContext().getString(on ? R.string.pause : R.string.play));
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
