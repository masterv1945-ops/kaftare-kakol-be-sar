package com.kaftar.kakol;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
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
    private static final int RC_FILE = 11, RC_PERM = 12, RC_GEO = 13, RC_NOTIF = 14, RC_ASK = 15;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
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
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost()) || "blob".equals(u.getScheme()) || "about".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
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

    @Override protected void onActivityResult(int rc, int result, Intent data) {
        if (rc == RC_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCb = null;
        } else super.onActivityResult(rc, result, data);
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else moveTaskToBack(true);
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
            Intent i = new Intent(MainActivity.this, CallService.class).putExtra("video", video);
            if (on) {
                runOnUiThread(() -> {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, RC_NOTIF);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); audioStart();
                    try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i); } catch (Exception ignored) {}
                });
            } else {
                runOnUiThread(() -> { audioStop(); getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); stopService(new Intent(MainActivity.this, CallService.class)); });
            }
        }
        @JavascriptInterface public boolean isApp() { return true; }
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
        @JavascriptInterface public void setSpeaker(boolean on) { runOnUiThread(() -> route(on)); }
    }
}
