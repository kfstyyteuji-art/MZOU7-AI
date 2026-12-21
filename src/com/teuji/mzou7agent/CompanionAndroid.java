package com.teuji.mzou7agent;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * v30 Android side of CompanionLogic: real installed-editor
 * discovery, on-phone preview of HTML projects, project
 * export/share, and generating + sharing the PC companion
 * file. Natural speech only; no buttons anywhere.
 */
final class CompanionAndroid {

    private CompanionAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    static final String PREFS = "mzou7_companion";
    static final String KEY_LAST_PROJECT = "last_project";

    static void rememberProject(Activity a, File f) {
        a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
                .edit().putString(KEY_LAST_PROJECT,
                        f.getAbsolutePath()).apply();
    }

    private static File lastProject(Activity a) {
        String p = a.getSharedPreferences(PREFS,
                Activity.MODE_PRIVATE)
                .getString(KEY_LAST_PROJECT, "");
        if (p != null && !p.isEmpty()) {
            File f = new File(p);
            if (f.exists()) return f;
        }
        File dir = ShareFileProvider.publishDir(a);
        File[] files = dir.listFiles();
        File newest = null;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && (newest == null
                        || f.lastModified()
                                > newest.lastModified())) {
                    newest = f;
                }
            }
        }
        return newest;
    }

    static boolean handle(final Activity activity,
                          final String task,
                          final Callback cb) {
        final CompanionLogic.Action action =
                CompanionLogic.detect(task);
        if (action == CompanionLogic.Action.NONE) return false;
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    execute(activity, action, cb);
                } catch (Exception e) {
                    cb.onReply("ما قدرت أنفّذ: "
                            + e.getMessage(), true);
                }
            }
        });
        return true;
    }

    private static void execute(Activity a,
                            CompanionLogic.Action action,
                            Callback cb) throws Exception {
        switch (action) {
            case PC_COMPANION: {
                File dir = ShareFileProvider.publishDir(a);
                File f = new File(dir, "MZOU7-PC.html");
                FileOutputStream out = new FileOutputStream(f);
                out.write(CompanionLogic.companionHtml()
                        .getBytes(StandardCharsets.UTF_8));
                out.close();
                share(a, f, "text/html",
                        "نسخة الكمبيوتر المرافقة");
                cb.onReply(CompanionLogic.pcReplyAr(
                        f.getName()), false);
                return;
            }
            case OPEN_EDITOR: {
                File project = lastProject(a);
                if (project == null) {
                    cb.onReply(CompanionLogic.noProjectAr(),
                            true);
                    return;
                }
                String[] editor = installedEditor(a);
                if (editor == null) {
                    cb.onReply(CompanionLogic.noEditorAr(),
                            true);
                    Intent play = new Intent(
                            Intent.ACTION_VIEW, Uri.parse(
                            "https://play.google.com/store/apps/details?id=com.foxdebug.acodefree"));
                    a.startActivity(play);
                    return;
                }
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setPackage(editor[0]);
                view.setDataAndType(
                        ShareFileProvider.uriFor(project),
                        "text/plain");
                view.addFlags(Intent
                        .FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(view);
                cb.onReply("فتحت " + project.getName()
                        + " بمحرر " + editor[1]
                        + " المثبّت على هاتفك. عدّل واحفظ "
                        + "منه، وقولّي «عاين المشروع» لتشوفه "
                        + "شغال.", false);
                return;
            }
            case PREVIEW: {
                File project = lastProject(a);
                if (project == null) {
                    cb.onReply(CompanionLogic.noProjectAr(),
                            true);
                    return;
                }
                if (!CompanionLogic.previewable(
                        project.getName())) {
                    cb.onReply("هالمشروع ("
                            + project.getName() + ") مش "
                            + "HTML، فما بيشتغل مباشرة على "
                            + "الهاتف. بقدر أفتحه بمحرر مثبّت "
                            + "أو أصدّره لكمبيوترك. اللي "
                            + "بيتعاين هون: مواقع وألعاب "
                            + "HTML5.", true);
                    return;
                }
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(
                        ShareFileProvider.uriFor(project),
                        "text/html");
                view.addFlags(Intent
                        .FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(view,
                        "عاين المشروع"));
                cb.onReply("فتحت معاينة " + project.getName()
                        + " على هاتفك. إذا ما ظهر متصفح "
                        + "بالقائمة، صدّر المشروع وافتحه "
                        + "بمتصفحك.", false);
                return;
            }
            case EXPORT: {
                File project = lastProject(a);
                if (project == null) {
                    cb.onReply(CompanionLogic.noProjectAr(),
                            true);
                    return;
                }
                share(a, project, "application/octet-stream",
                        "تصدير المشروع");
                cb.onReply("جهزت تصدير " + project.getName()
                        + " (" + project.length() + " بايت). "
                        + "اختر وين تبعته من القائمة.", false);
                return;
            }
            default:
                return;
        }
    }

    private static void share(Activity a, File f, String mime,
                              String title) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM,
                ShareFileProvider.uriFor(f));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(Intent.createChooser(send, title));
    }

    private static String[] installedEditor(Activity a) {
        PackageManager pm = a.getPackageManager();
        for (String[] e : CompanionLogic.EDITORS) {
            try {
                pm.getPackageInfo(e[0], 0);
                return e;
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
