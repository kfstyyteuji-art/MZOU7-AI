package com.teuji.mzou7agent;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Tiny always-ready wake-name listener, separate from the full
 * engine. The engine/UI stay closed; only this small foreground
 * service waits for the enrolled name.
 *
 * Privacy/energy contract:
 *  - microphone audio is processed in memory only, in short VAD
 *    segments; nothing is recorded to disk or sent anywhere
 *    before the name is heard;
 *  - matching is local MFCC-template DTW (WakeWordEngine);
 *  - a permanent system notification is shown while listening
 *    (Android requirement) with an immediate stop action;
 *  - on wake it starts FloatingService, which replies and listens
 *    for the command, then sleeps again after idle;
 *  - force-stopping the app from Settings stops this too until
 *    the app is opened once (Android rule, stated in the UI).
 */
public class WakeListenerService extends Service {

    static final String ACTION_STOP = "mzou7.WAKE_STOP";
    static final String ACTION_START = "mzou7.WAKE_START";
    private static final int NOTIF_ID = 1414;
    private static final String CHANNEL = "mzou7_wake";

    private static volatile WakeListenerService instance;
    private volatile boolean running = false;
    private volatile boolean pausedForEngine = false;
    private Thread thread;
    private AudioRecord recorder;
    private final Handler handler = new Handler(Looper.getMainLooper());

    static boolean isRunning() {
        return instance != null && instance.running;
    }

    private static void recordError(Context ctx, String msg) {
        try {
            ctx.getSharedPreferences("mzou7_wake", Context.MODE_PRIVATE)
                    .edit().putString("last_error", msg).apply();
        } catch (Exception ignored) {}
    }

    static String lastError(Context ctx) {
        try {
            return ctx.getSharedPreferences("mzou7_wake",
                    Context.MODE_PRIVATE).getString("last_error", "");
        } catch (Exception e) { return ""; }
    }

