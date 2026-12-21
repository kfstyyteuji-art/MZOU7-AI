package com.teuji.mzou7agent;

import java.util.HashSet;
import java.util.Set;

/**
 * v17 regression: the user's exact compound order
 * "افتح اي محرر فيديوهات على لهاتف وبدي تنمتجلي فيديو لا سياره
 * بي ام دبليو بأغنية SEM SAÌDA" was answered with the dead
 * "ما فتحت شي وما بدأت شغل" because "لا سياره" (his spelling of
 * "لـ سيارة") was read as negation. Compound category+task orders
 * in dialect must start work at once; plain talk stays chat; true
 * negation ("لا تفتح…", "ما بدي محرر") still opens nothing.
 * Desktop JVM, no Android method invoked.
 */
public class V17Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static void creation(String phrase) {
        check("creation route: " + phrase,
                SystemRouter.route(phrase)
                        == SystemRouter.Route.CREATION_AUTO);
        check("not negated: " + phrase,
                !ExternalTools.isNegatedOpen(phrase));
        check("not chat: " + phrase,
                !ChatIntent.isConversation(phrase));
    }

    public static void main(String[] args) {
        // ---- the user's exact words, verbatim ----
        String exact = "افتح اي محرر فيديوهات على لهاتف وبدي "
                + "تنمتجلي فيديو لا سياره بي ام دبليو بأغنية "
                + "SEM SAÌDA";
        creation(exact);
        check("exact category video",
                ExternalTools.CAT_VIDEO.equals(
                        ExternalTools.creationCategory(exact)));
        check("exact category-open video",
                ExternalTools.CAT_VIDEO.equals(
                        ExternalTools.categoryOpenCategory(exact)));
        check("exact job category video",
                ExternalTools.CAT_VIDEO.equals(
                        ExternalTools.jobCategory(exact)));

        // Installed editor wins; otherwise official free site tool.
        Set<String> withCapCut = new HashSet<String>();
        withCapCut.add("com.lemon.lvoverseas");
        ToolCatalog.Tool picked =
                ExternalTools.autoChoice(exact, withCapCut);
        check("installed CapCut picked",
                picked != null && "capcut".equals(picked.id));
        ToolCatalog.Tool web = ExternalTools.autoChoice(
                exact, new HashSet<String>());
        check("no editor installed -> free video tool",
                web != null && ExternalTools.toolFitsCategory(
                        web, ExternalTools.CAT_VIDEO));

        // ---- dialect compound orders: category + task ----
        String[] compounds = {
            "افتح أي محرر فيديو ومنتجلي فيديو لسيارة BMW",
            "افتحلي اي تطبيق مونتاج وسويلي فيديو عن القطط",
            "شغلي محرر فيديوهات واعملي ريلز بأغنية حلوة",
            "بدي تنمتجلي فيديو لا سياره بي ام دبليو",
            "تمنتجلي فيديو عن البحر بأغنية هادية",
            "منتجلي فيديو لعيد ميلاد اخوي",
            "افتح اي محرر اكواد وبرمجلي موقع مطعم",
            "افتحلي تطبيق برمجة وسويلي لعبة ثعبان",
            "شغل اي موقع تصميم وصمملي شعار لا محلي",
            "افتح اي تطبيق صور واعملي صورة لا سيارة رياضية",
            "افتحلي محرر صور وعدلي هاي الصورة",
            "افتح اي تطبيق موسيقى واعملي اغنية عن الاردن",
            "سوّيلي فيديو عن سيارة بأغنية SEM SAIDA",
            "اعملي فيديو لا اخوي بأغنية عيد ميلاد",
            "افتح اي محرر فيديوهات",
            "افتح تطبيق مونتاج ومنتج فيديو عن قطط",
        };
        for (String c : compounds) {
            SystemRouter.Route r = SystemRouter.route(c);
            check("starts work: " + c,
                    r == SystemRouter.Route.CREATION_AUTO
                            || r == SystemRouter.Route.CATEGORY_OPEN
                            || r == SystemRouter.Route.EXTERNAL_FREE
                            || r == SystemRouter.Route.EXTERNAL_NAMED);
            check("not negated: " + c,
                    !ExternalTools.isNegatedOpen(c));
        }

        // "لا + noun" is his spelling of لـ, never negation.
        check("la-noun not negation",
                !ExternalTools.isNegatedOpen(
                        "اعملي فيديو لا سياره"));
        check("la-noun design not negation",
                !ExternalTools.isNegatedOpen(
                        "صمم شعار لا محلي وافتح كانفا"));

        // ---- true negation still opens nothing ----
        String[] negated = {
            "لا تفتح Lovable",
            "ما بدي محرر مجاني",
            "لا تفتح محرر مجاني",
            "لا تفتح تطبيق مونتاج",
            "مش عايز محرر فيديو",
            "ما تفتح كاب كت",
            "اوعى تفتح موقع برمجة",
        };
        for (String n : negated) {
            check("negated: " + n, ExternalTools.isNegatedOpen(n));
            check("negated route: " + n,
                    SystemRouter.route(n)
                            == SystemRouter.Route.NEGATED);
        }

        // ---- plain talk stays conversation ----
        String[] chat = {
            "مرحبا كيفك", "شو اخبارك اليوم", "أنا تعبان وزعلان",
            "شو رأيك بالسيارات الالمانية", "ليش بي ام دبليو غالية؟",
            "سمعت اغنية حلوة مبارح", "بحب فيديوهات السيارات",
            "احكيلي نكتة", "شكرا كتير يعطيك العافية",
        };
        for (String c : chat) {
            check("chat: " + c, ChatIntent.isConversation(c));
        }

        System.out.println("V17Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
