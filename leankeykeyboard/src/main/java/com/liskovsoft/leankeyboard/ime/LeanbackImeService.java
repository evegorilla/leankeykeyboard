package com.liskovsoft.leankeyboard.ime;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.Service;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.Message;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import androidx.core.text.BidiFormatter;

import com.gslump.ko_automata.KoreanAutomata;
import com.liskovsoft.leankeyboard.ime.LeanbackKeyboardController.InputListener;
import com.liskovsoft.leankeyboard.utils.LeanKeyPreferences;

public class LeanbackImeService extends KeyMapperImeService {
    private static final String TAG = LeanbackImeService.class.getSimpleName();
    private static final boolean DEBUG = false;
    public static final String IME_CLOSE = "com.google.android.athome.action.IME_CLOSE";
    public static final String IME_OPEN = "com.google.android.athome.action.IME_OPEN";
    public static final int MAX_SUGGESTIONS = 10;
    static final int MODE_FREE_MOVEMENT = 1;
    static final int MODE_TRACKPAD_NAVIGATION = 0;
    private static final int MSG_SUGGESTIONS_CLEAR = 123;
    private static final int SUGGESTIONS_CLEAR_DELAY = 1000;
    private boolean mEnterSpaceBeforeCommitting;
    private View mInputView;
    private LeanbackKeyboardController mKeyboardController;
    private boolean mShouldClearSuggestions = true;
    private LeanbackSuggestionsFactory mSuggestionsFactory;
    public static final String COMMAND_RESTART = "restart";
    private boolean mForceShowKbd;
    private KoreanAutomata koreanAutomata;
    private boolean mPhysicalToggleKeyDown;
    private boolean mPhysicalEnterConsumed;

    @SuppressLint("HandlerLeak")
    private final Handler mHandler = new Handler() {
        public void handleMessage(Message msg) {
            if (msg.what == MSG_SUGGESTIONS_CLEAR && mShouldClearSuggestions) {
                mSuggestionsFactory.clearSuggestions();
                mKeyboardController.updateSuggestions(mSuggestionsFactory.getSuggestions());
                mShouldClearSuggestions = false;
            }

        }
    };

    private InputListener mInputListener = this::handleTextEntry;

    @SuppressLint("NewApi")
    @SuppressWarnings("deprecation")
    public LeanbackImeService() {
        if (VERSION.SDK_INT < 21 && !enableHardwareAcceleration()) {
            Log.w("LbImeService", "Could not enable hardware acceleration");
        }
        koreanAutomata = new KoreanAutomata();
    }

    @Override
    public void onCreate() {
        //setupDensity();
        super.onCreate();

        Log.d(TAG, "onCreate");

        initSettings();
    }

    private void setupDensity() {
        if (LeanKeyPreferences.instance(this).getEnlargeKeyboard()) {
            DisplayMetrics metrics = LeanbackUtils.createMetricsFrom(this, 1.3f);

            if (metrics != null) {
                getResources().getDisplayMetrics().setTo(metrics);
            }
        }
    }

    private void initSettings() {
        LeanKeyPreferences prefs = LeanKeyPreferences.instance(this);
        mForceShowKbd = prefs.getForceShowKeyboard();

        if (mKeyboardController != null) {
            mKeyboardController.setSuggestionsEnabled(prefs.getSuggestionsEnabled());
        }
        koreanAutomata.finish();
    }

    private void clearSuggestionsDelayed() {
        if (!mSuggestionsFactory.shouldSuggestionsAmend()) {
            mHandler.removeMessages(MSG_SUGGESTIONS_CLEAR);
            mShouldClearSuggestions = true;
            mHandler.sendEmptyMessageDelayed(MSG_SUGGESTIONS_CLEAR, SUGGESTIONS_CLEAR_DELAY);
        }

    }

    private void toast(String a) {
        Toast.makeText(getApplicationContext(), a, Toast.LENGTH_LONG).show();
    }

