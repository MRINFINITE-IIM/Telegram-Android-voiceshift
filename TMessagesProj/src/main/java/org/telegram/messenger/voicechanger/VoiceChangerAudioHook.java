package org.telegram.messenger.voicechanger;

import java.nio.ByteBuffer;
import org.webrtc.audio.WebRtcAudioRecord;

/**
 * Drop-in WebRtcAudioRecord capture interceptor.
 * Handles both 16 kHz and 48 kHz WebRTC capture buffers cleanly with zero allocation when disabled.
 */
public final class VoiceChangerAudioHook implements WebRtcAudioRecord.CaptureBufferInterceptor {
    public static volatile boolean enabled = false;
    public static volatile boolean bypass = false;
    public static volatile VoiceChangerStreamClient activeClient = null;

    private static final VoiceChangerAudioHook INSTANCE = new VoiceChangerAudioHook();

    private byte[] scratch = new byte[4096];
    private byte[] scratch16k = new byte[2048];

    private VoiceChangerAudioHook() {}

    public static void install() {
        WebRtcAudioRecord.captureInterceptor = INSTANCE;
    }

    public static void uninstall() {
        if (WebRtcAudioRecord.captureInterceptor == INSTANCE) {
            WebRtcAudioRecord.captureInterceptor = null;
        }
    }

    @Override
    public void onCaptureBuffer(ByteBuffer byteBuffer, int bytesRead, int sampleRate) {
        if (!enabled || bypass || bytesRead <= 0) {
            return;
        }
        VoiceChangerStreamClient client = activeClient;
        if (client == null || !client.isHealthy()) {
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
            // 3:1 downsample PCM16 48 kHz -> 16 kHz (tiny mobile bandwidth + exact HuBERT rate)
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
            for (int i = 0; i < outSamples16; i++) {
                int s0 = getShortLE(scratch, (i * 3) * 2);
                int s1 = getShortLE(scratch, (i * 3 + 1) * 2);
                int s2 = getShortLE(scratch, (i * 3 + 2) * 2);
                putShortLE(scratch16k, i * 2, (s0 + s1 + s2) / 3);
            }
            replaced = client.processFrameInPlace(scratch16k, outBytes16);
            if (replaced) {
                // 1:3 linear upsample PCM16 16 kHz -> 48 kHz
                for (int i = 0; i < outSamples16; i++) {
                    int a = getShortLE(scratch16k, i * 2);
                    int b = (i + 1 < outSamples16) ? getShortLE(scratch16k, (i + 1) * 2) : a;
                    putShortLE(scratch, (i * 3) * 2, a);
                    putShortLE(scratch, (i * 3 + 1) * 2, (a * 2 + b) / 3);
                    putShortLE(scratch, (i * 3 + 2) * 2, (a + b * 2) / 3);
                }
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
