package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.List;

/**
 * v21 regression tests: the voice conversation belongs to the app.
 * User report: starting a voice conversation opened Google's
 * conversation/recognizer UI. Policy: listening/speaking always
 * stay in-app; no consent -> in-app consent ask; refusal/failure
 * -> clear message + typing. Never a Google/system path.
 */
public class V21Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // Listening paths
        check("listen with consent+mic is in-app",
                VoicePathPolicy.listenPath(true, true)
                        == VoicePathPolicy.Path.IN_APP);
        check("listen without consent asks in-app consent",
                VoicePathPolicy.listenPath(false, true)
                        == VoicePathPolicy.Path.ASK_CONSENT);
        check("listen without mic is typing only",
                VoicePathPolicy.listenPath(true, false)
                        == VoicePathPolicy.Path.TYPING_ONLY);
        check("listen without consent+mic is typing only",
                VoicePathPolicy.listenPath(false, false)
                        == VoicePathPolicy.Path.TYPING_ONLY);

        // Speaking paths
        check("speak with consent is in-app",
                VoicePathPolicy.speakPath(true)
                        == VoicePathPolicy.Path.IN_APP);
        check("speak without consent asks consent, not Google TTS",
                VoicePathPolicy.speakPath(false)
                        == VoicePathPolicy.Path.ASK_CONSENT);

        // Failure never falls back to Google
        check("after failure is typing only",
                VoicePathPolicy.afterFailure()
                        == VoicePathPolicy.Path.TYPING_ONLY);

        // Legacy saved orders cannot resurrect the system recognizer
        List<String> cleaned = VoicePathPolicy.sanitizeSttOrder(
                Arrays.asList("system", "kilo", "google", "ovh"));
        check("system/google stripped from stt order",
                cleaned.equals(Arrays.asList("kilo", "ovh")));
        check("system-only order becomes app providers",
                VoicePathPolicy.sanitizeSttOrder(
                        Arrays.asList("system"))
                        .equals(Arrays.asList("kilo", "ovh")));
        check("empty order defaults to app providers",
                VoicePathPolicy.sanitizeSttOrder(null)
                        .equals(Arrays.asList("kilo", "ovh")));
        check("duplicates removed",
                VoicePathPolicy.sanitizeSttOrder(
                        Arrays.asList("kilo", "kilo", "ovh"))
                        .equals(Arrays.asList("kilo", "ovh")));

        // Honest Arabic copy: in-app, no Google, typing offered
        check("consent message says no Google",
                VoicePathPolicy.consentMessageAr()
                        .contains("بدون واجهة أو محرك Google"));
        check("consent message offers typing on refusal",
                VoicePathPolicy.consentMessageAr()
                        .contains("بتكتب طلبك كتابة"));
        check("declined message offers typing",
                VoicePathPolicy.declinedMessageAr()
                        .contains("اكتب طلبك"));
        check("failure message offers typing",
                VoicePathPolicy.failureMessageAr("انقطع النت.")
                        .contains("اكتب طلبك كتابة"));
        check("failure message keeps the reason",
                VoicePathPolicy.failureMessageAr("انقطع النت.")
                        .contains("انقطع النت."));
        check("no-consent speak message is clear",
                VoicePathPolicy.noConsentSpeakAr()
                        .contains("لسا مش مفعّلة"));

        System.out.println("V21Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
