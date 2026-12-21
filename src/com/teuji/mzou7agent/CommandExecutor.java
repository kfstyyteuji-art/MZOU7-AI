package com.teuji.mzou7agent;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Runs parsed dialect commands (see CommandParser) one step at a time
 * through the accessibility service, moving the seven visual cursors to
 * each tap point. Opening apps tries, in order: special intents
 * (camera/settings), the known catalogue's packages (incl. OEM variants),
 * then a scored fuzzy match against actually-installed launcher apps.
 * It never opens a different app as a silent fallback.
 */
public class CommandExecutor {

    public interface StatusListener {
        void onStatus(String message);
    }

    public interface SuggestionListener {
        void onSuggestions(List<String> suggestions);
    }

    /**
     * Synchronous confirmation for sensitive direct commands
     * (send/delete/pay/download…). Return true only when the user
     * explicitly approved this exact action. When no listener is
     * set, sensitive commands are refused with a clear message
     * instead of executing unconfirmed (v10 programmatic guard —
     * previously SEND/CLICK حذف here clicked with no confirmation).
     */
    public interface ConfirmListener {
        boolean confirm(String arabicDescription);
    }

    /** One installed launchable app (for the floating apps grid). */
    public static final class InstalledApp {
        public final String label;
        public final String packageName;
        public final String activityName;

        InstalledApp(String label, String packageName, String activityName) {
            this.label = label;
            this.packageName = packageName;
            this.activityName = activityName;
        }
    }

    private final Context context;
    private final CursorOverlay cursors;
    private final StatusListener listener;
    private SuggestionListener suggestionListener;
    private ConfirmListener confirmListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean cancelled = false;

    public CommandExecutor(Context context, CursorOverlay cursors,
                           StatusListener listener) {
        this.context = context.getApplicationContext();
        this.cursors = cursors;
        this.listener = listener;
    }

    public void setSuggestionListener(SuggestionListener l) {
        this.suggestionListener = l;
    }

    public void setConfirmListener(ConfirmListener l) {
        this.confirmListener = l;
    }

    /** True when a sensitive action may proceed. */
    private boolean confirmSensitive(String description) {
        if (confirmListener != null
                && confirmListener.confirm(description)) {
            return true;
        }
        status("✋ «" + description + "» خطوة حساسة وتحتاج تأكيدك، "
                + "فما نفّذتها. اطلبها عبر الوكيل ليطلب تأكيدك أولاً.");
        return false;
    }

    public void cancel() {
        cancelled = true;
        handler.removeCallbacksAndMessages(null);
        cursors.hide();
        status("⛔ تم إيقاف التنفيذ.");
    }

    private void status(String msg) {
        if (listener != null) listener.onStatus(msg);
    }

    private void suggest(List<String> suggestions) {
        if (suggestionListener != null && suggestions != null
                && !suggestions.isEmpty()) {
            suggestionListener.onSuggestions(suggestions);
        }
    }

    // ------------------------------------------------------------------
    // Chain execution
    // ------------------------------------------------------------------

    public void execute(String raw) {
        cancelled = false;
        List<String> steps = CommandParser.splitChain(raw);
        if (steps.isEmpty()) {
            status("اكتب أو قل مهمة أولاً. مثال: افتحلي الواتس ثم ابحث عن أحمد");
            suggest(CommandParser.defaultSuggestions());
            return;
        }
        cursors.showSearching();
        runStep(steps, 0);
    }

