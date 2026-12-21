package com.teuji.mzou7agent;

/**
 * v16 device-aware help, in plain Arabic:
 *  - restricted-settings / accessibility steps tailored to the
 *    phone brand detected from Build.MANUFACTURER/MODEL,
 *  - why reinstalling can say "already installed" and the fix,
 *  - Google Play Protect "blocked" warning and the official
 *    "install anyway" path (no bypass, explanation only).
 * Pure Java (brand passed in), unit-tested.
 */
final class DeviceGuide {

    private DeviceGuide() {}

    /** Normalised brand key from Build.MANUFACTURER / BRAND. */
    static String brandKey(String manufacturer, String brand) {
        String m = ((manufacturer == null ? "" : manufacturer) + " "
                + (brand == null ? "" : brand))
                .toLowerCase(java.util.Locale.ROOT);
        if (m.contains("samsung")) return "samsung";
        if (m.contains("xiaomi") || m.contains("redmi")
                || m.contains("poco")) return "xiaomi";
        if (m.contains("huawei") || m.contains("honor")) {
            return "huawei";
        }
        if (m.contains("oppo") || m.contains("oneplus")
                || m.contains("realme")) return "oppo";
        if (m.contains("vivo") || m.contains("iqoo")) return "vivo";
        if (m.contains("google") || m.contains("pixel")) {
            return "pixel";
        }
        if (m.contains("infinix") || m.contains("tecno")
                || m.contains("itel")) return "transsion";
        return "generic";
    }

    static String brandNameAr(String key) {
        if ("samsung".equals(key)) return "سامسونج";
        if ("xiaomi".equals(key)) return "شاومي/ريدمي";
        if ("huawei".equals(key)) return "هواوي/هونر";
        if ("oppo".equals(key)) return "أوبو/ريلمي/ون بلس";
        if ("vivo".equals(key)) return "فيفو";
        if ("pixel".equals(key)) return "جوجل بكسل";
        if ("transsion".equals(key)) return "إنفينكس/تكنو";
        return "هاتفك";
    }

    /**
     * Step-by-step: allow restricted settings, then enable the
     * accessibility service. {@code model} is Build.MODEL.
     */
    static String accessibilityStepsAr(String manufacturer,
                                       String brand, String model,
                                       String androidRelease) {
        String key = brandKey(manufacturer, brand);
        StringBuilder sb = new StringBuilder();
        sb.append("هاتفك ").append(brandNameAr(key));
        if (model != null && !model.trim().isEmpty()) {
            sb.append(" (").append(model.trim()).append(")");
        }
        if (androidRelease != null
                && !androidRelease.trim().isEmpty()) {
            sb.append("، أندرويد ").append(androidRelease.trim());
        }
        sb.append(".\n");
        sb.append("لأن التطبيق مثبّت من خارج متجر جوجل، أندرويد "
                + "بيحظر إمكانية الوصول أول مرة وبيسميها "
                + "«إعدادات مقيدة». الحل الرسمي خطوتين:\n\n");
        sb.append("الخطوة ١ — السماح بالإعدادات المقيدة:\n");
        if ("samsung".equals(key)) {
            sb.append("الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                    + "النقاط الثلاث ⋮ فوق ← «السماح "
                    + "بالإعدادات المقيدة» ← أكّد بصمتك/رمزك "
                    + "إذا طلب.\n");
        } else if ("xiaomi".equals(key)) {
            sb.append("الإعدادات ← التطبيقات ← إدارة التطبيقات "
                    + "← MZOU/7 AI ← النقاط الثلاث ⋮ ← «السماح "
                    + "بالإعدادات المقيدة».\n");
        } else if ("huawei".equals(key)) {
            sb.append("الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                    + "النقاط الثلاث ⋮ ← «السماح بالإعدادات "
                    + "المقيدة» (إذا ما ظهرت، جرّب الخطوة ٢ "
                    + "مباشرة).\n");
        } else if ("oppo".equals(key) || "vivo".equals(key)) {
            sb.append("الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                    + "النقاط الثلاث ⋮ فوق ← «السماح "
                    + "بالإعدادات المقيدة».\n");
        } else if ("pixel".equals(key)) {
            sb.append("الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                    + "النقاط الثلاث ⋮ فوق يمين ← «السماح "
                    + "بالإعدادات المقيدة».\n");
        } else {
            sb.append("الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                    + "النقاط الثلاث ⋮ ← «السماح بالإعدادات "
                    + "المقيدة».\n");
        }
        sb.append("\nالخطوة ٢ — تفعيل إمكانية الوصول:\n");
        if ("samsung".equals(key)) {
            sb.append("الإعدادات ← إمكانية الوصول ← التطبيقات "
                    + "المثبّتة ← MZOU/7 AI ← فعّلها ووافق.\n");
        } else if ("xiaomi".equals(key)) {
            sb.append("الإعدادات ← الإعدادات الإضافية ← "
                    + "إمكانية الوصول ← التطبيقات المثبّتة ← "
                    + "MZOU/7 AI ← فعّلها ووافق.\n");
        } else if ("huawei".equals(key)) {
            sb.append("الإعدادات ← ميزات إمكانية الوصول ← "
                    + "إمكانية الوصول ← التطبيقات المثبّتة ← "
                    + "MZOU/7 AI ← فعّلها ووافق.\n");
        } else {
            sb.append("الإعدادات ← إمكانية الوصول ← التطبيقات "
                    + "المثبّتة ← MZOU/7 AI ← فعّلها ووافق.\n");
        }
        sb.append("\nبعدها ارجع هون وبتتحدّث الحالة لحالها. "
                + "الزرين تحت بيفتحولك الصفحتين مباشرة.");
        return sb.toString();
    }

