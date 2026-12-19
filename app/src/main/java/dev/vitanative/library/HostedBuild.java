package dev.vitanative.library;

import android.content.Context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.stream.Collectors;

/** Where the player's game lives inside the app, and whether it is ready to play. */
public final class HostedBuild {
    public static final String TITLE = "PCSG00351";
    public static final String NAME = "Phantasy Star Nova";
    public static final String VERSION = "1.05";
    public static final String MODULE = "libvitanative_pcsg00351.so";
    // Raise this when the game has to be built again after an app update. The copied game files are kept.
    private static final String BUILD = "1";
    private static final String STAMP = "build.id";

    final Path root;
    final Path fs;
    final Path modules;

    HostedBuild(Context context) {
        root = context.getFilesDir().toPath().resolve("games").resolve(TITLE);
        fs = root.resolve("fs");
        modules = root.resolve("modules");
    }

    /** The game files were copied completely: the stamp is written last. */
    boolean hasData() {
        return Files.isRegularFile(fs.resolve("app0/eboot.bin")) && TITLE.equals(read(fs.resolve("app0.id")));
    }

    /** The game files are on an SD card that is not in the device now. */
    boolean cardMissing() {
        Path app0 = fs.resolve("app0");
        return Files.isSymbolicLink(app0) && !Files.isDirectory(app0);
    }

    /** The app's own folder on the SD card, or null without a card. It needs no storage permission. */
    static Path card(Context context) {
        java.io.File[] folders = context.getExternalFilesDirs(null);
        for (int i = 1; i < folders.length; i++) {
            if (folders[i] != null && android.os.Environment.MEDIA_MOUNTED.equals(
                    android.os.Environment.getExternalStorageState(folders[i]))) return folders[i].toPath();
        }
        return null;
    }

    static boolean useCard(Context context) {
        return card(context) != null && context.getSharedPreferences("setup", Context.MODE_PRIVATE).getBoolean("sd_card", true);
    }

    static void useCard(Context context, boolean use) {
        context.getSharedPreferences("setup", Context.MODE_PRIVATE).edit().putBoolean("sd_card", use).apply();
    }

    /** Put a checked copy of the game in place. A copy on the SD card is linked into the game's own folder. */
    void installGame(Path stage, boolean onCard) throws IOException {
        Files.createDirectories(fs);
        removeGame();
        Path app0 = fs.resolve("app0");
        if (onCard) {
            Path data = stage.resolveSibling("app0");
            remove(data);
            move(stage, data);
            Files.createSymbolicLink(app0, data);
        } else move(stage, app0);
        Files.write(fs.resolve("app0.id"), TITLE.getBytes(StandardCharsets.UTF_8));
    }

    void removeGame() throws IOException {
        Path app0 = fs.resolve("app0");
        Files.deleteIfExists(fs.resolve("app0.id"));
        Path data = Files.isSymbolicLink(app0) ? Files.readSymbolicLink(app0) : null;
        remove(app0);
        if (data != null) remove(data);
    }

    boolean ready() { return hasData() && BUILD.equals(read(modules.resolve(STAMP))) && complete(modules); }

    /** A game built by an older version of the app. */
    boolean outdated() { return hasData() && complete(modules) && !ready(); }

    public static boolean ready(Context context) { return new HostedBuild(context).ready(); }

    static boolean complete(Path dir) {
        return Files.isRegularFile(dir.resolve(MODULE)) && Files.isRegularFile(dir.resolve("game.img"))
                && Files.isRegularFile(dir.resolve("launch.txt"));
    }

    static void stamp(Path modules) throws IOException {
        Files.write(modules.resolve(STAMP), BUILD.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
        } catch (IOException missing) {
            return "";
        }
    }

    static void move(Path from, Path to) throws IOException {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
    }

    static void remove(Path tree) throws IOException {
        if (!Files.exists(tree, LinkOption.NOFOLLOW_LINKS)) return;
        try (var paths = Files.walk(tree)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.delete(path);
        }
    }
}
