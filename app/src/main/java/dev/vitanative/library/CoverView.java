package dev.vitanative.library;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** The home screen's backdrop: the game's cover moving very slowly, darker behind the menu, with photons drifting up. */
final class CoverView extends View {
    private static final long START = SystemClock.uptimeMillis();
    private static final int[] TINTS = {0xFF87E0FF, 0xFFB9D4FF, 0xFF6FA8FF, 0xFFFFC58A};
    private static final int COUNT = 34;

    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint shade = new Paint(), middle = new Paint();
    private final Paint photon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix place = new Matrix();
    private final float density;
    private final float[][] photons = new float[COUNT][6]; // x, y, size, speed, phase, strength
    private Bitmap cover;
    private long coverSince;
    private boolean visible;

    CoverView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        Random random = new Random(0x4E4F5641L);
        for (float[] one : photons) {
            float near = random.nextFloat();
            one[0] = random.nextFloat();
            one[1] = random.nextFloat();
            one[2] = (0.8f + 1.9f * near) * density;
            one[3] = (7 + 20 * near) * density;
            one[4] = random.nextFloat() * 6.283f;
            one[5] = 0.25f + 0.6f * random.nextFloat();
        }
    }

    void setCover(Bitmap art, boolean fade) {
        cover = art;
        coverSince = fade ? SystemClock.uptimeMillis() : 0;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        shade.setShader(new LinearGradient(0, 0, 0, h, new int[]{0x66060E23, 0x40060E23, 0xD9060E23},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        middle.setShader(new RadialGradient(w / 2f, h * 0.58f, Math.max(w * 0.42f, h * 0.6f),
                new int[]{0xB3081532, 0x66081532, 0x00081532}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visible = isVisible;
        if (visible) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        boolean moving = ValueAnimator.areAnimatorsEnabled();
        long now = SystemClock.uptimeMillis();
        float seconds = moving ? (now - START) / 1000f : 0;
        canvas.drawColor(BrandColors.DEEP);
        if (cover != null) {
            float zoom = 1.06f + 0.04f * (float) Math.sin(seconds * 0.07f);
            float scale = Math.max((float) w / cover.getWidth(), (float) h / cover.getHeight()) * zoom;
            float spareX = w - cover.getWidth() * scale, spareY = h - cover.getHeight() * scale;
            // A tall screen shows a part of the cover: the part with the gigantes.
            float side = spareX < -w * 0.3f ? 0.3f : 0.5f;
            place.setScale(scale, scale);
            place.postTranslate(spareX * (side + 0.2f * (float) Math.sin(seconds * 0.05f)), spareY * 0.5f);
            picture.setAlpha(moving ? Math.round(255 * Math.min(1, (now - coverSince) / 600f)) : 255);
            canvas.drawBitmap(cover, place, picture);
        }
        canvas.drawRect(0, 0, w, h, shade);
        canvas.drawRect(0, 0, w, h, middle);
        for (int i = 0; i < COUNT; i++) {
            float[] one = photons[i];
            float span = h + 20 * density;
            float y = (((one[1] * span - one[3] * seconds) % span) + span) % span - 10 * density;
            float x = one[0] * w + (float) Math.sin(seconds * 0.5f + one[4]) * 14 * density;
            float glow = one[5] * (0.65f + 0.35f * (float) Math.sin(seconds * 1.3f + one[4] * 3));
            photon.setColor(TINTS[i % TINTS.length]);
            photon.setAlpha(Math.round(46 * glow));
            canvas.drawCircle(x, y, one[2] * 3.2f, photon);
            photon.setAlpha(Math.round(230 * glow));
            canvas.drawCircle(x, y, one[2], photon);
        }
        if (moving && visible) postInvalidateDelayed(33);
    }
}
