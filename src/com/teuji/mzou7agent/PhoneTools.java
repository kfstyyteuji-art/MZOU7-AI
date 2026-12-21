package com.teuji.mzou7agent;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v7 extra phone control: official Android intents only.
 *
 * Safety contract (do not weaken when wiring the UI):
 *  - Nothing here sends SMS, places calls, uninstalls, or installs
 *    silently. Dial/SMS open a draft the user confirms; uninstall and
 *    APK install go through the system confirmation screens.
 *  - installApk() refuses unless the caller passes userConfirmed=true
 *    AND fileChecked=true (the caller inspected the file first, e.g.
 *    via inspectApkArchive), and it checks canRequestPackageInstalls.
 *  - No shell execution, no root, no Shizuku binder calls: ADB/Shizuku
 *    support here is detection + honest Arabic setup steps only.
 *  - Force-stopping other apps is impossible for a normal app; the
 *    method for it returns that explanation plus the real alternative.
 *
 * Pure helpers (formatBytes, isSafeWebUrl, sanitizePhoneNumber,
 * settingsKeys) have no Android dependencies and are unit-tested in
 * test/V7PhoneTest.java.
 */
final class PhoneTools {

    private PhoneTools() {}

    static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    /** Permission Shizuku grants to apps the user authorises inside it. */
    static final String SHIZUKU_PERMISSION =
            "moe.shizuku.manager.permission.API_V23";

    static final class ActionResult {
        final boolean ok;
        final String arabic;
        ActionResult(boolean ok, String arabic) {
            this.ok = ok;
            this.arabic = arabic;
        }
    }

    // =====================================================================
    // Settings screens
    // =====================================================================

    /** Keys accepted by {@link #settingsIntent(Context, String)}. */
    static final String[] SETTINGS_KEYS = {
            "wifi", "bluetooth", "battery", "apps", "accessibility",
            "notifications", "notification_access", "storage",
            "developer", "unknown_sources", "all"
    };

    static String settingsLabelArabic(String key) {
        if (key == null) return "";
        switch (key) {
            case "wifi": return "إعدادات الواي فاي";
            case "bluetooth": return "إعدادات البلوتوث";
            case "battery": return "البطارية واستهلاكها";
            case "apps": return "التطبيقات المثبتة";
            case "accessibility": return "إمكانية الوصول";
            case "notifications": return "إشعارات هذا التطبيق";
            case "notification_access": return "الوصول إلى الإشعارات";
            case "storage": return "التخزين";
            case "developer": return "خيارات المطوّر";
            case "unknown_sources": return "التثبيت من مصادر غير معروفة";
            case "all": return "كل الإعدادات";
            default: return key;
        }
    }

    /**
     * Intent for a specific system settings screen, or null for an
     * unknown key. Some OEM ROMs lack a screen; callers should use
     * {@link #openSettings} which reports failure instead of crashing.
     */
    static Intent settingsIntent(Context ctx, String key) {
        if (key == null) return null;
        switch (key) {
            case "wifi":
                return new Intent(Settings.ACTION_WIFI_SETTINGS);
            case "bluetooth":
                return new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            case "battery":
                return new Intent(Intent.ACTION_POWER_USAGE_SUMMARY);
            case "apps":
                return new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS);
            case "accessibility":
                return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            case "notifications": {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
                return i;
            }
            case "notification_access":
                return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            case "storage":
                return new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
            case "developer":
                return new Intent(
                        Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            case "unknown_sources": {
                Intent i = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                i.setData(Uri.parse("package:" + ctx.getPackageName()));
                return i;
            }
            case "all":
                return new Intent(Settings.ACTION_SETTINGS);
            default:
                return null;
        }
    }

    static ActionResult openSettings(Context ctx, String key) {
        Intent i = settingsIntent(ctx, key);
        if (i == null) {
            return new ActionResult(false, "شاشة إعدادات غير معروفة: " + key);
        }
        return start(ctx, i, "طلبت فتح " + settingsLabelArabic(key) + " (الظهور غير متحقق منه)");
    }

    // =====================================================================
    // Apps: info / uninstall / force-stop honesty
    // =====================================================================

    /** System "App info" page (force stop, storage, permissions live there). */
    static Intent appInfoIntent(String pkg) {
        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        i.setData(Uri.parse("package:" + pkg));
        return i;
    }

    /**
     * Uninstall request. Android always shows its own confirmation
     * dialog; this can never remove an app silently.
     */
    static Intent uninstallIntent(String pkg) {
        return new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
    }

