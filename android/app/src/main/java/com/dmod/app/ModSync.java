package com.dmod.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps mod.css and mod.js in step with the GitHub repo, live.
 *
 * While the app is open it asks GitHub "has the branch changed?" every 15 seconds.
 * That question uses an ETag, so "no change" answers are tiny and don't count against
 * GitHub's limit of 60 requests an hour. When there is a new commit, the two files are
 * downloaded at that exact commit (never a stale cached copy) and handed to the app,
 * which swaps them into Discord without reloading.
 *
 * The last files downloaded are kept, so the mod works offline and starts instantly.
 * Before anything has been downloaded, the copies built into the app are used.
 */
public class ModSync {

    public interface Listener {
        /** Called on the main thread when mod.css or mod.js changed. */
        void onModChanged();
    }

    private static final long POLL_MS = 15_000;

    private final Context ctx;
    private final Listener listener;
    private final SharedPreferences prefs;
    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private volatile String css = "";
    private volatile String js = "";
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            io.execute(ModSync.this::checkOnce);
            main.postDelayed(this, POLL_MS);
        }
    };

    public ModSync(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
        this.prefs = this.ctx.getSharedPreferences("mod", Context.MODE_PRIVATE);
        this.dir = new File(this.ctx.getFilesDir(), "mod");
    }

    public static boolean enabled() {
        return !BuildConfig.REPO.isEmpty();
    }

    public String css() { return css; }
    public String js() { return js; }

    /** Loads the saved copy, or the built-in one if there's none (or the app was updated since). */
    public void load() {
        boolean saved = prefs.getInt("app_version", -1) == BuildConfig.VERSION_CODE
                && new File(dir, "mod.js").isFile();
        if (saved) {
            css = readFile(new File(dir, "mod.css"));
            js = readFile(new File(dir, "mod.js"));
        } else {
            css = Assets.read(ctx, "mod/mod.css");
            js = Assets.read(ctx, "mod/mod.js");
            prefs.edit().remove("sha").remove("etag").apply();
        }
    }

    /** Start checking (call from onResume). Checks once right away. */
    public void start() {
        if (!enabled() || running) return;
        running = true;
        main.post(tick);
    }

    /** Stop checking (call from onPause). */
    public void stop() {
        running = false;
        main.removeCallbacks(tick);
    }

    public void shutdown() {
        stop();
        io.shutdownNow();
    }

    // ---------------------------------------------------------------- network (background thread)
    private void checkOnce() {
        try {
            String api = "https://api.github.com/repos/" + BuildConfig.REPO + "/commits/" + BuildConfig.BRANCH;
            HttpURLConnection c = open(api);
            c.setRequestProperty("Accept", "application/vnd.github.sha");
            String etag = prefs.getString("etag", null);
            if (etag != null) c.setRequestProperty("If-None-Match", etag);
            String sha;
            try {
                int code = c.getResponseCode();
                if (code != 200) return;   // 304 = nothing new; anything else: try again next time
                sha = new String(readAll(c.getInputStream()), StandardCharsets.UTF_8).trim();
                etag = c.getHeaderField("ETag");
            } finally {
                c.disconnect();
            }
            if (sha.isEmpty() || sha.equals(prefs.getString("sha", ""))) {
                prefs.edit().putString("etag", etag).apply();
                return;
            }

            String base = "https://raw.githubusercontent.com/" + BuildConfig.REPO + "/" + sha + "/mod/";
            String newCss = fetchText(base + "mod.css");
            String newJs = fetchText(base + "mod.js");

            dir.mkdirs();
            writeFile(new File(dir, "mod.css"), newCss);
            writeFile(new File(dir, "mod.js"), newJs);
            // Only remember this commit once its files are safely saved.
            prefs.edit()
                    .putString("sha", sha)
                    .putString("etag", etag)
                    .putInt("app_version", BuildConfig.VERSION_CODE)
                    .apply();

            boolean changed = !newCss.equals(css) || !newJs.equals(js);
            css = newCss;
            js = newJs;
            if (changed) main.post(listener::onModChanged);
        } catch (Exception ignored) {
            // Offline or GitHub hiccup: the current mod keeps running, try again next time.
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(15_000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "DMod-Android");
        return c;
    }

    /** A missing file counts as empty, so deleting mod.css turns the theme off. */
    private static String fetchText(String url) throws IOException {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code == 404) return "";
            if (code != 200) throw new IOException("HTTP " + code);
            return new String(readAll(c.getInputStream()), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    // ---------------------------------------------------------------- files
    static byte[] readAll(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = i.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static String readFile(File f) {
        try {
            return new String(readAll(new FileInputStream(f)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void writeFile(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IOException("Couldn't save " + f.getName());
    }
}
