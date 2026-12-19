package dev.vitanative.library;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;

/** A home menu button in the look of the game's own menus: a blue glass plate with two cut corners and a bright edge. */
final class PanelButton extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path plate = new Path();
    private final float density;
    private final boolean strong;
    private boolean focused, enabled = true;

    private PanelButton(Context context, boolean strong) {
        density = context.getResources().getDisplayMetrics().density;
        this.strong = strong;
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.MITER);
    }

    static Button create(Context context, String label, boolean strong) {
        Button button = VitaUi.button(context, label, VitaUi.Kind.SECONDARY);
        button.setAllCaps(true);
        button.setTextSize(strong ? 20 : 15);
        button.setLetterSpacing(strong ? 0.24f : 0.16f);
        button.setTypeface(VitaUi.face(strong ? 800 : 600));
        button.setGravity(Gravity.CENTER);
        button.setShadowLayer(VitaUi.dp(context, 6), 0, 0, 0xCC0A3C86);
        button.setBackground(plate(context, strong));
        return button;
    }

    static Drawable plate(Context context, boolean strong) {
        return new RippleDrawable(ColorStateList.valueOf(0x4DE8F6FF), new PanelButton(context, strong), new Mask(context));
    }

    private static void shape(Path path, Rect box, float cut, float inset) {
        float l = box.left + inset, t = box.top + inset, r = box.right - inset, b = box.bottom - inset;
        path.reset();
        path.moveTo(l + cut, t);
        path.lineTo(r, t);
        path.lineTo(r, b - cut);
        path.lineTo(r - cut, b);
        path.lineTo(l, b);
        path.lineTo(l, t + cut);
        path.close();
    }

    @Override protected void onBoundsChange(Rect box) { paint(box); }

    private void paint(Rect box) {
        int[] colors = strong ? new int[]{0xF03F8FE0, 0xF01F58A8, 0xF0143C7C} : new int[]{0xCC1E4F93, 0xCC123063, 0xCC0C2249};
        if (focused) colors = new int[]{0xFF6BC6FF, 0xFF2F7FD6, 0xFF1C559F};
        fill.setShader(new LinearGradient(0, box.top, 0, box.bottom, colors, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        Rect box = getBounds();
        float cut = 13 * density;
        fill.setAlpha(enabled ? 255 : 110);
        shape(plate, box, cut, 2 * density);
        canvas.drawPath(plate, fill);
        if (focused) {
            edge.setStrokeWidth(4 * density);
            edge.setColor(0x6687E0FF);
            canvas.drawPath(plate, edge);
        }
        edge.setStrokeWidth((focused ? 2 : 1.2f) * density);
        edge.setColor(focused ? Color.WHITE : strong ? 0xFFB9ECFF : 0xB387E0FF);
        edge.setAlpha(enabled ? edge.getAlpha() : 90);
        canvas.drawPath(plate, edge);
        // The short bright bars at both ends
        edge.setStrokeWidth(2.5f * density);
        edge.setColor(BrandColors.HIGHLIGHT);
        edge.setAlpha(enabled ? 255 : 90);
        if (box.width() < 90 * density) return; // an icon button
        float middle = box.exactCenterY(), half = box.height() * 0.16f, in = 9 * density;
        canvas.drawLine(box.left + in, middle - half, box.left + in, middle + half, edge);
        canvas.drawLine(box.right - in, middle - half, box.right - in, middle + half, edge);
    }

    @Override public boolean isStateful() { return true; }
    @Override public boolean hasFocusStateSpecified() { return true; }

    @Override protected boolean onStateChange(int[] states) {
        boolean nowFocused = false, nowEnabled = false;
        for (int state : states) {
            nowFocused |= state == android.R.attr.state_focused;
            nowEnabled |= state == android.R.attr.state_enabled;
        }
        if (nowFocused == focused && nowEnabled == enabled) return false;
        focused = nowFocused;
        enabled = nowEnabled;
        paint(getBounds());
        invalidateSelf();
        return true;
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Keeps the touch ripple inside the plate. */
    private static final class Mask extends Drawable {
        private final Paint paint = new Paint();
        private final Path path = new Path();
        private final float density;

        Mask(Context context) { density = context.getResources().getDisplayMetrics().density; }

        @Override public void draw(Canvas canvas) {
            shape(path, getBounds(), 13 * density, 2 * density);
            canvas.drawPath(path, paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
