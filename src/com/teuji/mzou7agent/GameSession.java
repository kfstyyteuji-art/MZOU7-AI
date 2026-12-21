package com.teuji.mzou7agent;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/**
 * v12 lawful game-play session. Plays single-player / offline /
 * training games the user is looking at, under his supervision:
 *
 *  - Researches the game on the web (sources kept in the skill),
 *    classifies its genre, and keeps a persistent skill profile.
 *  - Fast local loop: small on-device frame analysis (motion /
 *    centroid) + genre heuristics decide each action; no model call
 *    per frame. Multi-touch accessibility gestures (joystick hold
 *    + button tap) execute with short durations.
 *  - Arrows hide; GameHud indicators show the current action.
 *  - If the user leaves the game, gestures stop immediately, state
 *    is saved, and play resumes when the game returns to the
 *    foreground or on "كمّل اللعب". Android pauses background
 *    games, so hidden background play is never claimed.
 *  - Competitive online play and cheats (rays/wallhack/aimbot) are
 *    refused before any gesture. Ads/purchases are never tapped.
 *  - Instant stop by command, voice, bubble, or HUD stop dot.
 *    Session time limit applies.
 */
final class GameSession {

    interface Listener {
        void onLog(String line);
        void onState(GameEngine.SessionState state, String detailAr);
        void onFinished(String summaryAr);
    }

    static final long DEFAULT_LIMIT_MS = 10 * 60 * 1000L;
    private static final long TICK_MS = 420;
    private static final long AWAY_POLL_MS = 800;

    private final Context context;
    private final Listener listener;
    private final GameHud hud;
    private final CursorOverlay cursors;

    private volatile boolean running = false;
    private volatile boolean stopRequested = false;
    private volatile GameEngine.SessionState state =
            GameEngine.SessionState.STOPPED;
    private Thread thread;
    private String pkg = "";
    private String label = "";
    private GameEngine.Genre genre = GameEngine.Genre.UNKNOWN;
    private GameEngine.Skill skill;

    GameSession(Context context, CursorOverlay cursors,
                Listener listener) {
        this.context = context.getApplicationContext();
        this.cursors = cursors;
        this.listener = listener;
        this.hud = new GameHud(context, new GameHud.StopListener() {
            @Override public void onStopTapped() {
                stop("أوقفت اللعب من نقطة الإيقاف بالمؤشرات.");
            }
        });
    }

    boolean isRunning() {
        return running;
    }

    GameEngine.SessionState state() {
        return state;
    }

    String packageName() {
        return pkg;
    }

    String label() {
        return label;
    }

