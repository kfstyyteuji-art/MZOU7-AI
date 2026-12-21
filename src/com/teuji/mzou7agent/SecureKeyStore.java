package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores the user's own Gemini API key encrypted with an AES-GCM key
 * held in the AndroidKeyStore (never leaves the device, no libraries).
 * The key is never logged and never shown after saving (last 4 only).
 */
final class SecureKeyStore {

    private static final String PREFS = "mzou7_ai";
    private static final String KEY_ALIAS = "mzou7_gemini_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private SecureKeyStore() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean hasKey(Context c) {
        return prefs(c).contains("key_iv") && prefs(c).contains("key_ct");
    }

    static void saveKey(Context c, String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("المفتاح فارغ.");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        try {
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        } catch (Exception invalidated) {
            // Keystore key invalidated (e.g. lockscreen change): drop
            // it and recreate once instead of failing forever (v10).
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            ks.deleteEntry(KEY_ALIAS);
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        }
        byte[] iv = cipher.getIV();
        byte[] ct = cipher.doFinal(apiKey.trim().getBytes(StandardCharsets.UTF_8));
        prefs(c).edit()
                .putString("key_iv", Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString("key_ct", Base64.encodeToString(ct, Base64.NO_WRAP))
                .apply();
    }

    /** Returns the decrypted key, or null if absent/undecryptable. */
    static String loadKey(Context c) {
        try {
            String ivB64 = prefs(c).getString("key_iv", null);
            String ctB64 = prefs(c).getString("key_ct", null);
            if (ivB64 == null || ctB64 == null) return null;
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                    new GCMParameterSpec(128,
                            Base64.decode(ivB64, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static void clearKey(Context c) {
        prefs(c).edit()
                .remove("key_iv").remove("key_ct")
                .remove("chosen_model")
                .apply();
    }

    /**
     * True when a key was saved but can no longer be decrypted
     * (keystore invalidated/corrupt). Distinct from "no key", so the
     * UI/agent can say «أعد إدخال المفتاح» instead of silently
     * behaving as if none was ever saved (v10).
     */
    static boolean keyUnreadable(Context c) {
        return hasKey(c) && loadKey(c) == null;
    }

    /** Masked hint for the UI, e.g. "••••a1b2". Never the full key. */
    static String maskedHint(Context c) {
        String key = loadKey(c);
        if (key == null || key.length() < 4) return "";
        return "••••" + key.substring(key.length() - 4);
    }

    static String chosenModel(Context c) {
        return prefs(c).getString("chosen_model", "");
    }

    static void saveChosenModel(Context c, String model) {
        prefs(c).edit().putString("chosen_model", model).apply();
    }

    static String modelOverride(Context c) {
        return prefs(c).getString("model_override", "").trim();
    }

    static void saveModelOverride(Context c, String model) {
        prefs(c).edit().putString("model_override",
                model == null ? "" : model.trim()).apply();
    }

    // ------------------------------------------------------------------
    // v5: free-provider settings (no key involved)
    // ------------------------------------------------------------------

    /** auto (default) / kilo / ovh / gemini — see ProviderRouter. */
    static String providerMode(Context c) {
        String mode = prefs(c).getString("provider_mode", ProviderRouter.MODE_AUTO);
        if (ProviderRouter.MODE_KILO.equals(mode)
                || ProviderRouter.MODE_OVH.equals(mode)
                || ProviderRouter.MODE_GEMINI.equals(mode)) {
            return mode;
        }
        return ProviderRouter.MODE_AUTO; // unknown/corrupt -> auto
    }

    static void saveProviderMode(Context c, String mode) {
        prefs(c).edit().putString("provider_mode", mode).apply();
    }

    /** User accepted the free-provider privacy disclosure once. */
    static boolean freeConsentGiven(Context c) {
        return prefs(c).getBoolean("free_consent", false);
    }

    static void saveFreeConsent(Context c) {
        prefs(c).edit().putBoolean("free_consent", true).apply();
    }

    /** Withdraw free-provider consent; next free send re-asks. */
    static void clearFreeConsent(Context c) {
        prefs(c).edit().putBoolean("free_consent", false).apply();
    }

    /** May screenshots go to free providers? Default yes, user can stop it. */
    static boolean freeScreenshotsAllowed(Context c) {
        return prefs(c).getBoolean("free_screenshots", true);
    }

    static void saveFreeScreenshotsAllowed(Context c, boolean allowed) {
        prefs(c).edit().putBoolean("free_screenshots", allowed).apply();
    }

    /** Cached discovered free model per provider+kind, refreshed daily. */
    static String cachedFreeModel(Context c, String provider, boolean vision) {
        String key = "free_model_" + provider + (vision ? "_vision" : "_text");
        long at = prefs(c).getLong(key + "_at", 0);
        long age = System.currentTimeMillis() - at;
        if (age < 0 || age > 24L * 3600 * 1000) return ""; // clock skew too
        return prefs(c).getString(key, "");
    }

    static void saveCachedFreeModel(Context c, String provider,
                                    boolean vision, String model) {
        String key = "free_model_" + provider + (vision ? "_vision" : "_text");
        prefs(c).edit().putString(key, model)
                .putLong(key + "_at", System.currentTimeMillis()).apply();
    }

    static void clearCachedFreeModel(Context c, String provider,
                                     boolean vision) {
        String key = "free_model_" + provider + (vision ? "_vision" : "_text");
        prefs(c).edit().remove(key).remove(key + "_at").apply();
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
