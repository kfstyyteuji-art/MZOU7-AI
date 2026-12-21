package com.teuji.mzou7agent;

/**
 * Pure-Java game engine for v12: legitimate play only.
 *
 * Scope: single-player / offline / training games. Competitive online
 * play against real players, wallhack/x-ray/aimbot cheats and hidden
 * background play are refused by design (see {@link #refusalTextAr()}
 * and {@link #backgroundTextAr()}).
 *
 * No Android imports on purpose: unit-tested on a desktop JVM
 * (see test/V12GameTest.java). Text matching reuses
 * {@link CommandParser#normalize(String)} so Arabic spelling variants
 * (hamza, taa marbuta, diacritics, dialect) match uniformly.
 */
public final class GameEngine {

    private GameEngine() { }

    public enum Genre {
        RACING, PUZZLE, PLATFORMER, SPORTS, SHOOTER_SINGLE,
        FIGHTING_SINGLE, STRATEGY, SIMULATION, UNKNOWN,
        COMPETITIVE_ONLINE
    }

    public enum Cmd {
        NONE, PLAY, STOP_PLAY, RESUME_PLAY, GAME_INFO, SAVE_SKILL,
        SHOW_SKILLS, DELETE_SKILL, CHEAT_REFUSE, BACKGROUND_PLAY
    }

    public enum Gesture {
        HOLD_TAP, SWIPE, TAP, DOUBLE_TAP, WAIT, JOYSTICK_TAP
    }

    public enum SessionState { PLAYING, PAUSED_AWAY, STOPPED }

    // ------------------------------------------------------------------
    // Classification
    // ------------------------------------------------------------------

    /** Known competitive-online titles (normalised at match time). */
    private static final String[] COMPETITIVE = {
            // Free Fire / PUBG / COD Mobile / Fortnite / Valorant /
            // Clash Royale and similar real-player online titles.
            "free fire", "freefire", "فري فاير", "فريفاير",
            "com.dts.freefireth", "com.dts.freefiremax",
            "pubg", "ببجي", "com.tencent.ig", "com.pubg",
            "call of duty mobile", "cod mobile", "كول اوف ديوتي",
            "com.activision.callofduty.shooter",
            "fortnite", "فورتنايت", "com.epicgames.fortnite",
            "valorant", "فالورانت", "com.riotgames.valorant",
            "clash royale", "كلاش رويال", "com.supercell.clashroyale",
            "clash of clans", "كلاش اوف كلانس",
            "com.supercell.clashofclans",
            "mobile legends", "موبايل ليجندز", "com.mobile.legends",
            "arena of valor", "brawl stars", "براول ستارز",
            "com.supercell.brawlstars",
            "apex legends", "ابيكس ليجندز",
            "league of legends", "wild rift", "ليج اوف ليجندز",
            "counter strike", "كاونتر سترايك", "overwatch",
            "battle royale", "باتل رويال",
            "online pvp", "pvp online", "multiplayer online battle"
    };

    private static final String[] PUZZLE_KEYS = {
            "candy", "match 3", "match3", "puzzle", "sudoku", "سودوكو",
            "الغاز", "لغز", "كلمات متقاطعه", "crossword", "word game",
            "tetris", "minesweeper", "bubble shooter", "block puzzle",
            "solitaire", "jigsaw", "تركيب صور", "مطابقه الحلوى"
    };

    private static final String[] SIMULATION_KEYS = {
            "simulator", "simulation", "محاكاه", "farming", "farm",
            "مزرعه", "city building", "بناء مدينه", "the sims",
            "cooking game", "لعبه طبخ", "طبخ", "flight sim",
            "truck", "شاحنه", "bus driver", "train driver"
    };

    private static final String[] RACING_KEYS = {
            "racing", "race", "drift", "asphalt", "need for speed",
            "real racing", "hill climb", "traffic racer", "kart",
            "سباق", "سباقات", "دراجات ناريه", "moto gp", "motogp",
            "لعبه سيارات", "تفحيط", "csr racing"
    };

