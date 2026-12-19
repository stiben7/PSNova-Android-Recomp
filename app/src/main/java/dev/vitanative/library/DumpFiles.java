package dev.vitanative.library;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Reads and checks the folders that the player picks. */
final class DumpFiles {
    static final String NO_METADATA = "Choose the folder that holds the game's eboot.bin and sce_sys/param.sfo.";
    static final String ENCRYPTED = "This dump is still encrypted (it has a sce_pfs folder). Make a decrypted dump and try again.";
    private record Child(Uri uri, String name, long size, boolean directory) {}
    private final ContentResolver resolver;

    DumpFiles(Context context) { resolver = context.getContentResolver(); }

    static Uri treeDocument(Uri tree) {
        return isTreeSelection(tree)
                ? DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)) : tree;
    }

    static boolean isTreeSelection(Uri uri) {
        return DocumentsContract.isTreeUri(uri) && uri.getPathSegments().size() == 2;
    }

    static String readSfoTitleId(byte[] bytes) {
        return readSfoString(bytes, "TITLE_ID");
    }

    static String readSfoString(byte[] bytes, String field) {
        ByteBuffer sfo = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.length < 20 || sfo.getInt(0) != 0x46535000) return "";
        int keys = sfo.getInt(8);
        int values = sfo.getInt(12);
        int count = sfo.getInt(16);
        if (keys < 20 || values < keys || values > bytes.length || count < 0 || count > (keys - 20) / 16) return "";
        for (int i = 0; i < count; i++) {
            int entry = 20 + i * 16;
            int keyOffset = Short.toUnsignedInt(sfo.getShort(entry));
            if (keyOffset > values - keys - field.length() - 1) continue;
            int key = keys + keyOffset;
            if (!new String(bytes, key, field.length() + 1, StandardCharsets.US_ASCII).equals(field + "\0")) continue;
            int relative = sfo.getInt(entry + 12);
            int length = sfo.getInt(entry + 4);
            if (relative >= 0 && relative <= bytes.length - values
                    && length > 0 && length <= bytes.length - values - relative) {
                int start = values + relative;
                int end = start;
                while (end < start + length && bytes[end] != 0) end++;
                return new String(bytes, start, end - start, StandardCharsets.UTF_8);
            }
        }
        return "";
    }

    private List<Child> children(Uri directory) throws IOException {
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(directory, DocumentsContract.getDocumentId(directory));
        List<Child> found = new ArrayList<>();
        try (Cursor cursor = resolver.query(uri, new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE}, null, null, null)) {
            if (cursor == null) throw new IOException("Folder is unavailable.");
            while (cursor.moveToNext()) {
                found.add(new Child(DocumentsContract.buildDocumentUriUsingTree(directory, cursor.getString(0)),
                        cursor.getString(1), cursor.getLong(3), Document.MIME_TYPE_DIR.equals(cursor.getString(2))));
            }
        }
        return found;
    }

    InputStream input(Uri uri) throws IOException {
        InputStream input = resolver.openInputStream(uri);
        if (input == null) throw new IOException("File is unavailable.");
        return input;
    }

    void copyTree(Uri source, java.nio.file.Path destination, long limit,
                  java.util.function.LongConsumer progress) throws IOException {
        copyTree(source, destination, limit, 65536, progress);
    }

    void copyTree(Uri source, java.nio.file.Path destination, long limit, int entryLimit,
                  java.util.function.LongConsumer progress) throws IOException {
        Uri root = isTreeSelection(source) ? treeDocument(source) : source;
        copyDirectory(root, destination, 0, new long[2], limit, entryLimit, progress);
    }

    private void copyDirectory(Uri source, java.nio.file.Path destination, int depth, long[] totals, long limit,
                               int entryLimit, java.util.function.LongConsumer progress) throws IOException {
        if (depth > 32) throw new IOException("The selected folder is nested too deeply.");
        byte[] buffer = new byte[64 * 1024];
        for (Child entry : children(source)) {
            if (++totals[0] > entryLimit) throw new IOException("Too many entries in the selected folder.");
            String name = entry.name();
            if (name == null || name.contains("/")) throw new IOException("Invalid document name.");
            VitaDump.validatePath(name);
            java.nio.file.Path output = destination.resolve(name);
            if (entry.directory()) {
                java.nio.file.Files.createDirectory(output);
                copyDirectory(entry.uri(), output, depth + 1, totals, limit, entryLimit, progress);
            } else {
                try (InputStream contents = input(entry.uri());
                     OutputStream sink = java.nio.file.Files.newOutputStream(output,
                             java.nio.file.StandardOpenOption.CREATE_NEW)) {
                    for (int count; (count = contents.read(buffer)) != -1; ) {
                        totals[1] += count;
                        if (totals[1] > limit) throw new IOException("The selected folder is larger than expected.");
                        progress.accept(totals[1]);
                        sink.write(buffer, 0, count);
                    }
                }
            }
        }
    }

    private byte[] folderMetadata(List<Child> contents) throws IOException {
        for (Child folder : contents) {
            if (!folder.directory() || !folder.name().equalsIgnoreCase("sce_sys")) continue;
            for (Child file : children(folder.uri())) {
                if (file.name().equalsIgnoreCase("param.sfo") && !file.directory()) {
                    try (InputStream metadata = input(file.uri())) {
                        return metadata.readNBytes(128 * 1024);
                    }
                }
            }
        }
        throw new IOException(NO_METADATA);
    }

    /** Check the dump before copying it: the right game, the right version, and a decrypted executable. */
    void checkGame(Uri source) throws IOException {
        Uri root = isTreeSelection(source) ? treeDocument(source) : source;
        List<Child> contents = children(root);
        checkMetadata(folderMetadata(contents));
        for (Child child : contents) {
            if (child.directory() && child.name().equalsIgnoreCase("sce_pfs")) throw new IOException(ENCRYPTED);
        }
        VitaExecutable.inspect(name -> {
            for (Child file : contents) {
                if (!file.directory() && name.equals(file.name())) return input(file.uri());
            }
            return null;
        }).requireUsable();
    }

    static void checkMetadata(byte[] sfo) throws IOException {
        String title = readSfoTitleId(sfo);
        if (title.isEmpty()) throw new IOException(NO_METADATA);
        if (!HostedBuild.TITLE.equals(title)) {
            throw new IOException("This is a different game (" + title + "). This app plays Phantasy Star Nova, "
                    + HostedBuild.TITLE + ".");
        }
        String version = readSfoString(sfo, "APP_VER");
        if (!version.equals("0" + HostedBuild.VERSION)) {
            throw new IOException("This is version " + version.replaceFirst("^0", "") + " of the game. "
                    + "Install the official " + HostedBuild.VERSION + " update on your Vita and dump the game again.");
        }
    }
}
