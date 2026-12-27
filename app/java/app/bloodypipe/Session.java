package app.bloodypipe;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.media3.common.ForwardingSimpleBasePlayer;
import androidx.media3.common.Player;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import java.util.List;

/**
 * Keeps a video going outside the app, with its notification, the lock screen's controls and the buttons of headsets.
 * There is one while a video is open, following whichever player plays it.
 */
public final class Session extends MediaSessionService {
    private static Session it;
    private MediaSession session;
    /** Whether its buttons are those of a queue. */
    private boolean queued;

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

    /** A queue may have come or gone: the buttons change where they are. */
    static void turned() {
        if (it == null || it.queued == Playback.outside().queued()) return;
        it.queued = !it.queued;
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
        queued = player.queued();
        session = new MediaSession.Builder(this, player).setSessionActivity(back).setMediaButtonPreferences(buttons()).build();
        addSession(session);
        it = this;
    }

    private List<CommandButton> buttons() {
        return queued ? List.of(
                button(CommandButton.ICON_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS, R.string.previous),
                button(CommandButton.ICON_NEXT, Player.COMMAND_SEEK_TO_NEXT, R.string.next))
                : List.of(
                button(CommandButton.ICON_SKIP_BACK_10, Player.COMMAND_SEEK_BACK, R.string.back_10),
                button(CommandButton.ICON_SKIP_FORWARD_10, Player.COMMAND_SEEK_FORWARD, R.string.forward_10));
    }

    private CommandButton button(int icon, int command, int name) {
        return new CommandButton.Builder(icon).setPlayerCommand(command).setDisplayName(getString(name)).build();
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

    /** The player as the lock screen and headsets see it: with a queue it has a next and a previous, which Blood plays. */
    static final class Outside extends ForwardingSimpleBasePlayer {
        private boolean queued;
        /** Whether the video is still on its way, and whether a button outside the app said to wait with it. */
        private boolean coming, held;

        Outside(Player player, boolean held) {
            super(player);
            this.held = held;
        }

        boolean queued() {
            return queued;
        }

        void queued(boolean now) {
            if (now == queued) return;
            queued = now;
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

        @Override protected State getState() {
            State state = super.getState();
            if (!queued && !coming) return state;
            State.Builder as = state.buildUpon();
            if (queued) as.setAvailableCommands(state.availableCommands.buildUpon()
                    .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS).build());
            // Said to be filling while the address is fetched: only then Media3 puts the service in front, and only an app in
            // front of Android may still make a sound once the screen is locked.
            if (coming) as.setPlayerError(null).setPlaybackState(Player.STATE_BUFFERING)
                    .setPlayWhenReady(!held, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST);
            return as.build();
        }

        @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean on) {
            if (!coming) return super.handleSetPlayWhenReady(on);
            held = !on;
            // One that failed may sound again from its old address while the new one is fetched.
            if (!on) getPlayer().pause();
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
