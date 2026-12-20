package dev.vitanative.library;

import android.content.Context;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * "Screen shape", the same setting as in the game's Graphics menu (settings key screen_shape). A narrower shape like 4:3
 * trims the sides of the picture and moves the HUD in. It is a shared setting, so it is written as the game writes it:
 * into the shared settings.ini, and taken out of the game's own file, where it would win.
 */
public final class ScreenShape {
    private static final String KEY = "screen_shape";
    public static final String[] IDS = {"auto", "16:9", "16:10", "3:2", "4:3"};
    public static final String[] NAMES = {"Auto", "16:9", "16:10", "3:2", "4:3"};

    private ScreenShape() {}

    private static Path shared(Context context) { return context.getFilesDir().toPath().resolve("settings.ini"); }

    private static Path own(Context context) {
        return context.getFilesDir().toPath().resolve("games").resolve(HostedBuild.TITLE).resolve("settings.ini");
    }

    /** The index in IDS of the current choice (Auto when none is set). */
    public static int current(Context context) {
        String value = read(own(context));
        if (value == null) value = read(shared(context));
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(value)) return i;
        return 0;
    }

    public static void choose(Context context, int index) throws IOException {
        write(shared(context), IDS[index]);
        Path own = own(context);
        if (read(own) != null) write(own, null);
    }

    /** The device's screen in landscape, as "1920 x 1080 (16:9)" or the nearest shape. */
    public static String screen(Context context) {
        DisplayMetrics metrics = new DisplayMetrics();
        ((WindowManager) context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(metrics);
        int wide = Math.max(metrics.widthPixels, metrics.heightPixels), tall = Math.min(metrics.widthPixels, metrics.heightPixels);
        if (tall == 0) return "";
        double ratio = (double) wide / tall;
        String near = ratio < 1.4 ? "4:3" : ratio < 1.55 ? "3:2" : ratio < 1.68 ? "16:10" : ratio < 1.85 ? "16:9" : "wider than 16:9";
        return wide + " x " + tall + " (" + near + ")";
    }

    private static String read(Path file) {
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int equals = line.indexOf('=');
                if (equals > 0 && !line.trim().startsWith("#") && line.substring(0, equals).trim().equals(KEY))
                    return line.substring(equals + 1).trim();
            }
        } catch (IOException | RuntimeException none) {
            return null;
        }
        return null;
    }

    /** Sets the key in the file (null takes it out), keeping every other line as it is. */
    private static void write(Path file, String value) throws IOException {
        List<String> lines = new ArrayList<>();
        if (Files.isRegularFile(file)) lines.addAll(Files.readAllLines(file, StandardCharsets.UTF_8));
        boolean done = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int equals = line.indexOf('=');
            if (equals > 0 && !line.trim().startsWith("#") && line.substring(0, equals).trim().equals(KEY)) {
                if (value == null || done) { lines.remove(i--); continue; }
                lines.set(i, KEY + " = " + value);
                done = true;
            }
        }
        if (value != null && !done) lines.add(KEY + " = " + value);
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temp, lines, StandardCharsets.UTF_8);
        Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }
}
