package com.nexora.app.ui.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.nexora.app.R;
import com.nexora.app.core.Ui;

/** Seven-day attendance bars. Bars below the threshold are drawn in the danger colour. */
public class BarChartView extends View {
    private Double[] values = new Double[0];
    private String[] labels = new String[0];
    private double threshold = 75;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BarChartView(Context c) {
        super(c);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(Ui.dp(c, 11));
        text.setColor(Ui.attr(c, R.attr.nxMuted));
    }

    public void set(Double[] values, String[] labels, double threshold) {
        this.values = values;
        this.labels = labels;
        this.threshold = threshold;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (values.length == 0) return;
        Context c = getContext();
        float w = getWidth(), h = getHeight();
        float slot = w / values.length;
        float top = Ui.dp(c, 18), bottom = h - Ui.dp(c, 22);
        float barW = Math.min(Ui.dp(c, 18), slot * 0.5f);
        for (int n = 0; n < values.length; n++) {
            float cx = slot * n + slot / 2;
            Double v = values[n];
            double frac = v == null ? 0.02 : Math.max(0.02, Math.min(1, v / 100));
            float y = (float) (bottom - (bottom - top) * frac);
            bar.setColor(Ui.attr(c, v != null && v < threshold ? R.attr.nxDanger : R.attr.nxAccent));
            canvas.drawRoundRect(new RectF(cx - barW / 2, y, cx + barW / 2, bottom), barW / 2, barW / 2, bar);
            canvas.drawText(v == null ? "—" : String.valueOf(Math.round(v)), cx, y - Ui.dp(c, 5), text);
            canvas.drawText(labels[n], cx, h - Ui.dp(c, 4), text);
        }
    }
}