    /**
     * Starts (or resumes) play on the given foreground game.
     * Returns an Arabic refusal/explanation, or null when started.
     */
    String start(String gamePkg, String gameLabel) {
        if (running) {
            return "🎮 جلسة اللعب شغالة أصلاً على «" + label
                    + "». قل «وقف اللعب» للإيقاف.";
        }
        if (gamePkg == null || gamePkg.trim().isEmpty()) {
            return "🎮 ما شفت لعبة بالمقدمة. افتح اللعبة الفردية "
                    + "اللي بدك ألعبها وقل «العب بدالي» وأنت جواتها.";
        }
        pkg = gamePkg.trim();
        label = gameLabel == null || gameLabel.trim().isEmpty()
                ? appLabel(pkg) : gameLabel.trim();
        genre = GameEngine.classify(pkg, label);
        // v25: every game is linkable and playable like the
        // user himself in casual/normal modes, online or
        // offline, supervised and present, with no hack,
        // wallhack or aimbot. Ranked/competitive asks are
        // refused before start (FloatingService).
        boolean onlineTitle =
                genre == GameEngine.Genre.COMPETITIVE_ONLINE;
        if (AgentAccessibilityService.get() == null) {
            return "🎮 اللعب يحتاج إذن إمكانية الوصول مفعّلاً "
                    + "(منه بلمس الشاشة وبشوف اللعبة). فعّله من ⚙️ "
                    + "ثم ارجع للعبة وقل «العب بدالي».";
        }
        skill = GameStore.loadSkill(context, pkg);
        if (skill == null) {
            skill = new GameEngine.Skill();
            skill.pkg = pkg;
            skill.label = label;
            skill.genre = genre;
        }
        skill.sessions++;
        GameStore.saveSkill(context, skill);
        running = true;
        stopRequested = false;
        if (onlineTitle && listener != null) {
            listener.onLog("⚠ " + GameEngine
                    .automationWarningAr());
        }
        setState(GameEngine.SessionState.PLAYING,
                "🎮 سهم اللعب يقود المهمة — بلعب «" + label
                        + "» (" + genreAr(genre)
                        + ") بمؤشرات بدل الأسهم. قل «وقف اللعب» "
                        + "أو اضغط نقطة الإيقاف الحمراء بأي لحظة.");
        if (cursors != null) {
            cursors.setLeadRole(CursorOverlay.Role.GAME);
            cursors.setGameMode(true);
        }
        hud.show();
        thread = new Thread(new Runnable() {
            @Override public void run() {
                loop();
            }
        }, "mzou7-game");
        thread.setDaemon(true);
        thread.start();
        return null;
    }

    void stop(String reasonAr) {
        if (!running) return;
        stopRequested = true;
        // loop() performs teardown + summary.
        if (reasonAr != null && !reasonAr.isEmpty()) {
            listener.onLog("⏹ " + reasonAr);
        }
    }

    void destroy() {
        stopRequested = true;
        hud.destroy();
        if (cursors != null) cursors.setGameMode(false);
    }

    // ------------------------------------------------------------------

    private void setState(GameEngine.SessionState s, String detail) {
        state = s;
        GameStore.saveSessionState(context, pkg, label, s);
        listener.onState(s, detail);
    }

