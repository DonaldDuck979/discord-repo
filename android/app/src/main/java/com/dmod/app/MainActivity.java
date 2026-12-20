package com.dmod.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discord's website in a WebView, the same code the desktop app runs, with your mod injected.
 *
 * - loader.js (built in) gives the page a small toolkit, window.DMod.
 * - mod.css / mod.js come from your GitHub repo through ModSync and are swapped in live.
 */
public class MainActivity extends Activity implements ModSync.Listener {

    private static final String TAG = "DMod";
    private static final String HOME = "https://discord.com/app";
    private static final int BG = 0xFF1A1F2E;
    private static final int REQ_FILES = 1;
    private static final int REQ_MEDIA = 2;
    private static final int REQ_NOTIFY = 3;

    private WebView web;
    private ModSync mod;
    private AppUpdater updater;
    private String loaderJs;
    private boolean pageReady;

    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingMedia;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();

    // ---------------------------------------------------------------- setup
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Alerts.createChannel(this);
        loaderJs = Assets.read(this, "loader.js");
        mod = new ModSync(this, this);
        mod.load();
        updater = new AppUpdater(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        // Draw edge to edge, then pad for the status bar, navigation bar and keyboard ourselves.
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return insets;
            });
        }
        setContentView(root);

        setUpWebView();
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            web.loadUrl(HOME);
        }

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    && !getPreferences(MODE_PRIVATE).getBoolean("asked_notify", false)) {
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notify", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
            }
        }
        checkForAppUpdate();
    }

    private void setUpWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);   // voice chat audio
        s.setUserAgentString(desktopUserAgent(s.getUserAgentString()));
        // Lets mod.js widen the page (DMod.setViewportWidth) and lets you pinch to zoom.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);   // ignore the phone's font size setting so the layout doesn't break
        s.setAllowFileAccess(false);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);   // captcha during login

        web.addJavascriptInterface(new Bridge(), "DModNative");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, ua, disposition, mime, length) -> openOutside(Uri.parse(url)));
    }

    /**
     * Discord shows phones a "get the app" page, so tell it this is desktop Chrome
     * (same Chrome version the phone really has).
     */
    static String desktopUserAgent(String phoneUa) {
        Matcher m = Pattern.compile("Chrome/([\\d.]+)").matcher(phoneUa == null ? "" : phoneUa);
        String version = m.find() ? m.group(1) : "131.0.0.0";
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + version + " Safari/537.36";
    }

    // ---------------------------------------------------------------- lifecycle
    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        mod.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mod.stop();
        CookieManager.getInstance().flush();
        // web.onPause() is left out on purpose, so voice calls and alerts keep going
        // in the background for as long as Android lets the app run.
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onDestroy() {
        mod.shutdown();
        pool.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- injecting the mod
    @Override
    public void onModChanged() {
        injectMod();
    }

    private void injectMod() {
        if (!pageReady) return;
        String css = mod.css();
        String js = mod.js();
        String cssHash = Integer.toHexString(css.hashCode());
        String jsHash = Integer.toHexString(js.hashCode());

        // 1) The toolkit and the theme. Always valid, so the theme works even if mod.js is broken.
        web.evaluateJavascript(loaderJs + "\n;window.DMod && DMod._setCss("
                + JSONObject.quote(cssHash) + "," + JSONObject.quote(css) + ");", null);

        // 2) mod.js on its own, so a mistake in it can't stop the rest. If it has a syntax error
        //    this whole piece is skipped and the last working version keeps running.
        String q = JSONObject.quote(jsHash);
        web.evaluateJavascript("if (window.DMod && DMod._needsJs(" + q + ")) {\n"
                + "DMod._begin(" + q + ");\n"
                + "try { (function (DMod) {\n" + js + "\n}).call(window, window.DMod); DMod._ok(); }\n"
                + "catch (e) { DMod._fail(e); }\n}", null);

        // 3) Say so if mod.js didn't start.
        web.evaluateJavascript("window.DMod && DMod._report(" + q + ")", null);
    }

    private static boolean isDiscord(Uri u) {
        String host = u.getHost();
        if (host == null || !"https".equals(u.getScheme())) return false;
        host = host.toLowerCase();
        return host.equals("discord.com") || host.endsWith(".discord.com")
                || host.equals("discordapp.com") || host.endsWith(".discordapp.com")
                || host.equals("discord.gg") || host.equals("discord.new");
    }

    private void openOutside(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open that link", Toast.LENGTH_SHORT).show();
        }
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return false;
            if (isDiscord(request.getUrl())) return false;
            openOutside(request.getUrl());   // other websites open in your browser
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
            pageReady = false;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (url != null && isDiscord(Uri.parse(url))) {
                pageReady = true;
                injectMod();
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // The page's engine crashed or was killed to save memory: start fresh.
            recreate();
            return true;
        }
    }

    // ---------------------------------------------------------------- mic, camera, file uploads
    private class Chrome extends WebChromeClient {
        @Override
        public void onPermissionRequest(PermissionRequest request) {
            if (!isDiscord(request.getOrigin())) {
                request.deny();
                return;
            }
            List<String> needed = new ArrayList<>();
            for (String r : request.getResources()) {
                String p = androidPermissionFor(r);
                if (p != null && checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) needed.add(p);
            }
            if (needed.isEmpty()) {
                grantAllowed(request);
            } else {
                if (pendingMedia != null) pendingMedia.deny();
                pendingMedia = request;
                requestPermissions(needed.toArray(new String[0]), REQ_MEDIA);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent pick = params.createIntent();
            if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            }
            try {
                startActivityForResult(pick, REQ_FILES);
                return true;
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                return false;
            }
        }
    }

    private static String androidPermissionFor(String webResource) {
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(webResource)) return Manifest.permission.RECORD_AUDIO;
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(webResource)) return Manifest.permission.CAMERA;
        return null;
    }

    /** Grants the page whatever the app itself has been allowed. */
    private void grantAllowed(PermissionRequest request) {
        List<String> ok = new ArrayList<>();
        for (String r : request.getResources()) {
            String p = androidPermissionFor(r);
            if (p != null && checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) ok.add(r);
        }
        if (ok.isEmpty()) request.deny();
        else request.grant(ok.toArray(new String[0]));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code == REQ_MEDIA && pendingMedia != null) {
            grantAllowed(pendingMedia);
            pendingMedia = null;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code != REQ_FILES || fileCallback == null) {
            super.onActivityResult(code, result, data);
            return;
        }
        Uri[] picked = null;
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                picked = new Uri[clip.getItemCount()];
                for (int i = 0; i < picked.length; i++) picked[i] = clip.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                picked = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(picked);
        fileCallback = null;
    }

    // ---------------------------------------------------------------- back button
    /**
     * Asks the mod first (it may close a popup or slide the channel list in), then falls back
     * to going back a page, then to leaving the app (Discord keeps running in the background).
     */
    private void handleBack() {
        web.evaluateJavascript("(window.DMod && DMod._back) ? DMod._back() : 'default'", result -> {
            if ("\"handled\"".equals(result)) return;
            if (!"\"exit\"".equals(result) && web.canGoBack()) web.goBack();
            else moveTaskToBack(true);
        });
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack();
    }

    // ---------------------------------------------------------------- app updates
    private void checkForAppUpdate() {
        if (!AppUpdater.enabled()) return;
        pool.execute(() -> {
            try {
                String name = updater.check();
                if (name != null) main.post(() -> offerUpdate(name));
            } catch (Exception e) {
                Log.i(TAG, "Update check failed: " + e);
            }
        });
    }

    private void offerUpdate(String name) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("App update")
                .setMessage("Version " + name + " is ready. Install it now?")
                .setPositiveButton("Install", (d, w) -> pool.execute(() -> {
                    try {
                        updater.install();
                    } catch (Exception e) {
                        main.post(() -> Toast.makeText(this, "Update failed: " + e.getMessage(),
                                Toast.LENGTH_LONG).show());
                    }
                }))
                .setNegativeButton("Later", null)
                .show();
    }

    // ---------------------------------------------------------------- what the page can ask the app
    /**
     * Available to the page as window.DModNative. Keep this harmless: any frame inside the
     * page (like an embedded video) could call these too.
     */
    private class Bridge {
        @JavascriptInterface
        public void showNotification(String title, String body) {
            Alerts.show(MainActivity.this, title, body);
        }

        @JavascriptInterface
        public void log(String message) {
            Log.i(TAG, message);
        }

        @JavascriptInterface
        public int screenWidthDp() {
            return getResources().getConfiguration().screenWidthDp;
        }

        @JavascriptInterface
        public String appVersion() {
            return BuildConfig.VERSION_NAME;
        }
    }
}
