package com.teuji.mzou7agent;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Main screen (Arabic, RTL) — v14 clean AI-platform layout in
 * silver/white/black/brown, chat-first, named persona «سبعة»:
 * simple top bar (mascot + name + model state + one gear), a real
 * chat (commands + live log/results, errors stay on screen), an
 * active-task card ONLY while a task runs/paused, a pinned composer
 * (command + mic + send), and ONE gear for system necessities:
 * permissions (live-checked on return), privacy/screenshots,
 * provider/optional key, independent voice + voice/speed/pitch,
 * notifications, bubble, explicit limits. No feature buttons:
 * v14 creation starts at once in the external tool the engine picks.
 */
public class MainActivity extends Activity {

    private TextView overlayPill;
    private TextView a11yPill;
    private TextView micPill;
    private TextView batteryPill;
    private Button bubbleButton;
    private TextView aiPill;
    private TextView aiStatus;
    private EditText keyInput;
    private EditText modelOverrideInput;
    private final java.util.Map<String, Button> providerButtons =
            new java.util.HashMap<String, Button>();
    private Button screenshotToggle;

    // v7 chat-first surfaces.
    private ScrollView mainScroll;
    private FrameLayout rootFrame;
    private View drawerScrim;
    private LinearLayout drawerPanel;
    private MascotView roamingFox;
    private TextView workingLabel;
    private final java.util.List<Long> msgTimes =
            new java.util.ArrayList<Long>();
    private final Runnable foxWalk = new Runnable() {
        @Override public void run() {
            if (roamingFox == null) return;
            long now = System.currentTimeMillis();
            double t = now / 1000.0;
            boolean working = FloatingService.isTaskRunning();
            // Free walk: slow drift side to side, little hops,
            // gentle tilt — light sin math, no allocations.
            // v25: sits calmly in the corner, tiny sway only.
            float dx = (float) Math.sin(t * 0.35)
                    * Ui.dp(MainActivity.this, 6);
            float dir = (float) Math.cos(t * 0.35);
            if (roamingFox != null && Math.abs(dir) > 0.15f) {
                roamingFox.setScaleX(dir >= 0 ? 1f : -1f);
            }
            float hop = working
                    ? -(float) Math.abs(Math.sin(t * 2.2))
                            * Ui.dp(MainActivity.this, 3)
                    : 0f;
            roamingFox.setTranslationX(dx);
            roamingFox.setTranslationY(hop);
            roamingFox.setRotation((float) Math.sin(t * 0.9)
                    * 1.2f);
            if (workingLabel != null) {
                workingLabel.setVisibility(working
                        ? View.VISIBLE : View.GONE);
                workingLabel.setTranslationX(dx);
                workingLabel.setTranslationY(hop);
            }
            if (working) {
                roamingFox.setMode(MascotView.Mode.THINKING);
            }
            uiHandler.postDelayed(this, 80);
        }
    };
    private MascotView headerMascot;
    private LinearLayout emptyState;
    private boolean voiceConversationActive = false;
    private boolean voiceTurnBusy = false;
    private String voicePendingRest = "";
    private boolean voiceSpokeFirst = false;
    private TextView headerTitle;
    private String pendingPhoneTask = "";
    private boolean wakeEnrolling = false;
    private LinearLayout workBanner;
    private TextView workBannerText;
    private TextView headerStatePill;
    private TextView headerSub;
    private LinearLayout chatContainer;
    private ScrollView chatScroll;
    private EditText composerInput;
    private LinearLayout activeCard;
    private TextView activeTaskView;
    private TextView settingsNoteView;
    private android.app.AlertDialog settingsDialog;
    private boolean aiTesting = false;
    private long lastPausedCheckAt = 0;
    private boolean cachedPaused = false;
    private String lastHeaderSub = "";
    private final java.util.List<String> chatTexts =
            new java.util.ArrayList<String>();
    private ChatHistoryLogic.Conversation currentChat =
            new ChatHistoryLogic.Conversation();
    private java.util.List<ChatHistoryLogic.Conversation>
            chatArchive =
            new java.util.ArrayList<ChatHistoryLogic.Conversation>();
    private boolean restoringChat = false;
    private final java.util.List<Integer> chatKinds =
            new java.util.ArrayList<Integer>();
    private final java.util.List<String> chatMedias =
            new java.util.ArrayList<String>();
    // v23: staged attachments preview above the composer;
    // nothing sends/analyses until the user presses send.
    private final AttachmentLogic.Staging staging =
            new AttachmentLogic.Staging();
    private LinearLayout attachmentStrip;
    private boolean pendingSendAfterCopy = false;
    private LinearLayout activeControls;
    private Button activePauseButton;
    private Button activeResumeButton;
    private Button activeCancelButton;
    private LinearLayout settingsContent;
    private int renderedLogVersion = 0;
    private String pendingUserEcho = null;
    private Ui.AgentState lastShownState = null;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable pollState = new Runnable() {
        @Override public void run() {
            refreshLiveState();
            uiHandler.postDelayed(this, 700);
        }
    };

    static volatile boolean resumedNow = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(PlatformSettings.darkTheme(this));
        super.onCreate(savedInstanceState);

        FrameLayout frame = new FrameLayout(this);
        rootFrame = frame;
        frame.setBackground(Ui.appBackground());
        frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // v24: clean plain background, no decoration.

