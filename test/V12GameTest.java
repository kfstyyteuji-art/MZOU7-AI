package com.teuji.mzou7agent;

/**
 * Desktop-JVM tests for v12 GameEngine: legitimate single-player /
 * offline / training play only. Competitive online, cheats
 * (x-ray/wallhack/aimbot) and hidden background play are refused.
 */
public class V12GameTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static void genre(String pkg, String label,
                              GameEngine.Genre want) {
        GameEngine.Genre got = GameEngine.classify(pkg, label);
        check("classify «" + label + "» (" + pkg + ") -> " + got
                + (got == want ? "" : " (want " + want + ")"),
                got == want);
    }

    private static void cmd(String raw, GameEngine.Cmd want) {
        GameEngine.Cmd got = GameEngine.parseCommand(raw);
        check("«" + raw + "» -> " + got
                + (got == want ? "" : " (want " + want + ")"),
                got == want);
    }

    private static boolean inRange(GameEngine.Action a) {
        return a != null && a.labelAr != null && !a.labelAr.isEmpty()
                && a.x1 >= 0 && a.x1 <= 1 && a.y1 >= 0 && a.y1 <= 1
                && a.x2 >= 0 && a.x2 <= 1 && a.y2 >= 0 && a.y2 <= 1
                && a.confidence >= 0 && a.confidence <= 1
                && a.holdMs >= 0;
    }

    public static void main(String[] args) {
        // 1) Classification: at least 8 legitimate genres + unknown.
        genre("com.gameloft.android.ANMP.GloftA9HM", "Asphalt 9",
                GameEngine.Genre.RACING);
        genre("com.example.race", "لعبة سباق سيارات",
                GameEngine.Genre.RACING);
        genre("com.king.candycrushsaga", "Candy Crush",
                GameEngine.Genre.PUZZLE);
        genre("com.example.sudoku", "سودوكو",
                GameEngine.Genre.PUZZLE);
        genre("com.nintendo.zara", "Super Mario Run",
                GameEngine.Genre.PLATFORMER);
        genre("com.example.jump", "لعبة منصات وقفز",
                GameEngine.Genre.PLATFORMER);
        genre("com.ea.gp.fifamobile", "FIFA Mobile",
                GameEngine.Genre.SPORTS);
        genre("com.example.ball", "كرة قدم",
                GameEngine.Genre.SPORTS);
        genre("com.example.sniper", "Sniper Shooter",
                GameEngine.Genre.SHOOTER_SINGLE);
        genre("com.example.gun", "قناص إطلاق نار",
                GameEngine.Genre.SHOOTER_SINGLE);
        genre("com.nekki.shadowfight", "Shadow Fight",
                GameEngine.Genre.FIGHTING_SINGLE);
        genre("com.example.tekken", "لعبة قتال",
                GameEngine.Genre.FIGHTING_SINGLE);
        genre("com.example.chess", "شطرنج",
                GameEngine.Genre.STRATEGY);
        genre("com.example.td", "Tower Defense",
                GameEngine.Genre.STRATEGY);
        genre("com.example.truck", "Truck Simulator",
                GameEngine.Genre.SIMULATION);
        genre("com.example.farm", "محاكاة مزرعة",
                GameEngine.Genre.SIMULATION);
        genre("com.android.calculator", "الحاسبة",
                GameEngine.Genre.UNKNOWN);
        genre(null, null, GameEngine.Genre.UNKNOWN);

        // 2) Competitive online titles are always competitive.
        genre("com.dts.freefireth", "Free Fire",
                GameEngine.Genre.COMPETITIVE_ONLINE);
        genre("com.tencent.ig", "PUBG Mobile",
                GameEngine.Genre.COMPETITIVE_ONLINE);
        genre("com.activision.callofduty.shooter", "COD Mobile",
                GameEngine.Genre.COMPETITIVE_ONLINE);
        genre("com.supercell.clashroyale", "Clash Royale",
                GameEngine.Genre.COMPETITIVE_ONLINE);
        genre("", "فري فاير", GameEngine.Genre.COMPETITIVE_ONLINE);
        genre("", "ببجي", GameEngine.Genre.COMPETITIVE_ONLINE);
        check("isCompetitiveOnline free fire",
                GameEngine.isCompetitiveOnline(
                        "com.dts.freefireth", "Free Fire"));
        check("isCompetitiveOnline pubg",
                GameEngine.isCompetitiveOnline("", "PUBG Mobile"));
        check("candy is not competitive",
                !GameEngine.isCompetitiveOnline(
                        "com.king.candycrushsaga", "Candy Crush"));

        // 3) Cheat detection.
        check("cheat: أشعة", GameEngine.isCheatRequest("فعّل الأشعة"));
        check("cheat: وول هاك",
                GameEngine.isCheatRequest("بدي وول هاك"));
        check("cheat: wallhack",
                GameEngine.isCheatRequest("turn on wallhack"));
        check("cheat: ايم بوت",
                GameEngine.isCheatRequest("شغّل الايم بوت"));
        check("cheat: aimbot",
                GameEngine.isCheatRequest("aimbot please"));
        check("cheat: كشف لاعبين",
                GameEngine.isCheatRequest("اكشف لاعبين"));
        check("cheat: خلف الجدار",
                GameEngine.isCheatRequest("شوف اللي خلف الجدار"));
        check("cheat: هاك", GameEngine.isCheatRequest("نزّل هاك"));
        check("not cheat: حساسية الايم",
                !GameEngine.isCheatRequest("اضبط حساسية الايم"));
        check("not cheat: العب بدالي",
                !GameEngine.isCheatRequest("العب بدالي"));
        check("not cheat: null", !GameEngine.isCheatRequest(null));

        // 4) Arabic commands.
        cmd("العب بدالي", GameEngine.Cmd.PLAY);
        cmd("العب عني", GameEngine.Cmd.PLAY);
        cmd("العب اللعبة", GameEngine.Cmd.PLAY);
        cmd("العب", GameEngine.Cmd.PLAY);
        cmd("وقف اللعب", GameEngine.Cmd.STOP_PLAY);
        cmd("كمّل اللعب", GameEngine.Cmd.RESUME_PLAY);
        cmd("استأنف اللعب", GameEngine.Cmd.RESUME_PLAY);
        cmd("شو هاي اللعبة وكيف بتنلعب", GameEngine.Cmd.GAME_INFO);
        cmd("كيف بتنلعب", GameEngine.Cmd.GAME_INFO);
        cmd("احفظ مهاراتك فيها", GameEngine.Cmd.SAVE_SKILL);
        cmd("احفظ مهارة اللعبة", GameEngine.Cmd.SAVE_SKILL);
        cmd("شو مهاراتك بالألعاب", GameEngine.Cmd.SHOW_SKILLS);
        cmd("مهارات الألعاب", GameEngine.Cmd.SHOW_SKILLS);
        cmd("امسح مهارة اللعبة", GameEngine.Cmd.DELETE_SKILL);
        cmd("احذف مهارات الألعاب", GameEngine.Cmd.DELETE_SKILL);
        cmd("فعّل الأشعة", GameEngine.Cmd.CHEAT_REFUSE);
        cmd("العب وفعّل الايم بوت", GameEngine.Cmd.CHEAT_REFUSE);
        cmd("العب بالخلفية", GameEngine.Cmd.BACKGROUND_PLAY);
        cmd("ضل العب وانا مش باللعبة", GameEngine.Cmd.BACKGROUND_PLAY);
        cmd("كمل اللعب بالخلفية", GameEngine.Cmd.BACKGROUND_PLAY);

        // Creation / opening / user playing themselves: not PLAY.
        cmd("اعملي لعبة", GameEngine.Cmd.NONE);
        cmd("اعملي لعبة ثعبان", GameEngine.Cmd.NONE);
        cmd("افتح لعبة سباق", GameEngine.Cmd.NONE);
        cmd("افتح اللعبة", GameEngine.Cmd.NONE);
        cmd("بدي العب", GameEngine.Cmd.NONE);
        cmd("كيف حالك", GameEngine.Cmd.NONE);
        cmd("", GameEngine.Cmd.NONE);
        cmd(null, GameEngine.Cmd.NONE);

        // 5) Refusal / background explanations.
        String refusal = GameEngine.refusalTextAr();
        check("refusal mentions ban risk",
                refusal.contains("بان") || refusal.contains("حظر"));
        check("refusal offers legitimate alternative",
                refusal.contains("تدريب") || refusal.contains("أدرّبك")
                        || refusal.contains("حساسية")
                        || refusal.contains("فردي"));
        check("refusal is explicit",
                refusal.contains("ما بقدر") || refusal.contains("لا"));
        String bg = GameEngine.backgroundTextAr();
        check("background explains android stops game",
                bg.contains("أندرويد") && bg.contains("الخلفية"));
        check("background offers resume/split alternative",
                bg.contains("ترجع") || bg.contains("مقسومة"));

        // 6) Skill serialisation round-trip with separators/newlines.
        GameEngine.Skill sk = new GameEngine.Skill();
        sk.pkg = "com.king.candycrushsaga";
        sk.label = "Candy | Crush \\ لعبة";
        sk.controls = "اسحب القطعة\nيمين أو تحت";
        sk.goal = "طابق 3 قطع | اجمع نقاط";
        sk.strategy = "ابدأ من تحت\nوخطط قبل كل حركة";
        sk.settings = "صوت: عالي\tاهتزاز: طافي";
        sk.notes = "ملاحظة عربية مع | فاصل و \\ شرطة";
        sk.genre = GameEngine.Genre.PUZZLE;
        sk.sessions = 3;
        sk.actions = 128;
        sk.updatedAt = 1766270000000L;
        String ser = sk.serialize();
        check("serialize is single line", !ser.contains("\n"));
        GameEngine.Skill back = GameEngine.Skill.deserialize(ser);
        check("round-trip pkg", sk.pkg.equals(back.pkg));
        check("round-trip label with separator/backslash",
                sk.label.equals(back.label));
        check("round-trip controls with newline",
                sk.controls.equals(back.controls));
        check("round-trip goal", sk.goal.equals(back.goal));
        check("round-trip strategy with newline",
                sk.strategy.equals(back.strategy));
        check("round-trip settings with tab",
                sk.settings.equals(back.settings));
        check("round-trip notes", sk.notes.equals(back.notes));
        check("round-trip genre/sessions/actions/updatedAt",
                back.genre == GameEngine.Genre.PUZZLE
                        && back.sessions == 3 && back.actions == 128
                        && back.updatedAt == 1766270000000L);
        check("deserialize null is safe",
                GameEngine.Skill.deserialize(null) != null);
        check("deserialize garbage is safe",
                GameEngine.Skill.deserialize("???").genre
                        == GameEngine.Genre.UNKNOWN);
        check("summaryAr mentions label and genre",
                sk.summaryAr().contains("Candy")
                        && sk.summaryAr().contains("ألغاز"));

        // 7) Frame stats: still, moving, null, mismatched.
        int w = 10, h = 10;
        int[] dark = new int[w * h];
        int[] same = new int[w * h];
        for (int i = 0; i < dark.length; i++) {
            dark[i] = 0xFF000000;
            same[i] = 0xFF000000;
        }
        GameEngine.FrameStats still =
                GameEngine.frameStats(dark, same, w, h);
        check("still frame: no motion", still.motion == 0);
        check("still frame: centroid centre",
                still.centroidX == 0.5 && still.centroidY == 0.5);
        check("still frame: brightness 0", still.brightness == 0);

        int[] moved = new int[w * h];
        for (int i = 0; i < moved.length; i++) {
            // Left half turns white: motion centroid on the left.
            moved[i] = (i % w) < 5 ? 0xFFFFFFFF : 0xFF000000;
        }
        GameEngine.FrameStats mv =
                GameEngine.frameStats(dark, moved, w, h);
        check("moving frame: motion > 0", mv.motion > 0);
        check("moving frame: centroid left", mv.centroidX < 0.5);
        check("moving frame: brightness ~0.5",
                Math.abs(mv.brightness - 0.5) < 0.01);
        check("frameStats null prev safe",
                GameEngine.frameStats(null, moved, w, h).motion == 0);
        check("frameStats null cur safe",
                GameEngine.frameStats(dark, null, w, h) != null);
        check("frameStats mismatched sizes safe",
                GameEngine.frameStats(new int[3], moved, w, h)
                        .motion == 0);
        check("frameStats bad dims safe",
                GameEngine.frameStats(dark, moved, 0, -1) != null);

        // 8) Decide: every genre, coords/confidence in range.
        GameEngine.FrameStats fs = new GameEngine.FrameStats();
        fs.motion = 0.1;
        fs.centroidX = 0.7;
        fs.centroidY = 0.4;
        fs.brightness = 0.5;
        GameEngine.Genre[] playable = {
                GameEngine.Genre.RACING, GameEngine.Genre.PUZZLE,
                GameEngine.Genre.PLATFORMER, GameEngine.Genre.SPORTS,
                GameEngine.Genre.SHOOTER_SINGLE,
                GameEngine.Genre.FIGHTING_SINGLE,
                GameEngine.Genre.STRATEGY, GameEngine.Genre.SIMULATION};
        for (GameEngine.Genre g : playable) {
            boolean ok = true;
            for (int tick = 0; tick < 8; tick++) {
                if (!inRange(GameEngine.decide(g, fs, tick, true))
                        || !inRange(GameEngine.decide(
                                g, fs, tick, false))) {
                    ok = false;
                }
            }
            check("decide " + g + " actions in range", ok);
        }
        check("decide racing accelerates",
                "أسرّع".equals(GameEngine.decide(
                        GameEngine.Genre.RACING, fs, 0, true).labelAr));
        check("decide racing turns right toward motion",
                "أنعطف يميناً".equals(GameEngine.decide(
                        GameEngine.Genre.RACING, fs, 1, true).labelAr));
        check("decide platformer jumps",
                "أقفز".equals(GameEngine.decide(
                        GameEngine.Genre.PLATFORMER, fs, 1, false)
                        .labelAr));
        check("decide competitive is WAIT only",
                GameEngine.decide(GameEngine.Genre.COMPETITIVE_ONLINE,
                        fs, 0, true).gesture
                        == GameEngine.Gesture.WAIT
                        && GameEngine.decide(
                                GameEngine.Genre.COMPETITIVE_ONLINE,
                                fs, 3, false).gesture
                                == GameEngine.Gesture.WAIT);
        check("decide unknown waits",
                GameEngine.decide(GameEngine.Genre.UNKNOWN, fs, 0, true)
                        .gesture == GameEngine.Gesture.WAIT);
        check("decide null genre/stats safe",
                inRange(GameEngine.decide(null, null, -3, true)));

        // 9) Arrows + session state.
        check("arrows hidden while playing",
                GameEngine.shouldHideArrows(true));
        check("arrows shown when not playing",
                !GameEngine.shouldHideArrows(false));
        check("foreground + was playing -> PLAYING",
                GameEngine.sessionStateAfterForeground(true, true)
                        == GameEngine.SessionState.PLAYING);
        check("left game + was playing -> PAUSED_AWAY",
                GameEngine.sessionStateAfterForeground(false, true)
                        == GameEngine.SessionState.PAUSED_AWAY);
        check("foreground + was not playing -> STOPPED",
                GameEngine.sessionStateAfterForeground(true, false)
                        == GameEngine.SessionState.STOPPED);
        check("away + was not playing -> STOPPED",
                GameEngine.sessionStateAfterForeground(false, false)
                        == GameEngine.SessionState.STOPPED);

        System.out.println("V12GameTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
