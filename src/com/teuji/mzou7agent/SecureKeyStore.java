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

    // ------------------------------------------------------------------
    // v31: optional keys for keyed free tiers + health + reply cache.
    // Same AndroidKeyStore AES-GCM as the Gemini key; values never
    // leave the phone and are never shown after saving.
    // ------------------------------------------------------------------

    static void saveProviderKey(Context c, String provider, String key)
            throws Exception {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("المفتاح فارغ.");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        prefs(c).edit()
                .putString("pk_" + provider + "_iv",
                        Base64.encodeToString(cipher.getIV(),
                                Base64.NO_WRAP))
                .putString("pk_" + provider + "_ct",
                        Base64.encodeToString(cipher.doFinal(key.trim()
                                .getBytes(StandardCharsets.UTF_8)),
                                Base64.NO_WRAP))
                .apply();
    }

    static String loadProviderKey(Context c, String provider) {
        try {
            String iv = prefs(c).getString("pk_" + provider + "_iv", null);
            String ct = prefs(c).getString("pk_" + provider + "_ct", null);
            if (iv == null || ct == null) return "";
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                    new GCMParameterSpec(128,
                            Base64.decode(iv, Base64.NO_WRAP)));
            return new String(cipher.doFinal(
                    Base64.decode(ct, Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static boolean hasProviderKey(Context c, String provider) {
        return !loadProviderKey(c, provider).isEmpty();
    }

    static void clearProviderKey(Context c, String provider) {
        prefs(c).edit().remove("pk_" + provider + "_iv")
                .remove("pk_" + provider + "_ct").apply();
    }

    static java.util.Set<String> keyedProviders(Context c) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (String p : ProviderRouter.KEYED_PROVIDERS) {
            if (hasProviderKey(c, p)) out.add(p);
        }
        return out;
    }

    /** Record one attempt outcome; 429 sets an exponential cooldown. */
    static void recordProviderResult(Context c, String provider,
                                     boolean ok, long millis,
                                     boolean rateLimited) {
        SharedPreferences p = prefs(c);
        int okCount = p.getInt("health_" + provider + "_ok", 0);
        int failCount = p.getInt("health_" + provider + "_fail", 0);
        long avg = p.getLong("health_" + provider + "_ms", 0);
        SharedPreferences.Editor e = p.edit();
        if (ok) {
            e.putInt("health_" + provider + "_ok", okCount + 1);
            e.putLong("health_" + provider + "_ms",
                    avg == 0 ? millis : (avg * 3 + millis) / 4);
            e.remove("health_" + provider + "_until");
            e.remove("health_" + provider + "_strikes");
        } else {
            e.putInt("health_" + provider + "_fail", failCount + 1);
            if (rateLimited) {
                int strikes = p.getInt(
                        "health_" + provider + "_strikes", 0) + 1;
                long backoff = Math.min(3600_000L,
                        60_000L << Math.min(5, strikes - 1));
                e.putInt("health_" + provider + "_strikes", strikes);
                e.putLong("health_" + provider + "_until",
                        System.currentTimeMillis() + backoff);
            }
        }
        e.apply();
    }

    static java.util.Set<String> cooldownProviders(Context c) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        long now = System.currentTimeMillis();
        for (String p : ProviderRouter.KEYED_PROVIDERS) {
            if (prefs(c).getLong("health_" + p + "_until", 0) > now) {
                out.add(p);
            }
        }
        return out;
    }

    /** Health score: success rate minus latency penalty. */
    static double providerScore(Context c, String provider) {
        int ok = prefs(c).getInt("health_" + provider + "_ok", 0);
        int fail = prefs(c).getInt("health_" + provider + "_fail", 0);
        long ms = prefs(c).getLong("health_" + provider + "_ms", 0);
        if (ok + fail == 0) return 0.5;
        double rate = (double) ok / (ok + fail);
        return rate - Math.min(0.3, ms / 60000.0);
    }

    // Reply cache for repeated identical chat asks (24h, bounded).
    static String cachedReply(Context c, String key) {
        if (key == null || key.isEmpty()) return "";
        long at = prefs(c).getLong(key + "_at", 0);
        if (System.currentTimeMillis() - at > 24L * 3600 * 1000) {
            return "";
        }
        return prefs(c).getString(key, "");
    }

    static void saveCachedReply(Context c, String key, String reply) {
        if (key == null || key.isEmpty() || reply == null
                || reply.length() > 4000) return;
        prefs(c).edit().putString(key, reply)
                .putLong(key + "_at", System.currentTimeMillis())
                .apply();
    }
}
