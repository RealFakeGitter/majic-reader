package com.buddyapps.readaloud;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityButtonController;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.textclassifier.TextClassificationManager;
import android.view.textclassifier.TextClassifier;
import android.view.textclassifier.TextLanguage;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class ReadAloudService extends AccessibilityService {
    private static final String TAG = "MajicReader";
    private static ReadAloudService instance;

    private TextToSpeech tts;
    private boolean ttsReady = false;
    private String ttsEngineInUse = null;
    private TextToSpeech altTts;
    private boolean altReady = false;
    private String altEngineInUse = null;
    private String altEnginePkg = "dev.davidv.translator";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean volUpDown = false;
    private boolean volDownDown = false;
    private boolean comboFired = false;
    private boolean longPressFired = false;
    private Runnable longPressRunnable = null;

    private AudioManager audio;
    private WindowManager wm;
    private View stopPill;
    private boolean stopPillVisible = false;
    private View navOverlay;
    private String navOverlayShortcut = null;
    private Rect navOverlayRect = null;
    private View readPill;
    private boolean readPillVisible = false;
    private String pillText = "";
    private String pillPkg = "";

    private static final String UTTERANCE_ID = "readaloud";
    private static final long PILL_SHOW_MS = 6000;

    public static ReadAloudService getInstance() {
        return instance;
    }

    private final Runnable hidePillRunnable = () -> hideReadPill();
    private final Runnable navSetupRunnable = () -> setupNavOverlay();

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                    | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
            info.feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN;
            info.notificationTimeout = 60;
            setServiceInfo(info);
        }
        ensureTts(null);
        registerAccessibilityButton();
        handler.postDelayed(navSetupRunnable, 700);
    }

    // ---------------- TTS ----------------

    private synchronized void ensureTts(final Runnable afterReady) {
        String desired = Prefs.getEngine(this);
        if (desired != null && desired.isEmpty()) desired = null;
        final String desiredFinal = desired;
        if (tts != null && ttsReady) {
            if ((ttsEngineInUse == null && desiredFinal == null) || (ttsEngineInUse != null && ttsEngineInUse.equals(desiredFinal))) {
                applyRate();
                if (afterReady != null) afterReady.run();
                return;
            }
            try { tts.stop(); tts.shutdown(); } catch (Throwable ignored) {}
            tts = null;
            ttsReady = false;
        }
        ttsEngineInUse = desiredFinal;
        TextToSpeech.OnInitListener listener = status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                applyRate();
                try {
                    tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String utteranceId) {
                            handler.post(() -> showStopPill());
                        }
                        @Override public void onDone(String utteranceId) {
                            handler.postDelayed(idleHideStopPill, 350);
                        }
                        @Override public void onError(String utteranceId) {
                            handler.post(() -> hideStopPill());
                        }
                        @Override public void onStop(String utteranceId, boolean interrupted) {
                            handler.post(() -> hideStopPill());
                        }
                    });
                } catch (Throwable ignored) {}
                if (afterReady != null) handler.post(afterReady);
            } else {
                ttsReady = false;
            }
        };
        try {
            if (desiredFinal == null) {
                tts = new TextToSpeech(getApplicationContext(), listener);
            } else {
                tts = new TextToSpeech(getApplicationContext(), listener, desiredFinal);
            }
        } catch (Throwable t) {
            try {
                tts = new TextToSpeech(getApplicationContext(), listener);
                ttsEngineInUse = null;
            } catch (Throwable ignored) {}
        }
    }

    private void applyRate() {
        if (tts == null) return;
        try {
            float rate = Prefs.getSpeedPercent(this) / 100f;
            if (rate < 0.25f) rate = 0.25f;
            if (rate > 3.0f) rate = 3.0f;
            tts.setSpeechRate(rate);
        } catch (Throwable ignored) {}
    }

    // ---------------- Events ----------------

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        try {
            String pkg = event.getPackageName() == null ? "" : event.getPackageName().toString();
            if (pkg.equals(getPackageName())) return;

            int type = event.getEventType();
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                scheduleNavSetup();
                if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        && readPillVisible && pillPkg != null && !pillPkg.isEmpty()
                        && !pillPkg.equals(pkg)) {
                    hideReadPill();
                }
            }

            if (type == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
                    || type == AccessibilityEvent.TYPE_VIEW_FOCUSED
                    || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                handleSelectionEvent(event, type, pkg);
            } else if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                // tapping elsewhere dismisses the read button (selection will re-show it)
                if (readPillVisible) {
                    handler.removeCallbacks(hidePillRunnable);
                    handler.postDelayed(hidePillRunnable, 700);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void handleSelectionEvent(AccessibilityEvent event, int type, String pkg) {
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Throwable ignored) {}
        if (root == null) return;
        try {
            Selection sel = findSelection(root, 0, new int[]{0});

            if (sel != null && sel.hasRange) {
                pillPkg = pkg;
                if (sel.text != null && !sel.text.trim().isEmpty()) {
                    showReadPill(sel.text);
                } else {
                    showReadPill("");
                }
                return;
            }

            if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                AccessibilityNodeInfo f = findFocusedEditable(root, 0);
                if (f != null) {
                    pillPkg = pkg;
                    showReadPill("");
                }
            }
            // selection collapsed: do not hide immediately; a tap elsewhere hides it
        } catch (Throwable ignored) {
        } finally {
            try { root.recycle(); } catch (Throwable ignored) {}
        }
    }

    private static class Selection {
        boolean hasRange;
        String text;
    }

    private Selection findSelection(AccessibilityNodeInfo node, int depth, int[] counter) {
        if (node == null || depth > 40 || counter[0] > 4000) return null;
        counter[0]++;
        try {
            int s = -1, e = -1;
            try { s = node.getTextSelectionStart(); } catch (Throwable ignored) {}
            try { e = node.getTextSelectionEnd(); } catch (Throwable ignored) {}
            if (s >= 0 && e > s) {
                Selection out = new Selection();
                out.hasRange = true;
                try {
                    CharSequence t = node.getText();
                    if (t != null && e <= t.length()) {
                        out.text = t.subSequence(s, e).toString();
                    }
                } catch (Throwable ignored) {}
                return out;
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo c = null;
                try { c = node.getChild(i); } catch (Throwable ignored) {}
                if (c != null) {
                    Selection r = findSelection(c, depth + 1, counter);
                    if (r != null) {
                        try { c.recycle(); } catch (Throwable ignored) {}
                        return r;
                    }
                    try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private AccessibilityNodeInfo findFocusedEditable(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 40) return null;
        try {
            if (node.isFocused() && (node.isEditable() || node.getTextSelectionStart() >= 0)) {
                return node;
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo c = null;
                try { c = node.getChild(i); } catch (Throwable ignored) {}
                if (c != null) {
                    AccessibilityNodeInfo r = findFocusedEditable(c, depth + 1);
                    if (r != null) return r;
                    try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @Override
    public void onInterrupt() {
        stopSpeaking();
    }

    private void registerAccessibilityButton() {
        try {
            AccessibilityButtonController c = getAccessibilityButtonController();
            if (c == null) return;
            c.registerAccessibilityButtonCallback(new AccessibilityButtonController.AccessibilityButtonCallback() {
                @Override
                public void onClicked(AccessibilityButtonController controller) {
                    triggerReadScreen();
                }
                @Override
                public void onAvailabilityChanged(AccessibilityButtonController controller, boolean available) {
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "accessibility button not available: " + t);
        }
    }

    // ---------------- Shortcut keys ----------------

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        String shortcut = Prefs.getShortcut(this);
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP;

        if (isNavShortcut(shortcut)) {
            int navCode = Prefs.SHORTCUT_BACK.equals(shortcut) ? KeyEvent.KEYCODE_BACK
                    : Prefs.SHORTCUT_HOME.equals(shortcut) ? KeyEvent.KEYCODE_HOME
                    : KeyEvent.KEYCODE_APP_SWITCH;
            if (code == navCode) {
                Log.d(TAG, "nav key " + code + " rep=" + event.getRepeatCount());
                return handleNavKey(event, down, up,
                        navCode == KeyEvent.KEYCODE_BACK ? GLOBAL_ACTION_BACK
                                : navCode == KeyEvent.KEYCODE_HOME ? GLOBAL_ACTION_HOME
                                : GLOBAL_ACTION_RECENTS);
            }
            return super.onKeyEvent(event);
        }

        if (Prefs.SHORTCUT_BOTH_VOL.equals(shortcut)) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) {
                if (down && event.getRepeatCount() == 0) volUpDown = true;
                if (up) { volUpDown = false; comboFired = false; }
            } else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                if (down && event.getRepeatCount() == 0) volDownDown = true;
                if (up) { volDownDown = false; comboFired = false; }
            } else {
                return super.onKeyEvent(event);
            }
            if (volUpDown && volDownDown && !comboFired) {
                comboFired = true;
                triggerReadScreen();
            }
            return true;
        }

        if (Prefs.SHORTCUT_VOL_UP.equals(shortcut) && code == KeyEvent.KEYCODE_VOLUME_UP) {
            return handleLongPressVolume(event, down, up, true);
        }
        if (Prefs.SHORTCUT_VOL_DOWN.equals(shortcut) && code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return handleLongPressVolume(event, down, up, false);
        }

        return super.onKeyEvent(event);
    }

    private boolean handleNavKey(KeyEvent event, boolean down, boolean up, final int globalAction) {
        if (down && event.getRepeatCount() == 0) {
            longPressFired = false;
            if (longPressRunnable != null) handler.removeCallbacks(longPressRunnable);
            longPressRunnable = () -> {
                longPressFired = true;
                Log.i(TAG, "nav key long press -> read");
                triggerReadScreen();
            };
            handler.postDelayed(longPressRunnable, Prefs.getHoldMs(this));
            return true;
        }
        if (up) {
            if (longPressRunnable != null) {
                handler.removeCallbacks(longPressRunnable);
                longPressRunnable = null;
            }
            if (!longPressFired) {
                try { performGlobalAction(globalAction); } catch (Throwable ignored) {}
            }
            longPressFired = false;
            return true;
        }
        return true;
    }

    private boolean handleLongPressVolume(KeyEvent event, boolean down, boolean up, boolean isVolumeUp) {
        if (down && event.getRepeatCount() == 0) {
            longPressFired = false;
            if (longPressRunnable != null) handler.removeCallbacks(longPressRunnable);
            longPressRunnable = () -> {
                longPressFired = true;
                triggerReadScreen();
            };
            handler.postDelayed(longPressRunnable, Prefs.getHoldMs(this));
            return true; // always consume so holding does not change the volume
        }
        if (up) {
            if (longPressRunnable != null) {
                handler.removeCallbacks(longPressRunnable);
                longPressRunnable = null;
            }
            if (!longPressFired) {
                // short press: do the normal volume step ourselves
                adjustVolume(isVolumeUp);
            }
            longPressFired = false;
            return true;
        }
        return true;
    }

    private void adjustVolume(boolean up) {
        try {
            if (audio == null) audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (audio == null) return;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {}
    }

    // ---------------- Nav bar touch overlay (long-press to read) ----------------

    private void scheduleNavSetup() {
        handler.removeCallbacks(navSetupRunnable);
        handler.postDelayed(navSetupRunnable, 500);
    }

    private void removeNavOverlay() {
        if (navOverlay != null) {
            try { wm.removeView(navOverlay); } catch (Throwable ignored) {}
            navOverlay = null;
        }
        navOverlayShortcut = null;
        navOverlayRect = null;
    }

    private int readNavMode() {
        try {
            return Settings.Secure.getInt(getContentResolver(), "navigation_mode", -1);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private void setupNavOverlay() {
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm == null) return;

        String sc = Prefs.getShortcut(this);
        if (!isNavShortcut(sc)) {
            removeNavOverlay();
            return;
        }

        if (readNavMode() == 2) {
            Log.w(TAG, "nav shortcut set but device uses gesture navigation; no overlay");
            removeNavOverlay();
            return;
        }

        Rect bar = navBarWindowRect();
        if (bar == null) {
            Log.w(TAG, "nav bar window not found; no overlay");
            return;
        }

        // If the same overlay is already in place, keep it (avoids a window-change loop)
        int index = Prefs.SHORTCUT_BACK.equals(sc) ? 0 : Prefs.SHORTCUT_HOME.equals(sc) ? 1 : 2;

        // Prefer the real button's own bounds (the nav bar's rightmost item is the
        // keyboard switcher, not Recents; thirds would swallow it).
        Rect target = navButtonRect(index, bar);

        int left, top, width, height;
        if (target != null) {
            left = target.left;
            top = target.top;
            width = target.width();
            height = target.height();
        } else {
            int third = bar.width() / 3;
            if (third <= 0) return;
            left = bar.left + index * third;
            top = bar.top;
            width = third;
            height = bar.height();
        }
        if (width <= 0 || height <= 0) return;

        Rect want = new Rect(left, top, left + width, top + height);
        if (navOverlay != null && sc.equals(navOverlayShortcut)
                && navOverlayRect != null && navOverlayRect.equals(want)) {
            return;
        }
        removeNavOverlay();

        final int globalAction = index == 0 ? GLOBAL_ACTION_BACK
                : index == 1 ? GLOBAL_ACTION_HOME : GLOBAL_ACTION_RECENTS;

        View v = new View(this);
        v.setBackgroundColor(0x00000000);
        v.setOnTouchListener(new View.OnTouchListener() {
            private long downAt;
            private boolean fired;
            private final Runnable trigger = () -> {
                fired = true;
                try { v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); } catch (Throwable ignored) {}
                navOverlayTrigger();
            };

            @Override
            public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    Log.d(TAG, "nav overlay touch down");
                    fired = false;
                    downAt = SystemClock.uptimeMillis();
                    handler.postDelayed(trigger, Prefs.getHoldMs(ReadAloudService.this));
                    return true;
                }
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    handler.removeCallbacks(trigger);
                    if (!fired && a == MotionEvent.ACTION_UP) {
                        Log.d(TAG, "nav overlay tap -> action");
                        try { performGlobalAction(globalAction); } catch (Throwable ignored) {}
                    }
                    fired = false;
                    return true;
                }
                return true;
            }
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = left;
        lp.y = top;
        try {
            wm.addView(v, lp);
            navOverlay = v;
            navOverlayShortcut = sc;
            navOverlayRect = new Rect(want);
            Log.i(TAG, "nav overlay added " + left + "," + top + " " + width + "x" + height);
        } catch (Throwable t) {
            Log.e(TAG, "nav overlay add failed: " + t);
            navOverlay = null;
        }
    }

    private void navOverlayTrigger() {
        triggerReadScreen();
    }

    private Rect displayBounds() {
        try {
            if (Build.VERSION.SDK_INT >= 30 && wm != null) {
                WindowMetrics m = wm.getMaximumWindowMetrics();
                return new Rect(m.getBounds());
            }
        } catch (Throwable ignored) {}
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            return new Rect(0, 0, dm.widthPixels, dm.heightPixels);
        } catch (Throwable ignored) {}
        return null;
    }

    private Rect navBarWindowRect() {
        Rect full = displayBounds();
        if (full == null) return null;
        Rect best = null;
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            if (ws != null) {
                for (AccessibilityWindowInfo w : ws) {
                    if (w == null) continue;
                    if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                    Rect b = new Rect();
                    w.getBoundsInScreen(b);
                    if (b.width() <= 0 || b.height() <= 0) continue;
                    if (b.width() < full.width() * 2 / 3) continue;
                    if (b.bottom < full.bottom - 4) continue;
                    if (b.top < full.top + full.height() / 2) continue;
                    if (b.height() > full.height() / 4) continue;
                    if (best == null || b.height() < best.height()) best = new Rect(b);
                }
            }
        } catch (Throwable ignored) {}
        if (best != null) return best;

        // Fallback: use the navigation bar inset
        try {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int h = dp(48);
            return new Rect(0, dm.heightPixels - h, dm.widthPixels, dm.heightPixels);
        } catch (Throwable ignored) {}
        return null;
    }

    private boolean isNavShortcut(String s) {
        return Prefs.SHORTCUT_BACK.equals(s) || Prefs.SHORTCUT_HOME.equals(s) || Prefs.SHORTCUT_RECENTS.equals(s);
    }

    private static class NavItem {
        final Rect rect;
        final String label;
        NavItem(Rect r, String l) { rect = r; label = l; }
    }

    private static final String[] IME_WORDS = {
            "ime", "keyboard", "teclado", "clavier", "tastatur", "tastiera", "клавиатура"
    };

    private static final String[][] NAV_WORDS = {
            {"back", "atrás", "atras", "retour", "zurück", "zuruck", "indietro", "voltar", "назад"},
            {"home", "inicio", "accueil", "startseite", "casa", "início", "домой"},
            {"recents", "recent", "overview", "recientes", "récents", "tâches", "übersicht", "recenti", "недавние"}
    };

    private boolean isImeLabel(String label) {
        if (label == null) return false;
        String l = label.toLowerCase(Locale.ROOT);
        for (String w : IME_WORDS) if (l.contains(w)) return true;
        return false;
    }

    private boolean labelMatches(String label, int index) {
        if (label == null || index < 0 || index > 2) return false;
        String l = label.toLowerCase(Locale.ROOT);
        for (String w : NAV_WORDS[index]) if (l.contains(w)) return true;
        return false;
    }

    /**
     * Bounds of the real nav button at the given position (0 = Back, 1 = Home,
     * 2 = Recents), read from the nav bar's own accessibility nodes so the
     * keyboard switcher and the edges are never covered.
     */
    private Rect navButtonRect(int index, Rect bar) {
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            if (ws == null) {
                Log.w(TAG, "navButtonRect: no windows");
                return null;
            }
            Rect full = displayBounds();
            if (full == null) full = bar;
            for (AccessibilityWindowInfo w : ws) {
                if (w == null || w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue;
                Rect b = new Rect();
                w.getBoundsInScreen(b);
                if (b.width() <= 0 || b.height() <= 0) continue;
                if (b.width() < full.width() * 2 / 3) continue;
                if (b.bottom < full.bottom - 4) continue;
                if (b.top < full.top + full.height() / 2) continue;
                if (b.height() > full.height() / 4) continue;

                AccessibilityNodeInfo root = null;
                try { root = w.getRoot(); } catch (Throwable t) { Log.w(TAG, "navButtonRect: root error " + t); }
                if (root == null) {
                    Log.w(TAG, "navButtonRect: nav window root is null");
                    continue;
                }
                List<NavItem> items = new ArrayList<NavItem>();
                try {
                    collectNavItems(root, items, 0, b);
                } finally {
                    try { root.recycle(); } catch (Throwable ignored) {}
                }
                Log.d(TAG, "nav items: " + describeItems(items));

                // 1) Best: the button whose label says so.
                for (NavItem it : items) {
                    if (!isImeLabel(it.label) && labelMatches(it.label, index)) {
                        Rect r = new Rect(it.rect);
                        r.intersect(bar);
                        if (r.width() > 0 && r.height() > 0) return r;
                    }
                }

                // 2) Otherwise: drop containers and the keyboard switcher, then order left to right.
                List<NavItem> inner = new ArrayList<NavItem>();
                for (NavItem it : items) {
                    if (isImeLabel(it.label)) continue;
                    boolean outer = false;
                    for (NavItem o : items) {
                        if (o == it) continue;
                        if (!it.rect.equals(o.rect) && it.rect.contains(o.rect)) { outer = true; break; }
                    }
                    if (outer) continue;
                    boolean dup = false;
                    for (NavItem o : inner) {
                        if (o.rect.equals(it.rect)) { dup = true; break; }
                    }
                    if (!dup) inner.add(it);
                }
                List<NavItem> ordered = new ArrayList<NavItem>();
                int imeEdge = bar.left + (int) (bar.width() * 0.85);
                for (NavItem it : inner) {
                    if (it.rect.centerX() > imeEdge) continue; // keyboard switcher sits at the far right
                    ordered.add(it);
                }
                java.util.Collections.sort(ordered, (a, c) -> Integer.compare(a.rect.left, c.rect.left));
                if (index < ordered.size()) {
                    Rect r = new Rect(ordered.get(index).rect);
                    r.intersect(bar);
                    if (r.width() > 0 && r.height() > 0) return r;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "navButtonRect failed: " + t);
        }
        return null;
    }

    private String describeItems(List<NavItem> items) {
        StringBuilder sb = new StringBuilder();
        for (NavItem it : items) {
            sb.append('[').append(it.rect.left).append(',').append(it.rect.top)
                    .append(' ').append(it.rect.width()).append('x').append(it.rect.height())
                    .append(" \"").append(it.label).append("\"] ");
        }
        return sb.toString();
    }

    private void collectNavItems(AccessibilityNodeInfo node, List<NavItem> out, int depth, Rect bar) {
        if (node == null || depth > 12) return;
        try {
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            if (node.isClickable() && r.width() > 8 && r.height() > 8 && Rect.intersects(r, bar)) {
                CharSequence d = node.getContentDescription();
                CharSequence t = node.getText();
                String label = d != null && d.length() > 0 ? d.toString()
                        : (t != null ? t.toString() : "");
                out.add(new NavItem(new Rect(r), label));
            }
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                AccessibilityNodeInfo c = null;
                try { c = node.getChild(i); } catch (Throwable ignored) {}
                if (c != null) {
                    collectNavItems(c, out, depth + 1, bar);
                    try { c.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
    }

    // ---------------- Read pill (selection / text field) ----------------

    private void showReadPill(String text) {
        if (!Prefs.isPillEnabled(this)) return;
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm == null) return;
        pillText = text == null ? "" : text;

        if (readPill == null) {
            readPill = buildReadPill();
        }
        try {
            TextView tv = (TextView) readPill;
            tv.setText(pillText.isEmpty() ? "Read aloud" : "Read aloud (" + shortLabel(pillText) + ")");
        } catch (Throwable ignored) {}

        if (!readPillVisible) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            lp.x = dp(10);
            try {
                wm.addView(readPill, lp);
                readPillVisible = true;
            } catch (Throwable t) {
                Log.e(TAG, "read pill add failed: " + t);
                readPillVisible = false;
            }
        }
        handler.removeCallbacks(hidePillRunnable);
        handler.postDelayed(hidePillRunnable, PILL_SHOW_MS);
    }

    private String shortLabel(String s) {
        String t = s.trim().replace('\n', ' ');
        if (t.length() > 14) t = t.substring(0, 14) + "…";
        return t;
    }

    private View buildReadPill() {
        TextView tv = new TextView(this);
        tv.setText("Read aloud");
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.WHITE);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF04A148C);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(2), 0xFFB39DDB);
        tv.setBackground(bg);
        tv.setOnClickListener(v -> {
            String t = pillText;
            hideReadPill();
            if (t != null && !t.trim().isEmpty()) {
                readText(t);
            } else {
                readFocusedText();
            }
        });
        return tv;
    }

    private void hideReadPill() {
        if (readPill != null && readPillVisible) {
            try { wm.removeView(readPill); } catch (Throwable ignored) {}
            readPillVisible = false;
        }
        handler.removeCallbacks(hidePillRunnable);
    }

    private void readFocusedText() {
        String selected = null;
        String all = null;
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null) {
                Selection sel = findSelection(root, 0, new int[]{0});
                if (sel != null && sel.text != null && !sel.text.trim().isEmpty()) {
                    selected = sel.text;
                }
                if (selected == null) {
                    AccessibilityNodeInfo node = findFocusedEditable(root, 0);
                    if (node != null) {
                        try {
                            CharSequence t = node.getText();
                            if (t != null) all = t.toString();
                        } finally {
                            try { node.recycle(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (root != null) root.recycle(); } catch (Throwable ignored) {}
        }

        if (selected != null && !selected.trim().isEmpty()) {
            readText(selected);
        } else if (all != null && !all.trim().isEmpty()) {
            readText(all);
        } else {
            speak("Nothing selected.");
        }
    }

    // ---------------- Reading ----------------

    public void triggerReadScreen() {
        handler.post(() -> {
            hideReadPill();
            if (isSpeaking()) {
                stopSpeaking();
                return;
            }
            String text = collectScreenText();
            if (text == null || text.trim().isEmpty()) {
                speak("No readable text on screen.");
            } else {
                speak(text);
            }
        });
    }

    public void readText(String text) {
        handler.post(() -> {
            if (text == null || text.trim().isEmpty()) {
                speak("No text selected.");
            } else {
                stopSpeaking();
                speak(text);
            }
        });
    }

    public void stopSpeaking() {
        if (tts != null) {
            try { tts.stop(); } catch (Throwable ignored) {}
        }
        if (altTts != null) {
            try { altTts.stop(); } catch (Throwable ignored) {}
        }
        hideStopPill();
    }

    public boolean isSpeaking() {
        try {
            if (tts != null && tts.isSpeaking()) return true;
        } catch (Throwable ignored) {}
        try {
            return altTts != null && altTts.isSpeaking();
        } catch (Throwable t) {
            return false;
        }
    }

    private final Runnable idleHideStopPill = () -> {
        try {
            if (tts == null || !tts.isSpeaking()) hideStopPill();
        } catch (Throwable t) {
            hideStopPill();
        }
    };

    private void showStopPill() {
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (wm == null) return;
        if (stopPill == null) stopPill = buildStopPill();
        if (!stopPillVisible) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            lp.x = dp(10);
            lp.y = dp(80);
            try {
                wm.addView(stopPill, lp);
                stopPillVisible = true;
            } catch (Throwable t) {
                Log.e(TAG, "stop pill add failed: " + t);
                stopPillVisible = false;
            }
        }
    }

    private View buildStopPill() {
        TextView tv = new TextView(this);
        tv.setText("■ Stop");
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.WHITE);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0B3261E);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(2), 0xFFFFB4AB);
        tv.setBackground(bg);
        tv.setOnClickListener(v -> {
            stopSpeaking();
            hideStopPill();
        });
        return tv;
    }

    private void hideStopPill() {
        if (stopPill != null && stopPillVisible) {
            try { wm.removeView(stopPill); } catch (Throwable ignored) {}
            stopPillVisible = false;
        }
    }

    private void speak(String text) {
        ensureTts(() -> doSpeak(text));
    }

    private static final String[][] STOPWORDS = {
            {"en", "the", "and", "of", "to", "in", "is", "that", "for", "you", "it", "with", "on", "are", "be",
                    "this", "as", "at", "or", "by", "from", "an", "was", "were", "will", "have", "has", "not", "but",
                    "they", "their", "we", "our", "can", "your", "which", "been", "more", "when", "who", "what",
                    "how", "all", "any", "would", "should", "about", "into", "than", "them", "these", "such", "also",
                    "its", "may", "if", "so", "do", "does", "there", "some", "only", "other", "over", "after", "most",
                    "between", "through", "during", "before", "under", "while", "where", "why", "because", "each",
                    "both", "those", "being", "had", "her", "his", "she", "he", "him", "my", "me", "us", "am", "very",
                    "just", "must", "might", "could", "shall", "own", "same", "too", "then", "once", "here", "now",
                    "well", "even", "still", "way", "every"},
            {"es", "el", "la", "los", "las", "que", "de", "y", "es", "una", "para", "con", "por", "un", "en", "del",
                    "se", "su", "sus", "al", "como", "más", "pero", "si", "no", "lo", "le", "ya", "o", "fue", "este",
                    "esta", "entre", "cuando", "muy", "sin", "sobre", "también", "hasta", "hay", "donde", "quien",
                    "desde", "todo", "nos", "todos", "uno", "les", "ni", "contra", "otros", "ese", "eso", "ante",
                    "ellos", "esto", "antes", "algunos", "ser", "son", "está", "están", "era", "han", "sido", "tiene",
                    "tienen", "puede", "pueden", "debe", "deben", "hacer", "solo", "sólo", "según", "durante", "siempre",
                    "cada", "otro", "otra", "mismo", "misma", "parte", "así", "aunque", "mientras", "porque", "entonces",
                    "tanto", "tan", "sí"},
            {"fr", "le", "la", "les", "des", "est", "et", "une", "un", "pour", "avec", "que", "qui", "dans", "sur",
                    "pas", "plus", "au", "aux", "ce", "cette", "ces", "par", "sont", "mais", "ou", "où", "nous", "vous",
                    "ils", "elles", "elle", "il", "on", "se", "sa", "son", "ses", "leur", "leurs", "tout", "tous",
                    "toute", "comme", "aussi", "être", "été", "avoir", "fait", "faire", "peut", "doit", "sans", "sous",
                    "entre", "vers", "chez", "donc", "alors", "quand", "lorsque", "depuis", "pendant", "avant", "après",
                    "encore", "déjà", "toujours", "jamais", "rien", "bien", "très", "trop", "moins", "beaucoup",
                    "autre", "autres", "même", "mêmes", "chaque", "quelque", "plusieurs", "selon", "afin", "dont",
                    "ici", "là"},
            {"de", "der", "die", "das", "und", "ist", "nicht", "mit", "ein", "eine", "einen", "einem", "einer", "auf",
                    "für", "von", "zu", "den", "dem", "des", "im", "in", "am", "an", "auch", "als", "es", "sie", "er",
                    "wir", "ihr", "ich", "sich", "bei", "nach", "aus", "um", "wie", "aber", "oder", "wenn", "dass",
                    "werden", "wird", "wurde", "sind", "war", "waren", "hat", "haben", "hatte", "kann", "können",
                    "muss", "müssen", "soll", "sollen", "will", "wollen", "noch", "nur", "schon", "sehr", "mehr", "so",
                    "man", "durch", "über", "unter", "zwischen", "vor", "hinter", "gegen", "ohne", "bis", "seit",
                    "während", "wegen", "dieser", "diese", "dieses", "diesem", "diesen", "jeder", "jede", "jedes",
                    "alle", "allen", "beim", "vom", "zum", "zur", "kein", "keine"},
            {"pt", "os", "as", "nao", "não", "uma", "para", "com", "voce", "você", "que", "do", "da", "dos", "das",
                    "no", "na", "nos", "nas", "em", "um", "uns", "umas", "por", "pelo", "pela", "pelos", "pelas", "se",
                    "seu", "sua", "seus", "suas", "mais", "mas", "como", "também", "tambem", "muito", "muita",
                    "muitos", "muitas", "quando", "onde", "porque", "entre", "sobre", "depois", "antes", "até", "ate",
                    "sem", "só", "so", "já", "ja", "foi", "era", "são", "sao", "está", "esta", "estão", "estao", "ser",
                    "ter", "tem", "têm", "pode", "podem", "deve", "devem", "fazer", "aos", "às", "ao", "à", "é", "e"},
            {"it", "il", "lo", "gli", "che", "per", "una", "sono", "con", "non", "della", "del", "dello", "dei",
                    "degli", "delle", "di", "da", "dal", "in", "nel", "nella", "nei", "negli", "nelle", "al", "alla",
                    "ai", "agli", "alle", "è", "e", "un", "uno", "come", "anche", "più", "piu", "ma", "o", "se",
                    "quando", "dove", "perché", "perche", "tra", "fra", "su", "sul", "sulla", "questo", "questa",
                    "questi", "queste", "quello", "quella", "suo", "sua", "loro", "essere", "stato", "stata", "hanno",
                    "ha", "ho", "hai", "abbiamo", "avete", "può", "puo", "possono", "deve", "devono", "fare", "molto",
                    "molta", "tutti", "tutte", "ogni", "altro", "altra", "ancora", "sempre", "mai", "già", "gia",
                    "senza", "dopo", "prima", "durante", "contro", "verso", "entro", "cioè", "cioe"},
            {"nl", "het", "een", "niet", "van", "is", "dat", "met", "voor", "zijn", "de", "den", "der", "en", "in",
                    "op", "te", "aan", "er", "maar", "om", "ook", "als", "bij", "uit", "nog", "naar", "dan", "worden",
                    "wordt", "was", "waren", "heeft", "hebben", "had", "kan", "kunnen", "moet", "moeten", "zal",
                    "zullen", "wil", "willen", "geen", "wel", "meer", "meest", "zeer", "veel", "weinig", "deze", "dit",
                    "die", "onze", "hun", "zich", "hier", "daar", "waar", "wanneer", "waarom", "hoe", "wat", "wie",
                    "welke", "alle", "elke", "ander", "andere", "tussen", "onder", "over", "na", "tijdens", "sinds",
                    "tot", "zonder", "tegen"},
            {"id", "yang", "dan", "dengan", "untuk", "ini", "itu", "tidak", "dari", "di", "ke", "pada", "dalam",
                    "adalah", "akan", "atau", "juga", "sudah", "telah", "oleh", "sebagai", "bisa", "dapat", "harus",
                    "ada", "bukan", "lebih", "sangat", "hanya", "saja", "kami", "kita", "mereka", "dia", "saya", "anda",
                    "kamu", "nya", "tersebut", "secara", "seperti", "karena", "jika", "kalau", "saat", "ketika",
                    "setelah", "sebelum", "sampai", "hingga", "tanpa", "antara", "tentang", "atas", "bawah", "luar",
                    "masih", "belum", "pernah", "selalu", "semua", "setiap", "beberapa", "banyak", "lain", "lainnya",
                    "satu", "dua"},
            {"tr", "ve", "bir", "bu", "için", "icin", "ile", "da", "de", "olarak", "çok", "cok", "daha", "en", "gibi",
                    "kadar", "sonra", "önce", "once", "her", "hiç", "hic", "ama", "fakat", "ancak", "çünkü", "cunku",
                    "eğer", "eger", "ise", "olan", "olduğu", "oldugu", "olmak", "var", "yok", "değil", "degil", "şu",
                    "su", "o", "ben", "sen", "biz", "siz", "onlar", "kendi", "bazı", "bazi", "tüm", "tum", "bütün",
                    "butun", "diğer", "diger", "arasında", "arasinda", "üzerinde", "uzerinde", "altında", "altinda",
                    "tarafından", "tarafindan", "göre", "gore", "karşı", "karsi", "içinde", "icinde", "dışında",
                    "disinda", "ne", "nasıl", "nasil", "neden", "niçin", "nicin", "nerede", "zaman", "yıl", "yil",
                    "gün", "gun", "kişi", "kisi"}
    };

    private Locale detectLocale(String text) {
        if (text == null || text.trim().isEmpty()) return Locale.getDefault();

        // 1) Non-Latin scripts over the whole text (Russian, Arabic, Greek, Hebrew, Hindi,
        //    Korean, Japanese, Chinese, Thai)
        Locale script = detectByScript(text);
        if (script != null) {
            Log.d(TAG, "detectLocale: script -> " + script.getLanguage());
            return script;
        }

        // 2) Stop-word frequency over the WHOLE text. This is the most reliable signal for
        //    long texts in Latin-script languages; the system classifier only looks at a
        //    short sample, which can be thrown off by names, URLs or numbers in a long page.
        String words = detectByWords(text);
        Locale classifier = classifyMulti(text);
        String clfLang = classifier == null ? "-" : classifier.getLanguage();

        Locale out;
        if (words != null) {
            out = new Locale(words);
        } else if (classifier != null) {
            out = classifier;
        } else {
            out = Locale.getDefault();
        }
        Log.d(TAG, "detectLocale: words=" + words + " classifier=" + clfLang
                + " -> " + out.getLanguage() + " (" + text.length() + " chars)");
        return out;
    }

    /**
     * Word-frequency language scoring on the whole text, for the common Latin-script
     * languages. Returns a language code only when the evidence is clear.
     */
    private String detectByWords(String text) {
        if (text == null) return null;
        String lower = text.toLowerCase(Locale.ROOT);
        String[] tokens = lower.split("[^\\p{L}]+");
        if (tokens.length < 6) return null;
        java.util.HashMap<String, Integer> freq = new java.util.HashMap<String, Integer>();
        int counted = 0;
        for (String w : tokens) {
            if (w.length() == 0) continue;
            counted++;
            Integer c = freq.get(w);
            freq.put(w, c == null ? 1 : c + 1);
        }
        if (counted < 6) return null;

        // A word shared by several languages (e.g. "la", "de") counts less than a word
        // that belongs to one language only.
        float[] scores = new float[STOPWORDS.length];
        for (java.util.Map.Entry<String, Integer> e : freq.entrySet()) {
            String w = e.getKey();
            int count = e.getValue();
            int owners = 0;
            for (String[] row : STOPWORDS) {
                for (int i = 1; i < row.length; i++) {
                    if (row[i].equals(w)) {
                        owners++;
                        break;
                    }
                }
            }
            if (owners == 0) continue;
            float share = (float) count / owners;
            for (int k = 0; k < STOPWORDS.length; k++) {
                for (int i = 1; i < STOPWORDS[k].length; i++) {
                    if (STOPWORDS[k][i].equals(w)) {
                        scores[k] += share;
                        break;
                    }
                }
            }
        }

        int bestIdx = -1;
        float bestScore = 0f, second = 0f;
        for (int k = 0; k < scores.length; k++) {
            float v = scores[k];
            if (v > bestScore) {
                second = bestScore;
                bestScore = v;
                bestIdx = k;
            } else if (v > second) {
                second = v;
            }
        }
        if (bestIdx < 0) return null;
        // Need a real signal: at least 3 points, at least 2% of all words, and clearly
        // ahead of the runner-up. Otherwise let the classifier decide.
        if (bestScore < 3f) return null;
        if (bestScore < counted * 0.02f) return null;
        if (bestScore < second * 1.25f) return null;
        return STOPWORDS[bestIdx][0];
    }

    /**
     * System classifier (Android 10+) run on several samples spread across the text and
     * combined by confidence-weighted vote, so one odd section cannot flip the result.
     */
    private Locale classifyMulti(String text) {
        if (Build.VERSION.SDK_INT < 29 || text == null) return null;
        try {
            TextClassificationManager tcm = getSystemService(TextClassificationManager.class);
            if (tcm == null) {
                Log.d(TAG, "classifyMulti: no TextClassificationManager");
                return null;
            }
            TextClassifier tc = tcm.getTextClassifier();
            if (tc == null) {
                Log.d(TAG, "classifyMulti: no TextClassifier");
                return null;
            }

            int len = text.length();
            final int CHUNK = 600;
            List<Integer> starts = new ArrayList<Integer>();
            if (len <= CHUNK * 2) {
                starts.add(0);
            } else {
                final int samples = 5;
                for (int i = 0; i < samples; i++) {
                    int start = (int) ((long) (len - CHUNK) * i / (samples - 1));
                    while (start > 0 && start < len && !Character.isWhitespace(text.charAt(start))) start++;
                    if (start < len) starts.add(start);
                }
            }

            java.util.HashMap<String, Float> weights = new java.util.HashMap<String, Float>();
            int valid = 0;
            String lastError = null;
            for (int start : starts) {
                int end = Math.min(len, start + CHUNK);
                if (end - start < 20) continue;
                String sample = text.substring(start, end);
                try {
                    TextLanguage tl = tc.detectLanguage(new TextLanguage.Request.Builder(sample).build());
                    if (tl == null || tl.getLocaleHypothesisCount() == 0) continue;
                    android.icu.util.ULocale ul = tl.getLocale(0);
                    if (ul == null) continue;
                    String lang = ul.getLanguage();
                    if (lang == null || lang.isEmpty() || "und".equals(lang)) continue;
                    float conf = tl.getConfidenceScore(ul);
                    Float cur = weights.get(lang);
                    weights.put(lang, (cur == null ? 0f : cur) + Math.max(0.05f, conf));
                    valid++;
                } catch (Throwable t) {
                    lastError = String.valueOf(t);
                }
            }
            if (valid == 0) {
                Log.d(TAG, "classifyMulti: no votes (" + weights + ") err=" + lastError);
                return null;
            }

            String best = null;
            float bestW = 0f, total = 0f;
            for (java.util.Map.Entry<String, Float> e : weights.entrySet()) {
                total += e.getValue();
                if (e.getValue() > bestW) {
                    bestW = e.getValue();
                    best = e.getKey();
                }
            }
            Log.d(TAG, "classifyMulti: votes=" + weights + " valid=" + valid + " err=" + lastError);
            if (best == null) return null;
            if (bestW / valid < 0.40f) return null; // not enough agreement
            if (total > 0 && bestW / total < 0.45f) return null;
            return new Locale(best);
        } catch (Throwable t) {
            Log.w(TAG, "classifyMulti failed: " + t);
            return null;
        }
    }

    private Locale detectByScript(String text) {
        int cyr = 0, arab = 0, greek = 0, heb = 0, dev = 0, hang = 0, hira = 0, han = 0, thai = 0, total = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isLetter(c)) continue;
            total++;
            Character.UnicodeBlock b = Character.UnicodeBlock.of(c);
            if (b == Character.UnicodeBlock.CYRILLIC || b == Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY
                    || b == Character.UnicodeBlock.CYRILLIC_EXTENDED_A || b == Character.UnicodeBlock.CYRILLIC_EXTENDED_B) cyr++;
            else if (b == Character.UnicodeBlock.ARABIC || b == Character.UnicodeBlock.ARABIC_SUPPLEMENT
                    || b == Character.UnicodeBlock.ARABIC_EXTENDED_A) arab++;
            else if (b == Character.UnicodeBlock.GREEK || b == Character.UnicodeBlock.GREEK_EXTENDED) greek++;
            else if (b == Character.UnicodeBlock.HEBREW) heb++;
            else if (b == Character.UnicodeBlock.DEVANAGARI) dev++;
            else if (b == Character.UnicodeBlock.HANGUL_SYLLABLES || b == Character.UnicodeBlock.HANGUL_JAMO
                    || b == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO) hang++;
            else if (b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA
                    || b == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS) hira++;
            else if (b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                    || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B) han++;
            else if (b == Character.UnicodeBlock.THAI) thai++;
        }
        if (total == 0) return null;
        if (cyr > total * 0.30f) return new Locale("ru");
        if (arab > total * 0.30f) return new Locale("ar");
        if (greek > total * 0.30f) return new Locale("el");
        if (heb > total * 0.30f) return new Locale("he");
        if (dev > total * 0.30f) return new Locale("hi");
        if (hang > total * 0.30f) return Locale.KOREAN;
        if (hira > total * 0.20f) return Locale.JAPANESE;
        if (han > total * 0.30f) return Locale.CHINESE;
        if (thai > total * 0.30f) return new Locale("th");
        return null;
    }

    private boolean isEnglish(Locale l) {
        return l == null || "en".equals(l.getLanguage());
    }

    private void attachStopListener(TextToSpeech engine) {
        if (engine == null) return;
        try {
            engine.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {
                    handler.post(() -> showStopPill());
                }
                @Override public void onDone(String utteranceId) {
                    handler.postDelayed(idleHideStopPill, 350);
                }
                @Override public void onError(String utteranceId) {
                    handler.post(() -> hideStopPill());
                }
                @Override public void onStop(String utteranceId, boolean interrupted) {
                    handler.post(() -> hideStopPill());
                }
            });
        } catch (Throwable ignored) {}
    }

    private void ensureAltTts(final Runnable afterReady) {
        if (altTts != null && altReady) {
            if (afterReady != null) afterReady.run();
            return;
        }
        String pkg = resolveAltEngine();
        if (pkg == null) {
            if (afterReady != null) afterReady.run();
            return;
        }
        altEngineInUse = pkg;
        try {
            altTts = new TextToSpeech(getApplicationContext(), status -> {
                if (status == TextToSpeech.SUCCESS) {
                    altReady = true;
                    attachStopListener(altTts);
                    if (afterReady != null) handler.post(afterReady);
                } else {
                    altReady = false;
                }
            }, pkg);
        } catch (Throwable t) {
            altTts = null;
            altReady = false;
            if (afterReady != null) handler.post(afterReady);
        }
    }

    private String resolveAltEngine() {
        try {
            getPackageManager().getPackageInfo("dev.davidv.translator", 0);
            return "dev.davidv.translator";
        } catch (Throwable ignored) {}
        try {
            getPackageManager().getPackageInfo("org.calyxos.espeak", 0);
            return "org.calyxos.espeak";
        } catch (Throwable ignored) {}
        return null;
    }

    private void speakOn(TextToSpeech engine, String text, Locale loc) {
        if (engine == null) return;
        try {
            float rate = Prefs.getSpeedPercent(this) / 100f;
            if (rate < 0.25f) rate = 0.25f;
            if (rate > 3.0f) rate = 3.0f;
            engine.setSpeechRate(rate);
        } catch (Throwable ignored) {}
        if (loc != null) {
            try {
                int avail = engine.isLanguageAvailable(loc);
                if (avail >= TextToSpeech.LANG_AVAILABLE) {
                    engine.setLanguage(loc);
                }
            } catch (Throwable ignored) {}
        }

        showStopPill();
        final int MAX = 3500;
        try {
            if (text.length() <= MAX) {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID);
            } else {
                engine.speak(text.substring(0, MAX), TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID);
                int i = MAX;
                int n = 1;
                while (i < text.length()) {
                    int end = Math.min(i + MAX, text.length());
                    engine.speak(text.substring(i, end), TextToSpeech.QUEUE_ADD, null, UTTERANCE_ID + "_" + n);
                    i = end;
                    n++;
                }
            }
        } catch (Throwable ignored) {}
    }

    private void doSpeak(final String text) {
        if (tts == null) return;
        Locale loc = detectLocale(text);

        boolean useAlt = false;
        if (Prefs.isAutoLang(this) && loc != null && !isEnglish(loc)) {
            String primary = ttsEngineInUse == null ? "" : ttsEngineInUse;
            if (!"dev.davidv.translator".equals(primary)) {
                String alt = resolveAltEngine();
                if (alt != null) useAlt = true;
            }
        }

        if (useAlt) {
            ensureAltTts(() -> {
                if (altTts != null && altReady) {
                    speakOn(altTts, text, loc);
                } else {
                    speakOn(tts, text, loc);
                }
            });
        } else {
            speakOn(tts, text, Prefs.isAutoLang(this) ? loc : null);
        }
    }

    private String collectScreenText() {
        Set<Integer> seen = new HashSet<Integer>();
        List<String> parts = new ArrayList<String>();

        // Only the foreground app window (skips status bar, clock, notifications, keyboard)
        AccessibilityNodeInfo root = null;
        try {
            AccessibilityWindowInfo appWin = null;
            List<AccessibilityWindowInfo> ws = getWindows();
            if (ws != null) {
                for (AccessibilityWindowInfo w : ws) {
                    if (w == null) continue;
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    if (w.isActive() || w.isFocused()) { appWin = w; break; }
                    if (appWin == null) appWin = w;
                }
            }
            if (appWin != null) root = appWin.getRoot();
        } catch (Throwable ignored) {}
        if (root == null) {
            try { root = getRootInActiveWindow(); } catch (Throwable ignored) {}
        }
        if (root != null) {
            collectNode(root, parts, seen, 0);
            try { root.recycle(); } catch (Throwable ignored) {}
        }

        // Optional: nav bar labels
        if (Prefs.isIncludeNavLabels(this)) {
            try {
                List<AccessibilityWindowInfo> ws = getWindows();
                if (ws != null) {
                    for (AccessibilityWindowInfo w : ws) {
                        if (w == null || w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                        Rect b = new Rect();
                        w.getBoundsInScreen(b);
                        Rect full = displayBounds();
                        if (full == null) continue;
                        if (b.bottom < full.bottom - 4 || b.height() > full.height() / 4) continue;
                        AccessibilityNodeInfo r = w.getRoot();
                        if (r != null) {
                            collectNode(r, parts, seen, 0);
                            try { r.recycle(); } catch (Throwable ignored) {}
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        List<String> dedup = new ArrayList<String>();
        String last = null;
        for (String p : parts) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (t.equals(last)) continue;
            dedup.add(t);
            last = t;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < dedup.size(); i++) {
            if (i > 0) sb.append(".\n");
            sb.append(dedup.get(i));
        }
        return sb.toString();
    }

    private static final String[] IGNORED_DESCRIPTIONS = {
            "contact photo", "profile photo", "profile picture", "contact picture",
            "user photo", "user picture", "group photo", "avatar", "profile image",
            "contact image", "contact avatar", "image", "photo", "picture", "icon",
            "thumbnail", "placeholder"
    };

    private boolean isIgnoredDescription(String desc) {
        if (desc == null) return true;
        String d = desc.trim().toLowerCase(Locale.ROOT);
        if (d.isEmpty()) return true;
        for (String bad : IGNORED_DESCRIPTIONS) {
            if (d.equals(bad) || d.startsWith(bad + " ") || d.endsWith(" " + bad)) return true;
        }
        return false;
    }

    private void collectNode(AccessibilityNodeInfo node, List<String> parts, Set<Integer> seen, int depth) {
        if (node == null || depth > 60) return;
        int id = System.identityHashCode(node);
        if (seen.contains(id)) return;
        seen.add(id);

        try {
            boolean visible = true;
            try { visible = node.isVisibleToUser(); } catch (Throwable ignored) {}

            CharSequence text = node.getText();
            CharSequence desc = node.getContentDescription();
            boolean hasText = text != null && text.toString().trim().length() > 0;
            boolean hasDesc = desc != null && desc.toString().trim().length() > 0;

            if (visible) {
                if (hasText) {
                    parts.add(text.toString().trim());
                } else if (hasDesc && !isIgnoredDescription(desc.toString())) {
                    parts.add(desc.toString().trim());
                }
            }

            int childCount = node.getChildCount();
            for (int i = 0; i < childCount; i++) {
                AccessibilityNodeInfo child = null;
                try { child = node.getChild(i); } catch (Throwable ignored) {}
                if (child != null) {
                    collectNode(child, parts, seen, depth + 1);
                    try { child.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public void refreshNavShortcut() {
        handler.post(() -> {
            removeNavOverlay();
            setupNavOverlay();
        });
    }

    public void reloadTts() {
        handler.post(() -> {
            try { if (tts != null) { tts.stop(); tts.shutdown(); } } catch (Throwable ignored) {}
            try { if (altTts != null) { altTts.stop(); altTts.shutdown(); } } catch (Throwable ignored) {}
            tts = null; ttsReady = false; ttsEngineInUse = null;
            altTts = null; altReady = false;
            ensureTts(null);
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    public void onDestroy() {
        removeNavOverlay();
        hideReadPill();
        hideStopPill();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Throwable ignored) {}
        }
        if (altTts != null) {
            try { altTts.stop(); altTts.shutdown(); } catch (Throwable ignored) {}
        }
        instance = null;
        super.onDestroy();
    }
}
