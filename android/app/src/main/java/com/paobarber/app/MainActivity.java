package com.paobarber.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.view.WindowInsets;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView web;
    private volatile boolean trustedPageReady = false;
    private String pendingBackupJson;
    private String pendingCsv;
    private static final int CREATE_BACKUP = 4101;
    private static final int OPEN_BACKUP = 4102;
    private static final int CREATE_CSV = 4103;
    private static final String APP_URL = "https://appassets.androidplatform.net/assets/index.html";

    private boolean isTrustedPageLoaded() {
        return web != null && trustedPageReady;
    }

    private final class BackupBridge {
        @JavascriptInterface
        public void saveBackup(String json) {
            if (!isTrustedPageLoaded()) return;
            if (json == null || json.getBytes(StandardCharsets.UTF_8).length > 5_000_000) {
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
        public void saveCsv(String csv) {
            if (!isTrustedPageLoaded()) return;
            if (csv == null || csv.getBytes(StandardCharsets.UTF_8).length > 5_000_000) {
                notifyPage("window.nativeCsvError && window.nativeCsvError('ไฟล์ CSV ใหญ่เกินกำหนด');");
                return;
            }
            pendingCsv = csv;
            runOnUiThread(() -> {
                if (!isTrustedPageLoaded()) { pendingCsv = null; return; }
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/csv");
                intent.putExtra(Intent.EXTRA_TITLE, "pao-barber-history.csv");
                startActivityForResult(intent, CREATE_CSV);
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
        getWindow().setStatusBarColor(Color.rgb(11, 16, 32));
        getWindow().setNavigationBarColor(Color.rgb(11, 16, 32));
        getWindow().getDecorView().setSystemUiVisibility(0);
        WebView.setWebContentsDebuggingEnabled(false);
        web = new WebView(this);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            web.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        web.addJavascriptInterface(new BackupBridge(), "PaoNative");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                trustedPageReady = false;
            }
            @Override public void onPageFinished(WebView view, String url) {
                trustedPageReady = true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true;
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
            }
        });
        setContentView(web);
        try (InputStream in = getAssets().open("index.html");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            String html = out.toString("UTF-8");
            web.loadDataWithBaseURL(APP_URL, html, "text/html", "UTF-8", null);
        } catch (Exception e) {
            finish();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            pendingBackupJson = null;
            pendingCsv = null;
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
        } else if (requestCode == CREATE_CSV) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null || pendingCsv == null) throw new IllegalStateException("Cannot open CSV destination");
                out.write(("\uFEFF" + pendingCsv).getBytes(StandardCharsets.UTF_8));
                out.flush();
                pendingCsv = null;
                notifyPage("window.nativeCsvSaved && window.nativeCsvSaved();");
            } catch (Exception e) {
                pendingCsv = null;
                notifyPage("window.nativeCsvError && window.nativeCsvError('ส่งออก CSV ไม่สำเร็จ');");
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
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        trustedPageReady = false;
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
