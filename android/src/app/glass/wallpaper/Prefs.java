package app.glass.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** Settings shared by the wallpaper, the tile, the widget and the app screen. */
final class Prefs {
    static final String ENABLED = "enabled";
    static final String TYPE = "type";
    static final String RIBS = "ribs";
    static final String REFRACTION = "refraction";
    static final String LIGHT = "light";
    static final String DOUBLE_TAP = "double_tap";
    static final String SCROLL = "scroll";
    /** Reflection that moves with the tilt of the phone; on by default. */
    static final String GLINT = "glint";
    /** Show or hide the glass at once on unlock instead of animating; off by default. */
    static final String INSTANT_UNLOCK = "instant_unlock";
    /** Where the glass shows: one of the WHERE_ values. */
    static final String WHERE = "where";
    static final int WHERE_EVERYWHERE = 0;
    static final int WHERE_HOME = 1;
    static final int WHERE_LOCK = 2;
    /** Minutes between picture changes, 0 = never. */
    static final String INTERVAL = "interval";
    /** Id of the picture on screen. */
    static final String CURRENT = "current";
    /** When that picture was put on screen, ms. */
    static final String SHOWN_SINCE = "shown_since";
    /** Changes every time the picture on screen changes. */
    static final String IMAGE = "image";

    static final float DEFAULT_RIBS = 29.3f;
    static final float DEFAULT_REFRACTION = 1f;
    static final float DEFAULT_LIGHT = 1f;

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("glass", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return get(c).getBoolean(ENABLED, true);
    }

    /** The only way to switch the effect: it also keeps the widget in step. */
    static void setEnabled(Context c, boolean on) {
        get(c).edit().putBoolean(ENABLED, on).apply();
        GlassWidget.updateAll(c);
    }

    /** A newly picked picture that has not been confirmed in the crop screen yet. */
    static File pickedFile(Context c) {
        return new File(c.getFilesDir(), "picked.img");
    }
}
