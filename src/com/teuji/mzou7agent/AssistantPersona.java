package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v14 named persona: default name «سبعة», renameable by voice/text,
 * invoked by name inside the bubble/voice conversation, with short
 * natural Levantine/Jordanian spoken replies and a small local
 * conversation memory. No always-listening wake word is claimed:
 * calling the name works while the panel/voice conversation is
 * listening, which is the honest Android path without a separate
 * explicit always-on microphone service.
 */
final class AssistantPersona {

    static final String DEFAULT_NAME = "سبعة";
    private static final String PREFS = "mzou7_float";
    private static final String KEY_NAME = "assistant_name";
    private static final String KEY_CONTEXT = "assistant_context_v14";

    private AssistantPersona() {}

    static String name(Context ctx) {
        if (ctx == null) return DEFAULT_NAME;
        String n = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_NAME, DEFAULT_NAME);
        n = sanitizeName(n);
        return n.isEmpty() ? DEFAULT_NAME : n;
    }

    static String saveName(Context ctx, String rawName) {
        String n = sanitizeName(rawName);
        if (n.isEmpty()) return "";
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_NAME, n).apply();
        }
        return n;
    }

    /** Short spoken name: 1-3 words, no punctuation/digits/sentence. */
    static String sanitizeName(String raw) {
        if (raw == null) return "";
        String n = raw.trim()
                .replaceAll("[\\p{Punct}«»؟?،,؛:]+", " ")
                .replaceAll("\\s+", " ").trim();
        if (n.isEmpty() || n.length() > 28) return "";
        String[] words = n.split(" ");
        if (words.length > 3) return "";
        for (String w : words) {
            if (w.length() < 2 || w.length() > 14) return "";
            for (int i = 0; i < w.length(); i++) {
                if (Character.isDigit(w.charAt(i))) return "";
            }
        }
        String norm = CommandParser.normalize(n);
        if (norm.equals("شو") || norm.equals("ايش")
                || norm.equals("مين") || norm.equals("ما")
                || norm.equals("اسمك")) {
            return "";
        }
        return n;
    }

    /**
     * «سمّي حالك X» / «اسمك X» / «بدي أناديك X» -> X, else "".
     * Questions («اسمك شو؟») are not renames.
     */
    static String parseRename(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (isNameQuestion(s)) return "";
        String[] patterns = {
                "^(?:يا\\s+\\S+\\s*[،,:]?\\s*)?"
                        + "(?:سمّي|سمي|سمّيني|سميني)\\s+"
                        + "(?:حالك|نفسك|ذاتك)?\\s*(.+)$",
                "^(?:يا\\s+\\S+\\s*[،,:]?\\s*)?"
                        + "(?:بدي|بدّي|عايز|حابب)\\s+"
                        + "(?:أناديك|اناديك|أناديكي|اناديكي|ناديك)\\s+(.+)$",
                "^(?:يا\\s+\\S+\\s*[،,:]?\\s*)?"
                        + "(?:أناديك|اناديك|ناديك)\\s+(.+)$",
                "^(?:يا\\s+\\S+\\s*[،,:]?\\s*)?"
                        + "(?:اسمك|إسمك)\\s+(.+)$",
                "^(?:يا\\s+\\S+\\s*[،,:]?\\s*)?"
                        + "(?:غيّري|غيري|غيّر|غير)\\s+اسمك\\s+"
                        + "(?:ل|إلى|الى)?\\s*(.+)$",
        };
        for (String p : patterns) {
            Matcher m = Pattern.compile(p,
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                    .matcher(s);
            if (m.matches()) {
                String candidate = m.group(1).trim()
                        .replaceFirst("^(?:هو|هي)\\s+", "")
                        .replaceFirst("\\s+(?:من\\s+هلا|من\\s+الآن|"
                                + "من\\s+اليوم).*$", "");
                String clean = sanitizeName(candidate);
                if (!clean.isEmpty()) return clean;
            }
        }
        return "";
    }

    static boolean isNameQuestion(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        return t.contains("شو اسمك") || t.contains("ايش اسمك")
                || t.contains("ما اسمك") || t.contains("اسمك شو")
                || t.contains("مين انت") || t.contains("مين انتي");
    }

    static final class Invocation {
        final boolean invoked;
        final String command;
        Invocation(boolean invoked, String command) {
            this.invoked = invoked;
            this.command = command == null ? "" : command.trim();
        }
    }

    /**
     * Strips «يا سبعة، …» / «سبعة …» / current custom name from the
     * start. The default name stays as an alias after renaming.
     */
    static Invocation stripInvocation(String raw, String currentName) {
        if (raw == null) return new Invocation(false, "");
        String s = raw.trim();
        List<String> names = new ArrayList<String>();
        String current = sanitizeName(currentName);
        if (!current.isEmpty()) names.add(current);
        if (!DEFAULT_NAME.equals(current)) names.add(DEFAULT_NAME);
        // Longest first so a two-word name wins over its first word.
        java.util.Collections.sort(names,
                new java.util.Comparator<String>() {
                    @Override public int compare(String a, String b) {
                        return b.length() - a.length();
                    }
                });
        for (String n : names) {
            String quoted = Pattern.quote(n);
            Pattern p = Pattern.compile(
                    "^(?:يا\\s+)?" + quoted
                            + "(?:\\s*[،,:؛\\-]\\s*|\\s+|$)(.*)$",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
                            | Pattern.DOTALL);
            Matcher m = p.matcher(s);
            if (m.matches()) {
                return new Invocation(true, m.group(1));
            }
            // Normalized spelling (ة/ه, hamza) from speech recognition.
            String normName = CommandParser.normalize(n);
            String normRaw = CommandParser.normalize(s);
            String[] prefixes = {"يا " + normName + " ",
                    normName + " ", "يا " + normName,
                    normName};
            for (String prefix : prefixes) {
                if (normRaw.equals(prefix.trim())) {
                    return new Invocation(true, "");
                }
                if (normRaw.startsWith(prefix)) {
                    // Map roughly back by word count.
                    int words = prefix.trim().split("\\s+").length;
                    String[] rawWords = s.split("\\s+", words + 1);
                    String rest = rawWords.length > words
                            ? rawWords[words] : "";
                    return new Invocation(true,
                            rest.replaceFirst("^[،,:؛\\-]+\\s*", ""));
                }
            }
        }
        return new Invocation(false, s);
    }

    /** v24 written greeting: natural, never self-introduces. */
    static String greeting(String name) {
        return "هلا أخوي، كيف حالك؟";
    }

    /** v24 voice-only greeting: «أنا <name>» is said only when
     *  the voice conversation opens, never in written chat. */
    static String voiceGreeting(String name) {
        return "هلا، أنا " + displayName(name)
                + ". كيف حالك اليوم؟";
    }

    /** Strip a formal self-introduction a model may prepend. */
    static String stripSelfIntro(String text, String name) {
        if (text == null) return "";
        String t = text.trim();
        String intro = "أنا " + displayName(name);
        int at = t.indexOf(intro);
        if (at >= 0 && at <= 14) {
            String rest = t.substring(at + intro.length());
            rest = rest.replaceFirst("^[،,.!؟?\\s]+", "");
            if (!rest.isEmpty()) return rest.trim();
        }
        return t;
    }

    static String renameReply(String name) {
        return "تمام، صار اسمي " + displayName(name)
                + ". ناديني هيك وبرد عليك.";
    }

    static String nameReply(String name) {
        return "اسمي " + displayName(name)
                + ". وإذا بدك تغيّره، قولّي: سمّي حالك وبعدها الاسم.";
    }

    static String displayName(String name) {
        String n = sanitizeName(name);
        return n.isEmpty() ? DEFAULT_NAME : n;
    }

    /** Short natural acknowledgement while work starts. */
    static String ack(String task) {
        String[] acks = {
                "حاضرة، عم اشتغل عليها.",
                "تمام، لحظة وحدة.",
                "ماشي، بلّشت فيها.",
                "أكيد، عم بنفّذ هلا.",
                "طيب، خلّيها عليّ.",
        };
        int h = task == null ? 0 : Math.abs(task.hashCode());
        return acks[h % acks.length];
    }

    /**
     * Turns a log/result into something a person would say: short,
     * Levantine, no emoji/markdown/bullets/URLs/long lists.
     */
    static String humanizeSpoken(String text) {
        if (text == null) return "";
        String s = text;
        s = s.replaceAll("https?://\\S+", "");
        s = s.replaceAll("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]", "");
        s = s.replaceAll("[✅✔🗂▶⏸⛔⚠️✋🗣🎤🧑🤖🚀🧠📱🔔⏳↻🫧🙈⚙️🔇🔒🧪🔑]", "");
        s = s.replaceAll("(?m)^\\s*[•\\-–—*]\\s*", "");
        s = s.replace("**", "").replace("__", "")
                .replace("`", "").replace("#", "");
        s = s.replaceAll("(?i)\\bMZOU/7 AI\\b", "أنا");
        s = s.replace("تم بنجاح", "خلصت")
                .replace("تمت العملية بنجاح", "خلصت")
                .replace("يرجى", "لو سمحت")
                .replace("قم بـ", "")
                .replace("في الوقت الحالي", "هلا")
                .replace("الآن", "هلا")
                .replace("سوف", "رح")
                .replace("لقد", "")
                .replace("طلبت فتح", "فتحت")
                .replace("الظهور غير متحقق منه", "إذا ما ظهر قدامك قولّي")
                .replace("غير متحقق منه", "مش متأكدة إنه ظهر");
        s = s.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("^[:،,؛\\-\\s]+", "").trim();
        if (s.isEmpty()) return "";
        List<String> sentences = VoiceSpeed.splitSentences(s, 180);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < sentences.size() && i < 2; i++) {
            String sentence = sentences.get(i).trim();
            if (out.length() + sentence.length() > 230 && i > 0) break;
            if (out.length() > 0) out.append(' ');
            out.append(sentence);
        }
        String spoken = out.toString().trim();
        if (!spoken.isEmpty()
                && ".؟!…".indexOf(spoken.charAt(spoken.length() - 1)) < 0) {
            spoken += ".";
        }
        return spoken;
    }

    static String completionSpoken(String summary) {
        String s = humanizeSpoken(summary);
        if (s.isEmpty()) return "خلصت.";
        String norm = CommandParser.normalize(s);
        if (norm.startsWith("خلصت") || norm.startsWith("تمام")
                || norm.startsWith("جاهز")) {
            return s;
        }
        return "خلصت. " + s;
    }

    static String failureSpoken(String summary) {
        String s = humanizeSpoken(summary);
        if (s.isEmpty()) {
            return "ما زبطت معي هالمرة. جرّب تقولّي إياها بطريقة ثانية.";
        }
        String norm = CommandParser.normalize(s);
        if (norm.startsWith("ما قدرت") || norm.startsWith("ما زبطت")
                || norm.startsWith("وقف")) {
            return s;
        }
        return "ما زبطت معي هالمرة. " + s;
    }

    /** Persona instruction for model prompts (name + dialect + brevity). */
    static String systemPersona(String name) {
        return "شخصيتك اسمها «" + displayName(name)
                + "». احكي مثل إنسانة قريبة بلهجة شامية/أردنية "
                + "طبيعية: جمل قصيرة، إقرار سريع، سؤال متابعة بس "
                + "عند الحاجة، وبلا قوالب روبوتية أو قوائم طويلة "
                + "منطوقة. إذا ناداك المستخدم باسمك فهو بيخاطبك "
                + "أنت. تذكّر سياق المحادثة القريب، وصحّح فهمك "
                + "إذا قاطعك أو عدّل الطلب. لا تقدّم نفسك "
                + "أبداً ولا تبدأ بـ«مرحباً أنا»؛ احكي طبيعياً "
                + "مثل صديق: «هلا أخوي، كيف حالك». لا تدّعِ "
                + "إنجازاً قبل "
                + "التحقق الفعلي؛ عند الانتهاء قل باختصار شو صار، "
                + "وعند الفشل قل السبب والبديل.";
    }

    // ------------------------------------------------------------------
    // Small local conversation memory (device only, redacted digits)
    // ------------------------------------------------------------------

    static void recordExchange(Context ctx, String user,
                               String assistant) {
        if (ctx == null) return;
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(
                    PREFS, Context.MODE_PRIVATE);
            String old = prefs.getString(KEY_CONTEXT, "");
            List<String> lines = new ArrayList<String>();
            if (old != null && !old.trim().isEmpty()) {
                for (String line : old.split("\n")) {
                    if (!line.trim().isEmpty()) lines.add(line.trim());
                }
            }
            if (user != null && !user.trim().isEmpty()) {
                lines.add("المستخدم: " + clip(redact(user), 170));
            }
            if (assistant != null && !assistant.trim().isEmpty()) {
                lines.add("أنت: " + clip(redact(assistant), 170));
            }
            while (lines.size() > 10) lines.remove(0);
            StringBuilder sb = new StringBuilder();
            for (String line : lines) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
            prefs.edit().putString(KEY_CONTEXT, sb.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static String recentContext(Context ctx) {
        if (ctx == null) return "";
        try {
            String s = ctx.getSharedPreferences(
                    PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_CONTEXT, "");
            return s == null ? "" : s.trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String redact(String s) {
        return s == null ? ""
                : s.replaceAll("\\+?[0-9][0-9\\s-]{6,}[0-9]",
                        "[رقم محذوف]");
    }

    private static String clip(String s, int max) {
        String clean = s.replaceAll("\\s+", " ").trim();
        return clean.length() <= max ? clean
                : clean.substring(0, max).trim() + "…";
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
