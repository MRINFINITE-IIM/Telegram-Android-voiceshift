package org.telegram.messenger.voicechanger;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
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
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.voicechanger.VoiceChangerModels.VoiceItem;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

/**
 * Sleek full-width dark bottom sheet for recording studio-quality 40 kHz RMVPE AI voice notes
 * directly inside any Telegram chat, previewing, and sending as a native Telegram .ogg voice note
 * (or sharing straight to WhatsApp in 1 tap!).
 */
public class VoiceNoteAiSheet extends Dialog {
    private final Activity activity;
    private final int currentAccount;
    private final long dialogId;
    private final MessageObject replyToMsg;
    private final MessageObject threadMsg;
    private final VoiceChangerApiClient api;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private MediaRecorder recorder;
    private MediaPlayer player;
    private File rawFile;
    private File convertedFile;
    private boolean isRecording = false;
    private boolean isPlaying = false;
    private long recStartMs = 0L;
    private double convertedDurationSec = 1.0;

    private TextView statusTv;
    private TextView recordBtn;
    private LinearLayout previewRow;
    private TextView playBtn;
    private TextView sendBtn;
    private TextView waBtn;
    private RadioGroup voiceGroup;
    private final TextView[] modeCards = new TextView[4];
    private String selectedVoiceId;
    private float selIndexRate;
    private float selProtect;

    private static final String[] MODE_NAMES = {"Crisp Hinglish", "Natural", "Soft & Breathy", "Strong Match"};
    private static final float[] MODE_INDEX = {0.05f, 0.15f, 0.00f, 0.30f};
    private static final float[] MODE_PROTECT = {0.22f, 0.30f, 0.18f, 0.35f};

