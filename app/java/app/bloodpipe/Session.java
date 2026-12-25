package app.bloodpipe;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.media3.common.Player;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import java.util.List;

/**
 * Keeps a video going outside the app, with its notification, the lock screen's controls and the buttons of headsets.
 * There is one while a video is open, following whichever player plays it.
 */
public final class Session extends MediaSessionService {
    private static Session it;
    private MediaSession session;

    static void follow(Context context, Player player) {
        if (it == null) context.startService(new Intent(context, Session.class));
        else it.session.setPlayer(player);
    }

    /** The video was closed. */
    static void end(Context context) {
        if (it != null) it.release();
        context.stopService(new Intent(context, Session.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        Player player = Playback.player();
        // Closed before this came to be.
        if (player == null) {
            stopSelf();
            return;
        }
        // Back into the app as it was left.
        PendingIntent back = PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player).setSessionActivity(back).setMediaButtonPreferences(List.of(
                button(CommandButton.ICON_SKIP_BACK_10, Player.COMMAND_SEEK_BACK, R.string.back_10),
                button(CommandButton.ICON_SKIP_FORWARD_10, Player.COMMAND_SEEK_FORWARD, R.string.forward_10))).build();
        addSession(session);
        it = this;
    }

    private CommandButton button(int icon, int command, int name) {
        return new CommandButton.Builder(icon).setPlayerCommand(command).setDisplayName(getString(name)).build();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo controller) {
        return session;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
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
}
