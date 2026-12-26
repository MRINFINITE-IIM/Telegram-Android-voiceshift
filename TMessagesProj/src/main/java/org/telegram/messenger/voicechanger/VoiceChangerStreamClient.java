package org.telegram.messenger.voicechanger;

import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONObject;
import org.telegram.messenger.voicechanger.VoiceChangerModels.LatencyStats;

/**
 * Real-time binary WebSocket PCM client with VoIP pre-roll jitter buffer.
 *
 * Key anti-pop design:
 * - Waits for ~180 ms pre-roll before draining so TCP proxy jitter doesn't starve 10 ms frames.
 * - On brief underruns while healthy/connected, smoothly fades to silence instead of flashing
 *   raw unconverted male voice (which caused the "patting / network glitch" sound).
 * - Only bypasses to raw mic if the server is genuinely unreachable/disconnected.
 */
public class VoiceChangerStreamClient {
    public interface StatsCallback {
        void onStats(LatencyStats stats);
    }

    private final long maxLatencyMs;
    private final StatsCallback onStatsUpdate;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build();

    private final ScheduledExecutorService pingScheduler = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> pingFuture;

    private volatile WebSocket webSocket;
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicLong lastResponseMs = new AtomicLong(0L);
    private volatile String activeVoiceId = "preset_natural";
    private volatile String activeEngine = "dsp";
    private volatile long lastRttMs = 0L;
    private volatile float lastInferMs = 0f;

    private int chunkBytesTarget = 3840; // 120 ms @ 16 kHz mono PCM16
    private int preRollBytes = 9600;     // 300 ms jitter cushion (absorbs India <-> US-East jitter)
    private int resumeRollBytes = 4800;  // 150 ms quick resume after brief stall
    private final Object outAccumLock = new Object();
    private byte[] outAccum = new byte[0];

    private final Object inLock = new Object();
    private final int maxInBufferBytes = 16000 * 2 * 96 / 100; // 960 ms cap prevents lag drift
    private final byte[] inBuffer = new byte[maxInBufferBytes];
    private int inHead = 0;
    private int inSize = 0;
    private boolean prebuffering = true;
    private int targetRollBytes = 9600;
    private int consecutiveMisses = 0;
    private boolean rampInNext = true;
    private int lastOutSample = 0;
    private int underrunCount = 0;

    public VoiceChangerStreamClient(long maxLatencyMs, StatsCallback onStatsUpdate) {
        this.maxLatencyMs = maxLatencyMs;
        this.onStatsUpdate = onStatsUpdate;
    }

    public void connect(String wsUrl, int sampleRate, int chunkMs, String voiceId, float indexRate, float protect) {
        disconnect();
        this.activeVoiceId = voiceId;
        this.chunkBytesTarget = (sampleRate * chunkMs / 1000) * 2;
        // 2.5 chunks initial pre-roll (~300 ms) absorbs transatlantic proxy jitter smoothly
        this.preRollBytes = Math.min(maxInBufferBytes / 2, (chunkBytesTarget * 5) / 2);
        this.resumeRollBytes = Math.min(preRollBytes, (chunkBytesTarget * 5) / 4);
        this.targetRollBytes = this.preRollBytes;
        resetBuffers();

        Request req = new Request.Builder().url(wsUrl).build();
        webSocket = client.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                connected.set(true);
                lastResponseMs.set(System.currentTimeMillis());
                setParams(null, indexRate, protect, null);
                emitStats();
                startHeartbeat();
            }

            @Override
            public void onMessage(WebSocket ws, ByteString bytes) {
                lastResponseMs.set(System.currentTimeMillis());
                pushConvertedBytes(bytes.toByteArray());
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                lastResponseMs.set(System.currentTimeMillis());
                handleControlMessage(text);
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                connected.set(false);
                emitStats();
            }

