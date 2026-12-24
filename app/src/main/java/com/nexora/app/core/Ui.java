package com.nexora.app.core;

import android.animation.AnimatorInflater;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatButton;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.nexora.app.R;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Small UI toolkit so every screen looks the same in all three styles. */
public final class Ui {
    private Ui() {}

    public interface TextCallback { void run(String text); }

    public static int attr(Context c, int attr) {
        TypedValue v = new TypedValue();
        c.getTheme().resolveAttribute(attr, v, true);
        return v.data;
    }

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    public static void toast(Context c, String m) { Toast.makeText(c, m, Toast.LENGTH_LONG).show(); }

    public static String fmt(String iso, String pattern) {
        if (iso == null || iso.isEmpty()) return "—";
        try {
            return OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()));
        } catch (Exception e) {
            return iso;
        }
    }

    public static String fmt(String iso) { return fmt(iso, "d MMM, h:mm a"); }

    public static String cap(String s) { return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    public static int statusColor(Context c, String status) {
        switch (status == null ? "" : status) {
            case "present": case "approved": case "accepted": case "open": return attr(c, R.attr.nxSuccess);
            case "late": case "pending": return attr(c, R.attr.nxWarning);
            case "absent": case "rejected": return attr(c, R.attr.nxDanger);
            default: return attr(c, R.attr.nxMuted);
        }
    }

    public static TextView text(Context c, String s, float sp, int colorAttr, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(attr(c, colorAttr));
        if (bold) t.setTypeface(font(t.getContext(), true));
        return t;
    }

    public static TextView section(Context c, String s) {
        TextView t = text(c, s.toUpperCase(Locale.getDefault()), 11.5f, R.attr.nxMuted, false);
        t.setTypeface(font(t.getContext(), true));
        t.setLetterSpacing(0.12f);
        t.setPadding(dp(c, 6), dp(c, 20), dp(c, 6), dp(c, 12));
        return t;
    }

    public static TextView chip(Context c, String s, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(12);
        t.setTypeface(font(t.getContext(), true));
        t.setTextColor(color);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(c, 20));
        bg.setColor((color & 0x00FFFFFF) | 0x24000000);
        t.setBackground(bg);
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    public static TextView statusChip(Context c, String status) { return chip(c, cap(status), statusColor(c, status)); }

    /** kind: 0 = normal, 1 = primary, 2 = danger */
    public static AppCompatButton button(Context c, String label, int kind, View.OnClickListener click) {
        AppCompatButton b = new AppCompatButton(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(font(b.getContext(), true));
        b.setStateListAnimator(AnimatorInflater.loadStateListAnimator(c, R.animator.press_scale));
        b.setBackgroundResource(kind == 1 ? R.drawable.neu_button_primary : kind == 2 ? R.drawable.neu_button_danger : R.drawable.neu_button);
        b.setTextColor(kind == 1 ? attr(c, R.attr.nxOnAccent) : kind == 2 ? 0xFFFFFFFF : attr(c, R.attr.nxText));
        b.setMinHeight(dp(c, 54));
        b.setOnClickListener(click);
        b.setLayoutParams(lp(c, 0, 6, 0, 6));
        return b;
    }

    public static LinearLayout.LayoutParams lp(Context c, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    /** Raised card with vertical content. */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(R.drawable.neu_card);
        l.setPadding(dp(c, 18), dp(c, 16), dp(c, 20), dp(c, 18));
        l.setLayoutParams(lp(c, 0, 0, 0, 12));
        return l;
    }

    /** Standard list row: coloured initials badge, title, subtitle, optional chip on the right. Inflated from item_card.xml. */
    public static View row(ViewGroup parent, String title, String subtitle, View chip, View.OnClickListener click) {
        Context c = parent.getContext();
        View v = LayoutInflater.from(c).inflate(R.layout.item_card, parent, false);
        String t = title == null ? "" : title.trim();
        String badge;
        int badgeColor;
        if (!t.isEmpty() && !Character.isLetterOrDigit(t.codePointAt(0))) {
            // Titles that start with a symbol (⚠, ●) show the symbol in the badge instead.
            String sym = new String(Character.toChars(t.codePointAt(0)));
            t = t.substring(sym.length()).trim();
            boolean warn = sym.equals("⚠");
            badge = warn ? "!" : sym;
            badgeColor = attr(c, warn ? R.attr.nxTileEmber : sym.equals("●") ? R.attr.nxTileGreen : R.attr.nxTileInk);
        } else {
            badge = initials(t);
            badgeColor = tileColor(c, t);
        }
        ((TextView) v.findViewById(R.id.title)).setText(t);
        TextView av = v.findViewById(R.id.avatar);
        av.setText(badge);
        // Soft tinted badge: light colour wash with coloured letters (white letters in dark mode)
        boolean dark = Color.luminance(attr(c, R.attr.nxBg)) < 0.4f;
        GradientDrawable tint = new GradientDrawable();
        tint.setCornerRadius(dp(c, 14));
        tint.setColor((badgeColor & 0x00FFFFFF) | (dark ? 0x59000000 : 0x1F000000));
        av.setBackground(tint);
        av.setTextColor(dark ? attr(c, R.attr.nxText) : badgeColor);
        TextView sub = v.findViewById(R.id.subtitle);
        if (subtitle == null || subtitle.isEmpty()) sub.setVisibility(View.GONE); else sub.setText(subtitle);
        FrameLayout end = v.findViewById(R.id.end);
        if (chip != null) end.addView(chip); else end.setVisibility(View.GONE);
        if (click != null) v.setOnClickListener(click); else v.findViewById(R.id.chevron).setVisibility(View.GONE);
        return v;
    }

    /** "Information Security" -> "IS", "Riya Kapoor" -> "RK", "12 Dec" -> "12". */
    public static String initials(String s) {
        if (s == null) return "•";
        String[] words = s.trim().split("[^\\p{L}\\p{N}]+");
        StringBuilder b = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (Character.isDigit(w.charAt(0))) {
                if (b.length() == 0) return w.length() > 2 ? w.substring(0, 2) : w;
                continue;
            }
            b.append(Character.toUpperCase(w.charAt(0)));
            if (b.length() == 2) break;
        }
        return b.length() == 0 ? "•" : b.toString();
    }

    /** Picks one of the theme's tile colours from the text, so the same subject always gets the same colour. */
    public static int tileColor(Context c, String key) {
        int[] attrs = {R.attr.nxTileInk, R.attr.nxTileBlue, R.attr.nxTileGreen, R.attr.nxWarning};
        int i = Math.floorMod(key == null ? 0 : key.hashCode(), attrs.length);
        return attr(c, attrs[i]);
    }

    /** Mixes a colour with white. amount 0..1 */
    public static int lighten(int color, float amount) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        return Color.argb(Color.alpha(color),
                Math.round(r + (255 - r) * amount), Math.round(g + (255 - g) * amount), Math.round(b + (255 - b) * amount));
    }

    /** Gradient badge with rounded corners (squircle, like modern app icons). */
    public static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{lighten(color, 0.22f), color});
        g.setCornerRadius(14 * android.content.res.Resources.getSystem().getDisplayMetrics().density);
        return g;
    }

    /** Smooth "emphasized" easing used by modern Android motion. */
    public static PathInterpolator smooth() { return new PathInterpolator(0.2f, 0f, 0f, 1f); }

    /** Gradient tile background with a soft circle in the corner. */
    public static LayerDrawable tileBg(Context c, int color) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{color, lighten(color, 0.2f)});
        base.setCornerRadius(dp(c, 26));
        GradientDrawable blob = new GradientDrawable();
        blob.setShape(GradientDrawable.OVAL);
        blob.setColor(0x1FFFFFFF);
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{base, blob});
        layers.setLayerSize(1, dp(c, 96), dp(c, 96));
        layers.setLayerGravity(1, Gravity.TOP | Gravity.END);
        layers.setLayerInsetTop(1, -dp(c, 34));
        layers.setLayerInsetRight(1, -dp(c, 30));
        return layers;
    }

    /** Clips a view to a rounded rectangle (keeps decorations inside and gives a rounded shadow). */
    public static void roundClip(View v, float radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    /** Colourful number tile: optional icon, big value, small label. colorAttr e.g. R.attr.nxTileGreen */
    public static LinearLayout tile(Context c, int iconRes, String value, String label, int colorAttr) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(tileBg(c, attr(c, colorAttr)));
        roundClip(t, dp(c, 26));
        t.setElevation(dp(c, 3));
        t.setPadding(dp(c, 16), dp(c, 14), dp(c, 14), dp(c, 16));
        if (iconRes != 0) {
            ImageView icon = new ImageView(c);
            icon.setImageResource(iconRes);
            icon.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(0x33FFFFFF);
            icon.setBackground(ring);
            int p = dp(c, 7);
            icon.setPadding(p, p, p, p);
            t.addView(icon, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));
        }
        TextView v = new TextView(c);
        v.setTag("tileValue");
        v.setText(value);
        v.setTextSize(26);
        v.setMaxLines(1);
        v.setTypeface(font(v.getContext(), true));
        v.setTextColor(0xFFFFFFFF);
        v.setPadding(0, iconRes != 0 ? dp(c, 10) : 0, 0, 0);
        t.addView(v);
        TextView l = new TextView(c);
        l.setText(label);
        l.setTextSize(12.5f);
        l.setMaxLines(2);
        l.setTextColor(0xD9FFFFFF);
        t.addView(l);
        return t;
    }

    /** Widest the page content gets (dp). Wider screens centre it. */
    public static final int CONTENT_MAX_DP = 640;

    /** Screen width in dp, as the content actually sees it. */
    public static int contentWidthDp(Context c) {
        return Math.min(c.getResources().getConfiguration().screenWidthDp, CONTENT_MAX_DP);
    }

    /**
     * Responsive grid of tiles. Picks how many fit side by side from the screen width and the
     * user's font size: 3 across on normal phones, 2 on small phones or with big fonts,
     * more on tablets. Rows are balanced (4 tiles = 2 + 2, not 3 + 1).
     */
    public static LinearLayout tiles(Context c, View... items) {
        Configuration cfg = c.getResources().getConfiguration();
        float font = Math.max(1f, cfg.fontScale);
        int avail = contentWidthDp(c) - 40;
        int cols = Math.max(1, Math.min(items.length, (int) (avail / (104 * font))));
        int rows = (items.length + cols - 1) / cols;
        cols = (items.length + rows - 1) / rows;
        boolean narrow = avail / cols < 112;

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            for (int k = 0; k < cols; k++) {
                int i = r * cols + k;
                View item;
                if (i < items.length) {
                    item = items[i];
                    View value = item.findViewWithTag("tileValue");
                    if (narrow && value instanceof TextView) ((TextView) value).setTextSize(22);
                } else {
                    item = new View(c); // keeps the last row's tiles the same width as the others
                }
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                p.setMargins(k == 0 ? 0 : dp(c, 6), dp(c, 2), k == cols - 1 ? 0 : dp(c, 6), dp(c, 12));
                row.addView(item, p);
            }
            grid.addView(row);
        }
        return grid;
    }

    /**
     * Makes a screen fit any device. On wide screens (tablets, landscape) the banner, content sheet and
     * login card stay a comfortable width in the middle instead of stretching edge to edge.
     */
    public static void fitPage(View root) {
        if (root == null) return;
        Context c = root.getContext();
        int w = c.getResources().getConfiguration().screenWidthDp;
        if (w > CONTENT_MAX_DP) {
            int side = dp(c, (w - CONTENT_MAX_DP) / 2f);
            for (int id : new int[]{R.id.hero, R.id.body, R.id.sheet, R.id.content}) {
                View v = root.findViewById(id);
                if (v != null) v.setPaddingRelative(v.getPaddingStart() + side, v.getPaddingTop(), v.getPaddingEnd() + side, v.getPaddingBottom());
            }
        }
        View card = root.findViewById(R.id.card);
        if (card != null && w > 520 && card.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) card.getLayoutParams();
            int m = dp(c, (w - 480) / 2f);
            lp.setMarginStart(m);
            lp.setMarginEnd(m);
            card.setLayoutParams(lp);
        }
    }

    /** Every view added to this container fades and slides in, one after another. */
    public static void animateChildren(ViewGroup group) {
        group.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override public void onChildViewAdded(View parent, View child) {
                int index = ((ViewGroup) parent).indexOfChild(child);
                child.setAlpha(0f);
                child.setTranslationY(dp(child.getContext(), 30));
                child.setScaleX(0.92f);
                child.setScaleY(0.92f);
                child.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(Math.min(index * 55L, 500L))
                        .setDuration(560)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
                        .start();
            }
            @Override public void onChildViewRemoved(View parent, View child) {
                child.animate().cancel();
            }
        });
    }

    /** Playful jelly wobble: squash, stretch, settle. */
    public static void jelly(View v) {
        android.animation.PropertyValuesHolder sx = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.08f, 0.94f, 1.03f, 1f);
        android.animation.PropertyValuesHolder sy = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 0.9f, 1.06f, 0.98f, 1f);
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofPropertyValuesHolder(v, sx, sy);
        a.setDuration(520);
        a.start();
    }

    /** Gentle endless float up and down (for chips and badges). */
    public static void floaty(View v, float dpRange, long ms, long delay) {
        float base = v.getTranslationY();
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, base, base - dp(v.getContext(), (int) dpRange), base);
        a.setDuration(ms);
        a.setStartDelay(delay);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        a.start();
    }

    /** Little side-to-side wiggle that repeats (for hints). */
    public static void wiggle(View v) {
        float base = v.getRotation();
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.ROTATION, base, base - 6f, base + 5f, base - 3f, base);
        a.setDuration(900);
        a.setStartDelay(1200);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.setRepeatMode(android.animation.ValueAnimator.RESTART);
        a.start();
    }

    /** "Good morning" / "Good afternoon" / "Good evening" by the phone's clock. */
    public static String greeting() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
    }

    private static Typeface medium, bold;

    /** Quicksand, the app's rounded font (falls back to the system font if it can't load). */
    public static Typeface font(Context c, boolean heavy) {
        try {
            if (medium == null) medium = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.quicksand_medium);
            if (bold == null) bold = androidx.core.content.res.ResourcesCompat.getFont(c, R.font.quicksand_bold);
        } catch (Exception ignored) { }
        Typeface t = heavy ? bold : medium;
        return t != null ? t : (heavy ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    public static LinearLayout extra(View row) { return row.findViewById(R.id.extra); }

    public static View space(Context c, int dpH) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dpH)));
        return v;
    }

    /** Empty state: a small sleeping Nexo with a short message. */
    public static View empty(Context c, String s) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 24));
        com.nexora.app.ui.views.MascotView nexo = new com.nexora.app.ui.views.MascotView(c);
        nexo.setInteractive(false);
        nexo.setSleepy(true);
        box.addView(nexo, new LinearLayout.LayoutParams(dp(c, 130), dp(c, 130)));
        TextView t = text(c, s, 14, R.attr.nxMuted, false);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        return box;
    }

    public static void askText(Activity a, String title, String hint, int minLen, TextCallback cb) {
        EditText input = new EditText(a);
        input.setHint(hint);
        input.setMinLines(2);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        FrameLayout wrap = new FrameLayout(a);
        wrap.setPadding(dp(a, 22), dp(a, 8), dp(a, 22), 0);
        wrap.addView(input);
        androidx.appcompat.app.AlertDialog d = new MaterialAlertDialogBuilder(a)
                .setTitle(title).setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Submit", null).create();
        d.setOnShowListener(x -> d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String s = input.getText().toString().trim();
            if (s.length() < minLen) {
                input.setError("Enter at least " + minLen + " characters");
                return;
            }
            d.dismiss();
            cb.run(s);
        }));
        d.show();
    }

    public static void confirm(Context c, String title, String msg, String yes, Runnable ok) {
        new MaterialAlertDialogBuilder(c).setTitle(title).setMessage(msg)
                .setNegativeButton("Cancel", null).setPositiveButton(yes, (d, w) -> ok.run()).show();
    }

    public static final String[] WEEKDAYS = {"", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
}
