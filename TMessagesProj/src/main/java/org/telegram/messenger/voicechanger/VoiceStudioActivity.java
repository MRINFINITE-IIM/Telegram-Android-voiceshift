package org.telegram.messenger.voicechanger;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.telegram.messenger.voicechanger.VoiceChangerModels.TrainingJobInfo;
import org.telegram.messenger.voicechanger.VoiceChangerModels.UserQuota;
import org.telegram.messenger.voicechanger.VoiceChangerModels.VoiceItem;

/**
 * Sleek full-screen Voice Studio with proper status-bar / nav-bar padding (edge-to-edge safe).
 */
public class VoiceStudioActivity extends Activity {
    private static final int REQ_PICK_AUDIO = 1001;

    private VoiceChangerApiClient api;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private MediaRecorder recorder;
    private File recordedFile;
    private boolean isRecording = false;

    private TextView quotaText;
    private EditText serverInput;
    private EditText nameInput;
    private CheckBox consentBox;
    private TextView recordBtn;
    private TextView statusText;
    private ProgressBar progressBar;
    private LinearLayout voiceListContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        api = new VoiceChangerApiClient(this);
        buildUi();
        refreshAll();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private GradientDrawable cardBg(String fillHex, int radiusDp, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private TextView makeButton(String label, String bgHex, String textHex) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextSize(14f);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setTextColor(Color.parseColor(textHex));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(14), dp(13), dp(14), dp(13));
        btn.setBackground(cardBg(bgHex, 12, null));
        return btn;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(cardBg("#161D2B", 16, "#253046"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(16);
        card.setLayoutParams(lp);
        return card;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#0B0F17"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // Generous safe top/bottom padding so nothing overlaps status bar or nav bar
        int statusBarPad = dp(42);
        int resId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            statusBarPad = getResources().getDimensionPixelSize(resId) + dp(16);
        }
        root.setPadding(dp(18), statusBarPad, dp(18), dp(42));

        // Top bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);

        TextView backBtn = new TextView(this);
        backBtn.setText("←");
        backBtn.setTextSize(20f);
        backBtn.setTextColor(Color.WHITE);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setBackground(cardBg("#161D2B", 18, "#253046"));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        bLp.rightMargin = dp(12);
        backBtn.setOnClickListener(v -> finish());

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView header = new TextView(this);
        header.setText("VoiceShift Studio");
        header.setTextSize(20f);
        header.setTypeface(null, Typeface.BOLD);
        header.setTextColor(Color.WHITE);
        quotaText = new TextView(this);
        quotaText.setText("Connecting to server…");
        quotaText.setTextSize(12.5f);
        quotaText.setTextColor(Color.parseColor("#60A5FA"));
        titleCol.addView(header);
        titleCol.addView(quotaText);

        topBar.addView(backBtn, bLp);
        topBar.addView(titleCol);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.bottomMargin = dp(18);
        root.addView(topBar, tbLp);

        // Card 1: Cloud GPU Server
        LinearLayout srvCard = makeCard();
        TextView srvTitle = new TextView(this);
        srvTitle.setText("CLOUD GPU SERVER");
        srvTitle.setTextSize(11f);
        srvTitle.setTypeface(null, Typeface.BOLD);
        srvTitle.setTextColor(Color.parseColor("#64748B"));
        srvTitle.setPadding(0, 0, 0, dp(8));
        srvCard.addView(srvTitle);

        serverInput = new EditText(this);
        serverInput.setHint("https://xxxx-8000.proxy.runpod.net");
        serverInput.setText(VoiceChangerConfig.getServerUrl(this));
        serverInput.setTextColor(Color.WHITE);
        serverInput.setHintTextColor(Color.parseColor("#64748B"));
        serverInput.setTextSize(13.5f);
        serverInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        serverInput.setBackground(cardBg("#0D111A", 10, "#334155"));
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.bottomMargin = dp(10);
        srvCard.addView(serverInput, inLp);

        TextView saveServerBtn = makeButton("Save & Reconnect", "#2563EB", "#FFFFFF");
        saveServerBtn.setOnClickListener(v -> {
            VoiceChangerConfig.setServerUrl(this, serverInput.getText().toString());
            refreshAll();
        });
        srvCard.addView(saveServerBtn);
        root.addView(srvCard);

        // Card 2: Your Custom Voices
        LinearLayout listCard = makeCard();
        TextView listTitle = new TextView(this);
        listTitle.setText("YOUR CUSTOM VOICES");
        listTitle.setTextSize(11f);
        listTitle.setTypeface(null, Typeface.BOLD);
        listTitle.setTextColor(Color.parseColor("#64748B"));
        listTitle.setPadding(0, 0, 0, dp(8));
        listCard.addView(listTitle);

        voiceListContainer = new LinearLayout(this);
        voiceListContainer.setOrientation(LinearLayout.VERTICAL);
        listCard.addView(voiceListContainer);
        root.addView(listCard);

        // Card 3: Create New Voice
        LinearLayout trainCard = makeCard();
        TextView trTitle = new TextView(this);
        trTitle.setText("TRAIN NEW VOICE");
        trTitle.setTextSize(11f);
        trTitle.setTypeface(null, Typeface.BOLD);
        trTitle.setTextColor(Color.parseColor("#64748B"));
        trTitle.setPadding(0, 0, 0, dp(8));
        trainCard.addView(trTitle);

        nameInput = new EditText(this);
        nameInput.setHint("Voice name (e.g. My Voice)");
        nameInput.setTextColor(Color.WHITE);
        nameInput.setHintTextColor(Color.parseColor("#64748B"));
        nameInput.setTextSize(14f);
        nameInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        nameInput.setBackground(cardBg("#0D111A", 10, "#334155"));
        trainCard.addView(nameInput, inLp);

        consentBox = new CheckBox(this);
        consentBox.setText("I have explicit permission from the speaker.");
        consentBox.setTextColor(Color.parseColor("#CBD5E1"));
        consentBox.setTextSize(12.5f);
        consentBox.setPadding(0, dp(4), 0, dp(10));
        trainCard.addView(consentBox);

        recordBtn = makeButton("1. Record Clean Sample (min 10s)", "#1E293B", "#E2E8F0");
        recordBtn.setOnClickListener(v -> toggleRecording());
        LinearLayout.LayoutParams btnGap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnGap.bottomMargin = dp(8);
        trainCard.addView(recordBtn, btnGap);

        TextView pickBtn = makeButton("Or Pick Audio File (.wav / .mp3 / .m4a)", "#1E293B", "#E2E8F0");
        pickBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("audio/*");
            startActivityForResult(intent, REQ_PICK_AUDIO);
        });
        trainCard.addView(pickBtn, btnGap);

        TextView trainBtn = makeButton("2. Upload & Train AI Voice", "#16A34A", "#FFFFFF");
        trainBtn.setOnClickListener(v -> createUploadAndTrain());
        trainCard.addView(trainBtn, btnGap);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        trainCard.addView(progressBar);

        statusText = new TextView(this);
        statusText.setText("Ready.");
        statusText.setTextSize(12.5f);
        statusText.setTextColor(Color.parseColor("#94A3B8"));
        statusText.setPadding(0, dp(8), 0, 0);
        trainCard.addView(statusText);

        root.addView(trainCard);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void toggleRecording() {
        if (!isRecording) {
            try {
                File file = new File(getCacheDir(), "vc_sample_" + System.currentTimeMillis() + ".m4a");
                MediaRecorder rec = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? new MediaRecorder(this)
                        : new MediaRecorder();
                rec.setAudioSource(MediaRecorder.AudioSource.MIC);
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                rec.setAudioSamplingRate(44100);
                rec.setAudioEncodingBitRate(128000);
                rec.setOutputFile(file.getAbsolutePath());
                rec.prepare();
                rec.start();
                recorder = rec;
                recordedFile = file;
                isRecording = true;
                recordBtn.setText("■ Stop Recording");
                recordBtn.setBackground(cardBg("#DC2626", 12, null));
                statusText.setText("Recording… speak clearly in a quiet room.");
            } catch (Exception e) {
                toast("Mic error: " + e.getMessage());
            }
        } else {
            try {
                if (recorder != null) recorder.stop();
            } catch (Exception ignored) {
            } finally {
                if (recorder != null) recorder.release();
                recorder = null;
                isRecording = false;
                recordBtn.setText("Re-record Sample");
                recordBtn.setBackground(cardBg("#1E293B", 12, null));
                statusText.setText("Sample ready: " + (recordedFile != null ? recordedFile.getName() : ""));
            }
        }
    }

    private void createUploadAndTrain() {
        String voiceName = nameInput.getText().toString().trim();
        File sample = recordedFile;
        if (voiceName.isEmpty()) { toast("Enter a voice name first."); return; }
        if (!consentBox.isChecked()) { toast("Please confirm speaker permission first."); return; }
        if (sample == null || !sample.exists()) { toast("Record or pick an audio sample first."); return; }

        statusText.setText("Creating voice slot…");
        progressBar.setProgress(5);
        bg.execute(() -> {
            try {
                VoiceItem created = api.createCustomVoice(voiceName, "Created from VoiceShift Studio", true);
                main.post(() -> statusText.setText("Uploading sample…"));
                api.uploadSample(created.id, sample);
                main.post(() -> {
                    statusText.setText("Starting RVC v2 GPU training…");
                    progressBar.setProgress(15);
                });
                api.startTraining(created.id, "best", "rmvpe");
                pollTrainingProgress(created.id);
                refreshAll();
            } catch (Exception e) {
                main.post(() -> {
                    statusText.setText("Error: " + e.getMessage());
                    toast(e.getMessage() != null ? e.getMessage() : "Failed");
                });
            }
        });
    }

    private void pollTrainingProgress(String voiceId) {
        Runnable[] holder = new Runnable[1];
        holder[0] = () -> bg.execute(() -> {
            TrainingJobInfo job = api.getLatestJob(voiceId);
            main.post(() -> {
                if (job == null) return;
                progressBar.setProgress((int) job.progressPct);
                statusText.setText(String.format(Locale.US, "Training [%s] %d%% (%d/%d epochs)",
                        job.stage, (int) job.progressPct, job.epochsDone, job.epochsTotal));
                if ("completed".equals(job.stage)) {
                    statusText.setText("AI voice ready for live calls!");
                    VoiceChangerConfig.setActiveVoiceId(this, voiceId);
                    refreshAll();
                } else if ("failed".equals(job.stage)) {
                    statusText.setText("Training error: " + (job.errorMessage != null ? job.errorMessage : "failed"));
                    refreshAll();
                } else {
                    main.postDelayed(holder[0], 4000L);
                }
            });
        });
        main.postDelayed(holder[0], 3000L);
    }

    private void refreshAll() {
        bg.execute(() -> {
            try {
                UserQuota quota = api.getQuota();
                List<VoiceItem> all = api.fetchAllVoices();
                List<VoiceItem> custom = new ArrayList<>();
                for (VoiceItem v : all) {
                    if (!v.isPreset) custom.add(v);
                }
                String activeId = VoiceChangerConfig.getActiveVoiceId(this);
                main.post(() -> {
                    quotaText.setText(String.format(Locale.US, "Connected · %d custom voice(s)", custom.size()));
                    voiceListContainer.removeAllViews();
                    if (custom.isEmpty()) {
                        TextView empty = new TextView(this);
                        empty.setText("No custom voices yet. Import one on PC or train below.");
                        empty.setTextColor(Color.parseColor("#94A3B8"));
                        empty.setTextSize(13f);
                        voiceListContainer.addView(empty);
                        return;
                    }
                    for (VoiceItem v : custom) {
                        boolean isActive = v.id.equals(activeId);
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(12), dp(12), dp(12), dp(12));
                        row.setBackground(cardBg("#0D111A", 12, isActive ? "#2563EB" : "#253046"));
                        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        rLp.bottomMargin = dp(8);

                        LinearLayout meta = new LinearLayout(this);
                        meta.setOrientation(LinearLayout.VERTICAL);
                        meta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        TextView name = new TextView(this);
                        name.setText(v.name);
                        name.setTextSize(15f);
                        name.setTypeface(null, Typeface.BOLD);
                        name.setTextColor(Color.WHITE);
                        TextView sub = new TextView(this);
                        sub.setText(v.status.toUpperCase(Locale.US) + " · " + (v.hasRvcModel ? "HD AI" : v.engine.toUpperCase(Locale.US)));
                        sub.setTextSize(11.5f);
                        sub.setTextColor(Color.parseColor("ready".equalsIgnoreCase(v.status) ? "#4ADE80" : "#94A3B8"));
                        meta.addView(name);
                        meta.addView(sub);

                        TextView useBtn = makeButton(isActive ? "Active" : "Use", isActive ? "#1D4ED8" : "#2563EB", "#FFFFFF");
                        useBtn.setTextSize(12.5f);
                        useBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
                        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        uLp.rightMargin = dp(8);
                        useBtn.setOnClickListener(view -> {
                            VoiceChangerConfig.setActiveVoiceId(this, v.id);
                            VoiceChangerManager.getInstance(this).selectVoice(v.id);
                            toast("Selected " + v.name);
                            refreshAll();
                        });

                        TextView delBtn = makeButton("Del", "#7F1D1D", "#FECACA");
                        delBtn.setTextSize(12.5f);
                        delBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
                        delBtn.setOnClickListener(view -> bg.execute(() -> {
                            try { api.deleteVoice(v.id); } catch (Exception ignored) {}
                            refreshAll();
                        }));

                        row.addView(meta);
                        row.addView(useBtn, uLp);
                        row.addView(delBtn);
                        voiceListContainer.addView(row, rLp);
                    }
                });
            } catch (Exception e) {
                main.post(() -> quotaText.setText("Connect failed: " + e.getMessage()));
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            String name = queryDisplayName(uri);
            if (name == null) name = "picked_sample.wav";
            File dst = new File(getCacheDir(), name);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(dst)) {
                if (in != null) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                recordedFile = dst;
                statusText.setText("Selected file: " + name);
            } catch (Exception e) {
                toast("File error: " + e.getMessage());
            }
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
