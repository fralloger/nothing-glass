package app.glass.wallpaper;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * A newer version published on GitHub. Android itself checks that the downloaded APK is
 * signed with the same key as the installed app, and asks the user before installing.
 */
final class Update {
    private static final String LATEST =
            "https://api.github.com/repos/fralloger/nothing-glass/releases/latest";

    final String version;
    private final String url;

    private Update(String version, String url) {
        this.version = version;
        this.url = url;
    }

    static String installedVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Asks GitHub; returns null if this is already the latest version. Blocks. */
    static Update check(Context c) throws Exception {
        HttpURLConnection connection = open(LATEST);
        String body;
        try (InputStream in = connection.getInputStream()) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        JSONObject release = new JSONObject(body);
        String version = release.getString("tag_name").replaceFirst("^v", "");
        if (!Version.isNewer(version, installedVersion(c))) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (asset.getString("name").endsWith(".apk")) {
                return new Update(version, asset.getString("browser_download_url"));
            }
        }
        return null;
    }

    /** Downloads the APK and hands it to the system installer. Blocks. */
    void install(Context c) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = open(url).getInputStream();
                 OutputStream out = session.openWrite("update.apk", 0, -1)) {
                in.transferTo(out);
                session.fsync(out);
            }
            // mutable, because the system adds the result to this intent
            PendingIntent result = PendingIntent.getBroadcast(c, id, new Intent(c, UpdateReceiver.class),
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            session.commit(result.getIntentSender());
        } catch (IOException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", "nothing-glass");
        if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            throw new IOException("HTTP " + connection.getResponseCode());
        }
        return connection;
    }
}
