package com.nexora.app.ui.views;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;

import com.nexora.app.R;
import com.nexora.app.core.Ui;

/** Attendance dial: colourful tick marks around a raised knob. Fills up with an animation. */
public class DialView extends View {
    private Double value;
    private double threshold = 75;
    private String caption = "";
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator blend = new ArgbEvaluator();
    private float progress = 1f;
    private ValueAnimator anim;

    public DialView(Context c) { this(c, null); }

    public DialView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        tick.setStrokeCap(Paint.Cap.ROUND);
        knob.setColor(Ui.attr(c, R.attr.nxInsetTop));
        shadow.setColor(Ui.attr(c, R.attr.nxShadow));
        highlight.setColor(Ui.attr(c, R.attr.nxHighlight));
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(com.nexora.app.core.Ui.font(getContext(), false));
        small.setTextAlign(Paint.Align.CENTER);
        small.setTypeface(com.nexora.app.core.Ui.font(getContext(), true));
        small.setColor(Ui.attr(c, R.attr.nxMuted));
        small.setLetterSpacing(0.12f);
    }

    public void set(Double value, double threshold, String caption) {
        this.value = value;
        this.threshold = threshold;
        this.caption = caption;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1100);
        anim.setStartDelay(150);
        anim.setInterpolator(new android.view.animation.OvershootInterpolator(1.4f));
        anim.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        progress = 0f;
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        progress = 1f;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), Ui.dp(getContext(), 160));
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Context c = getContext();
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
        boolean low = value != null && value < threshold;
        int accent = Ui.attr(c, low ? R.attr.nxDanger : R.attr.nxAccent);
        // Minimal: ink ticks (red when below the required %), faint ticks for the rest
        int startColor = Ui.attr(c, low ? R.attr.nxDanger : R.attr.nxDialTick);
        int endColor = startColor;
        int muted = Ui.attr(c, R.attr.nxMuted);
        double frac = value == null ? 0 : Math.min(1.0, value / 100.0 * progress);

        for (int i = 0; i < 48; i++) {
            double t = i / 48.0;
            double a = -Math.PI / 2 + t * 2 * Math.PI;
            boolean on = frac > 0 && t <= frac;
            tick.setColor(on ? (int) blend.evaluate((float) t, startColor, endColor) : Ui.attr(c, R.attr.nxLine));
            tick.setStrokeWidth(Ui.dp(c, on ? 2.5f : 2f));
            float inner = r * (i % 4 == 0 ? 0.78f : 0.82f);
            canvas.drawLine(cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner,
                    cx + (float) Math.cos(a) * r * 0.94f, cy + (float) Math.sin(a) * r * 0.94f, tick);
        }

        float kr = r * 0.6f, off = Ui.dp(c, 4);
        canvas.drawCircle(cx, cy, kr, knob);

        big.setTextSize(r * 0.34f);
        big.setLetterSpacing(-0.03f);
        big.setColor(low ? accent : Ui.attr(c, R.attr.nxText));
        double shown = value == null ? 0 : Math.min(100.0, value * progress);
        String label = value == null ? "—" : (value % 1 == 0 ? String.format("%.0f%%", shown) : String.format("%.1f%%", shown));
        canvas.drawText(label, cx, cy + r * 0.06f, big);
        small.setTextSize(r * 0.12f);
        canvas.drawText(caption, cx, cy + r * 0.28f, small);
    }
}
