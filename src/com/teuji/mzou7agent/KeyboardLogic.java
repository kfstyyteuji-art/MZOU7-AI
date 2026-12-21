package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v18 keyboard logic (pure, unit-tested): Arabic/English layouts,
 * shift/caps, numbers/symbols and emoji pages, and the key-press
 * vocabulary the agent uses to type and press keys inside apps
 * through the app's own IME. The user's own keystrokes are never
 * recorded or sent anywhere; only agent-injected input is tracked.
 */
final class KeyboardLogic {

    enum Page { LETTERS, NUMBERS, EMOJI }

    static final String KEY_SHIFT = "⇧";
    static final String KEY_DELETE = "⌫";
    static final String KEY_ENTER = "⏎";
    static final String KEY_SPACE = "مسافة";
    static final String KEY_LANG = "🌐";
    static final String KEY_NUMBERS = "123";
    static final String KEY_LETTERS = "أبج";
    static final String KEY_EMOJI = "😊";

    private KeyboardLogic() {}

    static boolean isArabicText(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0600 && c <= 0x06FF) return true;
        }
        return false;
    }

    /** Rows of keys for a page/language/shift state. */
    static List<List<String>> rows(boolean arabic, boolean shift,
                                   Page page) {
        List<List<String>> out = new ArrayList<List<String>>();
        if (page == Page.NUMBERS) {
            out.add(row("1 2 3 4 5 6 7 8 9 0"));
            out.add(row("- / : ; ( ) $ & @ \""));
            out.add(rowWith(KEY_LETTERS, ". , ? ! '", KEY_DELETE));
            out.add(bottomRow());
            return out;
        }
        if (page == Page.EMOJI) {
            out.add(row("😀 😂 😍 🔥 ❤️ 👍 🙏 😎"));
            out.add(row("🎉 🦊 ⭐ 💯 👏 🤔 😴 🥳"));
            out.add(rowWith(KEY_LETTERS, "🌹 ⚽ 🎮 🎵 📱 💡 ✅ ❌",
                    KEY_DELETE));
            out.add(bottomRow());
            return out;
        }
        if (arabic) {
            out.add(row("ض ص ث ق ف غ ع ه خ ح ج د"));
            out.add(row("ش س ي ب ل ا ت ن م ك ط"));
            out.add(rowWith(KEY_SHIFT, "ئ ء ؤ ر لا ى ة و ز ظ",
                    KEY_DELETE));
        } else {
            String r1 = "q w e r t y u i o p";
            String r2 = "a s d f g h j k l";
            String r3 = "z x c v b n m";
            if (shift) {
                r1 = r1.toUpperCase();
                r2 = r2.toUpperCase();
                r3 = r3.toUpperCase();
            }
            out.add(row(r1));
            out.add(row(r2));
            out.add(rowWith(KEY_SHIFT, r3, KEY_DELETE));
        }
        out.add(bottomRow());
        return out;
    }

    private static List<String> bottomRow() {
        List<String> r = new ArrayList<String>();
        r.add(KEY_NUMBERS);
        r.add(KEY_EMOJI);
        r.add(KEY_LANG);
        r.add(KEY_SPACE);
        r.add(".");
        r.add(KEY_ENTER);
        return r;
    }

    private static List<String> row(String spaced) {
        List<String> r = new ArrayList<String>();
        for (String k : spaced.split(" ")) {
            if (!k.isEmpty()) r.add(k);
        }
        return r;
    }

    private static List<String> rowWith(String first, String spaced,
                                        String last) {
        List<String> r = new ArrayList<String>();
        r.add(first);
        r.addAll(row(spaced));
        r.add(last);
        return r;
    }

    /** What a key press means, for the IME and the agent. */
    enum KeyAction { TEXT, DELETE, ENTER, SPACE, SHIFT, LANG,
            NUMBERS, LETTERS, EMOJI }

    static KeyAction actionOf(String key) {
        if (key == null) return KeyAction.TEXT;
        if (KEY_DELETE.equals(key)) return KeyAction.DELETE;
        if (KEY_ENTER.equals(key)) return KeyAction.ENTER;
        if (KEY_SPACE.equals(key)) return KeyAction.SPACE;
        if (KEY_SHIFT.equals(key)) return KeyAction.SHIFT;
        if (KEY_LANG.equals(key)) return KeyAction.LANG;
        if (KEY_NUMBERS.equals(key)) return KeyAction.NUMBERS;
        if (KEY_LETTERS.equals(key)) return KeyAction.LETTERS;
        if (KEY_EMOJI.equals(key)) return KeyAction.EMOJI;
        return KeyAction.TEXT;
    }

    /** Agent key names («enter», «حذف»…) -> canonical key. */
    static String canonicalKey(String name) {
        if (name == null) return "";
        String t = CommandParser.normalize(name).trim()
                .toLowerCase();
        if (t.equals("enter") || t.equals("ادخال")
                || t.equals("إدخال") || t.equals("ارسال")
                || t.equals("إرسال") || t.equals("search")
                || t.equals("بحث") || t.equals("ابحث")) {
            return KEY_ENTER;
        }
        if (t.equals("delete") || t.equals("backspace")
                || t.equals("حذف") || t.equals("مسح")) {
            return KEY_DELETE;
        }
        if (t.equals("space") || t.equals("مسافه")
                || t.equals("مسافة")) return KEY_SPACE;
        if (t.equals("shift")) return KEY_SHIFT;
        if (t.equals("lang") || t.equals("language")
                || t.equals("لغه") || t.equals("لغة")) return KEY_LANG;
        if (t.equals("numbers") || t.equals("ارقام")
                || t.equals("أرقام")) return KEY_NUMBERS;
        if (t.equals("letters") || t.equals("حروف")) {
            return KEY_LETTERS;
        }
        return name.trim();
    }

    /**
     * v20: the exact key presses that type a text, one visible
     * كبسة at a time — language switch when needed, shift for
     * capitals, space key, digits page for digit runs. The agent
     * presses these on the real keyboard instead of pasting the
     * whole text at once (the v18 failure the user saw: nothing
     * visibly typed, keys never pressed).
     */
    static List<String> keySequence(String text, boolean arabicNow) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.isEmpty()) return out;
        boolean arabic = arabicNow;
        boolean wantArabic = isArabicText(text);
        if (wantArabic != arabic) {
            out.add(KEY_LANG);
            arabic = wantArabic;
        }
        boolean numbersPage = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                if (numbersPage) {
                    out.add(KEY_LETTERS);
                    numbersPage = false;
                }
                out.add(KEY_SPACE);
                continue;
            }
            if (c == '\n') {
                out.add(KEY_ENTER);
                continue;
            }
            boolean digit = c >= '0' && c <= '9';
            if (digit && !numbersPage) {
                out.add(KEY_NUMBERS);
                numbersPage = true;
            } else if (!digit && numbersPage
                    && Character.isLetter(c)) {
                out.add(KEY_LETTERS);
                numbersPage = false;
            }
            if (!arabic && Character.isUpperCase(c)) {
                out.add(KEY_SHIFT);
            }
            out.add(String.valueOf(c));
        }
        if (numbersPage) out.add(KEY_LETTERS);
        return out;
    }

    /** v20 keyboard readiness, checked before the first typing task. */
    enum Readiness {
        READY, NOT_ENABLED, ENABLED_NOT_SELECTED, SELECTED_NOT_SHOWN
    }

    static Readiness readiness(boolean enabled, boolean selected,
                               boolean serviceActive,
                               boolean inputConnected) {
        if (!enabled) return Readiness.NOT_ENABLED;
        if (!selected) return Readiness.ENABLED_NOT_SELECTED;
        if (!serviceActive || !inputConnected) {
            return Readiness.SELECTED_NOT_SHOWN;
        }
        return Readiness.READY;
    }

    /** Phone-specific guidance for each readiness state. */
    static String guidanceAr(Readiness r, String brand) {
        String b = brand == null ? "" : brand.toLowerCase();
        boolean samsung = b.contains("samsung");
        switch (r) {
            case READY:
                return "لوحة مفاتيح MASS مختارة وشغالة؛ بكبس "
                        + "الكبسات بنفسي قدامك.";
            case NOT_ENABLED:
                return "لوحة مفاتيح MASS لسا مش مفعّلة، فما بقدر "
                        + "أكبس كبساتها. فعّلها: "
                        + (samsung
                                ? "الإعدادات ← الإدارة العامة ← "
                                        + "لغة لوحة المفاتيح والإدخال "
                                        + "← لوحة المفاتيح على الشاشة "
                                        + "← فعّل MASS"
                                : "الإعدادات ← النظام ← اللغات والإدخال "
                                        + "← لوحة المفاتيح على الشاشة "
                                        + "← فعّل MASS")
                        + "، وبعدين اخترها كلوحة حالية. إذا ما "
                        + "بدك، بكتب بإمكانية الوصول بدلها.";
            case ENABLED_NOT_SELECTED:
                return "لوحة مفاتيح MASS مفعّلة بس مش مختارة "
                        + "كلوحة حالية، فالكبسات ما بتوصلني. اخترها "
                        + "من منتقي اللوحات (أيقونة لوحة المفاتيح "
                        + "أسفل الشاشة) أو من الإعدادات، وبعدها "
                        + "بكبس الكبسات بنفسي. إذا ما بدك، بكتب "
                        + "بإمكانية الوصول بدلها.";
            default:
                return "لوحة مفاتيح MASS مختارة بس مش ظاهرة هلا؛ "
                        + "بضغط حقل الكتابة حتى تظهر وبعدين بكبس "
                        + "الكبسات.";
        }
    }
}
