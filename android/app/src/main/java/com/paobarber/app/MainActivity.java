package com.paobarber.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.webkit.WebResourceRequest;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView web;
    private String pendingBackupJson;
    private static final int CREATE_BACKUP = 4101;
    private static final int OPEN_BACKUP = 4102;
    private static final String APP_URL = "https://todsapol-art.github.io/-pao-barber-app/";
    private static final String TRUSTED_HOST = "todsapol-art.github.io";
    private static final String TRUSTED_PATH = "/-pao-barber-app/";

    private boolean isTrustedUrl(Uri uri) {
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                || !TRUSTED_HOST.equalsIgnoreCase(uri.getHost())
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getUserInfo() != null) return false;
        String path = uri.getPath();
        return TRUSTED_PATH.equals(path) || (TRUSTED_PATH + "index.html").equals(path);
    }

    private boolean isTrustedPageLoaded() {
        if (web == null || web.getUrl() == null || web.getProgress() < 100) return false;
        try { return isTrustedUrl(Uri.parse(web.getUrl())); }
        catch (Exception e) { return false; }
    }

    private boolean blockNavigation(Uri uri) {
        return !isTrustedUrl(uri);
    }

    private final class BackupBridge {
        @JavascriptInterface
        public void saveBackup(String json) {
            if (!isTrustedPageLoaded()) return;
            if (json == null || json.length() > 5_000_000) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('ไฟล์สำรองใหญ่เกินกำหนด');");
                return;
            }
            pendingBackupJson = json;
            runOnUiThread(() -> {
                if (!isTrustedPageLoaded()) { pendingBackupJson = null; return; }
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.putExtra(Intent.EXTRA_TITLE, "pao-barber-backup.json");
                startActivityForResult(intent, CREATE_BACKUP);
            });
        }

        @JavascriptInterface
        public void restoreBackup() {
            if (!isTrustedPageLoaded()) return;
            runOnUiThread(() -> {
                if (!isTrustedPageLoaded()) return;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("application/json");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(intent, OPEN_BACKUP);
            });
        }
    }

    private void notifyPage(String javascript) {
        runOnUiThread(() -> {
            if (web != null && isTrustedPageLoaded()) web.evaluateJavascript(javascript, null);
        });
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView.setWebContentsDebuggingEnabled(false);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) settings.setSafeBrowsingEnabled(true);
        web.addJavascriptInterface(new BackupBridge(), "PaoNative");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return blockNavigation(request.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return blockNavigation(Uri.parse(url));
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        setContentView(web);
        web.loadUrl(APP_URL);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            pendingBackupJson = null;
            return;
        }
        Uri uri = data.getData();
        if (requestCode == CREATE_BACKUP) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null || pendingBackupJson == null) throw new IllegalStateException("Cannot open backup destination");
                out.write(pendingBackupJson.getBytes(StandardCharsets.UTF_8));
                out.flush();
                pendingBackupJson = null;
                notifyPage("window.nativeBackupSaved && window.nativeBackupSaved();");
            } catch (Exception e) {
                pendingBackupJson = null;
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
                    if (total > 5_000_000) throw new IllegalArgumentException("Backup too large");
                    out.write(buffer, 0, n);
                }
                String encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
                notifyPage("window.receiveNativeBackup && window.receiveNativeBackup('" + encoded + "');");
            } catch (Exception e) {
                notifyPage("window.nativeBackupError && window.nativeBackupError('อ่านไฟล์สำรองไม่สำเร็จ');");
            }
        }
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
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
