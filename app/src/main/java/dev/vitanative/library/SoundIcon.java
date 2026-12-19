package dev.vitanative.library;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** A speaker, with waves when the menu sounds are on and a line across it when they are off. */
final class SoundIcon extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path speaker = new Path();
    private final float unit;
    private final boolean on;

    SoundIcon(Context context, boolean on) {
        this.on = on;
        unit = context.getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(2);
        speaker.moveTo(-9, -3);
        speaker.lineTo(-5.5f, -3);
        speaker.lineTo(-1, -7);
        speaker.lineTo(-1, 7);
        speaker.lineTo(-5.5f, 3);
        speaker.lineTo(-9, 3);
        speaker.close();
    }

    @Override public void draw(Canvas canvas) {
        canvas.save();
        canvas.translate(getBounds().exactCenterX(), getBounds().exactCenterY());
        canvas.scale(unit, unit);
        paint.setColor(on ? BrandColors.TEXT : BrandColors.SUBTLE);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        canvas.drawPath(speaker, paint);
        paint.setStyle(Paint.Style.STROKE);
        if (on) {
            paint.setColor(BrandColors.HIGHLIGHT);
            canvas.drawArc(-2, -4, 6, 4, -50, 100, false, paint);
            canvas.drawArc(-5, -8, 11, 8, -50, 100, false, paint);
        } else {
            canvas.drawLine(4, -3.5f, 11, 3.5f, paint);
            canvas.drawLine(11, -3.5f, 4, 3.5f, paint);
        }
        canvas.restore();
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