    private void loop() {
        long startedAt = System.currentTimeMillis();
        int tick = 0;
        int actions = 0;
        int[] prevPixels = null;
        int prevW = 0;
        int prevH = 0;
        boolean awayNotified = false;
        boolean adNotified = false;
        try {
            researchIfNeeded();
            while (!stopRequested) {
                if (System.currentTimeMillis() - startedAt
                        > DEFAULT_LIMIT_MS) {
                    listener.onLog("⏰ خلص حد جلسة اللعب (10 دقائق). "
                            + "قل «كمّل اللعب» لجلسة جديدة.");
                    break;
                }
                AgentAccessibilityService svc =
                        AgentAccessibilityService.get();
                if (svc == null) {
                    listener.onLog("⚠️ وقف اللعب: إذن إمكانية الوصول "
                            + "انطفى أثناء الجلسة.");
                    break;
                }
                String fg = svc.currentPackage();
                boolean gameForeground = pkg.equals(fg);
                GameEngine.SessionState now =
                        GameEngine.sessionStateAfterForeground(
                                gameForeground, true);
                if (now == GameEngine.SessionState.PAUSED_AWAY) {
                    if (state != GameEngine.SessionState.PAUSED_AWAY) {
                        setState(now, "⏸ طلعت من «" + label
                                + "» فوقف اللمس فوراً وحفظت الحالة. "
                                + "أندرويد بيوقف اللعبة بالخلفية فما "
                                + "في لعب خفي؛ ارجع للعبة وبكمل "
                                + "لحالي، أو قل «كمّل اللعب».");
                        hud.hide();
                        awayNotified = true;
                    }
                    sleep(AWAY_POLL_MS);
                    continue;
                }
                if (state == GameEngine.SessionState.PAUSED_AWAY) {
                    setState(GameEngine.SessionState.PLAYING,
                            "▶️ رجعت للعبة، بكمّل اللعب من وين وقفنا.");
                    hud.show();
                    prevPixels = null;
                }
                awayNotified = false;

                // Never tap ads / purchases / deletes inside a game.
                if (screenHasDanger(svc)) {
                    GameEngine.Action wait = new GameEngine.Action();
                    wait.labelAr = "أنتظر — شاشة إعلان/شراء";
                    wait.gesture = GameEngine.Gesture.WAIT;
                    wait.x1 = 0.5f;
                    wait.y1 = 0.5f;
                    wait.x2 = 0.5f;
                    wait.y2 = 0.5f;
                    wait.confidence = 0.9;
                    hud.update(wait, label);
                    if (!adNotified) {
                        listener.onLog("🛑 شفت شاشة إعلان أو شراء "
                                + "داخل اللعبة، فما لمست شي. سكّرها "
                                + "بإيدك وبكمل بعدها.");
                        adNotified = true;
                    }
                    sleep(900);
                    continue;
                }
                adNotified = false;

                // Fast local frame analysis; screenshot rate limits
                // mean some ticks decide from genre heuristics alone.
                GameEngine.FrameStats fs = null;
                Bitmap frame = svc.takeScreenshotBitmapSmall(120);
                if (frame != null) {
                    int w = frame.getWidth();
                    int h = frame.getHeight();
                    int[] pixels = new int[w * h];
                    frame.getPixels(pixels, 0, w, 0, 0, w, h);
                    frame.recycle();
                    if (prevPixels != null && prevW == w && prevH == h) {
                        fs = GameEngine.frameStats(prevPixels, pixels, w, h);
                    }
                    prevPixels = pixels;
                    prevW = w;
                    prevH = h;
                }
                boolean landscape = context.getResources()
                        .getDisplayMetrics().widthPixels
                        > context.getResources()
                                .getDisplayMetrics().heightPixels;
                GameEngine.Action action =
                        GameEngine.decide(genre, fs, tick, landscape);
                hud.update(action, label);
                if (execute(svc, action)) {
                    actions++;
                    skill.actions++;
                    if (actions % 20 == 0) {
                        GameStore.saveSkill(context, skill);
                    }
                }
                tick++;
                sleep(TICK_MS);
            }
        } catch (Exception e) {
            listener.onLog("⚠️ وقف اللعب بسبب خطأ داخلي: "
                    + e.getClass().getSimpleName());
        } finally {
            running = false;
            hud.hide();
            if (cursors != null) cursors.setGameMode(false);
            if (skill != null) {
                skill.notes = appendNote(skill.notes,
                        "جلسة: " + actions + " فعل، "
                                + ((System.currentTimeMillis() - startedAt)
                                        / 1000) + " ثانية");
                GameStore.saveSkill(context, skill);
            }
            setState(GameEngine.SessionState.STOPPED, null);
            listener.onFinished("🎮 انتهت جلسة «" + label + "»: "
                    + actions + " فعل لعب، ومهارتها محفوظة. قل "
                    + "«شو مهاراتك بالألعاب» لعرضها.");
        }
    }

    private boolean execute(AgentAccessibilityService svc,
                            GameEngine.Action a) {
        int w = context.getResources().getDisplayMetrics().widthPixels;
        int h = context.getResources().getDisplayMetrics().heightPixels;
        int x1 = clampPx(a.x1, w);
        int y1 = clampPx(a.y1, h);
        int x2 = clampPx(a.x2, w);
        int y2 = clampPx(a.y2, h);
        switch (a.gesture) {
            case WAIT:
                return false;
            case TAP:
                return svc.tapAt(x1, y1);
            case DOUBLE_TAP: {
                boolean first = svc.tapAt(x1, y1);
                sleep(110);
                return svc.tapAt(x1, y1) || first;
            }
            case SWIPE:
                return svc.swipe(x1, y1, x2, y2,
                        a.holdMs > 0 ? a.holdMs : 220);
            case HOLD_TAP:
            case JOYSTICK_TAP: {
                // Finger 1 holds/drags the stick, finger 2 taps.
                List<AgentAccessibilityService.StrokeSpec> strokes =
                        new ArrayList<AgentAccessibilityService.StrokeSpec>();
                long hold = a.holdMs > 0 ? a.holdMs : 520;
                strokes.add(new AgentAccessibilityService.StrokeSpec(
                        new int[]{x1, x2}, new int[]{y1, y2}, 0, hold));
                strokes.add(new AgentAccessibilityService.StrokeSpec(
                        new int[]{x2}, new int[]{y2}, 130, 90));
                return svc.multiTouchGesture(strokes);
            }
            default:
                return false;
        }
    }

