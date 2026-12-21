package com.teuji.mzou7agent;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v26 in-app update. Honest mechanics: the app checks a
 * release JSON at a configurable URL
 * ({"versionCode":27,"versionName":"27.0",
 *   "apkUrl":"https://…/MASS-MZOU7-AI-v27.apk","notes":"…"}),
 * downloads the new APK with DownloadManager and opens the
 * system installer, which installs it over the current app
 * without uninstalling (same MASS signature). Without a
 * configured hosting URL it says so plainly — no fake update.
 */
final class AppUpdater {

    private AppUpdater() {}

    static final class Release {
        int versionCode = 0;
        String versionName = "";
        String apkUrl = "";
        String notes = "";
    }

    interface Callback {
        void onResult(Release release, String errorAr);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("mzou7_update",
                Context.MODE_PRIVATE);
    }

    static String releaseUrl(Context ctx) {
        return prefs(ctx).getString("release_url", "");
    }

    static void setReleaseUrl(Context ctx, String url) {
        prefs(ctx).edit().putString("release_url",
                url == null ? "" : url.trim()).apply();
    }

    static int currentVersionCode(Context ctx) {
        try {
            return ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0)
                    .versionCode;
        } catch (Exception e) {
            return 26;
        }
    }

    /** Pure JSON parse (unit-tested); null when unusable. */
    static Release parseRelease(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        Release r = new Release();
        r.versionCode = jsonInt(json, "versionCode");
        r.versionName = jsonString(json, "versionName");
        r.apkUrl = jsonString(json, "apkUrl");
        r.notes = jsonString(json, "notes");
        if (r.versionCode <= 0 || r.apkUrl.isEmpty()
                || !r.apkUrl.startsWith("http")) {
            return null;
        }
        return r;
    }

    private static int jsonInt(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*(\\d+)")
                .matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String jsonString(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key
                        + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(json);
        if (!m.find()) return "";
        return m.group(1).replace("\\/", "/")
                .replace("\\\\", "\\")
                .replace("\\\"", "\"")
                .replace("\\n", "\n");
    }

    static boolean isNewer(Release r, int currentCode) {
        return r != null && r.versionCode > currentCode;
    }

    /** Async check; callback on a background thread. */
    static void check(final Context ctx, final Callback cb) {
        final String url = releaseUrl(ctx);
        if (url.isEmpty()) {
            cb.onResult(null, "لسا ما في رابط إصدارات مضبوط، "
                    + "فما بقدر أفحص تحديث لحالي. حط رابط "
                    + "ملف الإصدار (JSON) هون وبصير التحديث "
                    + "يوصلك داخل التطبيق بدون حذف وتنزيل "
                    + "من أول وجديد.");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection)
                            new URL(url).openConnection();
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(12000);
                    conn.setRequestProperty("User-Agent",
                            "MZOU7AI-MASS");
                    int code = conn.getResponseCode();
                    if (code != 200) {
                        cb.onResult(null, "رابط الإصدارات رد "
                                + "بخطأ " + code
                                + ". تأكد من الرابط وجرّب بعد شوي.");
                        return;
                    }
                    BufferedReader br = new BufferedReader(
                            new InputStreamReader(
                                    conn.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line);
                    }
                    br.close();
                    Release r = parseRelease(sb.toString());
                    if (r == null) {
                        cb.onResult(null, "ملف الإصدار مو مفهوم. "
                                + "لازم يكون JSON فيه versionCode "
                                + "وapkUrl.");
                        return;
                    }
                    cb.onResult(r, "");
                } catch (Exception e) {
                    cb.onResult(null, "ما قدرت أوصل لرابط "
                            + "الإصدارات هلا. تأكد من النت "
                            + "والرابط وجرّب مرة ثانية.");
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }
        }, "mzou7-update-check").start();
    }

    /**
     * Download the APK and open the installer over the current
     * app. Returns an Arabic status/error to show immediately;
     * completion opens the installer by itself.
     */
    static String downloadAndInstall(final Context ctx,
                                     final Release r) {
        if (r == null || r.apkUrl.isEmpty()) {
            return "ما في رابط تنزيل للتحديث.";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !ctx.getPackageManager()
                        .canRequestPackageInstalls()) {
            try {
                Intent perm = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"
                                + ctx.getPackageName()));
                perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(perm);
            } catch (Exception ignored) {}
            return "فعّل «السماح بتثبيت التطبيقات» لـMZOU/7 AI "
                    + "من الشاشة اللي فتحت، وبعدين اضغط تحديث "
                    + "مرة ثانية. التثبيت بيصير فوق النسخة "
                    + "الحالية بدون حذف وبدون ما تخسر شي.";
        }
        try {
            final DownloadManager dm = (DownloadManager)
                    ctx.getSystemService(
                            Context.DOWNLOAD_SERVICE);
            if (dm == null) return "خدمة التنزيل مو متاحة هلا.";
            String fileName = "MASS-MZOU7-AI-v"
                    + (r.versionName.isEmpty()
                            ? String.valueOf(r.versionCode)
                            : r.versionName) + ".apk";
            DownloadManager.Request req =
                    new DownloadManager.Request(
                            Uri.parse(r.apkUrl));
            req.setTitle("تحديث MZOU/7 AI");
            req.setDescription("عم ينزّل النسخة الجديدة…");
            req.setNotificationVisibility(
                    DownloadManager.Request
                            .VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, fileName);
            req.setMimeType(
                    "application/vnd.android.package-archive");
            final long id = dm.enqueue(req);
            BroadcastReceiver done = new BroadcastReceiver() {
                @Override public void onReceive(Context c,
                                                Intent intent) {
                    long doneId = intent.getLongExtra(
                            DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (doneId != id) return;
                    try {
                        c.unregisterReceiver(this);
                    } catch (Exception ignored) {}
                    Uri apk = dm.getUriForDownloadedFile(id);
                    if (apk == null) return;
                    Intent install = new Intent(
                            Intent.ACTION_VIEW);
                    install.setDataAndType(apk,
                            "application/vnd.android"
                                    + ".package-archive");
                    install.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent
                                    .FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        c.startActivity(install);
                    } catch (Exception ignored) {}
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(done, new IntentFilter(
                        DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                        Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(done, new IntentFilter(
                        DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            }
            return "بلّش تنزيل التحديث. بس يخلص بيفتح "
                    + "المثبّت لحاله وبيتثبت فوق النسخة الحالية "
                    + "بدون حذف.";
        } catch (Exception e) {
            return "ما قدرت أبلّش تنزيل التحديث هلا. جرّب "
                    + "بعد شوي.";
        }
    }

    /** Notify once per new version when a check finds one. */
    static void notifyIfNewer(Context ctx, Release r) {
        if (!isNewer(r, currentVersionCode(ctx))) return;
        SharedPreferences p = prefs(ctx);
        if (p.getInt("notified_code", 0) == r.versionCode) return;
        p.edit().putInt("notified_code", r.versionCode).apply();
        AppNotify.notify(ctx, AppNotify.UPDATE,
                "في تحديث جديد لـMZOU/7 AI",
                "النسخة " + (r.versionName.isEmpty()
                        ? String.valueOf(r.versionCode)
                        : r.versionName)
                        + " جاهزة. افتح التطبيق وحدّث من "
                        + "القائمة الجانبية بدون حذف.",
                "chat");
    }
}
