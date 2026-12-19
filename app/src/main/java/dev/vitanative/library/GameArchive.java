package dev.vitanative.library;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads single files out of the player's copy of the game (CRI CPK archives). The patch comes before the base game. */
final class GameArchive {
    private static final String[] ARCHIVES = {"NOVA_FileList_Vita_patch.cpk", "NOVA_FileList_Vita.cpk"};
    private static final int LIMIT = 64 << 20;

    private GameArchive() {}

    /** The file's bytes, or null when the game does not have it. */
    static byte[] read(HostedBuild build, String name) throws IOException {
        for (String archive : ARCHIVES) {
            Path path = build.fs.resolve("app0").resolve(archive);
            if (!Files.isRegularFile(path)) continue;
            byte[] found = read(path, name);
            if (found != null) return found;
        }
        return null;
    }

    static byte[] read(Path path, String name) throws IOException {
        try (FileChannel file = FileChannel.open(path)) {
            Table header = chunk(file, 0);
            long toc = header.number(0, "TocOffset"), content = header.number(0, "ContentOffset");
            if (toc <= 0) return null;
            Table files = chunk(file, toc);
            int names = files.column("FileName");
            byte[] wanted = name.getBytes(StandardCharsets.UTF_8);
            for (int row = 0; row < files.rows; row++) {
                if (!files.textIs(row, names, wanted)) continue;
                long size = files.number(row, "FileSize");
                if (size != files.number(row, "ExtractSize") || size > LIMIT) return null; // packed: none of ours are
                return bytes(file, (content > 0 ? Math.min(toc, content) : toc) + files.number(row, "FileOffset"), (int) size);
            }
            return null;
        } catch (IndexOutOfBoundsException | java.nio.BufferUnderflowException broken) {
            throw new IOException("This is not an archive the app can read: " + path.getFileName(), broken);
        }
    }

    private static Table chunk(FileChannel file, long at) throws IOException {
        long size = Long.reverseBytes(ByteBuffer.wrap(bytes(file, at + 8, 8)).getLong());
        if (size <= 0 || size > LIMIT) throw new IOException("A table in the archive has a wrong size");
        return new Table(bytes(file, at + 16, (int) size));
    }

    private static byte[] bytes(FileChannel file, long at, int size) throws IOException {
        ByteBuffer out = ByteBuffer.allocate(size);
        while (out.hasRemaining()) {
            int got = file.read(out, at + out.position());
            if (got < 0) throw new EOFException("The archive ends too early");
        }
        return out.array();
    }

    /** CRI's "@UTF" table: the archive index and the sound banks are made of these. */
    static final class Table {
        final int rows;
        private final ByteBuffer data;
        private final int body, texts, blobs, stride;
        private final String[] names;
        private final int[] kind, place; // where the value is: in the row, or one value for all rows
        private final boolean[] perRow;

        Table(byte[] bytes) throws IOException {
            if (bytes.length < 32) throw new IOException("A table is too short");
            if (bytes[0] != '@') {
                bytes = bytes.clone();
                for (int i = 0, key = 0x655f; i < bytes.length; i++, key *= 0x4115) bytes[i] ^= (byte) key;
            }
            data = ByteBuffer.wrap(bytes);
            if (data.getInt(0) != 0x40555446) throw new IOException("A table has a wrong start");
            body = data.getInt(8) + 8;
            texts = data.getInt(12) + 8;
            blobs = data.getInt(16) + 8;
            int columns = data.getShort(24) & 0xffff;
            stride = data.getShort(26) & 0xffff;
            rows = data.getInt(28);
            names = new String[columns];
            kind = new int[columns];
            place = new int[columns];
            perRow = new boolean[columns];
            int at = 32, inRow = 0;
            for (int i = 0; i < columns; i++) {
                int flags = data.get(at++);
                kind[i] = flags & 15;
                if ((flags & 0x10) != 0) {
                    names[i] = text(data.getInt(at));
                    at += 4;
                }
                if ((flags & 0x20) != 0) {
                    place[i] = at;
                    at += size(kind[i]);
                } else if ((flags & 0x40) != 0) {
                    perRow[i] = true;
                    place[i] = inRow;
                    inRow += size(kind[i]);
                } else {
                    place[i] = -1;
                }
            }
        }

        private static int size(int kind) throws IOException {
            return switch (kind) {
                case 0, 1 -> 1;
                case 2, 3 -> 2;
                case 4, 5, 8, 10 -> 4;
                case 6, 7, 9, 11 -> 8;
                default -> throw new IOException("A table has an unknown column");
            };
        }

        private String text(int offset) {
            int start = texts + offset, end = start;
            while (data.get(end) != 0) end++;
            return new String(data.array(), start, end - start, StandardCharsets.UTF_8);
        }

        int column(String name) throws IOException {
            for (int i = 0; i < names.length; i++) if (name.equals(names[i])) return i;
            throw new IOException("A table has no " + name);
        }

        private int at(int row, int column) { return perRow[column] ? body + row * stride + place[column] : place[column]; }

        long number(int row, String name) throws IOException {
            int column = column(name), at = at(row, column);
            if (at < 0) return 0;
            return switch (kind[column]) {
                case 0, 1 -> data.get(at) & 0xff;
                case 2, 3 -> data.getShort(at) & 0xffff;
                case 4, 5 -> data.getInt(at) & 0xffffffffL;
                default -> data.getLong(at);
            };
        }

        String text(int row, String name) throws IOException {
            int at = at(row, column(name));
            return at < 0 ? "" : text(data.getInt(at));
        }

        boolean textIs(int row, int column, byte[] wanted) {
            int start = texts + data.getInt(at(row, column));
            for (int i = 0; i < wanted.length; i++) if (data.get(start + i) != wanted[i]) return false;
            return data.get(start + wanted.length) == 0;
        }

        byte[] blob(int row, String name) throws IOException {
            int at = at(row, column(name));
            if (at < 0) return new byte[0];
            int start = blobs + data.getInt(at);
            return java.util.Arrays.copyOfRange(data.array(), start, start + data.getInt(at + 4));
        }
    }
}
