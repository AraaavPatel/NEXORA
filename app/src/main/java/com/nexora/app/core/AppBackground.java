package com.nexora.app.core;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.nexora.app.R;

/** Page background: a soft vertical colour gradient with a faint grid, like the Recenter reference. */
public class AppBackground extends Drawable {
    private final Paint gradient = new Paint();
    private final Paint grid = new Paint();
    private final int top, middle, bottom;
    private final float step;

    public AppBackground(Context c) {
        top = Ui.attr(c, R.attr.nxBgTop);
        middle = Ui.attr(c, R.attr.nxBg);
        bottom = Ui.attr(c, R.attr.nxBgBottom);
        step = Ui.dp(c, 28);
        grid.setColor(Ui.attr(c, R.attr.nxGrid));
        grid.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density * 0.75f));
    }

    @Override
    protected void onBoundsChange(Rect b) {
        super.onBoundsChange(b);
        gradient.setShader(new LinearGradient(0, b.top, 0, b.bottom, new int[]{top, middle, bottom},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.drawRect(b, gradient);
        for (float x = b.left + step / 2f; x < b.right; x += step) canvas.drawLine(x, b.top, x, b.bottom, grid);
        for (float y = b.top + step / 2f; y < b.bottom; y += step) canvas.drawLine(b.left, y, b.right, y, grid);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
