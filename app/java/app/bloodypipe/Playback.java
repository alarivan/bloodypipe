package app.bloodypipe;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.FilteringMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * The one player. It belongs to the process, so a screen drawn anew finds its video still playing, and sound goes on
 * without one. It tells Blood what it finds in a video and does as Blood wishes. Main thread only.
 */
final class Playback {
    /** What YouTube names its qualities by. */
    private static final int[] HEIGHTS = {144, 240, 360, 480, 720, 1080, 1440, 2160, 4320};

    /** How often Blood hears how far it is. */
    private static final int TELL_MS = 10_000;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable telling = () -> tellPlace(false);
    private static Context app;
    private static ExoPlayer player;
    /** The same as the lock screen and headsets see it. */
    private static Session.Outside outside;
    /** How often this video was sent back to its start. */
    private static long rewound;
    /** Whether a screen is there to see the picture. Read on the player's thread too. */
    private static volatile boolean seen;
    /** Which opening of a video is played; 0 for none. */
    private static long opened;
    private static String playing = "";
    /** Whether Blood takes the video as resting, over or given up, and has not heard that it was set going again. */
    private static boolean rested;
    /** Whether Blood gave the video up. */
    private static boolean failed;
    /** Whether it only waits, from before the app ended: nothing is loaded, and nothing stands outside the app. */
    private static boolean kept;
    /** Whether Blood waits to play it: the buttons show what it is set to, and change that. */
    private static boolean waits;
    private static final Runnable waking = () -> Brain.it.tell("tick");
    /** Whether it waited for the network since it last began to play, when much may have changed around it. */
    private static boolean waited;
    /** What sounded already when that wait began, which the video played along with: other sound, and a voice chat. */
    private static boolean musicBefore, chatBefore;
    /** Whether it is to go on once a call is over, which "play" said during it. */
    private static boolean after;
    /** How often Blood said the sleep timer ran out. */
    private static long slept;
    /** What Blood last heard of this video. */
    private static String told = "";
    /** What Blood last wished; null before it did. */
    private static JSONObject wished;
    private static boolean watching;
    /** How loud it plays within the phone's volume, 0 to 1; kept from video to video while the app runs. */
    private static float loud = 1;

