package com.paobarber.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int CREATE_FILE = 4101;
    private static final int OPEN_BACKUP = 4102;
    private static final int MAX_BYTES = 5_000_000;
    private static final String APP_URL = "https://appassets.androidplatform.net/assets/index.html";
    private static final int BG = Color.rgb(11, 16, 32);

    private WebView web;
    /* Set on the UI thread, read from the JavaBridge thread: never call WebView methods off the UI thread. */
    private volatile boolean pageReady = false;
    private volatile String pendingText;

    private final class Bridge {
        /** Generic file save (backup JSON, CSV export). Runs on the JavaBridge thread. */
        @JavascriptInterface
        public void saveFile(String name, String mime, String text) {
            if (!pageReady) return;
            if (text == null || text.length() > MAX_BYTES) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('ไฟล์ใหญ่เกินกำหนด');");
                return;
            }
            final String safeName = (name == null || name.isEmpty()) ? "pao-barber.txt" : name.replaceAll("[^A-Za-z0-9._-]", "_");
            final String safeMime = "text/csv".equals(mime) ? "text/csv" : "application/json";
            pendingText = text;
            runOnUiThread(() -> {
                if (!pageReady) { pendingText = null; return; }
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(safeMime);
                intent.putExtra(Intent.EXTRA_TITLE, safeName);
                try {
                    startActivityForResult(intent, CREATE_FILE);
                } catch (Exception e) {
                    pendingText = null;
                    notifyPage("window.nativeBackupError && window.nativeBackupError('เปิดหน้าบันทึกไฟล์ไม่ได้');");
                }
            });
        }

        /** Kept for older page versions. */
        @JavascriptInterface
        public void saveBackup(String json) {
            saveFile("pao-barber-backup.json", "application/json", json);
        }

        @JavascriptInterface
        public void restoreBackup() {
            if (!pageReady) return;
            runOnUiThread(() -> {
                if (!pageReady) return;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
                try {
                    startActivityForResult(intent, OPEN_BACKUP);
                } catch (Exception e) {
                    notifyPage("window.nativeBackupError && window.nativeBackupError('เปิดหน้าเลือกไฟล์ไม่ได้');");
                }
            });
        }
    }

    private void notifyPage(String javascript) {
        runOnUiThread(() -> {
            if (web != null && pageReady) web.evaluateJavascript(javascript, null);
        });
    }

    private static boolean isOwnPage(String url) {
        return url == null || url.equals("about:blank") || url.startsWith("https://appassets.androidplatform.net/") || url.startsWith("data:");
    }

    @SuppressWarnings("deprecation")
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        WebView.setWebContentsDebuggingEnabled(false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        /* Android 15 draws apps edge-to-edge: keep content clear of the status and navigation bars. */
        root.setOnApplyWindowInsetsListener((View v, WindowInsets insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setGeolocationEnabled(false);
        web.addJavascriptInterface(new Bridge(), "PaoNative");
        /* Without a WebChromeClient, alert()/confirm() are silently cancelled. */
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageReady = false;
            }
            @Override public void onPageFinished(WebView view, String url) {
                pageReady = isOwnPage(url);
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) { handler.cancel(); }
        });
        setContentView(root);
        root.requestApplyInsets();

        try (InputStream in = getAssets().open("index.html");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            String html = out.toString("UTF-8");
            web.loadDataWithBaseURL(APP_URL, html, "text/html", "UTF-8", APP_URL);
        } catch (Exception e) {
            finish();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode == CREATE_FILE && pendingText != null) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('ยกเลิกการบันทึกไฟล์');");
            }
            pendingText = null;
            return;
        }
        Uri uri = data.getData();
        if (requestCode == CREATE_FILE) {
            String text = pendingText;
            pendingText = null;
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null || text == null) throw new IllegalStateException("Cannot open destination");
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
                notifyPage("window.nativeBackupSaved && window.nativeBackupSaved();");
            } catch (Exception e) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('บันทึกไฟล์ไม่สำเร็จ');");
            }
        } else if (requestCode == OPEN_BACKUP) {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (in == null) throw new IllegalStateException("Cannot open backup file");
                byte[] buffer = new byte[8192];
                int n;
                int total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > MAX_BYTES) throw new IllegalArgumentException("Backup too large");
                    out.write(buffer, 0, n);
                }
                String encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                notifyPage("window.receiveNativeBackup && window.receiveNativeBackup('" + encoded + "');");
            } catch (Exception e) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('อ่านไฟล์สำรองไม่สำเร็จ');");
            }
        }
    }

    @Override protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.removeJavascriptInterface("PaoNative");
            web.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
