package com.teuji.mzou7agent;

/**
 * v16: conversation-vs-task intent, chat provider-name cleaning,
 * device-aware help, theme palette, router CHAT route.
 * Desktop JVM, no Android method invoked.
 */
public class V16Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // ---- conversation, not tasks ----
        String[] chat = {
            "مرحبا", "كيفك اليوم", "شو اخبارك", "أنا تعبان اليوم",
            "شو رأيك بالجو", "ليش السما زرقا", "احكيلي نكتة",
            "بدي احكي معك شوي", "زعلان من الشغل", "هههه ضحكتني",
            "شكرا كتير", "شو يعني ذكاء اصطناعي؟",
            "كيف أتعلم البرمجة؟", "مبارح صار معي موقف غريب",
            "نفسي أنام", "حابب أتعلم شي جديد", "تمام الحمد لله",
            "شو رأيك بكاب كت؟", "hello how are you"
        };
        for (String c : chat) {
            check("chat: " + c, ChatIntent.isConversation(c));
        }
        // ---- orders, not conversation ----
        String[] orders = {
            "افتح يوتيوب", "افتحلي الواتس وابعت لأحمد إني جاي",
            "منتج فيديو عن قطط", "بدي فيديو عن البحر",
            "صمم شعار لمحلي", "برمج موقع مطعم", "نزل تطبيق مونتاج",
            "اتصل بأحمد", "اضبط منبه 7 الصبح", "ابحث عن أفضل هاتف",
            "اعمل مثل اللي بالصورة", "العب بدالي هاي اللعبة",
            "شغل الفقاعة", "ممكن تفتح يوتيوب؟",
            "بدي أعمل لعبة ثعبان", "اكتبلي قصيدة عن الأردن"
        };
        for (String o : orders) {
            check("order: " + o, !ChatIntent.isConversation(o));
        }
        // Router: chat reaches CHAT, orders do not.
        check("route chat", SystemRouter.route("كيفك اليوم")
                == SystemRouter.Route.CHAT);
        check("route question chat",
                SystemRouter.route("ليش السما زرقا؟")
                        == SystemRouter.Route.CHAT);
        check("route order not chat",
                SystemRouter.route("افتح يوتيوب")
                        != SystemRouter.Route.CHAT);
        check("route creation not chat",
                SystemRouter.route("منتج فيديو عن قطط")
                        != SystemRouter.Route.CHAT);

        // ---- chat never shows provider/model names ----
        String[] leaky = {
            "🤖 النموذج الشغال هلا: Kilo (nvidia/nemotron:free)",
            "↻ Kilo المجاني عنده عطل مؤقت عند مزوده (503). "
                    + "(تفصيل المزود: Provider returned error)",
            "كل نماذج الرؤية المتاحة فشلت هالمرة. آخر خطأ: OVH 429",
            "بكتب مع LLM7…",
            "Gemini رد بصيغة غير صالحة، بجرّب Pollinations"
        };
        for (String line : leaky) {
            String clean = ChatText.forChat(line);
            check("no leak: " + clean,
                    !ChatText.leaksProviderName(clean));
        }
        check("doing text kept",
                ChatText.forChat("فتحت يوتيوب وبدوّر على الفيديو")
                        .contains("يوتيوب"));

        // ---- device guide ----
        check("brand samsung",
                "samsung".equals(DeviceGuide.brandKey(
                        "samsung", "samsung")));
        check("brand xiaomi redmi",
                "xiaomi".equals(DeviceGuide.brandKey(
                        "Xiaomi", "Redmi")));
        check("brand pixel",
                "pixel".equals(DeviceGuide.brandKey(
                        "Google", "google")));
        String sam = DeviceGuide.accessibilityStepsAr(
                "samsung", "samsung", "SM-A055F", "14");
        check("samsung steps model", sam.contains("SM-A055F"));
        check("samsung restricted",
                sam.contains("السماح بالإعدادات المقيدة"));
        check("samsung a11y path",
                sam.contains("التطبيقات المثبّتة"));
        check("reinstall help",
                DeviceGuide.reinstallHelpAr()
                        .contains("إلغاء التثبيت"));
        check("play protect help",
                DeviceGuide.playProtectHelpAr()
                        .contains("التثبيت على أي حال"));

        // ---- theme palette ----
        Ui.applyTheme(true);
        check("dark bg near black", Ui.BG == 0xFF000000);
        check("dark text light", Ui.TEXT == 0xFFF7EFE3);
        Ui.applyTheme(false);
        check("light bg warm white", Ui.BG == 0xFFFFFFFF);
        check("light text dark", Ui.TEXT == 0xFF1D1712);

        // ---- local chat replies ----
        check("local greeting",
                !ChatReply.localReply("مرحبا", "سبعة").isEmpty());
        check("local how are you",
                ChatReply.localReply("كيفك", "سبعة")
                        .contains("كيفك"));
        check("no local for question",
                ChatReply.localReply("ليش السما زرقا", "سبعة")
                        .isEmpty());

        System.out.println("V16Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
