package org.telegram.messenger.voicechanger;

import android.content.Context;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.telegram.messenger.voicechanger.VoiceChangerModels.LatencyStats;

public final class VoiceChangerManager {
    public interface StatsListener {
        void onStatsChanged(LatencyStats stats);
    }

    private static volatile VoiceChangerManager instance;

    private final Context appContext;
    public final VoiceChangerApiClient apiClient;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final CopyOnWriteArraySet<StatsListener> listeners = new CopyOnWriteArraySet<>();
    private final VoiceChangerStreamClient streamClient;

    private volatile LatencyStats lastStats = new LatencyStats();
    private volatile boolean inCall = false;

    private VoiceChangerManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.apiClient = new VoiceChangerApiClient(this.appContext);
        this.streamClient = new VoiceChangerStreamClient(
                VoiceChangerConfig.getMaxLatencyMs(this.appContext),
                stats -> {
                    lastStats = stats;
                    for (StatsListener listener : listeners) {
                        listener.onStatsChanged(stats);
                    }
                }
        );
    }

    public static VoiceChangerManager getInstance(Context context) {
        VoiceChangerManager local = instance;
        if (local == null) {
            synchronized (VoiceChangerManager.class) {
                local = instance;
                if (local == null) {
                    local = new VoiceChangerManager(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    public void addStatsListener(StatsListener listener) {
        listeners.add(listener);
        listener.onStatsChanged(lastStats);
    }

    public void removeStatsListener(StatsListener listener) {
        listeners.remove(listener);
    }

    public void onCallStarted() {
        inCall = true;
        VoiceChangerAudioHook.activeClient = streamClient;
        VoiceChangerAudioHook.install();
        if (VoiceChangerConfig.isEnabled(appContext)) {
            connectStreamAsync();
        }
    }

    public void onCallEnded() {
        inCall = false;
        VoiceChangerAudioHook.enabled = false;
        VoiceChangerAudioHook.activeClient = null;
        VoiceChangerAudioHook.uninstall();
        streamClient.disconnect();
    }

    public void setEnabled(boolean enabled) {
        VoiceChangerConfig.setEnabled(appContext, enabled);
        VoiceChangerAudioHook.enabled = enabled;
        VoiceChangerAudioHook.bypass = !enabled;
        if (enabled && inCall) {
            VoiceChangerAudioHook.install();
            connectStreamAsync();
        } else if (!enabled) {
            streamClient.setParams(null, null, null, true);
        }
    }

    public void selectVoice(String voiceId) {
        VoiceChangerConfig.setActiveVoiceId(appContext, voiceId);
        streamClient.switchVoice(voiceId);
    }

    public void setPitchShift(float semitones) {
        VoiceChangerConfig.setPitchShift(appContext, semitones);
        streamClient.setParams(semitones, null, null, null);
    }

    public void setIndexRate(float val) {
        VoiceChangerConfig.setIndexRate(appContext, val);
        streamClient.setParams(null, val, null, null);
    }

    public void setProtect(float val) {
        VoiceChangerConfig.setProtect(appContext, val);
        streamClient.setParams(null, null, val, null);
    }

    private void connectStreamAsync() {
        bg.execute(() -> {
            try {
                String token = apiClient.ensureToken();
                String voiceId = VoiceChangerConfig.getActiveVoiceId(appContext);
                int sr = VoiceChangerConfig.getSampleRate(appContext);
                int chunkMs = VoiceChangerConfig.getChunkMs(appContext);
                float idx = VoiceChangerConfig.getIndexRate(appContext);
                float prot = VoiceChangerConfig.getProtect(appContext);
                String wsUrl = VoiceChangerConfig.getWsUrl(appContext, token, voiceId, sr, chunkMs);
                streamClient.connect(wsUrl, sr, chunkMs, voiceId, idx, prot);
                VoiceChangerAudioHook.activeClient = streamClient;
                VoiceChangerAudioHook.enabled = true;
                VoiceChangerAudioHook.bypass = false;
            } catch (Exception ignored) {
                VoiceChangerAudioHook.bypass = true;
            }
        });
    }
}
