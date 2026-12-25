package app.bloodypipe;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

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
        if (it == null) context.startService(new Intent(context, Session.class));
        else if (it.session.getPlayer() != player) {
            it.session.setPlayer(player);
            turned();
        }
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

        Outside(Player player) {
            super(player);
        }

        boolean queued() {
            return queued;
        }

        void queued(boolean now) {
            if (now == queued) return;
            queued = now;
            invalidateState();
        }

        @Override protected State getState() {
            State state = super.getState();
            if (!queued) return state;
            return state.buildUpon().setAvailableCommands(state.availableCommands.buildUpon()
                    .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS).build()).build();
        }

        @Override protected ListenableFuture<?> handleSeek(int item, long position, int command) {
            if (queued && (command == Player.COMMAND_SEEK_TO_NEXT || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) Brain.it.tell("next");
            else if (queued && (command == Player.COMMAND_SEEK_TO_PREVIOUS || command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) Playback.previous();
            else return super.handleSeek(item, position, command);
            return Futures.immediateVoidFuture();
        }
    }
}
