package com.teuji.mzou7agent;

import java.util.List;
import java.util.regex.Pattern;

/**
 * v20 Google sign-in flow (pure logic). When a platform asks to
 * sign in, the agent presses "المتابعة باستخدام Google", picks
 * the user's own account from the system account picker, and
 * completes the ordinary consent steps, then verifies sign-in
 * and continues the task. Passwords, verification codes and
 * captcha belong to the user alone: stop, call him, resume
 * after. No password is ever stored or typed.
 */
final class SignInFlow {

    private SignInFlow() {}

    enum Step { NONE, GOOGLE_BUTTON, ACCOUNT_PICKER, CONSENT,
                USER_ONLY }

    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s);
    }

    private static String label(AppUnderstanding.El e) {
        return norm((e.text == null ? "" : e.text) + " "
                + (e.desc == null ? "" : e.desc));
    }

    /** Index of the "Continue with Google" button, or -1. */
    static int googleButtonIndex(List<AppUnderstanding.El> els) {
        if (els == null) return -1;
        for (int i = 0; i < els.size(); i++) {
            String t = label(els.get(i));
            boolean google = t.contains("google")
                    || t.contains("جوجل") || t.contains("غوغل");
            boolean verb = t.contains("متابعه") || t.contains("continue")
                    || t.contains("تسجيل الدخول") || t.contains("sign in")
                    || t.contains("log in") || t.contains("دخول ب")
                    || t.contains("استخدام");
            if (google && verb) return i;
        }
        return -1;
    }

    static boolean isAccountPicker(List<AppUnderstanding.El> els) {
        if (els == null) return false;
        boolean title = false;
        boolean email = false;
        for (AppUnderstanding.El e : els) {
            String t = label(e);
            if (t.contains("اختر حساب") || t.contains("choose an account")
                    || t.contains("choose account")
                    || t.contains("اختيار حساب")) title = true;
            if (EMAIL.matcher(t).find()) email = true;
        }
        return title && email;
    }

    /** First account row (the user's own account) index, or -1. */
    static int accountRowIndex(List<AppUnderstanding.El> els) {
        if (els == null) return -1;
        for (int i = 0; i < els.size(); i++) {
            AppUnderstanding.El e = els.get(i);
            String t = label(e);
            if (EMAIL.matcher(t).find()
                    && !t.contains("use another")
                    && !t.contains("حساب اخر")
                    && !t.contains("حساب آخر")) return i;
        }
        return -1;
    }

    /** Ordinary consent/continue button index, or -1. */
    static int consentIndex(List<AppUnderstanding.El> els) {
        if (els == null) return -1;
        boolean consentContext = false;
        for (AppUnderstanding.El e : els) {
            String t = label(e);
            if (t.contains("يريد الوصول") || t.contains("wants to access")
                    || t.contains("السماح ل") || t.contains("allow")
                    && t.contains("access")) consentContext = true;
        }
        if (!consentContext) return -1;
        for (int i = 0; i < els.size(); i++) {
            String t = label(els.get(i)).trim();
            if (t.equals("متابعه") || t.equals("continue")
                    || t.equals("السماح") || t.equals("allow")
                    || t.equals("موافق") || t.equals("تاكيد")) return i;
        }
        return -1;
    }

    /** Password / OTP / captcha: the user's step alone. */
    static boolean userOnlyScreen(List<AppUnderstanding.El> els) {
        if (els == null) return false;
        for (AppUnderstanding.El e : els) {
            String t = label(e);
            if (t.contains("ادخل كلمه المرور")
                    || t.contains("enter your password")
                    || t.contains("رمز التحقق")
                    || t.contains("verification code")
                    || t.contains("captcha") || t.contains("كابتشا")
                    || t.contains("انا لست روبوت")
                    || t.contains("i'm not a robot")) return true;
        }
        return false;
    }

    static Step classify(List<AppUnderstanding.El> els) {
        if (userOnlyScreen(els)) return Step.USER_ONLY;
        if (isAccountPicker(els)) return Step.ACCOUNT_PICKER;
        if (googleButtonIndex(els) >= 0) return Step.GOOGLE_BUTTON;
        if (consentIndex(els) >= 0) return Step.CONSENT;
        return Step.NONE;
    }

    static String userOnlyMessageAr() {
        return "وصلت لخطوة دخول إلك وحدك (كلمة سر أو رمز تحقق"
                + " أو كابتشا). كمّلها بنفسك — أنا ما بخزّن"
                + " كلمات سر — وبعدين اضغط «كمّلت» وبكمل"
                + " المهمة من هون.";
    }

    static String instructionAr() {
        return "تسجيل الدخول: إذا ظهرت شاشة دخول لمنصة، اضغط"
                + " «المتابعة باستخدام Google» واختر حساب"
                + " المستخدم من منتقي النظام وأكمل خطوات"
                + " الموافقة العادية، ثم تحقق أن الدخول تم"
                + " (اسم/صورة الحساب أو اختفاء زر الدخول)"
                + " وكمل المهمة. كلمات المرور وأكواد التحقق"
                + " والكابتشا عند المستخدم وحده: وقف وناديه"
                + " ثم استأنف، ولا تخزّن كلمات سر أبداً.";
    }
}
