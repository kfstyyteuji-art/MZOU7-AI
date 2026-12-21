package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Pure-Java serialisation of the accessibility tree into a compact
 * text digest for the model (v4: at most 60 prioritised elements in a
 * terse format, so each API call is smaller and faster). Password
 * fields are never included. Also decides whether a screenshot is
 * actually needed: only when the tree is poor (few labelled elements
 * or many unlabelled clickables), which saves most image uploads.
 */
final class ScreenDigest {

    static final int MAX_ELEMENTS = 60;

    /** One visible UI element (filled by the accessibility service). */
    static final class Element {
        String text = "";
        String desc = "";
        String className = "";
        boolean clickable;
        boolean editable;
        boolean scrollable;
        boolean password;
        boolean focused;
        int centerX;
        int centerY;
        int width;
        int height;
    }

    private ScreenDigest() {}

    private static int priority(Element e) {
        boolean labelled = !clean(e.text).isEmpty() || !clean(e.desc).isEmpty();
        if (e.editable) return 4;
        if (e.clickable && labelled) return 3;
        if (labelled) return 2;
        if (e.clickable) return 1;
        return 0;
    }

    static String serialize(String currentPackage, List<Element> elements,
                            int screenW, int screenH) {
        StringBuilder sb = new StringBuilder();
        sb.append("app=").append(currentPackage == null
                || currentPackage.isEmpty() ? "?" : currentPackage).append('\n');
        boolean passwordPresent = false;
        boolean otpScreen = hasOtpHint(elements);
        List<Element> candidates = new ArrayList<Element>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (Element e : elements) {
            if (e.password) {
                passwordPresent = true;
                continue; // never send password fields or their content
            }
            if (priority(e) == 0) continue;
            // Dedupe identical rows (lists repeat the same labels):
            // smaller payload, faster calls, same information.
            String key = clean(e.text) + "|" + clean(e.desc) + "|"
                    + e.clickable + e.editable + "|"
                    + (e.centerX / 40) + "," + (e.centerY / 40);
            if (!seen.add(key)) continue;
            candidates.add(e);
        }
        // Most actionable first, then top-to-bottom.
        Collections.sort(candidates, new Comparator<Element>() {
            @Override public int compare(Element a, Element b) {
                int d = priority(b) - priority(a);
                if (d != 0) return d;
                if (a.centerY != b.centerY) return a.centerY - b.centerY;
                return a.centerX - b.centerX;
            }
        });
        int shown = 0;
        for (Element e : candidates) {
            if (shown >= MAX_ELEMENTS) break;
            shown++;
            String label = redactSensitive(clean(e.text), otpScreen);
            String desc = redactSensitive(clean(e.desc), otpScreen);
            sb.append("- ");
            if (!label.isEmpty()) sb.append(truncate(label, 50));
            if (!desc.isEmpty() && !desc.equals(label)) {
                if (!label.isEmpty()) sb.append(" / ");
                sb.append(truncate(desc, 50));
            }
            if (label.isEmpty() && desc.isEmpty()) sb.append("(أيقونة)");
            StringBuilder flags = new StringBuilder();
            if (e.editable) flags.append("حقل");
            if (e.clickable) {
                if (flags.length() > 0) flags.append(',');
                flags.append("ضغط");
            }
            if (e.scrollable) {
                if (flags.length() > 0) flags.append(',');
                flags.append("تمرير");
            }
            if (e.focused) {
                if (flags.length() > 0) flags.append(',');
                flags.append("مركّز");
            }
            if (flags.length() > 0) {
                sb.append(" [").append(flags).append(']');
            }
            if (screenW > 0 && screenH > 0) {
                sb.append(' ').append(Math.round(100f * e.centerX / screenW))
                        .append(',').append(Math.round(100f * e.centerY / screenH));
            }
            sb.append('\n');
        }
        if (shown == 0) {
            sb.append("(لا عناصر نصية ظاهرة)\n");
        }
        if (passwordPresent) {
            sb.append("تنبيه: حقل كلمة مرور على الشاشة — لا تلمسه، "
                    + "استخدم ask_user.\n");
        }
        return sb.toString();
    }

    /**
     * True when the element tree alone is probably not enough for the
     * model (icon-heavy screen), so a screenshot is worth its cost.
     */
    static boolean needsScreenshot(List<Element> elements) {
        int labelled = 0;
        int unlabelledClickable = 0;
        for (Element e : elements) {
            if (e.password) continue;
            boolean hasLabel = !clean(e.text).isEmpty()
                    || !clean(e.desc).isEmpty();
            if (hasLabel) labelled++;
            else if (e.clickable) unlabelledClickable++;
        }
        return labelled < 6 || unlabelledClickable > labelled + 4;
    }