    private void handleTextEntry(final int type, final int keyCode, final CharSequence text) {
        final InputConnection connection = getCurrentInputConnection();
        KoreanAutomata.Output output;
        if (connection != null) {
            boolean updateSuggestions;
            switch (type) {
                case InputListener.ENTRY_TYPE_STRING:
                    clearSuggestionsDelayed();
//                    toast("1-1");
                    if (mEnterSpaceBeforeCommitting && mKeyboardController.enableAutoEnterSpace()) {
                        if (LeanbackUtils.isAlphabet(keyCode)) {
                            connection.commitText(" ", 1);
                        }

                        mEnterSpaceBeforeCommitting = false;
                    }
//                    toast("1-2");
                    output = koreanAutomata.type(String.valueOf(text));
//                    toast("1-3");
                    if (output.getCommitted() != null) {
//                        toast("1-3-1");
                        connection.commitText(output.getCommitted(), 1);
                    }
//                    toast("1-4");
                    if (output.getComposing() != null) {
//                        toast("1-4-1");
                        connection.setComposingText(output.getComposing(), 1);
                    } else {
//                        toast("1-4-2-1");
                        connection.setComposingText("", 1);
//                        toast("1-4-2-2");
                        connection.finishComposingText();
                    }
//                    toast("1-5");
                    updateSuggestions = true;
                    if (keyCode == LeanbackKeyboardView.ASCII_PERIOD) {
                        mEnterSpaceBeforeCommitting = true;
                    }
                    break;
                case InputListener.ENTRY_TYPE_BACKSPACE:
                    clearSuggestionsDelayed();
                    if (koreanAutomata.isComposing()) {
                        output = koreanAutomata.typeBackspace();
//                        if(output.getCommitted() != null) {
//                            connection.commitText(output.getCommitted(), 1);
//                        }
                        if (output.getComposing() != null) {
                            connection.setComposingText(output.getComposing(), 1);
                        } else {
                            connection.setComposingText("", 1);
                            connection.finishComposingText();
                        }
                    } else {
                        connection.deleteSurroundingText(1, 0);
                    }
                    mEnterSpaceBeforeCommitting = false;
                    updateSuggestions = true;
                    break;
                case InputListener.ENTRY_TYPE_SUGGESTION:
                case InputListener.ENTRY_TYPE_VOICE:

                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }

                    clearSuggestionsDelayed();
                    if (!mSuggestionsFactory.shouldSuggestionsAmend()) {
                        connection.deleteSurroundingText(LeanbackUtils.getCharLengthBeforeCursor(connection), LeanbackUtils.getCharLengthAfterCursor(connection));
                    } else {
                        int location = LeanbackUtils.getAmpersandLocation(connection);
                        connection.setSelection(location, location);
                        connection.deleteSurroundingText(0, LeanbackUtils.getCharLengthAfterCursor(connection));
                    }

                    connection.commitText(text, 1);
                    mEnterSpaceBeforeCommitting = true;
                case InputListener.ENTRY_TYPE_ACTION:  // User presses Go, Send, Search etc
                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }

                    boolean result = sendDefaultEditorAction(true);

                    if (result) {
                        hideWindow(); // SmartYouTubeTV: hide kbd on search page fix
                    } else {
                        LeanbackUtils.sendEnterKey(connection);
                    }

                    updateSuggestions = false;
                    break;
                case InputListener.ENTRY_TYPE_LEFT:
                case InputListener.ENTRY_TYPE_RIGHT:
                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }

                    BidiFormatter formatter = BidiFormatter.getInstance();

                    CharSequence textBeforeCursor = connection.getTextBeforeCursor(1000, 0);
                    int lenBefore = 0;
                    boolean isRtlBefore = false;
                    //int rtlLenBefore = 0;
                    if (textBeforeCursor != null) {
                        lenBefore = textBeforeCursor.length();
                        isRtlBefore = formatter.isRtl(textBeforeCursor);
                        //rtlLenBefore = LeanbackUtils.getRtlLenBeforeCursor(textBeforeCursor);
                    }

                    CharSequence textAfterCursor = connection.getTextAfterCursor(1000, 0);
                    int lenAfter = 0;
                    //int rtlLenAfter = 0;
                    boolean isRtlAfter = false;
                    if (textAfterCursor != null) {
                        lenAfter = textAfterCursor.length();
                        isRtlAfter = formatter.isRtl(textAfterCursor);
                        //rtlLenAfter = LeanbackUtils.getRtlLenAfterCursor(textAfterCursor);
                    }

