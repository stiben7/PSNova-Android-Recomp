package dev.vitanative.library;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Prepares an already decrypted dump for a specific Project Nativ build. */
public final class VitaDump {
    private static final String WRAPPER = HostedBuild.TITLE + "/";
    private static final int MAX_ENTRIES = 65536;

    private VitaDump() {}

    /** Extract into an empty staging directory. Only the caller may promote validated data. */
    public static void extract(InputStream input, Path stage, long byteLimit, LongConsumer progress) throws IOException {
        if (input == null) throw new IOException("Couldn't open the game archive.");
        Set<String> paths = new HashSet<>();
        long written = 0;
        int entries = 0;
        boolean wrapped = false;
        String prefix = "";
        byte[] buffer = new byte[128 * 1024];
        try (ZipInputStream zip = new ZipInputStream(input)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (++entries > MAX_ENTRIES) throw new IOException("Too many entries in the game archive.");
                String name = entry.getName();
                if (entries == 1) {
                    wrapped = name.startsWith(WRAPPER) || name.startsWith("app0/");
                    if (wrapped) prefix = name.substring(0, name.indexOf('/') + 1);
                }
                if (wrapped && !name.startsWith(prefix)) {
                    throw new IOException("The ZIP must hold only the game folder.");
                }
                if (entry.isDirectory() && zip.read() != -1) {
                    throw new IOException("Unexpected data in a directory entry.");
                }
                if (wrapped && name.equals(prefix)) continue;
                String relative = wrapped ? name.substring(prefix.length()) : name;
                if (entry.isDirectory()) relative = relative.substring(0, relative.length() - 1);
                validatePath(relative);
                if (!paths.add(relative)) throw new IOException("Duplicate path in the game archive.");
                Path output = stage.resolve(relative);
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                    continue;
                }
                Files.createDirectories(output.getParent());
                try (var sink = Files.newOutputStream(output, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    for (int count; (count = zip.read(buffer)) != -1; ) {
                        if (count > byteLimit - written) throw new IOException("The game archive is larger than expected.");
                        written += count;
                        progress.accept(written);
                        sink.write(buffer, 0, count);
                    }
                }
            }
        }
        if (!paths.contains("eboot.bin")) throw new IOException("The ZIP has no eboot.bin at its top level.");
    }

    static void validatePath(String path) throws IOException {
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")
                    || part.chars().anyMatch(ch -> ch < 32 || ch == '\\' || ch == ':')) {
                throw new IOException("Invalid path in the game archive.");
            }
        }
    }
}
