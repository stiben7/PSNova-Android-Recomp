package dev.vitanative.library;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;

/**
 * The launcher's cover and logo, read from the player's own copy of the game. The app ships none of it.
 * The cover is the picture behind the game's LiveArea. The logo is put together from the title screen's own layers,
 * which are transparent. Should they be missing, it is cut out of the first manual page, where it is printed on paper:
 * everything the logo's blue glow encloses is kept, and the paper's colour is taken back out.
 */
final class GameArt {
    private static final int X = 158, Y = 238, W = 420, H = 250; // where the 960 x 544 page has the logo
    private static final int EDGE = 6; // the LiveArea picture has a light frame
    // The outline of the silver word and its sweep. Silver looks like the paper, so colour alone can not tell them apart.
    private static final int[] METAL = {178, 192, 186, 137, 204, 137, 217, 170, 222, 137, 236, 137, 250, 134, 268, 134,
            284, 119, 330, 103, 391, 96, 386, 102, 345, 111, 310, 121, 290, 135, 296, 140, 364, 137, 367, 193, 296, 193,
            290, 172, 281, 188, 262, 196, 236, 213, 200, 225, 150, 234, 92, 241, 98, 234, 140, 228, 145, 225, 188, 220,
            193, 215, 225, 204, 240, 193};

    private GameArt() {}

    static Bitmap cover(HostedBuild build) {
        Bitmap art = BitmapFactory.decodeFile(build.fs.resolve("app0/sce_sys/livearea/contents/LiveArea_001.png").toString());
        if (art == null || art.getWidth() < 400 || art.getHeight() < 240) {
            return BitmapFactory.decodeFile(build.fs.resolve("app0/sce_sys/pic0.png").toString());
        }
        return Bitmap.createBitmap(art, EDGE, EDGE, art.getWidth() - 2 * EDGE, art.getHeight() - 2 * EDGE);
    }