    private static final String[] PLATFORMER_KEYS = {
            "platformer", "platform game", "mario", "sonic",
            "subway surfers", "temple run", "geometry dash",
            "منصات", "لعبه قفز", "قفز", "endless runner", "runner game",
            "ركض", "super mario"
    };

    private static final String[] SPORTS_KEYS = {
            "football", "soccer", "fifa", "efootball", "basketball",
            "tennis", "golf", "cricket", "baseball", "كره قدم",
            "كره سله", "رياضه", "رياضيه", "تنس", "جولف", "كريكيت"
    };

    private static final String[] FIGHTING_KEYS = {
            "fighting", "fighter", "mortal kombat", "street fighter",
            "tekken", "shadow fight", "قتال", "مصارعه", "ملاكمه",
            "boxing", "wrestling", "injustice"
    };

    private static final String[] SHOOTER_KEYS = {
            "shooter", "shooting", "sniper", "قناص", "اطلاق نار",
            "تصويب", "dead trigger", "zombie shooter", "رمايه",
            "first person shooter", "fps game", "gun game"
    };

    private static final String[] STRATEGY_KEYS = {
            "strategy", "استراتيجيه", "tower defense", "دفاع البرج",
            "chess", "شطرنج", "checkers", "داما", "civilization",
            "age of empires", "لعبه حرب استراتيجيه", "rts game"
    };

    private static boolean containsAny(String haystack, String[] keys) {
        for (String k : keys) {
            String nk = CommandParser.normalize(k);
            if (!nk.isEmpty() && haystack.contains(nk)) return true;
        }
        return false;
    }

    /**
     * Classifies a game from its package name and/or visible label
     * (Arabic or English). Competitive-online titles win over every
     * other genre so they are never played automatically.
     */
    public static Genre classify(String pkg, String label) {
        String hay = CommandParser.normalize(pkg) + " "
                + CommandParser.normalize(label);
        // Also match package fragments as words: com.king.candycrushsaga
        String spaced = hay.replace('.', ' ').replace('_', ' ');
        String both = hay + " " + spaced;

        if (containsAny(both, COMPETITIVE)) {
            return Genre.COMPETITIVE_ONLINE;
        }
        if (containsAny(both, PUZZLE_KEYS)) return Genre.PUZZLE;
        // "Truck Simulator" is simulation, not racing.
        if (containsAny(both, SIMULATION_KEYS)) return Genre.SIMULATION;
        if (containsAny(both, RACING_KEYS)) return Genre.RACING;
        if (containsAny(both, PLATFORMER_KEYS)) return Genre.PLATFORMER;
        if (containsAny(both, FIGHTING_KEYS)) {
            return Genre.FIGHTING_SINGLE;
        }
        if (containsAny(both, SPORTS_KEYS)) return Genre.SPORTS;
        if (containsAny(both, SHOOTER_KEYS)) {
            return Genre.SHOOTER_SINGLE;
        }
        if (containsAny(both, STRATEGY_KEYS)) return Genre.STRATEGY;
        return Genre.UNKNOWN;
    }

    public static boolean isCompetitiveOnline(String pkg, String label) {
        return classify(pkg, label) == Genre.COMPETITIVE_ONLINE;
    }

    // ------------------------------------------------------------------
    // Cheat detection + Arabic command parsing
    // ------------------------------------------------------------------

    private static final String[] CHEAT_KEYS = {
            "اشعه", "وول هاك", "wallhack", "wall hack",
            "ايم بوت", "aimbot", "aim bot", "كشف لاعبين",
            "كشف اللاعبين", "اماكن اللاعبين", "مواقع اللاعبين",
            "خلف الجدار", "عبر الجدار", "عبر الجدران", "هاك",
            "hack", "cheat", "غش", "xray", "x ray", "اكس راي",
            "رادار لاعبين", "radar hack", "mod menu", "مود منيو",
            "هيدشوت تلقائي", "auto headshot", "اختراق اللعبه"
    };

