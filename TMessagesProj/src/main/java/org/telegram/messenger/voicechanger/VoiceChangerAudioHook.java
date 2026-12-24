package org.telegram.messenger.voicechanger;

import java.nio.ByteBuffer;
import org.webrtc.audio.WebRtcAudioRecord;

/**
 * Drop-in WebRtcAudioRecord capture interceptor with continuous cross-frame resampling
 * (eliminates 100 Hz flat-step artifacts) and smooth mute/transition handling.
 */
public final class VoiceChangerAudioHook implements WebRtcAudioRecord.CaptureBufferInterceptor {
    public static volatile boolean enabled = false;
    public static volatile boolean bypass = false;
    public static volatile VoiceChangerStreamClient activeClient = null;

    private static final VoiceChangerAudioHook INSTANCE = new VoiceChangerAudioHook();

    private byte[] scratch = new byte[4096];
    private byte[] scratch16k = new byte[2048];
    // Cross-frame filter states so 10 ms WebRTC boundaries are mathematically continuous
    private int prevUp16 = 0;
    private int prevDown48A = 0;
    private int prevDown48B = 0;
    private boolean hasFilterState = false;

    private VoiceChangerAudioHook() {}

    public static void install() {
        INSTANCE.hasFilterState = false;
        WebRtcAudioRecord.captureInterceptor = INSTANCE;
    }

    public static void uninstall() {
        if (WebRtcAudioRecord.captureInterceptor == INSTANCE) {
            WebRtcAudioRecord.captureInterceptor = null;
        }
        INSTANCE.hasFilterState = false;
    }

    @Override
    public void onCaptureBuffer(ByteBuffer byteBuffer, int bytesRead, int sampleRate) {
        if (!enabled || bypass || bytesRead <= 0) {
            hasFilterState = false;
            return;
        }
        VoiceChangerStreamClient client = activeClient;
        if (client == null || !client.isHealthy()) {
            hasFilterState = false;
            return;
        }
        if (scratch.length < bytesRead) {
            scratch = new byte[bytesRead];
        }

        int origPos = byteBuffer.position();
        int origLimit = byteBuffer.limit();
        byteBuffer.position(0);
        byteBuffer.get(scratch, 0, bytesRead);

        boolean replaced;
        if (sampleRate == 48000) {
            int outSamples16 = (bytesRead / 2) / 3;
            int outBytes16 = outSamples16 * 2;
            if (outBytes16 <= 0) {
                byteBuffer.position(origPos);
                byteBuffer.limit(origLimit);
                return;
            }
            if (scratch16k.length < outBytes16) {
                scratch16k = new byte[outBytes16];
            }
            // Anti-aliased 3:1 downsample with continuous triangular weights [1, 2, 1] / 4 across boundaries
            for (int i = 0; i < outSamples16; i++) {
                int s0 = getShortLE(scratch, (i * 3) * 2);
                int s1 = getShortLE(scratch, (i * 3 + 1) * 2);
                int s2 = getShortLE(scratch, (i * 3 + 2) * 2);
                int filtered = hasFilterState ? (prevDown48B + (s0 * 2) + s1) >> 2 : (s0 + s1 + s2) / 3;
                prevDown48A = s1;
                prevDown48B = s2;
                hasFilterState = true;
                putShortLE(scratch16k, i * 2, filtered);
            }
            // Never flashes raw male audio on a brief jitter underrun; fills faded silence instead
            replaced = client.processFrameInPlace(scratch16k, outBytes16);
            if (replaced) {
                // Continuous 1:3 linear upsample interpolating from previous frame's final 16 kHz sample
                int prev = prevUp16;
                for (int i = 0; i < outSamples16; i++) {
                    int cur = getShortLE(scratch16k, i * 2);
                    putShortLE(scratch, (i * 3) * 2, (prev * 2 + cur) / 3);
                    putShortLE(scratch, (i * 3 + 1) * 2, (prev + cur * 2) / 3);
                    putShortLE(scratch, (i * 3 + 2) * 2, cur);
                    prev = cur;
                }
                prevUp16 = prev;
            }
        } else if (sampleRate == 16000) {
            replaced = client.processFrameInPlace(scratch, bytesRead);
        } else {
            replaced = false;
        }

        if (replaced) {
            byteBuffer.position(0);
            byteBuffer.put(scratch, 0, bytesRead);
        }
        byteBuffer.position(origPos);
        byteBuffer.limit(origLimit);
    }

    private static int getShortLE(byte[] buf, int off) {
        return (short) ((buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8));
    }

    private static void putShortLE(byte[] buf, int off, int val) {
        int clamped = Math.max(-32768, Math.min(32767, val));
        buf[off] = (byte) (clamped & 0xFF);
        buf[off + 1] = (byte) ((clamped >> 8) & 0xFF);
    }
}
