package org.telegram.messenger.voicechanger;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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

/**
 * Clean, zero-jargon in-call AI Voice sheet:
 * - 1-tap Mood/Clarity presets (no confusing math needed)
 * - Live status dot & clean voice selector
 * - Optional "Pro Tuning" collapsed section for power users
 */
public class VoiceChangerBottomSheet extends Dialog implements VoiceChangerManager.StatsListener {
    private final VoiceChangerManager manager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private TextView statusBadge;
    private RadioGroup radioGroup;
    private final Button[] presetButtons = new Button[4];

    private static final String[] PRESET_LABELS = {
            "Natural Call",
            "Soft & Breathy",
            "Crisp Hindi",
            "Strong Match"
    };
    private static final float[] PRESET_INDEX = {0.20f, 0.05f, 0.15f, 0.35f};
    private static final float[] PRESET_PROTECT = {0.33f, 0.20f, 0.22f, 0.38f};

    public VoiceChangerBottomSheet(Context context) {
        super(context);
        this.manager = VoiceChangerManager.getInstance(context);
        if (getWindow() != null) {
            getWindow().setGravity(Gravity.BOTTOM);
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        buildUi();
        loadVoices();
    }

    private GradientDrawable roundedBg(String hexColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hexColor));
        gd.setCornerRadius(radiusPx);
        return gd;
    }

    private void buildUi() {
        Context context = getContext();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(44, 34, 44, 44);
        GradientDrawable card = new GradientDrawable();
        card.setColor(Color.parseColor("#11151E"));
        card.setCornerRadii(new float[]{48, 48, 48, 48, 0, 0, 0, 0});
        root.setBackground(card);

        // Drag handle pill
        View handle = new View(context);
        handle.setBackground(roundedBg("#334155", 8));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(96, 10);
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = 24;
        root.addView(handle, hLp);

        // Header row
        TextView title = new TextView(context);
        title.setText("VoiceShift AI");
        title.setTextSize(20f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        statusBadge = new TextView(context);
        statusBadge.setText("● Connecting to voice engine...");
        statusBadge.setTextSize(12.5f);
        statusBadge.setTextColor(Color.parseColor("#94A3B8"));
        statusBadge.setPadding(0, 8, 0, 20);
        root.addView(statusBadge);

        // Main ON/OFF card
        LinearLayout switchCard = new LinearLayout(context);
        switchCard.setOrientation(LinearLayout.HORIZONTAL);
        switchCard.setPadding(28, 22, 28, 22);
        switchCard.setBackground(roundedBg("#1B2230", 28));
        switchCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout switchLabels = new LinearLayout(context);
        switchLabels.setOrientation(LinearLayout.VERTICAL);
        switchLabels.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView swTitle = new TextView(context);
        swTitle.setText("AI Voice Active");
        swTitle.setTextSize(15f);
        swTitle.setTypeface(null, Typeface.BOLD);
        swTitle.setTextColor(Color.WHITE);
        TextView swSub = new TextView(context);
        swSub.setText("Anti-glitch buffer · Auto safe fallback");
        swSub.setTextSize(11.5f);
        swSub.setTextColor(Color.parseColor("#94A3B8"));
        switchLabels.addView(swTitle);
        switchLabels.addView(swSub);

        Switch enableSwitch = new Switch(context);
        enableSwitch.setChecked(VoiceChangerConfig.isEnabled(context));
        enableSwitch.setOnCheckedChangeListener((btn, checked) -> manager.setEnabled(checked));
        switchCard.addView(switchLabels);
        switchCard.addView(enableSwitch);
        root.addView(switchCard);

        // 1-Tap Mood / Clarity Modes (no confusing sliders!)
        TextView modeTitle = new TextView(context);
        modeTitle.setText("TONE STYLE");
        modeTitle.setTextSize(11f);
        modeTitle.setTypeface(null, Typeface.BOLD);
        modeTitle.setTextColor(Color.parseColor("#64748B"));
        modeTitle.setPadding(4, 26, 0, 10);
        root.addView(modeTitle);

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = 10;

        float curIdx = VoiceChangerConfig.getIndexRate(context);
        int selectedMode = 0;
        float bestDiff = 999f;
        for (int i = 0; i < 4; i++) {
            float d = Math.abs(PRESET_INDEX[i] - curIdx);
            if (d < bestDiff) { bestDiff = d; selectedMode = i; }
        }

        for (int i = 0; i < 4; i++) {
            final int mode = i;
            Button b = new Button(context);
            b.setAllCaps(false);
            b.setText(PRESET_LABELS[i]);
            b.setTextSize(13f);
            b.setTextColor(Color.WHITE);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            bLp.setMargins(i % 2 == 0 ? 0 : 6, 0, i % 2 == 0 ? 6 : 0, 0);
            b.setLayoutParams(bLp);
            b.setOnClickListener(v -> {
                manager.setIndexRate(PRESET_INDEX[mode]);
                manager.setProtect(PRESET_PROTECT[mode]);
                highlightPreset(mode);
            });
            presetButtons[i] = b;
            (i < 2 ? row1 : row2).addView(b);
        }
        highlightPreset(selectedMode);
        root.addView(row1, rowLp);
        root.addView(row2, rowLp);

        // Voice picker card
        TextView voicesLabel = new TextView(context);
        voicesLabel.setText("YOUR VOICES");
        voicesLabel.setTextSize(11f);
        voicesLabel.setTypeface(null, Typeface.BOLD);
        voicesLabel.setTextColor(Color.parseColor("#64748B"));
        voicesLabel.setPadding(4, 20, 0, 10);
        root.addView(voicesLabel);

        radioGroup = new RadioGroup(context);
        radioGroup.setOrientation(RadioGroup.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.setBackground(roundedBg("#1B2230", 28));
        scroll.setPadding(20, 12, 20, 12);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 310));
        scroll.addView(radioGroup);
        root.addView(scroll);

        // Optional collapsed Pro Tuning (hidden from everyday use!)
        LinearLayout proBox = new LinearLayout(context);
        proBox.setOrientation(LinearLayout.VERTICAL);
        proBox.setPadding(20, 14, 20, 14);
        proBox.setBackground(roundedBg("#171D29", 24));
        proBox.setVisibility(View.GONE);

        TextView pitchLabel = new TextView(context);
        int curPitch = Math.round(VoiceChangerConfig.getPitchShift(context));
        pitchLabel.setText("Pitch Fine-Tune: " + curPitch + " st");
        pitchLabel.setTextColor(Color.parseColor("#CBD5E1"));
        pitchLabel.setTextSize(12f);
        proBox.addView(pitchLabel);

        SeekBar pitchSeek = new SeekBar(context);
        pitchSeek.setMax(28);
        pitchSeek.setProgress(curPitch + 14);
        pitchSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float semi = progress - 14;
                pitchLabel.setText("Pitch Fine-Tune: " + ((int) semi) + " st");
                if (fromUser) manager.setPitchShift(semi);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        proBox.addView(pitchSeek);

        TextView proToggle = new TextView(context);
        proToggle.setText("▾ Pro Tuning (Optional)");
        proToggle.setTextSize(12f);
        proToggle.setTextColor(Color.parseColor("#64748B"));
        proToggle.setGravity(Gravity.CENTER);
        proToggle.setPadding(0, 18, 0, 10);
        proToggle.setOnClickListener(v -> proBox.setVisibility(proBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        root.addView(proToggle);
        root.addView(proBox);

        // Studio button
        Button studioBtn = new Button(context);
        studioBtn.setAllCaps(false);
        studioBtn.setText("Manage Server & Voices");
        studioBtn.setTextColor(Color.WHITE);
        studioBtn.setBackground(roundedBg("#2563EB", 28));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = 18;
        studioBtn.setOnClickListener(v -> {
            context.startActivity(new Intent(context, VoiceStudioActivity.class));
            dismiss();
        });
        root.addView(studioBtn, sLp);

        setContentView(root);
    }

    private void highlightPreset(int selected) {
        for (int i = 0; i < presetButtons.length; i++) {
            if (presetButtons[i] != null) {
                presetButtons[i].setBackground(roundedBg(i == selected ? "#2563EB" : "#1B2230", 24));
            }
        }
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
                        String tag = v.isPreset ? "Preset" : (v.hasRvcModel ? "HD AI" : (v.hasZeroshotProfile ? "Preview" : v.status));
                        rb.setText(v.name + "  ·  " + tag);
                        rb.setTextColor(Color.WHITE);
                        rb.setTextSize(14f);
                        rb.setPadding(12, 14, 12, 14);
                        rb.setId(Math.abs(v.id.hashCode()));
                        rb.setChecked(v.id.equals(activeId));
                        rb.setOnClickListener(view -> manager.selectVoice(v.id));
                        radioGroup.addView(rb);
                    }
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    statusBadge.setTextColor(Color.parseColor("#F87171"));
                    statusBadge.setText("● Server unreachable — open Manage Server");
                });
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
                statusBadge.setTextColor(Color.parseColor("#4ADE80"));
                statusBadge.setText(String.format(Locale.US, "● LIVE · %s · %d ms ping · %.0f ms GPU",
                        stats.engine.toUpperCase(Locale.US), stats.rttMs, stats.inferMs));
            } else if (stats.connected) {
                statusBadge.setTextColor(Color.parseColor("#FBBF24"));
                statusBadge.setText("● Smoothing network buffer...");
            } else {
                statusBadge.setTextColor(Color.parseColor("#F87171"));
                statusBadge.setText("● Offline — Using Normal Mic");
            }
        });
    }
}