    private void runStep(final List<String> steps, final int index) {
        if (cancelled) return;
        if (index >= steps.size()) {
            status("✅ خلصت المهمة.");
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!cancelled) cursors.hide();
                }
            }, 550);
            return;
        }
        final Runnable next = new Runnable() {
            @Override public void run() {
                if (cancelled) return;
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        runStep(steps, index + 1);
                    }
                }, 450);
            }
        };
        executeOne(steps.get(index), next);
    }

    private void executeOne(String rawStep, final Runnable done) {
        CommandParser.Parsed p = CommandParser.parse(rawStep);
        if (!p.understood.isEmpty()) status("🧠 " + p.understood + "…");

        switch (p.type) {
            case BACK:
                if (!requireA11y(done)) return;
                if (!AgentAccessibilityService.get().goBack()) {
                    status("⚠️ ما قدرت أرجع. جرّب زر الرجوع بنفسك.");
                }
                done.run();
                return;
            case HOME:
                if (!requireA11y(done)) return;
                if (!AgentAccessibilityService.get().goHome()) {
                    status("⚠️ ما قدرت أروح للرئيسية.");
                }
                done.run();
                return;
            case RECENTS:
                if (!requireA11y(done)) return;
                if (!AgentAccessibilityService.get().goRecents()) {
                    status("⚠️ ما قدرت أفتح التطبيقات الحديثة.");
                }
                done.run();
                return;
            case SCROLL_DOWN:
            case SCROLL_UP:
                if (!requireA11y(done)) return;
                if (!AgentAccessibilityService.get()
                        .scrollScreen(p.type == CommandParser.Type.SCROLL_DOWN)) {
                    status("⚠️ ما قدرت أمرّر الشاشة.");
                }
                done.run();
                return;
            case SEND:
                if (!confirmSensitive("إرسال")) {
                    done.run();
                    return;
                }
                clickTarget(new String[]{"إرسال", "ارسال", "ابعث", "ابعت", "Send"},
                        "زر الإرسال", done);
                return;
            case OPEN_APP:
                openApp(p, done);
                return;
            case SEARCH:
                searchFor(p.arg, done);
                return;
            case TYPE:
                typeText(p.rawArg.isEmpty() ? p.arg : p.rawArg, done);
                return;
            case CLICK:
                if (p.arg.isEmpty()) {
                    status("اضغط على شو؟ مثال: اكبس على الرسائل");
                    done.run();
                    return;
                }
                if (AgentProtocol.isSensitiveText(p.arg)
                        && !confirmSensitive("الضغط على «" + p.arg + "»")) {
                    done.run();
                    return;
                }
                clickTarget(new String[]{p.arg}, "«" + p.arg + "»", done);
                return;
            default:
                status("🤔 ما فهمت: «" + rawStep.trim()
                        + "». اختر واحد من الاقتراحات أو جرّب: افتحلي الواتس / "
                        + "دوّر على قطط / اكبس على الرسائل / نزّل لتحت.");
                suggest(p.suggestions);
                done.run();
        }
    }

    private boolean requireA11y(Runnable done) {
        if (AgentAccessibilityService.isEnabled()) return true;
        status("⚠️ فعّل خدمة إمكانية الوصول «MZOU/7 AI Agent» من التطبيق أولاً، "
                + "حتى أقدر أنفّذ داخل التطبيقات.");
        done.run();
        return false;
    }

    // ------------------------------------------------------------------
    // Opening apps
    // ------------------------------------------------------------------

    private void openApp(CommandParser.Parsed p, final Runnable done) {
        String name = p.arg;
        if (name.isEmpty()) {
            status("افتح شو؟ مثال: افتحلي الواتس — أو اضغط زر «التطبيقات» "
                    + "واختر من القائمة.");
            suggest(CommandParser.defaultSuggestions());
            done.run();
            return;
        }

        // Special intents that work regardless of OEM package names.
        if (p.app != null && p.app.display.equals("الكاميرا")) {
            if (tryStart(new Intent(MediaStore.ACTION_IMAGE_CAPTURE))) {
                status("📷 فتحت الكاميرا.");
                done.run();
                return;
            }
        }
        if (p.app != null && p.app.display.equals("الإعدادات")) {
            if (tryStart(new Intent(Settings.ACTION_SETTINGS))) {
                status("⚙️ فتحت الإعدادات.");
                done.run();
                return;
            }
        }

        // Known catalogue: try every candidate package (OEM variants,
        // Lite/Business editions) until one is actually installed.
        if (p.app != null) {
            for (String pkg : p.app.packages) {
                if (launchPackage(pkg)) {
                    status("🚀 فتحت " + p.app.display + ".");
                    done.run();
                    return;
                }
            }
        }

        // Fuzzy match against installed launcher apps (Arabic-normalised).
        InstalledApp match = findInstalledApp(name, p.app);
        if (match != null && launchInstalled(match)) {
            status("🚀 فتحت " + match.label + ".");
            done.run();
            return;
        }

        String shown = p.app != null ? p.app.display : name;
        status("⚠️ ما لقيت «" + shown + "» مثبّت على الهاتف، فما فتحت شي غلط. "
                + "اضغط زر «📱 التطبيقات» باللوحة واختره من القائمة مباشرة.");
        List<String> s = new ArrayList<String>();
        s.add("افتح انستغرام");
        s.add("افتح واتساب");
        suggest(s);
        done.run();
    }

    private boolean tryStart(Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean launchPackage(String pkg) {
        Intent intent = context.getPackageManager()
                .getLaunchIntentForPackage(pkg);
        return intent != null && tryStart(intent);
    }

    public boolean launchInstalled(InstalledApp app) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.setComponent(new ComponentName(app.packageName, app.activityName));
        if (tryStart(intent)) return true;
        return launchPackage(app.packageName);
    }

    /** All launchable installed apps, sorted by label, excluding ourselves. */
    public List<InstalledApp> listInstalledApps() {
        PackageManager pm = context.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(query, 0);
        List<InstalledApp> apps = new ArrayList<InstalledApp>();
        List<String> seen = new ArrayList<String>();
        for (ResolveInfo info : infos) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(context.getPackageName()) || seen.contains(pkg)) {
                continue;
            }
            seen.add(pkg);
            String label = String.valueOf(info.loadLabel(pm)).trim();
            if (label.isEmpty()) label = pkg;
            apps.add(new InstalledApp(label, pkg, info.activityInfo.name));
        }
        Collections.sort(apps, new Comparator<InstalledApp>() {
            @Override public int compare(InstalledApp a, InstalledApp b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return apps;
    }

    /** Fuzzy-find an installed app by any spoken/written name (v3 agent). */
    public InstalledApp findByName(String name) {
        return findInstalledApp(name, null);
    }

    public Drawable appIcon(String packageName) {
        try {
            return context.getPackageManager().getApplicationIcon(packageName);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Scored fuzzy match: exact label > prefix > contains > token overlap,
     * comparing Arabic-normalised forms with/without «ال», plus the known
     * catalogue aliases and the package name for English queries.
     * Returns null unless one app clearly wins (never guesses a wrong app).
     */
    private InstalledApp findInstalledApp(String spoken,
                                          CommandParser.AppEntry known) {
        List<String> queries = new ArrayList<String>();
        String q = CommandParser.stripAl(CommandParser.normalize(spoken));
        if (!q.isEmpty()) queries.add(q);
        if (known != null) {
            for (String alias : known.aliases) {
                String a = CommandParser.stripAl(alias);
                if (!queries.contains(a)) queries.add(a);
            }
            queries.add(CommandParser.normalize(known.display));
        }
        if (queries.isEmpty()) return null;

        InstalledApp best = null;
        int bestScore = 0;
        int secondScore = 0;
        for (InstalledApp app : listInstalledApps()) {
            String label = CommandParser.normalize(app.label);
            String labelNoAl = CommandParser.stripAl(label);
            int score = 0;
            for (String query : queries) {
                if (query.length() < 2) continue;
                if (label.equals(query) || labelNoAl.equals(query)) {
                    score = Math.max(score, 100);
                } else if (labelNoAl.startsWith(query)
                        || query.startsWith(labelNoAl)) {
                    score = Math.max(score, 80);
                } else if (labelNoAl.contains(query)
                        || query.contains(labelNoAl)) {
                    score = Math.max(score, 65);
                } else if (app.packageName.toLowerCase().contains(query)) {
                    score = Math.max(score, 55);
                } else {
                    // Token overlap, e.g. "تيك توك" vs label "TikTok Lite"
                    // won't match, but "خرائط جوجل" vs "خرائط" will via above.
                    for (String token : query.split(" ")) {
                        if (token.length() >= 3 && labelNoAl.contains(token)) {
                            score = Math.max(score, 50);
                        }
                    }
                }
            }
            if (score > bestScore) {
                secondScore = bestScore;
                bestScore = score;
                best = app;
            } else if (score > secondScore) {
                secondScore = score;
            }
        }
        // Require a clear winner.
        if (best != null && bestScore >= 55
                && (bestScore >= 80 || bestScore > secondScore)) {
            return best;
        }
        // v20 installed-first synonyms: «لعبة شاحنات» matches an
        // installed "Truck Simulator" by category, not the store.
        java.util.List<String[]> pairs =
                new java.util.ArrayList<String[]>();
        for (InstalledApp app : listInstalledApps()) {
            pairs.add(new String[]{app.label, app.packageName});
        }
        java.util.List<InstalledFirst.Match> matches =
                InstalledFirst.rank(pairs, spoken);
        if (!matches.isEmpty()) {
            for (InstalledApp app : listInstalledApps()) {
                if (app.packageName.equals(matches.get(0).pkg)) {
                    return app;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Click / search / type (unchanged mechanics, dialect-aware matching)
    // ------------------------------------------------------------------

    private void clickTarget(final String[] candidates, final String label,
                             final Runnable done) {
        if (!requireA11y(done)) return;
        final AgentAccessibilityService a11y = AgentAccessibilityService.get();
        AccessibilityNodeInfo node = null;
        String found = null;
        for (String c : candidates) {
            node = a11y.findNodeByTextOrDesc(c);
            if (node != null) {
                found = c;
                break;
            }
        }
        if (node == null) {
            status("🔍 ما لقيت " + label + " على الشاشة الحالية. "
                    + "جرّب تمرّر أو تفتح الشاشة الصحيحة أولاً.");
            done.run();
            return;
        }
        final String target = found;
        Point p = a11y.centerOf(node);
        status("🎯 الأسهم السبعة تجمّعت عند " + label + "...");
        cursors.gatherAt(p.x, p.y, new Runnable() {
            @Override public void run() {
                if (cancelled) return;
                AgentAccessibilityService s = AgentAccessibilityService.get();
                boolean ok = s != null && s.clickByText(target);
                status(ok ? "👆 ضغطت على " + label + "."
                        : "⚠️ ما قدرت أضغط على " + label + ".");
                done.run();
            }
        });
    }

    private void searchFor(final String query, final Runnable done) {
        if (!requireA11y(done)) return;
        if (AgentAccessibilityService.get().isPasswordFieldFocused()) {
            status("🔒 في حقل كلمة مرور مركّز، ما بكتب فيه. كمّله بنفسك.");
            done.run();
            return;
        }
        if (query.isEmpty()) {
            status("دوّر على شو؟ مثال: ابحث عن قطط");
            done.run();
            return;
        }
        final AgentAccessibilityService a11y = AgentAccessibilityService.get();
        AccessibilityNodeInfo field = a11y.findEditable(true);
        if (field == null) {
            AccessibilityNodeInfo searchBtn = a11y.findNodeByTextOrDesc("بحث");
            if (searchBtn == null) searchBtn = a11y.findNodeByTextOrDesc("Search");
            if (searchBtn != null) {
                Point p = a11y.centerOf(searchBtn);
                status("🔍 بفتح البحث...");
                cursors.gatherAt(p.x, p.y, new Runnable() {
                    @Override public void run() {
                        if (cancelled) return;
                        AgentAccessibilityService s = AgentAccessibilityService.get();
                        if (s != null) {
                            if (!s.clickByText("بحث")) s.clickByText("Search");
                        }
                        handler.postDelayed(new Runnable() {
                            @Override public void run() {
                                if (!cancelled) typeIntoSearch(query, done);
                            }
                        }, 550);
                    }
                });
                return;
            }
            status("🔍 ما لقيت حقل بحث على الشاشة الحالية.");
            done.run();
            return;
        }
        Point p = a11y.centerOf(field);
        status("🔍 بكتب بالبحث: «" + query + "»...");
        cursors.gatherAt(p.x, p.y, new Runnable() {
            @Override public void run() {
                if (!cancelled) typeIntoSearch(query, done);
            }
        });
    }

    private void typeIntoSearch(final String query, final Runnable done) {
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        if (a11y == null) {
            done.run();
            return;
        }
        AccessibilityNodeInfo field = a11y.findEditable(true);
        boolean ok = false;
        if (field != null) {
            a11y.clickNode(field);
            ok = a11y.setText(field, query);
        }
        if (!ok) ok = a11y.setTextOnFocusedOrEditable(query);
        status(ok ? "⌨️ كتبت «" + query + "» في البحث."
                : "⚠️ ما قدرت أكتب في حقل البحث.");
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (cancelled) return;
                AgentAccessibilityService s = AgentAccessibilityService.get();
                if (s != null) {
                    AccessibilityNodeInfo btn = s.findNodeByTextOrDesc("بحث");
                    if (btn == null) btn = s.findNodeByTextOrDesc("Search");
                    if (btn != null && !btn.isEditable() && btn.isClickable()) {
                        s.clickNode(btn);
                        status("🔍 نفّذت البحث عن «" + query + "».");
                    }
                }
                done.run();
            }
        }, 450);
    }

    private void typeText(final String text, final Runnable done) {
        if (!requireA11y(done)) return;
        if (AgentAccessibilityService.get().isPasswordFieldFocused()) {
            status("🔒 في حقل كلمة مرور مركّز، ما بكتب فيه. كمّله بنفسك.");
            done.run();
            return;
        }
        if (text.isEmpty()) {
            status("اكتب شو؟ مثال: اكتب مرحبا كيفك");
            done.run();
            return;
        }
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        AccessibilityNodeInfo field = a11y.findEditable(false);
        if (field == null) {
            status("⌨️ ما في حقل كتابة على الشاشة. اكبس على حقل أولاً ثم قل: اكتب ...");
            done.run();
            return;
        }
        Point p = a11y.centerOf(field);
        status("⌨️ بكتب: «" + text + "»...");
        cursors.gatherAt(p.x, p.y, new Runnable() {
            @Override public void run() {
                if (cancelled) return;
                AgentAccessibilityService s = AgentAccessibilityService.get();
                boolean ok = s != null && s.setTextOnFocusedOrEditable(text);
                status(ok ? "⌨️ كتبت النص." : "⚠️ ما قدرت أكتب في الحقل.");
                done.run();
            }
        });
    }
}
