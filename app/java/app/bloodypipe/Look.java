package app.bloodypipe;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

/**
 * The look Blood last asked for, kept here too as a screen has its colours before Blood has started. Every look is a
 * file of colours. Android picks one by day or night, and those that are neither by a kind of device that no phone is.
 */
final class Look {
    private Look() {}

    static String now(Context context) {
        return kept(context).getString("look", "blood");
    }

    /** What a screen's own configuration is overridden with. */
    static Configuration of(Context context) {
        Configuration c = new Configuration();
        c.uiMode = switch (now(context)) {
            case "phone" -> 0;
            case "light" -> Configuration.UI_MODE_NIGHT_NO;
            case "dark" -> Configuration.UI_MODE_NIGHT_YES;
            case "black" -> Configuration.UI_MODE_TYPE_APPLIANCE | Configuration.UI_MODE_NIGHT_YES;
            default -> Configuration.UI_MODE_TYPE_DESK | Configuration.UI_MODE_NIGHT_YES;
        };
        return c;
    }

    static void change(Activity screen, String look) {
        // At once: Android may end the app before it is written.
        kept(screen).edit().putString("look", look).commit();
        if (Build.VERSION.SDK_INT >= 31) {
            screen.getSplashScreen().setSplashScreenTheme(switch (look) {
                case "phone" -> R.style.Splash_Phone;
                case "light" -> R.style.Splash_Light;
                case "dark" -> R.style.Splash_Dark;
                case "black" -> R.style.Splash_Black;
                default -> R.style.App;
            });
        }
        screen.recreate();
    }

    private static SharedPreferences kept(Context context) {
        return context.getSharedPreferences("look", Context.MODE_PRIVATE);
    }
}
