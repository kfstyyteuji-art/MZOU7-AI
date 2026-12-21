package com.teuji.mzou7agent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/**
 * v9: opens the external destination the user chose (named by him,
 * or the free editor he explicitly asked to open) and carries the
 * task description with it: detailed prompt copied to the clipboard
 * with a clear notice, officially documented prefill only for
 * Lovable, app intent when installed, otherwise the official HTTPS
 * site. Installing an app is only ever offered; the Play page opens
 * on the user's own request, never a silent download.
 */
final class ExternalLauncher {

    static final class Result {
        boolean opened = false;
        boolean viaApp = false;
        boolean prefilled = false;
        boolean clipboardVerified = false;
        String messageAr = "";
        String prompt = "";
        String toolName = "";
    }

    static String clipboardNoteAr(boolean verified) {
        return verified
                ? "نسخت وصف مهمتك المفصّل بالحافظة وتحققت من النسخ"
                : "حاولت نسخ وصف مهمتك بالحافظة وما قدرت أتحقق "
                        + "من النسخ (أندرويد بيقيّد قراءة الحافظة "
                        + "بالخلفية)، فإذا اللصق ما اشتغل الوصف "
                        + "محفوظ بسجل مهامك الخارجية";
    }

    private ExternalLauncher() {}

    static boolean isInstalled(Context ctx, ToolCatalog.Tool tool) {
        if (tool == null || tool.androidPackage == null) return false;
        if (launchIntent(ctx, tool.androidPackage) != null) return true;
        for (String alt : tool.altPackages) {
            if (launchIntent(ctx, alt) != null) return true;
        }
        return false;
    }

