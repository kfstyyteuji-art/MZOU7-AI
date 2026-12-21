package com.teuji.mzou7agent;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * v30 programming delivery: template scaffold + model code +
 * self-check + automatic repair rounds + saved working file.
 * Invoked by natural speech only; no buttons. Every delivery
 * records a learning lesson so the brain improves over time.
 */
final class CodeCraftAndroid {

    private CodeCraftAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    static boolean handle(final Activity activity,
                          final String task,
                          final Callback cb) {
        final CodeCraft.Kind kind = CodeCraft.detect(task);
        if (kind == CodeCraft.Kind.NONE) return false;
        // Respect explicit destination constraints: manual /
        // not-AI / named platform stays with the external
        // tool flow the user chose.
        DestinationConstraints.Constraints c =
                DestinationConstraints.parse(task);
        if (c.manual || c.noAi) return false;
        // A positively named platform is the user's chosen
        // destination; never hijack it into local code.
        String nt = " " + CommandParser.normalize(task) + " ";
        String[] named = {"replit", "ريبلت", "lovable",
                "base44", "bolt", "flutterflow", "github",
                "جيت هب"};
        for (String n : named) {
            if (nt.contains(n) && !c.excludedIds.contains(n)) {
                return false;
            }
        }
        new Thread(new Runnable() {
            @Override public void run() {
                deliver(activity, task, kind, cb);
            }
        }, "mzou7-codecraft").start();
        return true;
    }

    private static void deliver(Activity activity, String task,
                                CodeCraft.Kind kind,
                                Callback cb) {
        String template = CodeCraft.template(kind, "MZOU/7");
        String code = "";
        String source = "";
        // Pure template ask: deliver the tested template.
        String t = CommandParser.normalize(task);
        boolean templateOnly = t.contains("قالب")
                && !t.contains("عدل") && !t.contains("غيّر")
                && !t.contains("غير");
        if (templateOnly && !template.isEmpty()) {
            code = template;
            source = "قالب مجرّب جاهز";
        } else {
            String system = CodeCraft.systemPrompt(kind);
            String user = task
                    + (template.isEmpty() ? ""
                            : "\n\nابدأ من هالقالب المجرّب وعدّله "
                                    + "حسب الطلب، وحافظ على بنيته "
                                    + "الشغالة:\n```\n" + template
                                    + "\n```");
            ModelAi.Result r = ModelAi.generate(activity,
                    system, user, null);
            code = CodeCraft.extractCode(r.text);
            source = "كود مولّد ومراجَع";
            // Automatic repair loop: check, fix, re-check.
            for (int round = 0; round < 2; round++) {
                CodeCraft.Check check =
                        CodeCraft.check(kind, code);
                if (check.ok()) break;
                ModelAi.Result fixed = ModelAi.generate(
                        activity, CodeCraft.systemPrompt(kind),
                        CodeCraft.repairPrompt(code, check),
                        null);
                String repaired =
                        CodeCraft.extractCode(fixed.text);
                if (repaired.isEmpty()) break;
                code = repaired;
                source = "كود مولّد، فُحص وأُصلح تلقائياً "
                        + (round + 1) + " مرة";
            }
            // Last resort: tested template beats broken code.
            if (!CodeCraft.check(kind, code).ok()
                    && !template.isEmpty()) {
                code = template;
                source = "رجعت للقالب المجرّب لأن المولّد "
                        + "ما مرّ بالفحص";
            }
        }
        CodeCraft.Check finalCheck = CodeCraft.check(kind, code);
        if (!finalCheck.ok()) {
            cb.onReply("ما سلّمت الكود لأنه ما مرّ "
                    + "بالفحص الذاتي: "
                    + finalCheck.describeAr()
                    + ". جرّب تصف المشروع أوضح وبعيد المحاولة.",
                    true);
            return;
        }
        try {
            File dir = ShareFileProvider.publishDir(activity);
            File file = new File(dir,
                    CodeCraft.fileNameFor(kind));
            FileOutputStream out = new FileOutputStream(file);
            out.write(code.getBytes(StandardCharsets.UTF_8));
            out.close();
            // Learn from every delivery.
            LearningStore.recordKnowledge(activity,
                    "برمجة " + kind.name(),
                    "سلّمت " + source + " لطلب: " + task
                            + " ومرّ بالفحص الذاتي.", "codecraft");
            CompanionAndroid.rememberProject(activity, file);
            final File saved = file;
            activity.runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        Uri uri = ShareFileProvider.uriFor(saved);
                        Intent view = new Intent(
                                Intent.ACTION_VIEW);
                        view.setDataAndType(uri,
                                saved.getName().endsWith(".html")
                                        ? "text/html"
                                        : "text/plain");
                        view.addFlags(Intent
                                .FLAG_GRANT_READ_URI_PERMISSION);
                        activity.startActivity(Intent
                                .createChooser(view,
                                        "افتح المشروع"));
                    } catch (Exception ignored) {
                    }
                }
            });
            cb.onReply("خلصت. " + source + ". "
                    + finalCheck.describeAr() + ". الملف: "
                    + file.getName() + " (" + code.length()
                    + " حرف). " + CodeCraft.runGuideAr(kind)
                    + " بتقدر تقولّي: «عاين المشروع» أو "
                    + "«افتح المشروع بمحرر» أو «صدّر "
                    + "المشروع»."
                    + "\n\n```\n" + code + "\n```", false);
        } catch (Exception e) {
            cb.onReply("الكود مرّ بالفحص بس ما قدرت أحفظ "
                    + "الملف: " + e.getMessage(), true);
        }
    }
}