    static Bitmap logo(Context context, HostedBuild build) {
        Path kept = context.getCacheDir().toPath().resolve("logo-2.png");
        Bitmap ready = Files.isRegularFile(kept) ? BitmapFactory.decodeFile(kept.toString()) : null;
        if (ready != null) return ready;
        Bitmap logo = null;
        try {
            byte[] texture = GameArchive.read(build, "nova_ui_title.aif");
            if (texture != null) logo = layers(texture);
        } catch (IOException | RuntimeException odd) {
            android.util.Log.w("PSNova", "The title screen's logo can not be read", odd);
        }
        if (logo == null) logo = printed(build);
        if (logo == null) return null;
        Path part = kept.resolveSibling("logo.part");
        try {
            try (var output = Files.newOutputStream(part)) { logo.compress(Bitmap.CompressFormat.PNG, 100, output); }
            Files.move(part, kept, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException full) {
            android.util.Log.i("PSNova", "The logo was not kept", full);
        }
        return logo;
    }

    /** The planet, the series name and the silver word lie apart in the title texture. Here they go where the logo has them. */
    private static Bitmap layers(byte[] texture) {
        Bitmap logo = Bitmap.createBitmap(894, 568, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(logo);
        // Left, top, right, bottom in the texture, then the place and the size in the logo
        layer(canvas, texture, 30, 364, 524, 790, 248, 10, 1.2876f);
        layer(canvas, texture, 0, 796, 496, 1014, 13, 209, 1f);
        layer(canvas, texture, 44, 0, 730, 350, 111, 204, 1f);
        return logo;
    }

    private static void layer(Canvas canvas, byte[] texture, int left, int top, int right, int bottom, float x, float y, float size) {
        int w = right - left, h = bottom - top;
        int[] pixels = new int[w * h];
        for (int row = 0; row < h; row++) {
            int fade = Math.min(256, Math.min(row, h - 1 - row) * 18); // a neighbour's glow ends at the cut
            for (int i = 0; i < w; i++) {
                int color = pixel(texture, left + i, top + row);
                pixels[row * w + i] = (color >>> 24) * fade >> 8 << 24 | color & 0xffffff;
            }
        }
        Bitmap part = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(part, null, new RectF(x, y, x + w * size, y + h * size), new Paint(Paint.FILTER_BITMAP_FLAG));
        part.recycle();
    }

    /** A pixel of the 2048 x 2048 title texture: plain BGRA in the fan translation, swizzled BC3 in the base game. */
    static int pixel(byte[] t, int x, int y) {
        final int start = 480, side = 2048;
        if (t.length == start + side * side * 4) {
            int at = start + (y * side + x) * 4;
            return (t[at + 3] & 255) << 24 | (t[at + 2] & 255) << 16 | (t[at + 1] & 255) << 8 | t[at] & 255;
        }
        if (t.length != start + side * side) throw new IllegalArgumentException("An unknown title texture");
        int block = 0;
        for (int bit = 0; bit < 9; bit++) block |= (y / 4 >> bit & 1) << 2 * bit | (x / 4 >> bit & 1) << 2 * bit + 1;
        int at = start + block * 16, i = y % 4 * 4 + x % 4;
        int a0 = t[at] & 255, a1 = t[at + 1] & 255, alpha;
        long bits = 0;
        for (int k = 0; k < 6; k++) bits |= (t[at + 2 + k] & 255L) << 8 * k;
        int code = (int) (bits >> 3 * i) & 7;
        if (code < 2) alpha = code == 0 ? a0 : a1;
        else if (a0 > a1) alpha = ((8 - code) * a0 + (code - 1) * a1) / 7;
        else alpha = code == 6 ? 0 : code == 7 ? 255 : ((6 - code) * a0 + (code - 1) * a1) / 5;
        int c0 = t[at + 8] & 255 | (t[at + 9] & 255) << 8, c1 = t[at + 10] & 255 | (t[at + 11] & 255) << 8;
        int pick = t[at + 12 + i / 4] >> i % 4 * 2 & 3;
        int one = pick == 0 ? 3 : pick == 1 ? 0 : pick == 2 ? 2 : 1;
        int red = ((c0 >> 11) * one + (c1 >> 11) * (3 - one)) * 255 / 93;
        int green = ((c0 >> 5 & 63) * one + (c1 >> 5 & 63) * (3 - one)) * 255 / 189;
        int blue = ((c0 & 31) * one + (c1 & 31) * (3 - one)) * 255 / 93;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    private static Bitmap printed(HostedBuild build) {
        Bitmap page = BitmapFactory.decodeFile(build.fs.resolve("app0/sce_sys/manual/001.png").toString());
        if (page == null || page.getWidth() != 960 || page.getHeight() != 544) return null;
        int[] pixels = new int[W * H];
        page.getPixels(pixels, 0, W, X, Y, W, H);
        return Bitmap.createBitmap(cut(pixels), W, H, Bitmap.Config.ARGB_8888);
    }

    private static int[] cut(int[] pixels) {
        int n = W * H;
        float[][] c = new float[3][n];
        float[] blue = new float[n];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) c[k][i] = pixels[i] >> 16 - 8 * k & 255;
            blue[i] = c[2][i] - c[0][i];
        }
        blue = blur(blue, 1);

        // The paper around the logo: all that can be reached from the border without crossing the glow.
        boolean[] paper = new boolean[n];
        ArrayDeque<Integer> open = new ArrayDeque<>();
        for (int x = 0; x < W; x++) { open.add(x); open.add((H - 1) * W + x); }
        for (int y = 0; y < H; y++) { open.add(y * W); open.add(y * W + W - 1); }
        while (!open.isEmpty()) {
            int i = open.poll(), x = i % W;
            if (paper[i] || blue[i] > 22) continue;
            paper[i] = true;
            if (x > 0) open.add(i - 1);
            if (x < W - 1) open.add(i + 1);
            if (i >= W) open.add(i - W);
            if (i < n - W) open.add(i + W);
        }

        // The paper's colour under the logo, spread inward from around it.
        float[] known = new float[n], solid = new float[n], metal = new float[n];
        float[][] under = new float[3][n];
        for (int i = 0; i < n; i++) {
            known[i] = paper[i] ? 1 : 0;
            solid[i] = 1 - known[i];
            metal[i] = inside(i % W + 0.5f, i / W + 0.5f) ? 1 : 0;
            for (int k = 0; k < 3; k++) under[k][i] = c[k][i] * known[i];
        }
        known = blur(known, 20);
        solid = blur(solid, 1);
        metal = blur(metal, 1);
        for (int k = 0; k < 3; k++) {
            under[k] = blur(under[k], 20);
            for (int i = 0; i < n; i++) under[k][i] /= known[i] + 1e-4f;
        }

        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            float r = c[0][i] - under[0][i], g = c[1][i] - under[1][i], b = c[2][i] - under[2][i];
            float far = (float) Math.sqrt(r * r + g * g + b * b);
            float alpha = Math.max(unit((blue[i] - 2) / 38), unit((far - 34) / 50)) * solid[i];
            // The planet's red strokes have hardly any glow of their own.
            float planet = unit((112 - (float) Math.hypot(i % W - 300, i / W - 125)) / 3);
            float bright = (c[0][i] + c[1][i] + c[2][i]) / 3;
            alpha = Math.max(alpha, unit((r - b - 14) / 26) * planet * unit((185 - bright) / 25));
            alpha = unit(Math.max(alpha, metal[i]));
            int color = Math.round(alpha * 255) << 24;
            for (int k = 0; k < 3; k++) {
                float value = metal[i] > 0.5f ? c[k][i] : under[k][i] + (c[k][i] - under[k][i]) / Math.max(alpha, 0.2f);
                color |= Math.round(Math.max(0, Math.min(255, value))) << 16 - 8 * k;
            }
            out[i] = color;
        }
        return out;
    }

    private static float unit(float value) { return Math.max(0, Math.min(1, value)); }

    private static boolean inside(float x, float y) {
        boolean in = false;
        for (int i = 0, n = METAL.length; i < n; i += 2) {
            float x0 = METAL[i], y0 = METAL[i + 1], x1 = METAL[(i + 2) % n], y1 = METAL[(i + 3) % n];
            if (y > y0 != y > y1 && x < (x1 - x0) * (y - y0) / (y1 - y0) + x0) in = !in;
        }
        return in;
    }

    /** Two passes of a box blur each way. */
    private static float[] blur(float[] image, int r) {
        for (int pass = 0; pass < 2; pass++) {
            image = line(image, W, H, 1, W, r);
            image = line(image, H, W, W, 1, r);
        }
        return image;
    }

    private static float[] line(float[] in, int length, int lines, int step, int next, int r) {
        float[] out = new float[in.length];
        for (int l = 0; l < lines; l++) {
            int at = l * next;
            float sum = 0;
            for (int k = -r; k <= r; k++) sum += in[at + Math.max(0, Math.min(length - 1, k)) * step];
            for (int k = 0; k < length; k++) {
                out[at + k * step] = sum / (2 * r + 1);
                sum += in[at + Math.min(length - 1, k + r + 1) * step] - in[at + Math.max(0, k - r) * step];
            }
        }
        return out;
    }
}
