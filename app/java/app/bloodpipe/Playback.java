package app.bloodpipe;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The one player. It belongs to the process, so a screen drawn anew finds its video still playing. It tells Blood what
 * it finds in a video and does as Blood wishes. Main thread only.
 */
final class Playback {
    /** What YouTube names its qualities by. */
    private static final int[] HEIGHTS = {144, 240, 360, 480, 720, 1080, 1440, 2160, 4320};

    /** How often Blood hears how far it is. */
    private static final int TELL_MS = 10_000;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable telling = () -> tellPlace(false);
    private static ExoPlayer player;
    /** Which opening of a video is played; 0 for none. */
    private static long opened;
    private static String playing = "";
    /** What Blood last heard of this video. */
    private static String told = "";
    /** What Blood last wished; null before it did. */
    private static JSONObject wished;
    private static boolean watching;

    private Playback() {}

    static ExoPlayer get(Context context) {
        if (player == null) {
            AudioAttributes film = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build();
            // Stops for calls and other apps' sound, and when headphones are pulled out.
            player = new ExoPlayer.Builder(context.getApplicationContext()).setAudioAttributes(film, true).setHandleAudioBecomingNoisy(true).build();
            player.addListener(new Player.Listener() {
                @Override public void onEvents(Player p, Player.Events events) {
                    if (!events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_VIDEO_SIZE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) return;
                    tell();
                    apply();
                }

                // Every ten seconds, and where it stops.
                @Override public void onIsPlayingChanged(boolean on) {
                    main.removeCallbacks(telling);
                    if (on) main.postDelayed(telling, TELL_MS);
                    else tellPlace(true);
                }

                @Override public void onPlayerError(PlaybackException error) {
                    if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                        // Paused for longer than a live stream looks back: on from now.
                        player.seekToDefaultPosition();
                        player.prepare();
                    } else Brain.it.tell("broken");
                }
            });
            watch(context.getApplicationContext());
        }
        return player;
    }

    /** Plays what Blood says is playing, whether a screen shows it or not; null for nothing. */
    static void follow(Context context, JSONObject playing) {
        long now = playing == null ? 0 : playing.optLong("id");
        if (now != opened) stop();
        opened = now;
        if (now == 0) return;
        // Before it plays, so it starts as wished.
        wish(context, playing.optJSONObject("wish"));
        if (playing.optString("state").equals("ready")) {
            play(context, playing.optString("url"), playing.optString("agent"), playing.optString("language"), playing.optLong("start") * 1000);
        }
    }

    /**
     * Plays a playlist, unless it is the one playing. One opened again goes on where it was, and stays paused if it was.
     *
     * @param language the one its sound was made in: without it, the player takes the phone's or any
     * @param start where to start (ms) when it never began; 0 for its own start
     */
    private static void play(Context context, String url, String agent, String language, long start) {
        if (url.equals(playing)) return;
        playing = url;
        told = "";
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

    private static void stop() {
        if (player != null) {
            tellPlace(true);
            main.removeCallbacks(telling);
            player.release();
        }
        player = null;
        playing = "";
        told = "";
        wished = null;
    }

    /** Does as {@code wish} says, from now on. */
    private static void wish(Context context, JSONObject wish) {
        get(context);
        if (wished != null && wish.toString().equals(wished.toString())) return;
        wished = wish;
        apply();
    }

    /** Tells Blood whether data costs on the phone's network, at first and whenever that changes. */
    private static void watch(Context context) {
        if (watching) return;
        watching = true;
        context.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            private Boolean last;

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities can) {
                boolean metered = !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                if (Boolean.valueOf(metered).equals(last)) return;
                last = metered;
                Brain.it.tell("network", metered ? "metered" : "");
            }
        }, new Handler(Looper.getMainLooper()));
    }

    /** How far the video is and how long, in seconds; a live one has no length. */
    private static void tellPlace(boolean stopped) {
        if (!stopped) main.postDelayed(telling, TELL_MS);
        // Not begun.
        if (player.getCurrentTracks().isEmpty()) return;
        boolean known = !player.isCurrentMediaItemLive() && player.getDuration() != C.TIME_UNSET;
        Brain.it.tell("at", player.getCurrentPosition() / 1000 + " " + (known ? player.getDuration() / 1000 : 0) + (stopped ? " stopped" : ""), opened);
    }

    /** What is in the video, when that changed. */
    private static void tell() {
        Tracks tracks = player.getCurrentTracks();
        // None while it opens, or opens again: what was found stays.
        if (tracks.isEmpty()) return;
        try {
            JSONArray heights = new JSONArray(), sounds = new JSONArray(), subtitles = new JSONArray();
            for (Tracks.Group group : tracks.getGroups()) {
                for (int i = 0; i < group.length; i++) {
                    // Not what this phone cannot play.
                    if (!group.isTrackSupported(i)) continue;
                    Format f = group.getTrackFormat(i);
                    if (group.getType() == C.TRACK_TYPE_VIDEO) heights.put(height(f.width, f.height));
                    else if (group.getType() == C.TRACK_TYPE_AUDIO) sounds.put(track(f, group.isSelected()));
                    else if (group.getType() == C.TRACK_TYPE_TEXT) subtitles.put(track(f, group.isSelected()));
                }
            }
            VideoSize now = player.getVideoSize();
            String found = new JSONObject().put("heights", heights).put("sounds", sounds).put("subtitles", subtitles)
                    .put("now", height(now.width, now.height)).put("live", player.isCurrentMediaItemLive()).toString();
            if (found.equals(told)) return;
            told = found;
            Brain.it.tell("tracks", found);
        } catch (JSONException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * As YouTube names it: of its heights the nearest to that of the 16:9 frame the picture fits in, either way up, so
     * 1080 for 1080x1920 and 2048x858 too; 0 while there is no picture.
     */
    private static int height(int width, int height) {
        int side = Math.max(Math.min(width, height), Math.round(Math.max(width, height) * 9 / 16f));
        if (side <= 0) return 0;
        int named = HEIGHTS[0];
        for (int h : HEIGHTS) if (Math.abs(h - side) < Math.abs(named - side)) named = h;
        return named;
    }

    private static JSONObject track(Format f, boolean on) throws JSONException {
        String language = f.language == null ? "" : f.language;
        Locale own = Locale.forLanguageTag(language);
        return new JSONObject().put("name", f.label == null ? "" : f.label).put("language", language)
                .put("own", own.getDisplayName(own)).put("on", on);
    }

    private static void apply() {
        if (wished == null) return;
        int height = wished.optInt("height"), most = wished.optInt("most");
        String sound = wished.optString("sound"), subtitles = wished.optString("subtitles");
        TrackSelectionParameters now = player.getTrackSelectionParameters();
        TrackSelectionParameters.Builder next = now.buildUpon().clearOverrides().setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitles.isEmpty());
        // The longest sides among the pictures within `most`.
        int wide = 0, high = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            List<Integer> chosen = new ArrayList<>();
            // Of one height one codec: a change between them shows.
            String codec = null;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format f = group.getTrackFormat(i);
                if (group.getType() != C.TRACK_TYPE_VIDEO) {
                    if (f.label != null && f.label.equals(group.getType() == C.TRACK_TYPE_AUDIO ? sound : subtitles)) chosen.add(i);
                    continue;
                }
                int side = height(f.width, f.height);
                if (side == height) {
                    if (chosen.isEmpty()) codec = f.sampleMimeType;
                    if (Objects.equals(codec, f.sampleMimeType)) chosen.add(i);
                }
                if (side <= most) {
                    wide = Math.max(wide, f.width);
                    high = Math.max(high, f.height);
                }
            }
            if (!chosen.isEmpty()) next.addOverride(new TrackSelectionOverride(group.getMediaTrackGroup(), chosen));
        }
        // Until the pictures are known, as for a 16:9 one either way up.
        if (most > 0) next.setMaxVideoSize(wide > 0 ? wide : most * 16 / 9, high > 0 ? high : most * 16 / 9);
        TrackSelectionParameters chosen = next.build();
        if (!chosen.equals(now)) player.setTrackSelectionParameters(chosen);
        PlaybackParameters pace = new PlaybackParameters(wished.optInt("speed", 100) / 100f,
                (float) Math.pow(2, wished.optInt("pitch") / 12.0));
        if (!pace.equals(player.getPlaybackParameters())) player.setPlaybackParameters(pace);
    }
}
