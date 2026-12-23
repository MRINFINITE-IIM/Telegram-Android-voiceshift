package org.telegram.messenger.voicechanger;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.telegram.messenger.voicechanger.VoiceChangerModels.LatencyStats;
import org.telegram.messenger.voicechanger.VoiceChangerModels.VoiceItem;

public class VoiceChangerBottomSheet extends Dialog implements VoiceChangerManager.StatsListener {
    private final VoiceChangerManager manager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private TextView statusText;
    private RadioGroup radioGroup;

    public VoiceChangerBottomSheet(Context context) {
        super(context);
        this.manager = VoiceChangerManager.getInstance(context);
        if (getWindow() != null) {
            getWindow().setGravity(Gravity.BOTTOM);
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        buildUi();
        loadVoices();
    }

    private void buildUi() {
        Context context = getContext();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 32, 40, 40);
        root.setBackgroundColor(Color.parseColor("#1C1F26"));

        TextView title = new TextView(context);
        title.setText("AI Voice Changer");
        title.setTextSize(18f);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        statusText = new TextView(context);
        statusText.setText("Connecting...");
        statusText.setTextSize(13f);
        statusText.setTextColor(Color.parseColor("#9BA3B4"));
        statusText.setPadding(0, 8, 0, 16);
        root.addView(statusText);

        Switch enableSwitch = new Switch(context);
        enableSwitch.setText("Live Voice Changing (Auto-Bypass Safe)");
        enableSwitch.setTextColor(Color.WHITE);
        enableSwitch.setChecked(VoiceChangerConfig.isEnabled(context));
        enableSwitch.setOnCheckedChangeListener((btn, checked) -> manager.setEnabled(checked));
        root.addView(enableSwitch);

        // Live breath/consonant tuning sliders
        float curIdx = VoiceChangerConfig.getIndexRate(context);
        TextView idxLabel = new TextView(context);
        idxLabel.setText(String.format(Locale.US, "Index Rate (lower = cleaner breaths): %.2f", curIdx));
        idxLabel.setTextColor(Color.LTGRAY);
        idxLabel.setPadding(0, 14, 0, 4);
        root.addView(idxLabel);

        SeekBar idxSeek = new SeekBar(context);
        idxSeek.setMax(12); // 0.00 to 0.60 in 0.05 steps
        idxSeek.setProgress(Math.round(curIdx / 0.05f));
        idxSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float val = progress * 0.05f;
                idxLabel.setText(String.format(Locale.US, "Index Rate (lower = cleaner breaths): %.2f", val));
                if (fromUser) manager.setIndexRate(val);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(idxSeek);

        float curProt = VoiceChangerConfig.getProtect(context);
        TextView protLabel = new TextView(context);
        protLabel.setText(String.format(Locale.US, "Breath / Consonant Protect: %.2f", curProt));
        protLabel.setTextColor(Color.LTGRAY);
        protLabel.setPadding(0, 10, 0, 4);
        root.addView(protLabel);

        SeekBar protSeek = new SeekBar(context);
        protSeek.setMax(20); // 0.10 to 0.50 in 0.02 steps
        protSeek.setProgress(Math.round((curProt - 0.10f) / 0.02f));
        protSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float val = 0.10f + progress * 0.02f;
                protLabel.setText(String.format(Locale.US, "Breath / Consonant Protect: %.2f", val));
                if (fromUser) manager.setProtect(val);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        root.addView(protSeek);

        // Optional manual pitch override tucked under Advanced
        LinearLayout advBox = new LinearLayout(context);
        advBox.setOrientation(LinearLayout.VERTICAL);
        advBox.setVisibility(View.GONE);

        TextView pitchLabel = new TextView(context);
        int curPitch = Math.round(VoiceChangerConfig.getPitchShift(context));
        pitchLabel.setText("Manual Pitch Override: " + curPitch + " semitones");
        pitchLabel.setTextColor(Color.LTGRAY);
        pitchLabel.setPadding(0, 10, 0, 4);
        advBox.addView(pitchLabel);

        SeekBar pitchSeek = new SeekBar(context);
        pitchSeek.setMax(28);
        pitchSeek.setProgress(curPitch + 14);
        pitchSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float semi = progress - 14;
                pitchLabel.setText("Manual Pitch Override: " + ((int) semi) + " semitones");
                if (fromUser) manager.setPitchShift(semi);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        advBox.addView(pitchSeek);

        Button advBtn = new Button(context);
        advBtn.setText("Advanced (Auto-Pitch: ON)");
        advBtn.setTextColor(Color.LTGRAY);
        advBtn.setBackgroundColor(Color.parseColor("#252B37"));
        advBtn.setOnClickListener(v -> advBox.setVisibility(advBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advLp.topMargin = 14;
        root.addView(advBtn, advLp);
        root.addView(advBox);

        TextView voicesLabel = new TextView(context);
        voicesLabel.setText("Select Voice");
        voicesLabel.setTextSize(14f);
        voicesLabel.setTextColor(Color.WHITE);
        voicesLabel.setPadding(0, 16, 0, 8);
        root.addView(voicesLabel);

        radioGroup = new RadioGroup(context);
        radioGroup.setOrientation(RadioGroup.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 360));
        scroll.addView(radioGroup);
        root.addView(scroll);

        Button studioBtn = new Button(context);
        studioBtn.setText("Open Voice Studio (Server & Custom Voices)");
        studioBtn.setOnClickListener(v -> {
            context.startActivity(new Intent(context, VoiceStudioActivity.class));
            dismiss();
        });
        root.addView(studioBtn);

        setContentView(root);
    }

    private void loadVoices() {
        String activeId = VoiceChangerConfig.getActiveVoiceId(getContext());
        bg.execute(() -> {
            try {
                List<VoiceItem> voices = manager.apiClient.fetchAllVoices();
                mainHandler.post(() -> {
                    radioGroup.removeAllViews();
                    for (VoiceItem v : voices) {
                        RadioButton rb = new RadioButton(getContext());
                        String tag = v.isPreset ? "Preset" : (v.hasRvcModel ? "RVC v2" : (v.hasZeroshotProfile ? "Preview" : v.status));
                        rb.setText(v.name + "  [" + tag + "]");
                        rb.setTextColor(Color.WHITE);
                        rb.setId(Math.abs(v.id.hashCode()));
                        rb.setChecked(v.id.equals(activeId));
                        rb.setOnClickListener(view -> manager.selectVoice(v.id));
                        radioGroup.addView(rb);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> statusText.setText("Server unreachable (" + e.getMessage() + ")"));
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        manager.addStatsListener(this);
    }

    @Override
    protected void onStop() {
        manager.removeStatsListener(this);
        super.onStop();
    }

    @Override
    public void onStatsChanged(LatencyStats stats) {
        mainHandler.post(() -> {
            if (stats.connected && !stats.bypassing) {
                statusText.setText(String.format(Locale.US, "LIVE · %s · RTT %d ms · GPU %.1f ms",
                        stats.engine.toUpperCase(Locale.US), stats.rttMs, stats.inferMs));
            } else if (stats.connected) {
                statusText.setText("CONNECTED (BYPASSING RAW MIC)");
            } else {
                statusText.setText("OFFLINE — Using Raw Mic");
            }
        });
    }
}
