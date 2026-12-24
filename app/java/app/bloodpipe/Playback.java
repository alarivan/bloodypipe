package app.bloodpipe;

import android.content.Context;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;

/** The one player. It belongs to the process, so a screen drawn anew finds its video still playing. Main thread only. */
final class Playback {
    private static ExoPlayer player;
    private static String playing = "";

    private Playback() {}

    static ExoPlayer get(Context context) {
        if (player == null) {
            AudioAttributes film = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build();
            // Stops for calls and other apps' sound, and when headphones are pulled out.
            player = new ExoPlayer.Builder(context.getApplicationContext()).setAudioAttributes(film, true).setHandleAudioBecomingNoisy(true).build();
        }
        return player;
    }

    /** Plays a playlist from {@code from} (ms, or C.TIME_UNSET for its own start), unless it is the one playing. */
    static void play(Context context, String url, String agent, long from) {
        if (url.equals(playing)) return;
        playing = url;
        ExoPlayer p = get(context);
        p.setMediaSource(new HlsMediaSource.Factory(new DefaultHttpDataSource.Factory().setUserAgent(agent))
                .createMediaSource(MediaItem.fromUri(url)), from);
        p.prepare();
        p.play();
    }

    static void stop() {
        playing = "";
        if (player != null) player.release();
        player = null;
    }
}