            @Override
            public void onClosed(WebSocket ws, int code, String reason) {
                connected.set(false);
                emitStats();
            }
        });
    }

    public void disconnect() {
        if (pingFuture != null) {
            pingFuture.cancel(true);
            pingFuture = null;
        }
        connected.set(false);
        WebSocket ws = webSocket;
        if (ws != null) {
            ws.close(1000, "Call ended");
            webSocket = null;
        }
        resetBuffers();
        emitStats();
    }

    public boolean isHealthy() {
        if (!connected.get()) {
            return false;
        }
        long age = System.currentTimeMillis() - lastResponseMs.get();
        return age <= Math.max(maxLatencyMs * 4L, 3000L);
    }

    public void switchVoice(String voiceId) {
        activeVoiceId = voiceId;
        WebSocket ws = webSocket;
        if (ws == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "switch_voice");
            msg.put("voice_id", voiceId);
            ws.send(msg.toString());
        } catch (Exception ignored) {
        }
    }

    public void setParams(Float pitchShift, Float indexRate, Float protect, Boolean bypass) {
        WebSocket ws = webSocket;
        if (ws == null) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "set_params");
            if (pitchShift != null) msg.put("pitch_shift", pitchShift.doubleValue());
            if (indexRate != null) msg.put("index_rate", indexRate.doubleValue());
            if (protect != null) msg.put("protect", protect.doubleValue());
            if (bypass != null) msg.put("bypass", bypass.booleanValue());
            ws.send(msg.toString());
        } catch (Exception ignored) {
        }
    }

    public boolean processFrameInPlace(byte[] frame, int length) {
        if (!isHealthy() || length <= 0) {
            return false;
        }
        synchronized (outAccumLock) {
            byte[] merged = new byte[outAccum.length + length];
            System.arraycopy(outAccum, 0, merged, 0, outAccum.length);
            System.arraycopy(frame, 0, merged, outAccum.length, length);

            int offset = 0;
            WebSocket ws = webSocket;
            while (merged.length - offset >= chunkBytesTarget) {
                byte[] slice = Arrays.copyOfRange(merged, offset, offset + chunkBytesTarget);
                if (ws != null) {
                    ws.send(ByteString.of(slice));
                }
                offset += chunkBytesTarget;
            }
            outAccum = Arrays.copyOfRange(merged, offset, merged.length);
        }
        // Always replaces the frame while connected & healthy (outputs faded silence on brief underrun,
        // never flashing raw unconverted male voice mid-sentence).
        fillConvertedOrSmoothSilence(frame, length);
        return true;
    }

    private void pushConvertedBytes(byte[] data) {
        synchronized (inLock) {
            int overflow = (inSize + data.length) - maxInBufferBytes;
            if (overflow > 0) {
                int drop = Math.min(overflow, inSize);
                inHead = (inHead + drop) % maxInBufferBytes;
                inSize -= drop;
            }
            int tailStart = (inHead + inSize) % maxInBufferBytes;
            int firstPart = Math.min(maxInBufferBytes - tailStart, data.length);
            System.arraycopy(data, 0, inBuffer, tailStart, firstPart);
            if (firstPart < data.length) {
                System.arraycopy(data, firstPart, inBuffer, 0, data.length - firstPart);
            }
            inSize += data.length;
            if (prebuffering && inSize >= targetRollBytes) {
                prebuffering = false;
                consecutiveMisses = 0;
                rampInNext = true;
            }
        }
    }

    private void fillConvertedOrSmoothSilence(byte[] dst, int length) {
        synchronized (inLock) {
            if (!prebuffering && inSize >= length) {
                int firstPart = Math.min(maxInBufferBytes - inHead, length);
                System.arraycopy(inBuffer, inHead, dst, 0, firstPart);
                if (firstPart < length) {
                    System.arraycopy(inBuffer, 0, dst, firstPart, length - firstPart);
                }
                inHead = (inHead + length) % maxInBufferBytes;
                inSize -= length;
                consecutiveMisses = 0;
                if (rampInNext) {
                    // Smooth 10 ms fade-in on resume eliminates click/pop/patting completely
                    int samples = length / 2;
                    for (int i = 0; i < samples; i++) {
                        int s = (short) ((dst[i * 2] & 0xFF) | ((dst[i * 2 + 1] & 0xFF) << 8));
                        int ramped = samples > 1 ? (s * i) / (samples - 1) : s;
                        dst[i * 2] = (byte) (ramped & 0xFF);
                        dst[i * 2 + 1] = (byte) ((ramped >> 8) & 0xFF);
                    }
                    rampInNext = false;
                }
                if (length >= 2) {
                    lastOutSample = (short) ((dst[length - 2] & 0xFF) | ((dst[length - 1] & 0xFF) << 8));
                }
                return;
            }
            if (!prebuffering) {
                consecutiveMisses++;
                // Allow 3 tiny missed frames (30 ms) before re-buffering so brief jitter doesn't cause big mute gaps
                if (consecutiveMisses >= 3) {
                    underrunCount++;
                    prebuffering = true;
                    targetRollBytes = resumeRollBytes;
                }
            }
            // Smooth linear decay to zero over this 10 ms frame (zero click, zero raw male pop)
            int samples = length / 2;
            int start = lastOutSample;
            for (int i = 0; i < samples; i++) {
                int val = samples > 1 ? (start * (samples - 1 - i)) / (samples - 1) : 0;
                dst[i * 2] = (byte) (val & 0xFF);
                dst[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
            }
            lastOutSample = 0;
            rampInNext = true;
        }
    }

    private void resetBuffers() {
        synchronized (outAccumLock) {
            outAccum = new byte[0];
        }
        synchronized (inLock) {
            inHead = 0;
            inSize = 0;
            prebuffering = true;
            targetRollBytes = preRollBytes;
            consecutiveMisses = 0;
            rampInNext = true;
            lastOutSample = 0;
            underrunCount = 0;
        }
    }

    private void handleControlMessage(String text) {
        try {
            JSONObject obj = new JSONObject(text);
            String type = obj.optString("type");
            if ("ready".equals(type) || "voice_switched".equals(type)) {
                activeVoiceId = obj.optString("voice_id", activeVoiceId);
                activeEngine = obj.optString("engine", activeEngine);
                emitStats();
            } else if ("pong".equals(type)) {
                long sentAt = obj.optLong("t", 0L);
                if (sentAt > 0L) {
                    lastRttMs = System.currentTimeMillis() - sentAt;
                }
                lastInferMs = (float) obj.optDouble("infer_ms", 0.0);
                emitStats();
            }
        } catch (Exception ignored) {
        }
    }

    private void startHeartbeat() {
        if (pingFuture != null) {
            pingFuture.cancel(true);
        }
        pingFuture = pingScheduler.scheduleAtFixedRate(() -> {
            if (connected.get()) {
                WebSocket ws = webSocket;
                if (ws == null) return;
                try {
                    JSONObject ping = new JSONObject();
                    ping.put("type", "ping");
                    ping.put("t", System.currentTimeMillis());
                    ws.send(ping.toString());
                } catch (Exception ignored) {
                }
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    private void emitStats() {
        if (onStatsUpdate != null) {
            onStatsUpdate.onStats(new LatencyStats(
                    connected.get(), !isHealthy(), lastRttMs, lastInferMs, activeEngine, activeVoiceId
            ));
        }
    }
}
