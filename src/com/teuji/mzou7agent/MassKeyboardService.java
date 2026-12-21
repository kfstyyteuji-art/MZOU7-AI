package com.teuji.mzou7agent;

import android.content.Context;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v18: the app's own keyboard (official IME). When the user
 * enables it and picks it as the current keyboard, the agent can
 * type and press keys inside any app through the real
 * InputConnection (Arabic/English, numbers, space, delete, enter,
 * emoji/symbols) and knows the keyboard state (language, shift,
 * focused field type/package).
 *
 * Privacy: the user's own keystrokes are committed straight to
 * the focused field and are never recorded, stored or sent.
 * Only text the agent itself injects is known to the agent.
 * Without the IME, typing falls back to accessibility set-text.
 */
public class MassKeyboardService extends InputMethodService {

    private static MassKeyboardService instance;
    private boolean arabic = true;
    private boolean shift = false;
    private KeyboardLogic.Page page = KeyboardLogic.Page.LETTERS;
    private String focusedPackage = "";
    private int focusedInputType = 0;
    private LinearLayout root;
    private final Map<String, Button> keyButtons =
            new HashMap<String, Button>();
    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    /** v20: notified per agent key press so arrows can follow. */
    interface KeyListener {
        void onAgentKey(String key, int centerX, int centerY);
    }

    private static volatile KeyListener keyListener;

    static void setKeyListener(KeyListener listener) {
        keyListener = listener;
    }

    // ---------------------------------------------------- agent API

    static boolean isActive() {
        return instance != null;
    }

