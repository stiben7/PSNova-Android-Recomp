package dev.vitanative.library;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** The home menu's sounds: the game's own, read from the player's copy. The app ships none. */
final class MenuSounds {
    private static final String BANK = "Interface_System_Resident.acb";
    private static final String MOVE = "10_interface_cursor_moving", PRESS = "10_interface_decision";

    private final SharedPreferences choice;
    private final SoundPool pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
    private final List<Integer> move = new ArrayList<>(), press = new ArrayList<>();
    private boolean closed;
    private int turn;

    MenuSounds(Activity activity) { choice = activity.getSharedPreferences("home", Context.MODE_PRIVATE); }

    boolean on() { return choice.getBoolean("sounds", true); }
    void turn(boolean on) {
        choice.edit().putBoolean("sounds", on).apply();
        if (!on) pool.autoPause();
    }

    /** Slow the first time. Call it away from the screen's thread. */
    void load(Context context, HostedBuild build) {
        try {
            byte[][] bank = new byte[1][];
            load(context, build, bank, MOVE, move);
            load(context, build, bank, PRESS, press);
        } catch (IOException | RuntimeException odd) {
            Log.w("PSNova", "The menu sounds can not be read", odd);
        }
    }

    private void load(Context context, HostedBuild build, byte[][] bank, String name, List<Integer> into) throws IOException {
        Path folder = context.getCacheDir().toPath().resolve("sounds-1");
        List<Path> files = new ArrayList<>();
        for (int i = 0; Files.isRegularFile(folder.resolve(name + "-" + i + ".wav")); i++) files.add(folder.resolve(name + "-" + i + ".wav"));
        if (files.isEmpty()) {
            if (bank[0] == null) bank[0] = GameArchive.read(build, BANK);
            if (bank[0] == null) return;
            Files.createDirectories(folder);
            for (byte[] sound : GameSound.wav(bank[0], name)) {
                Path file = folder.resolve(name + "-" + files.size() + ".wav"), part = folder.resolve("sound.part");
                Files.write(part, sound);
                Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
                files.add(file);
            }
        }
        synchronized (this) {
            if (!closed) for (Path file : files) into.add(pool.load(file.toString(), 1));
        }
    }

    void move() { play(move, 0.6f); }
    void press() { play(press, 0.8f); }

    private synchronized void play(List<Integer> takes, float volume) {
        if (closed || takes.isEmpty() || !on()) return;
        pool.play(takes.get(turn++ % takes.size()), volume, volume, 1, 0, 1f);
    }

    synchronized void close() {
        closed = true;
        pool.release();
    }
}