    static ActionResult requestUninstall(Context ctx, String pkg) {
        if (!isPackageInstalled(ctx, pkg)) {
            return new ActionResult(false, "التطبيق غير مثبت أصلاً: " + pkg);
        }
        if (pkg.equals(ctx.getPackageName())) {
            return new ActionResult(false,
                    "هذا هو التطبيق نفسه؛ إلغاء تثبيته من صفحة معلومات التطبيق إن أردت.");
        }
        return start(ctx, uninstallIntent(pkg),
                "طلبت فتح شاشة إلغاء التثبيت — النظام سيطلب تأكيدك قبل الحذف.");
    }

    /**
     * Honest answer for "force-stop app X": a normal app cannot do it.
     * Returns the explanation; the real alternative is the system App
     * info page, which has the Force stop button.
     */
    static String forceStopExplanationArabic(String pkg) {
        return "إغلاق «" + pkg + "» قسرياً غير متاح لتطبيق عادي: أندرويد "
                + "يحجز الإغلاق القسري للنظام ولصفحة «معلومات التطبيق»، "
                + "ولا يمنحه إلا لصلاحيات خاصة (نظام/روت/ADB مصرّح). "
                + "البديل الحقيقي: أفتح لك صفحة معلومات التطبيق وفيها زر "
                + "«إيقاف قسري» تضغطه بنفسك.";
    }

    static ActionResult openAppInfo(Context ctx, String pkg) {
        return start(ctx, appInfoIntent(pkg),
                "طلبت فتح صفحة معلومات التطبيق " + pkg + " — زر الإيقاف القسري والتخزين والأذونات هناك تضغطها بنفسك");
    }