    /** Is our IME the currently selected keyboard? */
    static boolean isCurrentIme(Context ctx) {
        if (ctx == null) return false;
        String id = Settings.Secure.getString(
                ctx.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && id.contains(ctx.getPackageName());
    }

    static boolean isEnabledIme(Context ctx) {
        if (ctx == null) return false;
        InputMethodManager imm = (InputMethodManager)
                ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return false;
        List<android.view.inputmethod.InputMethodInfo> list =
                imm.getEnabledInputMethodList();
        for (android.view.inputmethod.InputMethodInfo info : list) {
            if (info.getPackageName().equals(ctx.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * v20 readiness: enabled? selected as current? actually shown
     * with a live input connection? The v18 failure was silent:
     * enabled-but-not-selected meant instance==null and typing
     * quietly fell back to accessibility set-text, so the user
     * never saw a single key pressed.
     */
    static KeyboardLogic.Readiness readiness(Context ctx) {
        MassKeyboardService s = instance;
        boolean connected = s != null
                && s.getCurrentInputConnection() != null;
        return KeyboardLogic.readiness(isEnabledIme(ctx),
                isCurrentIme(ctx), s != null, connected);
    }

    static String readinessGuidanceAr(Context ctx) {
        return KeyboardLogic.guidanceAr(readiness(ctx),
                Build.MANUFACTURER + " " + Build.BRAND);
    }

    /**
     * v20: agent types key-by-key on the main thread — each كبسة
     * flashes its real button, moves the arrows to it, and
     * commits through the InputConnection. Returns false only
     * when the IME is not actually connected, so the caller can
     * announce the accessibility fallback honestly.
     */
    static boolean agentType(final String text) {
        final MassKeyboardService s = instance;
        if (s == null || text == null || text.isEmpty()) return false;
        if (s.getCurrentInputConnection() == null) return false;
        final List<String> keys =
                KeyboardLogic.keySequence(text, s.arabic);
        final boolean[] ok = {true};
        final CountDownLatch done = new CountDownLatch(1);
        s.mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    for (String key : keys) {
                        if (!s.pressOnMain(key)) {
                            ok[0] = false;
                            break;
                        }
                    }
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(20, TimeUnit.SECONDS)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return ok[0];
    }

    /** Agent presses a named key (enter/delete/space/shift/char). */
    static boolean agentPress(final String keyName) {
        final MassKeyboardService s = instance;
        if (s == null) return false;
        if (s.getCurrentInputConnection() == null) return false;
        final String key = KeyboardLogic.canonicalKey(keyName);
        final boolean[] ok = {false};
        final CountDownLatch done = new CountDownLatch(1);
        s.mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    ok[0] = s.pressOnMain(key);
                } finally {
                    done.countDown();
                }
            }
        });
        try {
            if (!done.await(6, TimeUnit.SECONDS)) return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return ok[0];
    }

    /** One visible key press. Main thread only. */
    private boolean pressOnMain(String key) {
        flashKey(key);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return false;
        boolean result;
        switch (KeyboardLogic.actionOf(key)) {
            case DELETE:
                result = ic.deleteSurroundingText(1, 0);
                break;
            case ENTER: {
                // Prefer the field's own IME action (search/send)
                // so «بحث» in Instagram actually searches.
                EditorInfo info = getCurrentInputEditorInfo();
                int action = info == null ? 0
                        : info.imeOptions
                                & EditorInfo.IME_MASK_ACTION;
                if (action != 0
                        && action != EditorInfo.IME_ACTION_NONE
                        && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    result = ic.performEditorAction(action);
                    if (!result) result = sendEnter(ic);
                } else {
                    result = sendEnter(ic);
                }
                break;
            }
            case SPACE:
                result = ic.commitText(" ", 1);
                break;
            case SHIFT:
                shift = !shift;
                rebuild();
                result = true;
                break;
            case LANG:
                arabic = !arabic;
                page = KeyboardLogic.Page.LETTERS;
                rebuild();
                result = true;
                break;
            case NUMBERS:
                page = KeyboardLogic.Page.NUMBERS;
                rebuild();
                result = true;
                break;
            case LETTERS:
                page = KeyboardLogic.Page.LETTERS;
                rebuild();
                result = true;
                break;
            case EMOJI:
                page = KeyboardLogic.Page.EMOJI;
                rebuild();
                result = true;
                break;
            default:
                result = ic.commitText(key, 1);
                if (shift && !arabic) {
                    shift = false;
                    rebuild();
                }
                break;
        }
        // Brief visible pause so each كبسة reads as a press.
        try { Thread.sleep(55); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return result;
    }

    private boolean sendEnter(InputConnection ic) {
        return ic.sendKeyEvent(new KeyEvent(
                KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                && ic.sendKeyEvent(new KeyEvent(
                        KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
    }

    /** Flashes the real key button and points the arrows at it. */
    private void flashKey(String key) {
        Button b = keyButtons.get(key);
        if (b == null && key != null && key.length() == 1
                && Character.isUpperCase(key.charAt(0))) {
            b = keyButtons.get(key.toLowerCase());
        }
        if (b == null) return;
        final Button button = b;
        button.setPressed(true);
        int[] loc = new int[2];
        button.getLocationOnScreen(loc);
        KeyListener listener = keyListener;
        if (listener != null) {
            listener.onAgentKey(key,
                    loc[0] + button.getWidth() / 2,
                    loc[1] + button.getHeight() / 2);
        }
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                button.setPressed(false);
            }
        }, 160);
    }

    /** Honest keyboard state for the agent/chat. */
    static String stateAr() {
        MassKeyboardService s = instance;
        if (s == null) {
            return "لوحة مفاتيح MASS مش شغالة هلا (مش مختارة "
                    + "كلوحة حالية)، فالكتابة بتصير بإمكانية "
                    + "الوصول.";
        }
        return "لوحة مفاتيح MASS شغالة: اللغة "
                + (s.arabic ? "عربي" : "إنجليزي")
                + (s.shift ? "، Shift مفعّل" : "")
                + "، والحقل المركّز في "
                + (s.focusedPackage.isEmpty() ? "تطبيق"
                        : s.focusedPackage) + ".";
    }

    static String honestExplanationAr() {
        return "لوحة مفاتيح MASS بتخلي الوكيل يكتب ويضغط "
                + "الكبسات داخل التطبيقات بنفسه (عربي/إنجليزي، "
                + "أرقام، مسافة، حذف، إدخال، إيموجي) ويفهم "
                + "حالتها. تفعيلها من إعدادات أندرويد بموافقتك، "
                + "وبعدين بتختارها كلوحة حالية. كبساتك أنت ما "
                + "بتتسجل ولا بتنبعت لأي مكان؛ اللوحة بتكتب "
                + "مباشرة بالحقل وبس. وبدونها الكتابة بتضل "
                + "شغالة بإمكانية الوصول.";
    }

    // ------------------------------------------------------- IME UI

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onStartInput(EditorInfo attribute,
                             boolean restarting) {
        super.onStartInput(attribute, restarting);
        instance = this;
        if (attribute != null) {
            focusedPackage = attribute.packageName == null
                    ? "" : attribute.packageName;
            focusedInputType = attribute.inputType;
            int cls = attribute.inputType
                    & InputType.TYPE_MASK_CLASS;
            if (cls == InputType.TYPE_CLASS_NUMBER
                    || cls == InputType.TYPE_CLASS_PHONE) {
                page = KeyboardLogic.Page.NUMBERS;
            } else if (page == KeyboardLogic.Page.NUMBERS) {
                page = KeyboardLogic.Page.LETTERS;
            }
        }
        rebuild();
    }

    @Override
    public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        rebuild();
        return root;
    }

    private void rebuild() {
        if (root == null) return;
        Ui.applyTheme(PlatformSettings.darkTheme(this));
        root.removeAllViews();
        keyButtons.clear();
        root.setBackground(Ui.glassSoft(18, this));
        int pad = Ui.dp(this, 6);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("MASS ⌨ " + (arabic ? "عربي" : "English")
                + (shift ? " ⇧" : ""));
        title.setTextColor(Ui.MUTED);
        title.setTextSize(12);
        title.setGravity(android.view.Gravity.CENTER);
        root.addView(title);

        List<List<String>> rows =
                KeyboardLogic.rows(arabic, shift, page);
        for (List<String> rowKeys : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (final String key : rowKeys) {
                Button b = new Button(this);
                b.setText(key);
                b.setAllCaps(false);
                b.setTextSize(KeyboardLogic.KEY_SPACE.equals(key)
                        ? 13 : 16);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                boolean special = KeyboardLogic.actionOf(key)
                        != KeyboardLogic.KeyAction.TEXT;
                b.setTextColor(special ? Ui.ACCENT : Ui.TEXT);
                b.setBackground(Ui.glassCard(12, this));
                b.setMinHeight(Ui.dp(this, 48));
                b.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        onKey(key);
                    }
                });
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                KeyboardLogic.KEY_SPACE.equals(key)
                                        ? 3.2f : 1f);
                lp.setMargins(2, 2, 2, 2);
                row.addView(b, lp);
                keyButtons.put(key, b);
            }
            root.addView(row);
        }
    }

    private void onKey(String key) {
        InputConnection ic = getCurrentInputConnection();
        switch (KeyboardLogic.actionOf(key)) {
            case SHIFT:
                shift = !shift;
                rebuild();
                return;
            case LANG:
                arabic = !arabic;
                page = KeyboardLogic.Page.LETTERS;
                rebuild();
                return;
            case NUMBERS:
                page = KeyboardLogic.Page.NUMBERS;
                rebuild();
                return;
            case LETTERS:
                page = KeyboardLogic.Page.LETTERS;
                rebuild();
                return;
            case EMOJI:
                page = KeyboardLogic.Page.EMOJI;
                rebuild();
                return;
            default:
                break;
        }
        if (ic == null) return;
        // User keystrokes go straight to the field; never stored.
        switch (KeyboardLogic.actionOf(key)) {
            case DELETE:
                ic.deleteSurroundingText(1, 0);
                break;
            case ENTER:
                ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_ENTER));
                ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_ENTER));
                break;
            case SPACE:
                ic.commitText(" ", 1);
                break;
            default:
                ic.commitText(key, 1);
                if (shift && !arabic) {
                    shift = false;
                    rebuild();
                }
                break;
        }
    }
}