                    int index = lenBefore;
                    if (type == InputListener.ENTRY_TYPE_LEFT) {
                        if (lenBefore > 0) {
                            if (!isRtlBefore) {
                                index = lenBefore - 1;
                            } else {
                                if (lenAfter == 0) {
                                    index = 1;
                                } else if (lenAfter == 1) {
                                    index = 0;
                                } else {
                                    index = lenBefore + 1;
                                }
                            }
                        }

                        //Log.d(TAG, String.format("direction key: before: lenBefore=%s, lenAfter=%s, rtlLenBefore=%s, rtlLenAfter=%s", lenBefore, lenAfter, rtlLenBefore, rtlLenAfter));
                        Log.d(TAG, String.format("direction key: before: lenBefore=%s, lenAfter=%s, isRtlBefore=%s", lenBefore, lenAfter, isRtlBefore));
                    } else {
                        if (lenAfter > 0) {
                            if (!isRtlAfter) {
                                index = lenBefore + 1;
                            } else {
                                if (lenBefore == 0) {
                                    index = lenAfter - 1;
                                } else if (lenBefore == 1) {
                                    index = lenAfter + 1;
                                } else {
                                    index = lenBefore - 1;
                                }
                            }
                        }

                        //Log.d(TAG, String.format("direction key: after: lenBefore=%s, lenAfter=%s, rtlLenBefore=%s, rtlLenAfter=%s", lenBefore, lenAfter, rtlLenBefore, rtlLenAfter));
                        Log.d(TAG, String.format("direction key: after: lenBefore=%s, lenAfter=%s, isRtlAfter=%s", lenBefore, lenAfter, isRtlAfter));
                    }

                    Log.d(TAG, "direction key: index: " + index);

