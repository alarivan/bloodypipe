package app.bloodypipe;

import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;

/** This window's brightness and the media volume, as a finger sets them in fullscreen. */
final class Levels {
    /** The backlight goes by this power of what is shown: the eye tells the dim steps far better than the bright ones. */
    private static final float CURVE = 2;
    private static final float OWN = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    /** The brightness chosen for fullscreen, kept while the app runs. */
    private static float chosen = OWN;

    private final Window window;
    private final AudioManager audio;
    private final Gauge gauge;
    /** Whether the finger is at the volume, and where it has come, 0 to 1. */
    private boolean sound;
    private float level;
    /** The volume's step, and how many the phone has. */
    private int step, steps;

    Levels(Window window, Gauge gauge) {
        this.window = window;
        this.gauge = gauge;
        audio = gauge.getContext().getSystemService(AudioManager.class);
    }

    /** In fullscreen the chosen brightness, else the phone's own again. */
    static void full(Window window, boolean on) {
        light(window, on ? chosen : OWN);
    }

    /** A finger begins, at the volume or else the brightness; false where this phone has a fixed volume. */
    boolean begin(boolean volume) {
        sound = volume;
        if (sound) {
            if (audio.isVolumeFixed()) return false;
            steps = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            step = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            level = (float) step / steps;
        } else {
            float now = window.getAttributes().screenBrightness;
            // The phone's own: from what its setting says.
            if (now < 0) now = Settings.System.getInt(gauge.getContext().getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
            level = (float) Math.pow(Math.min(1, now), 1 / CURVE);
        }
        say();
        return true;
    }

    /** @param by up, as a part of the whole range */
    void move(float by) {
        level = Math.max(0, Math.min(1, level + by));
        if (sound) {
            int next = Math.round(level * steps);
            if (next == step) return;
            // Without Android's own panel.
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0);
            // The phone may refuse, or stop on the way, as at its loudest with headphones.
            step = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        } else {
            // All the way down is the way back to the phone's own.
            chosen = level == 0 ? OWN : (float) Math.pow(level, CURVE);
            light(window, chosen);
        }
        say();
    }

    void end() {
        gauge.leave();
    }

    private void say() {
        if (sound) {
            // The steps the phone has, not the finger's way between them.
            float now = (float) step / steps;
            gauge.show(step == 0 ? R.drawable.muted : R.drawable.speaker, now, Integer.toString(Math.round(100 * now)), true);
        } else {
            gauge.show(R.drawable.sun, level, level == 0 ? gauge.getContext().getString(R.string.auto) : Integer.toString(Math.round(100 * level)), false);
        }
    }

    private static void light(Window window, float brightness) {
        WindowManager.LayoutParams all = window.getAttributes();
        if (all.screenBrightness == brightness) return;
        all.screenBrightness = brightness;
        window.setAttributes(all);
    }
}
