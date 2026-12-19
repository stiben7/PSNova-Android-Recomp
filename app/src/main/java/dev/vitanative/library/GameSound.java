package dev.vitanative.library;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a sound of the game's sound banks (CRI ACB) into WAV data. It knows the two kinds the menu sounds use:
 * CRI ADX and Sony HE-VAG. The HE-VAG filter table is from vgmstream (https://github.com/vgmstream/vgmstream):
 *
 *   Copyright (c) 2008-2025 Adam Gashlin, Fastelbja, Ronny Elfert, bnnm, Christopher Snowhill,
 *   NicknineTheEagle, bxaimc, Thealexbarney, CyberBotX, EdnessP, et al
 *
 *   Permission to use, copy, modify, and distribute this software for any purpose with or without
 *   fee is hereby granted, provided that the above copyright notice and this permission notice
 *   appear in all copies.
 *
 *   THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO THIS
 *   SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL
 *   THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY
 *   DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF
 *   CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE
 *   OR PERFORMANCE OF THIS SOFTWARE.
 */
final class GameSound {
    private static final int[] HEVAG = {
            0, 0, 0, 0, 7680, 0, 0, 0, 14720, -6656, 0, 0, 12544, -7040, 0, 0,
            15616, -7680, 0, 0, 14731, -7059, 0, 0, 14507, -7366, 0, 0, 13920, -7522, 0, 0,
            13133, -7680, 0, 0, 12028, -7680, 0, 0, 10764, -7680, 0, 0, 9359, -7680, 0, 0,
            7832, -7680, 0, 0, 6201, -7680, 0, 0, 4488, -7680, 0, 0, 2717, -7680, 0, 0,
            910, -7680, 0, 0, -910, -7680, 0, 0, -2717, -7680, 0, 0, -4488, -7680, 0, 0,
            -6201, -7680, 0, 0, -7832, -7680, 0, 0, -9359, -7680, 0, 0, -10764, -7680, 0, 0,
            -12028, -7680, 0, 0, -13133, -7680, 0, 0, -13920, -7522, 0, 0, -14507, -7366, 0, 0,
            -14731, -7059, 0, 0, 5376, -9216, 3328, -3072, -6400, -7168, -3328, -2304, -10496, -7424, -3584, -1024,
            -167, -2722, -494, -541, -7430, -2221, -2298, 424, -8001, -3166, -2814, 289, 6018, -4750, 2649, -1298,
            3798, -6946, 3875, -1216, -8237, -2596, -2071, 227, 9199, 1982, -1382, -2316, 13021, -3044, -3792, 1267,
            13112, -4487, -2250, 1665, -1668, -3744, -6456, 840, 7819, -4328, 2111, -506, 9571, -1336, -757, 487,
            10032, -2562, 300, 199, -4745, -4122, -5486, -1493, -5896, 2378, -4787, -6947, -1193, -9117, -1237, -3114,
            2783, -7108, -1575, -1447, -7334, -2062, -2212, 446, 6127, -2577, -315, -18, 9457, -1858, 102, 258,
            7876, -4483, 2126, -538, -7172, -1795, -2069, 482, -7358, -2102, -2233, 440, -9170, -3509, -2674, -391,
            -2638, -2647, -1929, -1637, 1873, 9183, 1860, -5746, 9214, 1859, -1124, -2427, 13204, -3012, -4139, 1370,
            12437, -4792, -256, 622, -2653, -1144, -3182, -6878, 9331, -1048, -828, 507, 1642, -620, -946, -4229,
            4246, -7585, -533, -2259, -8988, -3891, -2807, 44, -2562, -2735, -1730, -1899, 3182, -483, -714, -1421,
            7937, -3844, 2821, -1019, 10069, -2609, 314, 195, 8400, -3297, 1551, -155, -8529, -2775, -2432, -336,
            9477, -1882, 108, 256, 75, -2241, -298, -6937, -9143, -4160, -2963, 5, -7270, -1958, -2156, 460,
            -2740, 3745, 5936, -1089, 8993, 1948, -683, -2704, 13101, -2835, -3854, 1055, 9543, -1961, 130, 250,
            5272, -4270, 3124, -3157, -7696, -3383, -2907, -456, 7309, 2523, 434, -2461, 10275, -2867, 391, 172,
            10940, -3721, 665, 97, 24, -310, -1262, 320, -8122, -2411, -2311, -271, -8511, -3067, -2337, 163,
            326, -3846, 419, -933, 8895, 2194, -541, -2880, 12073, -1876, -2017, -601, 8729, -3423, 1674, -169,
            12950, -3847, -3007, 1946, 10038, -2570, 302, 198, 9385, -2757, 1008, 41, -4720, -5006, -2852, -1161,
            7869, -4326, 2135, -501, 2450, -8597, 1299, -2780, 10192, -2763, 360, 181, 11313, -4213, 833, 53,
            10154, -2716, 345, 185, 9638, -1417, -737, 482, 3854, -4554, 2843, -3397, 6699, -5659, 2249, -1074,
            11082, -3908, 728, 80, -1026, -9810, -805, -3462, 10396, -3746, 1367, -96, 10287, 988, -1915, -1437,
            7953, 3878, -764, -3263, 12689, -3375, -3354, 2079, 6641, 3166, 231, -2089, -2348, -7354, -1944, -4122,
            9290, -4039, 1885, -246, 4633, -6403, 1748, -1619, 11247, -4125, 802, 61, 9807, -2284, 219, 222,
            9736, -1536, -706, 473, 8440, -3436, 1562, -176, 9307, -1021, -835, 509, 1698, -9025, 688, -3037,
            10214, -2791, 368, 179, 8390, 3248, -758, -2989, 7201, 3316, 46, -2614, -88, -7809, -538, -4571,
            6193, -5189, 2760, -1245, 12325, -1290, -3284, 253, 13064, -4075, -2824, 1877, 5333, 2999, 775, -1132,
    };

    private GameSound() {}

    /** The sound with this name. Some have several takes, and the game picks one each time. */
    static List<byte[]> wav(byte[] bank, String name) throws IOException {
        try {
            var head = new GameArchive.Table(bank);
            var names = new GameArchive.Table(head.blob(0, "CueNameTable"));
            for (int i = 0; i < names.rows; i++) {
                if (!names.text(i, "CueName").equals(name)) continue;
                var cues = new GameArchive.Table(head.blob(0, "CueTable"));
                int cue = (int) names.number(i, "CueIndex");
                if (cues.number(cue, "ReferenceType") != 2) break;
                List<Integer> waves = new ArrayList<>();
                collect(new GameArchive.Table(head.blob(0, "SynthTable")), (int) cues.number(cue, "ReferenceIndex"), waves, 0);
                var table = new GameArchive.Table(head.blob(0, "WaveformTable"));
                byte[] store = head.blob(0, "AwbFile");
                List<byte[]> out = new ArrayList<>();
                for (int wave : waves) {
                    byte[] sound = entry(store, (int) table.number(wave, "Id"));
                    long kind = table.number(wave, "EncodeType");
                    if (kind == 0) out.add(adx(sound));
                    else if (kind == 10) out.add(hevag(sound));
                }
                return out;
            }
            return List.of();
        } catch (IndexOutOfBoundsException | NegativeArraySizeException | IllegalArgumentException broken) {
            throw new IOException("The sound " + name + " can not be read", broken);
        }
    }

    private static void collect(GameArchive.Table synths, int synth, List<Integer> waves, int depth) throws IOException {
        ByteBuffer items = ByteBuffer.wrap(synths.blob(synth, "ReferenceItems"));
        while (items.remaining() >= 4) {
            int type = items.getShort(), index = items.getShort() & 0xffff;
            if (type == 1) waves.add(index);
            else if (type == 2 && depth < 6) collect(synths, index, waves, depth + 1);
        }
    }

    /** One sound of the bank's AFS2 store. */
    private static byte[] entry(byte[] store, int id) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(store).order(ByteOrder.LITTLE_ENDIAN);
        if (in.getInt(0) != 0x32534641 || store[5] != 4 || store[6] != 2) throw new IOException("An unknown sound store");
        int count = in.getInt(8), align = Math.max(1, in.getShort(12) & 0xffff);
        for (int i = 0; i < count; i++) {
            if ((in.getShort(16 + 2 * i) & 0xffff) != id) continue;
            int offsets = 16 + 2 * count + 4 * i;
            int start = (in.getInt(offsets) + align - 1) / align * align;
            return java.util.Arrays.copyOfRange(store, start, in.getInt(offsets + 4));
        }
        throw new IOException("The store has no sound " + id);
    }

    private static byte[] adx(byte[] sound) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(sound);
        int block = sound[5], channels = sound[7], rate = in.getInt(8), samples = in.getInt(12);
        if (sound[4] != 3 || block != 18 || sound[6] != 4 || channels < 1 || channels > 2 || sound[19] != 0) {
            throw new IOException("An unknown kind of ADX sound");
        }
        double a = Math.sqrt(2) - Math.cos(2 * Math.PI * in.getShort(16) / rate), b = Math.sqrt(2) - 1;
        double c = (a - Math.sqrt((a + b) * (a - b))) / b;
        int first = (int) (c * 8192), second = (int) (c * c * -4096);
        short[] out = new short[samples * channels];
        int[] last = new int[channels], before = new int[channels];
        int at = in.getShort(2) + 4;
        for (int done = 0; done < samples && at + block * channels <= sound.length; done += 32) {
            for (int k = 0; k < channels; k++, at += block) {
                int scale = in.getShort(at);
                if (scale < 0) return wave(out, channels, rate);
                for (int i = 0; i < 32 && done + i < samples; i++) {
                    int code = sound[at + 2 + i / 2];
                    code = i % 2 == 0 ? code >> 4 : code << 28 >> 28;
                    int value = clamp(code * (scale + 1) + (first * last[k] + second * before[k] >> 12));
                    before[k] = last[k];
                    last[k] = value;
                    out[(done + i) * channels + k] = (short) value;
                }
            }
        }
        return wave(out, channels, rate);
    }

    private static byte[] hevag(byte[] sound) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(sound);
        if (in.getInt(0) != 0x56414770) throw new IOException("An unknown kind of VAG sound");
        int frames = Math.min(in.getInt(12), sound.length - 48) / 16, count = 0;
        short[] out = new short[frames * 28];
        float[] past = new float[4];
        for (int f = 0; f < frames; f++) {
            int at = 48 + 16 * f, shift = sound[at] & 15, flag = sound[at + 1] & 15;
            int filter = ((sound[at] >> 4 & 15) | (sound[at + 1] & 0xf0)) & 127;
            if (flag == 7) break;
            for (int i = 0; i < 28; i++) {
                int code = sound[at + 2 + i / 2] >> (i % 2 == 0 ? 0 : 4) << 28 >> 28;
                float value = code << 12 >> shift;
                for (int k = 0; k < 4; k++) value += past[k] * HEVAG[filter * 4 + k] / 8192f;
                System.arraycopy(past, 0, past, 1, 3);
                past[0] = value;
                out[count++] = (short) clamp(Math.round(value));
            }
        }
        return wave(java.util.Arrays.copyOf(out, count), 1, in.getInt(16));
    }

    private static int clamp(int value) { return Math.max(-32768, Math.min(32767, value)); }

    private static byte[] wave(short[] samples, int channels, int rate) {
        int size = samples.length * 2;
        ByteBuffer out = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46464952).putInt(36 + size).putInt(0x45564157).putInt(0x20746d66).putInt(16).putShort((short) 1)
                .putShort((short) channels).putInt(rate).putInt(rate * channels * 2).putShort((short) (channels * 2))
                .putShort((short) 16).putInt(0x61746164).putInt(size);
        for (short sample : samples) out.putShort(sample);
        return out.array();
    }
}