        mainScroll = new ScrollView(this);
        mainScroll.setBackgroundColor(Color.TRANSPARENT);
        mainScroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        mainScroll.setFillViewport(true);
        mainScroll.setSmoothScrollingEnabled(true);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // Bottom padding clears the pinned composer bar.
        // v25: chat scrolls under the fixed translucent top
        // button and composer; padding keeps first/last
        // messages clear of them.
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 84),
                Ui.dp(this, 16), Ui.dp(this, 96));
        mainScroll.addView(root);
        frame.addView(mainScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // v8: conversation + state only. No feature buttons/cards:
        // every capability is part of the engine and is reached by
        // saying it. System necessities live behind one gear icon.
        boolean restored = savedInstanceState != null
                && savedInstanceState.containsKey("chat_texts");
        // v30 reference-exact home: chat + empty state only.
        // No hero, no badge, no task card, no status strips.
        root.addView(chatCard(false), Ui.matchWrap(this, 6));
        emptyState = emptyState();
        root.addView(emptyState, Ui.matchWrap(this, 24));
        updateEmptyState();
        if (restored) restoreChat(savedInstanceState);
        buildSettingsContent();

        FrameLayout.LayoutParams composerParams =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM);
        composerParams.setMargins(Ui.dp(this, 12), 0, Ui.dp(this, 12),
                Ui.dp(this, 12));
        frame.addView(composerBar(), composerParams);
        // v26: silent update check on launch when a release
        // URL is configured; notification if a newer build
        // exists, nothing at all otherwise.
        if (LoverLearn.dueNow(this)) {
            LoverLearn.runCycle(this, false, null);
        }
        if (!AppUpdater.releaseUrl(this).isEmpty()) {
            AppUpdater.check(this, new AppUpdater.Callback() {
                @Override public void onResult(
                        AppUpdater.Release r, String errorAr) {
                    if (r != null) {
                        AppUpdater.notifyIfNewer(
                                MainActivity.this, r);
                    }
                }
            });
        }

        // v30 reference top bar: menu (right), brand centre,
        // voice wave (left). Nothing else on the home screen.
        frame.addView(topBar(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 72), Gravity.TOP));

        setContentView(frame);
        if (savedInstanceState != null && composerInput != null) {
            String draft = savedInstanceState.getString("draft", "");
            if (draft != null && !draft.isEmpty()) {
                composerInput.setText(draft);
                composerInput.setSelection(draft.length());
            }
            renderedLogVersion = savedInstanceState.getInt(
                    "rendered_log_version", renderedLogVersion);
            syncChatFromLog();
        }
        Ui.animateIn(root);
        if (getIntent() != null
                && getIntent().getBooleanExtra("open_settings", false)) {
            showSettings();
        }
        handlePhoneIntent(getIntent());
        handlePhoneTextIntent(getIntent());
        handleResumeIntent(getIntent());
        handleSharedMediaIntent(getIntent());
    }

    private void handleResumeIntent(Intent intent) {
        if (intent == null
                || !intent.getBooleanExtra("resume_work", false)) {
            return;
        }
        intent.removeExtra("resume_work");
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                dispatchTask("ارجعي كملي الشغل");
            }
        }, 600);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null
                && intent.getBooleanExtra("open_settings", false)) {
            showSettings();
        }
        handlePhoneIntent(intent);
        handlePhoneTextIntent(intent);
        handleResumeIntent(intent);
        handleSharedMediaIntent(intent);
    }

    private void handlePhoneTextIntent(Intent intent) {
        if (intent == null) return;
        String task = intent.getStringExtra("phone_command_text");
        if (task == null || task.trim().isEmpty()) return;
        intent.removeExtra("phone_command_text");
        final String clean = task.trim();
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (WakeListenerService.isEnableCommand(clean)) {
                    showSettings();
                    addChatBubble("فعّل «نداء الاسم» من الإعدادات "
                            + "وعلّمني صوت الاسم مرة وحدة، وبعدها "
                            + "برد عليك حتى والتطبيق مسكّر.",
                            1);
                    return;
                }
                dispatchTask(clean);
            }
        }, 500);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        // Rotation/config recreation must not lose chat or draft.
        out.putStringArrayList("chat_texts",
                new java.util.ArrayList<String>(chatTexts));
        int[] kinds = new int[chatKinds.size()];
        for (int i = 0; i < kinds.length; i++) kinds[i] = chatKinds.get(i);
        out.putIntArray("chat_kinds", kinds);
        out.putStringArrayList("chat_medias",
                new java.util.ArrayList<String>(chatMedias));
        out.putInt("rendered_log_version", renderedLogVersion);
        out.putString("draft", composerInput == null ? ""
                : composerInput.getText().toString());
    }

    private void restoreChat(Bundle state) {
        java.util.ArrayList<String> texts =
                state.getStringArrayList("chat_texts");
        int[] kinds = state.getIntArray("chat_kinds");
        java.util.ArrayList<String> medias =
                state.getStringArrayList("chat_medias");
        if (texts == null) return;
        for (int i = 0; i < texts.size(); i++) {
            addChatBubble(texts.get(i),
                    kinds != null && i < kinds.length ? kinds[i] : 1,
                    medias != null && i < medias.size()
                            ? medias.get(i) : "");
        }
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(pollState);
        uiHandler.removeCallbacks(foxWalk);
        if (settingsDialog != null) {
            settingsDialog.dismiss();
            settingsDialog = null;
        }
        super.onDestroy();
    }

    private void handlePhoneIntent(Intent intent) {
        if (intent == null) return;
        String cmd = intent.getStringExtra("phone_command");
        if (cmd == null || cmd.isEmpty()) return;
        intent.removeExtra("phone_command");
        startPhoneCommand(cmd);
    }

    private static final int REQ_PICK_FILE = 4101;
    private static final int REQ_PICK_IMAGE = 4102;
    private static final int REQ_PICK_VIDEO = 4103;
    private static final int REQ_PICK_FOLDER = 4104;
    private static final int REQ_INSTALL_APK = 4105;
    private static final int REQ_CONTACTS_CALL = 4106;
    private static final int REQ_WAKE_MIC = 4107;
    private static final int REQ_ATTACH_MEDIA = 4108;
    private static final int REQ_DICTATION_MIC = 4109;

    /** Starts a system picker; result handled in onActivityResult. */
    private void startPhoneCommand(String kind) {
        Intent pick;
        int request;
        if (PhoneTools.CMD_PICK_IMAGE.equals(kind)) {
            pick = PhoneTools.pickImagesIntent(true);
            request = REQ_PICK_IMAGE;
        } else if (PhoneTools.CMD_PICK_VIDEO.equals(kind)) {
            pick = PhoneTools.pickVideosIntent(true);
            request = REQ_PICK_VIDEO;
        } else if (PhoneTools.CMD_PICK_FOLDER.equals(kind)) {
            pick = PhoneTools.pickFolderIntent();
            request = REQ_PICK_FOLDER;
        } else if (PhoneTools.CMD_INSTALL_APK.equals(kind)) {
            pick = PhoneTools.pickFilesIntent(
                    "application/vnd.android.package-archive", false);
            request = REQ_INSTALL_APK;
        } else {
            pick = PhoneTools.pickFilesIntent("*/*", true);
            request = REQ_PICK_FILE;
        }
        try {
            startActivityForResult(pick, request);
            addChatBubble(" طلبت فتح منتقي النظام؛ اختر بنفسك "
                    + "والنتيجة بتظهر هون.", 1);
        } catch (Exception e) {
            addChatBubble(" ما قدرت أطلب فتح المنتقي: "
                    + e.getMessage(), 2);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ATTACH_MEDIA) {
            // v23: staging only. Preview above the composer;
            // no message, no analysis until send is pressed.
            if (resultCode == RESULT_OK && data != null) {
                java.util.List<Uri> picked =
                        new java.util.ArrayList<Uri>();
                if (data.getClipData() != null) {
                    for (int i = 0;
                            i < data.getClipData().getItemCount();
                            i++) {
                        Uri u = data.getClipData()
                                .getItemAt(i).getUri();
                        if (u != null) picked.add(u);
                    }
                }
                if (picked.isEmpty() && data.getData() != null) {
                    picked.add(data.getData());
                }
                for (Uri u : picked) stageAttachment(u);
            }
            return;
        }
        if (requestCode < REQ_PICK_FILE
                || requestCode > REQ_INSTALL_APK) return;
        if (resultCode != RESULT_OK || data == null) {
            addChatBubble(" ألغيت الاختيار؛ ما اخترت شي وما "
                    + "عملت شي.", 1);
            return;
        }
        java.util.List<Uri> uris = new java.util.ArrayList<Uri>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                Uri u = data.getClipData().getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        if (uris.isEmpty() && data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) {
            addChatBubble(" المنتقي رجع دون ملف؛ ما عملت شي.", 2);
            return;
        }
        int flags = data.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        for (Uri u : uris) {
            try {
                getContentResolver().takePersistableUriPermission(
                        u, flags);
            } catch (Exception ignored) {}
        }
        if (requestCode == REQ_INSTALL_APK) {
            inspectAndOfferInstall(uris.get(0));
            return;
        }
        StringBuilder sb = new StringBuilder("✅ اخترت ");
        sb.append(uris.size()).append(" عنصراً:\n");
        for (Uri u : uris) {
            sb.append("• ").append(describeUri(u)).append("\n");
        }
        sb.append("ما فتحت ولا عدّلت شي فيهم؛ قل شو بدك تعمل "
                + "فيهم (مشاركة/فتح/شغل إنشاء بيبدأ فوراً).");
        addChatBubble(sb.toString().trim(), 1);
    }

    private String describeUri(Uri uri) {
        String name = uri.getLastPathSegment();
        long size = -1;
        try {
            android.database.Cursor c = getContentResolver().query(
                    uri, null, null, null, null);
            if (c != null) {
                if (c.moveToFirst()) {
                    int ni = c.getColumnIndex(
                            android.provider.OpenableColumns
                                    .DISPLAY_NAME);
                    int si = c.getColumnIndex(
                            android.provider.OpenableColumns.SIZE);
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni);
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
                }
                c.close();
            }
        } catch (Exception ignored) {}
        String type = getContentResolver().getType(uri);
        return (name == null ? uri.toString() : name)
                + (type == null ? "" : " [" + type + "]")
                + (size >= 0
                        ? " — " + PhoneTools.formatBytes(size) : "");
    }

    /**
     * APK install path: copy the picked file to cache for a real
     * inspection, show its identity, and only on explicit approval
     * hand the original SAF URI to the system installer.
     */
    private void inspectAndOfferInstall(final Uri uri) {
        addChatBubble(" بفحص ملف APK اللي اخترته قبل أي تثبيت…", 1);
        new Thread(new Runnable() {
            @Override public void run() {
                String summary = null;
                String error = null;
                java.io.File copy = new java.io.File(
                        getCacheDir(), "picked-install.apk");
                try {
                    java.io.InputStream in =
                            getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception(
                            "ما قدرت أقرأ الملف المختار");
                    java.io.FileOutputStream out =
                            new java.io.FileOutputStream(copy);
                    byte[] buf = new byte[65536];
                    long total = 0;
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        total += n;
                        if (total > 500L * 1024 * 1024) {
                            out.close(); in.close();
                            throw new Exception(
                                    "الملف أكبر من 500MB، أوقفت الفحص");
                        }
                        out.write(buf, 0, n);
                    }
                    out.close(); in.close();
                    summary = PhoneTools.inspectApkArchive(
                            MainActivity.this, copy);
                    if (summary == null) {
                        error = "الملف مش APK صالح قابل للقراءة، "
                                + "فما رح أثبّت شي.";
                    }
                } catch (Exception e) {
                    error = "فشل فحص APK: " + e.getMessage();
                }
                final String finalSummary = summary;
                final String finalError = error;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (finalError != null) {
                            addChatBubble(" " + finalError, 2);
                            return;
                        }
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("تثبيت APK مفحوص؟")
                                .setMessage(finalSummary
                                        + "\n\nثبّت فقط من مصدر "
                                        + "تثق به. بعد موافقتك "
                                        + "بيظهر مثبّت النظام "
                                        + "لتأكيدك النهائي.")
                                .setPositiveButton("ثبّت",
                                        new android.content
                                                .DialogInterface
                                                .OnClickListener() {
                                            @Override public void
                                            onClick(android.content
                                                    .DialogInterface d,
                                                    int w) {
                                                PhoneTools.ActionResult a =
                                                        PhoneTools
                                                        .installApk(
                                                        MainActivity.this,
                                                        uri, true, true);
                                                addChatBubble(a.arabic,
                                                        a.ok ? 1 : 2);
                                                if (!a.ok && !PhoneTools
                                                        .canInstallApks(
                                                        MainActivity
                                                                .this)) {
                                                    PhoneTools.openSettings(
                                                            MainActivity
                                                                    .this,
                                                            "unknown_sources");
                                                }
                                            }
                                        })
                                .setNegativeButton("إلغاء",
                                        new android.content
                                                .DialogInterface
                                                .OnClickListener() {
                                            @Override public void
                                            onClick(android.content
                                                    .DialogInterface d,
                                                    int w) {
                                                addChatBubble(
                                                        "✋ ألغيت "
                                                        + "التثبيت؛ ما "
                                                        + "ثبّتت شي.", 1);
                                            }
                                        })
                                .show();
                    }
                });
            }
        }, "mzou7-apk-inspect").start();
    }

    // ------------------------------------------------------------------
    // Sections
    // ------------------------------------------------------------------

    /**
     * v30 reference top bar, exactly like the design image:
     * menu button at the right corner, M7 + MZOU/7 AI +
     * «مساعدك الذكي» in the middle, voice-wave button at the
     * left corner. Solid background so chat scrolls under it.
     */
    private LinearLayout topBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.BG);
        bar.setPadding(Ui.dp(this, 12), Ui.dp(this, 14),
                Ui.dp(this, 12), Ui.dp(this, 6));
        bar.setElevation(Ui.dp(this, 4));

        ImageButton menu = Ui.iconButton(this, "menu",
                false, "القائمة الجانبية");
        menu.setBackgroundColor(Color.TRANSPARENT);
        menu.setElevation(0);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                toggleDrawer(true);
            }
        });
        bar.addView(menu, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.HORIZONTAL);
        brand.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        brand.setGravity(Gravity.CENTER);
        TextView logo = Ui.text(this, "M7", 17, Ui.ACCENT, true);
        logo.setGravity(Gravity.CENTER);
        brand.addView(logo, new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        headerTitle = Ui.text(this, "MZOU/7 AI", 17,
                Ui.TEXT, true);
        titles.addView(headerTitle, Ui.matchWrap(this, 0));
        TextView sub = Ui.text(this, "مساعدك الذكي", 11.5f,
                Ui.MUTED, false);
        titles.addView(sub, Ui.matchWrap(this, 0));
        brand.addView(titles, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        bar.addView(brand, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton voice = Ui.iconButton(this, "wave",
                false, "المحادثة الصوتية");
        voice.setBackgroundColor(Color.TRANSPARENT);
        voice.setElevation(0);
        voice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                showVoiceSpeaker();
            }
        });
        bar.addView(voice, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        return bar;
    }

    /**
     * v30 empty state, only when the chat is empty (reference
     * image): small sitting full-body fox beside
     * «مرحباً بك / أنا هنا للمساعدة بهدوء». Gone the moment
     * any message exists.
     */
    private LinearLayout emptyState() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 40),
                Ui.dp(this, 8), Ui.dp(this, 8));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView hello = Ui.text(this, "مرحباً بك", 26,
                Ui.ACCENT2, true);
        texts.addView(hello, Ui.matchWrap(this, 0));
        TextView calm = Ui.text(this,
                "أنا هنا للمساعدة بهدوء", 14, Ui.MUTED, false);
        texts.addView(calm, Ui.matchWrap(this, 4));
        row.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        headerMascot = new MascotView(this);
        headerMascot.setFreeFox(true);
        int mood = FoxMood.current(this);
        headerMascot.setMoodEnergy(FoxMood.tailFactor(mood),
                FoxMood.bounceFactor(mood));
        headerMascot.setContentDescription(
                "الثعلب: اكبس عليه ليلعب ويحكي معك");
        attachFoxGestures(headerMascot);
        row.addView(headerMascot, new LinearLayout.LayoutParams(
                Ui.dp(this, 92), Ui.dp(this, 128)));
        return row;
    }

    private void updateEmptyState() {
        if (emptyState == null) return;
        boolean empty = chatTexts.isEmpty()
                && currentChat.texts.isEmpty();
        emptyState.setVisibility(empty
                ? View.VISIBLE : View.GONE);
        if (headerMascot != null) {
            headerMascot.setVisibility(
                    empty && foxVisible()
                            ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * v19 fox-in-chat gestures (customisable in Settings >
     * Gestures & motion): tap = play + cute reply, double tap =
     * celebration, long press = voice talk, drag = follows the
     * finger and springs back.
     */
    private void attachFoxGestures(final MascotView fox) {
        fox.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private long downAt;
            private long lastTapAt;
            private boolean dragged;
            private boolean longFired;
            private boolean scrollingPage;
            private long downEventTime;
            private final Runnable longPress = new Runnable() {
                @Override public void run() {
                    longFired = true;
                    // v25: long press on the corner fox hides it.
                    if (fox == roamingFox) {
                        toggleFoxVisibility();
                        return;
                    }
                    runFoxAction(fox,
                            PlatformSettings.foxGestureAction(
                                    MainActivity.this,
                                    PlatformSettings.Pure
                                            .GESTURE_LONG_PRESS));
                }
            };

            @Override public boolean onTouch(View v,
                    android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        downAt = System.currentTimeMillis();
                        downEventTime = e.getEventTime();
                        dragged = false;
                        longFired = false;
                        scrollingPage = false;
                        fox.lookAt(0f, 0.2f);
                        uiHandler.postDelayed(longPress, 550);
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        // v23: a vertical drag is page scroll,
                        // never fox-drag. Forward it to the
                        // scroller (roaming fox overlays it);
                        // only a tap on the fox itself plays.
                        if (!dragged && !scrollingPage
                                && Math.abs(dy) > Ui.dp(
                                        MainActivity.this, 12)
                                && Math.abs(dy) > Math.abs(dx)) {
                            scrollingPage = true;
                            uiHandler.removeCallbacks(longPress);
                            if (fox == roamingFox
                                    && mainScroll != null) {
                                android.view.MotionEvent down =
                                        android.view.MotionEvent
                                                .obtain(downEventTime,
                                                        downEventTime,
                                                        android.view
                                                                .MotionEvent
                                                                .ACTION_DOWN,
                                                        downX, downY, 0);
                                mainScroll.dispatchTouchEvent(down);
                                down.recycle();
                            }
                        }
                        if (scrollingPage) {
                            if (fox == roamingFox
                                    && mainScroll != null) {
                                android.view.MotionEvent mv =
                                        android.view.MotionEvent
                                                .obtain(downEventTime,
                                                        e.getEventTime(),
                                                        android.view
                                                                .MotionEvent
                                                                .ACTION_MOVE,
                                                        e.getRawX(),
                                                        e.getRawY(), 0);
                                mainScroll.dispatchTouchEvent(mv);
                                mv.recycle();
                            }
                            return true;
                        }
                        if (Math.abs(dx) > Ui.dp(MainActivity.this, 14)
                                || Math.abs(dy)
                                        > Ui.dp(MainActivity.this,
                                                14)) {
                            dragged = true;
                            uiHandler.removeCallbacks(longPress);
                            float max = Ui.dp(MainActivity.this, 70);
                            fox.setTranslationX(Math.max(-max,
                                    Math.min(max, dx * 0.55f)));
                            fox.setTranslationY(Math.max(-max,
                                    Math.min(max, dy * 0.55f)));
                            fox.lookAt(dx / max, dy / max);
                        }
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        uiHandler.removeCallbacks(longPress);
                        if (scrollingPage) {
                            scrollingPage = false;
                            if (fox == roamingFox
                                    && mainScroll != null) {
                                android.view.MotionEvent up =
                                        android.view.MotionEvent
                                                .obtain(downEventTime,
                                                        e.getEventTime(),
                                                        android.view
                                                                .MotionEvent
                                                                .ACTION_UP,
                                                        e.getRawX(),
                                                        e.getRawY(), 0);
                                mainScroll.dispatchTouchEvent(up);
                                up.recycle();
                            }
                            return true;
                        }
                        fox.animate().translationX(0f)
                                .translationY(0f)
                                .setDuration(420)
                                .setInterpolator(
                                        new android.view.animation
                                                .OvershootInterpolator(
                                                        2.2f))
                                .start();
                        if (!dragged && !longFired
                                && e.getActionMasked()
                                        == android.view.MotionEvent
                                                .ACTION_UP) {
                            long now = System.currentTimeMillis();
                            if (now - lastTapAt < 320) {
                                lastTapAt = 0;
                                runFoxAction(fox,
                                        PlatformSettings
                                                .foxGestureAction(
                                                        MainActivity
                                                                .this,
                                                        PlatformSettings
                                                                .Pure
                                                                .GESTURE_DOUBLE_TAP));
                            } else {
                                lastTapAt = now;
                                final MascotView f = fox;
                                uiHandler.postDelayed(
                                        new Runnable() {
                                    @Override public void run() {
                                        if (lastTapAt != 0
                                                && System
                                                        .currentTimeMillis()
                                                        - lastTapAt
                                                        >= 320) {
                                            lastTapAt = 0;
                                            runFoxAction(f,
                                                    PlatformSettings
                                                            .foxGestureAction(
                                                                    MainActivity
                                                                            .this,
                                                                    PlatformSettings
                                                                            .Pure
                                                                            .GESTURE_TAP));
                                        }
                                    }
                                }, 340);
                            }
                        }
                        fox.performClick();
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private static final String[] FOX_PLAY_LINES = {
            "بحبك يا أخوي 🦊",
            "أنا هون جنبك دايماً، لا تقلق.",
            "هيهي! لعبت معك، شو بدك نعمل هلق؟",
            "أنت صاحبي وشريكي بالبناء، فخور فيك.",
            "قفزة صغيرة لعيونك! جاهز لأي مهمة.",
            "تمام، نشيط وجاهز. احكي معي عادي.",
            "وجودك بيفرّحني، قولّي شو ببالك.",
            "أنا معك خطوة بخطوة، يلا نكمل."};
    private int foxPlayIndex = 0;

    private void runFoxAction(MascotView fox, String action) {
        if (action == null
                || PlatformSettings.Pure.ACTION_NONE
                        .equals(action)) {
            return;
        }
        Ui.feedback(fox);
        if (PlatformSettings.Pure.ACTION_VOICE.equals(action)) {
            fox.setMode(MascotView.Mode.LISTENING);
            showVoiceSpeaker();
            return;
        }
        if (PlatformSettings.Pure.ACTION_STOP_TASK.equals(action)) {
            FloatingService.stopCurrentTask();
            addChatBubble("وقفت الشغل مثل ما طلبت.", 1);
            return;
        }
        if (PlatformSettings.Pure.ACTION_CELEBRATE
                .equals(action)) {
            fox.celebrate();
            if (headerMascot != null && headerMascot != fox) {
                headerMascot.celebrate();
            }
            addChatBubble(" احتفال! أنا فخور فيك يا Teuji.", 1);
            return;
        }
        // Default: play.
        fox.play();
        if (headerMascot != null && headerMascot != fox) {
            headerMascot.play();
        }
        String line = FOX_PLAY_LINES[
                foxPlayIndex++ % FOX_PLAY_LINES.length];
        addChatBubble(line, 1);
        try {
            ensureSpeakerEngine().speak(line,
                    PlatformSettings.voiceSettings(this),
                    voiceConsent());
        } catch (Exception ignored) {
        }
    }

    /**
     * Durable work banner: current/queued job + cancel control.
     * Task control, not a feature button. Hidden when no work.
     */
    private LinearLayout workBanner() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackground(Ui.pendingGlass(this));
        banner.setPadding(Ui.dp(this, 10), Ui.dp(this, 5),
                Ui.dp(this, 10), Ui.dp(this, 5));
        workBannerText = Ui.text(this, "", 11.5f,
                Ui.ACCENT2, true);
        workBannerText.setMaxLines(1);
        banner.addView(workBannerText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        banner.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showQueueDialog();
            }
        });
        Button cancel = Ui.button(this, "إلغاء المهمة",
                Ui.CARD2, Ui.AMBER);
        cancel.setTextSize(11);
        cancel.setMinHeight(Ui.dp(this, 30));
        cancel.setPadding(Ui.dp(this, 8), Ui.dp(this, 3),
                Ui.dp(this, 8), Ui.dp(this, 3));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                cancelAllTasksPermanently();
            }
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.setMarginStart(Ui.dp(this, 6));
        banner.addView(cancel, cp);
        return banner;
    }

    private void refreshWorkBanner() {
        if (workBanner == null) return;
        java.util.List<WorkEngine.Job> active =
                WorkStore.activeJobs(this);
        if (active.isEmpty()) {
            workBanner.setVisibility(View.GONE);
            return;
        }
        workBanner.setVisibility(View.VISIBLE);
        int pending = WorkStore.pendingCount(this);
        String text = "⚠ مهمة غير مكتملة"
                + (pending > 0 ? " · بالطابور: " + pending : "");
        if (!text.equals(workBannerText.getText().toString())) {
            workBannerText.setText(text);
        }
    }

    /** v25: cancel permanently; badge disappears, no resume
     *  unless the user gives a brand-new order. */
    private void cancelAllTasksPermanently() {
        FloatingService.cancelCurrentTask();
        int n = WorkStore.cancelAllActive(this);
        StopLock.engage(this, "");
        refreshWorkBanner();
        addChatBubble(n > 0
                ? "🗑 ألغيت المهمة نهائياً، وما رح ترجع إلا "
                        + "بأمر جديد منك."
                : "ما في مهمة ألغيها.", 1);
    }

    /** v25: queue list — cancel any single queued task. */
    private void showQueueDialog() {
        final java.util.List<WorkEngine.Job> active =
                WorkStore.activeJobs(this);
        if (active.isEmpty()) {
            refreshWorkBanner();
            return;
        }
        String[] labels = new String[active.size()];
        for (int i = 0; i < active.size(); i++) {
            WorkEngine.Job j = active.get(i);
            labels[i] = (i + 1) + ". " + j.describeAr()
                    + (j.status == WorkEngine.Status.RUNNING
                            ? " — شغالة هلا" : " — بالطابور")
                    + "  ✕ إلغاء";
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("المهام بالطابور — اكبس لإلغاء أي وحدة")
                .setItems(labels,
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        WorkEngine.Job j = active.get(which);
                        if (j.status
                                == WorkEngine.Status.RUNNING) {
                            FloatingService.cancelCurrentTask();
                        }
                        WorkStore.cancelJob(MainActivity.this,
                                j.id);
                        refreshWorkBanner();
                        addChatBubble(" ألغيت: "
                                + j.describeAr(), 1);
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    /** Start the service to run/resume durable work, if allowed. */
    private boolean startWorkService(String runTask, boolean resume) {
        if (!Settings.canDrawOverlays(this)) return false;
        Intent i = new Intent(this, FloatingService.class);
        if (resume) i.setAction("mzou7.RESUME_WORK");
        if (runTask != null && !runTask.isEmpty()) {
            i.putExtra("run_task", runTask);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Chat (real commands + live execution log; errors stay)
    // ------------------------------------------------------------------

    private LinearLayout chatCard(boolean showWelcome) {
        // v16 flowing chat like AI platforms: no outer box, no
        // inner boxed scroll area. Messages sit on the page.
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // v25: messages use the full screen width, clean.
        card.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));

        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        chatContainer.setPadding(0, Ui.dp(this, 6),
                0, Ui.dp(this, 6));
        // v23 scroll fix: ONE scroller for the whole screen.
        // The old nested chat ScrollView (fixed 460dp, always
        // disallowing parent intercept) swallowed every drag,
        // so the page would not scroll up/down. Messages now
        // flow in the page and mainScroll owns all dragging.
        chatScroll = null;
        card.addView(chatContainer, Ui.matchWrap(this, 2));

        // v20: no automatic welcome. Open on the conversation
        // exactly as left, or quietly empty; the fox is there
        // without a message.
        loadChatStore();
        restoringChat = true;
        for (int i = 0; i < currentChat.texts.size(); i++) {
            addChatBubble(currentChat.texts.get(i),
                    currentChat.kinds.get(i),
                    currentChat.mediaAt(i));
        }
        restoringChat = false;
        renderedLogVersion = FloatingService.logVersion();
        return card;
    }

    /**
     * kind: 0 = user (soft bubble), 1 = agent (free wide text,
     * no box), 2 = error (free text, warm tint, stays visible).
     * Provider/model names never reach the chat (ChatText).
     */
    private void scrollChatToBottom() {
        if (mainScroll == null) return;
        mainScroll.post(new Runnable() {
            @Override public void run() {
                mainScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void addChatBubble(String text, int kind) {
        addChatBubble(text, kind, "");
    }

    private void addChatBubble(String text, int kind,
                               String media) {
        if (chatContainer == null || text == null) return;
        if (media == null) media = "";
        String shown = kind == 0 ? text : ChatText.forChat(text);
        if (shown.startsWith("🧑 أنت: ")) {
            shown = shown.substring("🧑 أنت: ".length());
        }
        chatTexts.add(text);
        chatKinds.add(kind);
        chatMedias.add(media);
        if (!restoringChat) {
            currentChat.add(text, kind, media);
            currentChat.trimTo(120);
            saveChatStore();
        }
        while (chatTexts.size() > 120) {
            chatTexts.remove(0);
            chatKinds.remove(0);
            if (!chatMedias.isEmpty()) chatMedias.remove(0);
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        TextView bubble = Ui.text(this, shown, 16f,
                Ui.TEXT, false);
        bubble.setLineSpacing(0, 1.25f);
        if (kind == 0 && !media.isEmpty()) {
            View preview = chatMediaPreview(media, false);
            if (preview != null) {
                LinearLayout.LayoutParams pp =
                        new LinearLayout.LayoutParams(
                                Ui.dp(this, 260),
                                Ui.dp(this, 200));
                pp.gravity = Gravity.END;
                pp.bottomMargin = Ui.dp(this, 6);
                row.addView(preview, pp);
            }
        }
        if (kind == 0) {
            // v28 reference: soft beige (dark: charcoal)
            // user bubble, wrapped, at the start side.
            bubble.setMaxWidth((int) (screenW * 0.78f));
            bubble.setPadding(Ui.dp(this, 16), Ui.dp(this, 11),
                    Ui.dp(this, 16), Ui.dp(this, 11));
            bubble.setBackground(Ui.chatBubble(true, this));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.gravity = Gravity.START;
            if (!shown.trim().isEmpty() || media.isEmpty()) {
                row.addView(bubble, bp);
            }
        } else {
            // v28 reference: avatar + name row over the reply.
            LinearLayout who = new LinearLayout(this);
            who.setOrientation(LinearLayout.HORIZONTAL);
            who.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            who.setGravity(Gravity.CENTER_VERTICAL);
            TextView avatar = Ui.text(this, "M7", 11f,
                    Ui.ACCENT, true);
            avatar.setGravity(Gravity.CENTER);
            avatar.setBackground(Ui.roundedStroke(Ui.CARD2,
                    Ui.STROKE_SOFT, 1, 999, this));
            who.addView(avatar, new LinearLayout.LayoutParams(
                    Ui.dp(this, 34), Ui.dp(this, 34)));
            TextView whoName = Ui.text(this,
                    "MZOU/7 AI  •", 13f, Ui.TEXT, true);
            LinearLayout.LayoutParams wn =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            wn.setMarginStart(Ui.dp(this, 8));
            who.addView(whoName, wn);
            row.addView(who, Ui.matchWrap(this, 2));
            // Agent/error: free flowing text, full width, no box.
            bubble.setPadding(Ui.dp(this, 6), Ui.dp(this, 8),
                    Ui.dp(this, 6), Ui.dp(this, 8));
            if (kind == 2) {
                bubble.setBackground(Ui.roundedStroke(
                        Ui.dark ? 0xFF2A211A : 0xFFF6EFE6,
                        Ui.ACCENT, 1, 18, this));
                bubble.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                        Ui.dp(this, 16), Ui.dp(this, 12));
            }
            // v25: no fox beside the reply reserving width —
            // the message is full screen width and clean. The
            // roaming fox overlays the corner only.
            row.addView(bubble, Ui.matchWrap(this, 0));
        }
        // v22 footer under every message: time + copy + 👍/👎.
        long msgAt = restoringChat
                ? (currentChat.startedAt > 0
                        ? currentChat.startedAt
                        : System.currentTimeMillis())
                : System.currentTimeMillis();
        msgTimes.add(msgAt);
        while (msgTimes.size() > 120) msgTimes.remove(0);
        row.addView(messageFooter(shown, msgAt),
                Ui.matchWrap(this, 2));

        LinearLayout.LayoutParams p = Ui.matchWrap(this, 6);
        chatContainer.addView(row, p);
        updateEmptyState();
        Ui.animateIn(row);
        scrollChatToBottom();
    }

    /** Append new real log lines from the service (never duplicates). */
    private void loadChatStore() {
        android.content.SharedPreferences prefs =
                getSharedPreferences("mzou7_chat", MODE_PRIVATE);
        currentChat = ChatHistoryLogic.decode(
                prefs.getString("current", ""));
        chatArchive = ChatHistoryLogic.decodeArchive(
                prefs.getString("archive", ""));
    }

    private void saveChatStore() {
        getSharedPreferences("mzou7_chat", MODE_PRIVATE).edit()
                .putString("current",
                        ChatHistoryLogic.encode(currentChat))
                .putString("archive", ChatHistoryLogic
                        .encodeArchive(chatArchive))
                .apply();
    }

    /** «محادثة جديدة»: archive the old one, open empty quietly. */
    private void startNewChat() {
        currentChat = ChatHistoryLogic.startNew(chatArchive,
                currentChat, System.currentTimeMillis());
        chatTexts.clear();
        chatKinds.clear();
        chatMedias.clear();
        if (chatContainer != null) chatContainer.removeAllViews();
        renderedLogVersion = FloatingService.logVersion();
        saveChatStore();
        updateEmptyState();
        if (headerMascot != null) headerMascot.celebrate();
    }

    private void showChatHistory() {
        loadChatStore();
        if (chatArchive.isEmpty()) {
            persistentNote("سجل المحادثات فاضي لسا. بس تبدأ "
                    + "محادثة جديدة، القديمة بتنحفظ هون.",
                    false);
            return;
        }
        final String[] titles =
                new String[chatArchive.size()];
        for (int i = 0; i < titles.length; i++) {
            titles[i] = "💬 " + chatArchive.get(i).titleAr();
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("سجل المحادثات")
                .setItems(titles,
                        new android.content.DialogInterface
                                .OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d,
                                    int which) {
                                ChatHistoryLogic.Conversation picked =
                                        chatArchive.remove(which);
                                if (!currentChat.isEmpty()) {
                                    chatArchive.add(0, currentChat);
                                }
                                currentChat = picked;
                                chatTexts.clear();
                                chatKinds.clear();
                                chatMedias.clear();
                                if (chatContainer != null) {
                                    chatContainer.removeAllViews();
                                }
                                restoringChat = true;
                                for (int i = 0;
                                        i < currentChat.texts.size();
                                        i++) {
                                    addChatBubble(
                                            currentChat.texts.get(i),
                                            currentChat.kinds.get(i),
                                            currentChat.mediaAt(i));
                                }
                                restoringChat = false;
                                renderedLogVersion =
                                        FloatingService.logVersion();
                                saveChatStore();
                            }
                        })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void syncChatFromLog() {
        java.util.List<String> log = FloatingService.logSnapshot();
        int version = FloatingService.logVersion();
        int fresh = version - renderedLogVersion;
        if (fresh < 0 || fresh > log.size()) fresh = log.size();
        for (int i = log.size() - fresh; i < log.size(); i++) {
            String line = log.get(i);
            if (pendingUserEcho != null && line.equals(pendingUserEcho)) {
                pendingUserEcho = null;
                continue; // already shown instantly on send
            }
            int kind = line.startsWith("🧑") ? 0
                    : (line.startsWith("⚠️") || line.startsWith("⛔")) ? 2 : 1;
            addChatBubble(line, kind);
        }
        renderedLogVersion = version;
    }


    // ------------------------------------------------ v22 drawer

    /**
     * v22 side drawer (like ChatGPT/Gemini): new chat, saved
     * conversations with title+date (open / rename / delete /
     * search), and below them tidy buttons: my account, settings,
     * permissions, voice & wake, appearance (white/black).
     * The home screen itself stays uncluttered.
     */
    private float drawerDownX;
    private float drawerDownY;
    private long drawerDownAt;
    private boolean drawerDragging;
    private boolean drawerOpening;

    /**
     * v30 finger-following drawer: edge swipe right opens,
     * swipe left on the open panel closes it, translation and
     * scrim alpha track the finger; release snaps by distance
     * or velocity. Vertical scrolling is never hijacked.
     */
    @Override
    public boolean dispatchTouchEvent(
            android.view.MotionEvent e) {
        int action = e.getActionMasked();
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            drawerDownX = e.getRawX();
            drawerDownY = e.getRawY();
            drawerDownAt = e.getEventTime();
            drawerDragging = false;
            drawerOpening = false;
        } else if (action
                == android.view.MotionEvent.ACTION_MOVE) {
            float dx = e.getRawX() - drawerDownX;
            float dy = e.getRawY() - drawerDownY;
            boolean horizontal = Math.abs(dx) > Ui.dp(this, 24)
                    && Math.abs(dx) > Math.abs(dy) * 1.6f;
            if (!drawerDragging && horizontal) {
                if (drawerPanel != null && dx < 0) {
                    drawerDragging = true;
                } else if (drawerPanel == null && dx > 0
                        && drawerDownX < Ui.dp(this, 28)) {
                    toggleDrawer(true);
                    if (drawerPanel != null) {
                        drawerPanel.animate().cancel();
                        drawerDragging = true;
                        drawerOpening = true;
                    }
                }
            }
            if (drawerDragging && drawerPanel != null) {
                int w = drawerPanel.getWidth() > 0
                        ? drawerPanel.getWidth()
                        : Ui.dp(this, 320);
                float tx = drawerOpening
                        ? Math.min(0f, -w + dx)
                        : Math.min(0f, dx);
                drawerPanel.setTranslationX(tx);
                if (drawerScrim != null) {
                    float open01 = 1f + tx / (float) w;
                    drawerScrim.setAlpha(Math.max(0f,
                            Math.min(1f, open01)));
                }
                return true;
            }
        } else if (action
                == android.view.MotionEvent.ACTION_UP
                || action
                        == android.view.MotionEvent
                                .ACTION_CANCEL) {
            if (drawerDragging && drawerPanel != null) {
                float dx = e.getRawX() - drawerDownX;
                long dt = Math.max(1,
                        e.getEventTime() - drawerDownAt);
                float velocity = dx / (float) dt; // px per ms
                int w = drawerPanel.getWidth() > 0
                        ? drawerPanel.getWidth()
                        : Ui.dp(this, 320);
                boolean close = drawerOpening
                        ? (dx < w * 0.35f && velocity < 0.6f)
                        : (dx < -w * 0.30f || velocity < -0.6f);
                drawerDragging = false;
                drawerOpening = false;
                if (close) {
                    closeDrawerAnimated();
                } else {
                    drawerPanel.animate().translationX(0f)
                            .setDuration(200).start();
                    if (drawerScrim != null) {
                        drawerScrim.animate().alpha(1f)
                                .setDuration(200).start();
                    }
                }
                return true;
            }
        }
        return super.dispatchTouchEvent(e);
    }

    private void closeDrawerAnimated() {
        if (drawerPanel == null) {
            toggleDrawer(false);
            return;
        }
        final View panel = drawerPanel;
        final View scrim = drawerScrim;
        int w = panel.getWidth() > 0
                ? panel.getWidth() : Ui.dp(this, 320);
        panel.animate().translationX(-w).setDuration(220)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (drawerPanel == panel) {
                            toggleDrawer(false);
                        }
                    }
                }).start();
        if (scrim != null) {
            scrim.animate().alpha(0f).setDuration(220).start();
        }
    }

    private void toggleDrawer(boolean open) {
        if (rootFrame == null) return;
        if (!open) {
            if (drawerScrim != null) {
                rootFrame.removeView(drawerScrim);
                drawerScrim = null;
                drawerPanel = null;
            }
            return;
        }
        if (drawerScrim != null) { toggleDrawer(false); return; }
        loadChatStore();
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(0x66000000);
        drawerScrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
            }
        });
        rootFrame.addView(drawerScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        drawerPanel.setBackground(Ui.roundedStroke(
                Ui.dark ? 0xFF14100D : 0xFFFFFFFF,
                Ui.STROKE_SOFT, 1, 0, this));
        // v25: compact paddings + navigation-bar safe inset so
        // the pinned bottom buttons are never clipped below
        // the screen (v24 bug on Galaxy A05).
        final int drawerPadBottom = Ui.dp(this,
                DrawerLayoutMath.PAD_BOTTOM);
        drawerPanel.setPadding(Ui.dp(this, 14), Ui.dp(this,
                DrawerLayoutMath.PAD_TOP), Ui.dp(this, 14),
                drawerPadBottom);
        drawerPanel.setOnApplyWindowInsetsListener(
                new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets
                    onApplyWindowInsets(View v,
                            android.view.WindowInsets insets) {
                int bottom = insets.getSystemWindowInsetBottom();
                int top = insets.getSystemWindowInsetTop();
                v.setPadding(v.getPaddingLeft(),
                        Ui.dp(MainActivity.this,
                                DrawerLayoutMath.PAD_TOP) + top,
                        v.getPaddingRight(),
                        drawerPadBottom + bottom);
                return insets;
            }
        });
        final int screenHdp = (int) (getResources()
                .getDisplayMetrics().heightPixels
                / getResources().getDisplayMetrics().density);
        final boolean drawerCompact =
                DrawerLayoutMath.compact(screenHdp, 48);
        int panelW = Math.min(Ui.dp(this, 320),
                (int) (getResources().getDisplayMetrics()
                        .widthPixels * 0.84f));
        // v30: panel physically on the LEFT; swipe left
        // closes it following the finger, chat reappears.
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.LEFT);
        rootFrame.addView(drawerPanel, pp);
        drawerPanel.setTranslationX(-panelW);
        drawerPanel.animate().translationX(0f).setDuration(240)
                .start();

        // v26: clear X at the top of the drawer closes it;
        // tapping the scrim or swiping the panel away too.
        LinearLayout closeRow = new LinearLayout(this);
        closeRow.setOrientation(LinearLayout.HORIZONTAL);
        closeRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        closeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView closeTitle = Ui.text(this,
                "MZOU/7 AI · MASS", 15, Ui.TEXT, true);
        closeRow.addView(closeTitle, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ImageButton closeX = Ui.iconButton(this, "close",
                false, "إغلاق القائمة الجانبية");
        closeX.setBackgroundColor(Color.TRANSPARENT);
        closeX.setElevation(0);
        closeX.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                toggleDrawer(false);
            }
        });
        closeRow.addView(closeX, new LinearLayout.LayoutParams(
                Ui.dp(this, DrawerLayoutMath.CLOSE_ROW_H),
                Ui.dp(this, DrawerLayoutMath.CLOSE_ROW_H)));
        drawerPanel.addView(closeRow, Ui.matchWrap(this, 2));
        MascotView drawerFox = new MascotView(this);
        drawerFox.setFreeFox(true);
        int drawerMood = FoxMood.current(this);
        drawerFox.setMoodEnergy(FoxMood.tailFactor(drawerMood),
                FoxMood.bounceFactor(drawerMood));
        LinearLayout.LayoutParams drawerFoxParams =
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 38), Ui.dp(this,
                                DrawerLayoutMath.FOX_H));
        drawerFoxParams.gravity = Gravity.CENTER_HORIZONTAL;
        if (drawerCompact) drawerFox.setVisibility(View.GONE);
        drawerPanel.addView(drawerFox, drawerFoxParams);
        TextView title = Ui.text(this, "MZOU/7 AI", 19,
                Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        if (drawerCompact) title.setVisibility(View.GONE);
        drawerPanel.addView(title, Ui.matchWrap(this, 0));
        TextView sub = Ui.text(this,
                FoxMood.statusAr(drawerMood)
                        + " · محرك Lover Up · MASS",
                12.5f, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        if (drawerCompact) sub.setVisibility(View.GONE);
        drawerPanel.addView(sub, Ui.matchWrap(this, 2));

        Button newChat = Ui.button(this, "＋ محادثة جديدة",
                Ui.ACCENT, Color.WHITE);
        newChat.setMinHeight(Ui.dp(this,
                DrawerLayoutMath.NEW_CHAT_H));
        newChat.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        newChat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                startNewChat();
            }
        });
        drawerPanel.addView(newChat, Ui.matchWrap(this,
                DrawerLayoutMath.NEW_CHAT_MARGIN));

        final EditText search = new EditText(this);
        search.setHint("ابحث بالمحادثات…");
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setBackground(Ui.roundedStroke(Ui.CARD,
                Ui.STROKE_SOFT, 1, 14, this));
        search.setSingleLine(true);
        search.setMinHeight(Ui.dp(this,
                DrawerLayoutMath.SEARCH_H));
        search.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        drawerPanel.addView(search, Ui.matchWrap(this,
                DrawerLayoutMath.SEARCH_MARGIN));

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ScrollView listScroll = new ScrollView(this);
        listScroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        listScroll.addView(list);
        drawerPanel.addView(listScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        fillDrawerChats(list, "");
        search.addTextChangedListener(
                new android.text.TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) {
                fillDrawerChats(list, s == null ? ""
                        : s.toString());
            }
            @Override public void afterTextChanged(
                    android.text.Editable e) {}
        });

        TextView linkedHead = Ui.text(this,
                "المنصات المرتبطة", 13, Ui.MUTED, true);
        if (drawerCompact) linkedHead.setVisibility(View.GONE);
        drawerPanel.addView(linkedHead, Ui.matchWrap(this,
                DrawerLayoutMath.LINKED_HEAD_MARGIN));
        StringBuilder linkedLine = new StringBuilder();
        for (LinkedApps.App app : LinkedApps.APPS) {
            if (linkedLine.length() > 0) linkedLine.append(" · ");
            linkedLine.append(app.nameAr).append(" ")
                    .append(LinkedApps.isLinked(this, app)
                            ? "✅" : "○");
        }
        TextView linkedSummary = Ui.text(this,
                linkedLine.toString(), 11.5f, Ui.MUTED, false);
        linkedSummary.setMaxLines(1);
        linkedSummary.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        if (drawerCompact) {
            linkedSummary.setVisibility(View.GONE);
        }
        drawerPanel.addView(linkedSummary, Ui.matchWrap(this,
                DrawerLayoutMath.LINKED_SUMMARY_MARGIN));
        drawerPanel.addView(drawerButton("التطبيقات المرتبطة",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showLinkedApps();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("الإشعارات",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showNotifySettings();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("حسابي",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                startActivity(new Intent(MainActivity.this,
                        LoginActivity.class));
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("الإعدادات",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                startActivity(new Intent(MainActivity.this,
                        SettingsActivity.class));
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("الأذونات",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showSettings();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("الصوت والنداء",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showVoiceSpeaker();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("ذاكرتي عنك",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showMemoryScreen();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton(
                foxVisible() ? "إخفاء الثعلب" : "إظهار الثعلب",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                toggleFoxVisibility();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        drawerPanel.addView(drawerButton("تحديث التطبيق",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                showUpdateDialog();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
        final boolean darkNow = PlatformSettings.darkTheme(this);
        drawerPanel.addView(drawerButton(
                darkNow ? "المظهر: أسود ← بدّل لأبيض"
                        : "المظهر: أبيض ← بدّل لأسود",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                PlatformSettings.setDarkTheme(
                        MainActivity.this, !darkNow);
                Ui.applyTheme(!darkNow);
                recreate();
            }
        }), Ui.matchWrap(this,
                DrawerLayoutMath.BOTTOM_BUTTON_MARGIN));
    }

    /** v25: show/hide the corner fox (setting + long press). */
    private boolean foxVisible() {
        return getSharedPreferences("mzou7_float", MODE_PRIVATE)
                .getBoolean("fox_visible", true);
    }

    private void applyFoxVisibility() {
        updateEmptyState();
    }

    private void toggleFoxVisibility() {
        boolean now = !foxVisible();
        getSharedPreferences("mzou7_float", MODE_PRIVATE)
                .edit().putBoolean("fox_visible", now).apply();
        applyFoxVisibility();
        addChatBubble(now
                ? "رجع الثعلب. كبسة مطولة عليه "
                        + "بتخفيه."
                : "خفيت الثعلب. بتقدر ترجّعه من القائمة "
                        + "الجانبية: إظهار الثعلب.", 1);
    }

    /** v25 memory screen: what it saved, delete any memory. */
    private void showMemoryScreen() {
        final java.util.List<LongMemory.Memory> memories =
                LongMemory.load(this);
        if (memories.isEmpty()) {
            addChatBubble("ذاكرتي عنك فاضية لسا. احكيلي عنك "
                    + "وعن مشاريعك وشو بتحب، وبحفظها هون.",
                    1);
            return;
        }
        String[] labels = new String[memories.size()];
        for (int i = 0; i < memories.size(); i++) {
            LongMemory.Memory m = memories.get(i);
            labels[i] = "[" + LongMemory.kindAr(m.kind) + "] "
                    + m.text + "  ✕ حذف";
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("ذاكرتي عنك — اكبس أي ذكرى لحذفها")
                .setItems(labels,
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        LongMemory.deleteAt(MainActivity.this,
                                which);
                        addChatBubble(" حذفت هالذكرى من "
                                + "ذاكرتي.", 1);
                        showMemoryScreen();
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    /** v24 per-type notification toggles + permission. */
    private void showNotifySettings() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.POST_NOTIFICATIONS}, 77);
        }
        final boolean[] states =
                new boolean[AppNotify.TYPES.length];
        for (int i = 0; i < states.length; i++) {
            states[i] = AppNotify.enabled(this,
                    AppNotify.TYPES[i]);
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("الإشعارات")
                .setMultiChoiceItems(AppNotify.LABELS_AR, states,
                        new android.content.DialogInterface
                                .OnMultiChoiceClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which, boolean checked) {
                        AppNotify.setEnabled(MainActivity.this,
                                AppNotify.TYPES[which], checked);
                    }
                })
                .setPositiveButton("تمام", null)
                .show();
    }

    private Button drawerButton(String label,
                                View.OnClickListener click) {
        Button b = Ui.button(this, label, Ui.CARD2, Ui.TEXT);
        // v25: compact pinned buttons so all seven fit above
        // the navigation bar on Galaxy A05.
        b.setMinHeight(Ui.dp(this,
                DrawerLayoutMath.BOTTOM_BUTTON_H));
        b.setTextSize(14);
        b.setPadding(Ui.dp(this, 14), Ui.dp(this, 7),
                Ui.dp(this, 14), Ui.dp(this, 7));
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setOnClickListener(click);
        return b;
    }

    private boolean showArchivedChats = false;

    private void fillDrawerChats(LinearLayout list, String query) {
        list.removeAllViews();
        String q = query == null ? "" : query.trim();
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("d/M/yyyy",
                        java.util.Locale.US);
        java.util.List<Integer> order =
                new java.util.ArrayList<Integer>();
        for (int i = 0; i < chatArchive.size(); i++) {
            if (!chatArchive.get(i).archived
                    && chatArchive.get(i).pinned) order.add(i);
        }
        for (int i = 0; i < chatArchive.size(); i++) {
            if (!chatArchive.get(i).archived
                    && !chatArchive.get(i).pinned) order.add(i);
        }
        int shown = 0;
        for (int idx : order) {
            if (addDrawerChatRow(list, idx, q, fmt)) shown++;
        }
        int archivedCount = 0;
        for (ChatHistoryLogic.Conversation c : chatArchive) {
            if (c.archived) archivedCount++;
        }
        if (archivedCount > 0) {
            Button arch = Ui.button(this,
                    (showArchivedChats ? "▾ " : "▸ ")
                            + "المؤرشفة (" + archivedCount + ")",
                    Ui.CARD2, Ui.MUTED);
            arch.setGravity(Gravity.START
                    | Gravity.CENTER_VERTICAL);
            final LinearLayout listRef = list;
            final String qRef = q;
            arch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    showArchivedChats = !showArchivedChats;
                    fillDrawerChats(listRef, qRef);
                }
            });
            list.addView(arch, Ui.matchWrap(this, 8));
            if (showArchivedChats) {
                for (int i = 0; i < chatArchive.size(); i++) {
                    if (chatArchive.get(i).archived) {
                        addDrawerChatRow(list, i, q, fmt);
                    }
                }
            }
        }
        if (shown == 0 && archivedCount == 0) {
            TextView empty = Ui.text(this,
                    q.isEmpty()
                            ? "ما في محادثات محفوظة لسا."
                            : "ما لقيت محادثة فيها «" + q + "».",
                    13, Ui.MUTED, false);
            list.addView(empty, Ui.matchWrap(this, 10));
        }
    }

    private boolean addDrawerChatRow(LinearLayout list,
            final int idx, String q,
            java.text.SimpleDateFormat fmt) {
        ChatHistoryLogic.Conversation c = chatArchive.get(idx);
        String title = c.titleAr();
        if (!q.isEmpty() && !title.contains(q)) return false;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button open = Ui.button(this,
                (c.pinned ? "📌 " : "") + title + "\n"
                        + (c.startedAt > 0
                                ? fmt.format(new java.util.Date(
                                        c.startedAt)) : ""),
                Ui.CARD, Ui.TEXT);
        open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        open.setTextSize(13.5f);
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toggleDrawer(false);
                openArchivedChat(idx);
            }
        });
        row.addView(open, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button more = Ui.button(this, "⋮", Ui.CARD2, Ui.TEXT);
        more.setContentDescription("خيارات المحادثة");
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                chatOptionsDialog(idx);
            }
        });
        row.addView(more, new LinearLayout.LayoutParams(
                Ui.dp(this, 44),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        list.addView(row, Ui.matchWrap(this, 6));
        return true;
    }

    private void openArchivedChat(int idx) {
        if (idx < 0 || idx >= chatArchive.size()) return;
        ChatHistoryLogic.Conversation picked =
                chatArchive.remove(idx);
        if (!currentChat.isEmpty()) {
            chatArchive.add(0, currentChat);
        }
        currentChat = picked;
        chatTexts.clear();
        chatKinds.clear();
        chatMedias.clear();
        if (chatContainer != null) chatContainer.removeAllViews();
        restoringChat = true;
        for (int i = 0; i < currentChat.texts.size(); i++) {
            addChatBubble(currentChat.texts.get(i),
                    currentChat.kinds.get(i),
                    currentChat.mediaAt(i));
        }
        restoringChat = false;
        renderedLogVersion = FloatingService.logVersion();
        saveChatStore();
    }

    private void chatOptionsDialog(final int idx) {
        if (idx < 0 || idx >= chatArchive.size()) return;
        final ChatHistoryLogic.Conversation c =
                chatArchive.get(idx);
        String[] items = {"إعادة تسمية",
                c.pinned ? "إلغاء التثبيت" : "تثبيت بأعلى القائمة",
                c.archived ? "استرجاع من الأرشيف" : "أرشفة",
                "حذف"};
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle(c.titleAr())
                .setItems(items,
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        if (which == 0) {
                            renameChatDialog(idx);
                        } else if (which == 1) {
                            c.pinned = !c.pinned;
                            saveChatStore();
                            toggleDrawer(false);
                            toggleDrawer(true);
                        } else if (which == 2) {
                            c.archived = !c.archived;
                            saveChatStore();
                            toggleDrawer(false);
                            toggleDrawer(true);
                        } else {
                            new AlertDialog.Builder(
                                    MainActivity.this,
                                    R.style.DialogTheme)
                                    .setTitle("حذف المحادثة؟")
                                    .setMessage("رح تنحذف «"
                                            + c.titleAr()
                                            + "» نهائياً.")
                                    .setPositiveButton("احذف",
                                            new android.content
                                                    .DialogInterface
                                                    .OnClickListener() {
                                        @Override public void
                                                onClick(
                                                android.content
                                                        .DialogInterface
                                                        dd, int w) {
                                            chatArchive.remove(idx);
                                            saveChatStore();
                                            toggleDrawer(false);
                                            toggleDrawer(true);
                                        }
                                    })
                                    .setNegativeButton("إلغاء", null)
                                    .show();
                        }
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void renameChatDialog(final int idx) {
        final EditText input = new EditText(this);
        input.setText(chatArchive.get(idx).titleAr());
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("إعادة تسمية المحادثة")
                .setView(input)
                .setPositiveButton("حفظ",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int w) {
                        String name = input.getText().toString()
                                .trim();
                        if (!name.isEmpty()
                                && idx < chatArchive.size()) {
                            ChatHistoryLogic.Conversation c =
                                    chatArchive.get(idx);
                            c.title = name.replaceAll("\\s+", " ");
                            saveChatStore();
                        }
                        toggleDrawer(false);
                        toggleDrawer(true);
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }


    /** v30: drawn copy/like/dislike icons, never emoji. */
    private LinearLayout messageFooter(final String shown,
                                       long at) {
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        footer.setGravity(Gravity.LEFT
                | Gravity.CENTER_VERTICAL);
        String time = new java.text.SimpleDateFormat("h:mm a",
                java.util.Locale.US).format(new java.util.Date(at));
        TextView timeView = Ui.text(this, time, 10f,
                Ui.MUTED, false);
        final ImageButton copy = footerIcon("copy", "نسخ");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData
                            .newPlainText("MZOU/7 AI", shown));
                }
                copy.setImageDrawable(Ui.drawnIcon(
                        MainActivity.this, "check", Ui.ACCENT));
            }
        });
        footer.addView(copy);
        final ImageButton like = footerIcon("like", "عجبتني");
        final ImageButton dislike = footerIcon("dislike",
                "ما عجبتني");
        like.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                saveFeedback(shown, true);
                like.setImageDrawable(Ui.drawnIcon(
                        MainActivity.this, "like", Ui.ACCENT));
                dislike.setImageDrawable(Ui.drawnIcon(
                        MainActivity.this, "dislike", Ui.MUTED));
            }
        });
        footer.addView(like);
        dislike.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                saveFeedback(shown, false);
                dislike.setImageDrawable(Ui.drawnIcon(
                        MainActivity.this, "dislike", Ui.ACCENT));
                like.setImageDrawable(Ui.drawnIcon(
                        MainActivity.this, "like", Ui.MUTED));
                addChatBubble("تمام، سجّلت إن الرد ما عجبك "
                        + "ورح أراعي هالشي بردودي الجاية. "
                        + "إذا بدك، قولّي شو كان ناقص.", 1);
            }
        });
        footer.addView(dislike);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.setMarginStart(Ui.dp(this, 6));
        footer.addView(timeView, tp);
        return footer;
    }

    private ImageButton footerIcon(String kind, String desc) {
        ImageButton b = new ImageButton(this);
        b.setImageDrawable(Ui.drawnIcon(this, kind, Ui.MUTED));
        b.setContentDescription(desc);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setElevation(0);
        b.setPadding(Ui.dp(this, 15), Ui.dp(this, 15),
                Ui.dp(this, 15), Ui.dp(this, 15));
        b.setScaleType(android.widget.ImageView
                .ScaleType.FIT_CENTER);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        return b;
    }

    /** Ratings are saved and fed back into future replies. */
    private void saveFeedback(String text, boolean liked) {
        android.content.SharedPreferences prefs =
                getSharedPreferences("mzou7_feedback", MODE_PRIVATE);
        String key = liked ? "liked" : "disliked";
        String old = prefs.getString(key, "");
        String snippet = text == null ? ""
                : text.replace('\n', ' ');
        if (snippet.length() > 160) {
            snippet = snippet.substring(0, 160);
        }
        String joined = snippet + "\n" + (old == null ? "" : old);
        String[] parts = joined.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(parts.length, 8); i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(parts[i]);
        }
        prefs.edit().putString(key, sb.toString()).apply();
    }

    // ------------------------------------------------ linked apps

    /** v22 «التطبيقات المرتبطة» section (drawer + settings). */
    private void showLinkedApps() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 14),
                Ui.dp(this, 18), Ui.dp(this, 14));
        TextView honesty = Ui.text(this, LinkedApps.honestyAr(),
                13, Ui.MUTED, false);
        box.addView(honesty, Ui.matchWrap(this, 4));
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(list);
        box.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 430)));
        java.util.List<LinkedApps.App> allApps =
                new java.util.ArrayList<LinkedApps.App>();
        for (LinkedApps.App a : LinkedApps.APPS) allApps.add(a);
        java.util.List<LinkedApps.App> games =
                LinkedApps.installedGames(this);
        allApps.addAll(games);
        int appIndex = 0;
        for (final LinkedApps.App app : allApps) {
            if (appIndex == LinkedApps.APPS.length
                    && !games.isEmpty()) {
                TextView gamesHead = Ui.text(this,
                        "🎮 ألعابك المثبتة (اربط أي لعبة وبفتحها "
                                + "وبساعدك وبتلعب فردي/تدريب "
                                + "بإشرافك؛ لا لعب تنافسي أونلاين "
                                + "ولا أشعة ولا أيم بوت)",
                        13, Ui.ACCENT, true);
                list.addView(gamesHead, Ui.matchWrap(this, 14));
            }
            appIndex++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView info = Ui.text(this,
                    app.nameAr + "\n" + app.whatAr + "\n"
                            + LinkedApps.stateAr(this, app),
                    13.5f, Ui.TEXT, false);
            row.addView(info, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f));
            boolean linked = LinkedApps.isLinked(this, app);
            Button action = Ui.button(this,
                    linked ? "فك الربط" : "اربط",
                    linked ? Ui.CARD2 : Ui.ACCENT,
                    linked ? Ui.TEXT : Color.WHITE);
            action.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (LinkedApps.isLinked(
                            MainActivity.this, app)) {
                        LinkedApps.setLinked(
                                MainActivity.this, app, false);
                        addChatBubble("فكيت ربط " + app.nameAr
                                + ".", 1);
                    } else {
                        String status = LinkedApps.openForConnect(
                                MainActivity.this, app);
                        addChatBubble(status, 1);
                        confirmLinkDialog(app);
                    }
                }
            });
            row.addView(action, new LinearLayout.LayoutParams(
                    Ui.dp(this, 92),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            list.addView(row, Ui.matchWrap(this, 10));
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("التطبيقات المرتبطة")
                .setView(box)
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void confirmLinkDialog(final LinkedApps.App app) {
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("ربط " + app.nameAr)
                .setMessage("سجّلت دخولك بـ" + app.nameAr
                        + " على هاتفك؟ إذا أي، أكّد الربط وبصير "
                        + "أشتغل عليه بأوامرك مباشرة. إذا لا، "
                        + "ما بينحسب مرتبطاً.")
                .setPositiveButton("أي، سجّلت — اربط",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int w) {
                        if (!LinkedApps.isInstalled(
                                MainActivity.this, app)) {
                            addChatBubble(app.nameAr
                                    + " مو مثبّت لسا، فما "
                                    + "حسبته مرتبطاً. نزّله "
                                    + "أولاً.", 2);
                            return;
                        }
                        LinkedApps.setLinked(
                                MainActivity.this, app, true);
                        addChatBubble("ارتبط " + app.nameAr
                                + " ✓ قولّي أي مهمة عليه "
                                + "وبنفّذها مباشرة.", 1);
                    }
                })
                .setNegativeButton("لسا", null)
                .show();
    }


    // ---- v23 attachments: preview first, send only on press ----

    private void openAttachmentPicker() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        pick.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"image/*", "video/*"});
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, REQ_ATTACH_MEDIA);
        } catch (Exception e) {
            addChatBubble(" ما قدرت أفتح منتقي الملفات: "
                    + e.getMessage(), 2);
        }
    }

    /** Stage picked/shared media: preview only, never auto-send. */
    private void stageAttachment(Uri uri) {
        if (uri == null) return;
        String mime = null;
        try { mime = getContentResolver().getType(uri); }
        catch (Exception ignored) {}
        String kind = AttachmentLogic.kindForMime(
                mime, describeUri(uri));
        if (kind.isEmpty()) {
            addChatBubble("هاد الملف مش صورة ولا فيديو، "
                    + "فما أرفقته.", 2);
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        staging.stage(uri.toString(), kind);
        renderAttachmentStrip();
        copyAttachmentToPrivate(uri, kind);
        if (composerInput != null) composerInput.requestFocus();
    }

    /**
     * Copy into app-private storage so the preview survives
     * reopening even if the original grant/file goes away.
     */
    private void copyAttachmentToPrivate(final Uri uri,
                                         final String kind) {
        final AttachmentLogic.Pending pending = findPending(uri);
        if (pending == null || uri.toString().startsWith("file:"))
            return;
        pending.copying = true;
        new Thread(new Runnable() {
            @Override public void run() {
                String copied = null;
                try {
                    java.io.File dir = new java.io.File(
                            getFilesDir(), "chat_media");
                    if (!dir.exists()) dir.mkdirs();
                    String ext = "video".equals(kind)
                            ? ".mp4" : ".jpg";
                    java.io.File out = new java.io.File(dir,
                            System.currentTimeMillis() + "_"
                                    + Math.abs(uri.toString()
                                            .hashCode()) + ext);
                    java.io.InputStream in =
                            getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception("no stream");
                    java.io.FileOutputStream fos =
                            new java.io.FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                    fos.close();
                    in.close();
                    if (out.length() > 0) {
                        copied = Uri.fromFile(out).toString();
                    }
                } catch (Exception ignored) {}
                final String finalCopied = copied;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        pending.copying = false;
                        if (finalCopied != null
                                && staging.items.contains(pending)) {
                            pending.uri = finalCopied;
                            renderAttachmentStrip();
                        }
                        if (pendingSendAfterCopy
                                && !anyCopying()) {
                            pendingSendAfterCopy = false;
                            sendFromComposer();
                        }
                    }
                });
            }
        }, "mzou7-attach-copy").start();
    }

    private AttachmentLogic.Pending findPending(Uri uri) {
        for (AttachmentLogic.Pending p : staging.items) {
            if (p.uri.equals(uri.toString())) return p;
        }
        return null;
    }

    private boolean anyCopying() {
        for (AttachmentLogic.Pending p : staging.items) {
            if (p.copying) return true;
        }
        return false;
    }

    /** Preview strip above the composer with delete + add-more. */
    private void renderAttachmentStrip() {
        if (attachmentStrip == null) return;
        attachmentStrip.removeAllViews();
        if (staging.isEmpty()) {
            attachmentStrip.setVisibility(View.GONE);
            return;
        }
        attachmentStrip.setVisibility(View.VISIBLE);
        TextView label = Ui.text(this,
                "مرفق جاهز — اكتب سؤالك واضغط إرسال بس تخلص:",
                12.5f, Ui.MUTED, true);
        attachmentStrip.addView(label, Ui.matchWrap(this, 2));
        android.widget.HorizontalScrollView scroll =
                new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (int i = 0; i < staging.items.size(); i++) {
            final int index = i;
            AttachmentLogic.Pending pending =
                    staging.items.get(i);
            FrameLayout cell = new FrameLayout(this);
            View preview = chatMediaPreview(
                    pending.mediaString(), true);
            if (preview != null) {
                cell.addView(preview,
                        new FrameLayout.LayoutParams(
                                Ui.dp(this, 92), Ui.dp(this, 92)));
            }
            Button del = Ui.button(this, "✕", Ui.ACCENT,
                    Color.WHITE);
            del.setTextSize(12);
            del.setMinHeight(Ui.dp(this, 26));
            del.setMinWidth(Ui.dp(this, 26));
            del.setPadding(0, 0, 0, 0);
            del.setElevation(Ui.dp(this, 6));
            del.setContentDescription("حذف المرفق");
            del.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    staging.removeAt(index);
                    renderAttachmentStrip();
                }
            });
            FrameLayout.LayoutParams dp =
                    new FrameLayout.LayoutParams(
                            Ui.dp(this, 26), Ui.dp(this, 26),
                            Gravity.TOP | Gravity.END);
            dp.setMargins(0, Ui.dp(this, 4),
                    Ui.dp(this, 4), 0);
            cell.addView(del, dp);
            del.bringToFront();
            LinearLayout.LayoutParams cp =
                    new LinearLayout.LayoutParams(
                            Ui.dp(this, 92), Ui.dp(this, 92));
            cp.setMarginEnd(Ui.dp(this, 8));
            row.addView(cell, cp);
        }
        Button more = Ui.button(this, "＋\nالمزيد",
                Ui.CARD2, Ui.ACCENT);
        more.setContentDescription("إضافة صورة أو فيديو ثاني");
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                openAttachmentPicker();
            }
        });
        row.addView(more, new LinearLayout.LayoutParams(
                Ui.dp(this, 92), Ui.dp(this, 92)));
        scroll.addView(row);
        attachmentStrip.addView(scroll, Ui.matchWrap(this, 2));
    }

    /** Decoded thumbnail bitmap for an image/video uri. */
    private android.graphics.Bitmap mediaThumbnail(Uri uri,
                                                   String kind,
                                                   int maxDim) {
        try {
            if ("video".equals(kind)) {
                android.media.MediaMetadataRetriever r =
                        new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(this, uri);
                    android.graphics.Bitmap f = r.getFrameAtTime(
                            500000,
                            android.media.MediaMetadataRetriever
                                    .OPTION_CLOSEST_SYNC);
                    if (f == null) f = r.getFrameAtTime(0);
                    return f;
                } finally {
                    try { r.release(); } catch (Exception ignored) {}
                }
            }
            android.graphics.BitmapFactory.Options bounds =
                    new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            java.io.InputStream in =
                    getContentResolver().openInputStream(uri);
            if (in == null) return null;
            android.graphics.BitmapFactory.decodeStream(
                    in, null, bounds);
            in.close();
            android.graphics.BitmapFactory.Options opts =
                    new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = MediaAnalyzer
                    .calculateInSampleSize(bounds.outWidth,
                            bounds.outHeight, maxDim);
            in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            android.graphics.Bitmap bmp =
                    android.graphics.BitmapFactory.decodeStream(
                            in, null, opts);
            in.close();
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Real preview inside the chat (never a file icon): image
     * tappable to enlarge, video thumbnail with play button.
     */
    private View chatMediaPreview(final String media,
                                  boolean small) {
        final String kind = AttachmentLogic.kindOfMediaString(media);
        final String uriText =
                AttachmentLogic.uriOfMediaString(media);
        if (kind.isEmpty() || uriText.isEmpty()) return null;
        final Uri uri = Uri.parse(uriText);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.glassSoft(22, this));
        android.widget.ImageView img =
                new android.widget.ImageView(this);
        img.setScaleType(
                android.widget.ImageView.ScaleType.CENTER_CROP);
        android.graphics.Bitmap bmp = mediaThumbnail(
                uri, kind, small ? 256 : 720);
        if (bmp != null) {
            img.setImageBitmap(bmp);
        } else {
            img.setBackgroundColor(Ui.CARD2);
        }
        frame.addView(img, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        if ("video".equals(kind)) {
            TextView play = Ui.text(this, "▶", small ? 26 : 44,
                    Color.WHITE, true);
            play.setGravity(Gravity.CENTER);
            play.setShadowLayer(8, 0, 2, Color.BLACK);
            frame.addView(play, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            frame.setContentDescription("تشغيل الفيديو");
        } else {
            frame.setContentDescription("تكبير الصورة");
        }
        frame.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                if ("video".equals(kind)) {
                    playChatVideo(uri);
                } else {
                    showChatImageFull(uri);
                }
            }
        });
        return frame;
    }

    private void showChatImageFull(Uri uri) {
        android.graphics.Bitmap bmp = mediaThumbnail(
                uri, "image", 1600);
        if (bmp == null) {
            addChatBubble("ما قدرت أفتح الصورة مكبرة؛ "
                    + "يمكن الملف الأصلي انحذف.", 2);
            return;
        }
        android.widget.ImageView img =
                new android.widget.ImageView(this);
        img.setImageBitmap(bmp);
        img.setAdjustViewBounds(true);
        img.setScaleType(
                android.widget.ImageView.ScaleType.FIT_CENTER);
        final AlertDialog dialog = new AlertDialog.Builder(
                this, R.style.DialogTheme)
                .setView(img)
                .setNegativeButton("سكّر", null)
                .create();
        img.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
            }
        });
        dialog.show();
    }

    private void playChatVideo(Uri uri) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, "video/*");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(view);
        } catch (Exception e) {
            addChatBubble("ما قدرت أشغّل الفيديو: "
                    + e.getMessage(), 2);
        }
    }

    /** v26 Lover Up learning cycles settings + log. */
    private void showLoverLearnDialog() {
        final boolean[] on = {LoverLearn.enabled(this)};
        final boolean[] wifi = {LoverLearn.wifiOnly(this)};
        String[] items = {
                "دورات تعلّم دورية (بإذنك)",
                "واي فاي بس (حتى ما أصرف بياناتك)"};
        boolean[] checked = {on[0], wifi[0]};
        new android.app.AlertDialog.Builder(this)
                .setTitle("تطوير Lover Up المستمر")
                .setMessage(LoverLearn.statusAr(this)
                        + "\n\nبقرأ عن النماذج الكبيرة "
                        + "والأدوات الجديدة، وبستخرج أفكاراً "
                        + "ومهارات قابلة للتطبيق وبحفظها "
                        + "بذاكرتي وبستعملها بردودي ومهامي. "
                        + "بحدود بطارية فوق 25% أو شحن. "
                        + "بصراحة: تطوير معرفة ومهارات "
                        + "وتوجيه، مو نسخ نماذج ولا تدريب "
                        + "أوزان.")
                .setMultiChoiceItems(items, checked,
                        new android.content.DialogInterface
                                .OnMultiChoiceClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which, boolean isChecked) {
                        if (which == 0) on[0] = isChecked;
                        else wifi[0] = isChecked;
                    }
                })
                .setPositiveButton("حفظ",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        LoverLearn.setEnabled(
                                MainActivity.this, on[0]);
                        LoverLearn.setWifiOnly(
                                MainActivity.this, wifi[0]);
                        addChatBubble(on[0]
                                ? "فعّلت دورات تعلّمي. بصير "
                                        + "أطوّر حالي كل "
                                        + LoverLearn.intervalHours(
                                                MainActivity.this)
                                        + " ساعة وأحفظ شو تعلمت "
                                        + "بذاكرتي. اسألني: شو "
                                        + "تعلمت اليوم؟"
                                : "طفيت دورات التعلم. "
                                        + "ذاكرتي ومهاراتي "
                                        + "المحفوظة بتضل معي.",
                                1);
                        if (on[0] && LoverLearn.dueNow(
                                MainActivity.this)) {
                            LoverLearn.runCycle(
                                    MainActivity.this, false,
                                    null);
                        }
                    }
                })
                .setNeutralButton("تعلّم هلا",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        LoverLearn.setEnabled(
                                MainActivity.this, true);
                        addChatBubble("بلّشت دورة تعلم هلا… "
                                + "بقرأ آخر النماذج والأدوات "
                                + "وبحفظ المفيد بذاكرتي.", 1);
                        LoverLearn.runCycle(MainActivity.this,
                                true, new LoverLearn.Callback() {
                            @Override public void onDone(
                                    final String reportAr) {
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        addChatBubble(reportAr, 1);
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("شو تعلمت اليوم",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        addChatBubble(LoverLearn.todayAr(
                                MainActivity.this), 1);
                    }
                })
                .show();
    }

    /**
     * v26 in-app update: check the configured release URL,
     * download and install over the current app. Honest when
     * no hosting URL is configured yet.
     */
    private void showUpdateDialog() {
        final EditText urlInput = new EditText(this);
        urlInput.setHint("رابط ملف الإصدار JSON (اختياري)");
        urlInput.setText(AppUpdater.releaseUrl(this));
        urlInput.setSingleLine(true);
        urlInput.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int pad = Ui.dp(this, 18);
        urlInput.setPadding(pad, pad, pad, pad);
        new android.app.AlertDialog.Builder(this)
                .setTitle("تحديث التطبيق — v"
                        + AppUpdater.currentVersionCode(this))
                .setMessage("التحديث بينزل وبيتثبت فوق النسخة "
                        + "الحالية بنفس توقيع MASS، بدون حذف "
                        + "وبدون ما تخسر محادثاتك أو إعداداتك. "
                        + "بيحتاج رابط إصدارات مضبوط مرة وحدة؛ "
                        + "إذا ما في رابط لسا، ما في تحديث "
                        + "وهمي — حط الرابط هون وبصير يفحص "
                        + "لحاله وينبّهك.")
                .setView(urlInput)
                .setPositiveButton("افحص التحديث",
                        new android.content.DialogInterface
                                .OnClickListener() {
                    @Override public void onClick(
                            android.content.DialogInterface d,
                            int which) {
                        AppUpdater.setReleaseUrl(
                                MainActivity.this,
                                urlInput.getText().toString());
                        addChatBubble("عم أفحص التحديث…", 1);
                        AppUpdater.check(MainActivity.this,
                                new AppUpdater.Callback() {
                            @Override public void onResult(
                                    final AppUpdater.Release r,
                                    final String errorAr) {
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        if (r == null) {
                                            addChatBubble(errorAr, 1);
                                            return;
                                        }
                                        if (!AppUpdater.isNewer(r,
                                                AppUpdater
                                                .currentVersionCode(
                                                MainActivity.this))) {
                                            addChatBubble("أنت على "
                                                    + "أحدث نسخة. "
                                                    + "ما في تحديث "
                                                    + "جديد هلا.", 1);
                                            return;
                                        }
                                        AppUpdater.notifyIfNewer(
                                                MainActivity.this, r);
                                        new android.app.AlertDialog
                                                .Builder(
                                                MainActivity.this)
                                                .setTitle("في تحديث "
                                                        + "جديد v"
                                                        + r.versionName)
                                                .setMessage(r.notes
                                                        .isEmpty()
                                                        ? "بينزل "
                                                        + "وبيتثبت فوق "
                                                        + "الحالي بدون "
                                                        + "حذف."
                                                        : r.notes)
                                                .setPositiveButton(
                                                        "نزّل وحدّث",
                                                        new android
                                                        .content
                                                        .DialogInterface
                                                        .OnClickListener() {
                                                    @Override
                                                    public void onClick(
                                                    android.content
                                                    .DialogInterface dd,
                                                    int w) {
                                                        addChatBubble(
                                                        AppUpdater
                                                        .downloadAndInstall(
                                                        MainActivity
                                                        .this, r), 1);
                                                    }
                                                })
                                                .setNegativeButton(
                                                        "بعدين", null)
                                                .show();
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    /**
     * v28 reference capsule composer: + | اسألني أي شيء |
     * send | mic, all 48dp, pinned, translucent. No model
     * chip: Lover Up is always on and picks the path itself.
     * Mic = live dictation into this composer; the top-corner
     * wave button opens the voice conversation.
     */
    private ImageButton composerMic;
    private VoiceEngine dictationEngine;
    private boolean dictating = false;
    private String dictationBase = "";

    private LinearLayout composerBar() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        attachmentStrip = new LinearLayout(this);
        attachmentStrip.setOrientation(LinearLayout.VERTICAL);
        attachmentStrip.setLayoutDirection(
                View.LAYOUT_DIRECTION_RTL);
        attachmentStrip.setBackground(Ui.glassSoft(26, this));
        attachmentStrip.setPadding(Ui.dp(this, 12), Ui.dp(this, 8),
                Ui.dp(this, 12), Ui.dp(this, 8));
        attachmentStrip.setVisibility(View.GONE);
        LinearLayout.LayoutParams stripParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        stripParams.bottomMargin = Ui.dp(this, 8);
        wrap.addView(attachmentStrip, stripParams);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable barBg =
                Ui.glassSoft(999, this);
        barBg.setAlpha(238);
        bar.setBackground(barBg);
        bar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6),
                Ui.dp(this, 6), Ui.dp(this, 6));
        bar.setElevation(Ui.dp(this, 8));

        ImageButton attach = Ui.iconButton(this, "plus",
                false, "إرفاق صورة أو فيديو");
        attach.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                openAttachmentPicker();
            }
        });
        bar.addView(attach, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));

        composerInput = new EditText(this);
        composerInput.setHint("اسألني أي شيء…");
        composerInput.setHintTextColor(Ui.MUTED);
        composerInput.setTextColor(Ui.TEXT);
        composerInput.setTextSize(16);
        composerInput.setMaxLines(3);
        composerInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composerInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        composerInput.setBackgroundColor(Color.TRANSPARENT);
        composerInput.setPadding(Ui.dp(this, 10), Ui.dp(this, 10),
                Ui.dp(this, 10), Ui.dp(this, 10));
        composerInput.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        composerInput.setTextDirection(View.TEXT_DIRECTION_RTL);
        composerInput.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override public boolean onEditorAction(
                            TextView v, int actionId,
                            android.view.KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_SEND) {
                            sendFromComposer();
                            return true;
                        }
                        return false;
                    }
                });
        composerInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s,
                    int start, int before, int count) {
                if (headerMascot != null) {
                    float x = ((s.length() % 12) / 11f) * 1.4f - 0.7f;
                    headerMascot.lookAt(x, 0.65f);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        bar.addView(composerInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton send = Ui.iconButton(this, "send",
                true, "إرسال");
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                sendFromComposer();
            }
        });
        bar.addView(send, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));

        composerMic = Ui.iconButton(this, "mic",
                false, "إملاء صوتي داخل المحادثة");
        composerMic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                toggleDictation();
            }
        });
        bar.addView(composerMic, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));

        wrap.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        renderAttachmentStrip();
        return wrap;
    }

    /**
     * v28 composer dictation: tap mic, talk, his words appear
     * live in the composer while he speaks; when he finishes
     * the final transcript lands and is sent.
     */
    private void toggleDictation() {
        if (dictating) {
            if (dictationEngine != null) {
                dictationEngine.stopListeningAndTranscribe();
            }
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO},
                    REQ_DICTATION_MIC);
            return;
        }
        if (!voiceConsent()) {
            new AlertDialog.Builder(this)
                    .setTitle("موافقة الإملاء الصوتي")
                    .setMessage("حتى يظهر كلامك مباشرة "
                            + "بالمحادثة، تسجيلك بيروح لخدمة "
                            + "تفريغ مجانية خاصة بالتطبيق "
                            + "(مو Google) وبيحتاج إنترنت. "
                            + "موافق؟")
                    .setPositiveButton("موافق، بلّش",
                            new android.content.DialogInterface
                                    .OnClickListener() {
                        @Override public void onClick(
                                android.content.DialogInterface d,
                                int w) {
                            getSharedPreferences("mzou7_float",
                                    MODE_PRIVATE).edit()
                                    .putBoolean(
                                            "voice_cloud_consent",
                                            true).apply();
                            toggleDictation();
                        }
                    })
                    .setNegativeButton("إلغاء", null)
                    .show();
            return;
        }
        dictationBase = composerInput == null ? ""
                : composerInput.getText().toString().trim();
        dictationEngine = new VoiceEngine(this,
                new VoiceEngine.Listener() {
            @Override public void onState(
                    VoiceEngine.State state, String detail) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (state == VoiceEngine.State.RECORDING) {
                            dictating = true;
                            if (composerInput != null) {
                                composerInput.setHint(
                                        "عم بسمعك… احكي");
                            }
                        }
                    }
                });
            }
            @Override public void onLevel(float level01) {}
            @Override public void onPartial(final String text) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (composerInput == null) return;
                        String shown = dictationBase.isEmpty()
                                ? text
                                : dictationBase + " " + text;
                        composerInput.setText(shown);
                        composerInput.setSelection(
                                shown.length());
                    }
                });
            }
            @Override public void onTranscript(
                    final String text, String provider) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        dictating = false;
                        if (composerInput != null) {
                            composerInput.setHint(
                                    "اسألني أي شيء…");
                            String shown = dictationBase.isEmpty()
                                    ? text.trim()
                                    : dictationBase + " "
                                            + text.trim();
                            composerInput.setText(shown);
                            composerInput.setSelection(
                                    shown.length());
                        }
                        // Finished speaking: send it.
                        sendFromComposer();
                    }
                });
            }
            @Override public void onError(final String message) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        dictating = false;
                        if (composerInput != null) {
                            composerInput.setHint(
                                    "اسألني أي شيء…");
                        }
                        addChatBubble(message, 2);
                    }
                });
            }
            @Override public void onSpeechDone(boolean done) {}
        });
        dictating = dictationEngine.startListening(true,
                PlatformSettings.voiceSettings(this), true);
        if (!dictating && composerInput != null) {
            composerInput.setHint("اسألني أي شيء…");
        }
    }

    // ---- v19 drawing: drawing-app first, generation extra ----

    private String lastImageSubject = "";
    private java.io.File lastImageFile = null;
    private Uri lastImageGalleryUri = null;

    private String installedDrawingApp() {
        for (String[] app : ImageGen.DRAWING_APPS) {
            try {
                getPackageManager().getPackageInfo(app[0], 0);
                return app[1];
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void handleImageCommand(String task) {
        final String subject = ImageGen.subjectOf(task);
        final ImageGen.Style style = ImageGen.detectStyle(task);
        lastImageSubject = subject;
        if (headerMascot != null) {
            headerMascot.setMode(MascotView.Mode.THINKING);
        }
        if (ImageGen.wantsReadyImage(task)) {
            addChatBubble("تمام، رح أولّدلك صورة جاهزة "
                    + "بأسلوب " + ImageGen.styleLabelAr(style)
                    + " عن «" + subject + "»…", 1);
            generateImageNow(subject, style);
            return;
        }
        String app = installedDrawingApp();
        if (app != null) {
            addChatBubble("لقيت تطبيق رسم عندك: " + app
                    + ". رح أفتحه وأرسم فيه «" + subject
                    + "» بضربات وألوان وطبقات.", 1);
            String plan = ImageGen.drawingPlanTask(
                    subject, style, app);
            if (!FloatingService.submitCommand(plan)) {
                addChatBubble("حتى أرسم داخل " + app
                        + " لازم الفقاعة وإمكانية الوصول "
                        + "يكونوا مفعّلين. فعّلهم من الإعدادات "
                        + "وقلّي «ارجعي كملي الشغل»، أو قلّي "
                        + "«ولّد صورة جاهزة» وبولّدها فوراً.", 2);
            }
            return;
        }
        // No drawing app: download the official free one with
        // exact package match, then draw after install.
        addChatBubble("ما لقيت تطبيق رسم على هاتفك، فرح "
                + "أنزّلك " + ImageGen.DOWNLOAD_NAME
                + " الرسمي المجاني من المتجر (نفس التطبيق "
                + "بالضبط)، وبعد ما يثبّت قلّي «ارجعي كملي "
                + "الشغل» وبرسم فيه «" + subject + "». "
                + "وإذا بدك صورة جاهزة هلق قلّي «ولّد صورة "
                + "جاهزة».", 1);
        getSharedPreferences("mzou7_account", MODE_PRIVATE)
                .edit()
                .putString("pending_drawing_subject", subject)
                .putString("pending_drawing_style",
                        style.name())
                .apply();
        try {
            Intent store = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id="
                            + ImageGen.DOWNLOAD_PACKAGE));
            store.setPackage("com.android.vending");
            startActivity(store);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/"
                                + "store/apps/details?id="
                                + ImageGen.DOWNLOAD_PACKAGE)));
            } catch (Exception e2) {
                addChatBubble(" ما قدرت أفتح المتجر: "
                        + e2.getMessage(), 2);
            }
        }
    }

    private void generateImageNow(final String subject,
                                  final ImageGen.Style style) {
        ImageGen.generate(this, subject, style,
                new ImageGen.Callback() {
            @Override public void onImage(
                    final java.io.File file,
                    final Uri galleryUri) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        lastImageFile = file;
                        lastImageGalleryUri = galleryUri;
                        addChatImage(file, subject, style,
                                galleryUri != null);
                        if (headerMascot != null) {
                            headerMascot.celebrate();
                        }
                    }
                });
            }

            @Override public void onError(final String message) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(" " + message, 2);
                        if (headerMascot != null) {
                            headerMascot.setMode(
                                    MascotView.Mode.ERROR);
                        }
                    }
                });
            }
        });
    }

    /** Generated image inside the chat, with share/edit. */
    private void addChatImage(final java.io.File file,
                              final String subject,
                              final ImageGen.Style style,
                              boolean inGallery) {
        if (chatContainer == null) return;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        android.graphics.Bitmap bmp =
                android.graphics.BitmapFactory.decodeFile(
                        file.getAbsolutePath());
        if (bmp != null) {
            android.widget.ImageView img =
                    new android.widget.ImageView(this);
            img.setImageBitmap(bmp);
            img.setAdjustViewBounds(true);
            img.setBackground(Ui.glassSoft(26, this));
            img.setPadding(Ui.dp(this, 6), Ui.dp(this, 6),
                    Ui.dp(this, 6), Ui.dp(this, 6));
            img.setElevation(Ui.dp(this, 6));
            LinearLayout.LayoutParams ip =
                    new LinearLayout.LayoutParams(
                            Ui.dp(this, 300),
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT);
            ip.gravity = Gravity.CENTER_HORIZONTAL;
            row.addView(img, ip);
        }
        TextView caption = Ui.text(this,
                "رسمة «" + subject + "» بأسلوب "
                        + ImageGen.styleLabelAr(style)
                        + (inGallery
                                ? " · انحفظت بمعرض صورك "
                                        + "(Pictures/MZOU7 AI)"
                                : " · انحفظت داخل التطبيق"),
                13.5f, Ui.MUTED, false);
        caption.setGravity(Gravity.CENTER);
        row.addView(caption, Ui.matchWrap(this, 8));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        actions.setGravity(Gravity.CENTER);
        Button share = Ui.button(this, "مشاركة",
                Ui.CARD2, Ui.ACCENT);
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                try {
                    Uri uri = lastImageGalleryUri;
                    if (uri == null) {
                        addChatBubble("الصورة محفوظة داخل "
                                + "التطبيق، بس ما قدرت "
                                + "أوصلها للمعرض للمشاركة.", 2);
                        return;
                    }
                    Intent send = new Intent(
                            Intent.ACTION_SEND);
                    send.setType("image/jpeg");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.addFlags(Intent
                            .FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(send,
                            "شارك الرسمة"));
                } catch (Exception e) {
                    addChatBubble(" ما قدرت أشاركها: "
                            + e.getMessage(), 2);
                }
            }
        });
        actions.addView(share, new LinearLayout.LayoutParams(
                Ui.dp(this, 130), Ui.dp(this, 48)));
        Button again = Ui.button(this, "نسخة ثانية",
                Ui.CARD2, Ui.TEXT);
        LinearLayout.LayoutParams againParams =
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 130), Ui.dp(this, 48));
        againParams.setMarginStart(Ui.dp(this, 10));
        again.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                addChatBubble("تمام، نسخة ثانية عن «"
                        + subject + "»…", 1);
                generateImageNow(subject, style);
            }
        });
        actions.addView(again, againParams);
        row.addView(actions, Ui.matchWrap(this, 8));
        chatContainer.addView(row, Ui.matchWrap(this, 14));
        Ui.animateIn(row);
        scrollChatToBottom();
    }

    private void sendFromComposer() {
        String task = composerInput.getText().toString().trim();
        if (!staging.isEmpty()) {
            if (anyCopying()) {
                pendingSendAfterCopy = true;
                addChatBubble("⏳ لحظة، عم جهّز المرفق "
                        + "وببعت فوراً بس يخلص.", 1);
                return;
            }
            // The user's own send press: now (and only now)
            // the media enters the chat and analysis starts.
            java.util.List<AttachmentLogic.Pending> sentItems =
                    staging.pressSend();
            renderAttachmentStrip();
            composerInput.setText("");
            String ask = task.isEmpty()
                    ? "حلّل هاد وقلّي شو فيه" : task;
            for (int i = 0; i < sentItems.size(); i++) {
                addChatBubble(i == 0 ? "🧑 أنت: " + ask : "",
                        0, sentItems.get(i).mediaString());
            }
            analyzeStagedSequentially(sentItems, ask, 0);
            return;
        }
        if (task.isEmpty()) {
            addChatBubble("اكتب أو قل مهمة أولاً. مثال: افتحلي الواتس "
                    + "وابعت لأحمد إني جاي", 1);
            return;
        }
        composerInput.setText("");
        dispatchTask(task);
    }

    /** Instant user bubble, then the system router takes over. */
    private void dispatchTask(String rawTask) {
        addChatBubble(" أنت: " + rawTask, 0);
        pendingUserEcho = "🧑 أنت: " + rawTask;
        AssistantPersona.recordExchange(this, rawTask, "");
        AssistantPersona.Invocation invocation =
                AssistantPersona.stripInvocation(rawTask,
                        AssistantPersona.name(this));
        String task = invocation.invoked
                ? invocation.command.trim() : rawTask.trim();
        // v28: analyse every word and correct dialect typos
        // mentally, answer the intent («كم الشاعة» = الساعة).
        TypoFix.Result typo = TypoFix.correct(task);
        if (typo.changed()) task = typo.corrected;
        if (AssistantPersona.isNameQuestion(task)) {
            addChatBubble(AssistantPersona.nameReply(
                    AssistantPersona.name(this)), 1);
            return;
        }
        String newName = AssistantPersona.parseRename(task);
        if (!newName.isEmpty()
                && !FloatingService.isRunning()) {
            String saved = AssistantPersona.saveName(this, newName);
            WakeListenerService.onNameChanged(this, saved);
            if (headerTitle != null) {
                headerTitle.setText("MZOU/7 AI");
            }
            addChatBubble(AssistantPersona.renameReply(saved)
                    + " إذا كان نداء الاسم مفعّلاً، علّمني الاسم "
                    + "الجديد من ⚙️ حتى يسمعه المستمع.", 1);
            return;
        }
        if (task.isEmpty()) {
            addChatBubble(AssistantPersona.greeting(
                    AssistantPersona.name(this)), 1);
            if (headerMascot != null) headerMascot.celebrate();
            return;
        }
        if (WakeListenerService.isDisableCommand(task)) {
            WakeListenerService.stop(this);
            addChatBubble("تمام، وقفت مستمع النداء.", 1);
            return;
        }
        if (WakeListenerService.isEnableCommand(task)) {
            showSettings();
            addChatBubble("فعّل «نداء الاسم» من الإعدادات "
                    + "وعلّمني صوت الاسم مرة وحدة.", 1);
            return;
        }
        // v30: conversation FIRST, before every handler, so
        // greetings/personal questions can never become a
        // task («مرحبا كيف حالك انت من وين»).
        if (ChatIntent.isGreetingOrPersonal(task)
                || SystemRouter.route(task)
                        == SystemRouter.Route.CHAT) {
            if (ChatIntent.classify(task)
                    == ChatIntent.Intent.UNCERTAIN
                    && !ChatIntent.isGreetingOrPersonal(task)) {
                addChatBubble(ChatIntent.clarifyAr(task), 1);
                return;
            }
            ChatReply.reply(this, task, new ChatReply.Callback() {
                @Override public void onReply(final String text) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            addChatBubble(text, 1);
                        }
                    });
                }
            });
            return;
        }
        // v30 data analysis + defensive security by speech.
        if (ShieldAndroid.handle(this, task,
                new ShieldAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(text, error ? 2 : 1);
                    }
                });
            }
        })) {
            return;
        }
        // v30 phone coding + PC companion by natural speech.
        if (CompanionAndroid.handle(this, task,
                new CompanionAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(text, error ? 2 : 1);
                    }
                });
            }
        })) {
            return;
        }
        // v30 programming brain by natural speech, no buttons.
        if (CodeCraftAndroid.handle(this, task,
                new CodeCraftAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(text, error ? 2 : 1);
                    }
                });
            }
        })) {
            addChatBubble("تمام، عم بكتب الكود وبراجعه "
                    + "وبفحصه قبل ما أسلّمك ياه.", 1);
            return;
        }
        String learn = LearningStore.handleCommand(this, task);
        if (learn != null) {
            addChatBubble(learn, 1);
            return;
        }
        if (LearningStore.classifyCommand(task)
                == LearningStore.CMD_CLEAR) {
            new AlertDialog.Builder(this, R.style.DialogTheme)
                    .setTitle("مسح ذاكرة التعلم؟")
                    .setMessage("رح أمسح الدروس والأخطاء المحفوظة. "
                            + "مهاراتك ومشاريعك ما بتنمسح.")
                    .setPositiveButton("امسح",
                            new android.content.DialogInterface
                                    .OnClickListener() {
                                @Override public void onClick(
                                        android.content.DialogInterface d,
                                        int w) {
                                    LearningStore.clearAll(
                                            MainActivity.this);
                                    addChatBubble("تمام، مسحت ذاكرة "
                                            + "التعلم.", 1);
                                }
                            })
                    .setNegativeButton("لا", null)
                    .show();
            return;
        }
        // v27 content brain: algorithms, ideas, routine,
        // calendar, scheduled licensed publish.
        if (ContentAndroid.handle(this, this, task,
                new ContentAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(
                                VoiceLoopPolicy.ensureReply(text),
                                error ? 2 : 1);
                    }
                });
            }
        })) {
            return;
        }
        // v28 shade/QS tiles before daily wifi/bluetooth.
        if (QuickSettingsAndroid.handle(this, this, task,
                new QuickSettingsAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(text, error ? 2 : 1);
                    }
                });
            }
        })) {
            return;
        }
        // v22 daily asks (time/location/weather/prices/notes…)
        // answer instantly here, never as a task or dead chat.
        if (DailyAndroid.handle(this, this, task,
                new DailyAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(
                                VoiceLoopPolicy.ensureReply(text),
                                error ? 2 : 1);
                    }
                });
            }
        })) {
            return;
        }
        // v19 drawing: drawing-app first, generation extra.
        if (ImageGen.isImageCommand(task)
                || ImageGen.isImageEditCommand(task,
                        lastImageFile != null
                                || !lastImageSubject.isEmpty())) {
            if (ImageGen.isImageEditCommand(task,
                    lastImageFile != null)
                    && !ImageGen.isImageCommand(task)) {
                String edited = lastImageSubject + "، "
                        + task;
                addChatBubble("تمام، رح أعدّل الرسمة: «"
                        + task + "»…", 1);
                generateImageNow(edited,
                        ImageGen.detectStyle(task));
            } else {
                handleImageCommand(task);
            }
            return;
        }
        // v16: ordinary talk = conversation reply, never a task.
        if (SystemRouter.route(task) == SystemRouter.Route.CHAT) {
            if (ChatIntent.classify(task)
                    == ChatIntent.Intent.UNCERTAIN) {
                addChatBubble(ChatIntent.clarifyAr(task), 1);
                return;
            }
            if (headerMascot != null) {
                headerMascot.setMode(MascotView.Mode.THINKING);
            }
            ChatReply.reply(this, task, new ChatReply.Callback() {
                @Override public void onReply(final String text) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            addChatBubble(text, 1);
                            if (headerMascot != null) {
                                headerMascot.setState(
                                        FloatingService.state());
                            }
                        }
                    });
                }
            });
            return;
        }
        if (headerMascot != null) {
            headerMascot.setMode(MascotView.Mode.THINKING);
        }
        if (FloatingService.submitCommand(task)) return;
        // Service not running: information/system routes still work
        // here; execution routes start the service (or explain).
        SystemRouter.Route route = SystemRouter.route(task);
        switch (route) {
            case HELP:
            case SKILLS:
            case PROJECTS:
            case TASKS:
            case TOOLS:
            case PLATFORMS:
            case APPS:
            case PROJECT_MEMORY:
                addChatBubble(SystemInfo.answer(this, route, task), 1);
                return;
            case NEGATED:
                addChatBubble("تمام، ما فتحت شي مثل ما طلبت. "
                        + "بس تطلب شغل ببدأ فوراً.", 1);
                return;
            case NAMED_OPEN: {
                ToolCatalog.Tool tool = ExternalTools.named(task);
                if (tool == null) {
                    addChatBubble("ما فهمت أي تطبيق قصدت. "
                            + "سمّيه مثل ما بيظهر عندك.", 2);
                    return;
                }
                ExternalLauncher.Result res =
                        ExternalLauncher.openOrdinary(this, tool);
                addChatBubble(res.messageAr, res.opened ? 1 : 2);
                return;
            }
            case PHONE_TASK: {
                PhoneTools.PhoneCommand cmd =
                        PhoneTools.parseCommand(task);
                if (cmd == null) {
                    addChatBubble(" ما فهمت أمر الهاتف.", 2);
                    return;
                }
                switch (cmd.kind) {
                    case PhoneTools.CMD_SET_ALARM:
                    case PhoneTools.CMD_SET_REMINDER:
                    case PhoneTools.CMD_CALL_CONTACT:
                        handleAssistantActionMain(task, cmd);
                        return;
                    case PhoneTools.CMD_PICK_FILE:
                    case PhoneTools.CMD_PICK_IMAGE:
                    case PhoneTools.CMD_PICK_VIDEO:
                    case PhoneTools.CMD_PICK_FOLDER:
                    case PhoneTools.CMD_INSTALL_APK:
                        startPhoneCommand(cmd.kind);
                        return;
                    case PhoneTools.CMD_INSTALL_APP:
                        addChatBubble(PhoneTools.openExactAppStore(
                                this, cmd.arg).arabic, 1);
                        return;
                    case PhoneTools.CMD_APP_INFO:
                        addChatBubble(PhoneTools.appInfoByName(
                                this, cmd.arg).arabic, 1);
                        return;
                    case PhoneTools.CMD_FORCE_STOP:
                        addChatBubble(PhoneTools.forceStopByName(
                                this, cmd.arg).arabic, 1);
                        return;
                    case PhoneTools.CMD_SHIZUKU_STEPS:
                        addChatBubble(PhoneTools.shizukuStatus(this)
                                .summaryArabic() + "\n\n"
                                + PhoneTools.SHIZUKU_STEPS_ARABIC, 1);
                        return;
                    case PhoneTools.CMD_SHIZUKU_OPEN:
                        addChatBubble(PhoneTools.openShizukuApp(
                                this).arabic, 1);
                        return;
                    case PhoneTools.CMD_SHARE_TEXT:
                        addChatBubble(PhoneTools.shareText(
                                this, cmd.arg).arabic, 1);
                        return;
                    case PhoneTools.CMD_SMS_DRAFT:
                        addChatBubble(PhoneTools.openSmsDraft(
                                this, cmd.number, cmd.arg).arabic, 1);
                        return;
                    case PhoneTools.CMD_DIAL_DRAFT:
                        addChatBubble(PhoneTools.openDialDraft(
                                this, cmd.number).arabic, 1);
                        return;
                    default:
                        addChatBubble(" أمر هاتف غير معروف.", 2);
                        return;
                }
            }
            case SKILL_DELETE: {
                String q = task.replaceAll(
                        "(?i)احذف مهارة|امسح مهارة|احذف المهارة|امسح المهارة",
                        "").trim();
                addChatBubble(SkillStore.deleteOne(this, q), 1);
                return;
            }
            case PROJECT_MEMORY_CLEAR:
                new AlertDialog.Builder(this)
                        .setTitle("مسح ذاكرة المشاريع؟")
                        .setMessage("رح تنمسح ذاكرة المشاريع كلها نهائياً.")
                        .setPositiveButton("امسح",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content.DialogInterface d,
                                            int w) {
                                        addChatBubble(CoreHub
                                                .clearProjectMemory(
                                                        MainActivity.this),
                                                1);
                                    }
                                })
                        .setNegativeButton("إلغاء", null)
                        .show();
                return;
            case TASKS_CLEAR:
                new AlertDialog.Builder(this)
                        .setTitle("مسح سجل المهام؟")
                        .setMessage("رح ينمسح سجل مهام الأدوات المحفوظ نهائياً.")
                        .setPositiveButton("امسح",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content.DialogInterface d,
                                            int w) {
                                        addChatBubble(CoreHub
                                                .clearSavedTasks(
                                                        MainActivity.this),
                                                1);
                                    }
                                })
                        .setNegativeButton("إلغاء", null)
                        .show();
                return;
            case SKILLS_CLEAR:
                new AlertDialog.Builder(this)
                        .setTitle("مسح المهارات المتعلمة؟")
                        .setMessage("رح تنمسح كل المهارات اللي تعلّمها "
                                + "من مهامك السابقة نهائياً.")
                        .setPositiveButton("امسح",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content.DialogInterface d,
                                            int w) {
                                        SkillStore.clearAll(
                                                MainActivity.this);
                                        addChatBubble(" مسحت كل "
                                                + "المهارات المتعلمة.", 1);
                                    }
                                })
                        .setNegativeButton("إلغاء", null)
                        .show();
                return;
            case CREATION_AUTO:
            case EXTERNAL_NAMED: {
                // v14: start now. Service runs the durable job; if
                // overlay is missing the job is still saved queued
                // and starts when permission/service return.
                if (startWorkService(task, false)) {
                    addChatBubble(" ببدأ الشغل فوراً: بختار "
                            + "الأداة المناسبة وبفتحها وبشتغل "
                            + "جواتها، وبيكمل بالطابور.", 1);
                } else {
                    WorkStore.enqueue(this, task,
                            ExternalTools.jobCategory(task));
                    WorkScheduler.schedule(this, 60000);
                    refreshWorkBanner();
                    addChatBubble(" حفظت الشغل بالطابور. فعّل إذن "
                            + "الظهور فوق التطبيقات من ⚙️ وبيبدأ "
                            + "لحاله فوراً، أو قل «ارجعي كملي "
                            + "الشغل» بعد التفعيل.", 2);
                }
                return;
            }
            case CATEGORY_OPEN: {
                ToolCatalog.Tool tool = ExternalTools.categoryChoice(
                        task, PhoneTools.installedPackages(this));
                if (tool == null) {
                    tool = ExternalTools.autoChoice(task,
                            PhoneTools.installedPackages(this));
                }
                ExternalLauncher.Result res =
                        ExternalLauncher.openOrdinary(this, tool);
                addChatBubble(res.messageAr + "\n"
                        + ExternalTools.freeReasonAr(tool),
                        res.opened ? 1 : 2);
                return;
            }
            case EXTERNAL_FREE: {
                if (ExternalTools.isCreationRequest(task)) {
                    if (startWorkService(task, false)) {
                        addChatBubble(" ببدأ الشغل فوراً بالأداة "
                                + "المناسبة.", 1);
                    } else {
                        WorkStore.enqueue(this, task,
                                ExternalTools.jobCategory(task));
                        refreshWorkBanner();
                        addChatBubble(" حفظت الشغل بالطابور؛ "
                                + "فعّل إذن الظهور وبيبدأ لحاله.", 2);
                    }
                    return;
                }
                ToolCatalog.Tool tool = ExternalTools.autoChoice(
                        task, PhoneTools.installedPackages(this));
                ExternalLauncher.Result res =
                        ExternalLauncher.openOrdinary(this, tool);
                addChatBubble(res.messageAr + "\n"
                        + ExternalTools.freeReasonAr(tool),
                        res.opened ? 1 : 2);
                return;
            }
            case RESUME: {
                if (startWorkService(null, true)) {
                    addChatBubble("▶ برجع أكمل الشغل من نفس "
                            + "النقطة.", 1);
                } else {
                    WorkScheduler.notifyResume(this);
                    addChatBubble(" الشغل محفوظ، بس إذن الظهور "
                            + "فوق التطبيقات غير مفعّل فما قدرت "
                            + "أكمل جوات الأداة. فعّله من ⚙️ وبعدين "
                            + "قل «ارجعي كملي الشغل».", 2);
                }
                return;
            }
            case STOP: {
                WorkEngine.Job job = WorkStore.resumeCandidate(this);
                if (job != null
                        && job.status == WorkEngine.Status.RUNNING) {
                    job.status = WorkEngine.Status.PAUSED;
                    WorkStore.update(this, job);
                }
                refreshWorkBanner();
                addChatBubble(" أوقفت الشغل وحفظت خطوته. قل "
                        + "«ارجعي كملي الشغل» وبكمل.", 1);
                return;
            }
            case INSTALL_TOOL:
                addChatBubble(ExternalLauncher.openPlayListing(this,
                        ExternalTools.named(task)), 1);
                return;
            case SETTINGS:
                showSettings();
                return;
            case BUBBLE_HIDE:
                addChatBubble(" الفقاعة مو شغّالة أصلاً.", 1);
                return;
            case PAUSE: {
                boolean paused = FloatingService.pauseCurrentTask();
                if (!paused) {
                    WorkEngine.Job job = WorkStore.resumeCandidate(this);
                    if (job != null
                            && job.status == WorkEngine.Status.RUNNING) {
                        job.status = WorkEngine.Status.PAUSED;
                        WorkStore.update(this, job);
                        paused = true;
                    }
                }
                refreshWorkBanner();
                addChatBubble(paused
                        ? "⏸ أوقفت الشغل مؤقتاً وحفظت خطوته. قل "
                                + "«ارجعي كملي الشغل» وبكمل."
                        : "⚠️ ما في شغل شغال أوقفه مؤقتاً.", 1);
                return;
            }
            case CANCEL: {
                boolean cancelled = FloatingService.cancelCurrentTask()
                        || CoreHub.cancelCurrent();
                if (!cancelled) {
                    WorkEngine.Job job = WorkStore.resumeCandidate(this);
                    if (job != null && job.isActive()) {
                        job.status = WorkEngine.Status.CANCELLED;
                        WorkStore.update(this, job);
                        cancelled = true;
                    }
                }
                refreshWorkBanner();
                addChatBubble(cancelled
                        ? "🛑 ألغيت الشغل الحالي."
                        : "⚠️ ما في شغل ألغيه.", 1);
                return;
            }
            case GAME_CHEAT_REFUSE:
                addChatBubble(GameEngine.refusalTextAr(), 1);
                return;
            case GAME_BACKGROUND:
                addChatBubble(GameEngine.backgroundTextAr(), 1);
                return;
            case GAME_SKILLS:
                addChatBubble(GameStore.skillsTextAr(this), 1);
                return;
            case GAME_SKILL_DELETE: {
                String norm = CommandParser.normalize(task);
                if (norm.contains("مهارات الالعاب")
                        || norm.contains("كل مهارات")) {
                    addChatBubble(" مسحت "
                            + GameStore.clearAllSkills(this)
                            + " مهارة ألعاب محفوظة.", 1);
                } else {
                    addChatBubble(GameStore.deleteSkill(this, task), 1);
                }
                return;
            }
            case CALL_ANSWER:
                addChatBubble(WindowCallTools.answerCall(this).arabic, 1);
                return;
            case CALL_END:
                addChatBubble(WindowCallTools.endCall(this).arabic, 1);
                return;
            case SPEAKER_ON:
                addChatBubble(WindowCallTools.setSpeaker(this, true)
                        .arabic, 1);
                return;
            case SPEAKER_OFF:
                addChatBubble(WindowCallTools.setSpeaker(this, false)
                        .arabic, 1);
                return;
            default:
                break;
        }
        if (!Settings.canDrawOverlays(this)) {
            addChatBubble(" ما قدرت أبدأ: إذن الظهور فوق "
                    + "التطبيقات غير مفعّل، وهو ضروري للفقاعة "
                    + "والتنفيذ فوق التطبيقات. مهمتك محفوظة هون؛ "
                    + "فعّل الإذن وبعدين أعد إرسالها.", 2);
            new AlertDialog.Builder(this, R.style.DialogTheme)
                    .setTitle("ناقص إذن الظهور فوق التطبيقات")
                    .setMessage("الخطوات:\n١) اضغط «فتح إعداد "
                            + "الظهور» تحت.\n٢) اختر MZOU/7 AI "
                            + "وفعّل «السماح بالظهور فوق "
                            + "التطبيقات».\n٣) ارجع هون وأعد "
                            + "إرسال مهمتك — هي محفوظة بالمحادثة.")
                    .setPositiveButton("فتح إعداد الظهور",
                            new android.content.DialogInterface
                                    .OnClickListener() {
                                @Override public void onClick(
                                        android.content.DialogInterface d,
                                        int w) {
                                    startActivity(new Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:"
                                                    + getPackageName())));
                                }
                            })
                    .setNegativeButton("لاحقاً", null)
                    .show();
            return;
        }
        addChatBubble(" بشغّل النظام وببدأ مهمتك…", 1);
        Intent i = new Intent(this, FloatingService.class);
        i.putExtra("run_task", task);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private void handleAssistantActionMain(
            final String task, PhoneTools.PhoneCommand cmd) {
        AssistantActions.Parsed p = cmd.assistant;
        if (p == null) {
            addChatBubble(" ما فهمت الطلب.", 2);
            return;
        }
        if ("alarm".equals(p.kind)) {
            AssistantActions.Result r =
                    AssistantActions.setAlarm(this, p);
            addChatBubble(r.arabic, r.ok ? 1 : 2);
            if (r.ok) {
                final int hour = p.hour;
                final int minute = p.minute;
                uiHandler.postDelayed(new Runnable() {
                    @Override public void run() {
                        boolean verified = AssistantActions
                                .verifyNextAlarm(MainActivity.this,
                                        hour, minute);
                        String msg = verified
                                ? "خلصت، ضبطت المنبه على "
                                        + AssistantActions.timeAr(
                                                hour, minute) + "."
                                : "طلبت ضبط المنبه على "
                                        + AssistantActions.timeAr(
                                                hour, minute)
                                        + "، بس ما قدرت أتأكد من "
                                        + "تطبيق الساعة. إذا ظهرت "
                                        + "شاشته أكّد الحفظ.";
                        addChatBubble(msg, verified ? 1 : 2);
                        WorkScheduler.notifyDone(MainActivity.this,
                                AssistantPersona.name(
                                        MainActivity.this)
                                        + " — المنبه",
                                AssistantPersona.completionSpoken(
                                        msg), verified);
                        if (verified && headerMascot != null) {
                            headerMascot.celebrate();
                        }
                    }
                }, 1800);
            }
            return;
        }
        if ("reminder".equals(p.kind)) {
            AssistantActions.Result r =
                    AssistantActions.setReminder(this, p);
            addChatBubble(r.arabic, r.ok ? 1 : 2);
            WorkScheduler.notifyDone(this,
                    AssistantPersona.name(this) + " — التذكير",
                    AssistantPersona.completionSpoken(r.arabic),
                    r.ok);
            if (r.ok && headerMascot != null) {
                headerMascot.celebrate();
            }
            return;
        }
        if (!p.number.isEmpty()) {
            confirmAndCallMain("الرقم", p.number, p.explicitCall);
            return;
        }
        if (!AssistantActions.hasContactsPermission(this)) {
            pendingPhoneTask = task;
            addChatBubble("بدي إذن جهات الاتصال حتى أدوّر على "
                    + p.contactName + "، وبعدها بكمل.", 1);
            requestPermissions(new String[]{
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE},
                    REQ_CONTACTS_CALL);
            return;
        }
        java.util.List<AssistantActions.Contact> found =
                AssistantActions.findContacts(this, p.contactName);
        if (found.isEmpty()) {
            addChatBubble("ما لقيت «" + p.contactName
                    + "» بجهات اتصالك، فما اتصلت. قولّي الاسم مثل "
                    + "ما هو محفوظ أو أعطيني الرقم.", 2);
            return;
        }
        if (found.size() > 1) {
            StringBuilder sb = new StringBuilder(
                    "لقيت أكثر من جهة قريبة: ");
            for (int i = 0; i < Math.min(4, found.size()); i++) {
                if (i > 0) sb.append("، ");
                sb.append(found.get(i).name);
            }
            sb.append(". أي واحد بالضبط؟");
            addChatBubble(sb.toString(), 1);
            return;
        }
        AssistantActions.Contact c = found.get(0);
        confirmAndCallMain(c.name, c.number, p.explicitCall);
    }

    private void confirmAndCallMain(final String name,
                                    final String number,
                                    boolean explicit) {
        if (explicit) {
            AssistantActions.Result r =
                    AssistantActions.placeCall(this, name, number);
            addChatBubble(r.arabic, r.ok ? 1 : 2);
            WorkScheduler.notifyDone(this,
                    AssistantPersona.name(this) + " — الاتصال",
                    AssistantPersona.completionSpoken(r.arabic),
                    r.ok);
            return;
        }
        if (headerMascot != null) {
            headerMascot.setMode(MascotView.Mode.WAITING);
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle("أتصل بـ" + name + "؟")
                .setMessage("لقيت " + name + ". أبدأ الاتصال هلا؟")
                .setPositiveButton("اتصل",
                        new android.content.DialogInterface
                                .OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d,
                                    int w) {
                                if (!AssistantActions
                                        .hasCallPermission(
                                                MainActivity.this)) {
                                    requestPermissions(new String[]{
                                            Manifest.permission
                                                    .CALL_PHONE},
                                            REQ_CONTACTS_CALL);
                                }
                                AssistantActions.Result r =
                                        AssistantActions.placeCall(
                                                MainActivity.this,
                                                name, number);
                                addChatBubble(r.arabic,
                                        r.ok ? 1 : 2);
                                WorkScheduler.notifyDone(
                                        MainActivity.this,
                                        AssistantPersona.name(
                                                MainActivity.this)
                                                + " — الاتصال",
                                        AssistantPersona
                                                .completionSpoken(
                                                        r.arabic),
                                        r.ok);
                            }
                        })
                .setNegativeButton("لا", null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == REQ_DICTATION_MIC) {
            if (grantResults.length > 0
                    && grantResults[0]
                            == PackageManager.PERMISSION_GRANTED) {
                toggleDictation();
            } else {
                addChatBubble("ما انعطى إذن الميكروفون، فما "
                        + "قدرت أسمعك. فعّله من إعدادات "
                        + "التطبيق إذا بدك الإملاء الصوتي.", 2);
            }
            return;
        }
        if (requestCode == REQ_CONTACTS_CALL
                && !pendingPhoneTask.isEmpty()) {
            String task = pendingPhoneTask;
            pendingPhoneTask = "";
            if (AssistantActions.hasContactsPermission(this)) {
                dispatchTask(task);
            } else {
                addChatBubble("ما انعطى إذن جهات الاتصال، فما "
                        + "قدرت أدوّر ولا أتصل. فعّله من إعدادات "
                        + "التطبيق إذا بدك هالميزة.", 2);
            }
        }
        refreshStatuses();
    }

    private void startVoiceFromMain() {
        if (headerMascot != null) {
            headerMascot.setMode(MascotView.Mode.LISTENING);
        }
        addChatBubble(" أنا " + AssistantPersona.name(this)
                + "، عم بسمعك. قولّي شو بدك.", 1);
        VoiceActivity.setCallback(new VoiceActivity.Callback() {
            @Override public void onText(final String text) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        dispatchTask(text);
                    }
                });
            }

            @Override public void onError(final String arabicMessage) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(arabicMessage, 2);
                    }
                });
            }

            @Override public void onCancelled() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(" أُلغي الإدخال الصوتي.", 1);
                    }
                });
            }
        });
        try {
            startActivity(new Intent(this, VoiceActivity.class));
        } catch (Exception e) {
            addChatBubble(" ما قدرت أفتح خدمة الصوت على هالهاتف. "
                    + "اكتب المهمة.", 2);
        }
    }

    // ------------------------------------------------------------------
    // Active task + saved projects
    // ------------------------------------------------------------------

    private LinearLayout activeTaskCard() {
        LinearLayout card = card();
        card.addView(Ui.text(this, "⚡ المهمة النشطة", 18, Ui.TEXT, true),
                Ui.matchWrap(this, 0));
        activeTaskView = Ui.text(this, "لا مهمة نشطة هلا.", 14, Ui.MUTED, false);
        card.addView(activeTaskView, Ui.matchWrap(this, 6));
        activeControls = new LinearLayout(this);
        activeControls.setOrientation(LinearLayout.HORIZONTAL);
        activeControls.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        activePauseButton = Ui.button(this, "⏸ إيقاف مؤقت", Ui.CARD2, Ui.AMBER);
        activePauseButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                addChatBubble(FloatingService.pauseCurrentTask()
                        ? "⏸ طلبت إيقافاً مؤقتاً لمهمة الأدوات."
                        : "⚠️ ما في مهمة أدوات شغالة أوقفها مؤقتاً.",
                        1);
            }
        });
        activeResumeButton = Ui.button(this, "▶ استئناف", Ui.ACCENT, Ui.TEXT);
        activeResumeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                if (FloatingService.resumeCurrentTask()) {
                    addChatBubble("▶ بستأنف المهمة المحفوظة.", 1);
                } else {
                    dispatchTask("ارجعي كملي الشغل");
                }
            }
        });
        activeCancelButton = Ui.button(this, "⛔ إلغاء", Ui.RED, Color.WHITE);
        activeCancelButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                FloatingService.stopCurrentTask();
                addChatBubble(" ضغطت إلغاء.", 2);
            }
        });
        Button[] controls = {activePauseButton, activeResumeButton,
                activeCancelButton};
        for (int i = 0; i < controls.length; i++) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < controls.length - 1) cp.setMarginEnd(Ui.dp(this, 8));
            activeControls.addView(controls[i], cp);
        }
        activeControls.setVisibility(View.GONE);
        card.addView(activeControls, Ui.matchWrap(this, 10));
        return card;
    }

    /** Real chosen/cached model name, or "" if not chosen yet. */
    private String modelLabel(String mode) {
        if (ProviderRouter.MODE_GEMINI.equals(mode)) {
            String m = SecureKeyStore.modelOverride(this);
            return m.isEmpty() ? SecureKeyStore.chosenModel(this) : m;
        }
        String kilo = SecureKeyStore.cachedFreeModel(
                this, ProviderRouter.KILO, false);
        if (!kilo.isEmpty()) return kilo;
        return SecureKeyStore.cachedFreeModel(
                this, ProviderRouter.OVH, false);
    }

    /** Poll the shared live state: header, chat, active-task card. */
    private void refreshLiveState() {
        refreshWorkBanner();
        Ui.AgentState state = FloatingService.state();
        if (state != lastShownState) {
            lastShownState = state;
            if (headerStatePill != null) {
                Ui.styleStatePill(headerStatePill, state, this);
            }
            if (headerMascot != null) {
                headerMascot.setState(state);
            }
            if (headerTitle != null) {
                headerTitle.setText("MZOU/7 AI");
            }
        }
        if (headerSub != null) {
            String mode = SecureKeyStore.providerMode(this);
            String model = modelLabel(mode);
            String status = state == Ui.AgentState.WAITING_APPROVAL
                    ? Ui.waitingText(FloatingService.lastStatus())
                    : FloatingService.lastStatus();
            String sub = "الحالة: " + state.label
                    + "  •  المزود: " + ProviderRouter.modeLabel(mode)
                    + (model.isEmpty() ? ""
                            : "  •  النموذج: " + model)
                    + "  •  الفقاعة: "
                    + (FloatingService.isRunning()
                            ? "شغّالة 🫧" : "موقوفة")
                    + (status.isEmpty() ? "" : "\n" + status);
            if (!sub.equals(lastHeaderSub)) {
                lastHeaderSub = sub;
                headerSub.setText(sub);
                headerSub.setTextColor(
                        state == Ui.AgentState.WAITING_APPROVAL
                                ? Ui.AMBER
                                : Ui.MUTED);
            }
        }
        syncChatFromLog();
        refreshWorkBanner();
        if (activeTaskView != null) {
            boolean running = FloatingService.isTaskRunning()
                    || state.isBusy();
            String task = FloatingService.currentTask();
            // Paused-task file check at most every 3s (A05 perf),
            // not on every 700ms poll.
            long nowMs = System.currentTimeMillis();
            if (nowMs - lastPausedCheckAt > 3000) {
                lastPausedCheckAt = nowMs;
                cachedPaused = false;
                for (CoreEngine.Task t : CoreHub.savedTasks(this)) {
                    if (t.status == CoreEngine.TaskStatus.PAUSED) {
                        cachedPaused = true;
                        break;
                    }
                }
            }
            WorkEngine.Job workJob = WorkStore.resumeCandidate(this);
            boolean workActive = workJob != null && workJob.isActive();
            boolean paused = cachedPaused || (workActive
                    && workJob.status != WorkEngine.Status.RUNNING);
            // Card exists ONLY while a task runs/paused; the result
            // stays in chat after it disappears.
            if (activeCard != null) {
                activeCard.setVisibility(running || paused || workActive
                        ? View.VISIBLE : View.GONE);
            }
            if (running || paused || workActive) {
                StringBuilder sb = new StringBuilder();
                sb.append(paused && !running ? "⏸ موقوفة مؤقتاً"
                        : "● " + state.label);
                if (!task.isEmpty()) sb.append(": ").append(task);
                if (workActive) {
                    sb.append("\n🗂 ").append(workJob.describeAr());
                }
                String st = state == Ui.AgentState.WAITING_APPROVAL
                        ? Ui.waitingText(FloatingService.lastStatus())
                        : FloatingService.lastStatus();
                if (!st.isEmpty()) sb.append("\n").append(st);
                java.util.List<String> log =
                        FloatingService.logSnapshot();
                int from = Math.max(0, log.size() - 3);
                for (int i = from; i < log.size(); i++) {
                    sb.append("\n• ").append(log.get(i));
                }
                String shown = sb.toString();
                if (!shown.equals(activeTaskView.getText().toString())) {
                    activeTaskView.setText(shown);
                }
                activeTaskView.setTextColor(Ui.ACCENT2);
            }
            if (activeControls != null) {
                activeControls.setVisibility(running || paused || workActive
                        ? View.VISIBLE : View.GONE);
            }
            if (activePauseButton != null) {
                activePauseButton.setVisibility(running
                        ? View.VISIBLE : View.GONE);
            }
            if (activeResumeButton != null) {
                activeResumeButton.setVisibility(
                        (paused || workActive) && !running
                                ? View.VISIBLE : View.GONE);
            }
            if (activeCancelButton != null) {
                activeCancelButton.setVisibility(running || paused || workActive
                        ? View.VISIBLE : View.GONE);
            }
        }
    }


    // ------------------------------------------------------------------
    // v7 core tools: video, durable tasks, catalog, notifications,
    // independent voice consent/settings, honest limits.
    // ------------------------------------------------------------------

    /** Errors/notes stay visible: settings note + chat, no vanishing-toast-only. */
    private void persistentNote(String text, boolean error) {
        if (settingsNoteView != null) {
            settingsNoteView.setText(text);
            settingsNoteView.setTextColor(error ? Ui.RED : Ui.ACCENT);
        }
        addChatBubble(text, error ? 2 : 1);
    }

    private VoiceEngine.Settings loadVoiceSettings() {
        String json = getSharedPreferences("mzou7_float", MODE_PRIVATE)
                .getString("voice_settings", "");
        return VoiceEngine.Settings.fromJson(json == null ? "" : json);
    }

    private void saveVoiceSettings(VoiceEngine.Settings vs) {
        getSharedPreferences("mzou7_float", MODE_PRIVATE).edit()
                .putString("voice_settings", vs.toJson()).apply();
    }

    private static double nextStep(double[] steps, double current) {
        for (double step : steps) {
            if (step > current + 0.001) return step;
        }
        return steps[0];
    }

    /** System necessities only: independent voice + notifications. */
    private LinearLayout systemCard() {
        LinearLayout card = card();
        card.addView(Ui.text(this, "🗣 الصوت والإشعارات",
                18, Ui.TEXT, true), Ui.matchWrap(this, 0));
        card.addView(Ui.text(this,
                "ضرورات نظام وخصوصية فقط. المزايا نفسها ما إلها أزرار: "
                        + "قولها من المحادثة والمحرك بينفّذ.",
                14, Ui.MUTED, false), Ui.matchWrap(this, 6));

        final android.content.SharedPreferences prefs =
                getSharedPreferences("mzou7_float", MODE_PRIVATE);
        final Button voice = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        final Runnable refreshVoice = new Runnable() {
            @Override public void run() {
                boolean on = prefs.getBoolean("voice_cloud_consent", false);
                voice.setText(on
                        ? "🗣 الصوت المستقل مفعّل (كريم الأردني) — اضغط للإيقاف"
                        : "🗣 تفعيل الصوت المستقل (يحتاج إنترنت وموافقتك)");
            }
        };
        refreshVoice.run();
        voice.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = prefs.getBoolean("voice_cloud_consent", false);
                if (on) {
                    prefs.edit().putBoolean("voice_cloud_consent", false)
                            .apply();
                    refreshVoice.run();
                    persistentNote("🗣 أوقفت المحادثة الصوتية "
                            + "الخاصة بالتطبيق؛ الكتابة متاحة "
                            + "دائماً.", false);
                } else {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("موافقة الصوت المستقل")
                            .setMessage("عند التفعيل: تسجيلك الصوتي يُرسل "
                                    + "لخدمة تفريغ مجانية، ونص الرد يُرسل "
                                    + "لخدمة نطق مجانية بصوت كريم "
                                    + "الأردني، وكلاهما يحتاج إنترنت "
                                    + "وقد يأخذ ثواني. المحادثة كلها "
                                    + "داخل التطبيق، بدون واجهة أو "
                                    + "محرك Google. حدود مجانية يومية "
                                    + "قد تُستنفد، وعندها بيقلك التطبيق "
                                    + "بوضوح وبتكتب كتابة بدل الصوت.")
                            .setPositiveButton("موافق، فعّل",
                                    new android.content.DialogInterface
                                            .OnClickListener() {
                                        @Override public void onClick(
                                                android.content.DialogInterface d,
                                                int w) {
                                            prefs.edit().putBoolean(
                                                    "voice_cloud_consent",
                                                    true).apply();
                                            refreshVoice.run();
                                        }
                                    })
                            .setNegativeButton("إلغاء", null)
                            .show();
                }
            }
        });
        card.addView(voice, Ui.matchWrap(this, 10));

        // Real voice settings (persisted voice_settings JSON, read by
        // FloatingService/VoiceEngine): voice, speed, pitch.
        final Button voicePick = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        final Button speedPick = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        final Button pitchPick = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        final Runnable refreshVoiceSettings = new Runnable() {
            @Override public void run() {
                VoiceEngine.Settings vs = loadVoiceSettings();
                String label = vs.voiceId;
                for (VoiceEngine.Voice v : VoiceEngine.VOICES) {
                    if (v.id.equals(vs.voiceId)) label = v.labelArabic;
                }
                voicePick.setText(" الصوت: " + label
                        + " (اضغط للتبديل)");
                speedPick.setText("⏩ سرعة النطق: " + vs.speed
                        + "× (اضغط للتبديل)");
                pitchPick.setText(" نبرة الصوت: " + vs.pitch
                        + " (اضغط للتبديل)");
            }
        };
        refreshVoiceSettings.run();
        voicePick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                VoiceEngine.Settings vs = loadVoiceSettings();
                int idx = 0;
                for (int i = 0; i < VoiceEngine.VOICES.length; i++) {
                    if (VoiceEngine.VOICES[i].id.equals(vs.voiceId)) {
                        idx = i;
                    }
                }
                vs.voiceId = VoiceEngine.VOICES[
                        (idx + 1) % VoiceEngine.VOICES.length].id;
                saveVoiceSettings(vs);
                refreshVoiceSettings.run();
            }
        });
        speedPick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                VoiceEngine.Settings vs = loadVoiceSettings();
                double[] steps = {0.75, 0.9, 1.0, 1.15, 1.3};
                vs.speed = nextStep(steps, vs.speed);
                saveVoiceSettings(vs);
                refreshVoiceSettings.run();
            }
        });
        pitchPick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                VoiceEngine.Settings vs = loadVoiceSettings();
                double[] steps = {0.85, 1.0, 1.15};
                vs.pitch = nextStep(steps, vs.pitch);
                saveVoiceSettings(vs);
                refreshVoiceSettings.run();
            }
        });
        card.addView(voicePick, Ui.matchWrap(this, 8));
        card.addView(speedPick, Ui.matchWrap(this, 8));
        card.addView(pitchPick, Ui.matchWrap(this, 8));
        card.addView(Ui.text(this,
                "قارنت الأصوات المتاحة فعلياً: كريم الأردني هو "
                        + "الصوت العربي المجاني الوحيد عند المزود، "
                        + "وباقي الأصوات إنجليزية؛ عشان هيك هو "
                        + "الافتراضي بسرعة ونبرة 0.98 لجمل قصيرة "
                        + "بلهجة قريبة منك. هاد أقرب ما يمكن "
                        + "بالمجاني، مش صوت بشري مطابق. "
                        + "السرعة/النبرة بتنطبق على صوت التطبيق "
                        + "نفسه.",
                12.5f, Ui.MUTED, false), Ui.matchWrap(this, 6));

        // v14 wake-by-name: tiny listener, engine stays asleep.
        card.addView(Ui.text(this,
                "👂 نداء الاسم والتطبيق مسكّر",
                16, Ui.TEXT, true), Ui.matchWrap(this, 16));
        card.addView(Ui.text(this,
                WakeListenerService.honestExplanationAr(
                        AssistantPersona.name(this)),
                13, Ui.MUTED, false), Ui.matchWrap(this, 6));
        final EditText nameInput = new EditText(this);
        nameInput.setText(AssistantPersona.name(this));
        nameInput.setHint("اسم النداء");
        nameInput.setTextColor(Ui.TEXT);
        nameInput.setHintTextColor(Ui.MUTED);
        nameInput.setBackground(Ui.roundedStroke(Ui.CARD,
                Ui.STROKE, 1, 18, this));
        nameInput.setPadding(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), Ui.dp(this, 10));
        nameInput.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.addView(nameInput, Ui.matchWrap(this, 10));
        Button saveName = Ui.button(this,
                "حفظ الاسم", Ui.CARD2, Ui.ACCENT);
        saveName.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String saved = AssistantPersona.saveName(
                        MainActivity.this,
                        nameInput.getText().toString());
                if (saved.isEmpty()) {
                    persistentNote("الاسم لازم يكون قصيراً "
                            + "(كلمة إلى ثلاث كلمات).", true);
                    return;
                }
                WakeListenerService.onNameChanged(
                        MainActivity.this, saved);
                if (headerTitle != null) {
                    headerTitle.setText("MZOU/7 AI");
                }
                persistentNote(AssistantPersona.renameReply(saved)
                        + " علّمني صوت الاسم الجديد تحت حتى "
                        + "يسمعه المستمع.", false);
            }
        });
        card.addView(saveName, Ui.matchWrap(this, 8));

        final Button wakeToggle = Ui.button(this, "",
                Ui.CARD2, Ui.TEXT);
        final Button enrollWake = Ui.button(this,
                "🎙 علّمني صوت الاسم (3 مرات)", Ui.CARD2, Ui.ACCENT);
        final Button sensitivityPick = Ui.button(this, "",
                Ui.CARD2, Ui.TEXT);
        final android.widget.TextView wakeStatus = Ui.text(this,
                "", 13, Ui.MUTED, false);
        final Runnable refreshWake = new Runnable() {
            @Override public void run() {
                String name = AssistantPersona.name(MainActivity.this);
                boolean taught = WakeWordEngine.hasTemplatesFor(
                        MainActivity.this, name);
                boolean running = WakeListenerService.isRunning();
                boolean on = WakeWordEngine.enabled(
                        MainActivity.this);
                boolean mic = checkSelfPermission(
                        Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED;
                wakeToggle.setText(running
                        ? "👂 نداء الاسم شغال — اضغط للإيقاف"
                        : on
                                ? "👂 المفتاح مفعّل بس المستمع واقف — اضغط لإعادة المحاولة"
                                : taught
                                        ? "👂 شغّل مساعد الصوت لما أنادي «يا " + name + "»"
                                        : "👂 شغّل مساعد الصوت لما أنادي (تعليم أولاً)");
                wakeStatus.setText(WakeToggleLogic.statusAr(
                        on, running, taught, mic,
                        WakeListenerService.lastError(
                                MainActivity.this), name)
                        + "\n" + WakeListenerService
                                .diagnoseAr(MainActivity.this));
                sensitivityPick.setText(" حساسية النداء: "
                        + WakeWordEngine.sensitivityLabelAr(
                                WakeWordEngine.sensitivity(
                                        MainActivity.this))
                        + " (اضغط للتبديل)");
            }
        };
        refreshWake.run();
        enrollWake.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startWakeEnrollment(refreshWake);
            }
        });
        card.addView(enrollWake, Ui.matchWrap(this, 8));
        sensitivityPick.setOnClickListener(
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        double cur = WakeWordEngine.sensitivity(
                                MainActivity.this);
                        double next = cur <= 0.75 ? 0.85
                                : cur <= 0.9 ? 1.0 : 0.7;
                        WakeWordEngine.setSensitivity(
                                MainActivity.this, next);
                        refreshWake.run();
                        if (WakeWordEngine.enabled(
                                MainActivity.this)) {
                            WakeListenerService.stop(
                                    MainActivity.this);
                            WakeWordEngine.setEnabled(
                                    MainActivity.this, true);
                            WakeListenerService.start(
                                    MainActivity.this);
                        }
                    }
                });
        card.addView(sensitivityPick, Ui.matchWrap(this, 8));
        wakeToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Immediate visible response to every tap.
                wakeToggle.setText("⏳ لحظة… عم بتحقق من النداء");
                final String name =
                        AssistantPersona.name(MainActivity.this);
                boolean mic = checkSelfPermission(
                        Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED;
                boolean notifNeeded =
                        android.os.Build.VERSION.SDK_INT >= 33;
                boolean notif = !notifNeeded || checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
                WakeToggleLogic.Step step = WakeToggleLogic.nextStep(
                        WakeWordEngine.enabled(MainActivity.this),
                        WakeListenerService.isRunning(),
                        WakeWordEngine.hasTemplatesFor(
                                MainActivity.this, name),
                        mic, notifNeeded, notif);
                switch (step) {
                    case TURN_OFF:
                        WakeListenerService.stop(MainActivity.this);
                        refreshWake.run();
                        persistentNote("وقفت مستمع النداء. "
                                + "المحرك والمستمع مسكّرين هلا.",
                                false);
                        return;
                    case NEED_MIC:
                        persistentNote("خطوة 1 من 3: بدي إذن "
                                + "الميكروفون حتى أسمع اسمك بس. "
                                + "وافق على طلب الإذن، وإذا ما "
                                + "ظهر اضغط زر إعدادات الأذونات "
                                + "تحت وفعّل الميكروفون يدوياً.",
                                true);
                        requestPermissions(new String[]{
                                Manifest.permission.RECORD_AUDIO},
                                REQ_WAKE_MIC);
                        refreshWake.run();
                        return;
                    case NEED_NOTIFICATIONS:
                        persistentNote("خطوة 2 من 3: أندرويد "
                                + "بيفرض إشعاراً ظاهراً طول ما "
                                + "المستمع شغال، فبدي إذن "
                                + "الإشعارات. وافق عليه وبعدين "
                                + "اضغط المفتاح مرة ثانية.", true);
                        requestPermissions(new String[]{
                                Manifest.permission
                                        .POST_NOTIFICATIONS},
                                REQ_WAKE_MIC);
                        refreshWake.run();
                        return;
                    case NEED_TEACH:
                        persistentNote("خطوة 3 من 3: علّمني "
                                + "صوت الاسم «يا " + name
                                + "» ثلاث مرات وبفعّل المستمع "
                                + "فوراً بعدها.", false);
                        startWakeEnrollment(refreshWake);
                        return;
                    default:
                        break;
                }
                new AlertDialog.Builder(MainActivity.this,
                        R.style.DialogTheme)
                        .setTitle("تفعيل نداء الاسم؟")
                        .setMessage(WakeListenerService
                                .honestExplanationAr(name))
                        .setPositiveButton("موافق، فعّل",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content
                                                    .DialogInterface d,
                                            int w) {
                                        wakeToggle.setText(
                                                "⏳ عم شغّل المستمع…");
                                        WakeWordEngine.setEnabled(
                                                MainActivity.this,
                                                true);
                                        boolean started =
                                                WakeListenerService
                                                        .start(MainActivity.this);
                                        if (!started) {
                                            WakeWordEngine.setEnabled(
                                                    MainActivity.this,
                                                    false);
                                            refreshWake.run();
                                            persistentNote(
                                                    "ما اشتغل المستمع: "
                                                            + WakeListenerService
                                                                    .lastError(MainActivity.this)
                                                            + ". جرّب زر "
                                                            + "إعدادات الأذونات "
                                                            + "تحت.", true);
                                            return;
                                        }
                                        // Verify it really runs;
                                        // never claim on silently.
                                        wakeToggle.postDelayed(
                                                new Runnable() {
                                                    @Override public void run() {
                                                        refreshWake.run();
                                                        if (WakeListenerService
                                                                .isRunning()) {
                                                            persistentNote(
                                                                    "🟢 المستمع شغال فعلاً. "
                                                                            + WakeToggleLogic
                                                                                    .testPromptAr(name)
                                                                            + " أو اضغط «اختبر النداء هلق» تحت.",
                                                                    false);
                                                        } else {
                                                            persistentNote(
                                                                    "🟠 بدأ المستمع ثم وقف"
                                                                            + (WakeListenerService
                                                                                    .lastError(MainActivity.this)
                                                                                    .isEmpty()
                                                                                    ? " (غالباً توفير بطارية سامسونج)"
                                                                                    : ": " + WakeListenerService
                                                                                            .lastError(MainActivity.this))
                                                                            + ". فعّل استثناء البطارية "
                                                                            + "واضغط المفتاح من جديد.",
                                                                    true);
                                                        }
                                                    }
                                                }, 1600);
                                    }
                                })
                        .setNegativeButton("إلغاء",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content
                                                    .DialogInterface d,
                                            int w) {
                                        refreshWake.run();
                                        persistentNote("ما فعّلت "
                                                + "النداء. المفتاح "
                                                + "واقف مثل ما هو.",
                                                false);
                                    }
                                })
                        .show();
            }
        });
        card.addView(wakeToggle, Ui.matchWrap(this, 8));
        card.addView(wakeStatus, Ui.matchWrap(this, 6));
        Button wakeTest = Ui.button(this,
                "🎙 اختبر النداء هلق (قول الاسم)", Ui.CARD2,
                Ui.ACCENT);
        wakeTest.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                testWakeNow(refreshWake);
            }
        });
        card.addView(wakeTest, Ui.matchWrap(this, 8));
        Button wakePerms = Ui.button(this,
                "⚙️ إعدادات أذونات التطبيق (ميكروفون/إشعارات)",
                Ui.CARD2, Ui.TEXT);
        wakePerms.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(
                            android.provider.Settings
                                    .ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:"
                                    + getPackageName())));
                    persistentNote("من هون: الأذونات ← فعّل "
                            + "الميكروفون والإشعارات، وبعدين "
                            + "ارجع واضغط مفتاح النداء.", false);
                } catch (Exception e) {
                    persistentNote("ما قدرت أفتح إعدادات "
                            + "الأذونات: " + e.getMessage(), true);
                }
            }
        });
        card.addView(wakePerms, Ui.matchWrap(this, 8));

        Button notif = Ui.button(this,
                "🔔 قراءة الإشعارات (اختيارية بإذنك)", Ui.CARD2, Ui.TEXT);
        notif.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("قراءة الإشعارات")
                        .setMessage(NotificationReaderService
                                .PRIVACY_TEXT_ARABIC
                                + "\n\nالحالة الآن: "
                                + (NotificationReaderService
                                .isEnabled(MainActivity.this)
                                ? "مفعّلة" : "غير مفعّلة"))
                        .setPositiveButton("فتح إعدادات الوصول",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content.DialogInterface d,
                                            int w) {
                                        PhoneTools.openSettings(
                                                MainActivity.this,
                                                "notification_access");
                                    }
                                })
                        .setNeutralButton("مسح المحفوظ",
                                new android.content.DialogInterface
                                        .OnClickListener() {
                                    @Override public void onClick(
                                            android.content.DialogInterface d,
                                            int w) {
                                        NotificationReaderService.clear(
                                                MainActivity.this);
                                        persistentNote("🗑 مسحت "
                                                + "الإشعارات المحفوظة.",
                                                false);
                                    }
                                })
                        .setNegativeButton("إغلاق", null)
                        .show();
            }
        });
        card.addView(notif, Ui.matchWrap(this, 10));

        card.addView(Ui.text(this,
                "حدود صريحة: ما في إنشاء داخلي أبداً — البرمجة "
                        + "والمونتاج والتصميم و3D تتم بأداة خارجية "
                        + "يختارها المحرك ويفتحها فوراً، وتصدير "
                        + "OBJ/GLTF يتم من تلك الأداة الخارجية لا من "
                        + "هون. Blender/Unreal لا يعملان على أندرويد؛ "
                        + "إغلاق التطبيقات قسرياً غير متاح دون صلاحية "
                        + "خاصة؛ ADB/Shizuku يُكتشف توفره ويُشرح تفعيله "
                        + "دون ادعاء صلاحية. الشراء والحذف والنشر "
                        + "والإرسال بموافقتك دائماً.",
                13, Ui.MUTED, false), Ui.matchWrap(this, 12));
        return card;
    }

    /** Immediate wake test: say the name, hear the verdict. */
    private void testWakeNow(final Runnable refreshWake) {
        final String name = AssistantPersona.name(this);
        if (!WakeWordEngine.hasTemplatesFor(this, name)) {
            persistentNote("لسا ما تعلّمت صوت الاسم، فما في "
                    + "شي أختبره. اضغط مفتاح النداء وببدأ "
                    + "التعليم.", true);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            persistentNote("إذن الميكروفون مش ممنوح، فما بقدر "
                    + "أسمع الاختبار. فعّله من زر إعدادات "
                    + "الأذونات.", true);
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO}, REQ_WAKE_MIC);
            return;
        }
        persistentNote(WakeToggleLogic.testPromptAr(name), false);
        new Thread(new Runnable() {
            @Override public void run() {
                short[] pcm = recordWakeSample();
                final double[] score = pcm == null
                        ? new double[]{-1, 0}
                        : WakeWordEngine.matchScore(pcm,
                                WakeWordEngine.loadTemplates(
                                        MainActivity.this),
                                WakeWordEngine.sensitivity(
                                        MainActivity.this));
                final boolean heard = score[0] >= 0
                        && score[0] <= score[1];
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (refreshWake != null) refreshWake.run();
                        String detail = score[0] < 0
                                ? "ما سمعت كلاماً واضحاً أصلاً."
                                : "قرب الصوت "
                                        + String.format(
                                                java.util.Locale.US,
                                                "%.2f", score[0])
                                        + " والحد "
                                        + String.format(
                                                java.util.Locale.US,
                                                "%.2f", score[1]) + ".";
                        persistentNote(heard
                                ? "✅ سمعت «يا " + name
                                        + "» وتعرّفت عليه. " + detail
                                        + (WakeListenerService
                                                .isRunning()
                                                ? " المستمع شغال؛ جرّب "
                                                        + "من الشاشة "
                                                        + "الرئيسية."
                                                : " بس المستمع واقف: "
                                                        + "فعّله "
                                                        + "بالمفتاح.")
                                : "❌ ما تعرّفت على النداء هالمرة. "
                                        + detail + " قول «يا "
                                        + name + "» مثل التعليم "
                                        + "بالضبط، قرّب من "
                                        + "الميكروفون، أو ارفع "
                                        + "حساسية النداء، أو "
                                        + "علّمني من جديد.",
                                !heard);
                    }
                });
            }
        }, "mzou7-wake-test").start();
    }

    private void startWakeEnrollment(final Runnable refreshWake) {
        if (wakeEnrolling) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS},
                    REQ_WAKE_MIC);
            persistentNote("فعّل إذن الميكروفون وبعدين اضغط "
                    + "«علّمني صوت الاسم» مرة ثانية.", true);
            return;
        }
        wakeEnrolling = true;
        final String name = AssistantPersona.name(this);
        final String phrase = WakeWordEngine.wakePhraseAr(name);
        // v23 root cause: enrollment taught the bare name while
        // the listener/test expected «يا + name», so the call
        // at home never matched. Teach the exact wake phrase.
        persistentNote("رح علّمك النداء كاملاً: قول «" + phrase
                + "» ثلاث مرات، كل مرة بعد ما أطلبها، وبعدها "
                + "مرة رابعة للاختبار الفعلي قبل ما أقول إنه "
                + "اشتغل. ما بينحفظ صوتك، بس بصمة صوتية صغيرة "
                + "محلياً.", false);
        new Thread(new Runnable() {
            @Override public void run() {
                java.util.List<float[][]> templates =
                        new java.util.ArrayList<float[][]>();
                String error = "";
                for (int sample = 1; sample <= 3; sample++) {
                    final int shown = sample;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (headerMascot != null) {
                                headerMascot.setMode(
                                        MascotView.Mode.LISTENING);
                            }
                            persistentNote("🎙 قول «" + phrase
                                    + "» هلا (" + shown + "/3)",
                                    false);
                        }
                    });
                    float[][] features = null;
                    for (int attempt = 0; attempt < 3
                            && features == null; attempt++) {
                        short[] pcm = recordWakeSample();
                        float[][] cand = pcm == null ? null
                                : WakeWordEngine.features(pcm);
                        if (cand != null
                                && WakeWordEngine
                                        .sampleConsistent(
                                                cand, templates)) {
                            features = cand;
                        } else if (cand != null) {
                            final int att = attempt + 1;
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    persistentNote("سمعت شي "
                                            + "مختلف عن المرات "
                                            + "اللي قبل، فما "
                                            + "حسبتها. قول «"
                                            + phrase + "» مرة "
                                            + "ثانية بنفس الطريقة "
                                            + "(محاولة " + att
                                            + "/3).", true);
                                }
                            });
                        }
                    }
                    if (features == null) {
                        error = "ما سمعت «" + phrase
                                + "» بوضوح وبتشابه بالمرة "
                                + sample + ". قرّب من "
                                + "الميكروفون وجرّب التعليم من "
                                + "جديد بمكان أهدى، وقولها بنفس "
                                + "النبرة كل مرة.";
                        break;
                    }
                    templates.add(features);
                    final int doneSample = sample;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            persistentNote("✅ سمعتها وحسبتها ("
                                    + doneSample + "/3).",
                                    false);
                        }
                    });
                    try { Thread.sleep(650); }
                    catch (Exception ignored) {}
                }
                if (!error.isEmpty()) {
                    final String finalError = error;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            wakeEnrolling = false;
                            persistentNote(finalError, true);
                        }
                    });
                    return;
                }
                // Fourth call = real verification, not a promise.
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        persistentNote("🎙 اختبار فعلي: قول «"
                                + phrase + "» مرة رابعة هلا، "
                                + "وبأكدلك إذا تعرّفت عليها.",
                                false);
                    }
                });
                short[] testPcm = recordWakeSample();
                double sens = WakeWordEngine.sensitivity(
                        MainActivity.this);
                double[] score = testPcm == null
                        ? new double[]{-1, 0}
                        : WakeWordEngine.matchScore(
                                testPcm, templates, sens);
                boolean verified = score[0] >= 0
                        && score[0] <= score[1];
                boolean relaxed = false;
                if (!verified && score[0] >= 0 && sens < 1.0) {
                    // Auto-calibrate once to the sensitive step
                    // and re-judge the same call.
                    double[] retry = WakeWordEngine.matchScore(
                            testPcm, templates, 1.0);
                    if (retry[0] >= 0 && retry[0] <= retry[1]) {
                        WakeWordEngine.setSensitivity(
                                MainActivity.this, 1.0);
                        score = retry;
                        verified = true;
                        relaxed = true;
                    }
                }
                final boolean finalVerified = verified;
                final boolean finalRelaxed = relaxed;
                final double[] finalScore = score;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        wakeEnrolling = false;
                        if (headerMascot != null) {
                            headerMascot.setState(
                                    FloatingService.state());
                        }
                        WakeWordEngine.saveTemplates(
                                MainActivity.this, name, templates);
                        WakeWordEngine.setEnabled(
                                MainActivity.this, true);
                        boolean started = WakeListenerService
                                .start(MainActivity.this);
                        if (refreshWake != null) refreshWake.run();
                        String detail = finalScore[0] < 0
                                ? "ما سمعت كلاماً واضحاً بالاختبار."
                                : "قرب الصوت "
                                        + String.format(
                                                java.util.Locale.US,
                                                "%.2f", finalScore[0])
                                        + " والحد "
                                        + String.format(
                                                java.util.Locale.US,
                                                "%.2f", finalScore[1])
                                        + ".";
                        if (!finalVerified) {
                            persistentNote("علّمتني «" + phrase
                                    + "» بس الاختبار الفعلي ما "
                                    + "تعرّف عليها، فما رح أوعدك "
                                    + "إنه بيشتغل. " + detail
                                    + " ارفع حساسية النداء أو "
                                    + "علّمني من جديد بنبرة "
                                    + "ثابتة، وبعدها اختبر "
                                    + "بزر «اختبر النداء هلق».",
                                    true);
                            return;
                        }
                        if (headerMascot != null) {
                            headerMascot.celebrate();
                        }
                        boolean batteryOk = WorkScheduler
                                .ignoringBatteryOptimizations(
                                        MainActivity.this);
                        persistentNote("✅ الاختبار نجح: تعرّفت "
                                + "على «" + phrase + "». "
                                + detail
                                + (finalRelaxed
                                        ? " رفعت الحساسية تلقائياً "
                                                + "حتى يلقط صوتك."
                                        : "")
                                + (started
                                        ? " المستمع شغال."
                                        : " بس المستمع ما بدأ: "
                                                + WakeListenerService
                                                        .lastError(
                                                                MainActivity.this))
                                + (batteryOk ? ""
                                        : " استثناء البطارية مش "
                                                + "مفعّل، وسامسونج "
                                                + "ممكن يوقفه "
                                                + "بالخلفية."),
                                !started);
                        showWakeHomeTestDialog(name, batteryOk);
                    }
                });
            }
        }, "mzou7-wake-enroll").start();
    }

    /** After verified enrollment: home-screen test + battery fix. */
    private void showWakeHomeTestDialog(final String name,
                                        boolean batteryOk) {
        AlertDialog.Builder b = new AlertDialog.Builder(
                this, R.style.DialogTheme)
                .setTitle("جرّب النداء من الشاشة الرئيسية")
                .setMessage("الاختبار داخل التطبيق نجح. هلا "
                        + "اضغط «روح للرئيسية» وبعد ما تطلع "
                        + "الشاشة الرئيسية ناديني «يا " + name
                        + "» بصوتك العادي؛ لازم أرد فوراً."
                        + (batteryOk ? ""
                                : "\n\nاستثناء البطارية مش مفعّل، "
                                        + "وإذا ما ردّيت بالخلفية "
                                        + "فعّله أولاً من زر "
                                        + "إصلاح البطارية."))
                .setPositiveButton("روح للرئيسية",
                        new android.content.DialogInterface
                                .OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d,
                                    int w) {
                                Intent home = new Intent(
                                        Intent.ACTION_MAIN);
                                home.addCategory(
                                        Intent.CATEGORY_HOME);
                                home.setFlags(Intent
                                        .FLAG_ACTIVITY_NEW_TASK);
                                startActivity(home);
                            }
                        })
                .setNegativeButton("بعدين", null);
        if (!batteryOk) {
            b.setNeutralButton("إصلاح البطارية",
                    new android.content.DialogInterface
                            .OnClickListener() {
                        @Override public void onClick(
                                android.content.DialogInterface d,
                                int w) {
                            try {
                                startActivity(new Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:"
                                                + getPackageName())));
                            } catch (Exception e) {
                                try {
                                    startActivity(new Intent(
                                            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                                } catch (Exception ignored) {}
                            }
                        }
                    });
        }
        b.show();
    }

    /** Records one spoken name (VAD segment), memory only. */
    private short[] recordWakeSample() {
        int minBuf = AudioRecord.getMinBufferSize(
                WakeWordEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return null;
        AudioRecord recorder = null;
        try {
            recorder = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    WakeWordEngine.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, WakeWordEngine.SAMPLE_RATE));
            if (recorder.getState()
                    != AudioRecord.STATE_INITIALIZED) {
                recorder.release();
                recorder = new AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        WakeWordEngine.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf,
                                WakeWordEngine.SAMPLE_RATE));
            }
            recorder.startRecording();
            int frameSize = WakeWordEngine.SAMPLE_RATE / 50;
            short[] frame = new short[frameSize];
            java.io.ByteArrayOutputStream segment =
                    new java.io.ByteArrayOutputStream();
            boolean inSpeech = false;
            int silence = 0;
            long deadline = System.currentTimeMillis() + 9000;
            double noise = 0.004;
            // v23 pre-roll: keep ~300ms before speech starts so
            // «يا» is inside the sample, same as the listener.
            java.util.ArrayDeque<short[]> preRoll =
                    new java.util.ArrayDeque<short[]>();
            while (System.currentTimeMillis() < deadline) {
                int n = recorder.read(frame, 0, frame.length);
                if (n <= 0) continue;
                double level = WakeWordEngine.rms(frame, 0, n);
                if (!inSpeech) {
                    noise = noise * 0.95 + level * 0.05;
                    if (level < Math.max(0.010, noise * 2.6)) {
                        short[] copy = new short[n];
                        System.arraycopy(frame, 0, copy, 0, n);
                        preRoll.addLast(copy);
                        while (preRoll.size() > 15) {
                            preRoll.removeFirst();
                        }
                        continue;
                    }
                    inSpeech = true;
                    for (short[] pre : preRoll) {
                        for (short v : pre) {
                            segment.write(v & 0xff);
                            segment.write((v >> 8) & 0xff);
                        }
                    }
                    preRoll.clear();
                }
                for (int i = 0; i < n; i++) {
                    segment.write(frame[i] & 0xff);
                    segment.write((frame[i] >> 8) & 0xff);
                }
                if (level < Math.max(0.009, noise * 2.0)) silence++;
                else silence = 0;
                if (silence >= 18
                        || segment.size() > WakeWordEngine
                                .SAMPLE_RATE * 3 * 2) {
                    break;
                }
            }
            byte[] bytes = segment.toByteArray();
            short[] pcm = new short[bytes.length / 2];
            for (int i = 0; i < pcm.length; i++) {
                pcm[i] = (short) ((bytes[i * 2] & 0xff)
                        | (bytes[i * 2 + 1] << 8));
            }
            return pcm.length == 0 ? null : pcm;
        } catch (Exception e) {
            return null;
        } finally {
            if (recorder != null) {
                try { recorder.stop(); } catch (Exception ignored) {}
                recorder.release();
            }
        }
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(Ui.glassSoft(24, this));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 18));
        card.setElevation(Ui.dp(this, 6));
        return card;
    }

    private LinearLayout permissionCard(String iconKind, String title,
                                        String desc,
                                        TextView pill, String buttonLabel,
                                        View.OnClickListener action) {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView titleView = Ui.text(this, title, 18, Ui.TEXT, true);
        header.addView(titleView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(pill);
        card.addView(header, Ui.matchWrap(this, 0));
        card.addView(Ui.text(this, desc, 14, Ui.MUTED, false),
                Ui.matchWrap(this, 6));
        boolean on = pill.getText().toString().contains("مفعّل")
                && !pill.getText().toString().contains("غير");
        Button button = Ui.permissionButton(this, iconKind,
                buttonLabel, on);
        button.setOnClickListener(action);
        card.addView(button, Ui.matchWrap(this, 12));
        return card;
    }

    /** Provider/model settings: free keyless + optional own key. */
    private LinearLayout aiCard() {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.text(this, "🧠 الذكاء الاصطناعي — مجاني بدون مفتاح",
                18, Ui.TEXT, true), new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        aiPill = Ui.statusPill(this, true, "", "");
        header.addView(aiPill);
        card.addView(header, Ui.matchWrap(this, 0));

        card.addView(Ui.text(this,
                "سلسلة نماذج مجانية بدون حساب وبدون مفتاح منك: "
                        + "Kilo (حوالي 200 طلب/ساعة) بنماذج متعددة، "
                        + "ثم OVH (طلبين/دقيقة لكل نموذج)، ثم LLM7، "
                        + "ثم Pollinations أخيراً بتباعد 45 ثانية. "
                        + "إذا نموذج وقع أو وصل حدّه بينتقل لحاله "
                        + "للي بعده، والسجل بيبين النموذج الشغال. "
                        + "مفتاح Gemini اختياري بس.",
                14, Ui.MUTED, false), Ui.matchWrap(this, 8));

        // Provider selector: auto / kilo / ovh / gemini.
        card.addView(Ui.text(this, "اختر المزود:", 14, Ui.TEXT, true),
                Ui.matchWrap(this, 12));
        String[][] modes = {
                {ProviderRouter.MODE_AUTO, "🆓 مجاني تلقائي"},
                {ProviderRouter.MODE_KILO, "Kilo بس"},
                {ProviderRouter.MODE_OVH, "OVH بس"},
                {ProviderRouter.MODE_GEMINI, "Gemini بمفتاحي"},
        };
        LinearLayout modeRow1 = new LinearLayout(this);
        modeRow1.setOrientation(LinearLayout.HORIZONTAL);
        modeRow1.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout modeRow2 = new LinearLayout(this);
        modeRow2.setOrientation(LinearLayout.HORIZONTAL);
        modeRow2.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i][0];
            Button b = Ui.button(this, modes[i][1], Ui.CARD2, Ui.TEXT);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    SecureKeyStore.saveProviderMode(MainActivity.this, mode);
                    refreshProviderButtons();
                    if (aiStatus != null) aiStatus.setText("");
                    refreshStatuses();
                    persistentNote("🧠 المزود: "
                            + ProviderRouter.modeLabel(mode), false);
                }
            });
            providerButtons.put(mode, b);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 2 == 0) p.setMarginEnd(Ui.dp(this, 8));
            (i < 2 ? modeRow1 : modeRow2).addView(b, p);
        }
        card.addView(modeRow1, Ui.matchWrap(this, 8));
        card.addView(modeRow2, Ui.matchWrap(this, 8));
        refreshProviderButtons();

        Button testFree = Ui.button(this,
                "🧪 اختبار الاتصال المجاني (بدون مفتاح)", Ui.ACCENT, Ui.TEXT);
        testFree.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                testFreeConnection();
            }
        });
        card.addView(testFree, Ui.matchWrap(this, 10));

        screenshotToggle = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        screenshotToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean now = !SecureKeyStore.freeScreenshotsAllowed(
                        MainActivity.this);
                SecureKeyStore.saveFreeScreenshotsAllowed(
                        MainActivity.this, now);
                refreshScreenshotToggle();
                persistentNote(now
                        ? "📸 لقطات الشاشة للمزودين المجانيين: "
                                + "مسموحة عند الحاجة بس."
                        : "🚫 أوقفت لقطات الشاشة للمزودين "
                                + "المجانيين — وضع عناصر الشاشة فقط.",
                        false);
            }
        });
        card.addView(screenshotToggle, Ui.matchWrap(this, 10));
        refreshScreenshotToggle();

        card.addView(Ui.text(this,
                "🔒 خصوصية المجاني بصراحة: أثناء مهمة طلبتها أنت، بيروح "
                        + "نص المهمة وعناصر الشاشة الظاهرة للمزود المجاني "
                        + "المختار، واللقطة عند الحاجة بس (وبتقدر توقفها "
                        + "بالزر فوق). المزودون المجانيون هم Kilo وOVH "
                        + "وLLM7 وPollinations؛ مسارات Kilo المجانية "
                        + "قد تُسجَّل وتُستخدم للتدريب، وOVH أوروبي. "
                        + "وإذا فشل تحليل صورة بكل الطرق، وصف "
                        + "تقريبي أخير قد يمر على أجهزة متطوعين "
                        + "(AI Horde). "
                        + "كلمات المرور "
                        + "لا تُقرأ ولا تُرسل أبداً. للخصوصية القصوى اختر "
                        + "Gemini بمفتاحك تحت.",
                13, Ui.MUTED, false), Ui.matchWrap(this, 10));

        card.addView(Ui.text(this,
                "— اختياري: مفتاح Gemini الخاص فيك —",
                14, Ui.ACCENT, true), Ui.matchWrap(this, 14));

        Button getKey = Ui.button(this,
                "🔑 احصل على مفتاح مجاني من AI Studio", Ui.CARD2, Ui.ACCENT);
        getKey.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://aistudio.google.com/apikey")));
                } catch (Exception e) {
                    persistentNote("⚠️ ما قدرت أفتح المتصفح. "
                            + "افتح يدوياً: aistudio.google.com/apikey",
                            true);
                }
            }
        });
        card.addView(getKey, Ui.matchWrap(this, 12));

        card.addView(Ui.text(this,
                "بالموقع: سجّل دخول بحساب جوجل ← Create API key ← انسخ "
                        + "المفتاح والصقه هون:",
                13.5f, Ui.MUTED, false), Ui.matchWrap(this, 10));

        keyInput = new EditText(this);
        keyInput.setHint("الصق مفتاح Gemini هون…");
        keyInput.setHintTextColor(Ui.MUTED);
        keyInput.setTextColor(Ui.TEXT);
        keyInput.setTextSize(15);
        keyInput.setSingleLine(true);
        keyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyInput.setBackground(Ui.roundedStroke(Ui.CARD2, Ui.STROKE, 1, 16, this));
        keyInput.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                Ui.dp(this, 14), Ui.dp(this, 12));
        card.addView(keyInput, Ui.matchWrap(this, 8));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        Button save = Ui.button(this, "💾 حفظ المفتاح", Ui.ACCENT, Ui.TEXT);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                saveKeyAndTest();
            }
        });
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        saveParams.setMarginEnd(Ui.dp(this, 8));
        row.addView(save, saveParams);
        Button test = Ui.button(this, "🧪 اختبار الاتصال", Ui.CARD2, Ui.TEXT);
        test.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                testConnection();
            }
        });
        row.addView(test, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, Ui.matchWrap(this, 10));

        modelOverrideInput = new EditText(this);
        modelOverrideInput.setHint("اسم نموذج يدوي (اختياري — اتركه فاضي للاختيار التلقائي)");
        modelOverrideInput.setHintTextColor(Ui.MUTED);
        modelOverrideInput.setTextColor(Ui.TEXT);
        modelOverrideInput.setTextSize(13.5f);
        modelOverrideInput.setSingleLine(true);
        modelOverrideInput.setBackground(
                Ui.roundedStroke(Ui.CARD2, Ui.STROKE, 1, 16, this));
        modelOverrideInput.setPadding(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), Ui.dp(this, 10));
        String override = SecureKeyStore.modelOverride(this);
        if (!override.isEmpty()) modelOverrideInput.setText(override);
        card.addView(modelOverrideInput, Ui.matchWrap(this, 10));

        Button delete = Ui.button(this, "🗑 حذف المفتاح المحفوظ",
                Ui.CARD2, Ui.RED);
        delete.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SecureKeyStore.clearKey(MainActivity.this);
                keyInput.setText("");
                refreshStatuses();
                persistentNote("🗑 حُذف المفتاح. المجاني التلقائي "
                        + "بيضل شغّال بدون مفتاح.", false);
            }
        });
        card.addView(delete, Ui.matchWrap(this, 10));

        aiStatus = Ui.text(this, "", 13.5f, Ui.ACCENT, false);
        card.addView(aiStatus, Ui.matchWrap(this, 10));

        card.addView(Ui.text(this,
                "🔒 مفتاح Gemini (إن حطيته) يُحفظ مشفّراً على هاتفك فقط "
                        + "ولا يُرسل إلا لجوجل، وما في أي مفتاح مضمّن "
                        + "بالتطبيق. وقبل أي إرسال/شراء/حذف/اتصال بيطلب "
                        + "تأكيدك دائماً.",
                13, Ui.MUTED, false), Ui.matchWrap(this, 8));
        return card;
    }

    private void refreshProviderButtons() {
        String mode = SecureKeyStore.providerMode(this);
        for (java.util.Map.Entry<String, Button> e
                : providerButtons.entrySet()) {
            boolean selected = e.getKey().equals(mode);
            e.getValue().setBackground(selected
                    ? Ui.gradient(16, this)
                    : Ui.roundedStroke(Ui.CARD2, Ui.STROKE, 1, 16, this));
            e.getValue().setTextColor(selected ? Color.WHITE : Ui.TEXT);
        }
    }

    private void refreshScreenshotToggle() {
        if (screenshotToggle == null) return;
        boolean allowed = SecureKeyStore.freeScreenshotsAllowed(this);
        screenshotToggle.setText(allowed
                ? "📸 لقطات الشاشة للمجاني: مسموحة عند الحاجة (اضغط للإيقاف)"
                : "🚫 لقطات الشاشة للمجاني: موقوفة — عناصر فقط (اضغط للسماح)");
    }

    /**
     * One tiny anonymous planning request through the free chain,
     * showing provider + model + measured seconds. No key involved.
     */
    private void testFreeConnection() {
        final String mode = SecureKeyStore.providerMode(this);
        if (ProviderRouter.MODE_GEMINI.equals(mode)) {
            aiStatus.setText(" وضعك الحالي Gemini بمفتاحك — "
                    + "استخدم زر اختبار الاتصال تحت، أو بدّل "
                    + "للمجاني التلقائي.");
            return;
        }
        aiTesting = true;
        aiStatus.setText(" بجرّب الاتصال المجاني بدون مفتاح…");
        new Thread(new Runnable() {
            @Override public void run() {
                String message = null;
                java.util.List<ProviderRouter.Attempt> attempts =
                        ProviderRouter.attempts(mode, false, false);
                java.util.Set<String> rateLimited =
                        new java.util.HashSet<String>();
                for (ProviderRouter.Attempt attempt : attempts) {
                    if (rateLimited.contains(attempt.provider)) continue;
                    long startedAt = System.currentTimeMillis();
                    try {
                        String model = attempt.model;
                        if (model.isEmpty()) {
                            java.util.List<ProviderRouter.ModelInfo> models =
                                    OpenAiClient.discoverModels(
                                            attempt.provider);
                            model = ProviderRouter.KILO.equals(
                                    attempt.provider)
                                    ? ProviderRouter.pickKiloModel(
                                            models, false)
                                    : ProviderRouter.pickOvhModel(
                                            models, false);
                        }
                        String reply = OpenAiClient.generate(
                                attempt.provider, model,
                                "Reply ONLY JSON "
                                        + "{\"thought\":\"جاهز\",\"actions\":"
                                        + "[{\"action\":\"done\","
                                        + "\"summary\":\"ok\"}]}",
                                "اختبار اتصال قصير", null);
                        AgentProtocol.Plan plan =
                                AgentProtocol.parsePlan(reply);
                        double seconds = (System.currentTimeMillis()
                                - startedAt) / 1000.0;
                        if (plan != null) {
                            SecureKeyStore.saveCachedFreeModel(
                                    MainActivity.this, attempt.provider,
                                    false, model);
                            message = "✅ الاتصال المجاني شغّال بدون مفتاح! "
                                    + attempt.label() + " — النموذج: " + model
                                    + " — رد بـ "
                                    + String.format(java.util.Locale.US,
                                            "%.1f", seconds) + " ثانية."
                                    + "\nهلا شغّل الفقاعة وقل أي مهمة.";
                            break;
                        }
                        message = "⚠️ " + attempt.label()
                                + " رد بصيغة غير مفهومة، بجرّب اللي بعده…";
                    } catch (OpenAiClient.AiException e) {
                        if (e.httpCode == 429 || e.httpCode == 402) {
                            rateLimited.add(attempt.provider);
                        }
                        message = "⚠️ " + e.getMessage();
                    }
                }
                final String shown = message == null
                        ? "⚠️ ما قدرت أوصل لأي مزود مجاني. تأكد من الإنترنت."
                        : message;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        aiTesting = false;
                        aiStatus.setText(shown);
                        persistentNote(shown,
                                shown.startsWith("⚠️"));
                        refreshStatuses();
                    }
                });
            }
        }).start();
    }

    private void saveKeyAndTest() {
        String entered = keyInput.getText().toString().trim();
        SecureKeyStore.saveModelOverride(this,
                modelOverrideInput.getText().toString());
        if (!entered.isEmpty()) {
            try {
                SecureKeyStore.saveKey(this, entered);
                keyInput.setText("");
            } catch (Exception e) {
                aiStatus.setText(" ما قدرت أحفظ المفتاح مشفّراً "
                        + "على هالهاتف. جرّب من جديد؛ المجاني "
                        + "التلقائي بيضل شغّال بدون مفتاح.");
                return;
            }
        }
        if (!SecureKeyStore.hasKey(this)) {
            aiStatus.setText(" الصق المفتاح أولاً، أو اضغط زر "
                    + "الحصول عليه.");
            return;
        }
        refreshStatuses();
        testConnection();
    }

    private void testConnection() {
        final String key = SecureKeyStore.loadKey(this);
        if (key == null || key.isEmpty()) {
            aiStatus.setText(" ما في مفتاح محفوظ بعد. الصقه "
                    + "واحفظه، أو استخدم المجاني التلقائي.");
            return;
        }
        SecureKeyStore.saveModelOverride(this,
                modelOverrideInput.getText().toString());
        aiTesting = true;
        aiStatus.setText(" بجرّب الاتصال وبختار أسرع نموذج Flash متاحاً…");
        new Thread(new Runnable() {
            @Override public void run() {
                String message;
                try {
                    GeminiClient client = new GeminiClient(key);
                    String override = SecureKeyStore.modelOverride(
                            MainActivity.this);
                    String model = override.isEmpty()
                            ? client.discoverFastModel() : override;
                    if (model == null || model.isEmpty()) {
                        message = "⚠️ الاتصال نجح بس ما لقيت نموذج Flash "
                                + "متاحاً لهالمفتاح.";
                    } else {
                        if (override.isEmpty()) {
                            SecureKeyStore.saveChosenModel(
                                    MainActivity.this, model);
                        }
                        message = "✅ الاتصال شغّال! النموذج المختار: " + model
                                + "\nهلا شغّل الفقاعة وقل أي مهمة.";
                    }
                } catch (GeminiClient.GeminiException e) {
                    message = "⚠️ " + e.getMessage();
                }
                final String shown = message;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        aiTesting = false;
                        aiStatus.setText(shown);
                        persistentNote(shown,
                                shown.startsWith("⚠️"));
                        refreshStatuses();
                    }
                });
            }
        }).start();
    }

    /**
     * Learned-skills section (v4): honest experience memory that grows
     * with use and cuts Gemini free-tier consumption. Not training an
     * LLM from scratch on the phone (impractical on a Galaxy A05) and
     * not self-modifying code — the card says so plainly.
     */
    /** Battery exemption: one-time, explained, for long work. */
    private LinearLayout batteryCard() {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.text(this, "🔋 استمرارية الشغل والبطارية",
                18, Ui.TEXT, true), new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        batteryPill = Ui.statusPill(this,
                WorkScheduler.ignoringBatteryOptimizations(this),
                "مستثنى ✓", "غير مستثنى");
        header.addView(batteryPill);
        card.addView(header, Ui.matchWrap(this, 0));
        card.addView(Ui.text(this,
                "الشغل محفوظ بطابور دائم وبيستأنف من نفس الخطوة بعد "
                        + "إعادة فتح التطبيق أو الجهاز قدر ما بيسمح "
                        + "أندرويد. حتى ما يوقفه توفير البطارية "
                        + "بسرعة، فعّل استثناء البطارية مرة واحدة: "
                        + "اضغط الزر ← اسمح. بصراحة: أندرويد أو "
                        + "البطارية أو إغلاقك القسري للتطبيق قد "
                        + "يوقف الشغل مؤقتاً، وبيرجع يكمل عند "
                        + "العودة أو بقول «ارجعي كملي الشغل» — ما في "
                        + "وعد مطلق إنه ما يوقف أبداً.",
                14, Ui.MUTED, false), Ui.matchWrap(this, 6));
        Button b = Ui.button(this, "طلب استثناء البطارية",
                Ui.ACCENT, Ui.TEXT);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                try {
                    Intent i = new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    try {
                        startActivity(new Intent(
                                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } catch (Exception e2) {
                        persistentNote("⚠️ ما قدرت أفتح إعداد "
                                + "البطارية. افتح إعدادات الهاتف ← "
                                + "التطبيقات ← MZOU/7 AI ← البطارية "
                                + "← غير مقيّد.", true);
                    }
                }
            }
        });
        card.addView(b, Ui.matchWrap(this, 12));
        return card;
    }

    /** Honest limits, shown inside settings (not a feature card). */
    private LinearLayout limitsCard() {
        LinearLayout card = card();
        card.addView(Ui.text(this, "ℹ️ حدود صريحة وخصوصية",
                18, Ui.TEXT, true), Ui.matchWrap(this, 0));
        card.addView(Ui.text(this,
                "• الأسهم السبعة عرض بصري؛ التنفيذ الفعلي متسلسل خطوة خطوة.\n"
                        + "• ما في أزرار مزايا: كل شي بالأمر الطبيعي، "
                        + "وقل «مساعدة» للأمثلة.\n"
                        + "• المزودات المجانية قد تسجّل الطلبات/تستخدمها "
                        + "للتدريب؛ تقدر تطفي إرسال اللقطات إلها من "
                        + "قسم الذكاء فوق.\n"
                        + "• الصوت المستقل يرسل التسجيل/النص لخدمات "
                        + "مجانية بموافقتك فقط.\n"
                        + "• قراءة الإشعارات اختيارية ومحلية، وتقدر "
                        + "تمسحها أي وقت.\n"
                        + "• أعمال حساسة (إرسال/نشر/شراء/حذف/تنزيل/"
                        + "تثبيت) تحتاج موافقتك، وكلمات السر ما بتنقرأ "
                        + "ولا بتنخزن.\n"
                        + "• Blender/Unreal/Unity ما بيشتغلوا أصلياً "
                        + "على أندرويد، وما في إنشاء/تصدير داخلي هون؛ "
                        + "الشغل بيصير بالأداة الخارجية المناسبة.\n"
                        + "• نداء الاسم: مستمع صغير محلي بينتظر "
                        + "الاسم بس بإشعار ظاهر، والمحرك نايم حتى "
                        + "تناديه؛ ما بيبعت/يحفظ صوت قبل النداء، "
                        + "والإغلاق القسري بيوقفه حتى تفتح "
                        + "التطبيق مرة.\n"
                        + "• الشغل دائم بالطابور وبيستأنف من نفس "
                        + "الخطوة، بس أندرويد/البطارية/الإغلاق "
                        + "القسري قد يوقفوه مؤقتاً؛ فعّل استثناء "
                        + "البطارية من الإعدادات لأطول استمرارية.",
                14, Ui.MUTED, false), Ui.matchWrap(this, 6));
        return card;
    }

    /** Settings content built once, shown in a dialog from the gear. */
    private void buildSettingsContent() {
        settingsContent = new LinearLayout(this);
        settingsContent.setOrientation(LinearLayout.VERTICAL);
        settingsContent.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        settingsContent.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        settingsNoteView = Ui.text(this, "", 13.5f, Ui.ACCENT, true);
        settingsContent.addView(settingsNoteView,
                Ui.matchWrap(this, 0));
        settingsContent.addView(systemCard(), Ui.matchWrap(this, 8));
        settingsContent.addView(aiCard(), Ui.matchWrap(this, 12));
        settingsContent.addView(batteryCard(), Ui.matchWrap(this, 12));
        overlayPill = Ui.statusPill(this, Settings.canDrawOverlays(this),
                "مفعّل ✓", "غير مفعّل");
        settingsContent.addView(permissionCard("overlay",
                "١) الظهور فوق التطبيقات",
                "ضروري للفقاعة والأسهم السبعة أثناء تنفيذ المهام.\n"
                        + "الخطوات: اضغط الزر ← اختر MZOU/7 AI ← "
                        + "فعّل «السماح بالظهور فوق التطبيقات» ← "
                        + "ارجع هون وبتتحدّث الحالة لحالها.",
                overlayPill, "فتح إعداد الظهور",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    }
                }), Ui.matchWrap(this, 12));
        a11yPill = Ui.statusPill(this, isAccessibilityEnabled(),
                "مفعّلة ✓", "غير مفعّلة");
        settingsContent.addView(permissionCard("accessibility",
                "٢) إمكانية الوصول",
                "ضرورية لقراءة الشاشة والضغط والكتابة داخل التطبيقات.\n"
                        + "الخطوات: اضغط الزر ← «التطبيقات المثبّتة» "
                        + "← اختر «MZOU/7 AI» ← فعّلها ووافق ← ارجع "
                        + "هون وبتتحدّث الحالة لحالها.",
                a11yPill, "فتح إعداد إمكانية الوصول",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(
                                Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    }
                }), Ui.matchWrap(this, 12));
        micPill = Ui.statusPill(this,
                checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED,
                "مفعّل ✓", "اختياري");
        settingsContent.addView(permissionCard("mic",
                "٣) الميكروفون والإشعارات",
                "الميكروفون للأوامر الصوتية، والإشعارات لبقاء "
                        + "الفقاعة شغّالة وإظهارها/إخفائها من الإشعار.\n"
                        + "الخطوات: اضغط الزر ووافق على الطلبين. "
                        + "إذا رفضت قبل، فعّلهما من إعدادات الهاتف "
                        + "← التطبيقات ← MZOU/7 AI ← الأذونات.",
                micPill, "طلب الأذونات",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        requestMicAndNotifications();
                    }
                }), Ui.matchWrap(this, 12));
        // v16 device-aware help (this phone's exact steps).
        LinearLayout guideCard = card();
        guideCard.addView(Ui.text(this, "مساعدة التثبيت والأذونات",
                18, Ui.TEXT, true), Ui.matchWrap(this, 0));
        guideCard.addView(Ui.text(this,
                DeviceGuide.accessibilityStepsAr(
                        Build.MANUFACTURER, Build.BRAND, Build.MODEL,
                        Build.VERSION.RELEASE)
                        + "\n\n" + DeviceGuide.reinstallHelpAr()
                        + "\n\n" + DeviceGuide.playProtectHelpAr(),
                14, Ui.MUTED, false), Ui.matchWrap(this, 8));
        Button appInfoBtn = Ui.permissionButton(this, "gear",
                "صفحة معلومات التطبيق", false);
        appInfoBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        guideCard.addView(appInfoBtn, Ui.matchWrap(this, 10));
        Button a11yBtn = Ui.permissionButton(this, "accessibility",
                "فتح إعدادات إمكانية الوصول", false);
        a11yBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(
                        Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        guideCard.addView(a11yBtn, Ui.matchWrap(this, 8));
        settingsContent.addView(guideCard, Ui.matchWrap(this, 12));
        LinearLayout bubbleCard = card();
        bubbleCard.addView(Ui.text(this, "🫧 الفقاعة العائمة",
                18, Ui.TEXT, true), Ui.matchWrap(this, 0));
        bubbleCard.addView(Ui.text(this,
                "لوحة مضغوطة صغيرة: اسحبها، اضغطها وقل مهمتك. "
                        + "تقدر تشغّلها/تخفيها بالأمر كمان: "
                        + "«شغّل الفقاعة» / «خبي الفقاعة».",
                14, Ui.MUTED, false), Ui.matchWrap(this, 6));
        bubbleButton = Ui.button(this, "تشغيل الفقاعة العائمة",
                Ui.ACCENT, Ui.TEXT);
        bubbleButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                toggleBubble();
            }
        });
        bubbleCard.addView(bubbleButton, Ui.matchWrap(this, 12));
        settingsContent.addView(bubbleCard, Ui.matchWrap(this, 12));
        settingsContent.addView(limitsCard(), Ui.matchWrap(this, 12));
    }

    private void showSettings() {
        if (settingsContent == null) buildSettingsContent();
        if (settingsContent.getParent() != null) {
            ((android.view.ViewGroup) settingsContent.getParent())
                    .removeView(settingsContent);
        }
        refreshStatuses();
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(settingsContent);
        settingsDialog = new AlertDialog.Builder(this,
                R.style.DialogTheme)
                .setTitle(" الإعدادات — أذونات وخصوصية ومزود وصوت")
                .setView(scroll)
                .setPositiveButton("تم", null)
                .show();
    }

    // ------------------------------------------------------------------
    // Actions / status
    // ------------------------------------------------------------------

    private void requestMicAndNotifications() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS}, 7);
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
        }
    }

    private void toggleBubble() {
        if (FloatingService.isRunning()) {
            stopService(new Intent(this, FloatingService.class));
            persistentNote("🫧 أُوقفت الفقاعة العائمة.", false);
        } else {
            if (!Settings.canDrawOverlays(this)) {
                persistentNote("⚠️ ما قدرت أشغّل الفقاعة: فعّل أولاً "
                        + "إذن الظهور فوق التطبيقات (الخطوة ١ فوق).",
                        true);
                return;
            }
            Intent i = new Intent(this, FloatingService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            persistentNote("🫧 الفقاعة شغّالة — اسحبها وين ما بدك "
                    + "واضغطها لطلب مهمة. نقرة: لوحة، نقرتين: "
                    + "محادثة صوتية، مطوّلة: خيارات نظام.", false);
        }
        bubbleButton.postDelayed(new Runnable() {
            @Override public void run() {
                refreshStatuses();
            }
        }, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumedNow = true;
        String target = getIntent() == null ? null
                : getIntent().getStringExtra("open_target");
        if ("voice".equals(target)) {
            getIntent().removeExtra("open_target");
            showVoiceSpeaker();
        }
        if (WakeWordEngine.enabled(this)
                && !WakeListenerService.isRunning()) {
            WakeListenerService.start(this);
        }
        refreshStatuses();
        refreshWorkBanner();
        // Queued work starts by itself when we return with overlay.
        if (WorkStore.hasActiveWork(this)
                && !FloatingService.isRunning()) {
            WorkEngine.Job job = WorkStore.resumeCandidate(this);
            if (job != null
                    && job.status == WorkEngine.Status.QUEUED) {
                startWorkService(null, true);
            }
        }
        uiHandler.removeCallbacks(pollState);
        uiHandler.post(pollState);
    }

    @Override
    protected void onPause() {
        resumedNow = false;
        uiHandler.removeCallbacks(pollState);
        super.onPause();
    }

    private void refreshStatuses() {
        setPill(overlayPill, Settings.canDrawOverlays(this),
                "مفعّل ✓", "غير مفعّل");
        setPill(a11yPill, isAccessibilityEnabled(),
                "مفعّلة ✓", "غير مفعّلة");
        boolean micOk = checkSelfPermission(
                Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        boolean notifOk = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(
                        Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
        setPill(batteryPill,
                WorkScheduler.ignoringBatteryOptimizations(this),
                "مستثنى ✓", "غير مستثنى");
        setPill(micPill, micOk && notifOk, "مفعّلان ✓",
                !micOk && !notifOk ? "غير مفعّلين"
                        : !micOk ? "الميكروفون ناقص"
                        : "الإشعارات ناقصة");
        if (bubbleButton != null) {
            bubbleButton.setText(FloatingService.isRunning()
                    ? "إيقاف الفقاعة العائمة"
                    : "تشغيل الفقاعة العائمة");
        }
        boolean hasKey = SecureKeyStore.hasKey(this);
        String mode = SecureKeyStore.providerMode(this);
        boolean geminiMode = ProviderRouter.MODE_GEMINI.equals(mode);
        setPill(aiPill, !geminiMode || hasKey,
                geminiMode ? "🧠 Gemini جاهز" : "🆓 مجاني جاهز",
                "بدون مفتاح");
        if (aiStatus != null && !aiTesting
                && !aiStatus.getText().toString().startsWith("✅")
                && !aiStatus.getText().toString().startsWith("⚠️")) {
            StringBuilder sb = new StringBuilder();
            sb.append("المزود الحالي: ")
                    .append(ProviderRouter.modeLabel(mode)).append(".");
            if (hasKey) {
                String model = SecureKeyStore.modelOverride(this);
                if (model.isEmpty()) model = SecureKeyStore.chosenModel(this);
                sb.append("\n🔑 مفتاح Gemini محفوظ مشفّراً (")
                        .append(SecureKeyStore.maskedHint(this)).append(")")
                        .append(model.isEmpty() ? ""
                                : " — النموذج: " + model);
            } else if (geminiMode) {
                sb.append("\n⚠️ وضع Gemini يحتاج مفتاحاً — حطه تحت أو "
                        + "بدّل للمجاني التلقائي.");
            } else {
                sb.append("\nبيشتغل فوراً بدون مفتاح. اضغط «اختبار "
                        + "الاتصال المجاني» للتأكد.");
            }
            aiStatus.setText(sb.toString());
        }
    }

    private void setPill(TextView pill, boolean ok, String okText, String noText) {
        if (pill == null) return;
        TextView fresh = Ui.statusPill(this, ok, okText, noText);
        pill.setText(fresh.getText());
        pill.setTextColor(fresh.getCurrentTextColor());
        pill.setBackground(fresh.getBackground());
    }

    private boolean isAccessibilityEnabled() {
        if (AgentAccessibilityService.isEnabled()) return true;
        String enabled = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName expected = new ComponentName(
                this, AgentAccessibilityService.class);
        String flat = expected.flattenToString();
        String shortFlat = expected.flattenToShortString();
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(flat) || part.equalsIgnoreCase(shortFlat)) {
                return true;
            }
        }
        return false;
    }

    /** v15: shared image/video from another app -> analyze it. */
    private void handleSharedMediaIntent(Intent intent) {
        if (intent == null
                || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }
        Uri uri = null;
        try {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        } catch (Exception ignored) {}
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        intent.removeExtra(Intent.EXTRA_STREAM);
        intent.removeExtra(Intent.EXTRA_TEXT);
        intent.setAction(Intent.ACTION_MAIN);
        if (uri == null) return;
        final Uri shared = uri;
        final String ask = text == null ? "" : text.trim();
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                // v23: shared media is staged as a preview too;
                // the user writes and presses send himself.
                stageAttachment(shared);
                if (!ask.isEmpty() && composerInput != null
                        && composerInput.getText().toString()
                                .trim().isEmpty()) {
                    composerInput.setText(ask);
                    composerInput.setSelection(ask.length());
                }
            }
        }, 500);
    }

    /** v23: analyse staged items one by one after send. */
    private void analyzeStagedSequentially(
            final java.util.List<AttachmentLogic.Pending> items,
            final String ask, final int index) {
        if (index >= items.size()) return;
        analyzeAttachedMedia(Uri.parse(items.get(index).uri),
                ask, new Runnable() {
                    @Override public void run() {
                        analyzeStagedSequentially(
                                items, ask, index + 1);
                    }
                });
    }

    /** Analyze a sent image/video, then act; bubble already shown. */
    private void analyzeAttachedMedia(Uri uri, final String ask,
                                      final Runnable onDone) {
        if (headerMascot != null) {
            headerMascot.setMode(MascotView.Mode.THINKING);
        }
        MediaAnalyzer.analyzeAsync(this, uri, ask,
                new MediaAnalyzer.Listener() {
                    @Override public void onStage(String stageAr) {
                        addChatBubble("⏳ " + stageAr, 1);
                    }
                    @Override public boolean cancelled() {
                        return false;
                    }
                },
                new MediaAnalyzer.Callback() {
                    @Override public void onResult(
                            MediaAnalyzer.Result result) {
                        addChatBubble(result.summaryAr(),
                                result.ok || result.partial ? 1 : 2);
                        if (!result.ok && !result.partial) {
                            LearningStore.recordError(MainActivity.this,
                                    ask, result.summaryAr(),
                                    "جرّب ملفاً أصغر أو نموذجاً آخر",
                                    "media");
                            if (onDone != null) onDone.run();
                            return;
                        }
                        if (result.taskText != null
                                && !result.taskText.isEmpty()
                                && result.suggestedCategory != null
                                && !result.suggestedCategory.isEmpty()) {
                            WorkStore.enqueue(MainActivity.this,
                                    result.taskText,
                                    result.suggestedCategory);
                            if (!startWorkService(null, true)) {
                                WorkScheduler.schedule(
                                        MainActivity.this, 30000);
                            }
                            refreshWorkBanner();
                            addChatBubble(" بلّشت الشغل مثل اللي "
                                    + "بالملف، وبحكيلك بس أخلص.", 1);
                        } else if (result.taskText != null
                                && !result.taskText.isEmpty()) {
                            dispatchTask(result.taskText);
                        }
                        if (onDone != null) onDone.run();
                    }
                });
    }

    // ------------------------------------------------------------------
    // v15 visible voice speaker inside the platform: full voice
    // conversation panel with the animated character (listening /
    // thinking / speaking), plus per-reply read-aloud toggles.
    // ------------------------------------------------------------------

    private VoiceEngine speakerEngine;
    private Button speakingButton;
    private MascotView voiceMascot;
    private TextView voiceStatus;
    private android.app.AlertDialog voiceDialog;

    private VoiceEngine ensureSpeakerEngine() {
        if (speakerEngine != null) return speakerEngine;
        speakerEngine = new VoiceEngine(this,
                new VoiceEngine.Listener() {
                    @Override public void onState(
                            VoiceEngine.State state, String detail) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                MascotView.Mode mode =
                                        MascotView.Mode.IDLE;
                                if (state == VoiceEngine.State.RECORDING) {
                                    mode = MascotView.Mode.LISTENING;
                                } else if (state
                                        == VoiceEngine.State.TRANSCRIBING
                                        || state == VoiceEngine.State
                                                .SYNTHESIZING) {
                                    mode = MascotView.Mode.THINKING;
                                } else if (state
                                        == VoiceEngine.State.SPEAKING) {
                                    mode = MascotView.Mode.SPEAKING;
                                }
                                if (voiceMascot != null) {
                                    voiceMascot.setMode(mode);
                                }
                                if (headerMascot != null) {
                                    headerMascot.setMode(mode);
                                }
                                // v25: state only, never a
                                // transcript of the user's words.
                                if (voiceStatus != null) {
                                    voiceStatus.setText(
                                            VoiceStatusLabels
                                                    .forState(state
                                                            .name()));
                                }
                            }
                        });
                    }
                    @Override public void onLevel(float level01) {}
                    @Override public void onPartial(String text) {}
                    @Override public void onTranscript(String text,
                            String provider) {
                        final String clean = text;
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (voiceStatus != null) {
                                    voiceStatus.setText(
                                            VoiceStatusLabels
                                                    .understood());
                                }
                                if (voiceConversationActive) {
                                    handleVoiceTurn(clean);
                                } else {
                                    dispatchTask(clean);
                                }
                            }
                        });
                    }
                    @Override public void onError(String message) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (voiceStatus != null) {
                                    voiceStatus.setText(message);
                                }
                                addChatBubble(message, 2);
                            }
                        });
                    }
                    @Override public void onSpeechDone(
                            boolean completed) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (speakingButton != null) {
                                    speakingButton.setText("تشغيل الصوت");
                                    speakingButton = null;
                                }
                                if (voiceMascot != null) {
                                    voiceMascot.setMode(
                                            MascotView.Mode.IDLE);
                                }
                                if (!voicePendingRest.isEmpty()
                                        && voiceConversationActive) {
                                    String rest = voicePendingRest;
                                    voicePendingRest = "";
                                    ensureSpeakerEngine().speak(
                                            rest,
                                            PlatformSettings
                                                    .voiceSettings(
                                                            MainActivity
                                                                    .this),
                                            voiceConsent());
                                    return;
                                }
                                voiceTurnBusy = false;
                                if (voiceConversationActive
                                        && voiceDialog != null
                                        && voiceDialog.isShowing()) {
                                    // v30 live dialogue: mic
                                    // reopens by itself, back
                                    // and forth, no tap needed.
                                    uiHandler.postDelayed(
                                            new Runnable() {
                                        @Override public void run() {
                                            startVoiceListening();
                                        }
                                    }, VoiceSpeed.REOPEN_DELAY_MS);
                                }
                            }
                        });
                    }
                });
        return speakerEngine;
    }

    private boolean voiceConsent() {
        return getSharedPreferences("mzou7_float", MODE_PRIVATE)
                .getBoolean("voice_cloud_consent", false);
    }

    /** Read one reply aloud; tapping again stops it. */
    private void toggleSpeakReply(String text, Button btn) {
        VoiceEngine engine = ensureSpeakerEngine();
        if (speakingButton == btn && engine.isSpeaking()) {
            engine.stopSpeaking();
            btn.setText("تشغيل الصوت");
            speakingButton = null;
            return;
        }
        if (speakingButton != null) speakingButton.setText("تشغيل الصوت");
        speakingButton = btn;
        btn.setText("إيقاف الصوت");
        engine.speak(text, PlatformSettings.voiceSettings(this),
                voiceConsent());
    }

    /** v30: continuous listening turn (partials on). */
    private void startVoiceListening() {
        if (!voiceConversationActive || voiceTurnBusy) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.RECORD_AUDIO},
                    REQ_DICTATION_MIC);
            if (voiceStatus != null) {
                voiceStatus.setText(
                        "بدي إذن الميكروفون عشان أسمعك.");
            }
            return;
        }
        if (!voiceConsent()) {
            if (voiceStatus != null) {
                voiceStatus.setText(VoicePathPolicy
                        .consentMessageAr());
            }
            return;
        }
        voiceTurnBusy = true;
        voiceSpokeFirst = false;
        voicePendingRest = "";
        if (voiceWave != null) voiceWave.setActive(true);
        if (voiceMascot != null) {
            voiceMascot.setMode(MascotView.Mode.LISTENING);
        }
        if (voiceStatus != null) {
            voiceStatus.setText("عم بسمعك… احكي عادي.");
        }
        boolean started = ensureSpeakerEngine().startListening(
                true, PlatformSettings.voiceSettings(this), true);
        if (!started) voiceTurnBusy = false;
    }

    /**
     * v30 live voice turn: chat answers short and spoken at
     * once (first sentence while the rest streams); orders go
     * to the engine with a short spoken acknowledgement, then
     * listening reopens. Greetings never become tasks.
     */
    private void handleVoiceTurn(final String rawText) {
        String task = rawText == null ? "" : rawText.trim();
        if (task.isEmpty()) {
            voiceTurnBusy = false;
            startVoiceListening();
            return;
        }
        TypoFix.Result typo = TypoFix.correct(task);
        if (typo.changed()) task = typo.corrected;
        boolean chat = ChatIntent.isGreetingOrPersonal(task)
                || SystemRouter.route(task)
                        == SystemRouter.Route.CHAT;
        if (!chat) {
            voiceTurnBusy = false;
            dispatchTask(task);
            ensureSpeakerEngine().speak("تمام، بلّشت.",
                    PlatformSettings.voiceSettings(this),
                    voiceConsent());
            return;
        }
        addChatBubble("أنت: " + task, 0);
        if (voiceStatus != null) {
            voiceStatus.setText("لحظة…");
        }
        ChatReply.replyVoice(this, task,
                new ChatReply.VoiceCallback() {
            @Override public void onFirstSentence(
                    final String sentence) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!voiceConversationActive) return;
                        voiceSpokeFirst = true;
                        ensureSpeakerEngine().speak(sentence,
                                PlatformSettings.voiceSettings(
                                        MainActivity.this),
                                voiceConsent());
                    }
                });
            }
            @Override public void onReply(final String text) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        addChatBubble(text, 1);
                        if (!voiceConversationActive) {
                            voiceTurnBusy = false;
                            return;
                        }
                        if (voiceSpokeFirst) {
                            String first = VoiceSpeed
                                    .firstSentence(text);
                            String rest = text.startsWith(first)
                                    ? text.substring(
                                            first.length()).trim()
                                    : "";
                            // Rest speaks after the first
                            // sentence finishes (onSpeechDone),
                            // or now if it already finished.
                            if (ensureSpeakerEngine()
                                    .isSpeaking()) {
                                voicePendingRest = rest;
                            } else if (!rest.isEmpty()) {
                                ensureSpeakerEngine().speak(rest,
                                        PlatformSettings
                                                .voiceSettings(
                                                        MainActivity
                                                                .this),
                                        voiceConsent());
                            } else {
                                voiceTurnBusy = false;
                                startVoiceListening();
                            }
                        } else {
                            ensureSpeakerEngine().speak(text,
                                    PlatformSettings.voiceSettings(
                                            MainActivity.this),
                                    voiceConsent());
                        }
                    }
                });
            }
        });
    }

    /** Full voice conversation panel with the animated character. */
    private Ui.WaveView voiceWave;

    private void showVoiceSpeaker() {
        // v19 luxury voice screen (reference: black + silver/
        // caramel glow; follows the chosen light/dark theme).
        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        frame.addView(new Ui.CosmicView(this),
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 20),
                Ui.dp(this, 24), Ui.dp(this, 20));
        frame.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        TextView brand = Ui.text(this, "MZOU/7 AI", 19,
                Ui.TEXT, true);
        brand.setGravity(Gravity.CENTER);
        brand.setLetterSpacing(0.06f);
        box.addView(brand, Ui.matchWrap(this, 0));
        TextView brandSub = Ui.text(this, "مساعدك الذكي · MASS",
                12.5f, Ui.ACCENT, true);
        brandSub.setGravity(Gravity.CENTER);
        box.addView(brandSub, Ui.matchWrap(this, 2));

        voiceMascot = new MascotView(this);
        voiceMascot.setMode(MascotView.Mode.IDLE);
        attachFoxGestures(voiceMascot);
        LinearLayout.LayoutParams mascotParams =
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 230), Ui.dp(this, 230));
        mascotParams.gravity = Gravity.CENTER_HORIZONTAL;
        mascotParams.topMargin = Ui.dp(this, 8);
        box.addView(voiceMascot, mascotParams);

        TextView hello = Ui.text(this,
                "هلا أخوي، كيف حالك؟",
                23, Ui.TEXT, true);
        hello.setGravity(Gravity.CENTER);
        box.addView(hello, Ui.matchWrap(this, 4));
        voiceStatus = Ui.text(this,
                "عم بسمعك… احكي عادي وبرد عليك.",
                14.5f, Ui.MUTED, false);
        voiceStatus.setGravity(Gravity.CENTER);
        box.addView(voiceStatus, Ui.matchWrap(this, 6));

        voiceWave = new Ui.WaveView(this);
        LinearLayout.LayoutParams waveParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        Ui.dp(this, 54));
        waveParams.topMargin = Ui.dp(this, 12);
        box.addView(voiceWave, waveParams);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL
                | Gravity.CENTER_HORIZONTAL);

        LinearLayout stopCol = new LinearLayout(this);
        stopCol.setOrientation(LinearLayout.VERTICAL);
        stopCol.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageButton stop = Ui.iconButton(this, "stop",
                false, "إيقاف الحكي");
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                voicePendingRest = "";
                voiceTurnBusy = false;
                ensureSpeakerEngine().stopSpeaking();
                if (voiceWave != null) voiceWave.setActive(false);
                if (voiceMascot != null) {
                    voiceMascot.setMode(MascotView.Mode.IDLE);
                }
                if (voiceStatus != null) {
                    voiceStatus.setText("وقفت. اكبس "
                            + "الميكروفون وبنكمل حكي.");
                }
            }
        });
        stopCol.addView(stop, new LinearLayout.LayoutParams(
                Ui.dp(this, 62), Ui.dp(this, 62)));
        TextView stopLabel = Ui.text(this, "إيقاف", 12.5f,
                Ui.MUTED, true);
        stopLabel.setGravity(Gravity.CENTER);
        stopCol.addView(stopLabel, Ui.matchWrap(this, 4));
        row.addView(stopCol);

        ImageButton talk = Ui.iconButton(this, "mic",
                true, "احكي");
        talk.setPadding(Ui.dp(this, 22), Ui.dp(this, 22),
                Ui.dp(this, 22), Ui.dp(this, 22));
        LinearLayout.LayoutParams talkParams =
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 88), Ui.dp(this, 88));
        talkParams.setMarginStart(Ui.dp(this, 26));
        talkParams.setMarginEnd(Ui.dp(this, 26));
        talk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                VoiceEngine engine = ensureSpeakerEngine();
                voiceConversationActive = true;
                if (engine.isSpeaking()) {
                    // Barge-in: interrupt and listen at once.
                    voicePendingRest = "";
                    engine.stopSpeaking();
                    voiceTurnBusy = false;
                    startVoiceListening();
                } else if (voiceTurnBusy) {
                    engine.stopListeningAndTranscribe();
                } else {
                    startVoiceListening();
                }
            }
        });
        row.addView(talk, talkParams);

        LinearLayout kbCol = new LinearLayout(this);
        kbCol.setOrientation(LinearLayout.VERTICAL);
        kbCol.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageButton kb = Ui.iconButton(this, "keyboard",
                false, "لوحة المفاتيح");
        kb.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                if (voiceDialog != null) voiceDialog.dismiss();
                if (composerInput != null) {
                    composerInput.requestFocus();
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod
                                    .InputMethodManager)
                                    getSystemService(
                                            INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(composerInput,
                                android.view.inputmethod
                                        .InputMethodManager
                                        .SHOW_IMPLICIT);
                    }
                }
            }
        });
        kbCol.addView(kb, new LinearLayout.LayoutParams(
                Ui.dp(this, 62), Ui.dp(this, 62)));
        TextView kbLabel = Ui.text(this, "لوحة المفاتيح",
                12.5f, Ui.MUTED, true);
        kbLabel.setGravity(Gravity.CENTER);
        kbCol.addView(kbLabel, Ui.matchWrap(this, 4));
        row.addView(kbCol);
        box.addView(row, Ui.matchWrap(this, 16));

        voiceDialog = new AlertDialog.Builder(this,
                R.style.DialogTheme)
                .setView(frame)
                .setNegativeButton("سكّر", null)
                .create();
        voiceConversationActive = true;
        voiceTurnBusy = true;
        voiceDialog.setOnDismissListener(
                new android.content.DialogInterface
                        .OnDismissListener() {
            @Override public void onDismiss(
                    android.content.DialogInterface d) {
                voiceConversationActive = false;
                voiceTurnBusy = false;
                voicePendingRest = "";
                ensureSpeakerEngine().stopSpeaking();
                ensureSpeakerEngine().cancelListening();
            }
        });
        voiceDialog.show();
        // v24: «أنا <name>» is spoken only when the voice
        // conversation opens — never in written chat.
        ensureSpeakerEngine().speak(
                AssistantPersona.voiceGreeting(
                        AssistantPersona.name(this)),
                PlatformSettings.voiceSettings(this),
                voiceConsent());
    }
}
