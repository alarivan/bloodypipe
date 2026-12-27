package app.bloodypipe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONObject;

/**
 * Keeps the app going while something is downloading or waits to, with a quiet notification: what, how far, and pause.
 * The fetching itself is {@link Downloads}'.
 */
public final class Downloader extends Service {
    /** Media3 has 1001 for the video's. */
    private static final int ID = 2;
    private static final String CHANNEL = "downloads", PAUSE = "pause";
    // Main thread only.
    private static Downloader it;
    private static boolean starting;
    /** Blood's last word on what is fetched. */
    private static JSONObject latest;
    /** What the notification says now. */
    private String said = "";
    /** With the screen off the phone would sleep over the fetching. */
    private PowerManager.WakeLock awake;

    /**
     * Whether {@code fetch} has its service. Android lets one start only while the app is seen, and for some hours a day.
     */
    static boolean follow(Context app, JSONObject fetch) {
        latest = fetch;
        if (it != null) it.update();
        else if (fetch != null && !starting) {
            try {
                app.startForegroundService(new Intent(app, Downloader.class));
                starting = true;
            } catch (IllegalStateException e) {
                Log.w("Bloodypipe", "no service", e);
            }
        }
        return it != null || starting;
    }

    /** Says that a file is there, to whoever is not looking; a tap opens the app. */
    static void done(Context app, long id, String title) {
        PendingIntent back = PendingIntent.getActivity(app, 0, app.getPackageManager().getLaunchIntentForPackage(app.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        app.getSystemService(NotificationManager.class).notify("done", (int) id, new Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.down)
                .setContentTitle(title).setContentText(app.getString(R.string.downloaded)).setContentIntent(back).setAutoCancel(true).build());
    }

    @Override public void onCreate() {
        super.onCreate();
        it = this;
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.downloads), NotificationManager.IMPORTANCE_LOW));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bloodypipe:downloads");
        awake.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        starting = false;
        if (intent != null && PAUSE.equals(intent.getAction())) {
            Brain.it.tell("pause");
            return START_NOT_STICKY;
        }
        try {
            // Also when it is over already: Android insists once it was asked to start.
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } catch (IllegalStateException e) {
            Log.w("Bloodypipe", "no notification", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        // Again after one that was over, which Android may answer with the same service.
        it = this;
        update();
        // A process started anew goes on once the app is opened.
        return START_NOT_STICKY;
    }

    private void update() {
        if (latest == null) {
            end();
            return;
        }
        // Not while it only waits for a network. Renewed with every report.
        if (latest.optLong("id") != 0) awake.acquire(10 * 60_000);
        else if (awake.isHeld()) awake.release();
        String now = latest.optString("title") + latest.optString("line");
        if (now.equals(said)) return;
        said = now;
        getSystemService(NotificationManager.class).notify(ID, notification());
    }

    private Notification notification() {
        JSONObject fetch = latest != null ? latest : new JSONObject();
        PendingIntent back = PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause = PendingIntent.getService(this, 0, new Intent(this, Downloader.class).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder made = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.down)
                .setContentTitle(fetch.optString("title")).setContentText(fetch.optString("line")).setContentIntent(back)
                .setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.pause), pause).build());
        long size = fetch.optLong("size"), got = fetch.optLong("got");
        // Without a known size, or while the file is made of what came, it only shows that something goes on.
        boolean unknown = got >= size;
        if (fetch.optLong("id") != 0) made.setProgress(1000, unknown ? 0 : (int) (got * 1000 / size), unknown);
        if (Build.VERSION.SDK_INT >= 31) made.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return made.build();
    }

    /** What comes after starts it anew. */
    private void end() {
        it = null;
        said = "";
        stopSelf();
    }

    /**
     * Android 15 gives such a service six hours a day. While one is fetched, that and what waits behind it are paused;
     * while all only wait they stay so, and go on when the app is opened.
     */
    @Override public void onTimeout(int startId, int type) {
        if (latest != null && latest.optLong("id") != 0) Brain.it.tell("pause");
        end();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    /** Swiped away from the recent apps, with no video's service to hear it. */
    @Override public void onTaskRemoved(Intent root) {
        Brain.it.tell("close");
    }

    @Override public void onDestroy() {
        if (awake.isHeld()) awake.release();
        it = null;
        super.onDestroy();
    }
}
