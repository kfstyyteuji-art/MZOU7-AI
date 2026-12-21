package com.teuji.mzou7agent;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.provider.Settings;

/**
 * v28 quick-settings execution through accessibility: open
 * the shade / QS panel, understand the tiles, press the
 * right one, verify the new state (tile state and, where
 * Android exposes it, the real radio state), then close the
 * shade. When Android blocks a switch for ordinary apps the
 * reply says so honestly and opens the right settings place.
 */
final class QuickSettingsAndroid {

    private QuickSettingsAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    static boolean handle(final Context ctx, final Activity act,
                          String raw, final Callback cb) {
        final QuickSettings.Parsed p = QuickSettings.parse(raw);
        if (p.tile == QuickSettings.Tile.NONE) return false;
        final AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (p.tile == QuickSettings.Tile.SETTINGS) {
            openSettings(ctx, act,
                    new Intent(Settings.ACTION_SETTINGS));
            cb.onReply("فتحت إعدادات الهاتف. قولّي شو بدك "
                    + "أغيّر فيها وبنفّذ.", false);
            return true;
        }
        if (a11y == null) {
            openSettings(ctx, act, new Intent(
                    Settings.ACTION_ACCESSIBILITY_SETTINGS));
            cb.onReply("حتى أتحكم بالستارة والبلاطات السريعة "
                    + "لازم إمكانية الوصول تكون مفعّلة. "
                    + "فتحتلك إعداداتها، فعّل MZOU/7 AI "
                    + "وبعدين عيد الأمر.", true);
            return true;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                runCommand(ctx, act, a11y, p, cb);
            }
        }, "mzou7-qs");
        t.setDaemon(true);
        t.start();
        return true;
    }

    private static void runCommand(Context ctx, Activity act,
            AgentAccessibilityService a11y,
            QuickSettings.Parsed p, Callback cb) {
        try {
            if (p.tile == QuickSettings.Tile.SHADE) {
                boolean ok = a11y.openNotifications();
                cb.onReply(ok
                        ? "فتحت ستارة الإشعارات فوق."
                        : "ما قدرت أفتح الستارة؛ جرّب تسحب "
                                + "من فوق الشاشة.", !ok);
                return;
            }
            if (p.tile == QuickSettings.Tile.PANEL) {
                boolean ok = a11y.openQuickSettings();
                cb.onReply(ok
                        ? "فتحت لوحة الإعدادات السريعة. "
                                + "شايف البلاطات: شبكة، واي فاي، "
                                + "بلوتوث، طيران، مصباح، عدم "
                                + "إزعاج، سطوع. قولّي شو أبدّل."
                        : "ما قدرت أفتح اللوحة؛ اسحب مرتين "
                                + "من فوق الشاشة.", !ok);
                return;
            }
            if (p.tile == QuickSettings.Tile.BLUETOOTH
                    && !p.device.isEmpty()) {
                disconnectBluetoothDevice(ctx, act, a11y, p, cb);
                return;
            }
            if (p.tile == QuickSettings.Tile.BRIGHTNESS
                    && p.level >= 0) {
                setBrightness(ctx, act, p, cb);
                return;
            }
            flipTile(ctx, act, a11y, p, cb);
        } catch (Exception e) {
            cb.onReply("وقفت عند خطوة بالستارة: "
                    + e.getMessage() + ". جرّب مرة ثانية أو "
                    + "افتح اللوحة بسحب مرتين من فوق.", true);
        }
    }

    private static void flipTile(Context ctx, Activity act,
            AgentAccessibilityService a11y,
            QuickSettings.Parsed p, Callback cb)
            throws InterruptedException {
        String[] labels = QuickSettings.labelsAr(p.tile);
        String name = QuickSettings.nameAr(p.tile);
        if (!a11y.openQuickSettings()) {
            a11y.openNotifications();
            Thread.sleep(700);
            a11y.openQuickSettings();
        }
        Thread.sleep(900);
        Boolean before = a11y.tileState(labels);
        Boolean realBefore = realState(ctx, p.tile);
        if (before == null) before = realBefore;
        boolean desired = p.toggle
                ? (before == null || !before) : p.on;
        if (before != null && before == desired
                && !p.toggle) {
            a11y.goBack();
            cb.onReply(name + (desired
                    ? " شغال أصلاً، تحققت من البلاطة."
                    : " مطفي أصلاً، تحققت من البلاطة."), false);
            return;
        }
        if (!a11y.clickTile(labels)) {
            a11y.goBack();
            openTileSettings(ctx, act, p.tile);
            cb.onReply(QuickSettings.blockedAr(p.tile), true);
            return;
        }
        Thread.sleep(1100);
        Boolean after = a11y.tileState(labels);
        Boolean realAfter = realState(ctx, p.tile);
        if (realAfter != null) after = realAfter;
        a11y.goBack();
        if (after != null && after == desired) {
            cb.onReply((desired ? "شغّلت " : "طفيت ") + name
                    + " من البلاطة السريعة وتحققت إن حالته "
                    + "صارت " + (desired ? "شغال." : "مطفي."),
                    false);
        } else if (after != null) {
            openTileSettings(ctx, act, p.tile);
            cb.onReply("ضغطت بلاطة " + name
                    + " بس الحالة ما تغيرت مثل ما طلبت. "
                    + QuickSettings.blockedAr(p.tile), true);
        } else {
            cb.onReply("ضغطت بلاطة " + name
                    + "، بس ما قدرت أقرأ حالتها بعدها "
                    + "لأتحقق. افتح اللوحة وشوف البلاطة، "
                    + "وإذا ما تغيرت قولّي وبجرّب من "
                    + "الإعدادات.", true);
        }
    }

    /** Real radio state where Android exposes it, else null. */
    private static Boolean realState(Context ctx,
                                     QuickSettings.Tile tile) {
        try {
            switch (tile) {
                case WIFI: {
                    WifiManager wm = (WifiManager) ctx
                            .getApplicationContext()
                            .getSystemService(
                                    Context.WIFI_SERVICE);
                    return wm == null ? null
                            : wm.isWifiEnabled();
                }
                case BLUETOOTH: {
                    BluetoothAdapter ba =
                            BluetoothAdapter.getDefaultAdapter();
                    return ba == null ? null : ba.isEnabled();
                }
                case AIRPLANE:
                    return Settings.Global.getInt(
                            ctx.getContentResolver(),
                            Settings.Global.AIRPLANE_MODE_ON,
                            0) == 1;
                case LOCATION:
                    return Settings.Secure.getInt(
                            ctx.getContentResolver(),
                            Settings.Secure.LOCATION_MODE,
                            Settings.Secure.LOCATION_MODE_OFF)
                            != Settings.Secure.LOCATION_MODE_OFF;
                default:
                    return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static void disconnectBluetoothDevice(
            Context ctx, Activity act,
            AgentAccessibilityService a11y,
            QuickSettings.Parsed p, Callback cb)
            throws InterruptedException {
        openSettings(ctx, act, new Intent(
                Settings.ACTION_BLUETOOTH_SETTINGS));
        Thread.sleep(1400);
        String device = p.device.replace("ال", "").trim();
        boolean found = a11y.clickByText(p.device)
                || a11y.clickByText(device)
                || (p.device.contains("سماع")
                        && (a11y.clickByText("سماعة")
                                || a11y.clickByText("Headset")
                                || a11y.clickByText("Earbuds")
                                || a11y.clickByText("Buds")));
        if (!found) {
            cb.onReply("فتحت إعدادات البلوتوث بس ما لقيت "
                    + "جهاز باسم «" + p.device + "» بالقائمة. "
                    + "شوف اسمه هناك وقولّي ياه بالضبط "
                    + "وبفصله.", true);
            return;
        }
        Thread.sleep(900);
        boolean cut = a11y.clickByText("فصل")
                || a11y.clickByText("Disconnect")
                || a11y.clickByText("إلغاء الاقتران")
                || a11y.clickByText("Unpair");
        Thread.sleep(700);
        // Confirm dialog if one appeared.
        a11y.clickByText("موافق");
        a11y.clickByText("OK");
        cb.onReply(cut
                ? "فصلت البلوتوث عن «" + p.device
                        + "» من إعدادات البلوتوث."
                : "فتحت صفحة «" + p.device
                        + "» بس ما لقيت زر فصل واضح. "
                        + "أندرويد أحياناً بيخفيه بقائمة "
                        + "الجهاز؛ كبسة «فصل» منك هناك "
                        + "وبيتم.", !cut);
    }

    private static void setBrightness(Context ctx, Activity act,
            QuickSettings.Parsed p, Callback cb) {
        if (Settings.System.canWrite(ctx)) {
            int value = Math.max(1, Math.min(255,
                    p.level * 255 / 100));
            Settings.System.putInt(ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            boolean ok = Settings.System.putInt(
                    ctx.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, value);
            cb.onReply(ok
                    ? "حطيت سطوع الشاشة على " + p.level + "%."
                    : "ما قدرت أغيّر السطوع من هون.", !ok);
            return;
        }
        openSettings(ctx, act, new Intent(
                Settings.ACTION_DISPLAY_SETTINGS));
        cb.onReply("أندرويد بيمنع تغيير السطوع بلا إذن "
                + "«تعديل إعدادات النظام». فتحتلك إعدادات "
                + "الشاشة، حرّك مؤشر السطوع لـ" + p.level
                + "%، أو فعّل الإذن وبصير أغيّره أنا.", true);
    }

    private static void openTileSettings(Context ctx,
            Activity act, QuickSettings.Tile tile) {
        String action;
        switch (tile) {
            case WIFI:
                action = Settings.ACTION_WIFI_SETTINGS; break;
            case BLUETOOTH:
                action = Settings.ACTION_BLUETOOTH_SETTINGS;
                break;
            case MOBILE:
                action = Settings.ACTION_NETWORK_OPERATOR_SETTINGS;
                break;
            case AIRPLANE:
                action = Settings.ACTION_AIRPLANE_MODE_SETTINGS;
                break;
            case LOCATION:
                action = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
                break;
            case DND:
                action = Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS;
                break;
            default:
                action = Settings.ACTION_SETTINGS; break;
        }
        openSettings(ctx, act, new Intent(action));
    }

    private static void openSettings(Context ctx, Activity act,
                                     Intent intent) {
        try {
            if (act != null) {
                act.startActivity(intent);
            } else {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
            }
        } catch (Exception ignored) {
        }
    }
}