    private static final Player.Listener listener = new Player.Listener() {
        @Override public void onEvents(Player p, Player.Events events) {
            if (!events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_VIDEO_SIZE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) return;
            tell();
            apply();
        }

        // Told apart from loading: the sleep timer pauses only what was set to play.
        @Override public void onPlayWhenReadyChanged(boolean on, int reason) {
            // Playing by itself, there is nothing left to begin once the call is over.
            if (on) after = rested = false;
            sounds(on);
        }

        // Every ten seconds, and where it stops.
        @Override public void onIsPlayingChanged(boolean on) {
            main.removeCallbacks(telling);
            if (on) main.postDelayed(telling, TELL_MS);
            else tellPlace(true);
            // Tried again, or played over from its end, it was set to play all along: the sleep timer has to know.
            if (on && rested) {
                rested = false;
                sounds(true);
            }
            // Android may have ended the service while the video rested.
            if (on && seen) Session.follow(app, outside);
        }

        // A button outside the app set one going that Blood gave up: it gets a new address.
        @Override public void onPlaybackStateChanged(int now) {
            if (failed && now == Player.STATE_BUFFERING) Brain.it.tell("again");
            if (now != Player.STATE_ENDED) return;
            rested = true;
            // The next one is asked for while nothing plays.
            if (outside.queued()) stayAwake();
            Brain.it.tell("ended", "", opened);
        }

        // Moved while it rests: nothing else would tell.
        @Override public void onPositionDiscontinuity(Player.PositionInfo from, Player.PositionInfo to, int why) {
            if (why == Player.DISCONTINUITY_REASON_SEEK && !player.isPlaying()) tellPlace(true);
        }

        @Override public void onPlayerError(PlaybackException error) {
            // Nothing was given to it yet: a button outside the app set it going.
            if (playing.isEmpty()) return;
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                // Paused for longer than a live stream looks back: on from now.
                player.seekToDefaultPosition();
                player.prepare();
            } else if (error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED) {
                // Paused in the background, Android took the decoder for another app: a new one.
                player.prepare();
            } else Brain.it.tell("broken", playing.startsWith("content:") ? Store.trouble(app, Uri.parse(playing)) : "");
        }
    };

    private static final Set<Integer> HEADPHONES = Set.of(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID);

    private Playback() {}

    /** The player of the video open, or null. */
    static ExoPlayer player() {
        return player;
    }

    static Session.Outside outside() {
        return outside;
    }

    /** "previous": Blood says from how far in it goes back to the start. */
    static void previous() {
        Brain.it.tell("previous", Long.toString(player.getCurrentPosition() / 1000));
    }

    /** Tells Blood whether it is set to sound. */
    static void sounds(boolean on) {
        Brain.it.tell("sounds", on ? "on" : "off", opened);
    }

    static boolean inCall() {
        int mode = app.getSystemService(AudioManager.class).getMode();
        // A voice chat, as in a game, is no call: a video may be watched along with it.
        return mode != AudioManager.MODE_NORMAL && mode != AudioManager.MODE_IN_COMMUNICATION;
    }

    static boolean after() {
        return after;
    }

    /**
     * During a call, play and pause only decide whether it goes on afterwards: nothing may sound now. Paused, it gives
     * up its claim to the sound; to go on after that, the end of the call is waited for, which Android 11 does not tell.
     */
    static void later(boolean on) {
        if (!on) player.pause();
        // One that had ended is set back to its start, to have something to go on with.
        else if (player.getPlaybackState() == Player.STATE_ENDED) {
            player.pause();
            player.seekToDefaultPosition();
        }
        after = on && !player.getPlayWhenReady() && Build.VERSION.SDK_INT >= 31;
        // Meant to sound once the call is over, which the sleep timer has to know.
        sounds(after || player.getPlayWhenReady());
        // A tap in the app may leave the player as it was, and the system shows what was set all the same.
        outside.changed();
    }

    /** Whether it is set to play, as a pause button shows. */
    static boolean on(Player p) {
        // Still on its way, or waiting for the network, what it is set to: nothing sounds either way.
        if (outside.coming()) return !outside.held();
        if (waits) return p.getPlayWhenReady();
        return (p.getPlayWhenReady() || after) && p.getPlaybackState() != Player.STATE_ENDED && p.getPlaybackState() != Player.STATE_IDLE;
    }

    /** The pause button; it begins again at the end of a video, and after a car or a headset stopped it. */
    static void toggle() {
        // Nothing to play yet: the button says to go on once there is, also after a pause from outside.
        if (kept) Brain.it.tell("resume");
        else if (waits || outside != null && outside.coming()) {
            if (on(player)) outside.pause();
            else outside.play();
        }
        else if (player != null && inCall()) later(!on(player));
        else Util.handlePlayPauseButtonAction(player);
    }

    static float loud() {
        return loud;
    }

    static void loud(float now) {
        loud = now;
        if (player != null) player.setVolume(now);
    }

    /** Whether a screen is there to see the picture. */
    static void seen(boolean on) {
        seen = on;
        if (player == null) return;
        apply();
        // There may be none yet: a video opened with the screen asleep got none.
        if (on && !failed && !kept) Session.follow(app, outside);
    }

    static boolean isSeen() {
        return seen;
    }

    /** Plays what Blood says is playing, whether a screen shows it or not; null for nothing. */
    static void follow(Context context, JSONObject now) {
        app = context;
        long id = now == null ? 0 : now.optLong("id");
        kept = id != 0 && now.optString("state").equals("kept");
        waits = id != 0 && now.optBoolean("waits");
        if (id != opened) open(id, now);
        // Also when a broken address is only renewed, as between Wi-Fi and mobile data.
        if (waits && !waited) {
            AudioManager audio = app.getSystemService(AudioManager.class);
            musicBefore = audio.isMusicActive();
            // Not one that had silenced it.
            chatBefore = audio.getMode() == AudioManager.MODE_IN_COMMUNICATION
                    && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE;
        }
        waited |= waits;
        main.removeCallbacks(waking);
        if (id == 0) return;
        if (now.optLong("tick_in") > 0) main.postDelayed(waking, now.optLong("tick_in") * 1000);
        // Before it plays, so it starts as wished.
        wish(now.optJSONObject("wish"));
        queue(now.optJSONObject("queue"));
        if (now.optLong("rewound") != rewound) {
            rewound = now.optLong("rewound");
            player.seekTo(0);
        }
        boolean was = failed;
        failed = now.optString("state").equals("failed");
        // Nothing comes of it: without a queue to go on with there is nothing to keep outside the app.
        if (failed && !was && !outside.queued()) Session.end(app);
        // A file tried again is ready at once, with no wait that would ask for one.
        if (was && !failed) Session.follow(app, outside);
        // Tried again, a file has the address it had.
        // Nothing is waited for any more: tried again, it plays as one opened by hand.
        if (failed) {
            rested = true;
            playing = "";
            waited = false;
        }
        // Asked for anew after it broke: started again even if the address that comes is the one it had.
        if (now.optString("state").equals("loading") && !playing.isEmpty() && player.getPlayerError() != null) playing = "?";
        if (now.optString("state").equals("ready")) play(now);
        boolean coming = playing.isEmpty() && !failed && !kept;
        boolean begins = coming && !outside.coming();
        outside.waits(waits);
        outside.coming(coming);
        // The sleep timer ran out: paused where it is, or, still on its way, to wait there.
        if (now.optLong("slept") != slept) {
            slept = now.optLong("slept");
            after = false;
            if (coming || waits) outside.pause();
            else player.pause();
        }
        if (begins) {
            stayAwake();
            Session.follow(app, outside);
        }
    }

    /** Lets go of the player of the video before, and makes one for the next; none for 0. */
    private static void open(long id, JSONObject now) {
        ExoPlayer old = player;
        if (old != null) {
            tellPlace(true);
            main.removeCallbacks(telling);
            old.removeListener(listener);
        }
        opened = id;
        player = null;
        playing = "";
        told = "";
        failed = false;
        rested = false;
        after = false;
        waited = false;
        wished = null;
        rewound = 0;
        // Paused while waiting for one the queue then left behind: the next one waits too.
        boolean rests = id != 0 && now.optBoolean("passing") && now.optLong("passed") > 0 && outside != null && outside.coming() && outside.held();
        outside = null;
        if (id == 0) Session.end(app);
        else {
            AudioAttributes film = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build();
            // Stops for calls and other apps' sound, and when headphones are pulled out. Plays on with the screen off.
            player = new ExoPlayer.Builder(app, Eye.factory(app)).setAudioAttributes(film, true).setHandleAudioBecomingNoisy(true)
                    .setWakeMode(C.WAKE_MODE_NETWORK).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build();
            player.setVolume(loud);
            player.addListener(listener);
            // Named before there is anything to play, so the notification goes from one video to the next without leaving.
            player.setMediaItem(new MediaItem.Builder().setUri(Uri.EMPTY).setMediaMetadata(about(now)).build());
            outside = new Session.Outside(player, rests);
            ways(now.optJSONObject("queue"));
            if (!kept) Session.follow(app, outside);
        }
        if (old != null) old.release();
    }

    /** With the screen off the phone would sleep over the wait for a video, as from one of a queue to the next. */
    private static void stayAwake() {
        app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bloodypipe:next").acquire(30_000);
    }

    /** What of the queue the player and the session act on; null while there is none. */
    private static void queue(JSONObject queue) {
        player.setRepeatMode(queue != null && queue.optBoolean("looping") ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        ways(queue);
        Session.turned();
    }

    private static void ways(JSONObject queue) {
        outside.queued(queue != null, queue == null ? 0 : (queue.optBoolean("previous") ? 1 : 0) | (queue.optBoolean("next") ? 2 : 0));
    }

    /** What the notification and the lock screen say of it. */
    private static MediaMetadata about(JSONObject now) {
        JSONObject video = now.optJSONObject("video");
        String image = video.optString("image");
        return new MediaMetadata.Builder().setTitle(video.optString("title")).setArtist(video.optString("channel"))
                .setArtworkUri(image.isEmpty() ? null : Uri.parse(image)).build();
    }

    /**
     * Plays the playlist, unless it is the one playing. One opened again goes on where it was, and stays paused if it
     * was. The automatic subtitles stand beside it, each fetched only once it is chosen.
     */
    private static void play(JSONObject now) {
        String url = now.optString("url");
        if (url.equals(playing)) return;
        boolean again = !playing.isEmpty();
        playing = url;
        told = "";
        // A live one goes on from now.
        // Sent back to its start while it was still on its way, it does not go to where it was left.
        long start = player.isCurrentMediaItemLive() ? 0 : player.getCurrentPosition() > 0 ? player.getCurrentPosition()
                : rewound > 0 ? 0 : now.optLong("start") * 1000;
        // The language its sound was made in: without it, the player takes the phone's or any.
        String language = now.optString("language");
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setPreferredAudioLanguage(language.isEmpty() ? null : language).build());
        List<MediaItem.SubtitleConfiguration> beside = new ArrayList<>();
        Set<Uri> files = new HashSet<>();
        JSONArray made = now.optJSONArray("automatic");
        for (int i = 0; i < made.length(); i++) {
            JSONObject caption = made.optJSONObject(i);
            Uri file = Uri.parse(caption.optString("url"));
            files.add(file);
            beside.add(new MediaItem.SubtitleConfiguration.Builder(file).setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(caption.optString("language")).setLabel(caption.optString("name")).build());
        }
        MediaItem item = new MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8)
                .setSubtitleConfigurations(beside).setMediaMetadata(about(now)).build();
        // A downloaded file is read as it is.
        if (url.startsWith("content:")) {
            player.setMediaItem(new MediaItem.Builder().setUri(url).setMediaMetadata(about(now)).build(), start > 0 ? start : C.TIME_UNSET);
        } else {
            DefaultHttpDataSource.Factory net = new DefaultHttpDataSource.Factory().setUserAgent(now.optString("agent"));
            DataSource.Factory from = Subtitles.forgiving(net, files);
            MediaSource all;
            // shortcut: coming back to a live one, the sound still stops for a moment; its two sources would have to agree on
            // where it begins.
            if (now.optLong("length") == 0) all = new DefaultMediaSourceFactory(from).createMediaSource(item);
            else {
                // The picture as a source of its own: out of one for both, the player begins the sound anew when the picture
                // comes back. The subtitles stay with the sound.
                MediaSource.Factory both = new HlsMediaSource.Factory(from).setExtractorFactory(new Clock());
                List<MediaSource> parts = new ArrayList<>(List.of(
                        new FilteringMediaSource(both.createMediaSource(item), Set.of(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)),
                        new FilteringMediaSource(both.createMediaSource(item), C.TRACK_TYPE_VIDEO)));
                // Media3 fetches a file of subtitles only once chosen, but only beside something else: an empty sound.
                if (!beside.isEmpty()) parts.add(new FilteringMediaSource(new DefaultMediaSourceFactory(from).createMediaSource(
                        new MediaItem.Builder().setUri(Subtitles.EMPTY).setSubtitleConfigurations(beside).build()), C.TRACK_TYPE_TEXT));
                all = new MergingMediaSource(parts.toArray(new MediaSource[0]));
            }
            player.setMediaSource(all, start > 0 ? start : C.TIME_UNSET);
        }
        // Unseen and with no service, older Androids would let it sound with nothing to stop it by.
        boolean on = again ? player.getPlayWhenReady() : !outside.held() && (seen || Session.front());
        // Back from a wait, it does not break into a call, or over what has begun to sound meanwhile.
        if (waited && on) {
            AudioManager audio = app.getSystemService(AudioManager.class);
            boolean call = inCall();
            // Nor into a voice chat, which the pause button does not count as a call.
            boolean chat = !chatBefore && audio.getMode() == AudioManager.MODE_IN_COMMUNICATION;
            on = !call && !chat && (musicBefore || !audio.isMusicActive());
            after = call && Build.VERSION.SDK_INT >= 31;
        }
        waited = false;
        player.setPlayWhenReady(on);
        player.prepare();
        // Begun at rest, which changes nothing in a new player and so is not heard by itself.
        if (!on) sounds(after);
    }

    /** Does as {@code wish} says, from now on. */
    private static void wish(JSONObject wish) {
        if (wished != null && wish.toString().equals(wished.toString())) return;
        wished = wish;
        apply();
    }

    /**
     * Tells Blood whether data costs on the phone's network, whether it reaches the internet, or that there is none, at
     * first and whenever that changes.
     */
    static void watch(Context context) {
        if (watching) return;
        watching = true;
        // Android says nothing of headphones taken off while nothing sounds: a video that waits would go on aloud.
        context.getSystemService(AudioManager.class).registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] gone) {
                // Also one set to go on after a call, or still on its way, which the headphones will not be there for.
                if (outside == null || !waited && !after && !outside.coming()) return;
                for (AudioDeviceInfo device : gone) {
                    if (device.isSink() && HEADPHONES.contains(device.getType())) {
                        outside.pause();
                        return;
                    }
                }
            }
        }, main);
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(AudioManager.class).addOnModeChangedListener(context.getMainExecutor(), mode -> {
            // Not when a ringing voice call is answered: only once nothing of a call is left.
            if (after && mode == AudioManager.MODE_NORMAL) {
                after = false;
                if (player != null) player.play();
            }
            if (outside != null) outside.changed();
        });
        context.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            private String last;

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities can) {
                // A mobile network out of reach, as in a tunnel, is kept and only said to be suspended.
                if (!can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)) tell("gone");
                // One with a login page still to pass, or without internet behind it, is not validated.
                else tell((can.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? "" : "metered ")
                        + (can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "" : "unvalidated"));
            }

            @Override public void onLost(Network network) {
                tell("gone");
            }

            private void tell(String now) {
                if (now.equals(last)) return;
                last = now;
                // Back, and a video may have waited for it with the screen off: awake while its address is fetched.
                if (player != null && !now.equals("gone")) stayAwake();
                Brain.it.tell("network", now);
            }
        }, new Handler(Looper.getMainLooper()));
    }

    /** How far the video is and how long, in seconds; a live one has no length. */
    private static void tellPlace(boolean stopped) {
        if (!stopped) main.postDelayed(telling, TELL_MS);
        // Not begun.
        if (player.getCurrentTracks().isEmpty()) return;
        boolean known = !player.isCurrentMediaItemLive() && player.getDuration() != C.TIME_UNSET;
        Brain.it.tell("at", player.getCurrentPosition() / 1000 + " " + (known ? Math.round(player.getDuration() / 1000f) : 0) + (stopped ? " stopped" : ""), opened);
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
        // Unseen, the picture is not fetched. Of a file it stays chosen, only not decoded: there is nothing to save, and to
        // take it in again the player would go back in the sound too.
        TrackSelectionParameters.Builder next = now.buildUpon().clearOverrides().setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !seen && !playing.startsWith("content:"));
        // The longest sides among the pictures within `most`.
        int wide = 0, high = 0;
        // Only the subtitles wished for: the player is never to pick some itself, nor fetch a file not chosen.
        boolean written = false;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            List<Integer> chosen = new ArrayList<>();
            // Of one height one codec: a change between them shows.
            String codec = null;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format f = group.getTrackFormat(i);
                if (group.getType() != C.TRACK_TYPE_VIDEO) {
                    if (f.label != null && f.label.equals(group.getType() == C.TRACK_TYPE_AUDIO ? sound : subtitles)) {
                        chosen.add(i);
                        written |= group.getType() == C.TRACK_TYPE_TEXT;
                    }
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
        TrackSelectionParameters chosen = next.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !written).build();
        if (!chosen.equals(now)) player.setTrackSelectionParameters(chosen);
        PlaybackParameters pace = new PlaybackParameters(wished.optInt("speed", 100) / 100f,
                (float) Math.pow(2, wished.optInt("pitch") / 12.0));
        if (!pace.equals(player.getPlaybackParameters())) player.setPlaybackParameters(pace);
    }
}