    static boolean isPackageInstalled(Context ctx, String pkg) {
        if (pkg == null) return false;
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Installed launchable package names, for ToolCatalog status
     * checks. v16: launcher query only — QUERY_ALL_PACKAGES was
     * removed (Play Protect risk flag); explicit <queries>
     * packages in the manifest cover known tools.
     */
    static java.util.Set<String> installedPackages(Context ctx) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String[] pair : installedAppPairs(ctx)) {
            out.add(pair[1]);
        }
        return out;
    }

    // =====================================================================
    // Share / open / pick files (SAF)
    // =====================================================================

    static Intent shareTextIntent(String text, String chooserTitle) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
        return Intent.createChooser(i,
                chooserTitle == null ? "مشاركة" : chooserTitle);
    }

    /** Share a file URI (e.g. from ShareProvider). Grants read access. */
    static Intent shareFileIntent(Uri uri, String mime, String chooserTitle) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime == null ? "*/*" : mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return Intent.createChooser(i,
                chooserTitle == null ? "مشاركة ملف" : chooserTitle);
    }

    /** Open a file with whatever app handles its type. */
    static Intent openFileIntent(Uri uri, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, mime == null ? "*/*" : mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return i;
    }

    static ActionResult openFile(Context ctx, Uri uri, String mime) {
        if (uri == null) return new ActionResult(false, "لا يوجد ملف لفتحه.");
        return start(ctx, openFileIntent(uri, mime), "طلبت فتح الملف (الظهور غير متحقق منه).");
    }

    // SAF pickers: the caller starts these with startActivityForResult /
    // ActivityResultLauncher and handles the returned URI(s) itself,
    // including takePersistableUriPermission when it wants to keep access.

    static Intent pickImagesIntent(boolean multiple) {
        return pickIntent("image/*", multiple);
    }

    static Intent pickVideosIntent(boolean multiple) {
        return pickIntent("video/*", multiple);
    }

    /** @param mime e.g. any-type, "application/pdf", "text/..." */
    static Intent pickFilesIntent(String mime, boolean multiple) {
        return pickIntent(mime == null ? "*/*" : mime, multiple);
    }

    private static Intent pickIntent(String mime, boolean multiple) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return i;
    }

    /** Folder picker (SAF tree). Caller keeps the tree URI permission. */
    static Intent pickFolderIntent() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    }

    // =====================================================================
    // APK install (user-confirmed, file-checked, system dialog)
    // =====================================================================

    /** Whether Android currently lets this app request APK installs. */
    static boolean canInstallApks(Context ctx) {
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    static final String INSTALL_PERMISSION_EXPLANATION_ARABIC =
            "لتثبيت APK من خارج المتجر يحتاج أندرويد إذن «التثبيت من "
            + "مصادر غير معروفة» لهذا التطبيق تحديداً. سأفتح لك صفحة "
            + "الإذن في الإعدادات لتفعّله بنفسك إن وافقت، وبعدها يظهر "
            + "حوار التثبيت الرسمي من النظام لتأكيدك النهائي. "
            + "ثبّت فقط ملفات من مصدر تثق به.";

    static Intent installApkIntent(Uri apkUri) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(apkUri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // ClipData grant so the system installer can read a SAF URI.
        i.setClipData(android.content.ClipData.newRawUri(
                "APK", apkUri));
        return i;
    }

    /**
     * Inspect an APK file before offering to install it.
     * @return Arabic summary (name/package/version/minSdk), or null if
     *         the file is not a readable APK.
     */
    static String inspectApkArchive(Context ctx, File apkFile) {
        if (apkFile == null || !apkFile.isFile()) return null;
        PackageManager pm = ctx.getPackageManager();
        @SuppressWarnings("deprecation")
        PackageInfo info = pm.getPackageArchiveInfo(
                apkFile.getAbsolutePath(), 0);
        if (info == null || info.applicationInfo == null) return null;
        info.applicationInfo.sourceDir = apkFile.getAbsolutePath();
        info.applicationInfo.publicSourceDir = apkFile.getAbsolutePath();
        CharSequence label = pm.getApplicationLabel(info.applicationInfo);
        int minSdk = info.applicationInfo.minSdkVersion;
        return "التطبيق: " + label
                + "\nالحزمة: " + info.packageName
                + "\nالإصدار: " + info.versionName
                + "\nالحد الأدنى لأندرويد: API " + minSdk
                + "\nحجم الملف: " + formatBytes(apkFile.length());
    }

    /**
     * Request installation of an APK the user picked.
     *
     * Refuses unless BOTH flags are true: the user explicitly confirmed
     * in our UI, and the caller already inspected the file (e.g.
     * inspectApkArchive returned a summary the user saw). Even then,
     * Android shows its own install confirmation — never silent.
     */
    static ActionResult installApk(Context ctx, Uri apkUri,
                                   boolean userConfirmed,
                                   boolean fileChecked) {
        if (apkUri == null) {
            return new ActionResult(false, "لا يوجد ملف APK محدد.");
        }
        if (!userConfirmed) {
            return new ActionResult(false,
                    "لن أثبّت شيئاً دون موافقتك الصريحة أولاً.");
        }
        if (!fileChecked) {
            return new ActionResult(false,
                    "لن أثبّت ملفاً لم يتم فحصه وعرض بياناته عليك أولاً.");
        }
        if (!canInstallApks(ctx)) {
            return new ActionResult(false,
                    INSTALL_PERMISSION_EXPLANATION_ARABIC);
        }
        return start(ctx, installApkIntent(apkUri),
                "طلبت فتح مثبّت النظام — راجع الاسم والأذونات ثم أكّد التثبيت بنفسك.");
    }

    // =====================================================================
    // Web / store / call / SMS drafts
    // =====================================================================

    /** Only public https links are opened; http/private refused. */
    static boolean isSafeWebUrl(String url) {
        return url != null && WebTools.isPublicHttpsUrl(url.trim());
    }

    static ActionResult openUrl(Context ctx, String url) {
        if (!isSafeWebUrl(url)) {
            String reason = WebTools.urlBlockReason(
                    url == null ? "" : url.trim());
            return new ActionResult(false,
                    "رابط مرفوض، لن أفتحه: " + url
                            + (reason == null ? "" : " — " + reason));
        }
        return start(ctx,
                new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())),
                "طلبت فتح الرابط (الظهور غير متحقق منه).");
    }

    /** Play Store page for a package, with web fallback. */
    static ActionResult openStorePage(Context ctx, String pkg) {
        Intent market = new Intent(Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + pkg));
        ActionResult r = start(ctx, market, "طلبت فتح صفحة التطبيق في المتجر.");
        if (r.ok) return r;
        return openUrl(ctx,
                "https://play.google.com/store/apps/details?id=" + pkg);
    }

    /**
     * v18 exact download: known app -> its exact store page by
     * package; unknown -> store search for the exact name, with
     * the matcher rule stated (verify name/developer, never the
     * first result blindly, never a different app).
     */
    static ActionResult openExactAppStore(Context ctx, String name) {
        String pkg = AppDownloadMatcher.knownPackage(name);
        if (!pkg.isEmpty()) {
            ActionResult r = openStorePage(ctx, pkg);
            return new ActionResult(r.ok,
                    "فتحت صفحة «" + name + "» الصحيحة في المتجر "
                    + "بحزمتها المعروفة، مو أول نتيجة بحث. "
                    + "تحقق من الاسم والمطور قبل ضغط تثبيت.");
        }
        Intent search = new Intent(Intent.ACTION_VIEW, Uri.parse(
                "market://search?q=" + Uri.encode(name)
                        + "&c=apps"));
        ActionResult r = start(ctx, search,
                "فتحت بحث المتجر عن «" + name + "».");
        if (!r.ok) {
            r = openUrl(ctx, "https://play.google.com/store/search?q="
                    + Uri.encode(name) + "&c=apps");
        }
        return new ActionResult(r.ok, r.arabic
                + " رح أقارن كل النتائج بالاسم المطلوب وأتحقق "
                + "من صفحة التطبيق (الاسم والمطور) قبل أي تثبيت، "
                + "وما رح أنزّل أول تطبيق بيظهر إذا مش هو المطلوب.");
    }

    /** Keep digits and a leading + only; strips spaces/dashes/brackets. */
    static String sanitizePhoneNumber(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        String s = raw.trim();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isDigit(c)) sb.append(c);
            else if (c == '+' && sb.length() == 0) sb.append(c);
        }
        return sb.toString();
    }

    /** Dialer with the number filled in — the user presses call. */
    static Intent dialDraftIntent(String number) {
        return new Intent(Intent.ACTION_DIAL,
                Uri.parse("tel:" + sanitizePhoneNumber(number)));
    }

    static ActionResult openDialDraft(Context ctx, String number) {
        String n = sanitizePhoneNumber(number);
        if (n.length() < 3) {
            return new ActionResult(false, "رقم هاتف غير صالح: " + number);
        }
        return start(ctx, dialDraftIntent(n),
                "جهّزت الرقم في شاشة الاتصال — اضغط زر الاتصال بنفسك.");
    }

    /** SMS composer with text filled in — the user presses send. */
    static Intent smsDraftIntent(String number, String body) {
        Intent i = new Intent(Intent.ACTION_SENDTO,
                Uri.parse("smsto:" + sanitizePhoneNumber(number)));
        if (body != null) i.putExtra("sms_body", body);
        return i;
    }

    static ActionResult openSmsDraft(Context ctx, String number, String body) {
        String n = sanitizePhoneNumber(number);
        if (n.length() < 3) {
            return new ActionResult(false, "رقم هاتف غير صالح: " + number);
        }
        return start(ctx, smsDraftIntent(n, body),
                "جهّزت الرسالة كمسودة — راجعها واضغط إرسال بنفسك.");
    }

    // =====================================================================
    // Real device info + tool compatibility
    // =====================================================================

    static final class DeviceInfo {
        String manufacturer = "";
        String model = "";
        String androidRelease = "";
        int sdkInt = 0;
        String[] abis = new String[0];
        long totalRamBytes = -1;
        long availRamBytes = -1;
        long totalStorageBytes = -1;
        long freeStorageBytes = -1;
        int batteryPercent = -1;   // -1 = unknown
        boolean charging = false;

        String summaryArabic() {
            StringBuilder sb = new StringBuilder();
            sb.append("الجهاز: ").append(manufacturer).append(' ').append(model);
            sb.append("\nأندرويد: ").append(androidRelease)
                    .append(" (API ").append(sdkInt).append(')');
            sb.append("\nالمعالج/ABI: ")
                    .append(abis.length > 0 ? abis[0] : "غير معروف");
            if (totalRamBytes > 0) {
                sb.append("\nالذاكرة: ").append(formatBytes(availRamBytes))
                        .append(" متاحة من ").append(formatBytes(totalRamBytes));
            }
            if (totalStorageBytes > 0) {
                sb.append("\nالتخزين: ").append(formatBytes(freeStorageBytes))
                        .append(" حرة من ").append(formatBytes(totalStorageBytes));
            }
            if (batteryPercent >= 0) {
                sb.append("\nالبطارية: ").append(batteryPercent).append('%');
                if (charging) sb.append(" (تشحن الآن)");
            }
            return sb.toString();
        }
    }

    static DeviceInfo deviceInfo(Context ctx) {
        DeviceInfo d = new DeviceInfo();
        d.manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        d.model = Build.MODEL == null ? "" : Build.MODEL;
        d.androidRelease = Build.VERSION.RELEASE == null
                ? "" : Build.VERSION.RELEASE;
        d.sdkInt = Build.VERSION.SDK_INT;
        d.abis = Build.SUPPORTED_ABIS == null
                ? new String[0] : Build.SUPPORTED_ABIS;

        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityManager.MemoryInfo mi =
                        new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                d.totalRamBytes = mi.totalMem;
                d.availRamBytes = mi.availMem;
            }
        } catch (Exception ignored) {}

        try {
            StatFs fs = new StatFs(
                    Environment.getDataDirectory().getAbsolutePath());
            d.totalStorageBytes = fs.getTotalBytes();
            d.freeStorageBytes = fs.getAvailableBytes();
        } catch (Exception ignored) {}

        try {
            Intent batt = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batt != null) {
                int level = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    d.batteryPercent = Math.round(level * 100f / scale);
                }
                int status = batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                d.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Exception ignored) {}

        return d;
    }

    /** Compatibility verdict (Arabic) for a catalog tool on this phone. */
    static ToolCatalog.CompatResult checkToolCompat(Context ctx,
                                                    ToolCatalog.Tool tool) {
        DeviceInfo d = deviceInfo(ctx);
        return ToolCatalog.compatForTool(tool, d.sdkInt, d.abis,
                d.freeStorageBytes);
    }

    /** Human size: B / KB / MB / GB. Pure; unit-tested. */
    static String formatBytes(long bytes) {
        if (bytes < 0) return "غير معروف";
        if (bytes < 1024) return bytes + "B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0fKB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.0fMB", mb);
        return String.format(Locale.US, "%.1fGB", mb / 1024.0);
    }

    // =====================================================================
    // ADB / Shizuku detection (no shell, no binder, no claimed privilege)
    // =====================================================================

    static final class ShizukuStatus {
        boolean appInstalled = false;
        String versionName = null;
        /**
         * Whether the user authorised THIS app inside Shizuku.
         * null = cannot tell (permission not declared in our manifest,
         * so Android cannot have granted it yet).
         */
        Boolean permissionGranted = null;
        /** Wireless-debugging toggle state; null = unreadable. */
        Boolean wirelessDebuggingOn = null;
        /** USB-debugging (adb_enabled) toggle state; null = unreadable. */
        Boolean usbDebuggingOn = null;
        Boolean developerOptionsOn = null;
        String noteArabic = "";

        String summaryArabic() {
            StringBuilder sb = new StringBuilder();
            if (!appInstalled) {
                sb.append("Shizuku غير مثبت على الهاتف.");
            } else {
                sb.append("Shizuku مثبت");
                if (versionName != null) {
                    sb.append(" (إصدار ").append(versionName).append(')');
                }
                sb.append('.');
                if (permissionGranted == null) {
                    sb.append(" حالة تصريح هذا التطبيق داخل Shizuku غير "
                            + "قابلة للفحص بعد (الإذن غير مصرّح في التطبيق).");
                } else if (permissionGranted) {
                    sb.append(" هذا التطبيق مصرّح له داخل Shizuku ✓");
                } else {
                    sb.append(" هذا التطبيق غير مصرّح له داخل Shizuku بعد.");
                }
            }
            if (developerOptionsOn != null) {
                sb.append("\nخيارات المطوّر: ")
                        .append(developerOptionsOn ? "مفعّلة" : "غير مفعّلة");
            }
            if (wirelessDebuggingOn != null) {
                sb.append("\nالتصحيح اللاسلكي: ")
                        .append(wirelessDebuggingOn ? "مفعّل" : "غير مفعّل");
            }
            if (usbDebuggingOn != null) {
                sb.append("\nتصحيح USB: ")
                        .append(usbDebuggingOn ? "مفعّل" : "غير مفعّل");
            }
            if (!noteArabic.isEmpty()) sb.append('\n').append(noteArabic);
            return sb.toString();
        }
    }

    /**
     * Detect Shizuku + debugging indicators through public APIs only.
     * Deliberately does NOT claim the Shizuku service is running: that
     * state is only knowable through Shizuku's own API library/binder
     * handshake, which this module does not bundle. What we can check
     * honestly: app presence/version, the API_V23 permission grant
     * (meaningful once the coordinator declares it in the manifest),
     * and the system debugging toggles as indicators.
     */
    static ShizukuStatus shizukuStatus(Context ctx) {
        ShizukuStatus s = new ShizukuStatus();
        try {
            PackageInfo pi = ctx.getPackageManager()
                    .getPackageInfo(SHIZUKU_PACKAGE, 0);
            s.appInstalled = true;
            s.versionName = pi.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            s.appInstalled = false;
        }

        if (s.appInstalled) {
            // checkPermission works for any permission string, but the
            // grant can only exist if our manifest declares it. Detect
            // declaration via requestedPermissions; otherwise report
            // "unknown" instead of a misleading "denied".
            if (declaresPermission(ctx, SHIZUKU_PERMISSION)) {
                s.permissionGranted = ctx.checkSelfPermission(
                        SHIZUKU_PERMISSION)
                        == PackageManager.PERMISSION_GRANTED;
            } else {
                s.permissionGranted = null;
            }
        }

        s.developerOptionsOn = globalSettingOn(ctx,
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED);
        s.usbDebuggingOn = globalSettingOn(ctx, Settings.Global.ADB_ENABLED);
        // "adb_wifi_enabled" is the wireless-debugging toggle (API 30+).
        // It is a readable Global key on most ROMs; treat failure as
        // "unknown", never as "off".
        s.wirelessDebuggingOn = globalSettingOn(ctx, "adb_wifi_enabled");

        s.noteArabic = "ملاحظة صادقة: لا أستطيع تأكيد أن خدمة Shizuku "
                + "تعمل الآن دون مكتبتها الرسمية؛ الفحص أعلاه مؤشرات فقط، "
                + "ولا أنفّذ أي أوامر shell.";
        return s;
    }

    private static boolean declaresPermission(Context ctx, String permission) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(
                    ctx.getPackageName(),
                    PackageManager.GET_PERMISSIONS);
            if (pi.requestedPermissions == null) return false;
            for (String p : pi.requestedPermissions) {
                if (permission.equals(p)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** @return TRUE/FALSE for a 1/0 Global setting, null if unreadable. */
    private static Boolean globalSettingOn(Context ctx, String key) {
        try {
            int v = Settings.Global.getInt(ctx.getContentResolver(), key, -1);
            if (v < 0) return null;
            return v != 0;
        } catch (Exception e) {
            return null;
        }
    }

    /** Honest Arabic activation steps (wireless debugging path). */
    static final String SHIZUKU_STEPS_ARABIC =
            "تفعيل Shizuku دون روت ودون كمبيوتر (أندرويد 11 أو أحدث):\n"
            + "1) ثبّت Shizuku من مصدره الرسمي فقط (Google Play أو "
            + "shizuku.rikka.app) وتأكد أن الحزمة moe.shizuku.privileged.api.\n"
            + "2) فعّل «خيارات المطوّر»: الإعدادات ← حول الهاتف ← اضغط "
            + "«رقم الإصدار» 7 مرات.\n"
            + "3) من خيارات المطوّر فعّل «التصحيح اللاسلكي» وابقَ على "
            + "نفس شبكة الواي فاي.\n"
            + "4) افتح Shizuku ← «البدء عبر التصحيح اللاسلكي» ← «إقران» "
            + "وأدخل رمز الإقران الذي يظهر في إعدادات التصحيح اللاسلكي.\n"
            + "5) بعد نجاح الإقران اضغط «بدء» داخل Shizuku، ثم صرّح "
            + "لهذا التطبيق من قائمة التطبيقات المصرّحة داخل Shizuku.\n"
            + "تنبيهات صادقة: الخدمة تتوقف عند إعادة تشغيل الهاتف وتحتاج "
            + "إعادة بدء؛ الصلاحية بحدود ADB (shell) وليست روتاً كاملاً؛ "
            + "ولا تمنح التصريح إلا لتطبيقات تثق بها.";

    static ActionResult openShizukuApp(Context ctx) {
        Intent launch = ctx.getPackageManager()
                .getLaunchIntentForPackage(SHIZUKU_PACKAGE);
        if (launch == null) {
            return new ActionResult(false,
                    "Shizuku غير مثبت؛ ثبّته من مصدره الرسمي أولاً.");
        }
        return start(ctx, launch, "طلبت فتح تطبيق Shizuku (الظهور غير متحقق منه).");
    }

    // =====================================================================
    // Natural phone commands (pure parsing; execution in surfaces)
    // =====================================================================

    static final String CMD_PICK_FILE = "pick_file";
    static final String CMD_PICK_IMAGE = "pick_image";
    static final String CMD_PICK_VIDEO = "pick_video";
    static final String CMD_PICK_FOLDER = "pick_folder";
    static final String CMD_INSTALL_APK = "install_apk";
    static final String CMD_INSTALL_APP = "install_app";
    static final String CMD_APP_INFO = "app_info";
    static final String CMD_FORCE_STOP = "force_stop";
    static final String CMD_SHIZUKU_STEPS = "shizuku_steps";
    static final String CMD_SHIZUKU_OPEN = "shizuku_open";
    static final String CMD_SHARE_TEXT = "share_text";
    static final String CMD_SMS_DRAFT = "sms_draft";
    static final String CMD_DIAL_DRAFT = "dial_draft";
    static final String CMD_SET_ALARM = "set_alarm";
    static final String CMD_SET_REMINDER = "set_reminder";
    static final String CMD_CALL_CONTACT = "call_contact";

    static final class PhoneCommand {
        String kind = "";
        String arg = "";     // app name / share text / sms body
        String number = "";  // sms/dial/call
        AssistantActions.Parsed assistant; // alarm/reminder/call
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    private static String after(String raw, String... markers) {
        String lower = raw.toLowerCase(Locale.US);
        for (String m : markers) {
            int i = lower.indexOf(m.toLowerCase(Locale.US));
            if (i >= 0) {
                return raw.substring(i + m.length()).trim()
                        .replaceFirst("^[:：\\s]+", "");
            }
        }
        return "";
    }

    private static String extractNumber(String raw) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\+?[0-9][0-9\\s-]{5,}[0-9]").matcher(raw);
        return m.find() ? sanitizePhoneNumber(m.group()) : "";
    }

    /**
     * Strict natural-command parse. Returns null for anything that
     * is not clearly a phone-tool command, so creation/search/phone
     * control are never hijacked.
     */
    static PhoneCommand parseCommand(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        if (ExternalTools.isNegatedOpen(raw)) return null;
        String t = CommandParser.normalize(raw);
        PhoneCommand c = new PhoneCommand();
        // v14 named-assistant everyday actions first: alarm,
        // reminder, call a contact by name.
        AssistantActions.Parsed assistant = AssistantActions.parse(raw);
        if (assistant != null) {
            c.assistant = assistant;
            c.arg = assistant.contactName;
            c.number = assistant.number;
            c.kind = "alarm".equals(assistant.kind) ? CMD_SET_ALARM
                    : "reminder".equals(assistant.kind)
                    ? CMD_SET_REMINDER : CMD_CALL_CONTACT;
            return c;
        }

        if (has(t, "خطوات شيزوكو", "خطوات shizuku", "كيف افعل شيزوكو",
                "كيف اشغل شيزوكو", "فعل شيزوكو", "تفعيل شيزوكو",
                "شرح شيزوكو")) {
            c.kind = CMD_SHIZUKU_STEPS;
            return c;
        }
        if (has(t, "افتح شيزوكو", "افتح shizuku", "شغل شيزوكو")) {
            c.kind = CMD_SHIZUKU_OPEN;
            return c;
        }
        if (has(t, "ثبت apk", "تثبيت apk", "ثبت ملف apk",
                "ثبّت apk", "install apk")
                || (has(t, "ثبت", "تثبيت") && t.contains("apk"))) {
            c.kind = CMD_INSTALL_APK;
            return c;
        }
        // v18: «نزّل/ثبّت تطبيق X» = exact app, never first result.
        String installName = AppDownloadMatcher.requestedName(raw);
        if (!installName.isEmpty()
                && !installName.toLowerCase().contains("apk")
                && has(t, "تطبيق")) {
            c.kind = CMD_INSTALL_APP;
            c.arg = installName.replaceFirst(
                    "^(تطبيق|التطبيق)\\s+", "").trim();
            return c;
        }
        boolean pick = has(t, "اختار", "اختر", "منتقي", "انتقي");
        if (pick && has(t, "مجلد", "فولدر")) {
            c.kind = CMD_PICK_FOLDER;
            return c;
        }
        if (pick && has(t, "صوره", "صور", "صورة")) {
            c.kind = CMD_PICK_IMAGE;
            return c;
        }
        if (pick && has(t, "فيديو")) {
            c.kind = CMD_PICK_VIDEO;
            return c;
        }
        if (pick && has(t, "ملف", "ملفات")) {
            c.kind = CMD_PICK_FILE;
            return c;
        }
        if (has(t, "ايقاف قسري", "اوقف قسريا", "وقف قسريا",
                "اغلق قسريا", "سكر قسريا", "force stop")) {
            c.kind = CMD_FORCE_STOP;
            c.arg = appNameArg(raw, t);
            return c;
        }
        if (has(t, "معلومات تطبيق", "معلومات التطبيق",
                "صفحه معلومات", "app info")) {
            c.kind = CMD_APP_INFO;
            c.arg = appNameArg(raw, t);
            return c;
        }
        if (has(t, "شارك هالنص", "شارك النص", "مشاركه نص",
                "شارك:")) {
            c.kind = CMD_SHARE_TEXT;
            c.arg = after(raw, "شارك هالنص", "شارك النص",
                    "مشاركة نص", "شارك");
            if (c.arg.isEmpty()) c.arg = raw;
            return c;
        }
        String number = extractNumber(raw);
        if (!number.isEmpty() && has(t, "sms", "مسوده رساله",
                "رساله نصيه", "مسج لرقم", "رساله لرقم")) {
            c.kind = CMD_SMS_DRAFT;
            c.number = number;
            c.arg = after(raw, ":", "：");
            return c;
        }
        if (!number.isEmpty() && has(t, "اتصل برقم", "اتصال برقم",
                "افتح الاتصال", "دق على رقم", "اتصل على رقم")) {
            c.kind = CMD_DIAL_DRAFT;
            c.number = number;
            return c;
        }
        return null;
    }

    private static String appNameArg(String raw, String normalized) {
        String[] markers = {"معلومات تطبيق", "معلومات التطبيق",
                "صفحة معلومات", "إيقاف قسري لتطبيق", "ايقاف قسري",
                "أوقف قسرياً", "اوقف قسريا", "وقف قسريا",
                "اغلق قسريا", "سكر قسريا", "force stop", "app info"};
        String arg = after(raw, markers);
        arg = arg.replaceFirst("^(تطبيق|التطبيق)\\s+", "").trim();
        return arg;
    }

    /** Installed launchable apps as label/package pairs. */
    static List<String[]> installedAppPairs(Context ctx) {
        List<String[]> out = new ArrayList<String[]>();
        try {
            android.content.pm.PackageManager pm =
                    ctx.getPackageManager();
            Intent query = new Intent(Intent.ACTION_MAIN);
            query.addCategory(Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> infos =
                    pm.queryIntentActivities(query, 0);
            java.util.Set<String> seen =
                    new java.util.HashSet<String>();
            for (android.content.pm.ResolveInfo info : infos) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(ctx.getPackageName())
                        || !seen.add(pkg)) continue;
                String label = String.valueOf(
                        info.loadLabel(pm)).trim();
                out.add(new String[]{
                        label.isEmpty() ? pkg : label, pkg});
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Finds an installed app by spoken name, or null. */
    static String[] findInstalledByName(Context ctx, String spoken) {
        return ExternalTools.matchInstalled(spoken,
                installedAppPairs(ctx));
    }

    /** Real app info text: label/package/version/size-ish. */
    static String appInfoText(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(
                    pi.applicationInfo);
            StringBuilder sb = new StringBuilder();
            sb.append("📱 ").append(label)
                    .append("\nالحزمة: ").append(pkg)
                    .append("\nالإصدار: ").append(pi.versionName)
                    .append(" (").append(pi.versionCode).append(")")
                    .append("\nالحد الأدنى لأندرويد: API ")
                    .append(pi.applicationInfo.minSdkVersion)
                    .append("\nالهدف: API ")
                    .append(pi.applicationInfo.targetSdkVersion);
            File apk = new File(pi.applicationInfo.sourceDir);
            if (apk.isFile()) {
                sb.append("\nحجم ملف التطبيق الأساسي: ")
                        .append(formatBytes(apk.length()));
            }
            sb.append("\nطلبت فتح صفحة معلوماته بالنظام؛ "
                    + "الإيقاف القسري والتخزين والأذونات هناك "
                    + "بضغطتك أنت.");
            return sb.toString();
        } catch (Exception e) {
            return "⚠️ ما قدرت أقرأ معلومات التطبيق " + pkg
                    + ": " + e.getMessage();
        }
    }

    /**
     * Force-stop honesty: explains the limit and opens the system
     * App info page where the user taps Force stop himself.
     */
    static ActionResult forceStopByName(Context ctx, String spoken) {
        String[] app = findInstalledByName(ctx, spoken);
        if (app == null) {
            return new ActionResult(false,
                    "ما عرفت التطبيق «" + spoken + "» من المثبتة، "
                            + "فما فتحت شي. قل اسمه مثل ما بيظهر "
                            + "على الشاشة.");
        }
        ActionResult opened = openAppInfo(ctx, app[1]);
        return new ActionResult(opened.ok,
                forceStopExplanationArabic(app[0] + " (" + app[1] + ")")
                        + "\n" + opened.arabic);
    }

    static ActionResult appInfoByName(Context ctx, String spoken) {
        String[] app = findInstalledByName(ctx, spoken);
        if (app == null) {
            return new ActionResult(false,
                    "ما عرفت التطبيق «" + spoken + "» من المثبتة، "
                            + "فما فتحت شي.");
        }
        ActionResult opened = openAppInfo(ctx, app[1]);
        return new ActionResult(opened.ok,
                appInfoText(ctx, app[1]) + "\n" + opened.arabic);
    }

    static ActionResult shareText(Context ctx, String text) {
        if (text == null || text.trim().isEmpty()) {
            return new ActionResult(false,
                    "ما في نص للمشاركة. قل «شارك هالنص: …».");
        }
        return start(ctx, shareTextIntent(text, "مشاركة نص"),
                "طلبت فتح قائمة المشاركة — اختر التطبيق واضغط "
                        + "إرسال بنفسك، أنا ما بعت شي.");
    }

    // =====================================================================
    // Internal
    // =====================================================================

    private static ActionResult start(Context ctx, Intent intent,
                                      String okArabic) {
        try {
            if (!(ctx instanceof Activity)) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(intent);
            return new ActionResult(true, okArabic);
        } catch (ActivityNotFoundException e) {
            return new ActionResult(false,
                    "لا يوجد تطبيق على هاتفك يفتح هذا الطلب.");
        } catch (SecurityException e) {
            return new ActionResult(false,
                    "النظام رفض فتح هذا الطلب (صلاحية مفقودة).");
        }
    }

    /** Settings keys as a list, for building UI rows. */
    static List<String> settingsKeyList() {
        List<String> out = new ArrayList<>();
        for (String k : SETTINGS_KEYS) out.add(k);
        return out;
    }
}
