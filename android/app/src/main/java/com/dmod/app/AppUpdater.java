package com.dmod.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * App (APK) updates from the repo's latest GitHub release. Only needed when the Java side or
 * loader.js changes; mod.css and mod.js update live through ModSync instead.
 *
 * update.json (made by the GitHub build): {"versionCode": 3, "versionName": "1.3", "url": "..."}
 */
public class AppUpdater {

    private final Context ctx;
    private String apkUrl;

    public AppUpdater(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public static boolean enabled() {
        return !BuildConfig.UPDATE_URL.isEmpty();
    }

    /** Returns the new version's name, or null if this is the newest. Call off the main thread. */
    public String check() throws Exception {
        JSONObject info = new JSONObject(new String(download(BuildConfig.UPDATE_URL), StandardCharsets.UTF_8));
        if (info.optInt("versionCode") <= BuildConfig.VERSION_CODE) return null;
        apkUrl = info.optString("url");
        return info.optString("versionName");
    }

    /** Downloads the new APK and opens Android's "update this app?" screen. Call off the main thread. */
    public void install() throws Exception {
        if (apkUrl == null || apkUrl.isEmpty()) throw new IOException("No update found");
        byte[] apk = download(apkUrl);

        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (OutputStream out = session.openWrite("DiscordMod.apk", 0, apk.length)) {
                out.write(apk);
                session.fsync(out);
            }
            Intent done = new Intent(ctx, InstallReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, done,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
            session.commit(pi.getIntentSender());
        }
    }

    private static byte[] download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(60_000);
        c.setInstanceFollowRedirects(true);   // GitHub release links redirect to a download server
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            return ModSync.readAll(c.getInputStream());
        } finally {
            c.disconnect();
        }
    }
}
