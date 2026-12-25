package app.bloodypipe;

import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;

/** This window's brightness and the player's own volume, as a finger sets them in fullscreen. The phone's volume stays as it is. */
final class Levels {
    /** Backlight and sound go by this power of what is shown: eye and ear tell the low steps far better than the high ones. */
    private static final float CURVE = 2;
    private static final float OWN = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    /** The brightness chosen for fullscreen, kept while the app runs. */
    private static float chosen = OWN;

    private final Window window;
    private final Gauge gauge;
    /** Whether the finger is at the volume, and where it has come, 0 to 1. */
    private boolean sound;
    private float level;

    Levels(Window window, Gauge gauge) {
        this.window = window;
        this.gauge = gauge;
    }

    /** In fullscreen the chosen brightness, else the phone's own again. */
    static void full(Window window, boolean on) {
        light(window, on ? chosen : OWN);
    }

    /** A finger begins, at the volume or else the brightness. */
    void begin(boolean volume) {
        sound = volume;
        if (sound) {
            level = (float) Math.pow(Playback.loud(), 1 / CURVE);
        } else {
            float now = window.getAttributes().screenBrightness;
            // The phone's own: from what its setting says.
            if (now < 0) now = Settings.System.getInt(gauge.getContext().getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
            level = (float) Math.pow(Math.min(1, now), 1 / CURVE);
        }
        say();
    }

    /** @param by up, as a part of the whole range */
    void move(float by) {
        level = Math.max(0, Math.min(1, level + by));
        if (sound) {
            Playback.loud((float) Math.pow(level, CURVE));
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
        int percent = Math.round(100 * level);
        if (sound) gauge.show(percent == 0 ? R.drawable.muted : R.drawable.speaker, level, Integer.toString(percent), true);
        else gauge.show(R.drawable.sun, level, level == 0 ? gauge.getContext().getString(R.string.auto) : Integer.toString(percent), false);
    }

    private static void light(Window window, float brightness) {
        WindowManager.LayoutParams all = window.getAttributes();
        if (all.screenBrightness == brightness) return;
        all.screenBrightness = brightness;
        window.setAttributes(all);
    }
}
