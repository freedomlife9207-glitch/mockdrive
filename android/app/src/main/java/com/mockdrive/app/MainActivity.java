package com.mockdrive.app;

import android.Manifest;
import android.content.ContentValues;
import android.content.Intent;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends ComponentActivity implements CameraEngine.Listener {
    private static final String HOST = "app.mockdrive.local";
    private WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private PermissionRequest pendingCam;
    private CameraEngine cam;
    private static final int REQ = 7;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        final FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(Color.parseColor("#f6f7f4"));
        box.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(box);
        // Android 15+ draws behind the system bars: pad the page by the bar sizes
        box.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                box.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            return in;
        });
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " MockDrive/" + BuildConfig.VERSION_NAME + " (learner driving practice app)");
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.addJavascriptInterface(new Bridge(), "MDNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath();
                if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
                if (path.startsWith("/media/")) return media(path.substring(7), req.getRequestHeaders());
                try {
                    String mime = path.endsWith(".html") ? "text/html" : path.endsWith(".js") ? "application/javascript" : path.endsWith(".json") ? "application/json" : "application/octet-stream";
                    return new WebResourceResponse(mime, "utf-8", getAssets().open(path.substring(1)));
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                cb.invoke(origin, true, false);
            }
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) req.grant(req.getResources());
                    else { pendingCam = req; requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ + 1); }
                });
            }
        });
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) { tts.setLanguage(Locale.UK); tts.setSpeechRate(0.95f); ttsReady = true; }
        });
        cam = new CameraEngine(this, this, this);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { handleBack(); }
        });
        String[] perms = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.CAMERA};
        requestPermissions(perms, REQ);
        web.loadUrl("https://" + HOST + "/index.html" + joinQuery(getIntent()));
    }

    /** A scanned MockDrive QR code (mockdrive://join?code=123456) opens the supervisor screen with the code filled in. */
    private String joinQuery(Intent i) {
        try {
            Uri d = i == null ? null : i.getData();
            if (d != null && "mockdrive".equals(d.getScheme()) && "join".equals(d.getHost())) {
                String c = d.getQueryParameter("code");
                if (c != null && c.matches("\\d{6}")) return "?join=" + c;
            }
        } catch (Exception e) { }
        return "";
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String q = joinQuery(i);
        if (!q.isEmpty()) web.loadUrl("https://" + HOST + "/index.html" + q);
    }

    /** Serves recorded videos to the page, with byte ranges so the debrief can jump to a fault. */
    private WebResourceResponse media(String name, Map<String, String> headers) {
        try {
            if (!name.matches("[A-Za-z0-9._-]+")) throw new Exception("bad name");
            File f = new File(cam.videoDir(), name);
            if (!f.exists()) throw new Exception("missing");
            long len = f.length(), start = 0, end = len - 1;
            String range = null;
            for (Map.Entry<String, String> e : headers.entrySet()) if (e.getKey().equalsIgnoreCase("Range")) range = e.getValue();
            Map<String, String> h = new HashMap<>();
            h.put("Accept-Ranges", "bytes");
            if (range != null && range.startsWith("bytes=")) {
                String[] p = range.substring(6).split("-", 2);
                if (!p[0].isEmpty()) start = Long.parseLong(p[0]);
                if (p.length > 1 && !p[1].isEmpty()) end = Math.min(len - 1, Long.parseLong(p[1]));
                if (end - start > 4L * 1024 * 1024) end = start + 4L * 1024 * 1024 - 1;
                final RandomAccessFile raf = new RandomAccessFile(f, "r");
                raf.seek(start);
                final long remaining = end - start + 1;
                InputStream in = new InputStream() {
                    long left = remaining;
                    @Override public int read() throws java.io.IOException { if (left <= 0) return -1; left--; return raf.read(); }
                    @Override public int read(byte[] bb, int off, int n) throws java.io.IOException {
                        if (left <= 0) return -1; int r = raf.read(bb, off, (int) Math.min(n, left)); if (r > 0) left -= r; return r; }
                    @Override public void close() throws java.io.IOException { raf.close(); }
                };
                h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
                h.put("Content-Length", String.valueOf(remaining));
                return new WebResourceResponse("video/mp4", null, 206, "Partial Content", h, in);
            }
            h.put("Content-Length", String.valueOf(len));
            return new WebResourceResponse("video/mp4", null, 200, "OK", h, new FileInputStream(f));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
        }
    }

    private void js(final String code) {
        web.post(() -> web.evaluateJavascript(code, null));
    }

    // ----- camera engine results -> page -----
    @Override public void onPose(long t, float yaw, float pitch, boolean faceFound) {
        js(String.format(Locale.UK, "window.__ai&&__ai.pose(%d,%.4f,%.4f,%b)", t, yaw, pitch, faceFound));
    }
    @Override public void onRoad(long t, String json) { js("window.__ai&&__ai.road(" + t + "," + json + ")"); }
    @Override public void onThumb(String which, String dataUrl) { js("window.__ai&&__ai.thumb('" + which + "','" + dataUrl + "')"); }
    @Override public void onStatus(String json) { js("window.__ai&&__ai.status(" + json + ")"); }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ + 1 && pendingCam != null) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) pendingCam.grant(pendingCam.getResources());
            else pendingCam.deny();
            pendingCam = null;
        }
    }

    private void handleBack() {
        web.evaluateJavascript("window.__onBack?window.__onBack():'exit'", v -> {
            if (v != null && v.contains("exit")) finish();
        });
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        if (cam != null) cam.shutdown();
        web.destroy();
        super.onDestroy();
    }

    /** Runs on the main thread and waits for the answer (JavascriptInterface calls arrive on another thread). */
    private String onMain(final java.util.concurrent.Callable<String> c) {
        final String[] out = {null};
        final CountDownLatch l = new CountDownLatch(1);
        runOnUiThread(() -> { try { out[0] = c.call(); } catch (Exception e) { out[0] = null; } l.countDown(); });
        try { l.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return out[0];
    }

    private boolean updating = false;
    private void updateStatus(String state, int pct, String msg) {
        js("window.__ai&&__ai.update&&__ai.update(" + JSONObject.quote(state) + "," + pct + "," + JSONObject.quote(msg == null ? "" : msg) + ")");
    }
    private void downloadAndInstall(String url) {
        // only ever install MockDrive's own builds, published on its own GitHub page
        if (url == null || !(url.startsWith("https://github.com/freedomlife9207-glitch/mockdrive/") || url.startsWith("https://freedomlife9207-glitch.github.io/mockdrive/"))) {
            updateStatus("error", 0, "Not a MockDrive download link"); return; }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            updateStatus("allow", 0, null);
            runOnUiThread(() -> { try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception e) { updateStatus("error", 0, "Couldn't open the settings"); } });
            return;
        }
        if (updating) return;
        updating = true;
        File dir = new File(getExternalFilesDir(null), "updates"); dir.mkdirs();
        File f = new File(dir, "MockDrive-update.apk");
        HttpURLConnection c = null;
        try {
            URL u = new URL(url);
            for (int hop = 0; hop < 5; hop++) {             // GitHub sends downloads on to its file server
                c = (HttpURLConnection) u.openConnection(); c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000); c.setReadTimeout(30000);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) { u = new URL(u, c.getHeaderField("Location")); c.disconnect(); continue; }
                if (code != 200) throw new Exception("The website answered " + code);
                break;
            }
            long total = c.getContentLengthLong(), got = 0; int last = -1;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[1 << 16]; int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n); got += n;
                    int pct = total > 0 ? (int) (got * 100 / total) : -1;
                    if (pct != last) { last = pct; updateStatus("download", pct, null); }
                }
            }
            if (total > 0 && got != total) throw new Exception("The download stopped part way");
            Uri apk = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(apk, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            updateStatus("install", 100, null);
            runOnUiThread(() -> startActivity(i));
        } catch (Exception e) {
            updateStatus("error", 0, e.getMessage());
        } finally { if (c != null) c.disconnect(); updating = false; }
    }

    class Bridge {
        @JavascriptInterface public void speak(String text) { if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "md"); }
        @JavascriptInterface public void stop() { if (ttsReady) tts.stop(); }
        @JavascriptInterface public boolean isApp() { return true; }
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public int versionCode() { return BuildConfig.VERSION_CODE; }
        /** Downloads a newer MockDrive from the MockDrive website and opens Android's installer. */
        @JavascriptInterface public void installUpdate(String url) { new Thread(() -> downloadAndInstall(url)).start(); }

        /** Asks which cameras there are; the answer arrives as __ai.status({back,front,both}). */
        @JavascriptInterface public void camCaps() {
            runOnUiThread(() -> cam.capabilities(() -> onStatus(cam.lastStatus())));
        }
        /** opts: {"road":true,"driver":true,"record":true,"analyse":true,"preview":"driver"} */
        @JavascriptInterface public void camStart(String opts) {
            try {
                final JSONObject o = new JSONObject(opts);
                runOnUiThread(() -> {
                    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ + 2);
                        onStatus("{\"mode\":\"failed\",\"error\":\"camera permission\"}");
                        return;
                    }
                    cam.setPreview(o.optString("preview", ""));
                    cam.start(o.optBoolean("road"), o.optBoolean("driver"), o.optBoolean("record"), o.optBoolean("analyse", true));
                });
            } catch (Exception e) { onStatus("{\"mode\":\"failed\"}"); }
        }
        @JavascriptInterface public void camPreview(String which) { cam.setPreview(which); }
        /** Stops the cameras; returns {"road":file,"driver":file} for /media/<file>. */
        @JavascriptInterface public String camStop() { String r = onMain(() -> cam.stop()); return r == null ? "{}" : r; }

        /** Copies a recorded video into the phone's gallery (Movies/MockDrive). */
        @JavascriptInterface public boolean saveVideo(String name) {
            if (Build.VERSION.SDK_INT < 29 || name == null || !name.matches("[A-Za-z0-9._-]+")) return false;
            try {
                File f = new File(cam.videoDir(), name);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/MockDrive");
                Uri u = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                if (u == null) return false;
                try (InputStream in = new FileInputStream(f); OutputStream os = getContentResolver().openOutputStream(u)) {
                    byte[] buf = new byte[1 << 16]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                return true;
            } catch (Exception e) { return false; }
        }
    }
}
