package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * v19 real local account: sign up / sign in on this device.
 *
 * The password is never stored: only a salted PBKDF2 hash
 * (120k iterations) is kept in app-private preferences, the
 * session is a local flag, and the profile (name/email/photo
 * uri) lives on the phone. Honest limit, stated in the UI:
 * cloud sync between devices and full Google OAuth sign-in
 * need a server and official developer credentials that do
 * not exist here, so nothing claims sync. Google account
 * picking from the device stays as before.
 */
final class LocalAccount {

    private static final String PREFS = "mzou7_account";
    private static final int ITERATIONS = 120000;

    private LocalAccount() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE);
    }

    // ---- Pure validation (unit-tested) ----

    static boolean validEmail(String email) {
        if (email == null) return false;
        String e = email.trim();
        int at = e.indexOf('@');
        return at > 0 && at < e.length() - 3
                && e.indexOf('.', at) > at + 1
                && !e.contains(" ");
    }

    static boolean validPassword(String password) {
        return password != null && password.length() >= 6;
    }

    static boolean validName(String name) {
        return name != null && name.trim().length() >= 2;
    }

    static byte[] hashPassword(String password, byte[] salt)
            throws Exception {
        PBEKeySpec spec = new PBEKeySpec(
                password.toCharArray(), salt, ITERATIONS, 256);
        return SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).getEncoded();
    }

    static boolean passwordMatches(String password, byte[] salt,
                                   byte[] expected) {
        try {
            byte[] actual = hashPassword(password, salt);
            return MessageDigest.isEqual(actual, expected);
        } catch (Exception e) {
            return false;
        }
    }

    // ---- Account state ----

    static boolean hasAccount(Context ctx) {
        return ctx != null && prefs(ctx).contains("email");
    }

    static boolean isSignedIn(Context ctx) {
        return ctx != null
                && prefs(ctx).getBoolean("signed_in", false)
                && hasAccount(ctx);
    }

    static String name(Context ctx) {
        return ctx == null ? ""
                : prefs(ctx).getString("name", "");
    }

    static String email(Context ctx) {
        return ctx == null ? ""
                : prefs(ctx).getString("email", "");
    }

    static String photoUri(Context ctx) {
        return ctx == null ? ""
                : prefs(ctx).getString("photo_uri", "");
    }

    static boolean biometricEnabled(Context ctx) {
        return ctx != null && prefs(ctx)
                .getBoolean("biometric", false);
    }

    static void setBiometricEnabled(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit().putBoolean("biometric", on)
                    .apply();
        }
    }

    static void setPhotoUri(Context ctx, String uri) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString("photo_uri",
                            uri == null ? "" : uri)
                    .apply();
        }
    }

    /** Returns null on success, Arabic error otherwise. */
    static String signUp(Context ctx, String name, String email,
                         String password) {
        if (!validName(name)) {
            return "اكتب اسمك (حرفين على الأقل).";
        }
        if (!validEmail(email)) {
            return "البريد الإلكتروني مو صحيح.";
        }
        if (!validPassword(password)) {
            return "كلمة السر لازم تكون 6 أحرف على الأقل.";
        }
        try {
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            byte[] hash = hashPassword(password, salt);
            prefs(ctx).edit()
                    .putString("name", name.trim())
                    .putString("email",
                            email.trim().toLowerCase())
                    .putString("salt", Base64.encodeToString(
                            salt, Base64.NO_WRAP))
                    .putString("hash", Base64.encodeToString(
                            hash, Base64.NO_WRAP))
                    .putBoolean("signed_in", true)
                    .apply();
            return null;
        } catch (Exception e) {
            return "ما قدرت أنشئ الحساب: " + e.getMessage();
        }
    }

    /** Returns null on success, Arabic error otherwise. */
    static String signIn(Context ctx, String email,
                         String password) {
        if (!hasAccount(ctx)) {
            return "ما في حساب على هالهاتف بعد. أنشئ حساباً أولاً.";
        }
        if (!email(ctx).equalsIgnoreCase(
                email == null ? "" : email.trim())) {
            return "هاد البريد مو مسجل على هالهاتف.";
        }
        try {
            byte[] salt = Base64.decode(
                    prefs(ctx).getString("salt", ""),
                    Base64.NO_WRAP);
            byte[] expected = Base64.decode(
                    prefs(ctx).getString("hash", ""),
                    Base64.NO_WRAP);
            if (!passwordMatches(password, salt, expected)) {
                return "كلمة السر غلط. جرّب كمان مرة.";
            }
            prefs(ctx).edit().putBoolean("signed_in", true)
                    .apply();
            return null;
        } catch (Exception e) {
            return "ما قدرت أسجّل الدخول: " + e.getMessage();
        }
    }

    static void signOut(Context ctx) {
        if (ctx != null) {
            prefs(ctx).edit().putBoolean("signed_in", false)
                    .apply();
        }
    }

    /** Mark signed in after device biometric/PIN success. */
    static void signInWithDeviceLock(Context ctx) {
        if (ctx != null && hasAccount(ctx)) {
            prefs(ctx).edit().putBoolean("signed_in", true)
                    .apply();
        }
    }
}
