package app.glass.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The user's pictures. Each one is files/pictures/ID.src (original) and, once cropped,
 * ID.img (what is shown). Also decides when it is time for the next one.
 */
final class Library {
    /** Choices for how often the picture changes, in minutes; 0 = never. */
    static final int[] INTERVALS = {0, 1, 5, 10, 15, 30, 60, 120, 180, 360, 720, 1440, 4320, 10080};

    private static File dir(Context c) {
        File dir = new File(c.getFilesDir(), "pictures");
        dir.mkdirs();
        return dir;
    }

    static File source(Context c, String id) {
        return new File(dir(c), id + ".src");
    }

    static File cropped(Context c, String id) {
        return new File(dir(c), id + ".img");
    }

    static File shown(Context c, String id) {
        File cropped = cropped(c, id);
        return cropped.exists() ? cropped : source(c, id);
    }

    static synchronized List<String> ids(Context c) {
        migrate(c);
        List<String> ids = new ArrayList<>();
        String[] names = dir(c).list();
        if (names != null) {
            for (String name : names) {
                if (name.endsWith(".src")) ids.add(name.substring(0, name.length() - 4));
            }
        }
        Collections.sort(ids);
        return ids;
    }

    /** Id of the picture on screen, or null if there are none. */
    static String current(Context c) {
        List<String> ids = ids(c);
        String id = Prefs.get(c).getString(Prefs.CURRENT, null);
        if (ids.contains(id)) return id;
        return ids.isEmpty() ? null : ids.get(0);
    }

    static synchronized String newId(Context c) {
        long time = System.currentTimeMillis();
        while (source(c, Long.toString(time)).exists()) time++;
        return Long.toString(time);
    }

    static void select(Context c, String id) {
        long now = System.currentTimeMillis();
        Prefs.get(c).edit()
                .putString(Prefs.CURRENT, id)
                .putLong(Prefs.SHOWN_SINCE, now)
                .putLong(Prefs.IMAGE, now)
                .apply();
    }

    static void next(Context c) {
        List<String> ids = ids(c);
        if (ids.size() < 2) return;
        select(c, ids.get((ids.indexOf(current(c)) + 1) % ids.size()));
    }

    static void remove(Context c, String id) {
        List<String> before = ids(c);
        boolean wasCurrent = id.equals(current(c));
        source(c, id).delete();
        cropped(c, id).delete();
        Prefs.get(c).edit().remove(cropKey(id)).apply();
        if (!wasCurrent) return;
        List<String> left = ids(c);
        if (left.isEmpty()) {
            Prefs.get(c).edit().remove(Prefs.CURRENT).putLong(Prefs.IMAGE, System.currentTimeMillis()).apply();
        } else {
            select(c, left.get(Math.max(0, Math.min(before.indexOf(id), left.size() - 1))));
        }
    }

    /** Milliseconds until the next change, or -1 if the picture does not change. */
    static long millisUntilNext(Context c) {
        int minutes = Prefs.get(c).getInt(Prefs.INTERVAL, 0);
        if (minutes <= 0 || ids(c).size() < 2) return -1;
        long period = minutes * 60_000L;
        long left = Prefs.get(c).getLong(Prefs.SHOWN_SINCE, 0) + period - System.currentTimeMillis();
        // more than a whole period left means the clock was turned back
        return left <= 0 || left > period ? 0 : left;
    }

    static void advanceIfDue(Context c) {
        if (millisUntilNext(c) == 0) next(c);
    }

    private static String cropKey(String id) {
        return "crop_" + id;
    }

    static void saveCrop(Context c, String id, CropState s) {
        String value = s.quarter + " " + s.fine + " " + s.zoom + " "
                + s.cx / s.imageWidth + " " + s.cy / s.imageHeight;
        Prefs.get(c).edit().putString(cropKey(id), value).apply();
    }

    static void restoreCrop(Context c, String id, CropState s) {
        String value = Prefs.get(c).getString(cropKey(id), null);
        if (value == null) return;
        try {
            String[] v = value.split(" ");
            s.quarter = Integer.parseInt(v[0]);
            s.fine = Float.parseFloat(v[1]);
            s.zoom = Float.parseFloat(v[2]);
            // stored as fractions, so they do not depend on the decoded size
            s.cx = Float.parseFloat(v[3]) * s.imageWidth;
            s.cy = Float.parseFloat(v[4]) * s.imageHeight;
        } catch (RuntimeException e) {
            s.reset();
        }
    }

    /** Version 1.x kept a single picture; turn it into the first entry. */
    private static void migrate(Context c) {
        File old = new File(c.getFilesDir(), "wallpaper.img");
        if (!old.exists()) return;
        File oldSource = new File(c.getFilesDir(), "source.img");
        String id = newId(c);
        SharedPreferences prefs = Prefs.get(c);
        SharedPreferences.Editor edit = prefs.edit().putString(Prefs.CURRENT, id);
        if (oldSource.exists() && oldSource.renameTo(source(c, id))) {
            old.renameTo(cropped(c, id));
            if (prefs.contains("crop_zoom")) {
                edit.putString(cropKey(id), prefs.getInt("crop_quarter", 0) + " "
                        + prefs.getFloat("crop_fine", 0f) + " " + prefs.getFloat("crop_zoom", 1f) + " "
                        + prefs.getFloat("crop_x", 0.5f) + " " + prefs.getFloat("crop_y", 0.5f));
            }
        } else {
            old.renameTo(source(c, id));
        }
        edit.apply();
    }
}
