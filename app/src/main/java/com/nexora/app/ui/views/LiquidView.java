package com.nexora.app.ui.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.nexora.app.core.Prefs;

/**
 * The liquid on the sign-in page. android:tag picks what it draws:
 *   (none)      soft colour blobs and small glass drops drifting behind the page
 *   "waveBack"  the water behind Nexo
 *   "waveFront" the lighter water in front of Nexo's paws
 *
 * Blobs, drops and wave shapes are prepared once and only moved afterwards, so it stays light on slow phones.
 */
public class LiquidView extends View {
    private static final int BLOBS = 0, BACK = 1, FRONT = 2;

    // Per blob: x, y, radius (fractions of the width / height), drift speed, phase
    private static final float[][] SPOTS = {
            {0.08f, 0.10f, 0.62f, 0.23f, 0f}, {0.98f, 0.30f, 0.58f, 0.19f, 1.9f},
            {0.05f, 0.66f, 0.60f, 0.21f, 3.7f}, {0.95f, 0.92f, 0.66f, 0.17f, 5.1f}};
    private static final int[] LIGHT = {0xB38FD8F2, 0x99A9B8F5, 0x8CF6AFC6, 0xA67FC4F0};
    private static final int[] DARK = {0x59C9A96E, 0x663F6C7A, 0x4D8C4A5E, 0x47C9A96E};
    // Per drop: x, radius in dp, rise speed, phase
    private static final float[][] DROPS = {
            {0.07f, 9, 0.021f, 0.10f}, {0.93f, 14, 0.016f, 0.45f}, {0.80f, 6, 0.027f, 0.80f},
            {0.17f, 6, 0.024f, 0.62f}, {0.60f, 8, 0.018f, 0.28f}};

    private final int kind;
    private final boolean dark;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path wave = new Path();
    private final Runnable redraw = this::invalidate;
    private Bitmap[] blobs;
    private Bitmap drop;
    private long last;
    private float time, energy;

    public LiquidView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        Object tag = getTag();
        kind = "waveBack".equals(tag) ? BACK : "waveFront".equals(tag) ? FRONT : BLOBS;
        dark = Prefs.isDark();
        density = c.getResources().getDisplayMetrics().density;
        if (kind == BLOBS) {
            int[] colors = dark ? DARK : LIGHT;
            blobs = new Bitmap[colors.length];
            for (int i = 0; i < colors.length; i++) blobs[i] = softBlob(colors[i]);
            drop = glassDrop(dark);
        }
    }

    /** Makes the water jump for a moment (when Nexo is tapped). */
    public void splash() { energy = 1f; }

    private static Bitmap softBlob(int color) {
        int n = 160;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int rgb = color & 0x00FFFFFF, a = color >>> 24;
        p.setShader(new RadialGradient(n / 2f, n / 2f, n / 2f, new int[]{color, ((int) (a * 0.72f) << 24) | rgb, rgb},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        new Canvas(b).drawCircle(n / 2f, n / 2f, n / 2f, p);
        return b;
    }

    private static Bitmap glassDrop(boolean dark) {
        int n = 96;
        float r = n * 0.46f, c = n / 2f;
        Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(c, c, r, dark ? new int[]{0x0AFFFFFF, 0x1AFFFFFF, 0x4DFFE9C0} : new int[]{0x26FFFFFF, 0x59FFFFFF, 0xD9FFFFFF},
                new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(c, c, r, p);
        p.setShader(null);
        p.setColor(dark ? 0x80FFF3DC : 0xF2FFFFFF);
        cv.drawCircle(c - r * 0.36f, c - r * 0.4f, r * 0.16f, p);
        return b;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (kind == BLOBS || w <= 0) return;
        // One long wave strip (two screens wide, one repeat per screen) that simply slides sideways
        float amp = density * (kind == BACK ? 7 : 6);
        wave.rewind();
        int steps = 64;
        for (int i = 0; i <= steps; i++) {
            float x = 2f * w * i / steps;
            double t = 2 * Math.PI * x / w;
            float y = (float) (amp * (Math.sin(t) + 0.35 * Math.sin(2 * t + 1)));
            if (i == 0) wave.moveTo(x, y); else wave.lineTo(x, y);
        }
        wave.lineTo(2f * w, h);
        wave.lineTo(0, h);
        wave.close();
        int top, bottom;
        if (kind == BACK) { top = dark ? 0x4DC9A96E : 0x808FD0F0; bottom = dark ? 0x1AC9A96E : 0x59A9B8F5; }
        else { top = dark ? 0x40E6CF9F : 0x80D9F3FF; bottom = dark ? 0x26C9A96E : 0x6690C8F0; }
        paint.setShader(new LinearGradient(0, -amp, 0, h * 0.4f, top, bottom, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = getDrawingTime();
        float dt = last == 0 ? 0.016f : Math.max(0f, Math.min(0.1f, (now - last) / 1000f));
        last = now;
        time += dt * (1f + energy);
        energy = Math.max(0f, energy - dt * 0.7f);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (kind == BLOBS) drawBlobs(canvas, w, h); else drawWave(canvas, w, h);

        if (!isAttachedToWindow() || getVisibility() != VISIBLE) return;
        if (kind == BLOBS) { // slow drift: half the frames are plenty
            removeCallbacks(redraw);
            postDelayed(redraw, 28);
        } else {
            postInvalidateOnAnimation();
        }
    }

    private void drawBlobs(Canvas canvas, int w, int h) {
        for (int i = 0; i < SPOTS.length; i++) {
            float[] s = SPOTS[i];
            float x = w * (s[0] + 0.12f * (float) Math.sin(time * s[3] * 2f + s[4]));
            float y = h * (s[1] + 0.05f * (float) Math.cos(time * s[3] * 1.6f + s[4]));
            float pulse = 1f + 0.07f * (float) Math.sin(time * 0.5f + s[4]);
            stamp(canvas, blobs[i], x, y, w * s[2] * pulse, w * s[2] * (2f - pulse));
        }
        for (float[] d : DROPS) {
            float up = (time * d[2] + d[3]) % 1f;
            float r = d[1] * density;
            stamp(canvas, drop, w * d[0] + r * 1.2f * (float) Math.sin(time * 0.7f + d[3] * 9f), h * (1.08f - 1.16f * up), r, r);
        }
    }

    private void stamp(Canvas canvas, Bitmap b, float x, float y, float rx, float ry) {
        canvas.save();
        canvas.translate(x - rx, y - ry);
        canvas.scale(2f * rx / b.getWidth(), 2f * ry / b.getHeight());
        canvas.drawBitmap(b, 0f, 0f, paint);
        canvas.restore();
    }

    private void drawWave(Canvas canvas, int w, int h) {
        float speed = kind == BACK ? 0.10f : 0.15f;
        float shift = (time * speed) % 1f;
        if (kind == BACK) shift = 1f - shift; // the two layers slide in opposite directions
        canvas.save();
        canvas.translate(-w * shift, density * 12 + density * 2.5f * (float) Math.sin(time * 1.3f + kind));
        canvas.scale(1f, 1f + 1.1f * energy * (float) Math.cos(time * 5f));
        canvas.drawPath(wave, paint);
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(redraw);
        super.onDetachedFromWindow();
    }
}
