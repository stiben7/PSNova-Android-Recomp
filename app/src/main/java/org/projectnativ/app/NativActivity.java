/* The game's screen: SDL's own activity (window, input, sound, libraries), plus the game's start read from the launch.txt
 * that was made when the game was set up on this device:
 *   arg <value>          one argument of the game's main (its image, entry, import budget)
 *   env <NAME>=<value>   one setting of its environment
 * "$FILES" in a value is the folder with the game's images, "$DATA" the game's data folder (files, saves, settings, logs). */
package org.projectnativ.app;

import android.content.Intent;
import android.os.Bundle;
import android.system.Os;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import dev.vitanative.library.HostedBuild;
import dev.vitanative.library.HostedSaves;

import org.libsdl.app.SDLActivity;

public class NativActivity extends SDLActivity {
    private static final String TAG = "Nativ";
    private final ArrayList<String> args = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        try { prepare(); } catch (Exception e) { Log.e(TAG, "the game's start could not be prepared", e); }
        prepareDriver();
        super.onCreate(state);
    }

    private void prepareDriver() {
        String id = getIntent().getStringExtra(DriverStore.EXTRA_DRIVER);
        if (id == null) {
            Log.i(TAG, "Using the system Vulkan driver");
            return;
        }
        DriverStore.Driver driver = new DriverStore(this).find(id);
        try {
            if (driver != null) {
                String hooks = getApplicationInfo().nativeLibraryDir + File.separator;
                System.loadLibrary("nativ_vulkan");
                if (DriverStore.activate(hooks, driver.directory.getAbsolutePath() + File.separator,
                                         driver.library, driver.family)) {
                    Os.setenv("SDL_VULKAN_LIBRARY", hooks + DriverStore.LOADER, true);
                    Os.setenv("NATIV_CUSTOM_VULKAN", "1", true);
                    return;
                }
            }
        } catch (Exception | LinkageError e) {
            Log.w(TAG, "Could not start the selected Vulkan driver", e);
        }
        Log.w(TAG, "Custom Vulkan driver unavailable. Using the system Vulkan driver.");
        Toast.makeText(this, "Custom GPU driver unavailable. Using the system driver.", Toast.LENGTH_LONG).show();
    }

    /** SDL's older way of hiding the system bars can leave the status bar over the game, so hide them here too. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        var bars = focused ? getWindow().getDecorView().getWindowInsetsController() : null;
        if (bars == null) return;
        bars.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(android.view.WindowInsets.Type.systemBars());
    }

    private java.nio.channels.FileChannel saveSession;

    @Override
    public void loadLibraries() {
        try {
            saveSession = new HostedSaves(getFilesDir(), HostedBuild.TITLE).openSession();
        } catch (java.io.IOException error) {
            throw new IllegalStateException(error.getMessage(), error);
        }
        super.loadLibraries();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (saveSession != null) {
            try { saveSession.close(); }
            catch (java.io.IOException error) { Log.w(TAG, "Could not close the save session", error); }
        }
        // Vulkan loader and driver globals are scoped to :game. Restart that process for the next Play.
        if (isFinishing()) android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override
    protected String[] getArguments() { return args.toArray(new String[0]); }

    private static String read(InputStream in) throws Exception {
        StringBuilder s = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) s.append(l).append('\n');
        }
        return s.toString();
    }

    private void prepare() throws Exception {
        if (!HostedBuild.ready(this)) throw new Exception("the game is not set up");
        File data = new File(getFilesDir(), "games/" + HostedBuild.TITLE);
        File images = new File(data, "modules");
        Os.setenv("NATIV_DATA", data.getAbsolutePath(), true);
        Os.setenv("VITANATIVE_GAME_MODULE", new File(images, HostedBuild.MODULE).getAbsolutePath(), true);
        Os.setenv("RECOMP_GAME_NAME", HostedBuild.NAME, true);
        Os.setenv("PSNOVA_APP_VERSION", getPackageManager().getPackageInfo(getPackageName(), 0).versionName, true);
        setTitle(HostedBuild.NAME);
        readLaunch(new java.io.FileInputStream(new File(images, "launch.txt")), images, data);
    }

    private void readLaunch(InputStream launch, File imageDir, File data) throws Exception {
        for (String l : read(launch).split("\n")) {
            String v = l.length() > 4 ? l.substring(4).replace("$FILES", imageDir.getAbsolutePath()).replace("$DATA", data.getAbsolutePath()) : "";
            if (l.startsWith("arg ")) args.add(v);
            else if (l.startsWith("env ") && v.indexOf('=') > 0) Os.setenv(v.substring(0, v.indexOf('=')), v.substring(v.indexOf('=') + 1), true);
        }
        Log.i(TAG, "data folder " + data + ", " + args.size() + " arguments");
    }

    private int vitaEdge;
    private float vitaEdgeX, vitaEdgeY;
    private boolean vitaPanel, vitaSwipeConsumed;
    private boolean vitaQuickStateAvailable = true;
    private native boolean vitaQuickSettingsOpen();

    private boolean vitaQuickOpen() {
        if (!vitaQuickStateAvailable) return false;
        try { return vitaQuickSettingsOpen(); }
        catch (UnsatisfiedLinkError olderBuild) { vitaQuickStateAvailable = false; return false; }
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        int action = event.getActionMasked();
        float edge = 24 * getResources().getDisplayMetrics().density;
        if (action == android.view.MotionEvent.ACTION_DOWN) {
            vitaSwipeConsumed = false;
            vitaEdgeX = event.getX();
            vitaEdgeY = event.getY();
            int width = getWindow().getDecorView().getWidth();
            vitaEdge = vitaQuickOpen() ? 0 : vitaEdgeX < edge ? 1 : vitaEdgeX > width - edge ? -1 : 0;
        }
        if (vitaSwipeConsumed) return true;
        if (action == android.view.MotionEvent.ACTION_POINTER_DOWN) vitaEdge = 0;
        if (vitaEdge != 0 && action == android.view.MotionEvent.ACTION_MOVE
                && (event.getX() - vitaEdgeX) * vitaEdge > edge * 3
                && Math.abs(event.getY() - vitaEdgeY) < edge * 3) {
            int side = vitaEdge;
            vitaEdge = 0;
            vitaSwipeConsumed = true;
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(event);
            cancel.setAction(android.view.MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            if (side > 0) showVitaPanel();
            else vitaKey(android.view.KeyEvent.KEYCODE_F10);
            return true;
        }
        if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) vitaEdge = 0;
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        int code = event.getKeyCode();
        if (code == android.view.KeyEvent.KEYCODE_BACK || code == android.view.KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                boolean held = event.getEventTime() - event.getDownTime() >= 500;
                if (held || vitaQuickOpen()) vitaKey(android.view.KeyEvent.KEYCODE_F10);
                else showVitaPanel();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void vitaKey(int key) {
        super.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key));
        super.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, key));
    }

    private void showVitaPanel() {
        if (vitaPanel || isFinishing()) return;
        vitaPanel = true;
        android.app.Dialog panel = new android.app.Dialog(this);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(18 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(0xFF10254A);
        surface.setCornerRadius(pad);
        box.setBackground(surface);
        android.widget.TextView title = new android.widget.TextView(this);
        title.setText("Phantasy Star Nova");
        title.setTextColor(0xFFE8F6FF);
        title.setTextSize(22);
        title.setAccessibilityHeading(true);
        box.addView(title);
        String[] labels = {"Resume", "Settings", "Show or hide fps", "Load or import a save", "Export the game log", "Close game"};
        android.widget.Button resume = null;
        for (int i = 0; i < labels.length; i++) {
            final int action = i;
            android.widget.Button button = new android.widget.Button(this);
            button.setText(labels[i]);
            button.setAllCaps(false);
            button.setTextColor(0xFFE8F6FF);
            button.setTextSize(17);
            button.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            button.setPadding(pad, 0, pad, 0);
            if (i == 0) resume = button;
            android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
            for (int state = 0; state < 3; state++) {
                android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
                shape.setCornerRadius(pad / 2f);
                shape.setColor(state == 2 ? 0xFF142C56
                        : 0xFF23548D);
                if (state == 0) shape.setStroke(2, 0xFF87E0FF);
                background.addState(state == 0 ? new int[]{android.R.attr.state_focused}
                        : state == 1 ? new int[]{android.R.attr.state_pressed} : new int[0], shape);
            }
            button.setBackground(background);
            box.addView(button, new android.widget.LinearLayout.LayoutParams(-1, Math.round(48 * getResources().getDisplayMetrics().density)));
            android.widget.LinearLayout.LayoutParams slot = (android.widget.LinearLayout.LayoutParams) button.getLayoutParams();
            slot.topMargin = pad / 2;
            button.setLayoutParams(slot);
            button.setOnClickListener(view -> {
                panel.dismiss();
                if (action == 1) vitaKey(android.view.KeyEvent.KEYCODE_F10);
                else if (action == 2) vitaKey(android.view.KeyEvent.KEYCODE_F1);
                else if (action == 3) askForSaves();
                else if (action == 4) exportSessionLogs();
                else if (action == 5) closeGame("Close the game?",
                        "Save in the game first. Progress since your last save is lost.", "Close game", false);
            });
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        panel.setContentView(scroll);
        panel.setOnDismissListener(dialog -> vitaPanel = false);
        boolean swap = dev.vitanative.library.MenuButtons.swapped(this);
        int choose = swap ? android.view.KeyEvent.KEYCODE_BUTTON_B : android.view.KeyEvent.KEYCODE_BUTTON_A;
        int leave = swap ? android.view.KeyEvent.KEYCODE_BUTTON_A : android.view.KeyEvent.KEYCODE_BUTTON_B;
        panel.setOnKeyListener((dialog, key, event) -> {
            if (key == leave || key == android.view.KeyEvent.KEYCODE_BUTTON_MODE) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) panel.dismiss();
                return true;
            }
            android.view.View focus = panel.getCurrentFocus();
            if (key == choose && focus instanceof android.widget.Button) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) focus.performClick();
                return true;
            }
            return false;
        });
        android.view.Window window = panel.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(android.view.Gravity.LEFT | android.view.Gravity.CENTER_VERTICAL);
            window.setDimAmount(0.22f);
        }
        panel.show();
        if (window != null) window.setLayout(Math.min(pad * 17, getWindow().getDecorView().getWidth() - pad),
                getWindow().getDecorView().getHeight() - pad * 2);
        if (resume != null) resume.requestFocus();
    }

    private static final int OPEN_SAVES = 0x8001; // sent by the settings menu (runtime/ui/psnova_pages.inc)

    @Override protected boolean onUnhandledMessage(int command, Object param) {
        if (command != OPEN_SAVES) return super.onUnhandledMessage(command, param);
        askForSaves();
        return true;
    }

    private void askForSaves() {
        closeGame("Load or import a save?", "The game has to close first. Progress since your last save is lost.",
                "Continue", true);
    }

    private void closeGame(String title, String text, String yes, boolean openSaves) {
        dev.vitanative.library.MenuButtons.show(new android.app.AlertDialog.Builder(this).setTitle(title).setMessage(text).setNegativeButton("Cancel", null)
                .setPositiveButton(yes, (dialog, which) -> {
                    if (openSaves) startActivity(new Intent(this, dev.vitanative.library.HomeActivity.class)
                            .putExtra("saves", true)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    finish();
                }));
    }

    private static final int EXPORT_SESSION_LOGS = 201;

    private void exportSessionLogs() {
        File data = new File(getFilesDir(), "games/" + HostedBuild.TITLE);
        if (!DiagnosticsExport.hasLogs(data)) {
            Toast.makeText(this, "There is no game log yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "psnova-game-log.zip");
        try {
            startActivityForResult(picker, EXPORT_SESSION_LOGS);
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Android's file picker is unavailable.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request != EXPORT_SESSION_LOGS || result != RESULT_OK || intent == null || intent.getData() == null) return;
        File data = new File(getFilesDir(), "games/" + HostedBuild.TITLE);
        new Thread(() -> {
            String message;
            try {
                DiagnosticsExport.save(getApplicationContext(), data, intent.getData(), false);
                message = "Game log saved.";
            } catch (Exception error) {
                Log.w(TAG, "Could not export session logs", error);
                message = "The game log could not be saved.";
            }
            final String status = message;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) Toast.makeText(this, status, Toast.LENGTH_LONG).show();
            });
        }, "psnova-log-export").start();
    }
}
