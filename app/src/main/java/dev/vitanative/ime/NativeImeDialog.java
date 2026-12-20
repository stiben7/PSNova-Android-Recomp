package dev.vitanative.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;

/**
 * The game's text entry (sceImeDialog) as an Android dialog with the system keyboard.
 * The runtime (runtime/ui/imedlg_ui.cpp) calls show/dismiss; the player's answer goes back through nativeAnswer.
 */
public final class NativeImeDialog {
    private static AlertDialog dialog;
    private static int shownSeq = -1;
    private static boolean answered;

    private NativeImeDialog() {}

    public static void show(final Activity activity, final int seq, final String title, final String text, final int maxChars) {
        activity.runOnUiThread(() -> {
            closeQuietly();
            shownSeq = seq;
            answered = false;

            final EditText field = new EditText(activity);
            field.setText(text);
            field.setSelection(field.length());
            field.setSingleLine(true);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            if (maxChars > 0) field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxChars)});

            FrameLayout box = new FrameLayout(activity);
            int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
            box.setPadding(pad, pad / 2, pad, 0);
            box.addView(field);

            final AlertDialog d = new AlertDialog.Builder(activity)
                    .setTitle(title == null || title.isEmpty() ? "Enter text" : title)
                    .setView(box)
                    .setPositiveButton(android.R.string.ok, (di, w) -> finish(seq, true, field.getText().toString()))
                    .setNegativeButton(android.R.string.cancel, (di, w) -> finish(seq, false, null))
                    .setOnCancelListener(di -> finish(seq, false, null))
                    .create();
            d.setCanceledOnTouchOutside(false);
            field.setOnEditorActionListener((v, actionId, event) -> {
                boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_DONE || enter) {
                    finish(seq, true, field.getText().toString());
                    d.dismiss();
                    return true;
                }
                return false;
            });
            if (d.getWindow() != null) {
                d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
            dev.vitanative.library.MenuButtons.follow(d);
            d.show();
            field.requestFocus();
            dialog = d;
        });
    }

    /** The game closed or aborted its dialog, or the runtime saw the answer: close it without answering again. */
    public static void dismiss(final Activity activity, final int seq) {
        activity.runOnUiThread(() -> {
            if (seq == shownSeq) closeQuietly();
        });
    }

    private static void closeQuietly() {
        answered = true;
        if (dialog != null) {
            AlertDialog d = dialog;
            dialog = null;
            if (d.isShowing()) d.dismiss();
        }
    }

    private static void finish(int seq, boolean ok, String text) {
        if (answered || seq != shownSeq) return;
        answered = true;
        dialog = null;
        nativeAnswer(seq, ok, ok ? text : null);
    }

    private static native void nativeAnswer(int seq, boolean ok, String text);
}