    private boolean screenHasDanger(AgentAccessibilityService svc) {
        try {
            for (ScreenDigest.Element e : svc.snapshotElements()) {
                String t = CommandParser.normalize(
                        (e.text == null ? "" : e.text) + " "
                                + (e.desc == null ? "" : e.desc));
                if (t.contains("اشتري") || t.contains("شراء")
                        || t.contains("buy now")
                        || t.contains("إعلان") || t.contains("اعلان")
                        || t.contains("advertisement")
                        || t.contains("احذف الحساب")) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Web research into how the game plays, saved into the skill
     * with sources. Failure is logged honestly; play continues with
     * genre heuristics.
     */
    private void researchIfNeeded() {
        if (skill == null) return;
        boolean fresh = skill.controls != null
                && !skill.controls.trim().isEmpty()
                && System.currentTimeMillis() - skill.updatedAt
                        < 7L * 24 * 3600 * 1000;
        if (fresh) {
            listener.onLog("🎮 عندي مهارة محفوظة لـ«" + label
                    + "» وبستخدمها.");
            return;
        }
        listener.onLog("🔎 ببحث عن «" + label
                + "» وكيف بتنلعب وضوابطها قبل ما ألعب…");
        try {
            List<WebTools.Result> results = WebTools.search(
                    label + " game how to play controls tips", 5);
            StringBuilder controls = new StringBuilder();
            StringBuilder sources = new StringBuilder();
            for (WebTools.Result r : results) {
                if (r.snippet != null && !r.snippet.trim().isEmpty()
                        && controls.length() < 700) {
                    controls.append("• ").append(r.title).append(": ")
                            .append(r.snippet.trim()).append("\n");
                }
                sources.append(r.source).append(" ").append(r.url)
                        .append("\n");
            }
            if (controls.length() > 0) {
                skill.controls = controls.toString().trim();
            }
            skill.goal = defaultGoal(genre);
            skill.strategy = defaultStrategy(genre);
            skill.notes = appendNote(skill.notes,
                    "مصادر البحث:\n" + sources.toString().trim());
            GameStore.saveSkill(context, skill);
            listener.onLog("🎮 حفظت مهارة «" + label + "» ("
                    + genreAr(genre) + ") من البحث بمصادرها، "
                    + "وبلعب على أساسها.");
        } catch (Exception e) {
            listener.onLog("⚠️ ما قدرت أبحث عن اللعبة هلا ("
                    + e.getMessage() + ")، فبلعب بفهمي لنوعها "
                    + "(" + genreAr(genre) + ") وبحفظ ما أتعلمه "
                    + "من الجلسة.");
            if (skill.goal == null || skill.goal.isEmpty()) {
                skill.goal = defaultGoal(genre);
            }
            if (skill.strategy == null || skill.strategy.isEmpty()) {
                skill.strategy = defaultStrategy(genre);
            }
            GameStore.saveSkill(context, skill);
        }
    }

    /** Research + save without playing (GAME_INFO / SAVE_SKILL). */
    String researchOnly(String gamePkg, String gameLabel) {
        pkg = gamePkg == null ? "" : gamePkg.trim();
        label = gameLabel == null || gameLabel.trim().isEmpty()
                ? appLabel(pkg) : gameLabel.trim();
        genre = GameEngine.classify(pkg, label);
        skill = GameStore.loadSkill(context, pkg);
        if (skill == null) {
            skill = new GameEngine.Skill();
            skill.pkg = pkg;
            skill.label = label;
            skill.genre = genre;
        }
        // Force refresh on explicit ask.
        skill.updatedAt = 0;
        skill.controls = "";
        researchIfNeeded();
        return "🎮 «" + label + "» — نوعها " + genreAr(genre) + ".\n"
                + skill.summaryAr()
                + (genre == GameEngine.Genre.COMPETITIVE_ONLINE
                        ? "\nهاي تنافسية أونلاين: بساعدك بالإعدادات "
                                + "والتدريب وتحليل الظاهر، وما بلعبها "
                                + "بدالك ولا بستخدم أشعة."
                        : "\nقل «العب بدالي» وأنت جواتها وبلعبها "
                                + "بمؤشرات بدل الأسهم.");
    }

    private String appLabel(String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence l = pm.getApplicationLabel(info);
            return l == null ? packageName : l.toString();
        } catch (Exception e) {
            return packageName;
        }
    }

    static String genreAr(GameEngine.Genre g) {
        if (g == null) return "غير معروف";
        switch (g) {
            case RACING: return "سباق";
            case PUZZLE: return "ألغاز";
            case PLATFORMER: return "منصات";
            case SPORTS: return "رياضة";
            case SHOOTER_SINGLE: return "إطلاق فردي";
            case FIGHTING_SINGLE: return "قتال فردي";
            case STRATEGY: return "استراتيجية";
            case SIMULATION: return "محاكاة";
            case COMPETITIVE_ONLINE: return "تنافسي أونلاين";
            default: return "غير معروف بعد";
        }
    }

    private static String defaultGoal(GameEngine.Genre g) {
        switch (g) {
            case RACING: return "إنهاء السباق بأسرع وقت دون اصطدام";
            case PUZZLE: return "حل اللغز بأقل حركات";
            case PLATFORMER: return "التقدم يميناً وتجاوز العوائق";
            case SPORTS: return "تسجيل أهداف أكثر من الخصم (كمبيوتر)";
            case SHOOTER_SINGLE: return "إصابة الأهداف الظاهرة فقط";
            case FIGHTING_SINGLE: return "هزيمة الخصم الفردي بصد وضرب";
            case STRATEGY: return "بناء وتوسع مدروس";
            case SIMULATION: return "إدارة الموارد بهدوء";
            default: return "التقدم باللعبة بأمان";
        }
    }

    private static String defaultStrategy(GameEngine.Genre g) {
        switch (g) {
            case RACING:
                return "تسريع مستمر، انعطاف مع مركز الحركة الظاهر، "
                        + "فرملة عند اهتزاز الشاشة";
            case PUZZLE:
                return "نقرات مدروسة على العناصر القابلة للعب، "
                        + "تجنب الشراء والإعلانات";
            case PLATFORMER:
                return "جري يميناً مع قفز دوري عند العوائق";
            default:
                return "أفعال قصيرة سريعة بناءً على حركة الشاشة "
                        + "الظاهرة، وإيقاف عند الإعلانات والشراء";
        }
    }

    private static String appendNote(String notes, String add) {
        if (add == null || add.trim().isEmpty()) {
            return notes == null ? "" : notes;
        }
        String base = notes == null ? "" : notes.trim();
        String out = base.isEmpty() ? add.trim()
                : base + "\n" + add.trim();
        // Keep the profile bounded.
        if (out.length() > 4000) {
            out = out.substring(out.length() - 4000);
        }
        return out;
    }

    private static int clampPx(float fraction, int size) {
        float f = Math.max(0.02f, Math.min(0.98f, fraction));
        return Math.max(1, Math.min(size - 1, Math.round(f * size)));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
