package com.kaftar.kakol;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Base64;
import android.util.DisplayMetrics;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    static final String HOME = "https://masterv1945-ops.github.io/kaftare-kakol-be-sar/";
    static final String HOST = "masterv1945-ops.github.io";
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private PermissionRequest pendingWebPerm;
    private GeolocationPermissions.Callback pendingGeo;
    private String pendingGeoOrigin;
    private static final int RC_FILE = 11, RC_PERM = 12, RC_GEO = 13, RC_NOTIF = 14, RC_ASK = 15, RC_SCREEN = 16;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t -> getSharedPreferences("kk", MODE_PRIVATE).edit().putString("fcm", t).apply()); } catch (Throwable ignored) {}
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " KaftarApp/1");
        web.addJavascriptInterface(new Bridge(), "KKNative");
        web.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) {
                    // bad/blocked network: show the last cached copy instead of a blank screen, then retry shortly
                    v.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
                    final String u = r.getUrl().toString();
                    v.postDelayed(() -> { v.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT); v.loadUrl(u); }, 6000);
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost()) || "blob".equals(u.getScheme()) || "about".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onJsConfirm(WebView w, String url, String msg, final android.webkit.JsResult r) {
                runOnUiThread(() -> {
                    try {
                        new android.app.AlertDialog.Builder(MainActivity.this).setMessage(msg)
                            .setPositiveButton("تأیید", (d, i) -> r.confirm())
                            .setNegativeButton("لغو", (d, i) -> r.cancel())
                            .setOnCancelListener(d -> r.cancel()).show();
                    } catch (Throwable t) { r.cancel(); }
                });
                return true;
            }
            @Override public boolean onJsAlert(WebView w, String url, String msg, final android.webkit.JsResult r) {
                runOnUiThread(() -> {
                    try {
                        new android.app.AlertDialog.Builder(MainActivity.this).setMessage(msg)
                            .setPositiveButton("باشه", (d, i) -> r.confirm())
                            .setOnCancelListener(d -> r.confirm()).show();
                    } catch (Throwable t) { r.confirm(); }
                });
                return true;
            }
            @Override public boolean onJsPrompt(WebView w, String url, String msg, String def, final android.webkit.JsPromptResult r) {
                runOnUiThread(() -> {
                    try {
                        final android.widget.EditText et = new android.widget.EditText(MainActivity.this);
                        if (def != null) et.setText(def);
                        new android.app.AlertDialog.Builder(MainActivity.this).setMessage(msg).setView(et)
                            .setPositiveButton("تأیید", (d, i) -> r.confirm(et.getText().toString()))
                            .setNegativeButton("لغو", (d, i) -> r.cancel())
                            .setOnCancelListener(d -> r.cancel()).show();
                    } catch (Throwable t) { r.cancel(); }
                });
                return true;
            }
            @Override public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> handleWebPerm(req));
            }
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) { cb.invoke(origin, true, false); return; }
                pendingGeo = cb; pendingGeoOrigin = origin;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, RC_GEO);
            }
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), RC_FILE); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (b == null) web.loadUrl(urlFrom(getIntent())); else web.restoreState(b);
    }

    private String urlFrom(Intent i) {
        Uri d = i == null ? null : i.getData();
        return (d != null && HOST.equals(d.getHost())) ? d.toString() : HOME;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        Uri d = i.getData();
        if (d != null && HOST.equals(d.getHost())) web.loadUrl(d.toString());
    }

    private void handleWebPerm(PermissionRequest req) {
        List<String> need = new ArrayList<>();
        for (String r : req.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
        }
        if (need.isEmpty()) { req.grant(req.getResources()); return; }
        pendingWebPerm = req;
        requestPermissions(need.toArray(new String[0]), RC_PERM);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rc, perms, res);
        if (rc == RC_ASK || rc == RC_NOTIF) web.evaluateJavascript("window.__permDone&&__permDone()", null);
        if (rc == RC_PERM && pendingWebPerm != null) {
            PermissionRequest r = pendingWebPerm; pendingWebPerm = null;
            List<String> ok = new ArrayList<>();
            for (String x : r.getResources()) {
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) ok.add(x);
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x) && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) ok.add(x);
            }
            if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
        } else if (rc == RC_GEO && pendingGeo != null) {
            pendingGeo.invoke(pendingGeoOrigin, res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED, false);
            pendingGeo = null;
        }
    }

    // ---------- screen sharing (Android WebView has no getDisplayMedia, so the frames are captured natively and sent to the page) ----------
    private MediaProjection projection;
    private VirtualDisplay vdisplay;
    private ImageReader reader;
    private HandlerThread scrThread;
    private Handler scrHandler;
    private final AtomicBoolean evalBusy = new AtomicBoolean(false);
    private long lastFrame = 0;
    private boolean wantVideo = false;

    private void startScreenFlow() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        try { startActivityForResult(mpm.createScreenCaptureIntent(), RC_SCREEN); }
        catch (Exception e) { js("window.__scrDenied&&__scrDenied()"); }
    }

    private void js(String code) { web.post(() -> web.evaluateJavascript(code, null)); }

    private void beginCapture(int resultCode, Intent data) {
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            projection = mpm.getMediaProjection(resultCode, data);
            scrThread = new HandlerThread("kk-screen"); scrThread.start(); scrHandler = new Handler(scrThread.getLooper());
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { runOnUiThread(() -> { stopCapture(); js("window.__scrEnded&&__scrEnded()"); }); }
            }, scrHandler);
            DisplayMetrics dm = getResources().getDisplayMetrics();
            float sc = Math.min(1f, 960f / Math.max(dm.widthPixels, dm.heightPixels));
            final int cw = Math.max(2, Math.round(dm.widthPixels * sc) & ~1), ch = Math.max(2, Math.round(dm.heightPixels * sc) & ~1);
            reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2);
            vdisplay = projection.createVirtualDisplay("kk-screen", cw, ch, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, scrHandler);
            reader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img == null) return;
                    long now = SystemClock.uptimeMillis();
                    if (now - lastFrame < 110 || evalBusy.get()) return;
                    lastFrame = now;
                    Image.Plane p = img.getPlanes()[0];
                    int rowPad = p.getRowStride() - p.getPixelStride() * cw;
                    Bitmap bmp = Bitmap.createBitmap(cw + rowPad / p.getPixelStride(), ch, Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(p.getBuffer());
                    Bitmap crop = rowPad == 0 ? bmp : Bitmap.createBitmap(bmp, 0, 0, cw, ch);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(60000);
                    crop.compress(Bitmap.CompressFormat.JPEG, 55, bo);
                    if (crop != bmp) crop.recycle();
                    bmp.recycle();
                    final String b64 = Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
                    evalBusy.set(true);
                    web.post(() -> web.evaluateJavascript("window.__scrFrame&&__scrFrame('" + b64 + "')", v -> evalBusy.set(false)));
                } catch (Exception ignored) {
                } finally { if (img != null) img.close(); }
            }, scrHandler);
        } catch (Exception e) {
            stopCapture();
            js("window.__scrDenied&&__scrDenied()");
        }
    }

    private void stopCapture() { stopCapture(true); }

    private void stopCapture(boolean restartSvc) {
        boolean was = projection != null || vdisplay != null;
        try { if (reader != null) reader.setOnImageAvailableListener(null, null); } catch (Exception ignored) {}
        try { if (vdisplay != null) vdisplay.release(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (projection != null) projection.stop(); } catch (Exception ignored) {}
        try { if (scrThread != null) scrThread.quitSafely(); } catch (Exception ignored) {}
        vdisplay = null; reader = null; projection = null; scrThread = null; scrHandler = null; evalBusy.set(false);
        // go back to a microphone-only foreground service
        Intent i = new Intent(this, CallService.class).putExtra("video", wantVideo);
        try { if (restartSvc && was && audioSet) { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); } } catch (Exception ignored) {}
    }

    @Override protected void onActivityResult(int rc, int result, Intent data) {
        if (rc == RC_SCREEN) {
            if (result == RESULT_OK && data != null) {
                final Intent d = data; final int res = result;
                Intent i = new Intent(this, CallService.class).putExtra("video", wantVideo).putExtra("screen", true);
                try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); } catch (Exception ignored) {}
                web.postDelayed(() -> beginCapture(res, d), 500);
            } else js("window.__scrDenied&&__scrDenied()");
            return;
        }
        if (rc == RC_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCb = null;
        } else super.onActivityResult(rc, result, data);
    }

    static volatile boolean fg = false;
    @Override protected void onStart() { super.onStart(); fg = true; try { ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancelAll(); } catch (Exception ignored) {} }
    @Override protected void onStop() { super.onStop(); fg = false; }

    private void kkBack() {
        web.evaluateJavascript("(function(){try{return !!(window.__kkBack&&window.__kkBack())}catch(e){return 'err:'+e.message}})()", v -> {
            if (!"true".equals(v)) {
                try { android.widget.Toast.makeText(this, "back: js=" + v, android.widget.Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
                moveTaskToBack(true);
            }
        });
    }
    private android.window.OnBackInvokedCallback backCb;
    @Override public void onBackPressed() { kkBack(); }
    @Override protected void onResume() {
        super.onResume();
        if (android.os.Build.VERSION.SDK_INT >= 33 && backCb == null) {
            try {
                backCb = () -> kkBack();
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCb);
            } catch (Throwable ignored) { backCb = null; }
        }
    }

    // Deliberately NOT calling web.onPause()/onResume(): the page (and the call's WebRTC) must keep running in the background.
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }

    @Override protected void onDestroy() {
        audioStop();
        stopService(new Intent(this, CallService.class));
        super.onDestroy();
    }

    private int prevMode = AudioManager.MODE_NORMAL;
    private boolean audioSet = false;

    /** put the phone into "call" audio mode (otherwise the remote voice can come out of the earpiece at near-zero volume) */
    private void audioStart() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (!audioSet) { prevMode = am.getMode(); audioSet = true; }
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        try {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
            if (am.getStreamVolume(AudioManager.STREAM_VOICE_CALL) < max * 0.7) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, (int) Math.round(max * 0.8), 0);
        } catch (Exception ignored) {}
        route(true);
    }

    private void audioStop() {
        if (!audioSet) return;
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        try { if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice(); else am.setSpeakerphoneOn(false); } catch (Exception ignored) {}
        am.setMode(prevMode); audioSet = false;
    }

    private void route(boolean speaker) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                int want = speaker ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER : AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) if (d.getType() == want) { am.setCommunicationDevice(d); return; }
            }
            am.setSpeakerphoneOn(speaker);
        } catch (Exception ignored) {}
    }

    class Bridge {
        @JavascriptInterface public void callState(boolean on, boolean video) {
            wantVideo = video;
            Intent i = new Intent(MainActivity.this, CallService.class).putExtra("video", video);
            if (on) {
                runOnUiThread(() -> {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); audioStart();
                    try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); } catch (Exception ignored) {}
                });
            } else {
                runOnUiThread(() -> { stopCapture(false); audioStop(); getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); stopService(new Intent(MainActivity.this, CallService.class)); });
            }
        }
        @JavascriptInterface public boolean isApp() { return true; }
        @JavascriptInterface public void setBars(String hex, boolean darkBg) {
            runOnUiThread(() -> { try {
                int c = android.graphics.Color.parseColor(hex);
                getWindow().setStatusBarColor(c); getWindow().setNavigationBarColor(c);
                web.setBackgroundColor(c);
                View dv = getWindow().getDecorView(); int f = dv.getSystemUiVisibility();
                if (Build.VERSION.SDK_INT >= 26) f = darkBg ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                f = darkBg ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
                dv.setSystemUiVisibility(f);
            } catch (Exception ignored) {} });
        }
        @JavascriptInterface public String pushToken() { return getSharedPreferences("kk", MODE_PRIVATE).getString("fcm", ""); }
        @JavascriptInterface public void clearNotifs() { try { ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancelAll(); } catch (Exception ignored) {} }
        private String permName(String k) {
            if ("mic".equals(k)) return Manifest.permission.RECORD_AUDIO;
            if ("cam".equals(k)) return Manifest.permission.CAMERA;
            if ("notif".equals(k)) return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.POST_NOTIFICATIONS : null;
            return null;
        }
        @JavascriptInterface public String perm(String k) {
            String n = permName(k);
            if (n == null) return "notif".equals(k) ? "granted" : "unsupported";
            return checkSelfPermission(n) == PackageManager.PERMISSION_GRANTED ? "granted" : "prompt";
        }
        @JavascriptInterface public void askPerm(String k) {
            final String n = permName(k);
            if (n == null || checkSelfPermission(n) == PackageManager.PERMISSION_GRANTED) { runOnUiThread(() -> web.evaluateJavascript("window.__permDone&&__permDone()", null)); return; }
            runOnUiThread(() -> requestPermissions(new String[]{n}, RC_ASK));
        }
        @JavascriptInterface public void startScreen() { runOnUiThread(MainActivity.this::startScreenFlow); }
        @JavascriptInterface public void stopScreen() { runOnUiThread(MainActivity.this::stopCapture); }
        @JavascriptInterface public void setSpeaker(boolean on) { runOnUiThread(() -> route(on)); }
    }
}
