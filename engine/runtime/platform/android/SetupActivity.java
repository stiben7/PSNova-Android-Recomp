/* The first screen of a game exported by vitarecomp export-apk (pipeline/apk.py): it puts the game's files (app0) into
 * the app's data folder (Android/data/<package>/files/fs/app0), then starts the game (NativActivity).
 * assets/nativ/data.txt says how they come:
 *   mode inside   the APK carries them (assets/nativ-data/app0.zip): unpacked on the first start, with a progress bar
 *   mode apart    a data file the player copied to the device beside the APK (<name>-data.zip): picked in Android's
 *                 file picker -- or opened with this app from a file manager -- and unpacked from there
 *   id <hex>      which files: a data file names its id in its first entry (nativ-data.txt); another game's is refused.
 *                 fs/app0.id records the id unpacked: a new APK with other files unpacks again
 * Files pushed by `vitarecomp export-apk --install` (adb) come with their app0.id: nothing to unpack. */
package org.projectnativ.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class SetupActivity extends Activity {
    private static final String TAG = "Nativ";
    private static final int PICK = 1;
    private static final int PICK_DRIVER = 2;
    private static final int SAVE_LOGS = 3;
    private static final int SAVE_CRASH_REPORT = 4;
    private final HashMap<String, String> info = new HashMap<>();
    private TextView text;
    private ProgressBar bar;
    private Button pick;
    private Button playButton;
    private Button settings;
    private DriverStore drivers;
    private Integer gpuFamily;
    private File fs;
    private volatile boolean busy;

    private static String read(InputStream in) throws Exception {
        StringBuilder s = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) s.append(l).append('\n');
        }
        return s.toString();
    }

    private static void parse(String s, HashMap<String, String> into) {
        for (String l : s.split("\n")) { int i = l.indexOf(' '); if (i > 0) into.put(l.substring(0, i), l.substring(i + 1).trim()); }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        File ext = getExternalFilesDir(null);
        fs = new File(ext != null ? ext : getFilesDir(), "fs");
        drivers = new DriverStore(this);
        try { parse(read(getAssets().open("nativ/data.txt")), info); } catch (Exception e) { Log.e(TAG, "no data.txt", e); }
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER);
        box.setPadding(padding, padding, padding, padding);
        text = new TextView(this); text.setTextColor(Color.rgb(230, 232, 238)); text.setTextSize(20); text.setGravity(Gravity.CENTER);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(1000);
        pick = new Button(this); pick.setText("Choose the game's data file");
        pick.setOnClickListener(v -> choose());
        playButton = new Button(this); playButton.setText("Play");
        playButton.setOnClickListener(v -> play());
        playButton.setVisibility(android.view.View.GONE);
        settings = new Button(this); settings.setText("Settings");
        settings.setOnClickListener(v -> showSettings());
        box.addView(text); box.addView(bar); box.addView(pick); box.addView(playButton); box.addView(settings);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(18, 20, 26));
        scroll.addView(box);
        setContentView(scroll);
        String title = getApplicationInfo().loadLabel(getPackageManager()).toString();
        if (installed()) {
            ready();
            vitaNativeStart();
        } else if ("inside".equals(info.get("mode"))) {
            pick.setVisibility(android.view.View.GONE);
            text.setText(title + "\n\nPreparing the game's files (only this once)...");
            unpack(null, parseLong(info.get("bytes")));
        } else {
            bar.setVisibility(android.view.View.GONE);
            text.setText(title + "\n\nThe game's files are not here yet. Copy " + info.get("file")
                    + " (made with this APK) to this device, then choose it here -- or open it with this app from your file manager.");
            Uri u = getIntent() != null && Intent.ACTION_VIEW.equals(getIntent().getAction()) ? getIntent().getData() : null;
            if (u != null) fromUri(u);
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        vitaNativeStart();
        if (i != null && Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null && !busy && !installed())
            fromUri(i.getData());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) playButton.setEnabled(true);
    }

    private static long parseLong(String s) { try { return Long.parseLong(s); } catch (Exception e) { return 0; } }

    private boolean installed() {
        try {
            File id = new File(fs, "app0.id");
            return id.isFile() && read(new FileInputStream(id)).trim().equals(info.get("id")) && new File(fs, "app0").isDirectory();
        } catch (Exception e) { return false; }
    }









    private void vitaNativeStart() {
        if (busy || !installed()) return;
        Bundle options = getIntent().getBundleExtra("dev.vitanative.graphics.v1");
        if (options == null) return;
        String uri = options.getString("driver_uri", "");
        if (uri.isEmpty()) {
            play();
            return;
        }
        busy = true;
        playButton.setEnabled(false);
        text.setText("Preparing selected GPU driver…");
        new Thread(() -> {
            String failure = null;
            String id = null;
            try {
                android.content.SharedPreferences cache = getSharedPreferences("vita-native-drivers", MODE_PRIVATE);
                String revision = options.getString("driver_revision", "");
                String cacheKey = revision.isEmpty() ? uri : uri + "#" + revision;
                DriverStore.Driver driver = drivers.find(cache.getString(cacheKey, null));
                if (driver == null) {
                    driver = drivers.install(Uri.parse(uri));
                    cache.edit().putString(cacheKey, driver.id).apply();
                }
                id = driver.id;
            } catch (Exception | LinkageError error) {
                failure = "Selected driver unavailable. Using the system GPU driver.";
                Log.w(TAG, "Vita Native driver import failed", error);
            }
            final String imported = id;
            final String warning = failure;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                ready();
                playButton.setEnabled(true);
                getIntent().putExtra("vita_native_driver", imported);
                if (warning != null) Toast.makeText(this, warning, Toast.LENGTH_LONG).show();
                play();
            });
        }, "vita-native-driver").start();
    }

    private void play() {
        if (busy || !playButton.isEnabled()) return;
        playButton.setEnabled(false);
        Intent game = new Intent(this, NativActivity.class);
        DriverStore.Driver driver = drivers.selected();
        if (driver != null) game.putExtra(DriverStore.EXTRA_DRIVER, driver.id);
        try {
            Bundle graphics = getIntent().getBundleExtra("dev.vitanative.graphics.v1");
            if (graphics != null) {
                Bundle options = new Bundle();
                for (String key : new String[]{"render_scale", "post_aa", "sharpen", "fps_overlay"}) {
                    options.putInt(key, graphics.getInt(key, 0));
                }
                options.putInt("touch_controls", graphics.getInt("touch_controls", 0));
                options.putString("runtime_settings", graphics.getString("runtime_settings", "{}"));
                game.putExtra("dev.vitanative.graphics.v1", options);
            }
        } catch (android.os.BadParcelableException ignored) {
            // Unreadable extras still allow the game to open with its own settings.
        }
        if (getIntent().hasExtra("dev.vitanative.graphics.v1")) {
            game.removeExtra(DriverStore.EXTRA_DRIVER);
            String imported = getIntent().getStringExtra("vita_native_driver");
            if (imported != null) game.putExtra(DriverStore.EXTRA_DRIVER, imported);
        }
        startActivity(game);
    }

    private void ready() {
        busy = false;
        text.setText(getApplicationInfo().loadLabel(getPackageManager()));
        bar.setVisibility(android.view.View.GONE);
        pick.setVisibility(android.view.View.GONE);
        playButton.setVisibility(android.view.View.VISIBLE);
        playButton.requestFocus();
        settings.setEnabled(true);
    }

    private void showSettings() {
        if (busy) return;
        new AlertDialog.Builder(this).setTitle("Settings")
                .setItems(new String[] {"GPU driver", "Export session logs", "Export crash report"}, (d, which) -> {
                    if (which == 0) showGpuSettings();
                    else chooseDiagnosticDestination(which == 1 ? SAVE_LOGS : SAVE_CRASH_REPORT);
                })
                .setPositiveButton("Done", null).show();
    }

    private void showGpuSettings() {
        if (gpuFamily == null) gpuFamily = drivers.deviceFamily();
        boolean custom = gpuFamily != DriverPackage.UNKNOWN;
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Settings · GPU driver" + (custom ? " (" + DriverPackage.familyName(gpuFamily) + ")" : ""))
                .setPositiveButton("Done", null);
        if (!custom) {
            dialog.setMessage("System driver\n\nCustom Vulkan drivers require an ARM64 device with a Qualcomm Adreno, "
                    + "Arm Mali or Samsung Xclipse GPU.")
                    .show();
            return;
        }
        List<DriverStore.Driver> installed = drivers.list();
        DriverStore.Driver active = drivers.selected();
        String[] labels = new String[installed.size() + 1];
        labels[0] = DriverStore.SYSTEM;
        int checked = 0;
        for (int i = 0; i < installed.size(); i++) {
            DriverStore.Driver driver = installed.get(i);
            labels[i + 1] = driver.label;
            if (active != null && active.id.equals(driver.id)) checked = i + 1;
        }
        dialog.setSingleChoiceItems(labels, checked, (d, which) -> {
            if (!drivers.select(which == 0 ? null : installed.get(which - 1))) {
                toast("Could not save the GPU driver selection.");
                d.dismiss();
                showGpuSettings();
            }
        }).setNeutralButton("Import ZIP", (d, which) -> choose(PICK_DRIVER));
        if (!installed.isEmpty()) dialog.setNegativeButton("Remove…", (d, which) -> removeDriver(installed));
        dialog.show();
    }

    private void removeDriver(List<DriverStore.Driver> installed) {
        String[] labels = installed.stream().map(driver -> driver.label).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("Remove a GPU driver")
                .setNegativeButton("Cancel", (d, which) -> showGpuSettings())
                .setItems(labels, (d, which) -> {
                    DriverStore.Driver driver = installed.get(which);
                    new AlertDialog.Builder(this).setTitle("Remove GPU driver?")
                            .setMessage(driver.label)
                            .setNegativeButton("Cancel", (confirm, button) -> showGpuSettings())
                            .setPositiveButton("Remove", (confirm, button) -> {
                                if (!drivers.remove(driver)) toast("Could not remove the GPU driver.");
                                showGpuSettings();
                            }).show();
                }).show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void importDriver(Uri uri) {
        setSettingsBusy("Importing GPU driver...");
        new Thread(() -> {
            DriverStore.Driver installed = null;
            String error = null;
            try {
                installed = drivers.install(uri);
            } catch (Exception e) {
                Log.w(TAG, "Could not import GPU driver", e);
                error = "Could not import the GPU driver. " + e.getMessage();
            }
            final DriverStore.Driver driver = installed;
            final String message = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setSettingsBusy(null);
                if (message != null) {
                    new AlertDialog.Builder(this).setTitle("GPU driver import failed").setMessage(message)
                            .setPositiveButton("OK", (d, which) -> showGpuSettings()).show();
                    return;
                }
                if (!drivers.select(driver)) toast("Driver installed. Could not save the selection.");
                showGpuSettings();
            });
        }, "driver-import").start();
    }

    private void setSettingsBusy(String message) {
        busy = message != null;
        settings.setEnabled(!busy);
        pick.setEnabled(!busy);
        playButton.setEnabled(!busy);
        settings.setText(busy ? message : "Settings");
    }

    private void chooseDiagnosticDestination(int request) {
        boolean crashReport = request == SAVE_CRASH_REPORT;
        if (!crashReport && !DiagnosticsExport.hasLogs(fs.getParentFile())) {
            toast("No session logs yet. Start the game to create a log.");
            return;
        }

        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("application/zip");
        save.putExtra(Intent.EXTRA_TITLE, crashReport ? "nativ-crash-report.zip" : "nativ-session-logs.zip");
        try {
            startActivityForResult(save, request);
        } catch (ActivityNotFoundException e) {
            toast("Android's file picker is unavailable.");
        }
    }

    private void exportDiagnostics(Uri destination, boolean crashReport) {
        setSettingsBusy(crashReport ? "Exporting crash report..." : "Exporting session logs...");
        new Thread(() -> {
            boolean saved = false;
            try {
                DiagnosticsExport.save(getApplicationContext(), fs.getParentFile(), destination, crashReport);
                saved = true;
            } catch (Exception e) {
                Log.w(TAG, "Could not export diagnostics", e);
            }
            final boolean completed = saved;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                setSettingsBusy(null);
                if (completed) toast(crashReport ? "Crash report saved." : "Session logs saved.");
                else toast("Could not save the export. Try another folder.");
            });
        }, "diagnostics-export").start();
    }

    private void choose() {
        choose(PICK);
    }

    private void choose(int request) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        startActivityForResult(i, request);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_DRIVER && !busy) {
            if (res == RESULT_OK && data != null && data.getData() != null) importDriver(data.getData());
            else showGpuSettings();
        }
        if ((req == SAVE_LOGS || req == SAVE_CRASH_REPORT) && res == RESULT_OK && data != null && data.getData() != null) {
            exportDiagnostics(data.getData(), req == SAVE_CRASH_REPORT);
        }
        if (req == PICK && res == RESULT_OK && data != null && data.getData() != null) fromUri(data.getData());
    }

    private void fromUri(Uri u) {
        long size = 0;
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) size = c.getLong(0);
        } catch (Exception ignored) { }
        pick.setEnabled(false); bar.setVisibility(android.view.View.VISIBLE);
        text.setText("Importing the game's files...");
        unpack(u, size > 0 ? size : parseLong(info.get("bytes")));
    }

    private void fail(String why) {
        runOnUiThread(() -> {
            busy = false;
            settings.setEnabled(true);
            text.setText(why); bar.setVisibility(android.view.View.GONE);
            if (!"inside".equals(info.get("mode"))) { pick.setEnabled(true); pick.setVisibility(android.view.View.VISIBLE); }
        });
    }

    /* the zip (the APK's own when u is null) into fs/: nativ-data.txt first (its id must be this APK's), then app0/... */
    private void unpack(Uri u, long total) {
        busy = true;
        settings.setEnabled(false);
        new Thread(() -> {
            try {
                long need = parseLong(info.get("bytes"));
                if (new StatFs(fs.getParentFile().getPath()).getAvailableBytes() < need + (64L << 20)) {
                    fail("Not enough free space: the game's files need " + (need >> 20) + " MB."); return;
                }
                fs.mkdirs();
                File app0 = new File(fs, "app0"), id = new File(fs, "app0.id");
                id.delete(); delete(app0);
                String base = fs.getCanonicalPath() + File.separator;
                long done = 0; byte[] buf = new byte[1 << 20]; boolean checked = false;
                try (InputStream raw = u == null ? getAssets().open("nativ-data/app0.zip") : getContentResolver().openInputStream(u);
                     ZipInputStream z = new ZipInputStream(raw)) {
                    for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                        String n = e.getName();
                        if (!checked) {
                            if (!n.equals("nativ-data.txt")) { fail("That isn't a data file of a game exported by Project Nativ."); return; }
                            HashMap<String, String> d = new HashMap<>(); parse(read(new NonClosing(z)), d);
                            if (!String.valueOf(info.get("id")).equals(d.get("id"))) {
                                fail("That data file belongs to " + d.get("title") + " or another export of it, not to this APK. Choose " + info.get("file") + "."); return;
                            }
                            checked = true; continue;
                        }
                        File f = new File(fs, n);
                        if (!f.getCanonicalPath().startsWith(base) || !n.startsWith("app0/")) { fail("The data file holds an unexpected entry: " + n); return; }
                        if (e.isDirectory()) { f.mkdirs(); continue; }
                        f.getParentFile().mkdirs();
                        try (OutputStream out = new FileOutputStream(f)) {
                            for (int k; (k = z.read(buf)) > 0; ) {
                                out.write(buf, 0, k); done += k;
                                final int p = total > 0 ? (int) Math.min(1000, done * 1000 / total) : 0;
                                runOnUiThread(() -> bar.setProgress(p));
                            }
                        }
                    }
                }
                if (!checked) { fail("The data file is empty."); return; }
                try (OutputStream out = new FileOutputStream(id)) { out.write((info.get("id") + "\n").getBytes(StandardCharsets.UTF_8)); }
                Log.i(TAG, "the game's files unpacked: " + (done >> 20) + " MB into " + fs);
                runOnUiThread(this::ready);
            } catch (Exception e) {
                Log.e(TAG, "unpacking the game's files", e);
                fail("The game's files could not be unpacked: " + e.getMessage());
            }
        }).start();
    }

    private static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File c : l) delete(c);
        f.delete();
    }

    /* the zip's current entry as a stream whose close() leaves the zip open */
    private static final class NonClosing extends java.io.FilterInputStream {
        NonClosing(InputStream in) { super(in); }
        @Override public void close() { }
    }
}
