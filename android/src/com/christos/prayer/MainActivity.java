package com.christos.prayer;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.Calendar;

public class MainActivity extends Activity {
    private static final int REQ_POST_NOTIF = 101;
    private WebView webView;
    private String pendingType = null;
    private int pendingHour = -1;
    private boolean pageLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AlarmScheduler.ensureChannel(this);
        extractLaunchExtras(getIntent());

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new ChristosBridge(), "ChristosNative");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                pageLoaded = true;
                dispatchPendingLaunch();
            }
        });

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");

        // Gently request notification permission on Android 13+ on first launch
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_POST_NOTIF);
            }
        }

        AlarmScheduler.scheduleNextAlarms(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        extractLaunchExtras(intent);
        dispatchPendingLaunch();
    }

    private void extractLaunchExtras(Intent intent) {
        if (intent == null) return;
        String t = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE);
        if (t != null && !t.isEmpty()) {
            pendingType = "study".equals(t) ? "study" : "prayer";
            pendingHour = intent.getIntExtra(AlarmScheduler.EXTRA_HOUR, Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
            intent.removeExtra(AlarmScheduler.EXTRA_TYPE);
        }
    }

    private void dispatchPendingLaunch() {
        if (!pageLoaded || pendingType == null || webView == null) return;
        final String t = pendingType;
        final int h = pendingHour >= 0 ? pendingHour : Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        pendingType = null;
        pendingHour = -1;
        webView.post(() -> webView.evaluateJavascript(
                "if (window.christosOpenFromNotification) window.christosOpenFromNotification('" + t + "', " + h + ");",
                null
        ));
    }

    @Override
    public void onBackPressed() {
        if (webView != null && pageLoaded) {
            webView.evaluateJavascript(
                    "window.christosHandleBack ? window.christosHandleBack() : false",
                    result -> {
                        if (!"true".equals(result)) {
                            runOnUiThread(MainActivity.super::onBackPressed);
                        }
                    }
            );
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIF) {
            AlarmScheduler.scheduleNextAlarms(this);
            if (webView != null && pageLoaded) {
                webView.post(() -> webView.evaluateJavascript("if (window.christosRefreshNotifStatus) window.christosRefreshNotifStatus();", null));
            }
        }
    }

    private class ChristosBridge {
        @JavascriptInterface
        public void syncSettings(String json) {
            if (json != null && !json.isEmpty()) {
                AlarmScheduler.saveSettingsJson(MainActivity.this, json);
            }
        }

        @JavascriptInterface
        public String getNotificationStatus() {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            boolean notifEnabled = nm == null || nm.areNotificationsEnabled();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notifEnabled = false;
                }
            }
            if (!notifEnabled) return "denied";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                if (am != null && !am.canScheduleExactAlarms()) {
                    return "exact_needed";
                }
            }
            return "granted";
        }

        @JavascriptInterface
        public void requestNotificationPermission() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_POST_NOTIF);
                } else {
                    Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    startActivity(i);
                }
            });
        }

        @JavascriptInterface
        public void openExactAlarmSettings() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                        i.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception ignored) {
                    }
                }
            });
        }

        @JavascriptInterface
        public void testNotification(String type) {
            String safe = "study".equals(type) ? "study" : "prayer";
            AlarmScheduler.postReminderNotification(MainActivity.this, safe, Calendar.getInstance().get(Calendar.HOUR_OF_DAY), true);
        }

        @JavascriptInterface
        public void exportJsonFile(String filename, String content) {
            runOnUiThread(() -> {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("application/json");
                share.putExtra(Intent.EXTRA_SUBJECT, filename);
                share.putExtra(Intent.EXTRA_TEXT, content);
                startActivity(Intent.createChooser(share, "Save or share Christos backup"));
            });
        }
    }
}
