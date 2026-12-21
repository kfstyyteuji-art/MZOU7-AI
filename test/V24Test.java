package com.teuji.mzou7agent;

/** v24: natural written replies, voice-only self-intro. */
public class V24Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }
    public static void main(String[] args) {
        String g = AssistantPersona.greeting("سيري");
        check("written greeting natural", g.contains("هلا أخوي"));
        check("written greeting no self-intro",
                !g.contains("أنا سيري") && !g.contains("مرحب"));
        String local = ChatReply.localReply("مرحبا", "سيري");
        check("local hello no self-intro",
                !local.contains("أنا سيري"));
        String vg = AssistantPersona.voiceGreeting("سيري");
        check("voice greeting says name",
                vg.contains("أنا سيري"));
        check("strip model intro",
                AssistantPersona.stripSelfIntro(
                        "مرحباً، أنا سيري. كيف أقدر أساعدك؟",
                        "سيري").startsWith("كيف"));
        check("strip bare intro",
                AssistantPersona.stripSelfIntro(
                        "أنا سيري، هلا فيك", "سيري")
                        .startsWith("هلا"));
        check("keep normal text",
                AssistantPersona.stripSelfIntro(
                        "هلا أخوي، تمام؟", "سيري")
                        .equals("هلا أخوي، تمام؟"));
        check("persona forbids intro",
                AssistantPersona.systemPersona("سيري")
                        .contains("لا تقدّم نفسك"));
        ChatHistoryLogic.Conversation c =
                new ChatHistoryLogic.Conversation();
        c.startedAt = 123L; c.title = "محادثتي";
        c.pinned = true; c.archived = true;
        c.add("هلا", 0, "image|u");
        ChatHistoryLogic.Conversation back =
                ChatHistoryLogic.decode(
                        ChatHistoryLogic.encode(c));
        check("title/pin/archive survive",
                "محادثتي".equals(back.titleAr())
                        && back.pinned && back.archived
                        && back.texts.size() == 1);
        ChatHistoryLogic.Conversation old =
                ChatHistoryLogic.decode(
                        "V23 5\n0:3:هلا0:");
        check("v23 decode compat", old.texts.size() == 1);
        System.out.println("V24Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