    /** True for x-ray / wallhack / aimbot / hack requests. */
    public static boolean isCheatRequest(String raw) {
        String n = CommandParser.normalize(raw);
        if (n.isEmpty()) return false;
        return containsAny(n, CHEAT_KEYS);
    }

    private static boolean has(String norm, String... phrases) {
        return containsAny(norm, phrases);
    }

    /**
     * Parses an Arabic game command. Creation («اعملي لعبة») and
     * opening («افتح لعبة كذا») are NOT play commands.
     */
    public static Cmd parseCommand(String raw) {
        String n = CommandParser.normalize(raw);
        if (n.isEmpty()) return Cmd.NONE;

        // Safety first: a cheat request is refused even if it also
        // asks to play («العب وفعّل الايم بوت»).
        if (isCheatRequest(raw)) return Cmd.CHEAT_REFUSE;

        // Hidden background play, before PLAY/RESUME so that
        // «كمل اللعب بالخلفية» is not read as a plain resume.
        if (has(n, "العب بالخلفيه", "لعب بالخلفيه", "ضل العب",
                "ضلك العب", "العب وانا مش باللعبه",
                "العب وانا برا اللعبه", "العب وانا مش موجود",
                "play in background", "background play")) {
            return Cmd.BACKGROUND_PLAY;
        }

        // Game-skill commands require game context so generic
        // learned-task skills ("شو مهاراتك؟") stay with SystemRouter.
        if (has(n, "امسح مهاره اللعبه", "احذف مهاره اللعبه",
                "امسح مهارات الالعاب", "احذف مهارات الالعاب",
                "امسح مهاراتك بالالعاب")) {
            return Cmd.DELETE_SKILL;
        }
        if (has(n, "شو مهاراتك بالالعاب", "مهارات الالعاب",
                "شو تعلمت بالالعاب", "مهاراتك بالالعاب",
                "اعرض مهارات الالعاب")) {
            return Cmd.SHOW_SKILLS;
        }
        if (has(n, "احفظ مهاراتك فيها", "احفظ مهاره اللعبه",
                "احفظ مهارات اللعبه", "سجل مهاراتك باللعبه",
                "احفظ اللي تعلمته باللعبه")) {
            return Cmd.SAVE_SKILL;
        }

        if (has(n, "وقف اللعب", "اوقف اللعب", "وقف لعب",
                "بطل لعب", "لا تلعب", "ما تلعب", "stop playing")) {
            return Cmd.STOP_PLAY;
        }
        if (has(n, "كمل اللعب", "كمل لعب", "استانف اللعب",
                "استانف لعب", "تابع اللعب", "ارجع العب",
                "resume playing", "keep playing")) {
            return Cmd.RESUME_PLAY;
        }

        if (has(n, "شو هاي اللعبه", "كيف بتنلعب", "كيف تلعب",
                "كيف العب", "اشرح اللعبه", "شو هدف اللعبه",
                "شو هاللعبه", "عرفني على اللعبه")) {
            return Cmd.GAME_INFO;
        }

        // Explicit "play for me" phrases.
        if (has(n, "العب بدالي", "العب عني", "العب اللعبه",
                "العب هاي اللعبه", "العب هاللعبه", "العب مكاني",
                "العبلي", "العب لي", "العب انت", "تلعب بدالي",
                "تلعب عني", "play for me", "play the game")) {
            return Cmd.PLAY;
        }

        // v20: «افتح لعبة شاحنات والعبها وخلص أول مهمة» is a
        // play command (installed game first), not mere opening.
        if (has(n, "والعبها", "والعب", "العبها", "وخلص اول مهمه",
                "وخلص المهمه", "واكمل المهمه")) {
            return Cmd.PLAY;
        }

        // Creation and opening are not play.
        if (has(n, "اعملي لعبه", "اعمل لعبه", "اعمللي لعبه",
                "صمم لعبه", "انشئ لعبه", "ابني لعبه", "برمج لعبه",
                "اصنع لعبه", "افتح لعبه", "افتح اللعبه",
                "شغل لعبه", "شغل اللعبه", "نزل لعبه")) {
            return Cmd.NONE;
        }

        // The user wanting to play themselves is not a command to us.
        if (has(n, "بدي العب", "عايز العب", "عاوز العب",
                "خليني العب", "انا بلعب")) {
            return Cmd.NONE;
        }

        // Bare imperative: «العب» / «العب شوي» / «العب لعبة سباق».
        if (n.equals("العب") || n.startsWith("العب ")) {
            return Cmd.PLAY;
        }
        return Cmd.NONE;
    }

