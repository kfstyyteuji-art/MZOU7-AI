package com.teuji.mzou7agent;

/**
 * v28 quick-settings / notification-shade control (pure logic):
 * understands the tiles (mobile network, Wi-Fi, Bluetooth,
 * airplane mode, torch, do-not-disturb, brightness, location)
 * and commands like «افصل الشبكة», «شغّل الواي فاي»,
 * «افصل البلوتوث عن السماعة». Execution lives in
 * QuickSettingsAndroid through accessibility: open the shade /
 * QS panel, press the right tile, verify the new state.
 * Android restricts some switches for ordinary apps, so the
 * honest path is shade/settings with accessibility, and when
 * the system blocks a step the app explains and opens the
 * right place for the user.
 */
final class QuickSettings {

    private QuickSettings() {}

    enum Tile {
        NONE, MOBILE, WIFI, BLUETOOTH, AIRPLANE, TORCH, DND,
        BRIGHTNESS, LOCATION, SHADE, PANEL, SETTINGS
    }

    static final class Parsed {
        Tile tile = Tile.NONE;
        boolean on;              // desired state
        boolean toggle;          // flip whatever it is
        String device = "";      // bluetooth device to disconnect
        int level = -1;          // brightness percent
    }

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(norm(n))) return true;
        }
        return false;
    }

    static Parsed parse(String raw) {
        Parsed p = new Parsed();
        if (raw == null) return p;
        TypoFix.Result fix = TypoFix.correct(raw);
        String t = norm(fix.changed() ? fix.corrected : raw);
        if (t.isEmpty()) return p;

        boolean off = has(t, "افصل", "اطفي", "أطفي", "طفي",
                "سكر", "سكّر", "اوقف", "أوقف", "وقف", "عطل",
                "عطّل", "turn off", "disconnect", "disable");
        boolean on = has(t, "شغل", "شغّل", "افتح", "فعل",
                "فعّل", "وصل", "turn on", "enable", "connect");
        boolean toggle = has(t, "بدل", "بدّل", "قلب", "toggle");

        // Open shade / panel / phone settings.
        if (has(t, "افتح الستاره", "افتح الستارة", "نزل الستاره",
                "نزّل الستارة", "قائمه الاشعارات",
                "قائمة الإشعارات", "الاشعارات فوق",
                "الإشعارات فوق")) {
            p.tile = Tile.SHADE;
            return p;
        }
        if (has(t, "الاعدادات السريعه", "الإعدادات السريعة",
                "لوحه الخيارات", "لوحة الخيارات",
                "الخيارات السريعه", "البلاطات")) {
            p.tile = Tile.PANEL;
            return p;
        }
        if (has(t, "اعدادات الهاتف", "إعدادات الهاتف",
                "اعدادات الجهاز", "إعدادات الجهاز")
                && has(t, "افتح", "ادخل", "روح", "وديني")) {
            p.tile = Tile.SETTINGS;
            return p;
        }

        // Bluetooth device disconnect: «افصل البلوتوث عن السماعة»
        if (has(t, "بلوتوث") && has(t, "عن", "من")
                && off) {
            p.tile = Tile.BLUETOOTH;
            p.on = false;
            p.device = deviceAfter(t);
            return p;
        }

        Tile tile = Tile.NONE;
        if (has(t, "واي فاي", "وايفاي", "wifi", "wi-fi",
                "الشبكه اللاسلكيه")) {
            tile = Tile.WIFI;
        } else if (has(t, "بلوتوث", "bluetooth")) {
            tile = Tile.BLUETOOTH;
        } else if (has(t, "وضع الطيران", "وضع طيران",
                "airplane", "flight mode")) {
            tile = Tile.AIRPLANE;
        } else if (has(t, "بيانات الجوال", "بيانات الهاتف",
                "الشبكه", "الشبكة", "mobile data",
                "الانترنت من الشريحه", "شريحه")) {
            tile = Tile.MOBILE;
        } else if (has(t, "عدم الازعاج", "عدم الإزعاج",
                "do not disturb", "dnd")) {
            tile = Tile.DND;
        } else if (has(t, "المصباح", "الفلاش", "الكشاف",
                "torch", "flashlight")) {
            tile = Tile.TORCH;
        } else if (has(t, "سطوع", "اضاءه الشاشه",
                "إضاءة الشاشة", "brightness")) {
            tile = Tile.BRIGHTNESS;
            p.level = firstNumber(t);
        } else if (has(t, "الموقع", "gps", "تحديد الموقع")) {
            tile = Tile.LOCATION;
        }
        if (tile == Tile.NONE) return p;
        // A bare mention («شو حالة الواي فاي») is not a switch
        // command unless he asks to flip/open it.
        if (!off && !on && !toggle
                && tile != Tile.BRIGHTNESS) {
            return p;
        }
        p.tile = tile;
        p.toggle = toggle && !off && !on;
        p.on = on && !off;
        return p;
    }

    private static String deviceAfter(String t) {
        String[] marks = {"عن ", "من "};
        for (String m : marks) {
            int i = t.lastIndexOf(m);
            if (i >= 0 && i + m.length() < t.length()) {
                return t.substring(i + m.length()).trim();
            }
        }
        return "";
    }

    private static int firstNumber(String t) {
        StringBuilder n = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isDigit(c)) n.append(c);
            else if (n.length() > 0) break;
        }
        if (n.length() == 0) return -1;
        try {
            int v = Integer.parseInt(n.toString());
            return Math.max(0, Math.min(100, v));
        } catch (Exception e) {
            return -1;
        }
    }

    /** On-screen tile labels to look for (Arabic + English). */
    static String[] labelsAr(Tile tile) {
        switch (tile) {
            case WIFI:
                return new String[]{"Wi-Fi", "واي فاي", "WiFi",
                        "الشبكة اللاسلكية"};
            case BLUETOOTH:
                return new String[]{"Bluetooth", "بلوتوث"};
            case MOBILE:
                return new String[]{"بيانات الجوال", "Mobile data",
                        "بيانات الهاتف", "البيانات"};
            case AIRPLANE:
                return new String[]{"وضع الطيران", "Airplane",
                        "Flight mode", "وضع طيران"};
            case TORCH:
                return new String[]{"المصباح", "Flashlight",
                        "Torch", "الكشاف"};
            case DND:
                return new String[]{"عدم الإزعاج",
                        "Do not disturb", "DND"};
            case LOCATION:
                return new String[]{"الموقع", "Location", "GPS"};
            case BRIGHTNESS:
                return new String[]{"السطوع", "Brightness"};
            default:
                return new String[0];
        }
    }

    static String nameAr(Tile tile) {
        switch (tile) {
            case WIFI: return "الواي فاي";
            case BLUETOOTH: return "البلوتوث";
            case MOBILE: return "شبكة الجوال";
            case AIRPLANE: return "وضع الطيران";
            case TORCH: return "المصباح";
            case DND: return "عدم الإزعاج";
            case LOCATION: return "الموقع";
            case BRIGHTNESS: return "سطوع الشاشة";
            case SHADE: return "ستارة الإشعارات";
            case PANEL: return "الإعدادات السريعة";
            case SETTINGS: return "إعدادات الهاتف";
            default: return "";
        }
    }

    /** Honest limit line shown when Android blocks a step. */
    static String blockedAr(Tile tile) {
        return "أندرويد بيقيّد مفتاح " + nameAr(tile)
                + " على التطبيقات العادية، فما قدرت أكمّل "
                + "الخطوة من الستارة. فتحتلك المكان الصحيح "
                + "بالإعدادات، كبسة وحدة منك وبيتم.";
    }
}