                    connection.setSelection(index, index);
                    updateSuggestions = true;
                    break;
                case InputListener.ENTRY_TYPE_DISMISS:
                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }

                    connection.performEditorAction(EditorInfo.IME_ACTION_NONE);
                    updateSuggestions = false;
                    break;
                case InputListener.ENTRY_TYPE_VOICE_DISMISS:
                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }

                    connection.performEditorAction(EditorInfo.IME_ACTION_GO);
                    updateSuggestions = false;
                    break;
                default:
                    output = koreanAutomata.finish();
                    if (output.getCommitted() != null) {
                        connection.commitText(output.getCommitted(), 1);
                    }
                    updateSuggestions = true;
            }

            if (mKeyboardController.areSuggestionsEnabled() && updateSuggestions) {
                mKeyboardController.updateSuggestions(mSuggestionsFactory.getSuggestions());
            }
        }
    }

    @Override
    public View onCreateInputView() {
        mInputView = mKeyboardController.getView();
        mInputView.requestFocus();

        return mInputView;
    }

    @Override
    public void onDisplayCompletions(CompletionInfo[] infos) {
        if (mKeyboardController.areSuggestionsEnabled()) {
            mShouldClearSuggestions = false;
            mHandler.removeMessages(123);
            mSuggestionsFactory.onDisplayCompletions(infos);
            mKeyboardController.updateSuggestions(this.mSuggestionsFactory.getSuggestions());
        }

    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false; // don't change it (true shows edit dialog above kbd)
    }

    /**
     * At this point, decision whether to show kbd taking place<br/>
     * <a href="https://stackoverflow.com/questions/7449283/is-it-possible-to-have-both-physical-keyboard-and-soft-keyboard-active-at-the-sa">More info</a>
     *
     * @return whether to show kbd
     */
    @Override
    public boolean onEvaluateInputViewShown() {
        Log.d(TAG, "onEvaluateInputViewShown");
        return mForceShowKbd || super.onEvaluateInputViewShown();
    }

    // FireTV fix
    @Override
    public boolean onShowInputRequested(int flags, boolean configChange) {
        Log.d(TAG, "onShowInputRequested");
        return mForceShowKbd || super.onShowInputRequested(flags, configChange);
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        sendBroadcast(new Intent(IME_CLOSE));
        mSuggestionsFactory.clearSuggestions();

        // NOTE: Trying to fix kbd without UI bug (telegram)
        reInitKeyboard();
    }

    @SuppressLint("NewApi")
    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return isInputViewShown() &&
                (event.getSource() & InputDevice.SOURCE_TOUCH_NAVIGATION) == InputDevice.SOURCE_TOUCH_NAVIGATION &&
                mKeyboardController.onGenericMotionEvent(event) || super.onGenericMotionEvent(event);
    }

    public void onHideIme() {
        requestHideSelf(InputMethodService.BACK_DISPOSITION_DEFAULT);
    }

    @Override
    public void onInitializeInterface() {
        mKeyboardController = new LeanbackKeyboardController(this, mInputListener);
        mKeyboardController.setHideWhenPhysicalKeyboardUsed(!mForceShowKbd);
        mEnterSpaceBeforeCommitting = false;
        mSuggestionsFactory = new LeanbackSuggestionsFactory(this, MAX_SUGGESTIONS);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Hide keyboard on ESC key: https://github.com/yuliskov/SmartYouTubeTV/issues/142
        event = mapEscToBack(event);
        keyCode = mapEscToBack(keyCode);

        if (handlePhysicalKeyDown(keyCode, event)) {
            return true;
        }

        return isInputViewShown() && mKeyboardController.onKeyDown(keyCode, event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        // Hide keyboard on ESC key: https://github.com/yuliskov/SmartYouTubeTV/issues/142
        event = mapEscToBack(event);
        keyCode = mapEscToBack(keyCode);

        if (handlePhysicalKeyUp(keyCode, event)) {
            return true;
        }

        return isInputViewShown() && mKeyboardController.onKeyUp(keyCode, event) || super.onKeyUp(keyCode, event);
    }

    /**
     * Physical (hardware) keyboard support, e.g. Rii mini keyboard.
     * Shift+Space (or the language-switch key) toggles the layout, same as the
     * on-screen lang key. While the Korean layout is active, letter keys are
     * mapped to two-beolsik jamo and routed through handleTextEntry(), i.e.
     * through KoreanAutomata, exactly like on-screen Korean keys. Without
     * this, hardware keys bypass the IME and reach the app as English.
     * Returns true when the event was consumed here.
     */
    private boolean handlePhysicalKeyDown(int keyCode, KeyEvent event) {
        if (mKeyboardController == null || getCurrentInputConnection() == null) {
            return false;
        }
        int meta = event.getMetaState();
        if ((meta & (KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON | KeyEvent.META_META_ON)) != 0) {
            return false; // leave shortcuts to the app
        }

        if (keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH
                || (keyCode == KeyEvent.KEYCODE_SPACE && event.isShiftPressed())) {
            if (event.getRepeatCount() == 0) {
                finishComposing();
                mKeyboardController.switchToNextKeyboard();
            }
            mPhysicalToggleKeyDown = true;
            return true;
        }

        if (!mKeyboardController.isKoreanKeyboardActive()) {
            return false;
        }

        EditorInfo info = getCurrentInputEditorInfo();
        if (info != null) {
            int inputClass = info.inputType & InputType.TYPE_MASK_CLASS;
            if (inputClass == InputType.TYPE_CLASS_NUMBER
                    || inputClass == InputType.TYPE_CLASS_PHONE
                    || inputClass == InputType.TYPE_CLASS_DATETIME) {
                return false;
            }
        }

        String jamo = physicalKeyToJamo(keyCode, event.isShiftPressed());
        if (jamo != null) {
            handleTextEntry(InputListener.ENTRY_TYPE_STRING, keyCode, jamo);
            return true;
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL:
                if (koreanAutomata.isComposing()) {
                    handleTextEntry(InputListener.ENTRY_TYPE_BACKSPACE, keyCode, null);
                    return true;
                }
                return false; // not composing: let the app delete a character
            case KeyEvent.KEYCODE_SPACE:
                // Route through the automata so composing text is committed first.
                handleTextEntry(InputListener.ENTRY_TYPE_STRING, keyCode, " ");
                return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (koreanAutomata.isComposing()) {
                    // First Enter only confirms the composition, like other Korean IMEs.
                    finishComposing();
                    mPhysicalEnterConsumed = true;
                    return true;
                }
                return false;
            default:
                break;
        }

        // Digits/punctuation while composing: commit the syllable first, then the char.
        if (koreanAutomata.isComposing() && event.isPrintingKey()) {
            int unicode = event.getUnicodeChar(meta);
            if (unicode != 0) {
                handleTextEntry(InputListener.ENTRY_TYPE_STRING, keyCode,
                        String.valueOf((char) unicode));
                return true;
            }
        }
        return false;
    }

    private boolean handlePhysicalKeyUp(int keyCode, KeyEvent event) {
        if (mPhysicalToggleKeyDown
                && (keyCode == KeyEvent.KEYCODE_SPACE
                        || keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH)) {
            mPhysicalToggleKeyDown = false;
            return true;
        }
        if (mPhysicalEnterConsumed
                && (keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            mPhysicalEnterConsumed = false;
            return true;
        }
        // Swallow key-ups matching letter/space/backspace downs consumed above.
        if (mKeyboardController != null && mKeyboardController.isKoreanKeyboardActive()
                && (physicalKeyToJamo(keyCode, false) != null
                        || keyCode == KeyEvent.KEYCODE_SPACE
                        || keyCode == KeyEvent.KEYCODE_DEL)) {
            return true;
        }
        return false;
    }

    private void finishComposing() {
        InputConnection connection = getCurrentInputConnection();
        KoreanAutomata.Output output = koreanAutomata.finish();
        if (connection != null && output.getCommitted() != null) {
            connection.commitText(output.getCommitted(), 1);
        }
    }

    /** Two-beolsik mapping of a physical letter key to jamo, or null if not A-Z. */
    private static String physicalKeyToJamo(int keyCode, boolean shifted) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_Q: return shifted ? "\u3143" : "\u3142"; // ㅃ ㅂ
            case KeyEvent.KEYCODE_W: return shifted ? "\u3149" : "\u3148"; // ㅉ ㅈ
            case KeyEvent.KEYCODE_E: return shifted ? "\u3138" : "\u3137";
            case KeyEvent.KEYCODE_R: return shifted ? "\u3132" : "\u3131";
            case KeyEvent.KEYCODE_T: return shifted ? "\u3146" : "\u3145";
            case KeyEvent.KEYCODE_Y: return "\u315b";
            case KeyEvent.KEYCODE_U: return "\u3155";
            case KeyEvent.KEYCODE_I: return "\u3151";
            case KeyEvent.KEYCODE_O: return shifted ? "\u3152" : "\u3150";
            case KeyEvent.KEYCODE_P: return shifted ? "\u3156" : "\u3154";
            case KeyEvent.KEYCODE_A: return "\u3141";
            case KeyEvent.KEYCODE_S: return "\u3134";
            case KeyEvent.KEYCODE_D: return "\u3147";
            case KeyEvent.KEYCODE_F: return "\u3139";
            case KeyEvent.KEYCODE_G: return "\u314e";
            case KeyEvent.KEYCODE_H: return "\u3157";
            case KeyEvent.KEYCODE_J: return "\u3153";
            case KeyEvent.KEYCODE_K: return "\u314f";
            case KeyEvent.KEYCODE_L: return "\u3163";
            case KeyEvent.KEYCODE_Z: return "\u314b";
            case KeyEvent.KEYCODE_X: return "\u314c";
            case KeyEvent.KEYCODE_C: return "\u314a";
            case KeyEvent.KEYCODE_V: return "\u314d";
            case KeyEvent.KEYCODE_B: return "\u3160";
            case KeyEvent.KEYCODE_N: return "\u315c";
            case KeyEvent.KEYCODE_M: return "\u3161";
            default: return null;
        }
    }

    private KeyEvent mapEscToBack(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
            // pay attention, you must pass the same action
            event = new KeyEvent(event.getAction(), KeyEvent.KEYCODE_BACK);
        }
        return event;
    }

    private int mapEscToBack(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            keyCode = KeyEvent.KEYCODE_BACK;
        }
        return keyCode;
    }

    @Override
    public int onStartCommand(final Intent intent, final int flags, final int startId) {
        if (intent != null) {
            Log.d(TAG, "onStartCommand: " + intent.toUri(0));

            if (intent.getBooleanExtra(COMMAND_RESTART, false)) {
                Log.d(TAG, "onStartCommand: trying to restart service");

                reInitKeyboard();

                return Service.START_REDELIVER_INTENT;
            }
        }

        return super.onStartCommand(intent, flags, startId);
    }

    @Override
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        mEnterSpaceBeforeCommitting = false;
        mSuggestionsFactory.onStartInput(info);
        mKeyboardController.onStartInput(info);
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);

        mKeyboardController.onStartInputView();
        sendBroadcast(new Intent(IME_OPEN));
        if (mKeyboardController.areSuggestionsEnabled()) {
            mSuggestionsFactory.createSuggestions();
            mKeyboardController.updateSuggestions(mSuggestionsFactory.getSuggestions());

            // NOTE: FileManager+ rename item fix: https://t.me/LeanKeyKeyboard/931
            // NOTE: Code below deletes text that has selection.
            //InputConnection connection = getCurrentInputConnection();
            //if (connection != null) {
            //    String text = LeanbackUtils.getEditorText(connection);
            //    connection.deleteSurroundingText(LeanbackUtils.getCharLengthBeforeCursor(connection), LeanbackUtils.getCharLengthAfterCursor(connection));
            //    connection.commitText(text, 1);
            //}
        }
    }

    private void reInitKeyboard() {
        initSettings();

        if (mKeyboardController != null) {
            mKeyboardController.initKeyboards();
        }
    }
}
