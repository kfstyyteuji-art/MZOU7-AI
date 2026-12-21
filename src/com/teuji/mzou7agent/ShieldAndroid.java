package com.teuji.mzou7agent;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * v30 defensive security on Android: data analysis delivery,
 * link/file suspicion warnings, real security posture from
 * the device, and an encrypted backup (AES-GCM, key in the
 * Android KeyStore, never leaves the phone). Defensive only.
 */
final class ShieldAndroid {

    private ShieldAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    private static final String[] PREF_FILES = {
        "mzou7_chat", "mzou7_float", "mzou7_feedback",
        "mzou7_companion", "mzou7_settings", "mzou7_persona"
    };

    static boolean handle(final Activity activity,
                          final String task,
                          final Callback cb) {
        final ShieldLogic.Action action =
                ShieldLogic.detect(task);
        if (action == ShieldLogic.Action.NONE) return false;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    execute(activity, task, action, cb);
                } catch (Exception e) {
                    cb.onReply("ما قدرت أنفّذ: "
                            + e.getMessage(), true);
                }
            }
        }, "mzou7-shield").start();
        return true;
    }

    private static void execute(Activity a, String task,
                                ShieldLogic.Action action,
                                Callback cb) throws Exception {
        switch (action) {
            case DATA: {
                String data = ShieldLogic.extractData(task);
                if (data.isEmpty()) {
                    cb.onReply("الصق البيانات مع طلبك "
                            + "(جدول CSV: كل صف بسطر، "
                            + "والأعمدة مفصولة بفواصل) أو "
                            + "أرفق ملفاً، وبحلله فوراً: "
                            + "مجموع ومتوسط واتجاه واستنتاجات "
                            + "ورسم بياني.", false);
                    return;
                }
                ShieldLogic.Analysis an =
                        ShieldLogic.analyze(data);
                if (an.rows == 0) {
                    cb.onReply("ما قدرت أقرأ الجدول. تأكد "
                            + "أن كل صف بسطر والأعمدة بفواصل.",
                            true);
                    return;
                }
                String extra = "";
                if (!an.chartHtml.isEmpty()) {
                    File f = new File(
                            ShareFileProvider.publishDir(a),
                            "mzou7-chart.html");
                    FileOutputStream out =
                            new FileOutputStream(f);
                    out.write(an.chartHtml.getBytes(
                            StandardCharsets.UTF_8));
                    out.close();
                    CompanionAndroid.rememberProject(a, f);
                    extra = " الرسم جاهز: قولّي «عاين "
                            + "المشروع» لتشوفه.";
                }
                LearningStore.recordKnowledge(a, "تحليل بيانات",
                        "حللت جدولاً من " + an.rows
                                + " صف.", "shield");
                cb.onReply(an.reportAr + extra, false);
                return;
            }
            case LINK: {
                String url = ShieldLogic.extractUrl(task);
                ShieldLogic.Verdict v =
                        ShieldLogic.checkUrl(url);
                StringBuilder sb = new StringBuilder();
                sb.append("فحصت الرابط دفاعياً: ")
                        .append(v.levelAr()).append(" (خطورة ")
                        .append(v.score).append("/100).\n");
                for (String r : v.reasons) {
                    sb.append("- ").append(r).append("\n");
                }
                sb.append("ما فتحت الرابط ولا نزّلت منه "
                        + "شيئاً.");
                cb.onReply(sb.toString(), v.score >= 35);
                return;
            }
            case FILE: {
                String name = task.replaceAll(
                        ".*(\\S+\\.[A-Za-z0-9]{2,4}).*", "$1");
                ShieldLogic.Verdict v =
                        ShieldLogic.checkFileName(name);
                cb.onReply("فحص الملف " + name + ": "
                        + v.levelAr() + " (خطورة " + v.score
                        + "/100). " + join(v.reasons),
                        v.score >= 35);
                return;
            }
            case STATUS: {
                cb.onReply(postureAr(a), false);
                return;
            }
            case BACKUP: {
                File f = backup(a);
                share(a, f);
                cb.onReply("عملت نسخة احتياطية مشفّرة "
                        + f.getName() + " (" + f.length()
                        + " بايت): محادثاتك وإعداداتك "
                        + "بتشفير AES-GCM ومفتاحه بمخزن "
                        + "أندرويد الآمن على هاتفك وما بيطلع "
                        + "منه. بصدق: الاستعادة بتشتغل على "
                        + "نفس الهاتف لأن المفتاح مربوط فيه. "
                        + "اختر وين تحفظها من القائمة.",
                        false);
                return;
            }
            case RESTORE: {
                int n = restore(a);
                cb.onReply(n > 0
                        ? "استعدت النسخة الاحتياطية: " + n
                                + " قيمة رجعت لمكانها. أعد "
                                + "فتح التطبيق لتشوف كل شيء."
                        : "ما لقيت نسخة احتياطية محفوظة "
                                + "عندي. قولّي «اعمل نسخة "
                                + "احتياطية» أولاً.",
                        n <= 0);
                return;
            }
            default:
                return;
        }
    }

    private static String join(java.util.List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) sb.append(s).append(". ");
        return sb.toString().trim();
    }

    /** Real posture from this device, least-privilege first. */
    static String postureAr(Activity a) {
        StringBuilder sb = new StringBuilder();
        sb.append("وضع حماية المنصة على هاتفك هلا:\n");
        KeyguardManager kg = (KeyguardManager)
                a.getSystemService(Context.KEYGUARD_SERVICE);
        boolean locked = kg != null
                && kg.isDeviceSecure();
        sb.append("- قفل شاشة الهاتف: ")
                .append(locked ? "مفعّل" : "مش مفعّل، فعّله "
                        + "من إعدادات الهاتف").append(".\n");
        boolean overlay = Build.VERSION.SDK_INT < 23
                || Settings.canDrawOverlays(a);
        sb.append("- الظهور فوق التطبيقات: ")
                .append(overlay ? "ممنوح (للفقاعة والأسهم)"
                        : "مش ممنوح").append(".\n");
        String[] perms = {
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.POST_NOTIFICATIONS
        };
        String[] names = {"ميكروفون", "كاميرا", "موقع",
                "إشعارات"};
        for (int i = 0; i < perms.length; i++) {
            boolean granted = a.checkSelfPermission(perms[i])
                    == PackageManager.PERMISSION_GRANTED;
            sb.append("- إذن ").append(names[i]).append(": ")
                    .append(granted ? "ممنوح" : "مش ممنوح")
                    .append(".\n");
        }
        sb.append("- البيانات: محادثاتك وذاكرتك على هاتفك، "
                + "ومفاتيحك بمخزن أندرويد المشفّر، والنسخة "
                + "الاحتياطية مشفّرة AES-GCM.\n");
        sb.append("- الدفاع: قولّي «افحص الرابط ...» قبل "
                + "فتح أي رابط غريب، و«افحص الملف ...» "
                + "قبل تشغيل ملف، وبنبّهك للعلامات "
                + "المشبوهة. الحماية دفاعية فقط: ما "
                + "بخترق ولا بهاجم حدا.\n");
        sb.append("- أقل صلاحية: ما بطلب إذن إلا لما "
                + "تحتاجه ميزة طلبتها، وبتقدر تسحب أي إذن "
                + "من إعدادات الهاتف بأي وقت.");
        return sb.toString();
    }

    // ---- encrypted backup -----------------------------------

    private static SecretKey backupKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("mzou7_backup")) {
            return ((KeyStore.SecretKeyEntry)
                    ks.getEntry("mzou7_backup", null))
                    .getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(
                "mzou7_backup",
                KeyProperties.PURPOSE_ENCRYPT
                        | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                        KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return gen.generateKey();
    }

    private static String serialize(Activity a) {
        StringBuilder sb = new StringBuilder();
        for (String file : PREF_FILES) {
            SharedPreferences p = a.getSharedPreferences(
                    file, Activity.MODE_PRIVATE);
            for (Map.Entry<String, ?> e
                    : p.getAll().entrySet()) {
                Object val = e.getValue();
                if (val instanceof String
                        || val instanceof Boolean
                        || val instanceof Integer
                        || val instanceof Long
                        || val instanceof Float) {
                    sb.append(file).append("\t")
                            .append(e.getKey()).append("\t")
                            .append(val.getClass()
                                    .getSimpleName())
                            .append("\t")
                            .append(String.valueOf(val)
                                    .replace("\n", "\\n")
                                    .replace("\t", " "))
                            .append("\n");
                }
            }
        }
        return sb.toString();
    }

    private static File backup(Activity a) throws Exception {
        Cipher cipher = Cipher.getInstance(
                "AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, backupKey());
        byte[] iv = cipher.getIV();
        byte[] body = cipher.doFinal(serialize(a)
                .getBytes(StandardCharsets.UTF_8));
        File f = new File(ShareFileProvider.publishDir(a),
                "mzou7-backup.mzou7bak");
        FileOutputStream out = new FileOutputStream(f);
        out.write(iv.length);
        out.write(iv);
        out.write(body);
        out.close();
        return f;
    }

    private static int restore(Activity a) throws Exception {
        File f = new File(ShareFileProvider.publishDir(a),
                "mzou7-backup.mzou7bak");
        if (!f.exists()) return 0;
        byte[] all = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        int read = 0;
        while (read < all.length) {
            int n = in.read(all, read, all.length - read);
            if (n < 0) break;
            read += n;
        }
        in.close();
        int ivLen = all[0] & 0xff;
        byte[] iv = java.util.Arrays.copyOfRange(
                all, 1, 1 + ivLen);
        byte[] body = java.util.Arrays.copyOfRange(
                all, 1 + ivLen, all.length);
        Cipher cipher = Cipher.getInstance(
                "AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, backupKey(),
                new GCMParameterSpec(128, iv));
        String plain = new String(cipher.doFinal(body),
                StandardCharsets.UTF_8);
        int count = 0;
        for (String line : plain.split("\n")) {
            String[] parts = line.split("\t", 4);
            if (parts.length < 4) continue;
            SharedPreferences.Editor ed =
                    a.getSharedPreferences(parts[0],
                            Activity.MODE_PRIVATE).edit();
            String val = parts[3].replace("\\n", "\n");
            if ("Boolean".equals(parts[2])) {
                ed.putBoolean(parts[1],
                        Boolean.parseBoolean(val));
            } else if ("Integer".equals(parts[2])) {
                ed.putInt(parts[1],
                        Integer.parseInt(val));
            } else if ("Long".equals(parts[2])) {
                ed.putLong(parts[1], Long.parseLong(val));
            } else if ("Float".equals(parts[2])) {
                ed.putFloat(parts[1],
                        Float.parseFloat(val));
            } else {
                ed.putString(parts[1], val);
            }
            ed.apply();
            count++;
        }
        return count;
    }

    private static void share(Activity a, File f) {
        a.runOnUiThread(new Runnable() {
            @Override public void run() {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/octet-stream");
                send.putExtra(Intent.EXTRA_STREAM,
                        ShareFileProvider.uriFor(f));
                send.addFlags(Intent
                        .FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(send,
                        "احفظ النسخة الاحتياطية"));
            }
        });
    }
}
