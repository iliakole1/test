package com.iliakole.notebook;

import android.app.Activity;
import android.content.Intent;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;

import androidx.core.content.FileProvider;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONObject;

import java.io.File;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Rect;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;

/**
 * The notebook is a web app in assets/www. It is served from
 * https://appassets.androidplatform.net/ rather than file://, so it has a real
 * origin: localStorage and IndexedDB persist, and the map editor's frame can
 * talk back to the notebook with postMessage.
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#1a120c"));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath();
                if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
                return asset("www" + path);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                sendInsets();
            }
        });
        // "Scan a note": the page's file input opens the camera (or the gallery).
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                openPicker();
                return true;
            }
        });
        setContentView(web);
        // Draw into the camera cutout's strip, and tell the page how tall the
        // cutout is so the toolbar can sit below the camera hole.
        getWindow().getAttributes().layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            readCutout(insets);
            return insets;
        });
        // Folding and unfolding swaps screens; check the camera hole again on every resize.
        web.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) readCutout(web.getRootWindowInsets());
        });
        hideBars();
        if (state != null) web.restoreState(state);
        else web.loadUrl("https://" + HOST + "/index.html");
    }

    private float cutTop = 0;
    private static final int PICK = 7;
    private ValueCallback<Uri[]> fileCb;
    private Uri camUri;

    private void openPicker() {
        Intent get = new Intent(Intent.ACTION_GET_CONTENT);
        get.addCategory(Intent.CATEGORY_OPENABLE);
        get.setType("image/*");
        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        camUri = null;
        try {
            File dir = new File(getCacheDir(), "scans");
            dir.mkdirs();
            File f = new File(dir, "note-" + System.currentTimeMillis() + ".jpg");
            camUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
            cam.putExtra(MediaStore.EXTRA_OUTPUT, camUri);
            cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception e) {
            cam = null;
        }
        Intent chooser = Intent.createChooser(get, "Scan a note");
        if (cam != null) chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[] { cam });
        try {
            startActivityForResult(chooser, PICK);
        } catch (Exception e) {
            if (fileCb != null) { fileCb.onReceiveValue(null); fileCb = null; }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK) return;
        Uri u = null;
        if (res == RESULT_OK) {
            if (data != null && data.getData() != null) u = data.getData();
            else if (camUri != null) u = camUri;
        }
        if (fileCb != null) {
            fileCb.onReceiveValue(u != null ? new Uri[] { u } : null);
            fileCb = null;
        }
        if (u != null) readWords(u);
    }

    /** Reads the words in the photo on the phone itself (ML Kit, offline). */
    private void readWords(Uri u) {
        try {
            InputImage img = InputImage.fromFilePath(this, u);
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(img)
                .addOnSuccessListener(t -> sendWords(t.getText()))
                .addOnFailureListener(e -> sendWords(""));
        } catch (Exception e) {
            sendWords("");
        }
    }

    private void sendWords(String s) {
        String js = "window.notebookOcr && window.notebookOcr(" + JSONObject.quote(s == null ? "" : s) + ")";
        web.post(() -> web.evaluateJavascript(js, null));
    }

    /**
     * How far down the camera hole reaches, in CSS px. The safe inset alone
     * is not always reported (the inner screen's punch hole), so the cutout's
     * own rectangles count too, and the display's cutout as a fallback.
     */
    private void readCutout(WindowInsets insets) {
        float d = getResources().getDisplayMetrics().density;
        DisplayCutout c = insets != null ? insets.getDisplayCutout() : null;
        if (c == null && android.os.Build.VERSION.SDK_INT >= 30 && getDisplay() != null) c = getDisplay().getCutout();
        float top = 0;
        if (c != null) {
            top = c.getSafeInsetTop();
            for (Rect r : c.getBoundingRects()) {
                if (r.top < 160 * d) top = Math.max(top, r.bottom);
            }
        }
        float css = top / d;
        if (css != cutTop) {
            cutTop = css;
            sendInsets();
        }
    }

    private void sendInsets() {
        web.post(() -> web.evaluateJavascript("window.NotebookAndroid = true; window.notebookInsets && window.notebookInsets(" + cutTop + ")", null));
    }

    private WebResourceResponse asset(String path) {
        try {
            AssetManager am = getAssets();
            InputStream in = am.open(path);
            WebResourceResponse r = new WebResourceResponse(mime(path), mime(path).startsWith("text") || path.endsWith(".js") ? "utf-8" : null, in);
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("Access-Control-Allow-Origin", "*");
            h.put("Cache-Control", "no-cache");
            r.setResponseHeaders(h);
            return r;
        } catch (IOException e) {
            WebResourceResponse r = new WebResourceResponse("text/plain", "utf-8", null);
            r.setStatusCodeAndReasonPhrase(404, "Not found");
            return r;
        }
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".ttf")) return "font/ttf";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }

    /** Full screen, like a book on a desk; a swipe from the edge brings the bars back. */
    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    /** Back closes the map editor or the open book before it leaves the app. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.notebookBack ? window.notebookBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        web.evaluateJavascript("window.notebookFlush && window.notebookFlush()", null);
        super.onPause();
    }
}
