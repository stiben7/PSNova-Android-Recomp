package dev.vitanative.library;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.view.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * "Swap A and B in menus", a setting from the game's settings menu. The right button then chooses and the bottom one goes
 * back on the app's own screens, as in the game. The game's own input never comes through here.
 */
public final class MenuButtons {
    private static final String KEY = "menu_swap_ab";

    private MenuButtons() {}

    public static boolean swapped(Context context) {
        Path files = context.getFilesDir().toPath();
        String own = value(files.resolve("games").resolve(HostedBuild.TITLE).resolve("settings.ini"));
        if (own == null) own = value(files.resolve("settings.ini"));
        return own != null && !own.equals("0");
    }

    private static String value(Path file) {
        try {
            for (String line : Files.readAllLines(file)) {
                int equals = line.indexOf('=');
                if (equals > 0 && line.substring(0, equals).trim().equals(KEY)) return line.substring(equals + 1).trim();
            }
        } catch (IOException | RuntimeException none) {
            return null;
        }
        return null;
    }

    /** The key a swapped A or B stands for, or null for every other key. */
    public static KeyEvent map(KeyEvent event) {
        int code = event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B ? KeyEvent.KEYCODE_DPAD_CENTER
                : event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_A ? KeyEvent.KEYCODE_BACK : 0;
        return code == 0 ? null : new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(), code,
                event.getRepeatCount(), event.getMetaState(), event.getDeviceId(), event.getScanCode(),
                event.getFlags(), event.getSource());
    }

    public static AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        follow(dialog);
        dialog.show();
        return dialog;
    }

    public static void follow(Dialog dialog) {
        if (!swapped(dialog.getContext())) return;
        dialog.setOnKeyListener((shown, code, event) -> {
            KeyEvent other = map(event);
            return other != null && dialog.dispatchKeyEvent(other);
        });
    }
}