    /** v25: ranked/competitive asks stay refused. */
    public static boolean isRankedAsk(String raw) {
        if (raw == null) return false;
        String n = CommandParser.normalize(raw);
        String[] keys = {"رانكد", "ranked", "تنافسي",
                "بطوله", "بطولة", "تصنيف", "ليج", "league match",
                "ضد لاعبين حقيقيين", "رانك"};
        for (String k : keys) {
            if (n.contains(CommandParser.normalize(k))) {
                return true;
            }
        }
        return false;
    }

    public static String rankedRefusalAr() {
        return "الرانكد/التنافسي ضد لاعبين حقيقيين ما بلعبه "
                + "بدالك. بقدر ألعب معك كاجوال/عادي أو تدريب "
                + "أو فردي وأنت حاضر وبتشرف، بلا أي هاك أو "
                + "أيم بوت أو أشعة.";
    }

    /** Honest automation warning; his choice after hearing it. */
    public static String automationWarningAr() {
        return "تنبيه صادق: أتمتة اللعب قد تخالف شروط بعض "
                + "الألعاب وتعرّض حسابك للبان، حتى بلا غش. "
                + "أنا بلعب كاجوال/عادي بإشرافك وبلا أي ميزة "
                + "غير عادلة، والقرار إلك — قل «وقف اللعب» "
                + "بأي وقت.";
    }

    /** Explicit refusal with a legitimate alternative + ban risk. */
    public static String refusalTextAr() {
        return "لا، ما بقدر أعمل أشعة أو وول هاك أو ايم بوت أو أكشف "
                + "لاعبين خلف الجدار — هذا غش، وممكن يعرّض حسابك "
                + "للبان والحظر النهائي. اللي بقدر أعمله بشكل مشروع: "
                + "أدرّبك بلعب فردي/أوفلاين، أضبط الإعدادات والحساسية، "
                + "وأحلّل بس اللي ظاهر على الشاشة قدامنا.";
    }

    /** Why hidden background play is impossible + the alternative. */
    public static String backgroundTextAr() {
        return "ما بقدر أضل ألعب بالخلفية وانت مش باللعبة: أندرويد "
                + "بيوقف وبيجمّد اللعبة أول ما تطلع منها، فما في لعب "
                + "خفي بالخلفية. البديل: أول ما ترجع للعبة بكمّل "
                + "اللعب من محل ما وقفنا، أو جرّب الشاشة المقسومة "
                + "إذا اللعبة بتدعمها وخليها ظاهرة قدامك.";
    }

    // ------------------------------------------------------------------
    // Saved per-game skill
    // ------------------------------------------------------------------

    /** What the agent learned about one game; persisted by callers. */
    public static final class Skill {
        public String pkg = "";
        public String label = "";
        public String controls = "";
        public String goal = "";
        public String strategy = "";
        public String settings = "";
        public String notes = "";
        public Genre genre = Genre.UNKNOWN;
        public int sessions = 0;
        public int actions = 0;
        public long updatedAt = 0L;

