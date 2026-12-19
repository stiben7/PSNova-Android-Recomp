/* The Activity of a game exported by vitarecomp export-apk (pipeline/apk.py): SDL's own (SDLActivity: the window, input,
 * sound, the libraries SDL3 and main), plus the game's start as `vitarecomp run` gives it -- read from the APK's
 * assets/nativ/launch.txt:
 *   arg <value>          one argument of the game's main (its image, entry, import budget)
 *   env <NAME>=<value>   one setting of its environment
 * "$FILES" in a value is where the game's images are (the app's own files folder: assets/nativ/ copied there once per
 * APK), "$DATA" its data folder (the app's external files folder, Android/data/<package>/files: fs/app0 pushed there,
 * its saves, settings and logs). NATIV_DATA names the data folder for the game (runtime/core/main.c changes into it). */
package org.projectnativ.app;

import android.content.res.AssetManager;
import android.os.Bundle;
import android.system.Os;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import org.libsdl.app.SDLActivity;

public class NativActivity extends SDLActivity {
    private static final String TAG = "Nativ";
    private final ArrayList<String> args = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        try { prepare(); } catch (Exception e) { Log.e(TAG, "the game's start could not be prepared", e); }
        try { applyVitaNativeGraphics(); } catch (Exception e) {
            Log.w(TAG, "Could not apply Vita Native graphics", e);
        }
        try { applyVitaNativeOptions(); } catch (Exception e) { Log.w(TAG, "Vita Native options unavailable", e); }
        prepareDriver();
        super.onCreate(state);
    }

    private void applyVitaNativeGraphics() throws android.system.ErrnoException {
        Bundle options = getIntent().getBundleExtra("dev.vitanative.graphics.v1");
        if (options == null) return;
        applyChoice(options, "touch_controls", "RECOMP_OSB", "auto", "on", "off");
        applyChoice(options, "render_scale", "RECOMP_RENDER_SCALE", "1", "2", "3", "4", "5", "6");
        applyChoice(options, "post_aa", "RECOMP_POST_AA", "0", "1");
        applyChoice(options, "sharpen", "RECOMP_SHARPEN", "0", "0.35", "0.75");
        applyChoice(options, "fps_overlay", "RECOMP_OSD", "0", "1", "2");
    }

    private void applyChoice(Bundle options, String key, String variable, String... values)
            throws android.system.ErrnoException {
        int choice = options.getInt(key, 0);
        if (choice < 1 || choice > values.length) return;
        String value = values[choice - 1];
        Os.setenv(variable, value, true);
        Log.i(TAG, "Vita Native graphics: " + key + "=" + value);
    }











    private void applyVitaNativeOptions() throws Exception {
        Bundle launch = getIntent().getBundleExtra("dev.vitanative.graphics.v1");
        if (launch == null) return;
        String supplied = launch.getString("runtime_settings", "{}");
        if (supplied.length() > 32768) throw new IllegalArgumentException("Settings too large");
        org.json.JSONObject choices = new org.json.JSONObject(supplied);
        org.json.JSONArray definitions;
        org.json.JSONObject shared;
        try (InputStream input = getAssets().open("nativ/runtime-options.json")) {
            org.json.JSONObject schema = new org.json.JSONObject(read(input));
            definitions = schema.getJSONArray("options");
            shared = schema.getJSONObject("choices");
        }
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < definitions.length(); i++) {
            org.json.JSONObject option = definitions.getJSONObject(i);
            String key = option.getString("key");
            if (!choices.has(key)) continue;
            String value = choices.getString(key);
            boolean valid = false;
            org.json.JSONArray values = option.optJSONArray("values");
            if (option.has("choices")) values = shared.getJSONObject(option.getString("choices")).getJSONArray("values");
            if (values != null) {
                for (int j = 0; j < values.length(); j++) if (value.equals(values.getString(j))) valid = true;
            } else {
                double number = Double.parseDouble(value);
                valid = Double.isFinite(number) && number >= option.getDouble("min") && number <= option.getDouble("max");
                if (option.optDouble("step") == 1 && number != Math.rint(number)) valid = false;
                if (valid && option.optDouble("step") == 1) value = Long.toString(Math.round(number));
            }
            if (!valid) continue;
            String feature = option.optString("requires");
            if (!feature.isEmpty()) {
                String capabilities = getPackageManager().getActivityInfo(
                        new android.content.ComponentName(this, SetupActivity.class),
                        android.content.pm.PackageManager.GET_META_DATA).metaData.getString("dev.vitanative.features", "");
                if (!java.util.Arrays.asList(capabilities.split(",")).contains(feature)) continue;
            }
            String environment = option.optString("environment");
            if (!environment.isEmpty()) Os.unsetenv(environment);
            lines.append(key).append('=').append(value).append('\n');
            Log.i(TAG, "Vita Native option: " + key + "=" + value);
        }
        Os.setenv("VITA_NATIVE_SETTINGS", lines.toString(), true);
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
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
        AssetManager am = getAssets();
        File files = new File(getFilesDir(), "nativ");
        File ext = getExternalFilesDir(null);
        File data = ext != null ? ext : getFilesDir();
        new File(data, "fs").mkdirs();
        // the images once per APK: assets/nativ/stamp.txt names its build
        String stamp = read(am.open("nativ/stamp.txt"));
        File have = new File(files, "stamp.txt");
        if (!have.isFile() || !read(new java.io.FileInputStream(have)).equals(stamp)) {
            files.mkdirs();
            byte[] buf = new byte[1 << 20];
            for (String n : am.list("nativ")) {
                if (n.equals("stamp.txt")) continue;
                try (InputStream in = am.open("nativ/" + n); OutputStream out = new FileOutputStream(new File(files, n + ".part"))) {
                    for (int k; (k = in.read(buf)) > 0; ) out.write(buf, 0, k);
                }
                if (!new File(files, n + ".part").renameTo(new File(files, n))) throw new Exception("can't place " + n);
            }
            try (OutputStream out = new FileOutputStream(have)) { out.write(stamp.getBytes(StandardCharsets.UTF_8)); }
            Log.i(TAG, "the game's images copied to " + files);
        }
        Os.setenv("NATIV_DATA", data.getAbsolutePath(), true);
        for (String l : read(am.open("nativ/launch.txt")).split("\n")) {
            String v = l.length() > 4 ? l.substring(4).replace("$FILES", files.getAbsolutePath()).replace("$DATA", data.getAbsolutePath()) : "";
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
        surface.setColor(android.graphics.Color.rgb(18, 38, 43));
        surface.setCornerRadius(pad);
        box.setBackground(surface);
        android.widget.TextView title = new android.widget.TextView(this);
        title.setText("Game session");
        title.setTextColor(android.graphics.Color.WHITE);
        title.setTextSize(22);
        title.setAccessibilityHeading(true);
        box.addView(title);
        String game = android.system.Os.getenv("RECOMP_GAME_NAME");
        if (game == null || game.trim().isEmpty()) game = android.system.Os.getenv("RECOMP_TITLE");
        if (game != null && !game.trim().isEmpty()) {
            android.widget.TextView subtitle = new android.widget.TextView(this);
            subtitle.setText(game);
            subtitle.setTextColor(android.graphics.Color.rgb(179, 194, 196));
            subtitle.setTextSize(14);
            subtitle.setPadding(0, pad / 4, 0, pad / 2);
            box.addView(subtitle);
        }
        String[] labels = {"Resume game", "Quick settings", "Toggle FPS overlay", "Capture frame", "Exit to library"};
        android.widget.Button resume = null;
        for (int i = 0; i < labels.length; i++) {
            final int action = i;
            android.widget.Button button = new android.widget.Button(this);
            button.setText(labels[i]);
            button.setAllCaps(false);
            button.setTextColor(android.graphics.Color.rgb(239, 242, 240));
            button.setTextSize(17);
            button.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
            button.setPadding(pad, 0, pad, 0);
            if (i == 0) resume = button;
            android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
            for (int state = 0; state < 3; state++) {
                android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
                shape.setCornerRadius(pad / 2f);
                shape.setColor(state == 2 ? android.graphics.Color.rgb(27, 48, 51)
                        : android.graphics.Color.rgb(44, 103, 91));
                if (state == 0) shape.setStroke(2, android.graphics.Color.rgb(122, 193, 171));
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
                else if (action == 3) vitaKey(android.view.KeyEvent.KEYCODE_F12);
                else if (action == 4) new android.app.AlertDialog.Builder(this)
                        .setTitle("Exit to library?")
                        .setMessage("Save your progress in the game before exiting.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Exit", (dialog, which) -> {
                            android.content.Intent library = getPackageManager()
                                    .getLaunchIntentForPackage("dev.vitanative.library");
                            if (library != null) startActivity(library);
                            finish();
                        }).show();
            });
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        panel.setContentView(scroll);
        panel.setOnDismissListener(dialog -> vitaPanel = false);
        panel.setOnKeyListener((dialog, key, event) -> {
            if (key == android.view.KeyEvent.KEYCODE_BUTTON_B || key == android.view.KeyEvent.KEYCODE_BUTTON_MODE) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) panel.dismiss();
                return true;
            }
            android.view.View focus = panel.getCurrentFocus();
            if (key == android.view.KeyEvent.KEYCODE_BUTTON_A && focus instanceof android.widget.Button) {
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

}
