package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v30 programming brain: professional code with self-check.
 * Pure logic, no Android imports, unit-tested. No feature
 * buttons anywhere: invoked only by natural speech, and every
 * delivered project records a lesson in the learning memory
 * so the engine improves over time.
 *
 * Self-check before delivery: balanced delimiters (string/
 * comment aware), no placeholders/TODO/lorem, required parts
 * per project kind, no leaked keys. Failing code goes back
 * to the model for automatic repair (up to 2 rounds) and is
 * re-checked; only passing code is delivered, with honest
 * limits for what cannot run on the phone.
 */
final class CodeCraft {

    private CodeCraft() {}

    enum Kind { GAME3D, WEB, APP, API, SNIPPET, NONE }

    /** Explicit code/template/API ask by natural speech. */
    static Kind detect(String raw) {
        if (raw == null) return Kind.NONE;
        String t = CommandParser.normalize(raw);
        boolean api = contains(t, "api", "ربط خدمه",
                "ربط موقع", "مفتاح وصول");
        boolean code = contains(t, "كود", "برمجلي",
                "برمج لي", "اكتبلي برنامج", "قالب",
                "سكريبت", "داله", "function", "code");
        boolean game3d = contains(t, "لعبه 3d", "لعبة 3d",
                "لعبه ثلاثيه", "لعبة ثلاثية", "three.js",
                "مجسمات");
        if (api && (code || contains(t, "اربط", "ربط",
                "استعمل", "استخدم"))) return Kind.API;
        if (game3d && (code || contains(t, "قالب",
                "اصنع", "اعمل", "سوي"))) return Kind.GAME3D;
        if (!code) return Kind.NONE;
        if (contains(t, "موقع", "ويب", "html", "صفحه",
                "صفحة")) return Kind.WEB;
        if (contains(t, "تطبيق", "اندرويد", "android",
                "kotlin", "java")) return Kind.APP;
        if (contains(t, "لعبه", "لعبة")) return Kind.GAME3D;
        return Kind.SNIPPET;
    }

    static String fileNameFor(Kind kind) {
        switch (kind) {
            case GAME3D: return "mzou7-game3d.html";
            case WEB: return "mzou7-web.html";
            case APP: return "MainActivity.kt";
            case API: return "mzou7-api.html";
            default: return "mzou7-code.txt";
        }
    }

    static String systemPrompt(Kind kind) {
        return "أنت مهندس برمجيات محترف في محرك Lover Up. "
                + "اكتب كوداً كاملاً شغالاً من أول مرة، بلا "
                + "أخطاء نحوية، بلا placeholders وبلا TODO "
                + "وبلا شرح داخل الكود إلا تعليقات قصيرة. "
                + "سلّم ملفاً واحداً كاملاً داخل كتلة كود "
                + "واحدة، ثم سطرين: كيف يشتغل، وحدوده. "
                + "لا تضع أي مفتاح API حقيقي؛ استعمل متغير "
                + "API_KEY يضعه المستخدم بنفسه. نوع المشروع: "
                + kind.name() + ".";
    }

    /** Extract the first fenced code block, else whole text. */
    static String extractCode(String reply) {
        if (reply == null) return "";
        int start = reply.indexOf("```");
        if (start < 0) return reply.trim();
        int nl = reply.indexOf('\n', start);
        int end = reply.indexOf("```", nl < 0 ? start + 3 : nl);
        if (nl < 0 || end < 0) return reply.trim();
        return reply.substring(nl + 1, end).trim();
    }

    static final class Check {
        final List<String> problems = new ArrayList<String>();
        boolean ok() { return problems.isEmpty(); }
        String describeAr() {
            if (ok()) return "فحص ذاتي: ناجح";
            StringBuilder sb = new StringBuilder(
                    "فحص ذاتي: وجدت ");
            for (int i = 0; i < problems.size(); i++) {
                if (i > 0) sb.append("، ");
                sb.append(problems.get(i));
            }
            return sb.toString();
        }
    }

