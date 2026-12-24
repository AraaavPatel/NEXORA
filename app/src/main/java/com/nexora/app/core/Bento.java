package com.nexora.app.core;

import android.animation.AnimatorInflater;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.nexora.app.R;

import java.util.Locale;

/**
 * Bento grid: tiles of different sizes that fit together like a bento box.
 * Sizes come from the real screen width, so the grid adapts to every phone and tablet.
 *
 *   feature(big, top, bottom)   ->  [   big   ][ top    ]
 *                                   [  square ][ bottom ]
 *   row(a, b, c)                ->  [ a ][ b ][ c ]
 */
public final class Bento {
    /** Tile styles: dark ink, pale sky, white, soft grey, and the red accent. */
    public static final int INK = 0, SKY = 1, PLAIN = 2, MIST = 3, ACCENT = 4, BRAND = 5;

    private Bento() {}

    public static int gap(Context c) { return Ui.dp(c, 12); }

    /** Width of half the content area, in pixels. A feature tile is one unit square. */
    public static int unit(Context c) {
        int pad = c.getResources().getDimensionPixelSize(R.dimen.nx_page_pad);
        int width = Ui.dp(c, Ui.contentWidthDp(c)) - 2 * pad;
        return (width - gap(c)) / 2;
    }

    public static int bg(Context c, int kind) {
        switch (kind) {
            case INK: return Ui.attr(c, R.attr.nxBentoInk);
            case SKY: return Ui.attr(c, R.attr.nxBentoSky);
            case MIST: return Ui.attr(c, R.attr.nxBentoMist);
            case ACCENT: return Ui.attr(c, R.attr.nxDanger);
            case BRAND: return Ui.attr(c, R.attr.nxBrand);
            default: return Ui.attr(c, R.attr.nxSurface);
        }
    }

    /** Main text colour on a tile. */
    public static int fg(Context c, int kind) {
        switch (kind) {
            case INK: return Ui.attr(c, R.attr.nxBentoOnInk);
            case SKY: return Ui.attr(c, R.attr.nxBentoOnSky);
            case ACCENT: return 0xFFFFFFFF;
            case BRAND: return Ui.attr(c, R.attr.nxOnBrand);
            default: return Ui.attr(c, R.attr.nxText);
        }
    }

    /** Small label / icon colour on a tile. */
    public static int sub(Context c, int kind) {
        switch (kind) {
            case INK: return Ui.attr(c, R.attr.nxBentoInkMuted);
            case ACCENT: return 0xD9FFFFFF;
            case BRAND: return (Ui.attr(c, R.attr.nxOnBrand) & 0x00FFFFFF) | 0xD9000000;
            default: return Ui.attr(c, R.attr.nxMuted);
        }
    }

    /** Rounded tile background with a soft light-to-deep colour wash. White and pale tiles get a hairline border. */
    public static GradientDrawable background(Context c, int kind) {
        int base = bg(c, kind);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{base, base});
        g.setCornerRadius(Ui.dp(c, 28));
        if (kind == PLAIN || kind == MIST) g.setStroke(Ui.dp(c, 1), Ui.attr(c, R.attr.nxLine));
        return g;
    }

    /** Empty tile for custom content (for example the attendance dial). */
    public static LinearLayout box(Context c, int kind) {
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(background(c, kind));
        b.setElevation(Ui.dp(c, 2));   // soft shadow, like floating glass cards
        int p = Ui.dp(c, 18);
        b.setPadding(p, p, p, p);
        return b;
    }

    public static LinearLayout tile(Context c, int kind, int iconRes, String value, String label, View.OnClickListener click) {
        return tile(c, kind, iconRes, value, label, 0, click);
    }

    /**
     * Number tile: small icon top-left, an arrow top-right if it can be tapped,
     * and a large light number with a small spaced-out label at the bottom.
     * valueColor 0 = the tile's normal text colour.
     */
    public static LinearLayout tile(Context c, int kind, int iconRes, String value, String label, int valueColor, View.OnClickListener click) {
        LinearLayout t = box(c, kind);

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (iconRes != 0) {
            ImageView icon = new ImageView(c);
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(sub(c, kind)));
            top.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20)));
        }
        top.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        if (click != null) {
            ImageView arrow = new ImageView(c);
            arrow.setImageResource(R.drawable.ic_arrow_outward);
            arrow.setImageTintList(ColorStateList.valueOf(fg(c, kind)));
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(Ui.dp(c, 1), (sub(c, kind) & 0x00FFFFFF) | 0x66000000);
            arrow.setBackground(ring);
            int p = Ui.dp(c, 6);
            arrow.setPadding(p, p, p, p);
            top.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)));
            t.setOnClickListener(v -> { Ui.jelly(v); click.onClick(v); });
            t.setStateListAnimator(AnimatorInflater.loadStateListAnimator(c, R.animator.press_scale));
        }
        t.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Spacer pushes the number to the bottom of the tile
        t.addView(new View(c), new LinearLayout.LayoutParams(1, 0, 1));

        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(34);
        v.setTypeface(com.nexora.app.core.Ui.font(v.getContext(), false));
        v.setLetterSpacing(-0.02f);
        v.setTextColor(valueColor != 0 ? valueColor : fg(c, kind));
        v.setMaxLines(1);
        v.setPadding(0, Ui.dp(c, 10), 0, 0);
        t.addView(v);

        TextView l = new TextView(c);
        l.setText(label.toUpperCase(Locale.getDefault()));
        l.setTextSize(11);
        l.setLetterSpacing(0.08f);
        l.setTypeface(com.nexora.app.core.Ui.font(l.getContext(), true));
        l.setTextColor(sub(c, kind));
        l.setMaxLines(2);
        t.addView(l);
        return t;
    }

    /** Big square tile on the left, two tiles stacked on the right. */
    public static LinearLayout feature(Context c, View big, View top, View bottom) {
        return feature(c, big, top, bottom, false);
    }

    /** Same as feature, with the big tile on the right. */
    public static LinearLayout featureRight(Context c, View top, View bottom, View big) {
        return feature(c, big, top, bottom, true);
    }

    private static LinearLayout feature(Context c, View big, View top, View bottom, boolean bigOnRight) {
        int g = gap(c), u = unit(c);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, g);

        big.setMinimumHeight(u);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        top.setMinimumHeight((u - g) / 2);
        bottom.setMinimumHeight((u - g) / 2);
        col.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        bp.topMargin = g;
        col.addView(bottom, bp);

        LinearLayout.LayoutParams bigP = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        LinearLayout.LayoutParams colP = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        if (bigOnRight) {
            colP.setMarginEnd(g);
            row.addView(col, colP);
            row.addView(big, bigP);
        } else {
            bigP.setMarginEnd(g);
            row.addView(big, bigP);
            row.addView(col, colP);
        }
        return row;
    }

    /** Tiles side by side, equal width and equal height. One tile = full-width tile. */
    public static LinearLayout row(Context c, View... cells) {
        int g = gap(c), u = unit(c);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, g);
        for (int i = 0; i < cells.length; i++) {
            cells[i].setMinimumHeight((u - g) / 2);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            if (i < cells.length - 1) p.setMarginEnd(g);
            row.addView(cells[i], p);
        }
        return row;
    }
}
