package org.telegram.messenger.voicechanger;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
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
 * Full-width, sleek, dark bottom sheet for live AI voice control during Telegram calls.
 * Always explicitly sets MATCH_PARENT width AFTER setContentView() and inside onStart().
 */
public class VoiceChangerBottomSheet extends Dialog implements VoiceChangerManager.StatsListener {
    private final VoiceChangerManager manager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private TextView statusDot;
    private TextView statusText;
    private TextView activeVoiceLabel;
    private RadioGroup radioGroup;
    private final TextView[] presetCards = new TextView[4];
    private final TextView[] presetSubs = new TextView[4];

    private static final String[] PRESET_LABELS = {
            "Crisp Hinglish",
            "Natural Call",
            "Soft & Breathy",
            "Strong Match"
    };
    private static final String[] PRESET_DESCS = {
            "Best English/Hindi",
            "Balanced realism",
            "Whispers & soft tone",
            "Closest voice match"
    };
    private static final float[] PRESET_INDEX = {0.05f, 0.15f, 0.00f, 0.30f};
    private static final float[] PRESET_PROTECT = {0.22f, 0.30f, 0.18f, 0.35f};

    public VoiceChangerBottomSheet(Context context) {
        super(context);
        this.manager = VoiceChangerManager.getInstance(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        buildUi();
        applyFullWidthBottomWindow();
        loadVoices();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getContext().getResources().getDisplayMetrics()));
    }

    private GradientDrawable roundedBg(String hexColor, int radiusDp, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hexColor));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private void applyFullWidthBottomWindow() {
        Window w = getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        WindowManager.LayoutParams lp = w.getAttributes();
        DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
        lp.width = dm.widthPixels;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.gravity = Gravity.BOTTOM;
        lp.dimAmount = 0.55f;
        w.setAttributes(lp);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void buildUi() {
        Context context = getContext();
        DisplayMetrics dm = context.getResources().getDisplayMetrics();

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setMinimumWidth(dm.widthPixels);
        root.setPadding(dp(20), dp(12), dp(20), dp(28));
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(Color.parseColor("#0D111A"));
        float r = dp(24);
        sheetBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        root.setBackground(sheetBg);

        // Drag handle
        View handle = new View(context);
        handle.setBackground(roundedBg("#334155", 4, null));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(44), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(16);
        root.addView(handle, hLp);

        // Header row
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(context);
        title.setText("VoiceShift AI");
        title.setTextSize(20f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        titleCol.addView(title);

        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(0, dp(3), 0, 0);

        statusDot = new TextView(context);
        statusDot.setText("● ");
        statusDot.setTextSize(12f);
        statusDot.setTextColor(Color.parseColor("#FBBF24"));

        statusText = new TextView(context);
        statusText.setText("Connecting to voice server…");
        statusText.setTextSize(12.5f);
        statusText.setTextColor(Color.parseColor("#94A3B8"));
        statusRow.addView(statusDot);
        statusRow.addView(statusText);
        titleCol.addView(statusRow);

        TextView closeBtn = new TextView(context);
        closeBtn.setText("✕");
        closeBtn.setTextSize(16f);
        closeBtn.setTextColor(Color.parseColor("#94A3B8"));
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setBackground(roundedBg("#1B2230", 18, null));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        closeBtn.setOnClickListener(v -> dismiss());

        headerRow.addView(titleCol);
        headerRow.addView(closeBtn, cLp);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(16);
        root.addView(headerRow, hdrLp);

        // Main ON/OFF card
        LinearLayout switchCard = new LinearLayout(context);
        switchCard.setOrientation(LinearLayout.HORIZONTAL);
        switchCard.setPadding(dp(16), dp(14), dp(14), dp(14));
        switchCard.setBackground(roundedBg("#161D2B", 16, "#253046"));
        switchCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout swCol = new LinearLayout(context);
        swCol.setOrientation(LinearLayout.VERTICAL);
        swCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView swTitle = new TextView(context);
        swTitle.setText("Live AI Voice Changer");
        swTitle.setTextSize(15f);
        swTitle.setTypeface(null, Typeface.BOLD);
        swTitle.setTextColor(Color.WHITE);

        activeVoiceLabel = new TextView(context);
        activeVoiceLabel.setText("Active: loading…");
        activeVoiceLabel.setTextSize(12f);
        activeVoiceLabel.setTextColor(Color.parseColor("#60A5FA"));
        activeVoiceLabel.setPadding(0, dp(2), 0, 0);
        swCol.addView(swTitle);
        swCol.addView(activeVoiceLabel);

        Switch enableSwitch = new Switch(context);
        enableSwitch.setChecked(VoiceChangerConfig.isEnabled(context));
        enableSwitch.setOnCheckedChangeListener((btn, checked) -> manager.setEnabled(checked));
        switchCard.addView(swCol);
        switchCard.addView(enableSwitch);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = dp(18);
        root.addView(switchCard, swLp);

        // Tone style 2x2 grid
        TextView toneLbl = new TextView(context);
        toneLbl.setText("TONE STYLE");
        toneLbl.setTextSize(11f);
        toneLbl.setTypeface(null, Typeface.BOLD);
        toneLbl.setTextColor(Color.parseColor("#64748B"));
        toneLbl.setPadding(dp(2), 0, 0, dp(8));
        root.addView(toneLbl);

        float curIdx = VoiceChangerConfig.getIndexRate(context);
        int selectedMode = 0;
        float bestDiff = 999f;
        for (int i = 0; i < 4; i++) {
            float d = Math.abs(PRESET_INDEX[i] - curIdx);
            if (d < bestDiff) { bestDiff = d; selectedMode = i; }
        }

        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(8);

        for (int i = 0; i < 4; i++) {
            final int mode = i;
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(11), dp(12), dp(11));
            card.setClickable(true);
            card.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(i % 2 == 0 ? 0 : dp(4), 0, i % 2 == 0 ? dp(4) : 0, 0);

            TextView nameTv = new TextView(context);
            nameTv.setText(PRESET_LABELS[i]);
            nameTv.setTextSize(13.5f);
            nameTv.setTypeface(null, Typeface.BOLD);
            nameTv.setTextColor(Color.WHITE);

            TextView descTv = new TextView(context);
            descTv.setText(PRESET_DESCS[i]);
            descTv.setTextSize(11f);
            descTv.setPadding(0, dp(2), 0, 0);

            card.addView(nameTv);
            card.addView(descTv);
            card.setOnClickListener(v -> {
                manager.setIndexRate(PRESET_INDEX[mode]);
                manager.setProtect(PRESET_PROTECT[mode]);
                highlightPreset(mode);
            });
            presetCards[i] = nameTv;
            presetSubs[i] = descTv;
            card.setTag(i);
            (i < 2 ? row1 : row2).addView(card, lp);
        }
        root.addView(row1, rowLp);
        root.addView(row2, rowLp);
        highlightPreset(selectedMode);

        // Voices list
        TextView voicesLbl = new TextView(context);
        voicesLbl.setText("SELECT VOICE");
        voicesLbl.setTextSize(11f);
        voicesLbl.setTypeface(null, Typeface.BOLD);
        voicesLbl.setTextColor(Color.parseColor("#64748B"));
        voicesLbl.setPadding(dp(2), dp(12), 0, dp(8));
        root.addView(voicesLbl);

        radioGroup = new RadioGroup(context);
        radioGroup.setOrientation(RadioGroup.VERTICAL);
        ScrollView scroll = new ScrollView(context);
        scroll.setBackground(roundedBg("#161D2B", 16, "#253046"));
        scroll.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(170));
        scroll.addView(radioGroup);
        root.addView(scroll, scLp);

        // Optional collapsed pitch fine-tune
        LinearLayout proBox = new LinearLayout(context);
        proBox.setOrientation(LinearLayout.VERTICAL);
        proBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        proBox.setBackground(roundedBg("#161D2B", 14, "#253046"));
        proBox.setVisibility(View.GONE);

        int curPitch = Math.round(VoiceChangerConfig.getPitchShift(context));
        TextView pitchLabel = new TextView(context);
        pitchLabel.setText("Pitch Fine-Tune: " + (curPitch == 0 ? "Auto" : (curPitch > 0 ? "+" : "") + curPitch + " st"));
        pitchLabel.setTextColor(Color.parseColor("#CBD5E1"));
        pitchLabel.setTextSize(12.5f);
        proBox.addView(pitchLabel);

        SeekBar pitchSeek = new SeekBar(context);
        pitchSeek.setMax(28);
        pitchSeek.setProgress(curPitch + 14);
        pitchSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                float semi = progress - 14;
                pitchLabel.setText("Pitch Fine-Tune: " + (semi == 0 ? "Auto" : (semi > 0 ? "+" : "") + ((int) semi) + " st"));
                if (fromUser) manager.setPitchShift(semi);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        proBox.addView(pitchSeek);

        TextView proToggle = new TextView(context);
        proToggle.setText("▾ Advanced Pitch Fine-Tune");
        proToggle.setTextSize(12f);
        proToggle.setTextColor(Color.parseColor("#64748B"));
        proToggle.setGravity(Gravity.CENTER);
        proToggle.setPadding(0, dp(12), 0, dp(8));
        proToggle.setOnClickListener(v ->
                proBox.setVisibility(proBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        root.addView(proToggle);
        root.addView(proBox);

        // Manage Server & Voices button
        TextView studioBtn = new TextView(context);
        studioBtn.setText("Manage Server & Voices");
        studioBtn.setTextSize(14.5f);
        studioBtn.setTypeface(null, Typeface.BOLD);
        studioBtn.setTextColor(Color.WHITE);
        studioBtn.setGravity(Gravity.CENTER);
        studioBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        studioBtn.setBackground(roundedBg("#2563EB", 14, null));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(12);
        studioBtn.setOnClickListener(v -> {
            context.startActivity(new Intent(context, VoiceStudioActivity.class));
            dismiss();
        });
        root.addView(studioBtn, stLp);

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void highlightPreset(int selected) {
        for (int i = 0; i < presetCards.length; i++) {
            if (presetCards[i] == null) continue;
            View card = (View) presetCards[i].getParent();
            boolean active = (i == selected);
            card.setBackground(roundedBg(active ? "#1D4ED8" : "#161D2B", 14, active ? "#60A5FA" : "#253046"));
            presetSubs[i].setTextColor(Color.parseColor(active ? "#DBEAFE" : "#94A3B8"));
        }
    }

    private void loadVoices() {
        String activeId = VoiceChangerConfig.getActiveVoiceId(getContext());
        bg.execute(() -> {
            try {
                List<VoiceItem> voices = manager.apiClient.fetchAllVoices();
                mainHandler.post(() -> {
                    radioGroup.removeAllViews();
                    String activeName = "Preset";
                    for (VoiceItem v : voices) {
                        RadioButton rb = new RadioButton(getContext());
                        String tag = v.isPreset ? "Preset" : (v.hasRvcModel ? "HD AI" : (v.hasZeroshotProfile ? "Preview" : v.status));
                        rb.setText(v.name + "   ·   " + tag);
                        rb.setTextColor(Color.WHITE);
                        rb.setTextSize(14f);
                        rb.setPadding(dp(8), dp(12), dp(8), dp(12));
                        rb.setId(Math.abs(v.id.hashCode()));
                        boolean isSel = v.id.equals(activeId);
                        rb.setChecked(isSel);
                        if (isSel) activeName = v.name;
                        rb.setOnClickListener(view -> {
                            manager.selectVoice(v.id);
                            activeVoiceLabel.setText("Active: " + v.name);
                        });
                        radioGroup.addView(rb);
                    }
                    activeVoiceLabel.setText("Active: " + activeName);
                });
            } catch (Exception e) {
                mainHandler.post(() -> {
                    statusDot.setTextColor(Color.parseColor("#F87171"));
                    statusText.setText("Server unreachable — tap Manage Server");
                    activeVoiceLabel.setText("Active: Offline");
                });
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        applyFullWidthBottomWindow();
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
                statusDot.setTextColor(Color.parseColor("#4ADE80"));
                statusText.setText(String.format(Locale.US, "LIVE · %s · %d ms ping · %.0f ms GPU",
                        stats.engine.toUpperCase(Locale.US), stats.rttMs, stats.inferMs));
            } else if (stats.connected) {
                statusDot.setTextColor(Color.parseColor("#FBBF24"));
                statusText.setText("Connected · Smoothing network buffer…");
            } else {
                statusDot.setTextColor(Color.parseColor("#F87171"));
                statusText.setText("Offline — Using Normal Mic");
            }
        });
    }
}
