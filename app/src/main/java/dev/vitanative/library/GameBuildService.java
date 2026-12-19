package dev.vitanative.library;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.zip.ZipInputStream;

/** Turns the player's own dump into the native game on the device, in the background. */
public final class GameBuildService extends Service {
    private static final long GIB = 1024L * 1024 * 1024;
    private static final long WORK = 2 * GIB + GIB / 2; // tools, translated code and compiled files

    private static final String CHANNEL = "game_build";
    private static final int NOTIFICATION = 40;
    private static final String[] GUEST_FILES = {"guest_module.c", "guest_module.h", "guest_module.map"};

    static volatile boolean running;
    static volatile String state = "";
    static volatile boolean failed;
    static volatile int progress = -1;
    static volatile boolean cancelled;
    static volatile long startedAt;
    static volatile long stageStartedAt;
    private static Process activeProcess;
    private static int activeGroup;
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationManager notifications;
    private Stage stage;
    private long lastCopyUpdate;

    private enum Stage {
        TOOLS("Get the tools ready"), GAME("Copy the game"), ANALYZE("Read the game's code"),
        TRANSLATE("Translate the code"), COMPILE("Compile"), LINK("Link"), INSTALL("Finish");

        final String label;
        Stage(String label) { this.label = label; }
    }

    static final long GAME = 3 * GIB + GIB / 2; // the game itself is about 3.3 GB

    /** Internal storage that the setup needs. The game is copied only once, to the SD card if the player wants. */
    static long space(boolean copied, boolean onCard) { return copied || onCard ? WORK : WORK + GAME; }

