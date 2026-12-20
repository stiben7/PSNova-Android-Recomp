package dev.vitanative.library;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.projectnativ.app.DiagnosticsExport;
import org.projectnativ.app.DriverStore;
import org.projectnativ.app.NativActivity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The app's one screen: set the game up from the player's own dump, then play it and look after its data. */
public final class HomeActivity extends Activity {
    private static final int GAME_FOLDER = 1, GAME_ZIP = 2, FIRMWARE = 3, SAVE_IMPORT = 4, SAVE_FOLDER = 5,
            SAVE_EXPORT = 6, DLC_ZIP = 7, DLC_FOLDER = 8, DRIVER = 9, GAME_LOG = 10, SETUP_LOG = 11;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, GameBuildService.running ? 500 : 2000);
        }
    };
    private HostedBuild build;
    private FirmwareStore firmware;
    private HostedSaves saves;
    private DriverStore drivers;
    private Uri game;
    private boolean checkingGame;
    private String gameProblem = "";
    private boolean preparingFirmware;
    private String firmwareProblem = "";
    private boolean working;
    private String exportName = "";
    private String shown = "";
    private boolean swapButtons;
    private String panel = ""; // what the home screen shows: the menu, "settings" or "about"
    private android.graphics.Bitmap cover, logo;
    private boolean artAsked;
    private MenuSounds sounds;
    private boolean listening; // the menu is up: from now on a focus change is the player moving

    private TextView status, detail, gameState, firmwareState, space;
    private Button main;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        build = new HostedBuild(this);
        firmware = new FirmwareStore(this);
        saves = new HostedSaves(getFilesDir(), HostedBuild.TITLE);
        drivers = new DriverStore(this);
        sounds = new MenuSounds(this);
        if (saved != null) {
            exportName = saved.getString("export", "");
            panel = saved.getString("panel", "");
        }
        Uri picked = saved != null ? saved.getParcelable("game", Uri.class) : null;
        if (picked == null) {
            String last = getSharedPreferences("setup", MODE_PRIVATE).getString("game", "");
            for (var grant : getContentResolver().getPersistedUriPermissions()) {
                if (grant.isReadPermission() && grant.getUri().toString().equals(last)) picked = grant.getUri();
            }
        }
        if (picked != null && !build.hasData()) chooseGame(picked);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putParcelable("game", game);
        state.putString("export", exportName);
        state.putString("panel", panel);
        super.onSaveInstanceState(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        android.view.KeyEvent other = swapButtons ? MenuButtons.map(event) : null;
        if (other == null) return super.dispatchKeyEvent(event);
        super.dispatchKeyEvent(other);
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        swapButtons = MenuButtons.swapped(this);
        handler.post(tick);
        if (getIntent().getBooleanExtra("saves", false)) { // "Load or import a save" in the game
            getIntent().removeExtra("saves");
            savesMenu();
        }
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override protected void onDestroy() {
        sounds.close();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        shown = "";
        render();
    }

    // ---- The page. It is only built again when its state changes, so controller focus stays where it is. ----

    private void render() {
        String page = GameBuildService.running ? "building" : build.ready() ? "ready" : "setup";
        if (!page.equals(shown)) {
            shown = page;
            show(page);
        }
        update(page);
    }

    private void show(String page) {
        fullScreen(page.equals("ready"));
        if (page.equals("ready")) {
            home();
            return;
        }
        panel = "";
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        FrameLayout host = new FrameLayout(this);
        host.addView(new FloatingShapesView(this, true), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        columns.setPadding(dp(24), dp(20), dp(24), dp(20));
        columns.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(dp(24) + bars.left, dp(20) + bars.top, dp(24) + bars.right, dp(20) + bars.bottom);
            return insets;
        });

        LinearLayout left = column();
        left.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.launcher_mark);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(dp(104), dp(104));
        markSize.leftMargin = -dp(20);
        markSize.bottomMargin = -dp(8);
        left.addView(mark, markSize);
        TextView title = text(left, HostedBuild.NAME, 32, BrandColors.TEXT, 800);
        title.setAccessibilityHeading(true);
        status = text(left, "", 15, BrandColors.SUBTLE, 500);
        status.setPadding(0, dp(4), 0, dp(14));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(ColorStateList.valueOf(BrandColors.HIGHLIGHT));
        progress.setIndeterminateTintList(ColorStateList.valueOf(BrandColors.HIGHLIGHT));
        progress.setVisibility(View.GONE);
        left.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        detail = text(left, "", 13, BrandColors.SUBTLE, 400);
        detail.setPadding(0, 0, 0, dp(12));
        main = VitaUi.button(this, "", page.equals("building") ? VitaUi.Kind.SECONDARY : VitaUi.Kind.PRIMARY);
        main.setTextSize(18);
        main.setMinHeight(dp(58));
        main.setOnClickListener(view -> mainAction());
        left.addView(main, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout right = column();
        gameState = firmwareState = space = null;
        if (page.equals("setup")) setupCards(right);
        else buildingCards(right);

        if (wide) {
            LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(0, -1, 0.85f);
            first.rightMargin = dp(28);
            columns.addView(left, first);
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            right.setGravity(Gravity.CENTER_VERTICAL);
            scroll.addView(right);
            columns.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1f));
            host.addView(columns, new FrameLayout.LayoutParams(-1, -1));
        } else {
            columns.addView(left);
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(-1, -2);
            second.topMargin = dp(20);
            columns.addView(right, second);
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.addView(columns);
            host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        }
        setContentView(host);
        main.requestFocus();
    }

    private void setupCards(LinearLayout parent) {
        LinearLayout card = card(parent, "1. Your game");
        gameState = text(card, "", 14, BrandColors.SUBTLE, 400);
        if (!build.hasData()) {
            LinearLayout row = row(card);
            rowButton(row, "Choose folder", () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), GAME_FOLDER));
            rowButton(row, "Choose ZIP", () -> pick(open("*/*"), GAME_ZIP));
        }
        card = card(parent, "2. PS Vita system files");
        firmwareState = text(card, "", 14, BrandColors.SUBTLE, 400);
        LinearLayout row = row(card);
        rowButton(row, "Download", this::downloadFirmware);
        rowButton(row, "Choose file", () -> pick(open("*/*"), FIRMWARE));
        card = card(parent, "3. Set up");
        space = text(card, "", 14, BrandColors.SUBTLE, 400);
        if (!build.hasData() && HostedBuild.card(this) != null) {
            row = row(card);
            boolean onCard = HostedBuild.useCard(this);
            rowButton(row, (onCard ? "✓ " : "") + "SD card", () -> { HostedBuild.useCard(this, true); refresh(); });
            rowButton(row, (onCard ? "" : "✓ ") + "Internal storage", () -> { HostedBuild.useCard(this, false); refresh(); });
        }
        if (Files.isRegularFile(build.root.resolve("build.log"))) {
            row = row(card);
            rowButton(row, "Show setup log", this::showSetupLog);
        }
        LinearLayout more = card(parent, null);
        item(more, "Saves", "Load, import, back up or export", this::savesMenu);
        item(more, "About and licences", "Version " + version(), this::about);
    }

    private void buildingCards(LinearLayout parent) {
        LinearLayout card = card(parent, "You only do this once");
        text(card, "The app is turning your copy of the game into a program made for this device. "
                + "This can take a while. You can switch to another app, but do not force close this one.",
                14, BrandColors.SUBTLE, 400);
        TextView tip = text(card, "Keep the device charged.", 14, BrandColors.SUBTLE, 400);
        tip.setPadding(0, dp(8), 0, 0);
    }

    // ---- The home screen of a game that is ready: the game's own cover and logo, and a menu in the middle. ----

    private CoverView coverView;
    private ImageView logoView;
    private TextView nameView;

    private void home() {
        status = detail = gameState = firmwareState = space = null;
        progress = null;
        FrameLayout host = new FrameLayout(this);
        coverView = new CoverView(this);
        host.addView(coverView, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout column = column();
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(24), dp(16), dp(24), dp(18));
        column.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(dp(24) + bars.left, dp(16) + bars.top, dp(24) + bars.right, dp(18) + bars.bottom);
            return insets;
        });
        host.addView(column, new FrameLayout.LayoutParams(-1, -1));
        main = null;
        logoView = null;
        nameView = null;
        listening = false;
        if (panel.isEmpty()) {
            homeMenu(column);
            host.addView(soundButton(), soundPlace());
        } else {
            homePanel(column);
        }
        setContentView(host);
        if (main != null) main.requestFocus();
        host.post(() -> listening = true);
        showArt(false);
        loadArt();
    }

    /** The cover fills the whole screen. A swipe from the edge still shows the system bars for a moment. */
    private void fullScreen(boolean full) {
        var bars = android.view.WindowInsets.Type.systemBars();
        getWindow().setDecorFitsSystemWindows(!full);
        var look = getWindow().getAttributes();
        look.layoutInDisplayCutoutMode = full ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        getWindow().setAttributes(look);
        var controller = getWindow().getDecorView().getWindowInsetsController();
        if (controller == null) return;
        controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (full) controller.hide(bars);
        else controller.show(bars);
    }

    private void homeMenu(LinearLayout column) {
        FrameLayout head = new FrameLayout(this);
        logoView = new ImageView(this);
        logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoView.setContentDescription(HostedBuild.NAME);
        head.addView(logoView, new FrameLayout.LayoutParams(-1, -1));
        nameView = VitaUi.text(this, HostedBuild.NAME, 34, BrandColors.TEXT, 800);
        nameView.setGravity(Gravity.CENTER);
        nameView.setVisibility(View.GONE);
        head.addView(nameView, new FrameLayout.LayoutParams(-1, -1));
        column.addView(head, new LinearLayout.LayoutParams(-1, 0, 1f));

        main = homeButton(column, "Play", true, this::mainAction);
        homeButton(column, "Settings", false, () -> showPanel("settings"));
        homeButton(column, "About", false, () -> showPanel("about"));
        TextView tip = text(column, "In the game, Start + Select opens the game settings", 12, BrandColors.SUBTLE, 400);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(12), 0, 0);
        tip.setShadowLayer(dp(4), 0, 0, BrandColors.DEEP);
    }

    private Button homeButton(LinearLayout parent, String label, boolean strong, Runnable action) {
        Button button = PanelButton.create(this, label, strong);
        button.setSoundEffectsEnabled(false); // it has the game's own sounds
        button.setOnFocusChangeListener((view, focused) -> { if (focused && listening) sounds.move(); });
        button.setOnClickListener(view -> {
            sounds.press();
            action.run();
        });
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(dp(strong ? 340 : 300), dp(strong ? 60 : 48));
        slot.topMargin = dp(9);
        parent.addView(button, slot);
        return button;
    }

    private View soundButton() {
        Button button = new Button(this);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setBackground(PanelButton.plate(this, false));
        button.setStateListAnimator(null);
        button.setSoundEffectsEnabled(false);
        Runnable look = () -> {
            button.setForeground(new SoundIcon(this, sounds.on()));
            button.setContentDescription(sounds.on() ? "Menu sounds are on. Turn off" : "Menu sounds are off. Turn on");
        };
        look.run();
        button.setOnFocusChangeListener((view, focused) -> { if (focused && listening) sounds.move(); });
        button.setOnClickListener(view -> {
            sounds.turn(!sounds.on());
            sounds.press();
            look.run();
        });
        return button;
    }

    private FrameLayout.LayoutParams soundPlace() {
        var place = new FrameLayout.LayoutParams(dp(52), dp(46), Gravity.TOP | Gravity.END);
        place.setMargins(0, dp(18), dp(22), 0);
        return place;
    }

    private void showPanel(String next) {
        panel = next;
        refresh();
    }

    private void homePanel(LinearLayout column) {
        boolean settings = panel.equals("settings");
        LinearLayout frame = column();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = VitaUi.text(this, settings ? "Settings" : "About", 26, BrandColors.TEXT, 800);
        title.setAccessibilityHeading(true);
        title.setShadowLayer(dp(6), 0, 0, BrandColors.DEEP);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        Button back = PanelButton.create(this, "Back", false);
        back.setOnClickListener(view -> showPanel(""));
        head.addView(back, new LinearLayout.LayoutParams(dp(130), dp(46)));
        frame.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout list = column();
        LinearLayout card = card(list, null);
        if (settings) {
            item(card, "Saves", "Load, import, back up or export", this::savesMenu);
            item(card, "Add-on content", "Add your own decrypted DLC", this::dlcMenu);
            DriverStore.Driver driver = drivers.selected();
            item(card, "GPU driver", driver == null ? "System driver" : driver.label, this::driverMenu);
            item(card, "Screen shape", ScreenShape.NAMES[ScreenShape.current(this)] + ". Your screen: " + ScreenShape.screen(this), this::shapeMenu);
            item(card, "Game files and logs", "Set up again, save a log or remove the game", this::dataMenu);
            TextView tip = text(card, "More graphics settings, frame rate, controls and the stats overlay are in the game: press Start + Select or tap the cog. A narrower screen shape like 4:3 trims the sides and moves the HUD in, so nothing is stretched.",
                    13, BrandColors.SUBTLE, 400);
            tip.setPadding(dp(12), dp(10), dp(12), dp(8));
        } else {
            TextView words = text(card, ABOUT, 15, BrandColors.TEXT, 400);
            words.setPadding(dp(12), dp(10), dp(12), dp(10));
            item(card, "Licences", "The free software this app is built on", this::licences);
            text(card, "Version " + version(), 13, BrandColors.SUBTLE, 400).setPadding(dp(12), dp(6), dp(12), dp(10));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-1, 0, 1f);
        below.topMargin = dp(12);
        frame.addView(scroll, below);
        int width = Math.min(dp(620), getResources().getDisplayMetrics().widthPixels - dp(48));
        column.addView(frame, new LinearLayout.LayoutParams(width, -1));
        card.getChildAt(settings ? 0 : 1).requestFocus();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (shown.equals("ready") && !panel.isEmpty()) showPanel("");
        else super.onBackPressed();
    }

    /** The pictures come from the player's copy of the game, read once while the screen is already up. */
    private void loadArt() {
        if (artAsked) return;
        artAsked = true;
        new Thread(() -> {
            var picture = GameArt.cover(build);
            var name = GameArt.logo(this, build);
            runOnUiThread(() -> {
                cover = picture;
                logo = name;
                artAsked = picture != null; // an SD card that was not ready: look again later
                if (!isDestroyed() && shown.equals("ready")) showArt(true);
            });
            sounds.load(this, build);
        }, "psnova-art").start();
    }

    private void showArt(boolean loaded) {
        if (cover != null) coverView.setCover(cover, loaded);
        if (logoView == null) return;
        if (logo != null) logoView.setImageBitmap(logo);
        nameView.setVisibility(loaded && logo == null ? View.VISIBLE : View.GONE);
    }

    private void update(String page) {
        if (page.equals("building")) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (page.equals("ready")) {
            if (main != null) main.setEnabled(!working);
            return;
        }
        boolean building = page.equals("building");
        progress.setVisibility(building ? View.VISIBLE : View.GONE);
        if (building) {
            int done = GameBuildService.progress;
            progress.setIndeterminate(done < 0);
            if (done >= 0) progress.setProgress(done);
            set(status, GameBuildService.state);
            set(detail, DateUtils.formatElapsedTime((SystemClock.elapsedRealtime() - GameBuildService.startedAt) / 1000) + " so far");
            main.setText(GameBuildService.cancelled ? "Stopping" : "Stop");
            main.setEnabled(!GameBuildService.cancelled);
            return;
        }
        boolean hasGame = build.hasData() || game != null && !checkingGame && gameProblem.isEmpty();
        long free = getFilesDir().getUsableSpace();
        boolean copied = build.hasData();
        boolean onCard = HostedBuild.useCard(this);
        long need = GameBuildService.space(copied, onCard);
        boolean room = free >= need;
        String cardText = "";
        if (!copied && onCard) {
            long cardFree = HostedBuild.card(this).toFile().getUsableSpace();
            room &= cardFree >= GameBuildService.GAME;
            cardText = "The game goes to the SD card and needs " + size(GameBuildService.GAME) + " there. You have " + size(cardFree) + ". ";
        }
        boolean failed = GameBuildService.failed && !GameBuildService.state.isEmpty();
        set(status, build.cardMissing() ? "The game files are on an SD card that is not in the device. Put it back in."
                : build.outdated() ? "This update needs to set the game up again. Your saves are safe."
                : "A fan made recompilation. Bring your own copy of the game.");
        set(detail, failed ? GameBuildService.state : "");
        detail.setTextColor(failed ? VitaUi.WORKING : BrandColors.SUBTLE);
        main.setText("Set up game");
        main.setEnabled(hasGame && firmware.ready() && room && !preparingFirmware);
        set(gameState, build.hasData() ? "✓ Copied to the app" : checkingGame ? "Checking your game…"
                : !gameProblem.isEmpty() ? gameProblem : game != null ? "✓ Game selected"
                : "Choose your own decrypted dump of " + HostedBuild.TITLE + ", version " + HostedBuild.VERSION + ".");
        gameState.setTextColor(gameProblem.isEmpty() ? hasGame ? VitaUi.READY : BrandColors.SUBTLE : VitaUi.WORKING);
        set(firmwareState, preparingFirmware ? "Getting the system files ready. This can take a few minutes."
                : !firmwareProblem.isEmpty() ? firmwareProblem : firmware.ready() ? "✓ Ready"
                : "Download firmware 3.74 from PlayStation (about 130 MB), or choose a PSVUPDAT.PUP that you have.");
        firmwareState.setTextColor(preparingFirmware || firmwareProblem.isEmpty()
                ? firmware.ready() && !preparingFirmware ? VitaUi.READY : BrandColors.SUBTLE : VitaUi.WORKING);
        set(space, cardText + (cardText.isEmpty() ? "Needs " : "The setup needs ") + size(need)
                + " of free internal storage. You have " + size(free) + ". Keep the device charged.");
        space.setTextColor(room ? BrandColors.SUBTLE : VitaUi.WORKING);
    }

    // ---- Setup and play ----

    private void mainAction() {
        if (GameBuildService.running) {
            ask("Stop the setup?", "You can start it again later. Files that are already copied are kept.", "Stop",
                    GameBuildService::requestCancel);
        } else if (build.ready()) {
            play();
        } else {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
            try {
                startForegroundService(new Intent(this, GameBuildService.class).putExtra("game", game));
                handler.postDelayed(this::render, 300);
            } catch (RuntimeException blocked) {
                message("Setup could not start", "Android did not let the app work in the background. Try again.");
            }
        }
    }

    private void play() {
        Intent start = new Intent(this, NativActivity.class);
        DriverStore.Driver driver = drivers.selected();
        if (driver != null) start.putExtra(DriverStore.EXTRA_DRIVER, driver.id);
        startActivity(start);
    }

    private void chooseGame(Uri picked) {
        game = picked;
        gameProblem = "";
        if (!DumpFiles.isTreeSelection(picked)) return; // A ZIP is checked while it is copied.
        checkingGame = true;
        new Thread(() -> {
            String problem = "";
            try {
                new DumpFiles(this).checkGame(picked);
            } catch (IOException | RuntimeException failure) {
                android.util.Log.w("PSNova", "The game folder was refused", failure);
                problem = failure instanceof IOException && failure.getMessage() != null ? failure.getMessage()
                        : "The app could not read this folder. Choose it again and allow access.";
            }
            String result = problem;
            runOnUiThread(() -> {
                if (picked != game) return;
                checkingGame = false;
                gameProblem = result;
                if (!result.isEmpty()) game = null;
                if (!isDestroyed()) render();
            });
        }, "psnova-game-check").start();
    }

    private interface Work { void run() throws Exception; }

    private void downloadFirmware() {
        ask("Download PS Vita firmware?", "The app downloads firmware 3.74 (about 130 MB) from PlayStation's own server "
                + "and takes the few system files that the game needs.", "Download", () -> prepareFirmware(firmware::download));
    }

    private void prepareFirmware(Work work) {
        if (preparingFirmware) return;
        preparingFirmware = true;
        firmwareProblem = "";
        render();
        new Thread(() -> {
            String problem = "";
            try {
                work.run();
            } catch (Exception failure) {
                android.util.Log.w("PSNova", "Firmware was refused", failure);
                problem = failure instanceof IOException && failure.getMessage() != null ? failure.getMessage()
                        : "The system files could not be prepared. Try again.";
            }
            String result = problem;
            runOnUiThread(() -> {
                preparingFirmware = false;
                firmwareProblem = result;
                if (!isDestroyed()) render();
            });
        }, "psnova-firmware").start();
    }

    // ---- Menus ----

    private void savesMenu() {
        menu("Saves", new String[]{"Load a backup", "Import from Vita Native or a save ZIP", "Import a save folder (Vita3K)",
                "Back up now", "Export a backup"}, choice -> {
            switch (choice) {
                case 0 -> backups("Load a backup", name -> ask("Load this save?",
                        "It replaces your current save. The app backs up the current one first.", "Load",
                        () -> task("Save loaded.", () -> saves.restore(name))));
                case 1 -> ask("Import a save", "In Vita Native, open the game's Saves page, back up the save and export it as a ZIP. "
                        + "Then choose that ZIP here.", "Choose ZIP", () -> pick(open("*/*"), SAVE_IMPORT));
                case 2 -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), SAVE_FOLDER);
                case 3 -> task("Save backed up.", saves::backup);
                default -> backups("Export a backup", name -> {
                    exportName = name;
                    pick(create("application/zip", "psnova-save-" + name), SAVE_EXPORT);
                });
            }
        });
    }

    private interface Choice { void pick(String name); }

    private void backups(String title, Choice chosen) {
        List<String> names;
        try {
            names = saves.backups();
        } catch (IOException failure) {
            names = List.of();
        }
        if (names.isEmpty()) {
            message(title, "There are no backups yet.");
            return;
        }
        List<String> all = names;
        MenuButtons.show(new AlertDialog.Builder(this).setTitle(title)
                .setItems(all.toArray(new String[0]), (dialog, index) -> chosen.pick(all.get(index)))
                .setNegativeButton("Cancel", null));
    }

    private void dlcMenu() {
        List<String> installed;
        VitaAddons addons = new VitaAddons(this, build);
        try {
            installed = addons.installed();
        } catch (IOException failure) {
            installed = List.of();
        }
        List<String> names = installed;
        List<String> rows = new ArrayList<>(List.of("Add from a folder", "Add from a ZIP"));
        for (String name : names) rows.add("Remove " + name);
        menu("Add-on content (" + names.size() + " installed)", rows.toArray(new String[0]), choice -> {
            if (choice == 0) pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), DLC_FOLDER);
            else if (choice == 1) pick(open("*/*"), DLC_ZIP);
            else {
                String name = names.get(choice - 2);
                ask("Remove " + name + "?", "You can add it again from your own files.", "Remove",
                        () -> task("Removed.", () -> addons.remove(name)));
            }
        });
    }

    private void shapeMenu() {
        String[] rows = new String[ScreenShape.NAMES.length];
        int now = ScreenShape.current(this);
        for (int i = 0; i < rows.length; i++)
            rows[i] = (i == now ? "\u2713 " : "") + ScreenShape.NAMES[i] + (i == 0 ? ", matches your screen" : "");
        menu("Screen shape", rows, index -> {
            try {
                ScreenShape.choose(this, index);
                refresh();
            } catch (IOException failed) {
                message("Screen shape", "The setting could not be saved: " + failed.getMessage());
            }
        });
    }

    private void driverMenu() {
        List<DriverStore.Driver> all = drivers.list();
        DriverStore.Driver selected = drivers.selected();
        List<String> rows = new ArrayList<>(List.of((selected == null ? "✓ " : "") + "System driver"));
        for (DriverStore.Driver driver : all) {
            rows.add((selected != null && selected.id.equals(driver.id) ? "✓ " : "") + driver.label);
        }
        rows.add("Add a driver ZIP");
        menu("GPU driver", rows.toArray(new String[0]), choice -> {
            if (choice == rows.size() - 1) pick(open("*/*"), DRIVER);
            else {
                drivers.select(choice == 0 ? null : all.get(choice - 1));
                refresh();
            }
        });
    }

    private void dataMenu() {
        menu("Game files and logs", new String[]{"Set the game up again", "Save the game log", "Save the setup log",
                "Remove the game"}, choice -> {
            switch (choice) {
                case 0 -> ask("Set the game up again?", "The app builds the game again from the copy it already has. "
                        + "Your saves are kept.", "Continue", () -> task("Ready to set up again.", () -> locked(() ->
                        HostedBuild.remove(build.modules))));
                case 1 -> {
                    if (DiagnosticsExport.hasLogs(build.root.toFile())) pick(create("application/zip", "psnova-game-log.zip"), GAME_LOG);
                    else message("Game log", "There is no game log yet.");
                }
                case 2 -> {
                    if (Files.isRegularFile(build.root.resolve("build.log"))) pick(create("text/plain", "psnova-setup-log.txt"), SETUP_LOG);
                    else message("Setup log", "There is no setup log.");
                }
                default -> ask("Remove the game?", "This removes the copied game files and the built game from the app. "
                        + "Your own dump and your saves are kept.", "Remove", () -> task("Game removed.", () -> locked(() -> {
                    HostedBuild.remove(build.modules);
                    build.removeGame();
                })));
            }
        });
    }

    // Holding the save lock means that the game is closed.
    private void locked(Work work) throws Exception {
        try (var session = saves.openSession()) { work.run(); }
    }

    private void about() {
        menu("Version " + version(), new String[]{"What this is", "Licences"}, choice -> {
            if (choice == 0) message("PSNova Recomp", ABOUT);
            else licences();
        });
    }

    private static final String ABOUT = "A free fan project. It turns your own copy of Phantasy Star Nova into "
                    + "a program for your Android device. It has no game files inside and is not linked to SEGA or Sony.\n\n"
                    + "Built on Vita Native by EyitoCODE and on Project Nativ. Both are free software under the GNU GPL "
                    + "version 2, and so is this app.\n\nThis app was made with AI assisted coding.";

    private void licences() {
        try {
            String[] names = getAssets().list("licenses");
            if (names == null || names.length == 0) return;
            menu("Licences", names, choice -> {
                try (var input = getAssets().open("licenses/" + names[choice])) {
                    message(names[choice], new String(input.readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException failure) {
                    message(names[choice], "This text could not be opened.");
                }
            });
        } catch (IOException failure) {
            message("Licences", "The licence texts could not be opened.");
        }
    }

    private void showSetupLog() {
        String text;
        try (var input = Files.newInputStream(build.root.resolve("build.log"))) {
            byte[] all = input.readAllBytes();
            int start = Math.max(0, all.length - 6000);
            text = new String(all, start, all.length - start, StandardCharsets.UTF_8);
        } catch (IOException failure) {
            text = "The log could not be opened.";
        }
        MenuButtons.show(new AlertDialog.Builder(this).setTitle("Setup log").setMessage(text).setPositiveButton("Close", null)
                .setNeutralButton("Save", (dialog, which) -> pick(create("text/plain", "psnova-setup-log.txt"), SETUP_LOG)));
    }

    // ---- Files that the player picked ----

    private static Intent open(String type) {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
    }

    private static Intent create(String type, String name) {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
                .putExtra(Intent.EXTRA_TITLE, name);
    }

    private void pick(Intent picker, int request) {
        try {
            startActivityForResult(picker, request);
        } catch (ActivityNotFoundException missing) {
            message("No file picker", "This device has no Android file picker.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        DumpFiles files = new DumpFiles(this);
        switch (request) {
            case GAME_FOLDER, GAME_ZIP -> {
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException temporary) {
                    android.util.Log.i("PSNova", "Temporary access to the game files");
                }
                getSharedPreferences("setup", MODE_PRIVATE).edit().putString("game", uri.toString()).apply();
                chooseGame(uri);
                render();
            }
            case FIRMWARE -> prepareFirmware(() -> firmware.select(uri));
            case SAVE_IMPORT -> confirmImport(() -> { try (var input = files.input(uri)) { saves.importSaves(input); } });
            case SAVE_FOLDER -> confirmImport(() -> saves.importFolder((stage, bytes, entries) ->
                    files.copyTree(uri, stage, bytes, entries, count -> {})));
            case SAVE_EXPORT -> write(uri, () -> saves.backupFile(exportName));
            case SETUP_LOG -> write(uri, () -> build.root.resolve("build.log"));
            case GAME_LOG -> task("Game log saved.", () -> DiagnosticsExport.save(this, build.root.toFile(), uri, false));
            case DLC_ZIP, DLC_FOLDER -> task("Add-on added.", () -> new VitaAddons(this, build).add(uri));
            case DRIVER -> task("Driver added and selected.", () -> {
                if (!drivers.select(drivers.install(uri))) throw new IOException("The driver could not be selected.");
            });
            default -> { }
        }
    }

    private void confirmImport(Work work) {
        ask("Import this save?", "It replaces your current save. The app backs up the current one first.", "Import",
                () -> task("Save imported.", work));
    }

    private interface Source { Path path() throws IOException; }

    private void write(Uri uri, Source source) {
        task("File saved.", () -> {
            try (var output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("The file could not be opened.");
                Files.copy(source.path(), output);
            }
        });
    }

    private void task(String done, Work work) {
        if (working) return;
        working = true;
        render();
        new Thread(() -> {
            String outcome = done;
            boolean bad = false;
            try {
                work.run();
            } catch (Exception | LinkageError failure) {
                android.util.Log.w("PSNova", "The task failed", failure);
                bad = true;
                outcome = failure.getMessage() == null ? "That did not work. Try again." : failure.getMessage();
            }
            String text = outcome;
            boolean problem = bad;
            runOnUiThread(() -> {
                working = false;
                if (isDestroyed() || isFinishing()) return;
                refresh();
                if (problem) message("That did not work", text);
                else android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show();
            });
        }, "psnova-task").start();
    }

    private void refresh() {
        shown = "";
        render();
    }

    // ---- Small view helpers ----

    private interface Pick { void at(int index); }

    private void menu(String title, String[] rows, Pick pick) {
        MenuButtons.show(new AlertDialog.Builder(this).setTitle(title).setItems(rows, (dialog, index) -> pick.at(index))
                .setNegativeButton("Close", null));
    }

    private void message(String title, String text) {
        MenuButtons.show(new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null));
    }

    private void ask(String title, String text, String yes, Runnable action) {
        MenuButtons.show(new AlertDialog.Builder(this).setTitle(title).setMessage(text).setNegativeButton("Cancel", null)
                .setPositiveButton(yes, (dialog, which) -> action.run()));
    }

    private static void set(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
        view.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout card(LinearLayout parent, String title) {
        LinearLayout card = column();
        int pad = dp(title == null ? 6 : 16);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(VitaUi.card(this));
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-1, -2);
        slot.bottomMargin = dp(12);
        parent.addView(card, slot);
        if (title != null) text(card, title, 17, BrandColors.TEXT, 600).setPadding(0, 0, 0, dp(4));
        return card;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(-1, -2);
        slot.topMargin = dp(10);
        parent.addView(row, slot);
        return row;
    }

    private void rowButton(LinearLayout row, String label, Runnable action) {
        Button button = VitaUi.button(this, label, VitaUi.Kind.SECONDARY);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1f);
        if (row.getChildCount() > 0) slot.leftMargin = dp(10);
        row.addView(button, slot);
    }

    private void item(LinearLayout parent, String title, String text, Runnable action) {
        LinearLayout item = column();
        item.setPadding(dp(12), dp(10), dp(12), dp(10));
        item.setBackground(VitaUi.control(this, android.graphics.Color.TRANSPARENT, dp(14), false));
        item.setFocusable(true);
        item.setClickable(true);
        item.setOnClickListener(view -> action.run());
        text(item, title, 16, BrandColors.TEXT, 600);
        text(item, text, 13, BrandColors.SUBTLE, 400);
        parent.addView(item, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView text(LinearLayout parent, String value, float sp, int color, int weight) {
        TextView text = VitaUi.text(this, value, sp, color, weight);
        parent.addView(text);
        return text;
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
            return "";
        }
    }

    private String size(long bytes) { return Formatter.formatShortFileSize(this, bytes); }

    private int dp(float value) { return VitaUi.dp(this, value); }
}