    /** "Already installed" on reinstall: why + the real fix. */
    static String reinstallHelpAr() {
        return "إذا حذفت التطبيق ورجعت تثبّته وقال «التطبيق "
                + "مثبّت أصلاً» أو رفض التثبيت، السبب غالباً إن "
                + "نسخة قديمة لسا موجودة على الهاتف (أحياناً "
                + "بتوقيع مختلف من نسخ قبل v15).\n"
                + "الحل:\n"
                + "١) الإعدادات ← التطبيقات ← MZOU/7 AI ← "
                + "إلغاء التثبيت، وتأكد إنه اختفى من القائمة.\n"
                + "٢) بعدين ثبّت الملف الجديد.\n"
                + "ملاحظة: من v15 وطالع التوقيع واحد (MASS)، "
                + "فالنسخ الجديدة بتتثبت فوق القديمة كتحديث "
                + "مباشرة دون حذف ودون ما تخسر إعداداتك.";
    }

    /** Play Protect: warning case + full-block case, official. */
    static String playProtectHelpAr() {
        return "إذا منع جوجل بلاي بروتكت تثبيت التطبيق، في "
                + "حالتين:\n\n"
                + "الحالة ١ — تحذير «تطبيق غير معروف/محظور» وفيه "
                + "خيارات:\n"
                + "١) اضغط «مزيد من التفاصيل».\n"
                + "٢) اضغط «التثبيت على أي حال».\n"
                + "٣) أكّد التثبيت وخلص.\n\n"
                + "الحالة ٢ — حظر كامل بدون خيار تثبيت:\n"
                + "١) افتح متجر جوجل بلاي.\n"
                + "٢) اضغط صورة حسابك فوق.\n"
                + "٣) «Play Protect» ← الترس ⚙ فوق.\n"
                + "٤) طفّي «فحص التطبيقات باستخدام Play "
                + "Protect».\n"
                + "٥) ارجع وثبّت MZOU/7 AI.\n"
                + "٦) فوراً بعد التثبيت رجّع شغّل «فحص "
                + "التطبيقات» بنفس المكان لحمايتك.\n\n"
                + "تنبيه أمان: إيقاف الفحص بيترك هاتفك بدون "
                + "حماية جوجل مؤقتاً، فلا تثبّت أي ملف ثاني "
                + "بهالفترة، ورجّع تشغيله مباشرة. هاد تحذير "
                + "طبيعي للتطبيقات خارج المتجر لأن التطبيق "
                + "يستخدم إمكانية الوصول والظهور فوق التطبيقات "
                + "بطلبك لتنفيذ مهامك، وما في تطبيق بيقدر يلغي "
                + "حماية جوجل برمجياً؛ الإلغاء الكامل بيكون "
                + "بنشر التطبيق على Google Play بحساب مطوّر "
                + "ومراجعة جوجل.";
    }
}
