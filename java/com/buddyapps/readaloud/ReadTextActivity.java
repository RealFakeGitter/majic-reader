package com.buddyapps.readaloud;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public class ReadTextActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String text = null;
        Intent intent = getIntent();
        if (intent != null) {
            CharSequence selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
            if (selected != null) {
                text = selected.toString();
            }
            if ((text == null || text.trim().isEmpty()) && Intent.ACTION_SEND.equals(intent.getAction())) {
                CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (shared != null) text = shared.toString();
            }
        }

        ReadAloudService svc = ReadAloudService.getInstance();
        if (svc == null) {
            Toast.makeText(this, "Majic Reader: turn on the accessibility service in the app first.", Toast.LENGTH_LONG).show();
            try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) {}
        } else if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "Majic Reader: no text selected.", Toast.LENGTH_SHORT).show();
        } else {
            svc.readText(text);
        }

        finish();
    }
}