    /** Short fingerprint to detect an unchanged screen between steps. */
    static String fingerprint(String currentPackage, List<Element> elements) {
        StringBuilder sb = new StringBuilder();
        sb.append(currentPackage == null ? "" : currentPackage).append('|');
        int n = 0;
        for (Element e : elements) {
            if (e.password) continue;
            String label = redactSensitive(clean(e.text), false);
            if (label.isEmpty()) label = redactSensitive(clean(e.desc), false);
            if (label.isEmpty()) continue;
            sb.append(truncate(label, 24)).append(';');
            if (++n >= 25) break;
        }
        return Integer.toHexString(sb.toString().hashCode());
    }

    static boolean hasCaptcha(List<Element> elements) {
        for (Element e : elements) {
            String t = CommandParser.normalize(
                    (e.text == null ? "" : e.text) + " "
                            + (e.desc == null ? "" : e.desc));
            if (t.contains("captcha") || t.contains("كابتشا")
                    || t.contains("لست روبوت") || t.contains("not a robot")
                    || t.contains("تحقق امني") || t.contains("بصمه")
                    || t.contains("fingerprint")
                    || t.contains("تحقق انك انسان")
                    || t.contains("verify you are human")) {
                return true;
            }
        }
        return false;
    }

    /** OTP / verification-code screen hints (label text, any field). */
    static boolean hasOtpHint(List<Element> elements) {
        for (Element e : elements) {
            String t = CommandParser.normalize(
                    (e.text == null ? "" : e.text) + " "
                            + (e.desc == null ? "" : e.desc));
            if (t.contains("رمز التحقق") || t.contains("كود التحقق")
                    || t.contains("رمز التأكيد") || t.contains("رمز التاكيد")
                    || t.contains("verification code")
                    || t.contains("one time") || t.contains("one-time")
                    || t.contains(" otp") || t.startsWith("otp ")
                    || t.equals("otp")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Why the agent must stop and ask the user on this screen, or
     * null when it may proceed. v10: previously only a *focused*
     * password field or a captcha stopped the agent, so an OTP /
     * banking / unfocused-password screen could be screenshotted and
     * sent to a provider. Any of these now stops the agent, and the
     * engine never screenshots such a screen even after the user
     * says «كمّلت».
     */
    static String sensitiveScreenReason(String pkg, List<Element> elements) {
        boolean anyEditable = false;
        boolean passwordLabel = false;
        boolean bankHint = false;
        for (Element e : elements) {
            if (e.password) return "حقل كلمة مرور";
            if (e.editable) anyEditable = true;
            String t = CommandParser.normalize(
                    (e.text == null ? "" : e.text) + " "
                            + (e.desc == null ? "" : e.desc));
            if (t.contains("كلمه المرور") || t.contains("كلمة المرور")
                    || t.contains("password")) {
                passwordLabel = true;
            }
            // (t is normalised: ة->ه, ئ->ي.)
            if (t.contains("بطاقه ايتمان")
                    || t.contains("credit card") || t.contains("cvv")
                    || t.contains("رقم البطاقه")
                    || t.contains("تحويل بنكي") || t.contains("حساب بنكي")
                    || t.contains("iban")) {
                bankHint = true;
            }
        }
        if (hasCaptcha(elements)) return "تحقق أمني/كابتشا";
        if (hasOtpHint(elements)) return "رمز تحقق (OTP)";
        String p = pkg == null ? "" : pkg.toLowerCase();
        if (p.contains("bank") || p.contains("مصرف")) {
            return "تطبيق بنكي";
        }
        if (bankHint && anyEditable) return "بيانات بطاقة/بنك";
        if (passwordLabel && anyEditable) return "حقل كلمة مرور";
        return null;
    }

    /**
     * Masks secrets in a visible label before it leaves the phone:
     * card-like digit groups and long digit runs always; short
     * standalone codes too when the screen asks for an OTP.
     */
    static String redactSensitive(String s, boolean otpScreen) {
        if (s == null || s.isEmpty()) return s == null ? "" : s;
        String out = redactSecrets(s);
        out = out.replaceAll("[0-9\u0660-\u0669]{7,}", "•••");
        if (otpScreen) {
            out = out.replaceAll("(?<![0-9])[0-9\u0660-\u0669]{4,6}"
                    + "(?![0-9])", "•••");
        }
        return out;
    }

    /**
     * Masks only unmistakable secrets (card numbers, 12+ digit runs)
     * in the user's own task/history text, so ordinary phone numbers
     * and amounts the task is about survive.
     */
    static String redactSecrets(String s) {
        if (s == null || s.isEmpty()) return s == null ? "" : s;
        String out = s.replaceAll(
                "(?:[0-9\u0660-\u0669][ -]?){12,19}", "•••");
        out = out.replaceAll("[0-9\u0660-\u0669]{12,}", "•••");
        return out;
    }

    /** Typed text for logs/history: a mostly-digits code is masked. */
    static String redactTyped(String s) {
        if (s == null) return "";
        String digits = s.replaceAll("[^0-9\u0660-\u0669]", "");
        if (digits.length() >= 6
                && digits.length() * 2 >= s.trim().length()) {
            return "•••";
        }
        return redactSecrets(s);
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace('\n', ' ').replace('\r', ' ').trim()
                .replaceAll(" +", " ");
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