    private static Intent launchIntent(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Copies and tries to verify by reading back. True only when
     * the clipboard really holds the prompt; false = tried, not
     * verified, and callers must word it that way.
     */
    static boolean copyPrompt(Context ctx, String prompt) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText(
                    "MZOU/7 — وصف المهمة", prompt));
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence text = clip.getItemAt(0).coerceToText(ctx);
                return text != null && prompt.equals(text.toString());
            }
        } catch (Exception ignored) {}
        return false;
    }

    /**
     * Opens the destination for a task. reasonAr explains the choice
     * for the explicit free-editor case; for a named tool it may be
     * empty. The task is recorded either way with its real state.
     */
    static Result launch(Context ctx, ToolCatalog.Tool tool,
                         String task, String reasonAr) {
        Result res = new Result();
        if (tool == null) {
            res.messageAr = "ما فهمت أي وجهة قصدت. سمّي التطبيق "
                    + "أو الموقع، أو قل نوعه مثل «تطبيق مونتاج».";
            return res;
        }
        res.toolName = tool.name;
        res.prompt = ExternalTools.promptFor(tool, task);
        res.clipboardVerified = copyPrompt(ctx, res.prompt);

        StringBuilder sb = new StringBuilder();
        if (reasonAr != null && !reasonAr.trim().isEmpty()) {
            sb.append(reasonAr.trim()).append("\n");
        }
        if (tool.platform == ToolCatalog.PLATFORM_DESKTOP) {
            sb.append("⚠️ ").append(tool.name)
                    .append(" ما إله محرر أندرويد؛ بيشتغل على "
                            + "كمبيوتر.\n");
        }
        if (tool.compatNote != null && !tool.compatNote.trim().isEmpty()) {
            sb.append("⚠️ تنبيه قبل ما تشتغل: ")
                    .append(tool.compatNote.trim()).append("\n");
        }

        // 1) Installed official app.
        Intent app = tool.androidPackage == null ? null
                : launchIntent(ctx, tool.androidPackage);
        if (app == null) {
            for (String alt : tool.altPackages) {
                app = launchIntent(ctx, alt);
                if (app != null) break;
            }
        }
        if (app != null) {
            try {
                app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(app);
                res.opened = true;
                res.viaApp = true;
                sb.append("🚀 طلبت فتح تطبيق ").append(tool.name)
                        .append(" على هاتفك (ما بقدر أتحقق إنه ظهر "
                                + "قدامك)، و")
                        .append(clipboardNoteAr(res.clipboardVerified))
                        .append(" — بلصقه هناك وبتابع معك.");
                finish(ctx, tool, task, res, sb);
                return res;
            } catch (Exception ignored) {}
        }

        // 2) Official site (documented prefill for Lovable only).
        String prefill = ExternalTools.prefillUrl(tool, res.prompt);
        String url = prefill != null ? prefill : tool.officialUrl;
        try {
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(web);
            res.opened = true;
            res.prefilled = prefill != null;
            sb.append("🌐 طلبت فتح ").append(tool.name)
                    .append(" بالمتصفح (").append(tool.officialUrl)
                    .append(") — ما بقدر أتحقق إنه ظهر قدامك");
            if (res.prefilled) {
                sb.append("، ووصف مهمتك مُعبّأ مسبقاً في حقل "
                        + "الإدخال، و")
                        .append(clipboardNoteAr(res.clipboardVerified));
            } else {
                sb.append("، و")
                        .append(clipboardNoteAr(res.clipboardVerified))
                        .append(" لألصقه هناك");
            }
            sb.append(".");
            if (tool.androidPackage != null
                    && tool.platform != ToolCatalog.PLATFORM_DESKTOP) {
                sb.append("\nالتطبيق مو مثبت عندك؛ إذا بدك ياه قل "
                        + "«نزّل ").append(tool.name)
                        .append("» وبفتحلك صفحته الرسمية على "
                                + "Google Play لتثبّته بنفسك.");
            }
        } catch (Exception e) {
            sb.append("⚠️ ما قدرت أطلب فتح ").append(tool.name)
                    .append(". تأكد من وجود متصفح وإنترنت. و")
                    .append(clipboardNoteAr(res.clipboardVerified))
                    .append("، والمهمة محفوظة.");
        }
        finish(ctx, tool, task, res, sb);
        return res;
    }

    private static void finish(Context ctx, ToolCatalog.Tool tool,
                               String task, Result res,
                               StringBuilder sb) {
        res.messageAr = sb.toString().trim();
        ExternalTasks.add(ctx, task, tool,
                res.opened ? (res.viaApp
                        ? "طُلب فتح التطبيق (الظهور غير متحقق منه)"
                        : "طُلب فتح الموقع الرسمي (الظهور غير متحقق منه)")
                        : "تعذّر طلب الفتح، الوصف محفوظ");
    }

    /**
     * Opens a non-catalog destination the user named: installed app
     * by package, or explicit public https URL.
     */
    static Result launchCustom(Context ctx, String label,
                               String packageName, String url,
                               String task) {
        Result res = new Result();
        res.toolName = label == null ? "" : label;
        res.prompt = ExternalTools.promptFor(res.toolName, task);
        res.clipboardVerified = copyPrompt(ctx, res.prompt);
        StringBuilder sb = new StringBuilder();
        if (packageName != null && !packageName.isEmpty()) {
            Intent app = launchIntent(ctx, packageName);
            if (app != null) {
                try {
                    app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(app);
                    res.opened = true;
                    res.viaApp = true;
                    sb.append("🚀 طلبت فتح تطبيق ").append(label)
                            .append(" (الوجهة اللي سمّيتها؛ الظهور "
                                    + "غير متحقق منه)، و")
                            .append(clipboardNoteAr(
                                    res.clipboardVerified))
                            .append(" — بلصقه هناك وبتابع معك.");
                } catch (Exception e) {
                    sb.append("⚠️ ما قدرت أطلب فتح ").append(label)
                            .append(": ").append(e.getMessage());
                }
            } else {
                sb.append("⚠️ التطبيق ").append(label)
                        .append(" مو قابل للتشغيل على هاتفك هلا.");
            }
        } else if (url != null && WebTools.isPublicHttpsUrl(url)) {
            try {
                Intent web = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(url));
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(web);
                res.opened = true;
                sb.append("🌐 طلبت فتح الرابط اللي عطيتني ياه (")
                        .append(url).append(") بالمتصفح — الظهور "
                                + "غير متحقق منه، و")
                        .append(clipboardNoteAr(res.clipboardVerified))
                        .append(" لألصقه هناك وبتابع معك.");
            } catch (Exception e) {
                sb.append("⚠️ ما قدرت أطلب فتح الرابط: ")
                        .append(e.getMessage());
            }
        } else {
            sb.append("⚠️ ما قدرت أفتح هالوجهة. سمّي تطبيقاً مثبتاً عندك "
                    + "أو الصق رابطه.");
        }
        res.messageAr = sb.toString().trim();
        ExternalTasks.addCustom(ctx, task, label,
                url == null ? "" : url,
                res.opened
                        ? "طُلب فتح الوجهة المسماة (الظهور غير متحقق منه)"
                        : "تعذّر طلب فتح الوجهة، الوصف محفوظ");
        return res;
    }

    /**
     * Ordinary open of a named tool (v11): no prompt copy, no task
     * record, no pending-task side effects.
     */
    static Result openOrdinary(Context ctx, ToolCatalog.Tool tool) {
        Result res = new Result();
        if (tool == null) {
            res.messageAr = "ما فهمت أي تطبيق قصدت.";
            return res;
        }
        res.toolName = tool.name;
        Intent app = tool.androidPackage == null ? null
                : launchIntent(ctx, tool.androidPackage);
        if (app == null) {
            for (String alt : tool.altPackages) {
                app = launchIntent(ctx, alt);
                if (app != null) break;
            }
        }
        try {
            if (app != null) {
                app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(app);
                res.opened = true;
                res.viaApp = true;
                res.messageAr = "🚀 طلبت فتح " + tool.name + ".";
            } else {
                Intent web = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(tool.officialUrl));
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(web);
                res.opened = true;
                res.messageAr = "🌐 طلبت فتح " + tool.name
                        + " بالمتصفح (" + tool.officialUrl + ").";
            }
        } catch (Exception e) {
            res.messageAr = "⚠️ ما قدرت أطلب فتح " + tool.name
                    + ". تأكد من وجود متصفح وإنترنت.";
        }
        return res;
    }

    /** Opens the official Play listing; install stays user's tap. */
    static String openPlayListing(Context ctx, ToolCatalog.Tool tool) {
        if (tool == null || tool.androidPackage == null) {
            return "⚠️ " + (tool == null ? "هالأداة" : tool.name)
                    + " ما إلها تطبيق أندرويد رسمي؛ بتشتغل من "
                    + "المتصفح: "
                    + (tool == null ? "" : tool.officialUrl);
        }
        String market = "market://details?id=" + tool.androidPackage;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(market));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "🛍 طلبت فتح صفحة " + tool.name + " الرسمية على "
                    + "Google Play. اضغط «تثبيت» بنفسك إذا بدك ياه؛ "
                    + "ما بنزّل شي دون ضغطتك.";
        } catch (Exception e) {
            try {
                Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://play.google.com/store/apps/details?id="
                                + tool.androidPackage));
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(web);
                return "🛍 طلبت فتح صفحة " + tool.name + " على Google "
                        + "Play بالمتصفح. التثبيت بضغطتك أنت.";
            } catch (Exception e2) {
                return "⚠️ ما قدرت أفتح Google Play. الحزمة "
                        + "الرسمية: " + tool.androidPackage;
            }
        }
    }
}
