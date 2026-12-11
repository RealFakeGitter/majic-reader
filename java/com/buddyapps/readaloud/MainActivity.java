package com.buddyapps.readaloud;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    private TextView statusText;
    private TextView speedValueText;
    private RadioGroup engineGroup;
    private final List<RadioButton> engineButtons = new ArrayList<RadioButton>();
    private final Map<String, String> engineLabels = new HashMap<String, String>();
    private TextToSpeech engineLister;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(24), pad, dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Majic Reader");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Reads the app in front of you out loud using your phone's TTS (SherpaTTS works). The clock and notification bar are skipped.");
        subtitle.setTextSize(15);
        subtitle.setPadding(0, dp(8), 0, dp(16));
        root.addView(subtitle);

        statusText = new TextView(this);
        statusText.setTextSize(14);
        statusText.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.addView(statusText);

        Button openSettings = new Button(this);
        openSettings.setText("1. Turn on accessibility service");
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(16);
        openSettings.setLayoutParams(bp);
        openSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                Toast.makeText(this, "Find \"Majic Reader\" and turn it on.", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not open accessibility settings.", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(openSettings);

        // --- Shortcut ---
        TextView shortcutLabel = new TextView(this);
        shortcutLabel.setText("2. Choose your shortcut");
        shortcutLabel.setTextSize(18);
        shortcutLabel.setTypeface(Typeface.DEFAULT_BOLD);
        shortcutLabel.setPadding(0, dp(24), 0, dp(8));
        root.addView(shortcutLabel);

        TextView shortcutNote = new TextView(this);
        shortcutNote.setText("Press the shortcut to start reading the screen. Press it again to stop.");
        shortcutNote.setTextSize(13);
        shortcutNote.setPadding(0, 0, 0, dp(8));
        root.addView(shortcutNote);

        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);

        RadioButton both = addRadio(group, "Volume Up + Volume Down together (recommended if you need nav buttons)");
        RadioButton volUp = addRadio(group, "Long-press Volume Up");
        RadioButton volDown = addRadio(group, "Long-press Volume Down");
        RadioButton backBtn = addRadio(group, "Nav bar Back button (long-press to read)");
        RadioButton homeBtn = addRadio(group, "Nav bar Home button (long-press to read)");
        RadioButton recentsBtn = addRadio(group, "Nav bar Recents/Overview button (long-press to read)");

        String current = Prefs.getShortcut(this);
        if (Prefs.SHORTCUT_BOTH_VOL.equals(current)) group.check(both.getId());
        else if (Prefs.SHORTCUT_VOL_DOWN.equals(current)) group.check(volDown.getId());
        else if (Prefs.SHORTCUT_BACK.equals(current)) group.check(backBtn.getId());
        else if (Prefs.SHORTCUT_HOME.equals(current)) group.check(homeBtn.getId());
        else if (Prefs.SHORTCUT_RECENTS.equals(current)) group.check(recentsBtn.getId());
        else group.check(volUp.getId());

        group.setOnCheckedChangeListener((g, checkedId) -> {
            String val = Prefs.SHORTCUT_VOL_UP;
            if (checkedId == both.getId()) val = Prefs.SHORTCUT_BOTH_VOL;
            else if (checkedId == volDown.getId()) val = Prefs.SHORTCUT_VOL_DOWN;
            else if (checkedId == backBtn.getId()) val = Prefs.SHORTCUT_BACK;
            else if (checkedId == homeBtn.getId()) val = Prefs.SHORTCUT_HOME;
            else if (checkedId == recentsBtn.getId()) val = Prefs.SHORTCUT_RECENTS;
            Prefs.setShortcut(MainActivity.this, val);

            ReadAloudService svc = ReadAloudService.getInstance();
            if (svc != null) svc.refreshNavShortcut();

            String msg;
            if (Prefs.SHORTCUT_BOTH_VOL.equals(val)) {
                msg = "Saved. Both volume buttons trigger Read Aloud while the service is on.";
            } else if (Prefs.SHORTCUT_BACK.equals(val) || Prefs.SHORTCUT_HOME.equals(val) || Prefs.SHORTCUT_RECENTS.equals(val)) {
                msg = "Saved. Long-press that nav button to read; a normal tap still does its usual action. Needs 3-button navigation.";
            } else {
                msg = "Saved. Long-press triggers Read Aloud; a quick press still changes volume normally.";
            }
            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
        });
        root.addView(group);

        TextView navNote = new TextView(this);
        navNote.setText("Nav bar shortcuts: long-press the chosen button to start/stop reading; a quick tap still does its normal thing (Back goes back, Home goes home, Recents opens recents). Works with 3-button navigation; gesture navigation has no buttons to map.");
        navNote.setTextSize(12);
        navNote.setPadding(0, dp(8), 0, dp(8));
        root.addView(navNote);

        final TextView holdLabel = new TextView(this);
        holdLabel.setTextSize(14);
        holdLabel.setPadding(dp(4), dp(14), dp(4), dp(2));
        root.addView(holdLabel);

        SeekBar hold = new SeekBar(this);
        hold.setMax(21); // 400 ms .. 2500 ms in 100 ms steps
        int holdNow = Prefs.getHoldMs(this);
        hold.setProgress(Math.max(0, Math.min(21, (holdNow - 400) / 100)));
        holdLabel.setText(holdText(holdNow));
        hold.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = 400 + progress * 100;
                holdLabel.setText(holdText(val));
                if (fromUser) Prefs.setHoldMs(MainActivity.this, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                int val = 400 + seekBar.getProgress() * 100;
                Prefs.setHoldMs(MainActivity.this, val);
            }
        });
        root.addView(hold);

        TextView holdNote = new TextView(this);
        holdNote.setText("How long you must hold the shortcut before it reads. A normal short press keeps doing its usual thing (Back goes back, volume changes). If the reader still starts on a normal press, make this longer.");
        holdNote.setTextSize(12);
        holdNote.setPadding(dp(4), 0, dp(4), dp(8));
        root.addView(holdNote);

        Button accessibilityButton = new Button(this);
        accessibilityButton.setText("If nav long-press does nothing: set up the nav bar Accessibility button");
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        abp.topMargin = dp(6);
        accessibilityButton.setLayoutParams(abp);
        accessibilityButton.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                Toast.makeText(this, "Accessibility > Accessibility shortcut > choose Majic Reader. The nav bar button then reads the screen.", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Could not open settings.", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(accessibilityButton);

        // --- TTS engine ---
        TextView engineLabel = new TextView(this);
        engineLabel.setText("3. TTS engine");
        engineLabel.setTextSize(18);
        engineLabel.setTypeface(Typeface.DEFAULT_BOLD);
        engineLabel.setPadding(0, dp(20), 0, dp(8));
        root.addView(engineLabel);

        TextView engineNote = new TextView(this);
        engineNote.setText("Pick the engine to use. \"System default\" follows your phone's TTS setting (currently SherpaTTS on this phone).");
        engineNote.setTextSize(13);
        engineNote.setPadding(0, 0, 0, dp(8));
        root.addView(engineNote);

        engineGroup = new RadioGroup(this);
        engineGroup.setOrientation(RadioGroup.VERTICAL);
        root.addView(engineGroup);

        LinearLayout engineButtonsRow = new LinearLayout(this);
        engineButtonsRow.setOrientation(LinearLayout.HORIZONTAL);

        Button refreshEngines = new Button(this);
        refreshEngines.setText("Refresh list");
        refreshEngines.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        refreshEngines.setOnClickListener(v -> loadEngines());
        engineButtonsRow.addView(refreshEngines);

        Button testVoice = new Button(this);
        testVoice.setText("Test voice");
        testVoice.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        testVoice.setOnClickListener(v -> {
            ReadAloudService svc = ReadAloudService.getInstance();
            if (svc == null) {
                Toast.makeText(this, "Turn on the accessibility service first (step 1).", Toast.LENGTH_LONG).show();
                return;
            }
            svc.reloadTts();
            final String sample = "Hello. This is Majic Reader, speaking with your selected text to speech engine.";
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> svc.readText(sample), 500);
        });
        engineButtonsRow.addView(testVoice);

        root.addView(engineButtonsRow);

        // --- Speed ---
        TextView speedLabel = new TextView(this);
        speedLabel.setText("4. Speech speed");
        speedLabel.setTextSize(18);
        speedLabel.setTypeface(Typeface.DEFAULT_BOLD);
        speedLabel.setPadding(0, dp(20), 0, dp(8));
        root.addView(speedLabel);

        speedValueText = new TextView(this);
        speedValueText.setTextSize(14);
        root.addView(speedValueText);

        SeekBar speed = new SeekBar(this);
        speed.setMax(175);
        int currentSpeed = Prefs.getSpeedPercent(this);
        speed.setProgress(Math.max(0, Math.min(175, currentSpeed - 25)));
        updateSpeedLabel(currentSpeed);
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = progress + 25;
                updateSpeedLabel(val);
                if (fromUser) Prefs.setSpeedPercent(MainActivity.this, val);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                int val = seekBar.getProgress() + 25;
                Prefs.setSpeedPercent(MainActivity.this, val);
                Toast.makeText(MainActivity.this, "Speed set to " + val + "%", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(speed);

        // --- Behaviour toggles ---
        TextView behaviorLabel = new TextView(this);
        behaviorLabel.setText("5. Reading options");
        behaviorLabel.setTextSize(18);
        behaviorLabel.setTypeface(Typeface.DEFAULT_BOLD);
        behaviorLabel.setPadding(0, dp(20), 0, dp(8));
        root.addView(behaviorLabel);

        CheckBox autoLang = new CheckBox(this);
        autoLang.setText("Auto-detect language and read in it");
        autoLang.setChecked(Prefs.isAutoLang(this));
        autoLang.setPadding(dp(4), dp(8), dp(4), dp(8));
        autoLang.setOnCheckedChangeListener((b, checked) -> Prefs.setAutoLang(MainActivity.this, checked));
        root.addView(autoLang);

        TextView langNote = new TextView(this);
        langNote.setText("When it detects a non-English language, it automatically uses the Translator voice engine (dev.davidv.translator) if installed, since SherpaTTS is English-only.");
        langNote.setTextSize(12);
        langNote.setPadding(dp(4), 0, dp(4), dp(8));
        root.addView(langNote);

        CheckBox navLabels = new CheckBox(this);
        navLabels.setText("Also read the on-screen nav button names (Back, Home, Recents)");
        navLabels.setChecked(Prefs.isIncludeNavLabels(this));
        navLabels.setPadding(dp(4), dp(8), dp(4), dp(8));
        navLabels.setOnCheckedChangeListener((b, checked) -> Prefs.setIncludeNavLabels(MainActivity.this, checked));
        root.addView(navLabels);

        CheckBox pill = new CheckBox(this);
        pill.setText("Show floating \"Read aloud\" button when text is selected or a text field is focused");
        pill.setChecked(Prefs.isPillEnabled(this));
        pill.setPadding(dp(4), dp(8), dp(4), dp(8));
        pill.setOnCheckedChangeListener((b, checked) -> Prefs.setPillEnabled(MainActivity.this, checked));
        root.addView(pill);

        TextView selectNote = new TextView(this);
        selectNote.setText("The floating button works in every app, including apps whose own text menu (like Buddy's) has no room for \"Read aloud\". When it shows, select the words you want and tap it.");
        selectNote.setTextSize(12);
        selectNote.setPadding(dp(4), dp(4), dp(4), dp(8));
        root.addView(selectNote);

        // --- Test / stop ---
        TextView testLabel = new TextView(this);
        testLabel.setText("6. Try it");
        testLabel.setTextSize(18);
        testLabel.setTypeface(Typeface.DEFAULT_BOLD);
        testLabel.setPadding(0, dp(20), 0, dp(8));
        root.addView(testLabel);

        Button testBtn = new Button(this);
        testBtn.setText("Read this screen now");
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        testBtn.setLayoutParams(tp);
        testBtn.setOnClickListener(v -> {
            ReadAloudService svc = ReadAloudService.getInstance();
            if (svc == null) {
                Toast.makeText(this, "Turn on the Majic Reader accessibility service first (step 1).", Toast.LENGTH_LONG).show();
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) {}
            } else {
                svc.triggerReadScreen();
            }
        });
        root.addView(testBtn);

        Button stopBtn = new Button(this);
        stopBtn.setText("Stop reading");
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(8);
        stopBtn.setLayoutParams(sp);
        stopBtn.setOnClickListener(v -> {
            ReadAloudService svc = ReadAloudService.getInstance();
            if (svc != null) {
                svc.stopSpeaking();
                Toast.makeText(this, "Stopped.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Service is not running.", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(stopBtn);

        Button ttsSettings = new Button(this);
        ttsSettings.setText("Open phone TTS settings");
        LinearLayout.LayoutParams ttp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ttp.topMargin = dp(8);
        ttsSettings.setLayoutParams(ttp);
        ttsSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
            } catch (Exception e) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) {}
            }
        });
        root.addView(ttsSettings);

        setContentView(scroll);

        loadEngines();
    }

    private String holdText(int ms) {
        return String.format(java.util.Locale.US, "Hold time: %.1f s", ms / 1000f);
    }

    private RadioButton addRadio(RadioGroup group, String text) {
        RadioButton rb = new RadioButton(this);
        rb.setId(View.generateViewId());
        rb.setText(text);
        rb.setPadding(dp(8), dp(10), dp(8), dp(10));
        group.addView(rb);
        return rb;
    }

    private void updateSpeedLabel(int val) {
        speedValueText.setText("Speed: " + val + "%");
    }

    private String systemDefaultEngine() {
        try {
            return Settings.Secure.getString(getContentResolver(), "tts_default_synth");
        } catch (Throwable t) {
            return null;
        }
    }

    private void loadEngines() {
        engineGroup.removeAllViews();
        engineButtons.clear();
        engineLabels.clear();

        final String selected = Prefs.getEngine(this);

        final RadioButton def = new RadioButton(this);
        def.setId(View.generateViewId());
        def.setText("System default TTS engine");
        def.setPadding(dp(8), dp(10), dp(8), dp(10));
        def.setTag("");
        engineGroup.addView(def);
        engineButtons.add(def);

        try {
            engineLister = new TextToSpeech(getApplicationContext(), status -> {
                if (status == TextToSpeech.SUCCESS) {
                    try {
                        List<TextToSpeech.EngineInfo> engines = engineLister.getEngines();
                        if (engines != null) {
                            for (TextToSpeech.EngineInfo info : engines) {
                                String pkg = info.name;
                                String label = info.label != null ? info.label.toString() : pkg;
                                engineLabels.put(pkg, label);
                                RadioButton rb = new RadioButton(this);
                                rb.setId(View.generateViewId());
                                rb.setText(label + "  (" + pkg + ")");
                                rb.setPadding(dp(8), dp(10), dp(8), dp(10));
                                rb.setTag(pkg);
                                engineGroup.addView(rb);
                                engineButtons.add(rb);
                            }
                        }
                    } catch (Throwable ignored) {}

                    String sys = systemDefaultEngine();
                    if (sys != null) {
                        String sysLabel = engineLabels.get(sys);
                        def.setText("System default TTS engine " + (sysLabel != null ? "(" + sysLabel + ")" : "(" + sys + ")"));
                    }

                    boolean matched = false;
                    for (RadioButton rb : engineButtons) {
                        String tag = (String) rb.getTag();
                        if (tag == null) tag = "";
                        if (tag.equals(selected)) {
                            engineGroup.check(rb.getId());
                            matched = true;
                            break;
                        }
                    }
                    if (!matched) engineGroup.check(def.getId());

                    engineGroup.setOnCheckedChangeListener((g, checkedId) -> {
                        for (RadioButton rb : engineButtons) {
                            if (rb.getId() == checkedId) {
                                String tag = (String) rb.getTag();
                                Prefs.setEngine(MainActivity.this, tag);
                                ReadAloudService svc = ReadAloudService.getInstance();
                                if (svc != null) svc.reloadTts();
                                Toast.makeText(MainActivity.this, "TTS engine saved.", Toast.LENGTH_SHORT).show();
                                break;
                            }
                        }
                    });

                    try { engineLister.shutdown(); } catch (Throwable ignored) {}
                    engineLister = null;
                }
            });
        } catch (Throwable t) {
            TextView err = new TextView(this);
            err.setText("Could not list TTS engines: " + t.getMessage());
            engineGroup.addView(err);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateStatus();
    }

    private void updateStatus() {
        boolean on = ReadAloudService.getInstance() != null;
        if (on) {
            statusText.setText("Status: ON — accessibility service is running. Press your shortcut to read the screen, press again to stop.");
            statusText.setBackgroundColor(0xFF1B5E20);
            statusText.setTextColor(0xFFFFFFFF);
        } else {
            statusText.setText("Status: OFF — turn on the accessibility service in step 1.");
            statusText.setBackgroundColor(0xFF7F1D1D);
            statusText.setTextColor(0xFFFFFFFF);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        if (engineLister != null) {
            try { engineLister.shutdown(); } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }
}
