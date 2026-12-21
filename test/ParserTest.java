import com.teuji.mzou7agent.CommandParser;
import com.teuji.mzou7agent.CommandParser.Parsed;
import com.teuji.mzou7agent.CommandParser.Type;

import java.util.List;

/**
 * Desktop-JVM test for the dialect command parser.
 * Run:  javac -encoding UTF-8 -d /tmp/pt \
 *         src/com/teuji/mzou7agent/CommandParser.java test/ParserTest.java
 *       java -cp /tmp/pt ParserTest
 */
public class ParserTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String input, Type expected, String expectedApp) {
        Parsed p = CommandParser.parse(input);
        boolean ok = p.type == expected;
        if (expectedApp != null) {
            ok = ok && p.app != null && p.app.display.equals(expectedApp);
        }
        if (ok) pass++; else fail++;
        System.out.printf("%s «%s» -> %s arg=«%s»%s | %s%n",
                ok ? "PASS" : "FAIL", input, p.type, p.arg,
                p.app != null ? " app=" + p.app.display : "",
                p.understood.isEmpty() ? "اقتراحات: " + p.suggestions
                        : p.understood);
    }

    public static void main(String[] args) {
        // Opening apps, dialect + spelling variants + filler words.
        check("افتح انستغرام", Type.OPEN_APP, "انستغرام");
        check("افتحلي الواتس لو سمحت", Type.OPEN_APP, "واتساب");
        check("شغّل اليوتيوب", Type.OPEN_APP, "يوتيوب");
        check("روح على الانستا بسرعة", Type.OPEN_APP, "انستغرام");
        check("بدي افتح التيك توك يا زلمة", Type.OPEN_APP, "تيك توك");
        check("ادخل على الفيس", Type.OPEN_APP, "فيسبوك");
        check("وديني على السناب", Type.OPEN_APP, "سناب شات");
        check("افتح الايميل", Type.OPEN_APP, "جيميل");
        check("افتح المسجات", Type.OPEN_APP, "الرسائل");
        check("شغل الكاميرا", Type.OPEN_APP, "الكاميرا");
        check("افتح الاستديو", Type.OPEN_APP, "المعرض");
        check("افتح الضبط", Type.OPEN_APP, "الإعدادات");
        check("افتح بلاي ستور", Type.OPEN_APP, "متجر بلاي");
        check("واتساب", Type.OPEN_APP, "واتساب");
        check("افتح تطبيق غريب مش موجود", Type.OPEN_APP, null);

        // Search / click / type / send.
        check("ابحث عن قطط", Type.SEARCH, null);
        check("دوّر على رسالة أحمد", Type.SEARCH, null);
        check("فتّش عن rose.0nl", Type.SEARCH, null);
        check("اضغط على الرسائل", Type.CLICK, null);
        check("اكبس على متابعة", Type.CLICK, null);
        check("دوس على زر الإعجاب", Type.CLICK, null);
        check("اكتب مرحبا كيفك", Type.TYPE, null);
        check("اكتبلي أهلاً وسهلاً", Type.TYPE, null);
        check("ابعت", Type.SEND, null);
        check("ودّي الرسالة", Type.SEND, null);

        // Scroll / navigation.
        check("مرر لتحت", Type.SCROLL_DOWN, null);
        check("نزّل لتحت", Type.SCROLL_DOWN, null);
        check("اطلع لفوق", Type.SCROLL_UP, null);
        check("ارجع لورا", Type.BACK, null);
        check("سكّر", Type.BACK, null);
        check("الرئيسية", Type.HOME, null);
        check("روح للهوم", Type.HOME, null);
        check("التطبيقات الحديثة", Type.RECENTS, null);

        // Unknown -> suggestions, never a silent guess.
        check("شو الطقس اليوم", Type.UNKNOWN, null);
        check("احكيلي نكتة عن الواتساب", Type.UNKNOWN, null);

        // Chain splitting.
        List<String> chain = CommandParser.splitChain(
                "افتح انستغرام ثم ابحث عن قطط وبعدين مرر لتحت");
        boolean chainOk = chain.size() == 3;
        if (chainOk) pass++; else fail++;
        System.out.println((chainOk ? "PASS" : "FAIL") + " chain -> " + chain);

        System.out.println("----");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
