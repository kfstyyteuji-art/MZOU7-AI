package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/**
 * v22 tests: tidy drawer/theme (logic level), create-button
 * finder (no random taps), integrated brain fresh-info routing,
 * voice loop never silent, daily asks, trading safeguards.
 * User scenarios verbatim where he gave them.
 */
public class V22Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static AppUnderstanding.El el(String text, String desc,
            boolean click, int cx, int cy, int w, int h) {
        return new AppUnderstanding.El(text, desc, click, cx, cy,
                w, h);
    }

    public static void main(String[] args) {
        // ---- daily asks (his exact failures) ----
        check("كم الساعة -> TIME", DailyAssistant.parse(
                "كم الساعة").kind == DailyAssistant.Kind.TIME);
        check("شو الساعة هلا -> TIME", DailyAssistant.parse(
                "شو الساعة هلا").kind == DailyAssistant.Kind.TIME);
        check("وين موقعي -> LOCATION", DailyAssistant.parse(
                "وين موقعي انا حاليا").kind
                == DailyAssistant.Kind.LOCATION);
        check("شو اليوم -> DATE", DailyAssistant.parse(
                "شو اليوم").kind == DailyAssistant.Kind.DATE);
        check("الطقس -> WEATHER", DailyAssistant.parse(
                "كيف الطقس اليوم").kind
                == DailyAssistant.Kind.WEATHER);
        check("سعر الذهب -> GOLD", DailyAssistant.parse(
                "كم سعر الذهب").kind == DailyAssistant.Kind.GOLD);
        check("بيتكوين -> CRYPTO", DailyAssistant.parse(
                "سعر البيتكوين").kind
                == DailyAssistant.Kind.CRYPTO);
        check("أسعار السوق -> STOCK", DailyAssistant.parse(
                "شو أسعار السوق اليوم").kind
                == DailyAssistant.Kind.STOCK);
        check("سعر الدولار -> PRICES", DailyAssistant.parse(
                "كم سعر الدولار").kind
                == DailyAssistant.Kind.PRICES);
        check("بطارية", DailyAssistant.parse(
                "قديش شحن البطارية").kind
                == DailyAssistant.Kind.BATTERY);
        check("مصباح on", DailyAssistant.parse(
                "شغل المصباح").kind
                == DailyAssistant.Kind.FLASHLIGHT);
        check("مصباح off arg", "off".equals(DailyAssistant.parse(
                "طفي المصباح").arg));
        check("شو بتقدر تعمل -> CAPABILITIES",
                DailyAssistant.parse("شو بتقدر تعمل").kind
                        == DailyAssistant.Kind.CAPABILITIES);
        check("دردشة عادية ليست يومية", DailyAssistant.parse(
                "انتا تحبني").kind == DailyAssistant.Kind.NONE);
        check("مهمة تنفيذية ليست يومية", DailyAssistant.parse(
                "افتح يوتيوب").kind == DailyAssistant.Kind.NONE);

        // clock text
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 13);
        cal.set(Calendar.MINUTE, 5);
        check("timeAr 1:05", DailyAssistant.timeAr(cal)
                .contains("1:05"));
        check("dateAr has year", DailyAssistant.dateAr(cal)
                .contains(String.valueOf(
                        cal.get(Calendar.YEAR))));

        // conversions + calculator
        DailyAssistant.Parsed conv = DailyAssistant.parse(
                "حول 100 دولار لدينار");
        check("currency convert parse",
                conv.kind == DailyAssistant.Kind.CURRENCY_CONVERT
                        && conv.amount == 100
                        && "USD".equals(conv.from)
                        && "JOD".equals(conv.to));
        check("unit kg->lb", Math.abs(DailyAssistant.convertUnit(
                1, "kg", "lb") - 2.20462) < 0.001);
        check("unit c->f", DailyAssistant.convertUnit(
                100, "c", "f") == 212);
        check("calc 15*4+3", DailyAssistant.evalMath("15*4+3")
                == 63);
        check("calc parens", DailyAssistant.evalMath("(2+3)*4")
                == 20);
        check("احسب parse", DailyAssistant.parse("احسب 200/8")
                .kind == DailyAssistant.Kind.CALCULATOR);

        // alarm / reminder parsing
        DailyAssistant.Parsed alarm = DailyAssistant.parse(
                "منبه الساعة 7 ونص");
        check("alarm 7:30", alarm.kind
                == DailyAssistant.Kind.ALARM
                && alarm.hour == 7 && alarm.minute == 30);
        DailyAssistant.Parsed rem = DailyAssistant.parse(
                "ذكرني بعد 20 دقيقة أشرب مي");
        check("reminder 20m", rem.kind
                == DailyAssistant.Kind.REMINDER
                && rem.minutes == 20);

        // notes / todos / watch / paper
        check("note add", DailyAssistant.parse(
                "سجل ملاحظة اشتري خبز").kind
                == DailyAssistant.Kind.NOTE_ADD);
        check("todo add", DailyAssistant.parse(
                "ضيف مهمة أدرس رياضيات").kind
                == DailyAssistant.Kind.TODO_ADD);
        check("watch add", DailyAssistant.parse(
                "راقب سهم تسلا").kind
                == DailyAssistant.Kind.WATCH_ADD);
        check("paper buy", DailyAssistant.parse(
                "اشتري وهمي سهم آبل").kind
                == DailyAssistant.Kind.PAPER_BUY);
        check("trade analysis + risk", DailyAssistant.parse(
                "حلل سهم تسلا").kind
                == DailyAssistant.Kind.TRADE_ANALYSIS
                && DailyAssistant.riskAr().contains("مو نصيحة"));
        check("paper pnl", Math.abs(DailyAssistant
                .paperPnlPercent(100, 110, true) - 10) < 0.001);
        check("alert hit", DailyAssistant.alertHit(105, 100, true)
                && !DailyAssistant.alertHit(95, 100, true));

        // ---- create button finder ----
        int W = 1080, H = 2400;
        List<AppUnderstanding.El> screen = Arrays.asList(
                el("مشاريعي", "", true, 200, 300, 300, 90),
                el("الإعدادات", "", true, 900, 200, 120, 120),
                el("", "إنشاء لعبة جديدة", true, 950, 2150,
                        160, 160),
                el("العب الآن", "", true, 540, 1200, 400, 110),
                el("+", "", true, 950, 2150, 150, 150));
        List<AppUnderstanding.El> ranked =
                CreateButtonFinder.ranked(screen, W, H, -1, -1);
        check("create ranked non-empty", !ranked.isEmpty());
        check("create winner is creation desc",
                ranked.get(0).desc.contains("إنشاء"));
        check("play-now not a candidate", ranked.stream()
                .noneMatch(e -> e.text.contains("العب")));
        check("settings not a candidate", ranked.stream()
                .noneMatch(e -> e.text.contains("الإعدادات")));
        // icon-only FAB bottom corner is a candidate
        List<AppUnderstanding.El> iconScreen = Arrays.asList(
                el("ألعابي", "", true, 200, 300, 300, 90),
                el("", "", true, 950, 2180, 170, 170));
        check("icon FAB candidate", !CreateButtonFinder
                .ranked(iconScreen, W, H, -1, -1).isEmpty());
        // nothing plausible -> no candidates (no random tap)
        List<AppUnderstanding.El> plain = Arrays.asList(
                el("الرئيسية", "", true, 200, 2200, 200, 100),
                el("حسابي", "", true, 800, 2200, 200, 100));
        check("no candidate = no tap", CreateButtonFinder
                .ranked(plain, W, H, -1, -1).isEmpty());
        // learned spot boosts
        int base = CreateButtonFinder.score(
                el("جديد", "", true, 540, 1200, 200, 100),
                W, H, -1, -1);
        int boosted = CreateButtonFinder.score(
                el("جديد", "", true, 540, 1200, 200, 100),
                W, H, 545, 1205);
        check("learned boost", boosted > base);
        // verification
        List<AppUnderstanding.El> editor = Arrays.asList(
                el("حفظ", "", true, 900, 200, 120, 80),
                el("أدوات", "", true, 200, 200, 120, 80),
                el("اسم اللعبة", "", false, 540, 600, 500, 90));
        check("creation screen verified", CreateButtonFinder
                .creationScreenOpened(screen, editor, W, H));
        check("same screen not verified", !CreateButtonFinder
                .creationScreenOpened(screen, screen, W, H));
        check("اصنع لي لعبة is creation command",
                CreateButtonFinder.isCreationCommand(
                        "اصنع لي لعبة"));
        check("افتح يوتيوب not creation",
                !CreateButtonFinder.isCreationCommand(
                        "افتح يوتيوب"));

        // ---- voice loop never silent ----
        check("empty reply gets fallback",
                !VoiceLoopPolicy.ensureReply("").isEmpty());
        check("real reply kept", "تمام".equals(
                VoiceLoopPolicy.ensureReply(" تمام ")));
        check("busy refusal retries once",
                VoiceLoopPolicy.onSpeakRefused(
                        "المحرك مشغول حالياً", 0)
                        == VoiceLoopPolicy.SpeakRefusal.RETRY_ONCE);
        check("busy twice surfaces+listens",
                VoiceLoopPolicy.onSpeakRefused(
                        "المحرك مشغول حالياً", 1)
                        == VoiceLoopPolicy.SpeakRefusal
                                .SURFACE_AND_LISTEN);
        check("consent refusal surfaces+type",
                VoiceLoopPolicy.onSpeakRefused(
                        "بدون موافقة", 0)
                        == VoiceLoopPolicy.SpeakRefusal
                                .SURFACE_AND_TYPE);
        check("error has next step", VoiceLoopPolicy
                .errorWithNextStep("فشل الصوت.").contains("اكتب"));
        check("barge-in", VoiceLoopPolicy.shouldBargeIn(
                true, true)
                && !VoiceLoopPolicy.shouldBargeIn(false, true));
        check("reopen listening even on failure",
                VoiceLoopPolicy.reopenListening(true, false));
        check("stage labels", VoiceLoopPolicy.stageAr(
                VoiceLoopPolicy.Stage.LISTENING).contains("بسمعك")
                && VoiceLoopPolicy.stageAr(
                        VoiceLoopPolicy.Stage.SPEAKING)
                        .contains("بحكي"));

        // ---- brain fresh-info routing ----
        check("أخبار اليوم needs fresh", ChatReply
                .needsFreshInfo("شو أخبار اليوم"));
        check("سعر needs fresh", ChatReply.needsFreshInfo(
                "شو سعر الذهب"));
        check("دردشة no fresh", !ChatReply.needsFreshInfo(
                "انتا تحبني"));

        // ---- drawer data: saved chats title/date/search ----
        ChatHistoryLogic.Conversation c =
                new ChatHistoryLogic.Conversation();
        c.startedAt = 1766000000000L;
        c.texts.add("اصنع لي لعبة سيارات");
        c.kinds.add(0);
        c.texts.add("تمام، بلشت");
        c.kinds.add(1);
        check("chat title from first user line",
                c.titleAr().contains("لعبة"));
        String enc = ChatHistoryLogic.encodeArchive(
                Arrays.asList(c));
        check("archive roundtrip", ChatHistoryLogic
                .decodeArchive(enc).size() == 1
                && ChatHistoryLogic.decodeArchive(enc)
                        .get(0).startedAt == c.startedAt);

        // ---- linked apps catalog + honesty ----
        check("linked apps catalog size",
                LinkedApps.APPS.length >= 10);
        boolean hasInsta = false, hasAcode = false;
        for (LinkedApps.App a : LinkedApps.APPS) {
            if (a.id.equals("instagram")) hasInsta = true;
            if (a.id.equals("acode")) hasAcode = true;
            check("app " + a.id + " has pkg+url",
                    a.pkg.contains(".")
                            && a.officialUrl.startsWith("https://"));
        }
        check("instagram + acode present", hasInsta && hasAcode);
        check("honesty mentions OAuth + no fake link",
                LinkedApps.honestyAr().contains("OAuth")
                        && LinkedApps.honestyAr()
                                .contains("ما في ربط وهمي"));

        System.out.println("V22Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
