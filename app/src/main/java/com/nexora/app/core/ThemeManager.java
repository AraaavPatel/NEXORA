package com.nexora.app.core;

import android.app.Activity;

import com.nexora.app.R;

/** The two NEXORA themes. Call apply() before setContentView(). */
public final class ThemeManager {
    public static final String HOLST = "holst";
    public static final String MIDNIGHT = "midnight";

    public static final String[] KEYS = {HOLST, MIDNIGHT};
    public static final String[] LABELS = {"Holst", "Midnight"};
    public static final String[] NOTES = {"Calm blues", "Black and gold"};
    /** Two colours per theme for the swatch in Profile. */
    public static final int[][] SWATCH = {{0xFF9FC0E3, 0xFF223A5E}, {0xFFC9A96E, 0xFF121110}};

    private ThemeManager() {}

    /** Themes saved by older versions fall back to the closest of the two. */
    static String normalize(String saved) {
        return MIDNIGHT.equals(saved) || "depths".equals(saved) ? MIDNIGHT : HOLST;
    }

    public static void apply(Activity a) {
        a.setTheme(MIDNIGHT.equals(Prefs.theme()) ? R.style.Theme_Nexora_Midnight : R.style.Theme_Nexora_Holst);
    }
}
