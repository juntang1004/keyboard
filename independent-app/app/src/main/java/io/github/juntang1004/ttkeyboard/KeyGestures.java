package io.github.juntang1004.ttkeyboard;

import android.inputmethodservice.InputMethodService;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/**
 * Editor side of DOROK 4.3.1 Ext.attachKey gestures. TouchPointers sends these commands through
 * KeyboardPanel.gestureCommand; KeyboardService clears corrections and calls {@link #apply}.
 *
 * <ul>
 * <li>{@code @cursorstart}: drag became active; Ext calls finishComposing().</li>
 * <li>{@code @cursorleft/right}: Ext.cursorStep(DPAD_LEFT/RIGHT) calls Ext.arrow().</li>
 * <li>{@code @cursorup/down}: Ext.arrow() leaves vertical moves to the editor (sendArrowKey).</li>
 * <li>{@code @deleterepeat}: Ext repeat stage &lt; 3: finishComposing() then one backspace, without
 *     the correction undo done by the first tap.</li>
 * <li>{@code @deleteword}: stage 3..5: delete the selection or FastDelete.precedingWordLength.</li>
 * <li>{@code @deleteall}: stage 6: select all and delete.</li>
 * </ul>
 * Private fields (EditorPolicy.privateField) never have their text read here: the word stage
 * falls back to one backspace per repeat in those fields.
 */
final class KeyGestures {
    static final String CURSOR_START = "@cursorstart";
    static final String CURSOR_LEFT = "@cursorleft";
    static final String CURSOR_RIGHT = "@cursorright";
    static final String CURSOR_UP = "@cursorup";
    static final String CURSOR_DOWN = "@cursordown";
    static final String SELECT_START = "@selectstart";
    static final String SELECT_LEFT = "@selectleft";
    static final String SELECT_RIGHT = "@selectright";
    static final String SELECT_UP = "@selectup";
    static final String SELECT_DOWN = "@selectdown";
    static final String SELECT_FINISH = "@selectfinish";
    static final String SELECT_CANCEL = "@selectcancel";
    static final String DELETE_REPEAT = "@deleterepeat";
    static final String DELETE_WORD = "@deleteword";
    static final String DELETE_ALL = "@deleteall";

    static boolean handles(String key) {
        if (key == null) return false;
        switch (key) {
            case CURSOR_START: case CURSOR_LEFT: case CURSOR_RIGHT: case CURSOR_UP: case CURSOR_DOWN:
            case SELECT_START: case SELECT_LEFT: case SELECT_RIGHT: case SELECT_UP: case SELECT_DOWN:
            case DELETE_REPEAT: case DELETE_WORD: case DELETE_ALL:
                return true;
            default:
                return false;
        }
    }

    static void apply(InputMethodService service, EditorAdapter adapter, String key) {
        switch (key) {
            case CURSOR_START:
            case SELECT_START:
                adapter.flush();
                return;
            case SELECT_LEFT:
            case SELECT_RIGHT:
            case SELECT_UP:
            case SELECT_DOWN: {
                int code = switch (key) {
                    case SELECT_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT;
                    case SELECT_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT;
                    case SELECT_UP -> KeyEvent.KEYCODE_DPAD_UP;
                    default -> KeyEvent.KEYCODE_DPAD_DOWN;
                };
                ToolCursor.arrow(service.getCurrentInputConnection(), code, true);
                return;
            }
            case CURSOR_LEFT:
            case CURSOR_RIGHT: {
                int code = CURSOR_LEFT.equals(key) ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
                adapter.finishInput();
                EditorInfo info = service.getCurrentInputEditorInfo();
                if (info == null || !EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions)) {
                    service.sendDownUpKeyEvents(code);
                } else {
                    ToolCursor.arrow(service.getCurrentInputConnection(), code, false);
                }
                return;
            }
            case CURSOR_UP:
            case CURSOR_DOWN:
                adapter.finishInput(); // flush, caret unknown until the editor reports it
                if (service.getCurrentInputConnection() != null)
                    service.sendDownUpKeyEvents(CURSOR_UP.equals(key) ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
                return;
            case DELETE_REPEAT:
                adapter.flush(); // long press removes a whole composed syllable
                adapter.onKey("@backspace");
                return;
            case DELETE_WORD:
            case DELETE_ALL: {
                InputConnection ic = service.getCurrentInputConnection();
                if (ic == null) return;
                EditorInfo info = service.getCurrentInputEditorInfo();
                boolean privateField = info == null || EditorPolicy.privateField(info.inputType, info.imeOptions);
                if (DELETE_WORD.equals(key) && privateField) {
                    adapter.flush();
                    adapter.onKey("@backspace");
                    return;
                }
                adapter.finishInput();
                if (DELETE_ALL.equals(key)) deleteAll(ic);
                else deleteWord(ic);
                return;
            }
            default:
        }
    }

    /** Ext repeat[0], stage 6. */
    static void deleteAll(InputConnection ic) {
        if (ic.performContextMenuAction(android.R.id.selectAll)) ic.commitText("", 1);
    }

    /** Ext repeat[0], stages 3..5. */
    static void deleteWord(InputConnection ic) {
        CharSequence selected = ic.getSelectedText(0);
        if (selected != null && selected.length() > 0) ic.commitText("", 1);
        else {
            CharSequence before = ic.getTextBeforeCursor(4096, 0);
            int n = FastDelete.precedingWordLength(before);
            if (n > 0) ic.deleteSurroundingText(n, 0);
        }
    }

    private KeyGestures() {}
}
