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

    /**
     * Plays a playlist, unless it is the one playing. One opened again goes on where it was, and stays paused if it was.
     *
     * @param language the one its sound was made in: without it, the player takes the phone's or any
     * @param start where to start (ms) when it never began; 0 for its own start
     */
    static void play(Context context, String url, String agent, String language, long start) {
        if (url.equals(playing)) return;
        playing = url;
        ExoPlayer p = get(context);
        boolean again = p.getMediaItemCount() > 0;
        // A live one goes on from now.
        long from = p.isCurrentMediaItemLive() ? 0 : p.getCurrentPosition() > 0 ? p.getCurrentPosition() : start;
        p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon()
                .setPreferredAudioLanguage(language.isEmpty() ? null : language).build());
        p.setMediaSource(new HlsMediaSource.Factory(new DefaultHttpDataSource.Factory().setUserAgent(agent))
                .createMediaSource(MediaItem.fromUri(url)), from > 0 ? from : C.TIME_UNSET);
        p.prepare();
        if (!again) p.play();
    }

    static void stop() {
        playing = "";
        if (player != null) player.release();
        player = null;
    }
}
