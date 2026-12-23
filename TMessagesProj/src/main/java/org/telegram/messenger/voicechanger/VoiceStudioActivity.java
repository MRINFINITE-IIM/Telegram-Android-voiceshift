package org.telegram.messenger.voicechanger;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.widget.Button;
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
    private Button recordBtn;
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 48, 40, 48);
        root.setBackgroundColor(Color.parseColor("#13161C"));

        TextView header = new TextView(this);
        header.setText("Voice Studio — Custom AI Voices");
        header.setTextSize(20f);
        header.setTextColor(Color.WHITE);
        root.addView(header);

        quotaText = new TextView(this);
        quotaText.setText("Loading voice slots...");
        quotaText.setTextSize(14f);
        quotaText.setTextColor(Color.parseColor("#58A6FF"));
        quotaText.setPadding(0, 8, 0, 20);
        root.addView(quotaText);

        serverInput = new EditText(this);
        serverInput.setHint("Cloud GPU Server URL (https://...)");
        serverInput.setText(VoiceChangerConfig.getServerUrl(this));
        serverInput.setTextColor(Color.WHITE);
        serverInput.setHintTextColor(Color.GRAY);
        root.addView(serverInput);

        Button saveServerBtn = new Button(this);
        saveServerBtn.setText("Save Server & Reconnect");
        saveServerBtn.setOnClickListener(v -> {
            VoiceChangerConfig.setServerUrl(this, serverInput.getText().toString());
            refreshAll();
        });
        root.addView(saveServerBtn);

        nameInput = new EditText(this);
        nameInput.setHint("Custom Voice Name (e.g., My Studio Voice)");
        nameInput.setTextColor(Color.WHITE);
        nameInput.setHintTextColor(Color.GRAY);
        root.addView(nameInput);

        consentBox = new CheckBox(this);
        consentBox.setText("I confirm this is my own voice or I have explicit permission from the speaker.");
        consentBox.setTextColor(Color.LTGRAY);
        root.addView(consentBox);

        recordBtn = new Button(this);
        recordBtn.setText("1. Record Clean Sample (min 10s)");
        recordBtn.setOnClickListener(v -> toggleRecording());
        root.addView(recordBtn);

        Button pickBtn = new Button(this);
        pickBtn.setText("Or Pick Audio File (.m4a / .ogg / .mp3 / .wav)");
        pickBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("audio/*");
            startActivityForResult(intent, REQ_PICK_AUDIO);
        });
        root.addView(pickBtn);

        Button trainBtn = new Button(this);
        trainBtn.setText("2. Upload & Train RVC v2");
        trainBtn.setOnClickListener(v -> createUploadAndTrain());
        root.addView(trainBtn);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        root.addView(progressBar);

        statusText = new TextView(this);
        statusText.setText("Ready.");
        statusText.setTextSize(13f);
        statusText.setTextColor(Color.parseColor("#B0B8C5"));
        statusText.setPadding(0, 12, 0, 20);
        root.addView(statusText);

        TextView existingHeader = new TextView(this);
        existingHeader.setText("Your Custom Voices");
        existingHeader.setTextSize(16f);
        existingHeader.setTextColor(Color.WHITE);
        existingHeader.setPadding(0, 12, 0, 8);
        root.addView(existingHeader);

        voiceListContainer = new LinearLayout(this);
        voiceListContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(voiceListContainer);

        ScrollView scroll = new ScrollView(this);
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
                recordBtn.setText("Stop Recording");
                statusText.setText("Recording... speak clearly in a quiet room.");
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
                statusText.setText("Sample ready: " + (recordedFile != null ? recordedFile.getName() : ""));
            }
        }
    }

    private void createUploadAndTrain() {
        String voiceName = nameInput.getText().toString().trim();
        File sample = recordedFile;
        if (voiceName.isEmpty()) { toast("Enter a voice name first."); return; }
        if (!consentBox.isChecked()) { toast("Please confirm voice consent first."); return; }
        if (sample == null || !sample.exists()) { toast("Record or pick an audio sample first."); return; }

        statusText.setText("Creating custom voice slot...");
        progressBar.setProgress(5);
        bg.execute(() -> {
            try {
                VoiceItem created = api.createCustomVoice(voiceName, "Created from Android Voice Studio", true);
                main.post(() -> statusText.setText("Uploading sample..."));
                api.uploadSample(created.id, sample);
                main.post(() -> {
                    statusText.setText("Starting RVC v2 GPU training...");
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
                    statusText.setText("RVC v2 voice ready for live Telegram calls!");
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
                main.post(() -> {
                    quotaText.setText(String.format(Locale.US, "Custom Voices: %d / %d used",
                            quota.usedVoiceSlots, quota.maxVoiceSlots));
                    voiceListContainer.removeAllViews();
                    for (VoiceItem v : custom) {
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setPadding(0, 12, 0, 12);
                        TextView tv = new TextView(this);
                        tv.setText(v.name + "\n" + v.status.toUpperCase(Locale.US) + " · " + v.engine.toUpperCase(Locale.US));
                        tv.setTextColor(Color.WHITE);
                        tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                        Button useBtn = new Button(this);
                        useBtn.setText("Use");
                        useBtn.setOnClickListener(view -> {
                            VoiceChangerConfig.setActiveVoiceId(this, v.id);
                            toast("Selected " + v.name);
                        });
                        Button delBtn = new Button(this);
                        delBtn.setText("Del");
                        delBtn.setOnClickListener(view -> bg.execute(() -> {
                            try { api.deleteVoice(v.id); } catch (Exception ignored) {}
                            refreshAll();
                        }));
                        row.addView(tv);
                        row.addView(useBtn);
                        row.addView(delBtn);
                        voiceListContainer.addView(row);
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