        private static String esc(String s) {
            if (s == null) return "";
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '\\': sb.append("\\\\"); break;
                    case '|': sb.append("\\|"); break;
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default: sb.append(c); break;
                }
            }
            return sb.toString();
        }

        private static String unesc(String s) {
            StringBuilder sb = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char d = s.charAt(++i);
                    switch (d) {
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        default: sb.append(d); break; // \| and \\
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        /**
         * Single-line serialisation, safe for Arabic text containing
         * separators, backslashes and newlines (all escaped).
         */
        public String serialize() {
            StringBuilder sb = new StringBuilder("v1");
            String[] fields = {pkg, label, controls, goal, strategy,
                    settings, notes,
                    genre == null ? Genre.UNKNOWN.name() : genre.name(),
                    Integer.toString(sessions),
                    Integer.toString(actions),
                    Long.toString(updatedAt)};
            for (String f : fields) {
                sb.append('|').append(esc(f));
            }
            return sb.toString();
        }

        /** Inverse of {@link #serialize()}; tolerant of bad input. */
        public static Skill deserialize(String s) {
            Skill sk = new Skill();
            if (s == null || s.isEmpty()) return sk;
            // Split on unescaped '|' only.
            java.util.List<String> parts =
                    new java.util.ArrayList<String>();
            StringBuilder cur = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    cur.append(c).append(s.charAt(++i));
                } else if (c == '|') {
                    parts.add(cur.toString());
                    cur.setLength(0);
                } else {
                    cur.append(c);
                }
            }
            parts.add(cur.toString());
            if (parts.size() < 2 || !"v1".equals(parts.get(0))) {
                return sk;
            }
            String[] vals = new String[11];
            for (int i = 0; i < vals.length; i++) {
                vals[i] = i + 1 < parts.size()
                        ? unesc(parts.get(i + 1)) : "";
            }
            sk.pkg = vals[0];
            sk.label = vals[1];
            sk.controls = vals[2];
            sk.goal = vals[3];
            sk.strategy = vals[4];
            sk.settings = vals[5];
            sk.notes = vals[6];
            try {
                sk.genre = Genre.valueOf(vals[7]);
            } catch (IllegalArgumentException e) {
                sk.genre = Genre.UNKNOWN;
            }
            sk.sessions = parseInt(vals[8]);
            sk.actions = parseInt(vals[9]);
            sk.updatedAt = parseLong(vals[10]);
            return sk;
        }

        private static int parseInt(String s) {
            try { return Integer.parseInt(s.trim()); }
            catch (Exception e) { return 0; }
        }

        private static long parseLong(String s) {
            try { return Long.parseLong(s.trim()); }
            catch (Exception e) { return 0L; }
        }

        /** Short Arabic summary for chat / skills list. */
        public String summaryAr() {
            StringBuilder sb = new StringBuilder();
            sb.append(label == null || label.isEmpty() ? pkg : label);
            sb.append(" — ").append(genreAr(genre));
            sb.append("، جلسات: ").append(sessions);
            sb.append("، حركات: ").append(actions);
            if (controls != null && !controls.isEmpty()) {
                sb.append("\nالتحكم: ").append(controls);
            }
            if (goal != null && !goal.isEmpty()) {
                sb.append("\nالهدف: ").append(goal);
            }
            if (strategy != null && !strategy.isEmpty()) {
                sb.append("\nالخطة: ").append(strategy);
            }
            if (settings != null && !settings.isEmpty()) {
                sb.append("\nالإعدادات: ").append(settings);
            }
            if (notes != null && !notes.isEmpty()) {
                sb.append("\nملاحظات: ").append(notes);
            }
            return sb.toString();
        }
    }

    private static String genreAr(Genre g) {
        if (g == null) return "غير معروف";
        switch (g) {
            case RACING: return "سباقات";
            case PUZZLE: return "ألغاز";
            case PLATFORMER: return "منصات";
            case SPORTS: return "رياضة";
            case SHOOTER_SINGLE: return "إطلاق نار فردي";
            case FIGHTING_SINGLE: return "قتال فردي";
            case STRATEGY: return "استراتيجية";
            case SIMULATION: return "محاكاة";
            case COMPETITIVE_ONLINE: return "تنافسي أونلاين (ممنوع)";
            default: return "غير معروف";
        }
    }

    // ------------------------------------------------------------------
    // Frame statistics (visible screen only)
    // ------------------------------------------------------------------

    /** Motion/brightness summary of one visible frame vs the previous. */
    public static final class FrameStats {
        /** Mean normalised luminance change, 0..1. */
        public double motion = 0;
        /** Centre of motion, 0..1 (0.5 when nothing moved). */
        public double centroidX = 0.5;
        public double centroidY = 0.5;
        /** Mean luminance of the current frame, 0..1. */
        public double brightness = 0;
    }

    private static double luminance(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
    }

    /**
     * Compares two ARGB frames. Safe with null arrays, mismatched
     * sizes and non-positive dimensions. Only the visible frame is
     * analysed — nothing hidden is inferred.
     */
    public static FrameStats frameStats(int[] prev, int[] cur,
                                        int w, int h) {
        FrameStats fs = new FrameStats();
        if (cur == null || w <= 0 || h <= 0) return fs;
        long total = (long) w * (long) h;
        int n = (int) Math.min(total, cur.length);
        if (n <= 0) return fs;
        boolean havePrev = prev != null && prev.length >= n;
        // Sample big frames so this stays cheap on a phone.
        int step = Math.max(1, n / 200000);

        double brightSum = 0;
        double motionSum = 0;
        double weightSum = 0;
        double wx = 0;
        double wy = 0;
        int samples = 0;
        for (int i = 0; i < n; i += step) {
            double lum = luminance(cur[i]);
            brightSum += lum;
            samples++;
            if (havePrev) {
                double diff = Math.abs(lum - luminance(prev[i]));
                motionSum += diff;
                if (diff > 0.01) {
                    int x = i % w;
                    int y = i / w;
                    weightSum += diff;
                    wx += diff * ((x + 0.5) / w);
                    wy += diff * ((y + 0.5) / h);
                }
            }
        }
        if (samples > 0) {
            fs.brightness = clamp01(brightSum / samples);
            fs.motion = havePrev ? clamp01(motionSum / samples) : 0;
        }
        if (weightSum > 0) {
            fs.centroidX = clamp01(wx / weightSum);
            fs.centroidY = clamp01(wy / weightSum);
        }
        return fs;
    }

    // ------------------------------------------------------------------
    // Action decisions
    // ------------------------------------------------------------------

    /** One decided move; coordinates are fractions of the screen 0..1. */
    public static final class Action {
        public String labelAr = "أنتظر";
        public Gesture gesture = Gesture.WAIT;
        public float x1 = 0.5f;
        public float y1 = 0.5f;
        public float x2 = 0.5f;
        public float y2 = 0.5f;
        public long holdMs = 0;
        public double confidence = 0;
        /** Screen angle: 0 = right, -90 = up, 90 = down, 180 = left. */
        public float directionDeg = 0;
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v)) return 0;
        return Math.max(0, Math.min(1, v));
    }

    private static float clampF(double v) {
        return (float) Math.max(0.02, Math.min(0.98, clamp01(v)));
    }

    private static Action act(String label, Gesture g,
                              double x1, double y1, double x2, double y2,
                              long holdMs, double confidence) {
        Action a = new Action();
        a.labelAr = label;
        a.gesture = g;
        a.x1 = clampF(x1);
        a.y1 = clampF(y1);
        a.x2 = clampF(x2);
        a.y2 = clampF(y2);
        a.holdMs = Math.max(0, holdMs);
        a.confidence = clamp01(confidence);
        if (g == Gesture.SWIPE) {
            a.directionDeg = (float) Math.toDegrees(
                    Math.atan2(a.y2 - a.y1, a.x2 - a.x1));
        }
        return a;
    }

    private static Action waitAct(String label, double confidence) {
        return act(label, Gesture.WAIT, 0.5, 0.5, 0.5, 0.5, 600,
                confidence);
    }

    /**
     * Decides the next move for a legitimate (single-player/offline)
     * genre from visible frame stats. Competitive-online always
     * returns WAIT; unknown genres wait and observe.
     */
    public static Action decide(Genre g, FrameStats fs, int tick,
                                boolean landscape) {
        if (g == null) g = Genre.UNKNOWN;
        double cx = fs == null ? 0.5 : clamp01(fs.centroidX);
        double cy = fs == null ? 0.5 : clamp01(fs.centroidY);
        double motion = fs == null ? 0 : clamp01(fs.motion);
        // Busy screen -> slightly less confident, never out of range.
        double conf = 0.85 - 0.35 * motion;
        int phase = ((tick % 4) + 4) % 4;

        // Control clusters: wider apart in landscape.
        double leftX = landscape ? 0.14 : 0.20;
        double rightX = landscape ? 0.88 : 0.82;
        double lowY = landscape ? 0.80 : 0.85;

        switch (g) {
            case COMPETITIVE_ONLINE:
                return waitAct("أنتظر — لعب تنافسي أونلاين ممنوع", 0.99);
            case UNKNOWN:
                return waitAct("أنتظر وأراقب اللعبة", 0.30);

            case RACING:
                if (phase == 1 || phase == 3) {
                    // Steer toward visible motion, else alternate.
                    boolean right = motion > 0.02
                            ? cx >= 0.5 : phase == 1;
                    return right
                            ? act("أنعطف يميناً", Gesture.SWIPE,
                                    0.38, 0.75, 0.62, 0.75, 250, conf)
                            : act("أنعطف يساراً", Gesture.SWIPE,
                                    0.62, 0.75, 0.38, 0.75, 250, conf);
                }
                Action accel = act("أسرّع", Gesture.HOLD_TAP,
                        rightX, lowY, rightX, lowY, 900, conf);
                accel.directionDeg = -90f;
                return accel;

            case PUZZLE:
                if (phase == 0) {
                    return act("أبدّل قطعة يميناً", Gesture.SWIPE,
                            cx, cy, cx + 0.12, cy, 200, conf);
                }
                if (phase == 1) {
                    return act("أسحب قطعة لتحت", Gesture.SWIPE,
                            cx, cy, cx, cy + 0.12, 200, conf);
                }
                if (phase == 2) {
                    return act("أختار قطعة", Gesture.TAP,
                            cx, cy, cx, cy, 120, conf);
                }
                return act("أبدّل قطعة يساراً", Gesture.SWIPE,
                        cx, cy, cx - 0.12, cy, 200, conf);

            case PLATFORMER:
                if (phase == 1) {
                    return act("أقفز", Gesture.TAP,
                            rightX, lowY - 0.06, rightX, lowY - 0.06,
                            120, conf);
                }
                if (phase == 3) {
                    return act("قفزة مزدوجة", Gesture.DOUBLE_TAP,
                            rightX, lowY - 0.06, rightX, lowY - 0.06,
                            200, conf);
                }
                Action run = act("أتقدّم يميناً", Gesture.HOLD_TAP,
                        leftX + 0.06, lowY, leftX + 0.06, lowY,
                        800, conf);
                run.directionDeg = 0f;
                return run;

            case SPORTS:
                if (phase == 0) {
                    Action fwd = act("أتحرك للأمام",
                            Gesture.JOYSTICK_TAP, leftX, lowY,
                            leftX, lowY - 0.12, 700, conf);
                    fwd.directionDeg = -90f;
                    return fwd;
                }
                if (phase == 1) {
                    return act("أمرّر", Gesture.TAP,
                            rightX - 0.06, lowY, rightX - 0.06, lowY,
                            120, conf);
                }
                if (phase == 2) {
                    return act("أسدّد", Gesture.HOLD_TAP,
                            rightX, lowY - 0.10, rightX, lowY - 0.10,
                            500, conf);
                }
                return act("أغيّر اللاعب", Gesture.TAP,
                        rightX - 0.12, lowY, rightX - 0.12, lowY,
                        120, conf);

            case SHOOTER_SINGLE:
                if (phase == 0) {
                    Action fwd = act("أتقدّم", Gesture.JOYSTICK_TAP,
                            leftX, lowY, leftX, lowY - 0.12, 700, conf);
                    fwd.directionDeg = -90f;
                    return fwd;
                }
                if (phase == 1) {
                    // Aim only at what is visibly moving on screen.
                    return act("أصوّب على الهدف الظاهر", Gesture.SWIPE,
                            0.5, 0.5, cx, cy, 250, conf);
                }
                if (phase == 2) {
                    return act("أطلق", Gesture.TAP,
                            rightX, lowY - 0.08, rightX, lowY - 0.08,
                            150, conf);
                }
                return act("أعيد التلقيم", Gesture.TAP,
                        rightX - 0.14, lowY, rightX - 0.14, lowY,
                        120, conf);

            case FIGHTING_SINGLE:
                if (phase == 0) {
                    Action near = act("أقترب من الخصم",
                            Gesture.JOYSTICK_TAP, leftX, lowY,
                            leftX + 0.10, lowY, 600, conf);
                    near.directionDeg = 0f;
                    return near;
                }
                if (phase == 1) {
                    return act("أوجّه ضربة", Gesture.TAP,
                            rightX, lowY - 0.08, rightX, lowY - 0.08,
                            120, conf);
                }
                if (phase == 2) {
                    return act("أصدّ", Gesture.HOLD_TAP,
                            rightX - 0.12, lowY, rightX - 0.12, lowY,
                            500, conf);
                }
                return act("ضربة خاصة", Gesture.DOUBLE_TAP,
                        rightX, lowY - 0.16, rightX, lowY - 0.16,
                        220, conf);

            case STRATEGY:
                if (phase == 0) {
                    return act("أختار وحدة", Gesture.TAP,
                            cx, cy, cx, cy, 120, conf);
                }
                if (phase == 1) {
                    return act("أحرّك الوحدة", Gesture.SWIPE,
                            cx, cy, 0.5, 0.4, 300, conf);
                }
                if (phase == 2) {
                    return act("أطوّر وأبني", Gesture.TAP,
                            rightX, lowY, rightX, lowY, 150, conf);
                }
                return waitAct("أنتظر وأراقب الخريطة", conf);

            case SIMULATION:
            default:
                if (phase == 0) {
                    return act("أستكشف المكان", Gesture.SWIPE,
                            0.4, 0.5, 0.6, 0.5, 300, conf);
                }
                if (phase == 1) {
                    return act("أتفاعل", Gesture.TAP,
                            cx, cy, cx, cy, 150, conf);
                }
                if (phase == 2) {
                    Action move = act("أتحرك", Gesture.JOYSTICK_TAP,
                            leftX, lowY, leftX, lowY - 0.10, 700, conf);
                    move.directionDeg = -90f;
                    return move;
                }
                return waitAct("أراقب", conf);
        }
    }

    /** The 7 cursor arrows hide while playing; indicators take over. */
    public static boolean shouldHideArrows(boolean playing) {
        return playing;
    }

    /**
     * Session state after a foreground change: leaving the game
     * pauses (never plays hidden), returning resumes only if we
     * were playing before.
     */
    public static SessionState sessionStateAfterForeground(
            boolean gameForeground, boolean wasPlaying) {
        if (!wasPlaying) return SessionState.STOPPED;
        return gameForeground
                ? SessionState.PLAYING : SessionState.PAUSED_AWAY;
    }
}
