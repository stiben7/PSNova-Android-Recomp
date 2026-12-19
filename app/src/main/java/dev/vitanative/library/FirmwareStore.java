package dev.vitanative.library;

import android.content.Context;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipInputStream;

/** A shared firmware ZIP in app-private storage. Preparation publishes only a fully verified archive. */
final class FirmwareStore {
    private static final Object PREPARATION = new Object();
    private static final long PUP_SIZE = 133_834_240L;
    private static final String PUP_SHA256 = "6ef6dc8da6db026f28647713e473486d770087a605c52a8d751bfca7478386cf";
    // Sony links to this HTTP endpoint. The exact size and pinned SHA-256 authenticate the file before extraction.
    private static final String DOWNLOAD = "http://dus01.psv.update.playstation.net/update/psv/image/"
            + "2022_0209/rel_f2c7b12fe85496ec88a0391b514d6e3b/PSVUPDAT.PUP";
    private final Context context;
    private final Path archive;

    FirmwareStore(Context context) {
        this.context = context.getApplicationContext();
        archive = context.getFilesDir().toPath().resolve("firmware-3.74.zip");
    }

    boolean ready() { return Files.isRegularFile(archive); }

    FirmwareArchive read() throws IOException {
        try (var input = Files.newInputStream(archive)) {
            return FirmwareArchive.readStoredZip(input);
        }
    }

    void select(Uri file) throws Exception {
        synchronized (PREPARATION) {
            try (var input = open(file)) {
                accept(input);
            }
        }
    }

    void download() throws Exception {
        synchronized (PREPARATION) {
            var connection = (HttpURLConnection) new URL(DOWNLOAD).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            try {
                if (connection.getResponseCode() != 200) {
                    throw new IOException("PlayStation’s firmware download failed. Try again or select a downloaded PUP.");
                }
                try (var input = connection.getInputStream()) {
                    unpackPup(input);
                }
            } finally {
                connection.disconnect();
            }
        }
    }

    private void accept(BufferedInputStream input) throws Exception {
        if (FirmwareArchive.isPup(input)) {
            unpackPup(input);
        } else {
            store(FirmwareArchive.readZip(input));
        }
    }

    private BufferedInputStream open(Uri file) throws IOException {
        InputStream stream = context.getContentResolver().openInputStream(file);
        if (stream == null) throw new IOException("Android could not open the selected firmware.");
        return new BufferedInputStream(stream);
    }

    private void store(FirmwareArchive firmware) throws IOException {
        Path temp = Files.createTempFile(archive.getParent(), ".firmware-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temp)) {
                firmware.writeZip(output);
            }
            Files.move(temp, archive, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void unpackPup(InputStream input) throws Exception {
        if (context.getCacheDir().getUsableSpace() < 550L * 1024 * 1024) {
            throw new IOException("Free at least 550 MB of internal storage to prepare firmware.");
        }
        Path work = Files.createTempDirectory(context.getCacheDir().toPath(), "vita-firmware-");
        try {
            Path pup = work.resolve("PSVUPDAT.PUP");
            copyVerifiedPup(input, pup);
            prepareArchive(work, pup);
        } finally {
            HostedBuild.remove(work);
        }
    }

    private void prepareArchive(Path work, Path input) throws Exception {
        Path output = Files.createDirectory(work.resolve("modules"));
        unpackExtractor(work);
        Path runner = new java.io.File(context.getApplicationInfo().nativeLibraryDir, "libvita_python.so").toPath();
        ProcessBuilder command = new ProcessBuilder("/system/bin/sh", work.resolve("extract_firmware.sh").toString(),
                runner.toString(), work.toString(), input.toString(), output.toString(), work.resolve("unpacked").toString());
        command.directory(work.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("extract.log").toFile());
        command.environment().put("PYTHONHOME", work.resolve("python").toString());
        command.environment().put("PYTHONPATH", work.resolve("bindings").toString());
        command.environment().put("LD_LIBRARY_PATH", work.resolve("python/lib").toString());
        command.environment().put("TMPDIR", work.toString());
        Process process = command.start();
        try {
            if (!process.waitFor(3, TimeUnit.MINUTES) || process.exitValue() != 0) {
                throw new IOException("Could not prepare the PS Vita firmware. Try a verified firmware ZIP.");
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
        store(FirmwareArchive.fromExtracted(output));
    }

    private void unpackExtractor(Path work) throws IOException {
        try (var zip = new ZipInputStream(context.getAssets().open("builder.zip"))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName();
                if (!(name.startsWith("python/lib/") || name.startsWith("bindings/Crypto/")
                        || name.startsWith("nativ/decrypt/vitadecrypt/") || name.equals("extract_firmware.sh"))) continue;
                Path file = work.resolve(name).normalize();
                if (!file.startsWith(work)) throw new IOException("Invalid firmware toolkit.");
                if (entry.isDirectory()) continue;
                Files.createDirectories(file.getParent());
                Files.copy(zip, file);
            }
        }
    }

    private static void copyVerifiedPup(InputStream input, Path path) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        String error = "Choose the full official PS Vita 3.74 system update (PSVUPDAT.PUP).";
        try (var output = Files.newOutputStream(path)) {
            byte[] buffer = new byte[128 * 1024];
            for (int count; (count = input.read(buffer)) != -1; ) {
                total += count;
                if (total > PUP_SIZE) throw new IOException(error);
                digest.update(buffer, 0, count);
                output.write(buffer, 0, count);
            }
        }
        if (total != PUP_SIZE || !PUP_SHA256.equals(hex(digest.digest()))) throw new IOException(error);
    }

    private static String hex(byte[] digest) {
        return String.format(java.util.Locale.ROOT, "%064x", new java.math.BigInteger(1, digest));
    }
}
