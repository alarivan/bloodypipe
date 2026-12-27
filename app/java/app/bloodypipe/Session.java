package app.bloodypipe;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.media3.common.ForwardingSimpleBasePlayer;
import androidx.media3.common.Player;
import androidx.media3.session.CommandButton;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps a video going outside the app, with its notification, the lock screen's controls and the buttons of headsets.
 * There is one while a video is open, following whichever player plays it.
 */
public final class Session extends MediaSessionService {
    private static Session it;
    private MediaSession session;
    /** The ways through a queue its buttons offer: 1 back, 2 on. */
    private int ways;

    static void follow(Context context, Outside player) {
        if (it == null) {
            // Android refuses it while the app is not in front, as with the screen asleep: the next look at the app, or the
            // next press of play, asks again.
            try {
                context.startService(new Intent(context, Session.class));
            } catch (IllegalStateException e) {
                Log.w("Bloodypipe", "no session yet", e);
            }
        } else if (it.session.getPlayer() != player) {
            it.session.setPlayer(player);
            turned();
        }
    }

    /**
     * Whether there is one that may sound unseen: put in front of Android, or there already for a video that did not have
     * to be waited for.
     */
    static boolean front() {
        return it != null && (it.isPlaybackOngoing() || !Playback.outside().coming());
    }

    /** A queue may have come or gone, or reached an end: the buttons change where they are. */
    static void turned() {
        if (it == null || it.ways == Playback.outside().ways()) return;
        it.ways = Playback.outside().ways();
        it.session.setMediaButtonPreferences(it.buttons());
    }