    public VoiceNoteAiSheet(Activity activity, int currentAccount, long dialogId,
                            MessageObject replyToMsg, MessageObject threadMsg) {
        super(activity);
        this.activity = activity;
        this.currentAccount = currentAccount;
        this.dialogId = dialogId;
        this.replyToMsg = replyToMsg;
        this.threadMsg = threadMsg;
        this.api = new VoiceChangerApiClient(activity);
        this.selectedVoiceId = VoiceChangerConfig.getActiveVoiceId(activity);
        this.selIndexRate = VoiceChangerConfig.getIndexRate(activity);
        this.selProtect = VoiceChangerConfig.getProtect(activity);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        buildUi();
        applyFullWidthBottomWindow();
        loadVoices();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getContext().getResources().getDisplayMetrics()));
    }

    private GradientDrawable bg(String fillHex, int radiusDp, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) gd.setStroke(dp(1), Color.parseColor(strokeHex));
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
        Context ctx = getContext();
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setMinimumWidth(dm.widthPixels);
        root.setPadding(dp(20), dp(12), dp(20), dp(26));
        GradientDrawable sheet = new GradientDrawable();
        sheet.setColor(Color.parseColor("#0D111A"));
        float r = dp(24);
        sheet.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        root.setBackground(sheet);

        View handle = new View(ctx);
        handle.setBackground(bg("#334155", 4, null));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(44), dp(4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(14);
        root.addView(handle, hLp);

        // Header
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = new TextView(ctx);
        title.setText("AI Voice Note");
        title.setTextSize(20f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        statusTv = new TextView(ctx);
        statusTv.setText("Studio 40 kHz RMVPE · Record naturally");
        statusTv.setTextSize(12f);
        statusTv.setTextColor(Color.parseColor("#94A3B8"));
        titleCol.addView(title);
        titleCol.addView(statusTv);

        TextView close = new TextView(ctx);
        close.setText("✕");
        close.setTextSize(16f);
        close.setTextColor(Color.parseColor("#94A3B8"));
        close.setGravity(Gravity.CENTER);
        close.setBackground(bg("#1B2230", 18, null));
        close.setOnClickListener(v -> dismiss());
        hdr.addView(titleCol);
        hdr.addView(close, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(14);
        root.addView(hdr, hdrLp);

        // Record button
        recordBtn = new TextView(ctx);
        recordBtn.setText("🎤  Tap to Record Voice Note");
        recordBtn.setTextSize(15.5f);
        recordBtn.setTypeface(null, Typeface.BOLD);
        recordBtn.setTextColor(Color.WHITE);
        recordBtn.setGravity(Gravity.CENTER);
        recordBtn.setPadding(dp(16), dp(18), dp(16), dp(18));
        recordBtn.setBackground(bg("#2563EB", 16, "#60A5FA"));
        recordBtn.setOnClickListener(v -> toggleRecord());
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.bottomMargin = dp(12);
        root.addView(recordBtn, rbLp);

        // Preview + Send + WhatsApp row (shown once converted)
        previewRow = new LinearLayout(ctx);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = dp(14);

        playBtn = new TextView(ctx);
        playBtn.setText("▶ Play");
        playBtn.setTextSize(13.5f);
        playBtn.setTypeface(null, Typeface.BOLD);
        playBtn.setTextColor(Color.WHITE);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        playBtn.setBackground(bg("#1E293B", 12, "#334155"));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = dp(6);
        playBtn.setOnClickListener(v -> togglePreview());

        sendBtn = new TextView(ctx);
        sendBtn.setText("Send Note");
        sendBtn.setTextSize(13.5f);
        sendBtn.setTypeface(null, Typeface.BOLD);
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        sendBtn.setBackground(bg("#16A34A", 12, null));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        p2.rightMargin = dp(6);
        sendBtn.setOnClickListener(v -> sendAsTelegramVoiceNote());

        waBtn = new TextView(ctx);
        waBtn.setText("WhatsApp");
        waBtn.setTextSize(13f);
        waBtn.setTypeface(null, Typeface.BOLD);
        waBtn.setTextColor(Color.WHITE);
        waBtn.setGravity(Gravity.CENTER);
        waBtn.setPadding(dp(10), dp(12), dp(10), dp(12));
        waBtn.setBackground(bg("#15803D", 12, "#4ADE80"));
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        waBtn.setOnClickListener(v -> shareToWhatsApp());

        previewRow.addView(playBtn, p1);
        previewRow.addView(sendBtn, p2);
        previewRow.addView(waBtn, p3);
        root.addView(previewRow, prLp);

        // Mode chips 2x2
        TextView modeLbl = new TextView(ctx);
        modeLbl.setText("CLARITY STYLE");
        modeLbl.setTextSize(11f);
        modeLbl.setTypeface(null, Typeface.BOLD);
        modeLbl.setTextColor(Color.parseColor("#64748B"));
        modeLbl.setPadding(dp(2), dp(4), 0, dp(8));
        root.addView(modeLbl);

        int selMode = 0;
        float bestDiff = 999f;
        for (int i = 0; i < 4; i++) {
            float d = Math.abs(MODE_INDEX[i] - selIndexRate);
            if (d < bestDiff) { bestDiff = d; selMode = i; }
        }
        LinearLayout r1 = new LinearLayout(ctx);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout r2 = new LinearLayout(ctx);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(8);
        for (int i = 0; i < 4; i++) {
            final int m = i;
            TextView chip = new TextView(ctx);
            chip.setText(MODE_NAMES[i]);
            chip.setTextSize(12.5f);
            chip.setTypeface(null, Typeface.BOLD);
            chip.setTextColor(Color.WHITE);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(10), dp(10), dp(10), dp(10));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cLp.setMargins(i % 2 == 0 ? 0 : dp(4), 0, i % 2 == 0 ? dp(4) : 0, 0);
            chip.setOnClickListener(v -> {
                selIndexRate = MODE_INDEX[m];
                selProtect = MODE_PROTECT[m];
                VoiceChangerConfig.setIndexRate(ctx, selIndexRate);
                VoiceChangerConfig.setProtect(ctx, selProtect);
                highlightMode(m);
            });
            modeCards[i] = chip;
            (i < 2 ? r1 : r2).addView(chip, cLp);
        }
        highlightMode(selMode);
        root.addView(r1, rowLp);
        root.addView(r2, rowLp);

        // Voice picker
        TextView vLbl = new TextView(ctx);
        vLbl.setText("VOICE");
        vLbl.setTextSize(11f);
        vLbl.setTypeface(null, Typeface.BOLD);
        vLbl.setTextColor(Color.parseColor("#64748B"));
        vLbl.setPadding(dp(2), dp(8), 0, dp(6));
        root.addView(vLbl);

        voiceGroup = new RadioGroup(ctx);
        voiceGroup.setOrientation(RadioGroup.VERTICAL);
        ScrollView scroll = new ScrollView(ctx);
        scroll.setBackground(bg("#161D2B", 14, "#253046"));
        scroll.setPadding(dp(12), dp(6), dp(12), dp(6));
        scroll.addView(voiceGroup);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(140)));

        // Manage / Train button
        TextView manageBtn = new TextView(ctx);
        manageBtn.setText("Manage / Train New Voices");
        manageBtn.setTextSize(13.5f);
        manageBtn.setTypeface(null, Typeface.BOLD);
        manageBtn.setTextColor(Color.parseColor("#93C5FD"));
        manageBtn.setGravity(Gravity.CENTER);
        manageBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        manageBtn.setOnClickListener(v -> {
            activity.startActivity(new Intent(activity, VoiceStudioActivity.class));
            dismiss();
        });
        root.addView(manageBtn);

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void highlightMode(int idx) {
        for (int i = 0; i < modeCards.length; i++) {
            boolean active = (i == idx);
            modeCards[i].setBackground(bg(active ? "#1D4ED8" : "#161D2B", 12, active ? "#60A5FA" : "#253046"));
        }
    }

    private void loadVoices() {
        bg.execute(() -> {
            try {
                List<VoiceItem> voices = api.fetchAllVoices();
                main.post(() -> {
                    voiceGroup.removeAllViews();
                    for (VoiceItem v : voices) {
                        RadioButton rb = new RadioButton(getContext());
                        String tag = v.isPreset ? "Preset" : (v.hasRvcModel ? "HD AI" : v.status);
                        rb.setText(v.name + "  ·  " + tag);
                        rb.setTextColor(Color.WHITE);
                        rb.setTextSize(14f);
                        rb.setPadding(dp(8), dp(10), dp(8), dp(10));
                        rb.setId(Math.abs(v.id.hashCode()));
                        rb.setChecked(v.id.equals(selectedVoiceId));
                        rb.setOnClickListener(view -> {
                            selectedVoiceId = v.id;
                            VoiceChangerConfig.setActiveVoiceId(getContext(), v.id);
                        });
                        voiceGroup.addView(rb);
                    }
                });
            } catch (Exception e) {
                main.post(() -> statusTv.setText("Server waking or unreachable: " + e.getMessage()));
            }
        });
    }

    private void toggleRecord() {
        if (!isRecording) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 101);
                Toast.makeText(activity, "Allow microphone access, then tap Record again.", Toast.LENGTH_SHORT).show();
                return;
            }
            stopPreview();
            try {
                File cacheDir = new File(activity.getFilesDir(), "cache");
                cacheDir.mkdirs();
                rawFile = new File(cacheDir, "ai_vn_in_" + System.currentTimeMillis() + ".m4a");
                MediaRecorder rec = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? new MediaRecorder(activity)
                        : new MediaRecorder();
                rec.setAudioSource(MediaRecorder.AudioSource.MIC);
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                rec.setAudioSamplingRate(44100);
                rec.setAudioEncodingBitRate(128000);
                rec.setOutputFile(rawFile.getAbsolutePath());
                rec.prepare();
                rec.start();
                recorder = rec;
                isRecording = true;
                recStartMs = System.currentTimeMillis();
                previewRow.setVisibility(View.GONE);
                recordBtn.setText("■  Stop & Convert to AI Voice");
                recordBtn.setBackground(bg("#DC2626", 16, "#FCA5A5"));
                statusTv.setText("Recording… speak naturally.");
            } catch (Exception e) {
                Toast.makeText(activity, "Mic error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else {
            long durMs = System.currentTimeMillis() - recStartMs;
            convertedDurationSec = Math.max(1.0, durMs / 1000.0);
            try {
                if (recorder != null) recorder.stop();
            } catch (Exception ignored) {
            } finally {
                if (recorder != null) recorder.release();
                recorder = null;
                isRecording = false;
            }
            recordBtn.setText("Converting (40 kHz RMVPE)…");
            recordBtn.setBackground(bg("#334155", 16, null));
            recordBtn.setEnabled(false);
            statusTv.setText("Converting on Modal GPU…");
            File inCopy = rawFile;
            bg.execute(() -> {
                try {
                    File cacheDir = new File(activity.getFilesDir(), "cache");
                    cacheDir.mkdirs();
                    File out = new File(cacheDir, "ai_vn_out_" + System.currentTimeMillis() + ".ogg");
                    api.convertVoiceNote(inCopy, selectedVoiceId, selIndexRate, selProtect, out);
                    convertedFile = out;
                    main.post(() -> {
                        recordBtn.setEnabled(true);
                        recordBtn.setText("🎤  Record Again");
                        recordBtn.setBackground(bg("#2563EB", 16, "#60A5FA"));
                        previewRow.setVisibility(View.VISIBLE);
                        statusTv.setText("Ready! Preview, Send to Telegram, or Share to WhatsApp.");
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        recordBtn.setEnabled(true);
                        recordBtn.setText("🎤  Tap to Record Voice Note");
                        recordBtn.setBackground(bg("#2563EB", 16, "#60A5FA"));
                        statusTv.setText("Convert error: " + e.getMessage());
                    });
                }
            });
        }
    }

    private void togglePreview() {
        if (convertedFile == null || !convertedFile.exists()) return;
        if (isPlaying) {
            stopPreview();
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(convertedFile.getAbsolutePath());
            player.setOnCompletionListener(mp -> stopPreview());
            player.prepare();
            player.start();
            isPlaying = true;
            playBtn.setText("■ Stop");
        } catch (Exception e) {
            Toast.makeText(activity, "Play error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPreview() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        isPlaying = false;
        if (playBtn != null) playBtn.setText("▶ Play");
    }

    private void sendAsTelegramVoiceNote() {
        if (convertedFile == null || !convertedFile.exists()) return;
        stopPreview();
        try {
            TLRPC.TL_document doc = new TLRPC.TL_document();
            doc.id = 0;
            doc.date = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            doc.mime_type = "audio/ogg";
            doc.size = convertedFile.length();
            doc.dc_id = Integer.MIN_VALUE;

            TLRPC.TL_documentAttributeAudio attr = new TLRPC.TL_documentAttributeAudio();
            attr.voice = true;
            attr.flags |= 1024; // TL voice flag ensures Telegram renders native voice-note bubble (not file)
            attr.duration = convertedDurationSec;
            byte[] wf = MediaController.getWaveform(convertedFile.getAbsolutePath());
            if (wf != null && wf.length > 0) {
                attr.waveform = wf;
                attr.flags |= 4; // TL waveform flag
            }
            doc.attributes.add(attr);

            SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                    doc, null, convertedFile.getAbsolutePath(), dialogId,
                    replyToMsg, threadMsg, null, null, null, null,
                    true, 0, 0, 0, null, null, false
            );
            SendMessagesHelper.getInstance(currentAccount).sendMessage(params);
            Toast.makeText(activity, "AI Voice Note sent!", Toast.LENGTH_SHORT).show();
            dismiss();
        } catch (Exception e) {
            Toast.makeText(activity, "Send error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void shareToWhatsApp() {
        if (convertedFile == null || !convertedFile.exists()) return;
        stopPreview();
        try {
            Uri uri = FileProvider.getUriForFile(
                    activity, activity.getPackageName() + ".provider", convertedFile);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("audio/ogg");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setPackage("com.whatsapp");
            try {
                activity.startActivity(share);
            } catch (Exception ignored) {
                share.setPackage(null);
                activity.startActivity(Intent.createChooser(share, "Share AI Voice Note"));
            }
        } catch (Exception e) {
            Toast.makeText(activity, "Share error: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        applyFullWidthBottomWindow();
    }

    @Override
    protected void onStop() {
        stopPreview();
        if (isRecording && recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
            isRecording = false;
        }
        super.onStop();
    }
}
