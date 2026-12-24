package com.nexora.app.ui.views;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/** ImageView that is always as tall as it is wide (for the QR code). */
public class SquareImageView extends AppCompatImageView {
    public SquareImageView(Context c) { super(c); }
    public SquareImageView(Context c, @Nullable AttributeSet a) { super(c, a); }

    @Override
    protected void onMeasure(int w, int h) {
        super.onMeasure(w, w);
        setMeasuredDimension(getMeasuredWidth(), getMeasuredWidth());
    }
}