    /** The video was closed. */
    static void end(Context context) {
        if (it != null) it.release();
        context.stopService(new Intent(context, Session.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        Outside player = Playback.outside();
        // Closed before this came to be.
        if (player == null) return;
        // Back into the app as it was left.
        PendingIntent back = PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        ways = player.ways();
        // Where the notification has room for all, "previous" stands first; where it has three, those are back 10, play and
        // forward 10, by their places.
        setMediaNotificationProvider(new DefaultMediaNotificationProvider(this) {
            @Override protected ImmutableList<CommandButton> getMediaButtons(MediaSession session, Player.Commands commands,
                    ImmutableList<CommandButton> preferences, boolean pause) {
                // Its own list, not what the session makes of it: while a video loads that says back and forward are off,
                // and "previous" and "next" would be put in their places too.
                List<CommandButton> all = new ArrayList<>(super.getMediaButtons(session, commands, ImmutableList.copyOf(buttons()), pause));
                for (int i = 1; i < all.size(); i++) {
                    if (all.get(i).icon == CommandButton.ICON_PREVIOUS) all.add(0, all.remove(i));
                }
                return ImmutableList.copyOf(all);
            }
        });
        session = new MediaSession.Builder(this, player).setSessionActivity(back).setMediaButtonPreferences(buttons())
                // What Outside says below is then what the system shows.
                .setShowPlayButtonIfPlaybackIsSuppressed(false).build();
        addSession(session);
        it = this;
    }

    /** Back and forward beside play, always; a queue's "previous" and "next" further out, where it has one. */
    private List<CommandButton> buttons() {
        List<CommandButton> all = new ArrayList<>(List.of(
                button(CommandButton.ICON_SKIP_BACK_10, Player.COMMAND_SEEK_BACK, R.string.back_10, CommandButton.SLOT_BACK),
                button(CommandButton.ICON_SKIP_FORWARD_10, Player.COMMAND_SEEK_FORWARD, R.string.forward_10, CommandButton.SLOT_FORWARD)));
        if ((ways & 1) != 0) all.add(button(CommandButton.ICON_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS, R.string.previous, CommandButton.SLOT_OVERFLOW));
        if ((ways & 2) != 0) all.add(button(CommandButton.ICON_NEXT, Player.COMMAND_SEEK_TO_NEXT, R.string.next, CommandButton.SLOT_OVERFLOW));
        return all;
    }

    private CommandButton button(int icon, int command, int name, int slot) {
        return new CommandButton.Builder(icon).setPlayerCommand(command).setDisplayName(getString(name)).setSlots(slot).build();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controller) {
        return session;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (session == null) stopSelf();
        // A process started anew has no video to go on with.
        return START_NOT_STICKY;
    }

    /** Swiped away from the recent apps: the video is closed. */
    @Override public void onTaskRemoved(Intent root) {
        Brain.it.tell("close");
    }

    @Override public void onDestroy() {
        release();
        super.onDestroy();
    }

    private void release() {
        if (session == null) return;
        session.release();
        session = null;
        it = null;
    }

    /** The player as the lock screen and headsets see it: in a queue its next and previous are Blood's to play. */
    static final class Outside extends ForwardingSimpleBasePlayer {
        private boolean queued;
        private int ways;
        /** Whether the video is still on its way, and whether a button outside the app said to wait with it. */
        private boolean coming, held;
        /** Whether it waits for the network. */
        private boolean waits;

        Outside(Player player, boolean held) {
            super(player);
            this.held = held;
        }

        boolean queued() {
            return queued;
        }

        /** The ways through the queue there are to go: 1 back, 2 on; none without a queue. */
        int ways() {
            return ways;
        }

        void queued(boolean now, int to) {
            if (now == queued && to == ways) return;
            queued = now;
            ways = to;
            invalidateState();
        }

        boolean coming() {
            return coming;
        }

        void coming(boolean now) {
            // What was said while waiting is used up once there is nothing more to wait for.
            if (!now) held = false;
            if (now == coming) return;
            coming = now;
            invalidateState();
        }

        boolean held() {
            return held;
        }

        void waits(boolean now) {
            if (now == waits) return;
            waits = now;
            invalidateState();
        }

        /** A call began or ended, which says other things of the same player. */
        void changed() {
            invalidateState();
        }

        @Override protected State getState() {
            State state = super.getState();
            boolean call = Playback.inCall();
            boolean shortly = state.playWhenReady && state.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE;
            if (!queued && !coming && !waits && !call && !shortly) return state;
            State.Builder as = state.buildUpon();
            // A headset's "previous" is there at the first of a queue too, and goes to the video's start.
            if (queued) as.setAvailableCommands(state.availableCommands.buildUpon().add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .addIf(Player.COMMAND_SEEK_TO_NEXT, (ways & 2) != 0).build());
            // Said to be filling while the address is fetched: only then Media3 puts the service in front, and only an app in
            // front of Android may still make a sound once the screen is locked.
            // Waiting for the network, or in a call: what it is set to, on a button that can be tapped, and a line that
            // stands still, which is what Android shows of one that is ready but held.
            if (waits || call && !coming) as.setPlayerError(null).setPlaybackState(Player.STATE_READY)
                    .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
                    .setPlayWhenReady(coming ? !held : state.playWhenReady || call && Playback.after(), Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST);
            else if (coming) as.setPlayerError(null).setPlaybackState(Player.STATE_BUFFERING)
                    .setPlayWhenReady(!held, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST);
            // Held for a moment by another sound: "play", which asks for it again.
            else if (shortly) as.setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST);
            return as.build();
        }

        @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean on) {
            if (coming || waits) {
                held = !on;
                // Nothing is prepared, so this makes no sound; it says what the buttons show, in the app too.
                getPlayer().setPlayWhenReady(on);
            } else if (Playback.inCall()) Playback.later(on);
            else return super.handleSetPlayWhenReady(on);
            invalidateState();
            return Futures.immediateVoidFuture();
        }

        @Override protected ListenableFuture<?> handleSeek(int item, long position, int command) {
            if (queued && (command == Player.COMMAND_SEEK_TO_NEXT || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) Brain.it.tell("next");
            else if (queued && (command == Player.COMMAND_SEEK_TO_PREVIOUS || command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) Playback.previous();
            // Nothing to move in yet.
            else if (!coming) return super.handleSeek(item, position, command);
            return Futures.immediateVoidFuture();
        }
    }
}
