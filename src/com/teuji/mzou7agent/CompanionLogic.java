package com.teuji.mzou7agent;

/**
 * v30: phone-side coding + PC companion, by natural speech
 * only (no buttons). Android is the home platform; the PC
 * companion is a single self-contained web file the user
 * downloads from inside the app and opens in any desktop
 * browser. Honest limits live in the replies, never hidden.
 * Pure Java, unit-tested.
 */
final class CompanionLogic {

    private CompanionLogic() {}

    enum Action { NONE, PC_COMPANION, OPEN_EDITOR, PREVIEW,
            EXPORT }

    private static boolean any(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    static Action detect(String raw) {
        String t = " " + CommandParser.normalize(raw) + " ";
        boolean pc = any(t, "كمبيوتر", " pc ", "ويندوز",
                "windows", "سطح المكتب", "لابتوب", "ديسكتوب");
        if (pc && any(t, "نسخه", "مرافق", "نزل", "تنزيل",
                "اعمل", "بدي", "ابعت", "شارك", "حزمه",
                "تطبيق")) {
            return Action.PC_COMPANION;
        }
        boolean project = any(t, "المشروع", "مشروعي", "الكود",
                "اللعبه", "الموقع", "الملف", "شغلي");
        if (any(t, "محرر") && any(t, "افتح", "برمج", "اكتب",
                "عدل", "المثبت", "الهاتف", "الجوال")) {
            return Action.OPEN_EDITOR;
        }
        if (project && any(t, "عاين", "معاينه", "شغل",
                "شغّل", "جرب", "افتح")) {
            return Action.PREVIEW;
        }
        if (project && any(t, "صدر", "تصدير", "شارك",
                "ابعت", "نزل")) {
            return Action.EXPORT;
        }
        return Action.NONE;
    }

    /** Known real code editors on Android (package ids). */
    static final String[][] EDITORS = {
        {"com.foxdebug.acodefree", "Acode"},
        {"com.foxdebug.acode", "Acode Pro"},
        {"io.spck", "Spck Editor"},
        {"com.paprbit.dcoder", "Dcoder"},
        {"com.termux", "Termux"},
        {"com.rhmsoft.edit", "QuickEdit"},
        {"org.codinguser.androidcoding", "Android Coding"},
        {"com.aide.ui", "AIDE"},
    };

    static boolean previewable(String fileName) {
        if (fileName == null) return false;
        String n = fileName.toLowerCase(
                java.util.Locale.ROOT);
        return n.endsWith(".html") || n.endsWith(".htm");
    }

    static String pcReplyAr(String fileName) {
        return "جهزت نسخة الكمبيوتر المرافقة: ملف واحد "
                + fileName + ". ابعته لكمبيوترك (واتساب/بريد/"
                + "كابل) وافتحه بأي متصفح، وبيشتغل محادثة "
                + "وكتابة كود ومعاينة HTML. بصدق: هي تطبيق "
                + "ويب مرافق مش برنامج ويندوز أصلي مثبّت، "
                + "وما بيتحكم بكمبيوترك ولا بيشوف شاشته؛ "
                + "التحكم الكامل بيضل على هاتفك الأندرويد "
                + "هون. بيحتاج إنترنت للردود.";
    }

    static String noEditorAr() {
        return "ما لقيت محرر كود مثبّت على هاتفك. بقدر "
                + "أفتحلك صفحة Acode الرسمية على Google "
                + "Play تنزّله بنفسك، وبعدها قولّي «افتح "
                + "المشروع بمحرر» وبفتحه فيه مباشرة. ما "
                + "بنزّل شي من وراك.";
    }

    static String noProjectAr() {
        return "ما في مشروع محفوظ بعد. قولّي شو أبرمجلك "
                + "أولاً، وبعد التسليم بقدر أعاينه وأفتحه "
                + "بمحرر وأصدّره.";
    }

    /**
     * The PC companion: one HTML file, Arabic RTL, white/
     * black, chat via the same free no-key route the phone
     * uses, plus an HTML preview pane. No emoji, MASS name.
     */
    static String companionHtml() {
        return "<!DOCTYPE html>\n<html lang=\"ar\" dir=\"rtl\">"
            + "<head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "<title>MZOU/7 AI — مرافق الكمبيوتر</title>"
            + "<style>body{font-family:system-ui,sans-serif;margin:0;"
            + "background:#fff;color:#111;display:flex;flex-direction:column;height:100vh}"
            + "@media(prefers-color-scheme:dark){body{background:#000;color:#f5f5f5}}"
            + "header{padding:14px 18px;border-bottom:1px solid #8884;"
            + "display:flex;justify-content:space-between;align-items:center}"
            + "#log{flex:1;overflow:auto;padding:18px;max-width:820px;"
            + "width:100%;margin:auto;box-sizing:border-box}"
            + ".me{background:#111;color:#fff;border-radius:18px;"
            + "padding:10px 14px;margin:8px 0 8px auto;max-width:75%;width:fit-content}"
            + "@media(prefers-color-scheme:dark){.me{background:#f5f5f5;color:#000}}"
            + ".ai{padding:10px 4px;margin:8px 0;white-space:pre-wrap;line-height:1.7}"
            + "pre{background:#8882;border-radius:12px;padding:12px;overflow:auto;direction:ltr;text-align:left}"
            + "footer{display:flex;gap:8px;padding:14px;max-width:820px;width:100%;margin:auto;box-sizing:border-box}"
            + "input{flex:1;border:1px solid #8886;border-radius:999px;padding:12px 16px;font-size:16px;background:transparent;color:inherit}"
            + "button{border:0;border-radius:999px;padding:12px 20px;background:#111;color:#fff;cursor:pointer}"
            + "@media(prefers-color-scheme:dark){button{background:#f5f5f5;color:#000}}"
            + "iframe{width:100%;height:420px;border:1px solid #8884;border-radius:12px;background:#fff}"
            + "</style></head><body>"
            + "<header><b>MZOU/7 AI</b><span>مرافق الكمبيوتر — MASS</span></header>"
            + "<div id=\"log\"><div class=\"ai\">مرحباً بك. أنا هنا للمساعدة بهدوء. "
            + "اكتب أي شيء، أو اطلب كوداً وبعاينلك HTML هون.</div></div>"
            + "<footer><input id=\"q\" placeholder=\"اسألني أي شيء\">"
            + "<button id=\"send\">إرسال</button></footer>"
            + "<script>var log=document.getElementById('log'),"
            + "q=document.getElementById('q'),hist=[];"
            + "function add(cls,txt){var d=document.createElement('div');"
            + "d.className=cls;d.textContent=txt;log.appendChild(d);"
            + "log.scrollTop=log.scrollHeight;return d;}"
            + "function render(txt){var d=add('ai','');"
            + "var parts=txt.split(/```(?:html)?/);"
            + "parts.forEach(function(p,i){if(i%2===1){"
            + "var pre=document.createElement('pre');pre.textContent=p.trim();d.appendChild(pre);"
            + "if(/<html|<!DOCTYPE/i.test(p)){var f=document.createElement('iframe');"
            + "f.srcdoc=p;f.title='معاينة';d.appendChild(f);}}"
            + "else if(p.trim()){var s=document.createElement('div');"
            + "s.textContent=p.trim();d.appendChild(s);}});"
            + "log.scrollTop=log.scrollHeight;}"
            + "async function ask(){var t=q.value.trim();if(!t)return;"
            + "q.value='';add('me',t);hist.push({role:'user',content:t});"
            + "var wait=add('ai','بفكر…');"
            + "try{var r=await fetch('https://text.pollinations.ai/openai',{"
            + "method:'POST',headers:{'Content-Type':'application/json'},"
            + "body:JSON.stringify({model:'openai',messages:"
            + "[{role:'system',content:'أنت MZOU/7 AI من شركة MASS. رد بالعربية بلهجة المستخدم، باختصار وصدق. إذا طلب كود HTML أعطه كاملاً داخل كتلة كود.'}]"
            + ".concat(hist.slice(-12))})});"
            + "var j=await r.json();"
            + "var txt=(j.choices&&j.choices[0]&&j.choices[0].message.content)||'ما وصل رد، جرّب بعد شوي.';"
            + "wait.remove();hist.push({role:'assistant',content:txt});render(txt);}"
            + "catch(e){wait.textContent='ما قدرت أوصل للخدمة. تأكد من الإنترنت وجرّب تاني.';}}"
            + "document.getElementById('send').onclick=ask;"
            + "q.addEventListener('keydown',function(e){if(e.key==='Enter')ask();});"
            + "</script></body></html>\n";
    }
}