    /**
     * v18 honest diagnosis: exactly why wake-by-name is or is not
     * listening, in plain Arabic, for the settings status line.
     */
    static String diagnoseAr(Context ctx) {
        String name = AssistantPersona.name(ctx);
        if (!WakeWordEngine.hasTemplatesFor(ctx, name)) {
            return "غير مفعّل: لسا ما علّمتني صوت الاسم «يا "
                    + name + "» (3 مرات). اضغط «علّمني صوت الاسم» "
                    + "بالشاشة الرئيسية وبعدين فعّل النداء.";
        }
        if (ctx.checkSelfPermission(
                Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            return "غير مفعّل: إذن الميكروفون مش ممنوح. امنحه "
                    + "من قسم الأذونات وبعدين فعّل النداء.";
        }
        if (!WakeWordEngine.enabled(ctx)) {
            return "غير مفعّل: المفتاح مطفأ. فعّله من هون وبسمع "
                    + "اسمك بس.";
        }
        if (isRunning()) {
            boolean batteryOk = WorkScheduler
                    .ignoringBatteryOptimizations(ctx);
            return "مفعّل ويسمع الاسم «يا " + name
                    + "» فقط؛ المحرك نايم حتى تناديه."
                    + (batteryOk ? ""
                            : " تنبيه: استثناء البطارية مش مفعّل، "
                                    + "فسامسونج ممكن يوقفه بالخلفية؛ "
                                    + "فعّله من زر إصلاح البطارية.");
        }
        String err = lastError(ctx);
        return "المفتاح مفعّل بس المستمع مش شغال هلا"
                + (err.isEmpty() ? "" : " (" + err + ")")
                + ". غالباً توفير بطارية سامسونج وقّفه: فعّل "
                + "استثناء البطارية، وإذا أغلقت التطبيق قسرياً "
                + "افتحه مرة وحدة وبعدين فعّل النداء من جديد.";
    }

    static boolean start(Context ctx) {
        String name = AssistantPersona.name(ctx);
        if (!WakeWordEngine.hasTemplatesFor(ctx, name)) {
            recordError(ctx, "صوت الاسم غير مُعلَّم بعد");
            return false;
        }
        if (ctx.checkSelfPermission(
                Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            recordError(ctx, "إذن الميكروفون غير ممنوح");
            return false;
        }
        if (!WakeWordEngine.enabled(ctx)) {
            recordError(ctx, "مفتاح النداء مطفأ");
            return false;
        }
        try {
            Intent i = new Intent(ctx, WakeListenerService.class);
            i.setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
            recordError(ctx, "");
            return true;
        } catch (Exception e) {
            recordError(ctx, "النظام رفض بدء المستمع: "
                    + e.getClass().getSimpleName());
            return false;
        }
    }

    static void stop(Context ctx) {
        WakeWordEngine.setEnabled(ctx, false);
        try {
            ctx.stopService(new Intent(ctx, WakeListenerService.class));
        } catch (Exception ignored) {
        }
    }

    /** Name changed: old templates no longer match the new name. */
    static void onNameChanged(Context ctx, String newName) {
        if (!WakeWordEngine.hasTemplatesFor(ctx, newName)) {
            WakeWordEngine.clearTemplates(ctx);
            WakeWordEngine.setEnabled(ctx, false);
            try {
                ctx.stopService(new Intent(ctx,
                        WakeListenerService.class));
            } catch (Exception ignored) {
            }
        }
    }

    static boolean isEnableCommand(String task) {
        String t = CommandParser.normalize(task == null ? "" : task);
        return t.contains("فعل النداء") || t.contains("شغل النداء")
                || t.contains("فعل نداء الاسم")
                || t.contains("اسمع اسمي")
                || t.contains("رد علي بس اناديك")
                || t.contains("ردي علي بس اناديكي");
    }

    static boolean isDisableCommand(String task) {
        String t = CommandParser.normalize(task == null ? "" : task);
        return t.contains("وقف النداء") || t.contains("اوقف النداء")
                || t.contains("طفي النداء")
                || t.contains("وقف مستمع النداء");
    }

    static String honestExplanationAr(String name) {
        return "حتى أرد عليك بس تناديني «يا " + name
                + "» والتطبيق مسكّر، لازم مستمع صغير يضل صاحي "
                + "لاسمك بس. المحرك والواجهة بيضلوا مسكّرين، "
                + "والمستمع ما بيبعت صوت لأي مكان وما بيحفظ كلام "
                + "قبل النداء؛ بيعالج مقاطع قصيرة بذاكرة الهاتف "
                + "وبيقارنها محلياً بصوت اسمك اللي علّمتني إياه. "
                + "استهلاكه أقل بكثير من المحرك الكامل، بس مش صفر. "
                + "أندرويد بيفرض إشعاراً ظاهراً طول ما هو شغال، "
                + "وفيه زر إيقاف فوري. سامسونج/توفير البطارية قد "
                + "يوقفانه؛ استثناء البطارية من الإعدادات بيساعد. "
                + "وإذا أغلقت التطبيق قسرياً من إعدادات أندرويد، "
                + "ما بقدر أرد حتى تفتحه مرة وحدة — هاي قاعدة نظام.";
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            WakeWordEngine.setEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        String name = AssistantPersona.name(this);
        if (!WakeWordEngine.enabled(this)
                || !WakeWordEngine.hasTemplatesFor(this, name)
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundNotification(name);
        if (!running) {
            running = true;
            thread = new Thread(new Runnable() {
                @Override public void run() {
                    listenLoop();
                }
            }, "mzou7-wake-listener");
            thread.setDaemon(true);
            thread.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (instance == this) instance = null;
        stopRecorder();
        if (thread != null) thread.interrupt();
        super.onDestroy();
    }

    private void startForegroundNotification(String name) {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "MZOU/7 AI — نداء الاسم",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("مستمع صغير لاسم النداء فقط");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("open_settings", true);
        PendingIntent openPi = PendingIntent.getActivity(this, 1414,
                open, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, WakeListenerService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1415,
                stop, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT
                >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setContentTitle(name + " عم تسمع اسمها بس")
                .setContentText("ناديني «يا " + name
                        + "» وبصحى وبرد. المحرك مسكّر هلا.")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(openPi)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        R.mipmap.ic_launcher,
                        "إيقاف النداء", stopPi).build());
        Notification notification = b.build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    private synchronized void stopRecorder() {
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
        }
    }

    private AudioRecord openRecorder() {
        int minBuf = AudioRecord.getMinBufferSize(
                WakeWordEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return null;
        int[] sources = {
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC};
        for (int source : sources) {
            try {
                AudioRecord r = new AudioRecord(source,
                        WakeWordEngine.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf, WakeWordEngine.SAMPLE_RATE));
                if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                    return r;
                }
                r.release();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /**
     * VAD segment loop: silence is discarded frame by frame; only
     * a short speech segment is feature-matched, in memory.
     */
    private void listenLoop() {
        List<float[][]> templates = WakeWordEngine.loadTemplates(this);
        double sensitivity = WakeWordEngine.sensitivity(this);
        String enrolledName = AssistantPersona.name(this);
        recorder = openRecorder();
        if (recorder == null) {
            running = false;
            handler.post(new Runnable() {
                @Override public void run() { stopSelf(); }
            });
            return;
        }
        try {
            recorder.startRecording();
            int frameSize = WakeWordEngine.SAMPLE_RATE / 50; // 20ms
            short[] frame = new short[frameSize];
            ByteArrayOutputStream segment = new ByteArrayOutputStream();
            // v23 pre-roll ring (~300ms) so the first syllable
            // «يا» is not cut off by the VAD threshold.
            java.util.ArrayDeque<short[]> preRoll =
                    new java.util.ArrayDeque<short[]>();
            boolean inSpeech = false;
            int silenceFrames = 0;
            int speechFrames = 0;
            double noise = 0.004;
            long cooldownUntil = 0;
            while (running) {
                if (pausedForEngine || FloatingService.isRunning()) {
                    // Engine awake owns the mic; listener sleeps.
                    Thread.sleep(450);
                    segment.reset();
                    inSpeech = false;
                    silenceFrames = 0;
                    speechFrames = 0;
                    continue;
                }
                int n = recorder.read(frame, 0, frame.length);
                if (n <= 0) {
                    Thread.sleep(30);
                    continue;
                }
                double level = WakeWordEngine.rms(frame, 0, n);
                if (!inSpeech) {
                    noise = noise * 0.96 + level * 0.04;
                    double threshold = Math.max(0.010, noise * 2.6);
                    if (level >= threshold
                            && System.currentTimeMillis()
                                    >= cooldownUntil) {
                        inSpeech = true;
                        silenceFrames = 0;
                        speechFrames = 0;
                        segment.reset();
                        for (short[] pre : preRoll) {
                            for (short v : pre) {
                                segment.write(v & 0xff);
                                segment.write((v >> 8) & 0xff);
                            }
                            speechFrames++;
                        }
                        preRoll.clear();
                    } else {
                        short[] copy = new short[n];
                        System.arraycopy(frame, 0, copy, 0, n);
                        preRoll.addLast(copy);
                        while (preRoll.size() > 15) {
                            preRoll.removeFirst();
                        }
                        continue;
                    }
                }
                // Append frame as little-endian PCM16 bytes.
                for (int i = 0; i < n; i++) {
                    segment.write(frame[i] & 0xff);
                    segment.write((frame[i] >> 8) & 0xff);
                }
                speechFrames++;
                double silenceThreshold =
                        Math.max(0.009, noise * 2.0);
                if (level < silenceThreshold) silenceFrames++;
                else silenceFrames = 0;
                boolean ended = silenceFrames >= 15; // ~300ms
                boolean tooLong = speechFrames > 140; // ~2.8s
                if (ended || tooLong) {
                    short[] pcm = bytesToShorts(segment.toByteArray());
                    segment.reset();
                    inSpeech = false;
                    silenceFrames = 0;
                    speechFrames = 0;
                    // Name may have changed while listening.
                    if (!enrolledName.equals(
                            AssistantPersona.name(this))) {
                        break;
                    }
                    if (!tooLong) {
                        double[] score = WakeWordEngine.matchScore(
                                pcm, templates, sensitivity);
                        if (score[0] >= 0) {
                            recordError(this, score[0] <= score[1]
                                    ? ""
                                    : "آخر كلام سمعته ما طابق الاسم "
                                            + "(قرب "
                                            + String.format(
                                                    java.util.Locale.US,
                                                    "%.2f/%.2f",
                                                    score[0],
                                                    score[1])
                                            + ")؛ قرّب أو ارفع "
                                            + "الحساسية أو علّمني "
                                            + "من جديد");
                        }
                    }
                    if (!tooLong && WakeWordEngine.isWake(
                            pcm, templates, sensitivity)) {
                        cooldownUntil =
                                System.currentTimeMillis() + 2500;
                        onWake(enrolledName);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Mic taken by a call/other app: back off, stay honest
            // via the persistent notification; system may restart us.
            try { Thread.sleep(3000); } catch (Exception ignored2) {}
        } finally {
            stopRecorder();
            running = false;
        }
    }

    private static short[] bytesToShorts(byte[] bytes) {
        short[] out = new short[bytes.length / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (short) ((bytes[i * 2] & 0xff)
                    | (bytes[i * 2 + 1] << 8));
        }
        return out;
    }

    private void onWake(final String name) {
        pausedForEngine = true;
        AppNotify.notify(this, AppNotify.WAKE,
                name + " — سمعتك", "هلا، أنا معك. قولّي شو بدك.",
                "voice");
        handler.post(new Runnable() {
            @Override public void run() {
                try {
                    Intent svc = new Intent(WakeListenerService.this,
                            FloatingService.class);
                    svc.setAction("mzou7.WAKE");
                    svc.putExtra("wake_name", name);
                    if (Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.O) {
                        startForegroundService(svc);
                    } else {
                        startService(svc);
                    }
                } catch (Exception e) {
                    WorkScheduler.notifyDone(
                            WakeListenerService.this,
                            name + " — سمعتك",
                            "سمعت النداء، بس أندرويد منع تشغيل "
                                    + "المحرك من الخلفية. اضغط "
                                    + "الإشعار وبكمل معك.",
                            false);
                }
                // Resume listening after the engine sleeps/stops.
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        pausedForEngine = false;
                    }
                }, 1500);
            }
        });
    }
}
