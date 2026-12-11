package com.buddyapps.readaloud;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    public static final String NAME = "prefs";
    public static final String KEY_SHORTCUT = "shortcut";
    public static final String KEY_ENGINE = "engine";
    public static final String KEY_SPEED = "speed";
    public static final String KEY_AUTO_LANG = "auto_lang";
    public static final String KEY_PILL = "pill";
    public static final String KEY_NAV_LABELS = "nav_labels";
    public static final String KEY_HOLD_MS = "hold_ms";

    public static final String SHORTCUT_VOL_UP = "vol_up";
    public static final String SHORTCUT_VOL_DOWN = "vol_down";
    public static final String SHORTCUT_BOTH_VOL = "both_vol";
    public static final String SHORTCUT_BACK = "back";
    public static final String SHORTCUT_HOME = "home";
    public static final String SHORTCUT_RECENTS = "recents";

    public static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static String getShortcut(Context c) {
        return get(c).getString(KEY_SHORTCUT, SHORTCUT_BOTH_VOL);
    }

    public static void setShortcut(Context c, String v) {
        get(c).edit().putString(KEY_SHORTCUT, v).apply();
    }

    public static String getEngine(Context c) {
        return get(c).getString(KEY_ENGINE, "");
    }

    public static void setEngine(Context c, String v) {
        get(c).edit().putString(KEY_ENGINE, v == null ? "" : v).apply();
    }

    public static int getSpeedPercent(Context c) {
        return get(c).getInt(KEY_SPEED, 100);
    }

    public static void setSpeedPercent(Context c, int v) {
        if (v < 25) v = 25;
        if (v > 300) v = 300;
        get(c).edit().putInt(KEY_SPEED, v).apply();
    }

    public static boolean isAutoLang(Context c) {
        return get(c).getBoolean(KEY_AUTO_LANG, true);
    }

    public static void setAutoLang(Context c, boolean v) {
        get(c).edit().putBoolean(KEY_AUTO_LANG, v).apply();
    }

    public static boolean isIncludeNavLabels(Context c) {
        return get(c).getBoolean(KEY_NAV_LABELS, false);
    }

    public static void setIncludeNavLabels(Context c, boolean v) {
        get(c).edit().putBoolean(KEY_NAV_LABELS, v).apply();
    }

    public static int getHoldMs(Context c) {
        int v = get(c).getInt(KEY_HOLD_MS, 1000);
        if (v < 400) v = 400;
        if (v > 2500) v = 2500;
        return v;
    }

    public static void setHoldMs(Context c, int v) {
        if (v < 400) v = 400;
        if (v > 2500) v = 2500;
        get(c).edit().putInt(KEY_HOLD_MS, v).apply();
    }

    public static boolean isPillEnabled(Context c) {
        return get(c).getBoolean(KEY_PILL, true);
    }

    public static void setPillEnabled(Context c, boolean v) {
        get(c).edit().putBoolean(KEY_PILL, v).apply();
    }
}