    static void requestCancel() {
        if (!running) return;
        cancelled = true;
        stopProcess();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Game setup",
                NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTIFICATION, notification("Getting ready"));
        if (running) return START_NOT_STICKY;
        if (intent == null) {
            finish();
            return START_NOT_STICKY;
        }
        Uri game = intent.getParcelableExtra("game", Uri.class);
        running = true;
        cancelled = false;
        failed = false;
        progress = -1;
        startedAt = stageStartedAt = SystemClock.elapsedRealtime();
        state = "Getting ready";
        new Thread(() -> {
            PowerManager.WakeLock wakeLock = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PSNova:GameBuild");
            wakeLock.acquire(90 * 60 * 1000L);
            String result;
            boolean bad = false;
            try {
                build(new HostedBuild(this), game);
                result = "";
            } catch (Exception | LinkageError failure) {
                bad = true;
                if (!cancelled) android.util.Log.e("PSNovaBuild", "Game setup failed", failure);
                result = cancelled ? "Setup stopped." : failure.getMessage() == null
                        ? "Setup did not finish. The log has the details." : failure.getMessage();
            } finally {
                if (wakeLock.isHeld()) wakeLock.release();
            }
            state = result;
            failed = bad;
            running = false;
            main.post(this::finish);
        }, "psnova-build").start();
        return START_NOT_STICKY;
    }

    private void finish() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        requestCancel();
        super.onDestroy();
    }

    private Notification notification(String message) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL).setContentTitle("Setting up " + HostedBuild.NAME)
                .setContentText(message).setContentIntent(open).setSmallIcon(R.drawable.ic_stat)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private void update(Stage next, String detail, int stepProgress) {
        if (stage != next) {
            stage = next;
            stageStartedAt = SystemClock.elapsedRealtime();
        }
        state = "Step " + (next.ordinal() + 1) + " of " + Stage.values().length + ": " + next.label
                + (detail.isEmpty() ? "" : "\n" + detail);
        progress = stepProgress;
        notifications.notify(NOTIFICATION, notification(state));
    }

    private void checkCancelled() throws IOException {
        if (cancelled) throw new IOException("Build cancelled.");
    }

    private static synchronized void stopProcess() {
        if (activeGroup > 1) {
            try {
                Os.kill(-activeGroup, OsConstants.SIGKILL);
            } catch (ErrnoException error) {
                if (error.errno != OsConstants.ESRCH) {
                    android.util.Log.w("PSNovaBuild", "Could not stop the build process group", error);
                }
            }
        }
        if (activeProcess != null && activeProcess.isAlive()) activeProcess.destroyForcibly();
    }

    private void build(HostedBuild target, Uri game) throws Exception {
        // The save lock keeps the game closed while its files change.
        try (var session = new HostedSaves(getFilesDir(), HostedBuild.TITLE).openSession()) {
            if (!target.ready()) buildLocked(target, game);
        }
    }

    // Everything is made in a work folder first, so a failed or stopped setup never breaks a working one.
    private void buildLocked(HostedBuild target, Uri game) throws Exception {
        FirmwareStore firmware = new FirmwareStore(this);
        if (!firmware.ready()) throw new IOException("Add the PS Vita system files first.");
        boolean imported = target.hasData();
        if (target.cardMissing()) throw new IOException("Put the SD card with the game files back in, then try again.");
        if (!imported && game == null) throw new IOException("Choose your game first.");
        Files.createDirectories(target.root);
        try (var files = Files.newDirectoryStream(target.root, ".build-*")) {
            for (Path path : files) HostedBuild.remove(path);
        }
        if (getFilesDir().getUsableSpace() < space(imported, HostedBuild.useCard(this))) throw new IOException("Free up more storage and try again.");
        Path work = Files.createTempDirectory(target.root, ".build-");
        Path log = target.root.resolve("build.log");
        Files.deleteIfExists(log);
        Path bin = new java.io.File(getApplicationInfo().nativeLibraryDir).toPath();
        Path python = bin.resolve("libvita_python.so");
        try {
            update(Stage.TOOLS, "", -1);
            Path tools = Files.createDirectory(work.resolve("tools"));
            Path firmwareDir = Files.createDirectory(work.resolve("firmware"));
            firmware.read().extractTo(firmwareDir);
            unpackTools(tools);
            for (String script : new String[]{"compile_guest.py", "patch_game.py"}) {
                try (var input = getAssets().open("build/" + script)) { Files.copy(input, work.resolve(script)); }
            }
            Path app0 = target.fs.resolve("app0");
            if (!imported) {
                update(Stage.GAME, "", -1);
                app0 = importGame(target, game, work);
                imported = true;
            }
            checkCancelled();
            Path eboot = VitaExecutable.requireElf(app0);
            Path generation = work.resolve("generated");
            update(Stage.ANALYZE, "", -1);
            run(tools, work, log, "generate_guest.sh", python, tools.resolve("nativ"), tools.resolve("packs"),
                    Paths.get(HostedBuild.TITLE), Paths.get("any"), eboot, firmwareDir, generation, app0);
            Path sources = generation.resolve("library/decrypted/" + HostedBuild.TITLE + "/recomp");
            run(tools, work, log, "patch_game.py", python, work.resolve("patch_game.py"), sources);
            for (String file : GUEST_FILES) Files.copy(tools.resolve(file), sources.resolve(file));
            Path module = Files.createDirectory(work.resolve("modules"));
            var memory = new ActivityManager.MemoryInfo();
            getSystemService(ActivityManager.class).getMemoryInfo(memory);
            update(Stage.COMPILE, "", -1);
            run(tools, work, log, "compile_guest.py", python, work.resolve("compile_guest.py"),
                    bin.resolve("libvita_zig.so"), tools.resolve("kit"), sources, bin.resolve("libmain.so"),
                    Paths.get(HostedBuild.MODULE), module,
                    Paths.get(Integer.toString(Runtime.getRuntime().availableProcessors())),
                    Paths.get(Long.toString(memory.availMem)));
            checkCancelled();
            update(Stage.INSTALL, "", -1);
            try (var images = Files.newDirectoryStream(sources, "*.img")) {
                for (Path image : images) Files.copy(image, module.resolve(image.getFileName()));
            }
            Files.copy(sources.resolve("launch.txt"), module.resolve("launch.txt"));
            if (!HostedBuild.complete(module)) throw new IOException("The compiler did not make a complete game.");
            HostedBuild.stamp(module);
            if (Files.exists(target.modules)) HostedBuild.move(target.modules, work.resolve("previous-modules"));
            HostedBuild.move(module, target.modules);
        } catch (Exception failure) {
            try (var writer = Files.newBufferedWriter(log, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND)) {
                writer.write(cancelled ? "Setup stopped." : failure.toString());
                writer.newLine();
            } catch (IOException loggingFailed) {
                failure.addSuppressed(loggingFailed);
            }
            throw failure;
        } finally {
            HostedBuild.remove(work);
        }
    }

    // The copied game is kept even if a later step fails, so trying again does not copy it twice.
    private Path importGame(HostedBuild target, Uri game, Path work) throws IOException {
        DumpFiles files = new DumpFiles(this);
        boolean onCard = HostedBuild.useCard(this);
        Path stage;
        long limit;
        if (onCard) {
            Path card = HostedBuild.card(this);
            if (card == null) throw new IOException("The SD card is not available. Put it back in and try again.");
            stage = Files.createDirectories(card).resolve(".incoming");
            HostedBuild.remove(stage);
            Files.createDirectory(stage);
            limit = card.toFile().getUsableSpace() - GIB / 8;
        } else {
            stage = Files.createDirectory(work.resolve("app0"));
            limit = getFilesDir().getUsableSpace() - WORK;
        }
        try {
            if (limit < GAME) throw new IOException("Free up " + (onCard ? "space on the SD card" : "more storage") + " and try again.");
            copyGame(files, game, stage, limit);
            target.installGame(stage, onCard);
        } finally {
            HostedBuild.remove(stage);
        }
        return target.fs.resolve("app0");
    }

    private void copyGame(DumpFiles files, Uri game, Path stage, long limit) throws IOException {
        if (DumpFiles.isTreeSelection(game)) {
            files.checkGame(game);
            files.copyTree(game, stage, limit, this::copiedBytes);
        } else {
            VitaDump.extract(files.input(game), stage, limit, this::copiedBytes);
            if (Files.isDirectory(stage.resolve("sce_pfs"))) throw new IOException(DumpFiles.ENCRYPTED);
            Path sfo = stage.resolve("sce_sys/param.sfo");
            if (!Files.isRegularFile(sfo)) throw new IOException(DumpFiles.NO_METADATA);
            try (var input = Files.newInputStream(sfo)) { DumpFiles.checkMetadata(input.readNBytes(128 * 1024)); }
        }
        VitaExecutable.requireElf(stage);
    }

    private void copiedBytes(long bytes) {
        try {
            checkCancelled();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastCopyUpdate >= 1000) {
            lastCopyUpdate = now;
            update(Stage.GAME, android.text.format.Formatter.formatShortFileSize(this, bytes) + " copied", -1);
        }
    }

    private void run(Path tools, Path work, Path log, String script, Path... arguments)
            throws IOException, InterruptedException {
        var words = new java.util.ArrayList<String>();
        // Register the isolated process group before letting it spawn workers,
        // so Cancel build stops the compiler and every child it started.
        words.addAll(java.util.List.of("/system/bin/setsid", "/system/bin/sh", "-c",
                "printf 'VITA_GROUP %s\\n' \"$$\"; IFS= read -r permit && [ \"$permit\" = start ] && exec \"$@\"",
                "vita-build"));
        int firstArgument = 0;
        if (script.endsWith(".py")) {
            words.add(arguments[0].toString());
            words.addAll(java.util.List.of("-B", "-u"));
            firstArgument = 1;
        } else {
            words.add("/system/bin/sh");
            words.add(tools.resolve(script).toString());
        }
        for (int i = firstArgument; i < arguments.length; i++) words.add(arguments[i].toString());
        ProcessBuilder command = new ProcessBuilder(words).directory(work.toFile()).redirectErrorStream(true);
        command.environment().put("PYTHONHOME", tools.resolve("python").toString());
        command.environment().put("PYTHONPATH", tools.resolve("bindings").toString());
        command.environment().put("PYTHONUNBUFFERED", "1");
        command.environment().put("LD_LIBRARY_PATH", tools.resolve("python/lib").toString());
        command.environment().put("ZIG_LIB_DIR", tools.resolve("zig-lib").toString());
        command.environment().put("ZIG_GLOBAL_CACHE_DIR", work.resolve("zig-cache").toString());
        command.environment().put("ZIG_LOCAL_CACHE_DIR", work.resolve("zig-local").toString());
        command.environment().put("TMPDIR", work.toString());
        checkCancelled();
        Process process = command.start();
        synchronized (GameBuildService.class) {
            activeProcess = process;
            if (cancelled) stopProcess();
        }
        String last = "";
        int compiled = 0;
        int sourceCount = 0;
        String workers = "";
        boolean finished = false;
        try (var input = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                var output = Files.newBufferedWriter(log, StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND)) {
            // Wait for the isolated process group before allowing it to spawn tools, so cancellation can reach its compiler workers.
            String group = input.readLine();
            if (group == null || !group.matches("VITA_GROUP [1-9][0-9]{0,9}")) {
                throw new IOException("Could not start an isolated Android build process.");
            }
            synchronized (GameBuildService.class) {
                activeGroup = Integer.parseInt(group.substring("VITA_GROUP ".length()));
                checkCancelled();
            }
            checkCancelled();
            try (var permit = process.getOutputStream()) {
                permit.write("start\n".getBytes(StandardCharsets.US_ASCII));
            }
            for (String line; (line = input.readLine()) != null; ) {
                output.write(line);
                output.newLine();
                output.flush();
                if (!line.isBlank()) last = line;
                if (script.equals("generate_guest.sh") && line.matches("Analyzing PCS[A-I][0-9]{5}")) {
                    update(Stage.ANALYZE, "Finding every function in the game", -1);
                } else if (script.equals("generate_guest.sh") && line.matches("Generating PCS[A-I][0-9]{5} native sources")) {
                    update(Stage.TRANSLATE, "Turning the game's code into C", -1);
                } else if (script.equals("compile_guest.py")) {
                    if (line.matches("Compiling [0-9]+ native files")) {
                        sourceCount = Integer.parseInt(line.split(" ")[1]);
                        update(Stage.COMPILE, "0 of " + sourceCount + " files compiled", 0);
                    } else if (line.startsWith("Compiler workers: ")) {
                        workers = line.substring("Compiler workers: ".length());
                        update(Stage.COMPILE, compiled + " of " + sourceCount + " files compiled · " + workers,
                                sourceCount == 0 ? -1 : Math.min(1000, 1000 * compiled / sourceCount));
                    } else if (sourceCount > 0 && line.startsWith("Compiled ")) {
                        compiled++;
                        update(Stage.COMPILE, compiled + " of " + sourceCount + " files compiled"
                                + (workers.isEmpty() ? "" : " · Up to " + workers),
                                Math.min(1000, 1000 * compiled / sourceCount));
                    } else if (line.equals("Linking native module")) {
                        update(Stage.LINK, "Putting the compiled files together", -1);
                    }
                }
            }
            checkCancelled();
            if (process.waitFor() != 0) {
                throw new IOException(last.isEmpty() ? "The build tool stopped." : last);
            }
            finished = true;
        } finally {
            synchronized (GameBuildService.class) {
                if (!finished) stopProcess();
                activeGroup = 0;
                activeProcess = null;
            }
            if (!finished) process.waitFor();
        }
    }

    private void unpackTools(Path directory) throws IOException {
        try (var zip = new ZipInputStream(getAssets().open("builder.zip"))) {
            byte[] buffer = new byte[128 * 1024];
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                checkCancelled();
                Path target = directory.resolve(entry.getName()).normalize();
                if (!target.startsWith(directory)) throw new IOException("Invalid build toolkit.");
                if (entry.isDirectory()) continue;
                Files.createDirectories(target.getParent());
                try (var output = Files.newOutputStream(target, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    for (int count; (count = zip.read(buffer)) != -1; ) {
                        checkCancelled();
                        output.write(buffer, 0, count);
                    }
                }
            }
        }
    }
}
