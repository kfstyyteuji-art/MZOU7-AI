package com.teuji.mzou7agent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Performs the real actions (tap / scroll / type) inside other apps,
 * one step at a time, as Android requires. In v3 it also observes the
 * screen for the general AI agent: a text digest of visible elements
 * (password fields always skipped) and, on API 30+, a screenshot.
 * Observation happens only while a task the user asked for is running,
 * and the digest/screenshot go only to the user's own Gemini key.
 */
public class AgentAccessibilityService extends AccessibilityService {

    private static volatile AgentAccessibilityService instance;

    public static AgentAccessibilityService get() {
        return instance;
    }

    public static boolean isEnabled() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally empty: we do not collect or log screen content.
    }

    @Override
    public void onInterrupt() {
    }

    // v15 launch methods: long-press Back and both volume keys,
    // only when the user enabled them in Settings. Normal Back and
    // volume behaviour is untouched otherwise. Double-press power
    // is reserved by Android and cannot be intercepted here.
    private long backDownAt = 0;
    private boolean volUpDown = false;
    private boolean volDownDown = false;

    @Override
    protected boolean onKeyEvent(android.view.KeyEvent event) {
        try {
            int code = event.getKeyCode();
            if (code == android.view.KeyEvent.KEYCODE_BACK
                    && PlatformSettings.launchEnabled(
                            this, "long_press_back")) {
                if (event.getAction()
                        == android.view.KeyEvent.ACTION_DOWN
                        && event.getRepeatCount() == 0) {
                    backDownAt = event.getEventTime();
                } else if (event.getAction()
                        == android.view.KeyEvent.ACTION_UP) {
                    long held = event.getEventTime() - backDownAt;
                    backDownAt = 0;
                    if (held >= 600) {
                        launchPlatform();
                        return true; // consume only the long press
                    }
                }
                return super.onKeyEvent(event);
            }
            if ((code == android.view.KeyEvent.KEYCODE_VOLUME_UP
                    || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)
                    && PlatformSettings.launchEnabled(
                            this, "volume_keys")) {
                boolean down = event.getAction()
                        == android.view.KeyEvent.ACTION_DOWN;
                if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                    volUpDown = down;
                } else {
                    volDownDown = down;
                }
                if (volUpDown && volDownDown) {
                    volUpDown = false;
                    volDownDown = false;
                    launchPlatform();
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return super.onKeyEvent(event);
    }

    private void launchPlatform() {
        android.content.Intent intent = new android.content.Intent(
                this, MainActivity.class);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    // ------------------------------------------------------------------
    // Finding nodes
    // ------------------------------------------------------------------

    private static String norm(CharSequence s) {
        // Same Arabic normalisation as the command parser, so a spoken
        // «الرسايل» still matches an on-screen «الرسائل».
        return s == null ? "" : CommandParser.normalize(s.toString());
    }

    /**
     * Breadth-first search for a visible node whose text or content
     * description contains the query. Prefers clickable matches.
     * Password fields are always skipped.
     */
    public AccessibilityNodeInfo findNodeByTextOrDesc(String query) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || query == null) return null;
        String q = norm(query);
        if (q.isEmpty()) return null;

        // v10 scoring: exact beats contains, clickable beats plain,
        // shorter label beats longer. The old BFS returned the first
        // clickable *contains* match, so «حذف» could land on
        // «حذف الحساب» when a plain «حذف» button sat elsewhere.
        AccessibilityNodeInfo best = null;
        int bestScore = -1;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<AccessibilityNodeInfo>();
        queue.add(root);
        int visited = 0;
        Rect r = new Rect();
        while (!queue.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo node = queue.poll();
            visited++;
            if (node == null) continue;
            if (!node.isPassword() && node.isVisibleToUser()) {
                String text = norm(node.getText());
                String desc = norm(node.getContentDescription());
                boolean exact = text.equals(q) || desc.equals(q);
                boolean contains = (!text.isEmpty() && text.contains(q))
                        || (!desc.isEmpty() && desc.contains(q));
                if (exact || contains) {
                    node.getBoundsInScreen(r);
                    if (r.width() > 0 && r.height() > 0) {
                        int labelLen = Math.max(text.length(), desc.length());
                        int score = exact ? 100 : 60;
                        if (node.isClickable()) score += 20;
                        if (!exact) score -= Math.min(30, labelLen - q.length());
                        if (score > bestScore) {
                            bestScore = score;
                            best = node;
                        }
                    }
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return best;
    }

    /** First editable, non-password field; prefers one that looks like search. */
    public AccessibilityNodeInfo findEditable(boolean preferSearch) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        AccessibilityNodeInfo first = null;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<AccessibilityNodeInfo>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo node = queue.poll();
            visited++;
            if (node == null) continue;
            if (node.isEditable() && !node.isPassword() && node.isVisibleToUser()) {
                if (!preferSearch) return node;
                String hint = norm(node.getHintText());
                String desc = norm(node.getContentDescription());
                String text = norm(node.getText());
                if (hint.contains("بحث") || hint.contains("search")
                        || desc.contains("بحث") || desc.contains("search")
                        || text.contains("بحث") || text.contains("search")) {
                    return node;
                }
                if (first == null) first = node;
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return first;
    }

    public Point centerOf(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return new Point(r.centerX(), r.centerY());
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    /** Clicks the node, its clickable ancestor, or taps its centre. */
    public boolean clickNode(AccessibilityNodeInfo node) {
        if (node == null || node.isPassword()) return false;
        AccessibilityNodeInfo cur = node;
        for (int i = 0; i < 6 && cur != null; i++) {
            if (cur.isClickable()
                    && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true;
            }
            cur = cur.getParent();
        }
        Point p = centerOf(node);
        return tapAt(p.x, p.y);
    }

    public boolean clickByText(String query) {
        AccessibilityNodeInfo node = findNodeByTextOrDesc(query);
        return node != null && clickNode(node);
    }

    // -------------------------------------------------- v18 app smarts

    /** Visible elements flattened for AppUnderstanding scoring. */
    public List<AppUnderstanding.El> snapshotAppElements() {
        List<AppUnderstanding.El> out =
                new ArrayList<AppUnderstanding.El>();
        for (ScreenDigest.Element e : snapshotElements()) {
            if (e.password) continue;
            out.add(new AppUnderstanding.El(e.text, e.desc,
                    e.clickable, e.centerX, e.centerY,
                    e.width, e.height));
        }
        return out;
    }

    /**
     * v18: find this app's new-project button (learned position
     * first, then scored search over text/description/+), tap it,
     * learn its position for this package, and verify a project
     * screen really opened before reporting success.
     * Returns an Arabic status line; never claims unverified.
     */
    public String tapNewProjectButton() {
        String pkg = currentPackage();
        List<AppUnderstanding.El> before = snapshotAppElements();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int[] learned =
                AppUnderstanding.learnedNewProject(this, pkg);
        List<AppUnderstanding.El> candidates =
                CreateButtonFinder.ranked(before, screenW, screenH,
                        learned == null ? -1 : learned[0],
                        learned == null ? -1 : learned[1]);
        if (candidates.isEmpty() && learned != null) {
            candidates.add(new AppUnderstanding.El("", "", true,
                    learned[0], learned[1], 80, 80));
        }
        if (candidates.isEmpty()) {
            // v22: never tap at random. Say so honestly.
            return "دورت بشاشة التطبيق الحالي على زر إنشاء/"
                    + "مشروع جديد (بكل أسمائه وأشكاله ومواضعه) "
                    + "وما لقيت مرشحاً أكيداً، فما ضغطت عشوائياً. "
                    + "إذا الزر ظاهر قدامك قلّي اسمه أو مكانه "
                    + "وبضغطه وبتعلمه لهالتطبيق.";
        }
        // Try candidates in score order; verify after each tap.
        int attempts = Math.min(candidates.size(), 4);
        for (int i = 0; i < attempts; i++) {
            AppUnderstanding.El target = candidates.get(i);
            if (!tapAt(target.cx, target.cy)) continue;
            try { Thread.sleep(1400); } catch (
                    InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            List<AppUnderstanding.El> after =
                    snapshotAppElements();
            if (CreateButtonFinder.creationScreenOpened(
                    before, after, screenW, screenH)) {
                AppUnderstanding.learnNewProject(this, pkg,
                        target);
                return "لقيت زر الإنشاء بهالتطبيق وضغطته، "
                        + "وفتحت شاشة الإنشاء/المشروع وتحققت "
                        + "منها، وحفظت مكانه لهالتطبيق.";
            }
            // Wrong tap: only continue if creation cues are
            // still on screen (we did not wander elsewhere).
            if (CreateButtonFinder.ranked(after, screenW, screenH,
                    -1, -1).isEmpty()) {
                return "ضغطت أقرب زر إنشاء، بس الشاشة تغيرت "
                        + "لشي ثاني وما تأكدت إن شاشة الإنشاء "
                        + "فتحت؛ بوقف هون بدل الضغط العشوائي "
                        + "وبكمل من الشاشة الحالية.";
            }
            before = after;
        }
        return "جرّبت أزرار الإنشاء المرشحة بالترتيب وما تأكدت "
                + "إن شاشة الإنشاء فتحت؛ ما ضغطت عشوائياً. "
                + "قلّي اسم الزر أو مكانه وبكمل فوراً.";
    }

    /**
     * v18: add media inside an editor/app — tap gallery/add-media,
     * choose the item fitting the query (type/duration/relevance),
     * tap it (and a confirm/add button when present), then verify
     * it landed on the timeline/editor. Honest status line.
     */
    public String addMediaFromGallery(String query) {
        List<AppUnderstanding.El> before = snapshotAppElements();
        AppUnderstanding.El add = MediaPicking.findAddMedia(before);
        if (add == null) {
            return "دورت على زر المعرض/إضافة وسائط وما لقيته "
                    + "بالشاشة الحالية.";
        }
        if (!tapAt(add.cx, add.cy)) {
            return "لقيت زر إضافة الوسائط بس الضغطة ما وصلت.";
        }
        try { Thread.sleep(1500); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<AppUnderstanding.El> grid = snapshotAppElements();
        AppUnderstanding.El pick =
                MediaPicking.chooseMedia(query, grid);
        if (pick == null) {
            return "فتحت المعرض، بس ما لقيت عنصراً يناسب «"
                    + query + "» بالشبكة الظاهرة، فما أضفت شيئاً "
                    + "غلطاً.";
        }
        if (!tapAt(pick.cx, pick.cy)) {
            return "اخترت العنصر المناسب بس الضغطة ما وصلت.";
        }
        try { Thread.sleep(1200); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // Confirm/add/done button when the picker shows one.
        for (String label : new String[]{"إضافة", "اضافة", "add",
                "تم", "done", "استيراد", "import", "التالي",
                "next"}) {
            AccessibilityNodeInfo node = findNodeByTextOrDesc(label);
            if (node != null && node.isClickable()) {
                clickNode(node);
                break;
            }
        }
        try { Thread.sleep(1400); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        List<AppUnderstanding.El> after = snapshotAppElements();
        if (MediaPicking.addedToTimeline(before, after)) {
            return "أضفت العنصر المناسب من المعرض للخط الزمني "
                    + "وتحققّت إنه أُضيف.";
        }
        return "اخترت العنصر من المعرض، بس لسا ما تأكدت إنه "
                + "أُضيف للخط الزمني؛ بتابع من الشاشة الحالية.";
    }

    /**
     * v20: press a keyboard key via the MASS IME when it is the
     * current keyboard; otherwise an announced accessibility
     * fallback for enter/delete/space/characters so the key
     * still lands instead of silently failing.
     */
    public boolean pressKey(String keyName) {
        if (MassKeyboardService.readiness(this)
                == KeyboardLogic.Readiness.READY
                || MassKeyboardService.isActive()) {
            if (MassKeyboardService.agentPress(keyName)) return true;
        }
        String key = KeyboardLogic.canonicalKey(keyName);
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo focused = root == null ? null
                : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null || focused.isPassword()) {
            focused = findEditable(false);
        }
        if (focused == null || focused.isPassword()) return false;
        if (KeyboardLogic.KEY_ENTER.equals(key)) {
            if (Build.VERSION.SDK_INT >= 30
                    && focused.performAction(
                            AccessibilityNodeInfo
                                    .AccessibilityAction
                                    .ACTION_IME_ENTER.getId())) {
                return true;
            }
            return focused.performAction(
                    AccessibilityNodeInfo.ACTION_CLICK);
        }
        CharSequence cur = focused.getText();
        String text = cur == null ? "" : cur.toString();
        if (KeyboardLogic.KEY_DELETE.equals(key)) {
            if (text.isEmpty()) return true;
            return setText(focused,
                    text.substring(0, text.length() - 1));
        }
        if (KeyboardLogic.KEY_SPACE.equals(key)) {
            return setText(focused, text + " ");
        }
        if (key.length() == 1) {
            return setText(focused, text + key);
        }
        return false;
    }

    /**
     * v20 typing path: focus the field first so the keyboard
     * actually shows, wait for the MASS IME connection, then
     * press keys one by one. Returns a result line; the caller
     * announces guidance/fallback instead of failing silently.
     */
    public String typeWithKeyboard(String text) {
        if (isPasswordFieldFocused()) {
            return "ما بكتب في حقل كلمة مرور";
        }
        AccessibilityNodeInfo field = findEditable(false);
        if (field != null) {
            clickNode(field);
            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        }
        // Wait briefly for the IME to show and connect.
        long end = System.currentTimeMillis() + 2200;
        while (System.currentTimeMillis() < end
                && MassKeyboardService.readiness(this)
                        != KeyboardLogic.Readiness.READY) {
            try { Thread.sleep(150); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (MassKeyboardService.readiness(this)
                == KeyboardLogic.Readiness.READY
                && MassKeyboardService.agentType(text)) {
            return "كتبت «" + ScreenDigest.redactTyped(text)
                    + "» كبسة كبسة بلوحة مفاتيح MASS";
        }
        return null; // caller announces guidance + fallback
    }

    public boolean tapAt(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 90))
                .build();
        return dispatchAndWait(gesture, 90);
    }

    public boolean swipe(int x1, int y1, int x2, int y2, long durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs))
                .build();
        return dispatchAndWait(gesture, durationMs);
    }

    /**
     * Dispatches a gesture and, off the main thread, waits for the
     * system's completion callback so "success" means the gesture
     * actually landed — dispatchGesture alone only means "queued"
     * (v10: no claiming success without verification). On the main
     * thread it stays fire-and-forget to avoid janking the UI; the
     * agent loop (background thread) always gets the verified path.
     */
    private boolean dispatchAndWait(GestureDescription gesture, long strokeMs) {
        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper()) {
            return dispatchGesture(gesture, null, null);
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] completed = {false};
        boolean dispatched = dispatchGesture(gesture,
                new GestureResultCallback() {
                    @Override public void onCompleted(
                            GestureDescription g) {
                        completed[0] = true;
                        latch.countDown();
                    }
                    @Override public void onCancelled(
                            GestureDescription g) {
                        latch.countDown();
                    }
                }, null);
        if (!dispatched) return false;
        try {
            latch.await(strokeMs + 1200, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return completed[0];
    }

    /** Scrolls the current screen; down=true reveals content below. */
    public boolean scrollScreen(boolean down) {
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        int cx = w / 2;
        int from = down ? (int) (h * 0.72f) : (int) (h * 0.30f);
        int to = down ? (int) (h * 0.30f) : (int) (h * 0.72f);
        return swipe(cx, from, cx, to, 350);
    }

    /** Types into the focused field, or the first editable non-password field. */
    public boolean setTextOnFocusedOrEditable(String text) {
        // v18: prefer the app's own keyboard when it is the
        // current IME — real key-by-key typing inside the app.
        if (MassKeyboardService.isActive()
                && !isPasswordFieldFocused()
                && MassKeyboardService.agentType(text)) {
            return true;
        }
        AccessibilityNodeInfo target = null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focused != null && focused.isEditable() && !focused.isPassword()) {
                target = focused;
            }
        }
        if (target == null) target = findEditable(false);
        if (target == null) return false;
        return setText(target, text);
    }

    public boolean setText(AccessibilityNodeInfo node, String text) {
        if (node == null || node.isPassword()) return false;
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true;
        }
        // Fallback: clipboard + paste.
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            ClipData clip = ClipData.newPlainText("mzou7", text);
            if (Build.VERSION.SDK_INT >= 33) {
                // Mark sensitive so clipboard previews/UIs hide it;
                // typed text must not linger readable in the clipboard.
                android.os.PersistableBundle extras =
                        new android.os.PersistableBundle();
                extras.putBoolean(
                        "android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
            }
            cm.setPrimaryClip(clip);
            return node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        }
        return false;
    }

    /** Pastes the clipboard into the focused/first editable field. */
    public boolean pasteClipboard() {
        AccessibilityNodeInfo target = null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            AccessibilityNodeInfo focused = root.findFocus(
                    AccessibilityNodeInfo.FOCUS_INPUT);
            if (focused != null && focused.isEditable()
                    && !focused.isPassword()) {
                target = focused;
            }
        }
        if (target == null) target = findEditable(false);
        if (target == null || target.isPassword()) return false;
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        return target.performAction(
                AccessibilityNodeInfo.ACTION_PASTE);
    }

    public boolean goBack() {
        return performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public boolean goHome() {
        return performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public boolean goRecents() {
        return performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    /** v28: open the notification shade. */
    public boolean openNotifications() {
        return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
    }

    /** v28: open the quick-settings panel (tiles). */
    public boolean openQuickSettings() {
        return performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
    }

    /**
     * v28 tile state from the shade/QS panel: TRUE on,
     * FALSE off, null when the tile or its state is not
     * readable. Reads checked/selected plus on/off words in
     * the tile label/description (Arabic + English, Samsung
     * and stock wording).
     */
    public Boolean tileState(String[] labels) {
        AccessibilityNodeInfo node = findTileNode(labels);
        if (node == null) return null;
        if (node.isCheckable()) return node.isChecked();
        String text = norm(node.getText()) + " "
                + norm(node.getContentDescription());
        AccessibilityNodeInfo parent = node.getParent();
        if (parent != null) {
            if (parent.isCheckable()) return parent.isChecked();
            text += " " + norm(parent.getContentDescription());
        }
        if (text.contains("مفعل") || text.contains("مفعّل")
                || text.contains("مشغل") || text.contains("متصل")
                || text.contains(" on") || text.endsWith("on")
                || text.contains("enabled")) {
            return Boolean.TRUE;
        }
        if (text.contains("معطل") || text.contains("معطّل")
                || text.contains("مطفي") || text.contains("مطفأ")
                || text.contains("غير متصل")
                || text.contains(" off") || text.endsWith("off")
                || text.contains("disabled")) {
            return Boolean.FALSE;
        }
        return node.isSelected() ? Boolean.TRUE : null;
    }

    /** v28: press the QS tile matching any label. */
    public boolean clickTile(String[] labels) {
        AccessibilityNodeInfo node = findTileNode(labels);
        return node != null && clickNode(node);
    }

    private AccessibilityNodeInfo findTileNode(String[] labels) {
        if (labels == null) return null;
        for (String label : labels) {
            AccessibilityNodeInfo node =
                    findNodeByTextOrDesc(label);
            if (node != null) return node;
        }
        return null;
    }

    public boolean longPressAt(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 650))
                .build();
        return dispatchAndWait(gesture, 650);
    }

    // ------------------------------------------------------------------
    // Observation for the general agent (v3)
    // ------------------------------------------------------------------

    public String currentPackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null) return "";
        return root.getPackageName().toString();
    }

    /** Visible elements of the active window (passwords flagged, not read). */
    public List<ScreenDigest.Element> snapshotElements() {
        List<ScreenDigest.Element> out = new ArrayList<ScreenDigest.Element>();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> queue =
                new ArrayDeque<AccessibilityNodeInfo>();
        queue.add(root);
        int visited = 0;
        Rect bounds = new Rect();
        while (!queue.isEmpty() && visited < 4000
                && out.size() < 320) {
            AccessibilityNodeInfo node = queue.poll();
            visited++;
            if (node == null) continue;
            if (node.isVisibleToUser()) {
                node.getBoundsInScreen(bounds);
                if (bounds.width() > 0 && bounds.height() > 0) {
                    ScreenDigest.Element e = new ScreenDigest.Element();
                    e.password = node.isPassword();
                    // Never copy text out of a password field.
                    e.text = e.password || node.getText() == null
                            ? "" : node.getText().toString();
                    // v10: a password field's description is dropped
                    // too — some apps put hints/content there.
                    e.desc = e.password
                            || node.getContentDescription() == null
                            ? "" : node.getContentDescription().toString();
                    e.className = node.getClassName() == null
                            ? "" : node.getClassName().toString();
                    e.clickable = node.isClickable();
                    e.editable = node.isEditable();
                    e.scrollable = node.isScrollable();
                    e.focused = node.isFocused();
                    e.centerX = bounds.centerX();
                    e.centerY = bounds.centerY();
                    e.width = bounds.width();
                    e.height = bounds.height();
                    out.add(e);
                }
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return out;
    }

    /** Any visible password field on screen, focused or not. */
    public boolean hasPasswordField() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        ArrayDeque<AccessibilityNodeInfo> queue =
                new ArrayDeque<AccessibilityNodeInfo>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < 2000) {
            AccessibilityNodeInfo node = queue.poll();
            visited++;
            if (node == null) continue;
            if (node.isPassword() && node.isVisibleToUser()) return true;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) queue.add(child);
            }
        }
        return false;
    }

    /** Why the last screenshot failed (Arabic), or "" if it worked. */
    private volatile String lastScreenshotError = "";

    public String lastScreenshotError() {
        return lastScreenshotError;
    }

    public boolean isPasswordFieldFocused() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focused =
                root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return focused != null && focused.isPassword();
    }

    /** One stroke of a multi-touch gesture (v12 game play). */
    public static final class StrokeSpec {
        public final int[] xs;
        public final int[] ys;
        public final long startDelayMs;
        public final long durationMs;
        public StrokeSpec(int[] xs, int[] ys, long startDelayMs,
                          long durationMs) {
            this.xs = xs;
            this.ys = ys;
            this.startDelayMs = Math.max(0, startDelayMs);
            this.durationMs = Math.max(30, durationMs);
        }
    }

    /**
     * Multi-touch gesture: e.g. hold a virtual joystick with one
     * finger while tapping jump/gas with another. Verified the same
     * way as single gestures (completion callback off-main).
     */
    public boolean multiTouchGesture(List<StrokeSpec> strokes) {
        if (strokes == null || strokes.isEmpty()) return false;
        GestureDescription.Builder builder =
                new GestureDescription.Builder();
        long longest = 0;
        for (StrokeSpec s : strokes) {
            if (s.xs == null || s.ys == null || s.xs.length == 0
                    || s.xs.length != s.ys.length) {
                continue;
            }
            Path path = new Path();
            path.moveTo(s.xs[0], s.ys[0]);
            for (int i = 1; i < s.xs.length; i++) {
                path.lineTo(s.xs[i], s.ys[i]);
            }
            builder.addStroke(new GestureDescription.StrokeDescription(
                    path, s.startDelayMs, s.durationMs));
            longest = Math.max(longest, s.startDelayMs + s.durationMs);
        }
        if (longest == 0) return false;
        return dispatchAndWait(builder.build(), longest);
    }

    /**
     * Small screenshot bitmap for fast local frame analysis (v12
     * game loop): scaled to targetW, analysed on-device only, never
     * uploaded. Null when unavailable/blocked. Blocking; off-main.
     * Note: Android rate-limits accessibility screenshots, so the
     * game loop paces captures and falls back to element heuristics.
     */
    public Bitmap takeScreenshotBitmapSmall(final int targetW) {
        if (Build.VERSION.SDK_INT < 30 || hasPasswordField()) {
            return null;
        }
        final Bitmap[] result = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        java.util.concurrent.ExecutorService exec =
                Executors.newSingleThreadExecutor();
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, exec,
                    new TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(ScreenshotResult screenshot) {
                            HardwareBuffer buffer = null;
                            try {
                                buffer = screenshot.getHardwareBuffer();
                                Bitmap bitmap = Bitmap.wrapHardwareBuffer(
                                        buffer, screenshot.getColorSpace());
                                if (bitmap != null) {
                                    Bitmap copy = bitmap.copy(
                                            Bitmap.Config.ARGB_8888, false);
                                    if (copy != null) {
                                        int w = Math.max(32, targetW);
                                        if (copy.getWidth() > w) {
                                            int h = Math.max(1,
                                                    copy.getHeight() * w
                                                            / copy.getWidth());
                                            Bitmap scaled = Bitmap
                                                    .createScaledBitmap(
                                                            copy, w, h, true);
                                            copy.recycle();
                                            result[0] = scaled;
                                        } else {
                                            result[0] = copy;
                                        }
                                    }
                                    bitmap.recycle();
                                }
                            } catch (Exception e) {
                                result[0] = null;
                            } finally {
                                if (buffer != null) buffer.close();
                                latch.countDown();
                            }
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            latch.countDown();
                        }
                    });
            latch.await(2500, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return null;
        } finally {
            exec.shutdownNow();
        }
        return result[0];
    }

    /**
     * Screenshot as base64 JPEG scaled to ~540px wide (API 30+), or null
     * when unavailable/blocked (e.g. banking apps) — the agent then
     * continues with the element tree only. Blocking; call off-main.
     */
    public String takeScreenshotJpegBase64() {
        lastScreenshotError = "";
        if (Build.VERSION.SDK_INT < 30) {
            lastScreenshotError = "إصدار أندرويد أقدم من 11، اللقطات غير متاحة";
            return null;
        }
        // Defence in depth: never capture a screen with a password
        // field, whoever asked. The engine also checks OTP/bank.
        if (hasPasswordField()) {
            lastScreenshotError = "في حقل كلمة مرور على الشاشة، ما أخدت لقطة";
            return null;
        }
        final String[] result = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        java.util.concurrent.ExecutorService exec =
                Executors.newSingleThreadExecutor();
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, exec,
                    new TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(ScreenshotResult screenshot) {
                            HardwareBuffer buffer = null;
                            try {
                                buffer = screenshot.getHardwareBuffer();
                                Bitmap bitmap = Bitmap.wrapHardwareBuffer(
                                        buffer, screenshot.getColorSpace());
                                if (bitmap != null) {
                                    Bitmap copy = bitmap.copy(
                                            Bitmap.Config.ARGB_8888, false);
                                    if (copy != null) {
                                        result[0] = encodeJpeg(copy);
                                        copy.recycle();
                                    }
                                    bitmap.recycle();
                                }
                            } catch (Exception e) {
                                result[0] = null;
                                lastScreenshotError =
                                        "فشل تجهيز اللقطة على الهاتف";
                            } finally {
                                if (buffer != null) buffer.close();
                                latch.countDown();
                            }
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            // e.g. ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
                            // in banking apps: say so, don't fail silent.
                            lastScreenshotError =
                                    errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
                                    ? "التطبيق مانع اللقطات (شاشة آمنة)"
                                    : errorCode
                                            == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
                                    ? "لقطات متتالية بسرعة، النظام رفض هاي"
                                    : "رفض النظام اللقطة (رمز "
                                            + errorCode + ")";
                            latch.countDown();
                        }
                    });
            if (!latch.await(4, TimeUnit.SECONDS)) {
                lastScreenshotError = "تأخرت اللقطة وانتهت مهلتها";
            }
        } catch (Exception e) {
            lastScreenshotError = "فشل أخذ اللقطة على الهاتف";
            return null;
        } finally {
            exec.shutdownNow(); // v10: was leaked per screenshot
        }
        return result[0];
    }

    private String encodeJpeg(Bitmap bitmap) {
        int targetW = 540; // v4: lighter upload, still readable
        Bitmap scaled = bitmap;
        if (bitmap.getWidth() > targetW) {
            int targetH = Math.max(1,
                    bitmap.getHeight() * targetW / bitmap.getWidth());
            scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.JPEG, 55, out);
        if (scaled != bitmap) scaled.recycle();
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }
}
