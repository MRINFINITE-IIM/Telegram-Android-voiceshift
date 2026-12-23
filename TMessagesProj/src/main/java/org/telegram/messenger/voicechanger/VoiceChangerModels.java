package org.telegram.messenger.voicechanger;

public final class VoiceChangerModels {
    private VoiceChangerModels() {}

    public static final class VoiceItem {
        public final String id;
        public final String name;
        public final String description;
        public final String status;
        public final String engine;
        public final float pitchShift;
        public final float sampleDurationSec;
        public final Float sampleSnrDb;
        public final boolean hasZeroshotProfile;
        public final boolean hasRvcModel;
        public final boolean isPreset;
        public final String errorMessage;

        public VoiceItem(String id, String name, String description, String status, String engine,
                         float pitchShift, float sampleDurationSec, Float sampleSnrDb,
                         boolean hasZeroshotProfile, boolean hasRvcModel, boolean isPreset, String errorMessage) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.status = status;
            this.engine = engine;
            this.pitchShift = pitchShift;
            this.sampleDurationSec = sampleDurationSec;
            this.sampleSnrDb = sampleSnrDb;
            this.hasZeroshotProfile = hasZeroshotProfile;
            this.hasRvcModel = hasRvcModel;
            this.isPreset = isPreset;
            this.errorMessage = errorMessage;
        }
    }

    public static final class TrainingJobInfo {
        public final String id;
        public final String voiceId;
        public final String stage;
        public final float progressPct;
        public final int epochsTotal;
        public final int epochsDone;
        public final String f0Method;
        public final String qualityTier;
        public final String errorMessage;

        public TrainingJobInfo(String id, String voiceId, String stage, float progressPct,
                               int epochsTotal, int epochsDone, String f0Method, String qualityTier, String errorMessage) {
            this.id = id;
            this.voiceId = voiceId;
            this.stage = stage;
            this.progressPct = progressPct;
            this.epochsTotal = epochsTotal;
            this.epochsDone = epochsDone;
            this.f0Method = f0Method;
            this.qualityTier = qualityTier;
            this.errorMessage = errorMessage;
        }
    }

    public static final class UserQuota {
        public final String userId;
        public final int maxVoiceSlots;
        public final int usedVoiceSlots;
        public final int remainingVoiceSlots;

        public UserQuota(String userId, int maxVoiceSlots, int usedVoiceSlots, int remainingVoiceSlots) {
            this.userId = userId;
            this.maxVoiceSlots = maxVoiceSlots;
            this.usedVoiceSlots = usedVoiceSlots;
            this.remainingVoiceSlots = remainingVoiceSlots;
        }
    }

    public static final class LatencyStats {
        public final boolean connected;
        public final boolean bypassing;
        public final long rttMs;
        public final float inferMs;
        public final String engine;
        public final String activeVoiceId;

        public LatencyStats() {
            this(false, true, 0L, 0f, "dsp", "preset_natural");
        }

        public LatencyStats(boolean connected, boolean bypassing, long rttMs, float inferMs,
                            String engine, String activeVoiceId) {
            this.connected = connected;
            this.bypassing = bypassing;
            this.rttMs = rttMs;
            this.inferMs = inferMs;
            this.engine = engine;
            this.activeVoiceId = activeVoiceId;
        }
    }
}