    /** Static self-check run before any delivery. */
    static Check check(Kind kind, String code) {
        Check c = new Check();
        if (code == null || code.trim().length() < 40) {
            c.problems.add("الكود قصير أو فارغ");
            return c;
        }
        String low = code.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("todo") || low.contains("lorem")
                || low.contains("placeholder text")
                || low.contains("your code here")
                || code.contains("...")) {
            c.problems.add("فيه أجزاء ناقصة أو placeholder");
        }
        if (low.contains("sk-") || low.contains("api_key = \"")
                && !low.contains("api_key = \"\"")
                && !low.contains("your")) {
            c.problems.add("مفتاح مكتوب داخل الكود");
        }
        if (!balanced(code)) {
            c.problems.add("أقواس غير متوازنة");
        }
        switch (kind) {
            case GAME3D:
                if (!low.contains("three") && !low.contains(
                        "canvas")) {
                    c.problems.add("ما فيه مشهد 3D أو canvas");
                }
                if (!low.contains("requestanimationframe")
                        && !low.contains("animate")) {
                    c.problems.add("ما فيه حلقة حركة");
                }
                break;
            case WEB:
            case API:
                if (!low.contains("<html")
                        && !low.contains("<!doctype")) {
                    c.problems.add("مو صفحة HTML كاملة");
                }
                if (kind == Kind.API
                        && !low.contains("fetch(")) {
                    c.problems.add("ما فيه نداء API فعلي");
                }
                break;
            case APP:
                if (!low.contains("class ")
                        && !low.contains("fun ")
                        && !low.contains("void ")) {
                    c.problems.add("ما فيه بنية تطبيق واضحة");
                }
                break;
            default:
                break;
        }
        return c;
    }

    /** Delimiter balance ignoring strings and line comments. */
    static boolean balanced(String code) {
        java.util.Deque<Character> stack =
                new java.util.ArrayDeque<Character>();
        boolean inStr = false, inTpl = false, inLine = false;
        char quote = 0;
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            char next = i + 1 < code.length()
                    ? code.charAt(i + 1) : 0;
            if (inLine) {
                if (ch == '\n') inLine = false;
                continue;
            }
            if (inStr) {
                if (ch == '\\') { i++; continue; }
                if (ch == quote) inStr = false;
                continue;
            }
            if (inTpl) {
                if (ch == '\\') { i++; continue; }
                if (ch == '`') inTpl = false;
                continue;
            }
            if (ch == '/' && next == '/') { inLine = true; continue; }
            if (ch == '"' || ch == '\'') {
                inStr = true; quote = ch; continue;
            }
            if (ch == '`') { inTpl = true; continue; }
            if (ch == '(' || ch == '{' || ch == '[') {
                stack.push(ch);
            } else if (ch == ')' || ch == '}' || ch == ']') {
                if (stack.isEmpty()) return false;
                char open = stack.pop();
                if ((ch == ')' && open != '(')
                        || (ch == '}' && open != '{')
                        || (ch == ']' && open != '[')) {
                    return false;
                }
            }
        }
        return stack.isEmpty() && !inStr && !inTpl;
    }

    /** Repair prompt for the automatic fix loop. */
    static String repairPrompt(String code, Check check) {
        return "هاد الكود فشل بالفحص الذاتي: "
                + check.describeAr()
                + ". صلّحه كاملاً وسلّم النسخة المصححة "
                + "داخل كتلة كود واحدة بلا شرح طويل:\n```\n"
                + code + "\n```";
    }

    /**
     * Tested ready templates. The 3D game is a complete
     * single-file Three.js scene: lit ground, strong solid
     * models (hero, trees, coins), WASD + touch joystick,
     * score. The web template is a complete app shell.
     * Both pass check() in unit tests.
     */
    static String template(Kind kind, String title) {
        String safeTitle = title == null || title.trim().isEmpty()
                ? "MZOU/7" : title.trim()
                        .replace("<", "").replace(">", "");
        if (kind == Kind.GAME3D) return game3dTemplate(safeTitle);
        if (kind == Kind.WEB || kind == Kind.API) {
            return webTemplate(safeTitle, kind == Kind.API);
        }
        return "";
    }

    private static String game3dTemplate(String title) {
        return "<!DOCTYPE html>\n<html lang=\"ar\" dir=\"rtl\">\n"
            + "<head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,"
            + "initial-scale=1,maximum-scale=1,user-scalable=no\">"
            + "<title>" + title + "</title>"
            + "<style>body{margin:0;overflow:hidden;background:#0b0f1a;"
            + "font-family:sans-serif}#hud{position:fixed;top:12px;"
            + "right:12px;color:#fff;background:rgba(0,0,0,.45);"
            + "padding:8px 14px;border-radius:999px;font-weight:bold}"
            + "#joy{position:fixed;bottom:24px;left:24px;width:110px;"
            + "height:110px;border-radius:50%;background:rgba(255,255,255,.14)}"
            + "#stick{position:absolute;left:35px;top:35px;width:40px;"
            + "height:40px;border-radius:50%;background:#c68b59}</style>"
            + "<script src=\"https://unpkg.com/three@0.160.0/build/"
            + "three.min.js\"></script></head><body>"
            + "<div id=\"hud\">النقاط: <span id=\"score\">0</span></div>"
            + "<div id=\"joy\"><div id=\"stick\"></div></div>"
            + "<script>\n"
            + "const scene=new THREE.Scene();"
            + "scene.background=new THREE.Color(0x87b5d9);"
            + "scene.fog=new THREE.Fog(0x87b5d9,30,90);\n"
            + "const camera=new THREE.PerspectiveCamera(60,"
            + "innerWidth/innerHeight,0.1,200);\n"
            + "const renderer=new THREE.WebGLRenderer({antialias:true});"
            + "renderer.setSize(innerWidth,innerHeight);"
            + "renderer.shadowMap.enabled=true;"
            + "document.body.appendChild(renderer.domElement);\n"
            + "scene.add(new THREE.HemisphereLight(0xffffff,0x446644,0.9));"
            + "const sun=new THREE.DirectionalLight(0xffffff,1.6);"
            + "sun.position.set(18,30,12);sun.castShadow=true;"
            + "scene.add(sun);\n"
            + "const ground=new THREE.Mesh(new THREE.CircleGeometry(45,48),"
            + "new THREE.MeshStandardMaterial({color:0x4d9b57}));"
            + "ground.rotation.x=-Math.PI/2;ground.receiveShadow=true;"
            + "scene.add(ground);\n"
            + "function box(w,h,d,color,x,y,z){const m=new THREE.Mesh("
            + "new THREE.BoxGeometry(w,h,d),new THREE.MeshStandardMaterial("
            + "{color:color,roughness:0.55}));m.position.set(x,y,z);"
            + "m.castShadow=true;scene.add(m);return m;}\n"
            + "const hero=new THREE.Group();"
            + "const body=new THREE.Mesh(new THREE.CapsuleGeometry(0.55,0.9,6,14),"
            + "new THREE.MeshStandardMaterial({color:0xc68b59,roughness:0.4}));"
            + "body.position.y=1.05;body.castShadow=true;hero.add(body);"
            + "const head=new THREE.Mesh(new THREE.SphereGeometry(0.48,24,18),"
            + "new THREE.MeshStandardMaterial({color:0xf2c79b,roughness:0.35}));"
            + "head.position.y=2.15;head.castShadow=true;hero.add(head);"
            + "scene.add(hero);\n"
            + "for(let i=0;i<26;i++){const a=Math.random()*Math.PI*2;"
            + "const r=9+Math.random()*32;const x=Math.cos(a)*r;"
            + "const z=Math.sin(a)*r;"
            + "box(0.5,2.2,0.5,0x7a4a21,x,1.1,z);"
            + "const top=new THREE.Mesh(new THREE.ConeGeometry(1.5,3.4,10),"
            + "new THREE.MeshStandardMaterial({color:0x2e7d46}));"
            + "top.position.set(x,3.8,z);top.castShadow=true;"
            + "scene.add(top);}\n"
            + "const coins=[];"
            + "for(let i=0;i<18;i++){const coin=new THREE.Mesh("
            + "new THREE.CylinderGeometry(0.45,0.45,0.12,24),"
            + "new THREE.MeshStandardMaterial({color:0xffd34d,"
            + "metalness:0.75,roughness:0.25}));"
            + "coin.rotation.x=Math.PI/2;"
            + "coin.position.set((Math.random()-0.5)*56,0.8,"
            + "(Math.random()-0.5)*56);scene.add(coin);"
            + "coins.push(coin);}\n"
            + "const keys={};addEventListener('keydown',e=>keys[e.key.toLowerCase()]=true);"
            + "addEventListener('keyup',e=>keys[e.key.toLowerCase()]=false);\n"
            + "let joyX=0,joyY=0;const joy=document.getElementById('joy');"
            + "const stick=document.getElementById('stick');"
            + "function joyMove(e){const r=joy.getBoundingClientRect();"
            + "const t=e.touches?e.touches[0]:e;"
            + "let dx=t.clientX-(r.left+55),dy=t.clientY-(r.top+55);"
            + "const len=Math.hypot(dx,dy)||1;const cap=Math.min(len,38);"
            + "dx=dx/len*cap;dy=dy/len*cap;joyX=dx/38;joyY=dy/38;"
            + "stick.style.transform='translate('+dx+'px,'+dy+'px)';}"
            + "joy.addEventListener('touchstart',joyMove);"
            + "joy.addEventListener('touchmove',e=>{e.preventDefault();joyMove(e);});"
            + "joy.addEventListener('touchend',()=>{joyX=0;joyY=0;"
            + "stick.style.transform='';});\n"
            + "let score=0;const clock=new THREE.Clock();\n"
            + "function animate(){requestAnimationFrame(animate);"
            + "const dt=Math.min(clock.getDelta(),0.05);"
            + "let mx=joyX,mz=joyY;"
            + "if(keys['a']||keys['arrowleft'])mx-=1;"
            + "if(keys['d']||keys['arrowright'])mx+=1;"
            + "if(keys['w']||keys['arrowup'])mz-=1;"
            + "if(keys['s']||keys['arrowdown'])mz+=1;"
            + "const len=Math.hypot(mx,mz);"
            + "if(len>0.05){mx/=Math.max(len,1);mz/=Math.max(len,1);"
            + "hero.position.x=Math.max(-42,Math.min(42,hero.position.x+mx*9*dt));"
            + "hero.position.z=Math.max(-42,Math.min(42,hero.position.z+mz*9*dt));"
            + "hero.rotation.y=Math.atan2(mx,mz);"
            + "hero.position.y=Math.abs(Math.sin(performance.now()/130))*0.14;}"
            + "for(const coin of coins){if(!coin.visible)continue;"
            + "coin.rotation.z+=dt*3;"
            + "if(hero.position.distanceTo(coin.position)<1.25){"
            + "coin.visible=false;score++;"
            + "document.getElementById('score').textContent=score;}}"
            + "camera.position.set(hero.position.x,13,hero.position.z+15);"
            + "camera.lookAt(hero.position.x,1,hero.position.z);"
            + "renderer.render(scene,camera);}\n"
            + "animate();"
            + "addEventListener('resize',()=>{camera.aspect=innerWidth/innerHeight;"
            + "camera.updateProjectionMatrix();"
            + "renderer.setSize(innerWidth,innerHeight);});\n"
            + "</script></body></html>";
    }

    private static String webTemplate(String title, boolean api) {
        return "<!DOCTYPE html>\n<html lang=\"ar\" dir=\"rtl\">\n"
            + "<head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,"
            + "initial-scale=1\"><title>" + title + "</title>"
            + "<style>body{margin:0;font-family:sans-serif;"
            + "background:#f7f2ea;color:#1d1712}"
            + "main{max-width:720px;margin:auto;padding:24px}"
            + ".card{background:#fff;border-radius:20px;padding:20px;"
            + "box-shadow:0 10px 30px rgba(0,0,0,.08)}"
            + "button{background:#a96a38;color:#fff;border:0;"
            + "border-radius:999px;padding:12px 22px;font-weight:bold}"
            + "input{width:100%;padding:12px;border:1px solid #e4d3bc;"
            + "border-radius:14px;box-sizing:border-box}</style></head>"
            + "<body><main><h1>" + title + "</h1>"
            + "<section class=\"card\"><p id=\"out\">جاهز.</p>"
            + (api
                ? "<input id=\"q\" placeholder=\"اكتب طلبك\">"
                  + "<p><button id=\"go\">تنفيذ</button></p>"
                : "<button id=\"go\">ابدأ</button>")
            + "</section></main><script>\n"
            + (api
                ? "const API_KEY=''; // حط مفتاحك هنا بنفسك\n"
                  + "document.getElementById('go').onclick=async()=>{"
                  + "const out=document.getElementById('out');"
                  + "if(!API_KEY){out.textContent='حط مفتاح API "
                  + "بأول الكود وبعدين جرّب.';return;}"
                  + "out.textContent='عم بتصل…';"
                  + "try{const r=await fetch('https://api.example.com/search?q='"
                  + "+encodeURIComponent(document.getElementById('q').value),"
                  + "{headers:{Authorization:'Bearer '+API_KEY}});"
                  + "if(!r.ok)throw new Error('HTTP '+r.status);"
                  + "out.textContent=JSON.stringify(await r.json(),null,2);"
                  + "}catch(e){out.textContent='فشل الاتصال: '+e.message;}};\n"
                : "document.getElementById('go').onclick=()=>{"
                  + "document.getElementById('out').textContent="
                  + "'اشتغل. عدّل هالنص وبلّش مشروعك.';};\n")
            + "</script></body></html>";
    }

    static String runGuideAr(Kind kind) {
        switch (kind) {
            case GAME3D:
                return "التشغيل: افتح الملف بالمتصفح، حرّك بـWASD "
                        + "أو عصا اللمس واجمع العملات. بيحتاج "
                        + "إنترنت أول مرة لمكتبة 3D.";
            case WEB:
                return "التشغيل: افتح الملف بأي متصفح وبيشتغل "
                        + "فوراً.";
            case API:
                return "التشغيل: حط مفتاح API تبعك مكان "
                        + "API_KEY بأول الكود (بموافقتك وبس "
                        + "على جهازك)، وبعدين افتح الملف "
                        + "بالمتصفح. ما حطيت أي مفتاح من عندي.";
            case APP:
                return "التشغيل: حط الكود بمشروع أندرويد "
                        + "وابنيه من Android Studio؛ ما بقدر "
                        + "أبني APK كامل من هون، فهاد حدّ صادق.";
            default:
                return "التشغيل: انسخ الكود ببيئته المناسبة "
                        + "وشغّله؛ فحصته ساكناً وما شغّلته "
                        + "على هاتفك.";
        }
    }

    private static boolean contains(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) {
                return true;
            }
        }
        return false;
    }
}
