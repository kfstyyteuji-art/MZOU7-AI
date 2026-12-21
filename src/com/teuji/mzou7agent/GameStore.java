package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * v12 persistent per-game skill profiles + last play session, kept
 * on the device only. A skill is what the engine learned about one
 * game: genre, controls, goal, strategy, settings, mistakes and
 * fixes, session/action counts. Shown and deleted by voice command,
 * never by feature buttons.
 */
final class GameStore {

    private static final String PREFS = "mzou7_games";
    private static final String KEY_PREFIX = "skill_";
    private static final String KEY_LAST_PKG = "last_pkg";
    private static final String KEY_LAST_LABEL = "last_label";
    private static final String KEY_SESSION_STATE = "session_state";

    private GameStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void saveSkill(Context ctx, GameEngine.Skill skill) {
        if (skill == null || skill.pkg == null
                || skill.pkg.trim().isEmpty()) {
            return;
        }
        skill.updatedAt = System.currentTimeMillis();
        prefs(ctx).edit()
                .putString(KEY_PREFIX + skill.pkg, skill.serialize())
                .putString(KEY_LAST_PKG, skill.pkg)
                .putString(KEY_LAST_LABEL,
                        skill.label == null ? "" : skill.label)
                .apply();
    }

    static GameEngine.Skill loadSkill(Context ctx, String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) return null;
        String raw = prefs(ctx).getString(KEY_PREFIX + pkg.trim(), "");
        if (raw == null || raw.isEmpty()) return null;
        return GameEngine.Skill.deserialize(raw);
    }

    static List<GameEngine.Skill> allSkills(Context ctx) {
        List<GameEngine.Skill> out = new ArrayList<GameEngine.Skill>();
        Map<String, ?> all = prefs(ctx).getAll();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (e.getKey().startsWith(KEY_PREFIX)
                    && e.getValue() instanceof String) {
                GameEngine.Skill s = GameEngine.Skill.deserialize(
                        (String) e.getValue());
                if (s != null) out.add(s);
            }
        }
        return out;
    }

    static String skillsTextAr(Context ctx) {
        List<GameEngine.Skill> skills = allSkills(ctx);
        if (skills.isEmpty()) {
            return "🎮 ما عندي مهارات ألعاب محفوظة بعد. افتح لعبة "
                    + "فردية وقل «العب بدالي» أو «شو هاي اللعبة "
                    + "وكيف بتنلعب» وبحفظ مهارتها هون.";
        }
        StringBuilder sb = new StringBuilder("🎮 مهاراتي بالألعاب:\n");
        for (GameEngine.Skill s : skills) {
            sb.append("• ").append(s.summaryAr()).append("\n");
        }
        sb.append("قل «امسح مهارة اللعبة» لحذف مهارة اللعبة "
                + "الحالية، أو «امسح مهارات الألعاب» لحذف الكل.");
        return sb.toString().trim();
    }

    /** Deletes one skill by package or label fragment; returns text. */
    static String deleteSkill(Context ctx, String pkgOrLabel) {
        List<GameEngine.Skill> skills = allSkills(ctx);
        if (skills.isEmpty()) {
            return "🎮 ما في مهارات ألعاب محفوظة أمسحها.";
        }
        String q = pkgOrLabel == null ? "" : pkgOrLabel.trim();
        GameEngine.Skill target = null;
        for (GameEngine.Skill s : skills) {
            if (s.pkg.equals(q)
                    || (!q.isEmpty() && s.label != null
                            && CommandParser.normalize(s.label)
                                    .contains(CommandParser.normalize(q)))) {
                target = s;
                break;
            }
        }
        if (target == null && skills.size() == 1) target = skills.get(0);
        if (target == null) {
            return "🎮 ما عرفت أي مهارة أمسح. قل اسم اللعبة، "
                    + "أو «شو مهاراتك بالألعاب» لعرضها.";
        }
        prefs(ctx).edit().remove(KEY_PREFIX + target.pkg).apply();
        return "🗑 مسحت مهارة «" + target.label + "».";
    }

    static int clearAllSkills(Context ctx) {
        List<GameEngine.Skill> skills = allSkills(ctx);
        SharedPreferences.Editor ed = prefs(ctx).edit();
        for (GameEngine.Skill s : skills) {
            ed.remove(KEY_PREFIX + s.pkg);
        }
        ed.apply();
        return skills.size();
    }

    static void saveSessionState(Context ctx, String pkg, String label,
                                 GameEngine.SessionState state) {
        prefs(ctx).edit()
                .putString(KEY_LAST_PKG, pkg == null ? "" : pkg)
                .putString(KEY_LAST_LABEL, label == null ? "" : label)
                .putString(KEY_SESSION_STATE,
                        state == null ? "" : state.name())
                .apply();
    }

    static String lastPackage(Context ctx) {
        String v = prefs(ctx).getString(KEY_LAST_PKG, "");
        return v == null ? "" : v;
    }

    static String lastLabel(Context ctx) {
        String v = prefs(ctx).getString(KEY_LAST_LABEL, "");
        return v == null ? "" : v;
    }

    static String sessionState(Context ctx) {
        String v = prefs(ctx).getString(KEY_SESSION_STATE, "");
        return v == null ? "" : v;
    }
}
