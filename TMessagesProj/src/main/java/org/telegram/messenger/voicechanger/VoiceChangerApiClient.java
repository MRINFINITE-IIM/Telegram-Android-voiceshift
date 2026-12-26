package org.telegram.messenger.voicechanger;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.voicechanger.VoiceChangerModels.TrainingJobInfo;
import org.telegram.messenger.voicechanger.VoiceChangerModels.UserQuota;
import org.telegram.messenger.voicechanger.VoiceChangerModels.VoiceItem;

public class VoiceChangerApiClient {
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");
    private static final MediaType AUDIO_TYPE = MediaType.parse("audio/*");

    private final Context context;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .build();

    public VoiceChangerApiClient(Context context) {
        this.context = context.getApplicationContext();
    }

    private String baseUrl() {
        return VoiceChangerConfig.getServerUrl(context);
    }

    public String ensureToken() throws IOException {
        String existing = VoiceChangerConfig.getToken(context);
        if (existing != null && !existing.isEmpty()) {
            return existing;
        }
        try {
            JSONObject bodyJson = new JSONObject();
            bodyJson.put("device_id", VoiceChangerConfig.getDeviceId(context));
            bodyJson.put("display_name", "Telegram Android User");
            Request req = new Request.Builder()
                    .url(baseUrl() + "/api/v1/auth/register")
                    .post(RequestBody.create(bodyJson.toString(), JSON_TYPE))
                    .build();
            try (Response resp = http.newCall(req).execute()) {
                String raw = resp.body() != null ? resp.body().string() : "";
                if (!resp.isSuccessful()) {
                    throw new IOException("Auth failed (" + resp.code() + "): " + raw);
                }
                String token = new JSONObject(raw).getString("access_token");
                VoiceChangerConfig.setToken(context, token);
                return token;
            }
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("Auth error: " + e.getMessage(), e);
        }
    }

    public UserQuota getQuota() throws IOException {
        String token = ensureToken();
        Request req = new Request.Builder()
                .url(baseUrl() + "/api/v1/auth/me")
                .addHeader("Authorization", "Bearer " + token)
                .get()
                .build();
        try (Response resp = http.newCall(req).execute()) {
            String raw = resp.body() != null ? resp.body().string() : "";
            if (!resp.isSuccessful()) {
                throw new IOException("Quota check failed (" + resp.code() + "): " + raw);
            }
            JSONObject obj = new JSONObject(raw);
            return new UserQuota(
                    obj.getString("id"),
                    obj.getInt("max_voice_slots"),
                    obj.getInt("used_voice_slots"),
                    obj.getInt("remaining_voice_slots")
            );
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("Quota error: " + e.getMessage(), e);
        }
    }

    public List<VoiceItem> fetchAllVoices() throws IOException {
        List<VoiceItem> result = new ArrayList<>();
        Request presetsReq = new Request.Builder().url(baseUrl() + "/api/v1/voices/presets").get().build();
        try (Response resp = http.newCall(presetsReq).execute()) {
            if (resp.isSuccessful() && resp.body() != null) {
                JSONArray arr = new JSONArray(resp.body().string());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    result.add(new VoiceItem(
                            o.getString("id"),
                            o.getString("name"),
                            o.optString("description"),
                            "preset",
                            o.optString("engine", "dsp"),
                            (float) o.optDouble("pitch_shift", 0.0),
                            0f, null, false, false, true, null
                    ));
                }
            }
        } catch (Exception ignored) {
        }

        String token = ensureToken();
        Request customReq = new Request.Builder()
                .url(baseUrl() + "/api/v1/voices")
                .addHeader("Authorization", "Bearer " + token)
                .get()
                .build();
        try (Response resp = http.newCall(customReq).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                return result;
            }
            JSONArray arr = new JSONArray(resp.body().string());
            for (int i = 0; i < arr.length(); i++) {
                result.add(parseVoice(arr.getJSONObject(i)));
            }
        } catch (Exception e) {
            throw new IOException("Failed to parse voices: " + e.getMessage(), e);
        }
        return result;
    }

    public VoiceItem createCustomVoice(String name, String description, boolean consentAccepted) throws IOException {
        String token = ensureToken();
        try {
            JSONObject payload = new JSONObject();
            payload.put("name", name);
            payload.put("description", description);
            payload.put("consent_accepted", consentAccepted);
            payload.put("consent_text_version", VoiceChangerConfig.CONSENT_TEXT_VERSION);
            Request req = new Request.Builder()
                    .url(baseUrl() + "/api/v1/voices")
                    .addHeader("Authorization", "Bearer " + token)
                    .post(RequestBody.create(payload.toString(), JSON_TYPE))
                    .build();
            try (Response resp = http.newCall(req).execute()) {
                String raw = resp.body() != null ? resp.body().string() : "";
                if (!resp.isSuccessful()) {
                    throw new IOException(extractDetail(raw, resp.code()));
                }
                return parseVoice(new JSONObject(raw));
            }
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("Create voice error: " + e.getMessage(), e);
        }
    }

    public VoiceItem uploadSample(String voiceId, File audioFile) throws IOException {
        String token = ensureToken();
        MultipartBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", audioFile.getName(), RequestBody.create(audioFile, AUDIO_TYPE))
                .build();
        Request req = new Request.Builder()
                .url(baseUrl() + "/api/v1/voices/" + voiceId + "/samples")
                .addHeader("Authorization", "Bearer " + token)
                .post(body)
                .build();
        try (Response resp = http.newCall(req).execute()) {
            String raw = resp.body() != null ? resp.body().string() : "";
            if (!resp.isSuccessful()) {
                throw new IOException(extractDetail(raw, resp.code()));
            }
            return parseVoice(new JSONObject(raw));
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("Upload error: " + e.getMessage(), e);
        }
    }

    public TrainingJobInfo startTraining(String voiceId, String qualityTier, String f0Method) throws IOException {
        String token = ensureToken();
        try {
            JSONObject payload = new JSONObject();
            payload.put("quality_tier", qualityTier);
            payload.put("f0_method", f0Method);
            Request req = new Request.Builder()
                    .url(baseUrl() + "/api/v1/voices/" + voiceId + "/train")
                    .addHeader("Authorization", "Bearer " + token)
                    .post(RequestBody.create(payload.toString(), JSON_TYPE))
                    .build();
            try (Response resp = http.newCall(req).execute()) {
                String raw = resp.body() != null ? resp.body().string() : "";
                if (!resp.isSuccessful()) {
                    throw new IOException(extractDetail(raw, resp.code()));
                }
                return parseJob(new JSONObject(raw));
            }
        } catch (IOException ioe) {
            throw ioe;
        } catch (Exception e) {
            throw new IOException("Train error: " + e.getMessage(), e);
        }
    }

    public TrainingJobInfo getLatestJob(String voiceId) {
        try {
            String token = ensureToken();
            Request req = new Request.Builder()
                    .url(baseUrl() + "/api/v1/voices/" + voiceId + "/jobs")
                    .addHeader("Authorization", "Bearer " + token)
                    .get()
                    .build();
            try (Response resp = http.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    return null;
                }
                JSONArray arr = new JSONArray(resp.body().string());
                if (arr.length() == 0) {
                    return null;
                }
                return parseJob(arr.getJSONObject(0));
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    public File convertVoiceNote(File inputFile, String voiceId, float indexRate, float protect, File outputFile) throws IOException {
        String token = ensureToken();
        MultipartBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("voice_id", voiceId)
                .addFormDataPart("output_format", "ogg")
                .addFormDataPart("index_rate", String.valueOf(indexRate))
                .addFormDataPart("protect", String.valueOf(protect))
                .addFormDataPart("file", inputFile.getName(), RequestBody.create(inputFile, AUDIO_TYPE))
                .build();
        Request req = new Request.Builder()
                .url(baseUrl() + "/api/v1/convert")
                .addHeader("Authorization", "Bearer " + token)
                .post(body)
                .build();
        try (Response resp = http.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) {
                String raw = resp.body() != null ? resp.body().string() : "";
                throw new IOException(extractDetail(raw, resp.code()));
            }
            if (outputFile.getParentFile() != null) {
                outputFile.getParentFile().mkdirs();
            }
            try (java.io.InputStream in = resp.body().byteStream();
                 java.io.FileOutputStream out = new java.io.FileOutputStream(outputFile)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            return outputFile;
        }
    }

    public void deleteVoice(String voiceId) throws IOException {
        String token = ensureToken();
        Request req = new Request.Builder()
                .url(baseUrl() + "/api/v1/voices/" + voiceId)
                .addHeader("Authorization", "Bearer " + token)
                .delete()
                .build();
        try (Response resp = http.newCall(req).execute()) {
            if (!resp.isSuccessful() && resp.code() != 204) {
                throw new IOException("Delete failed (" + resp.code() + ")");
            }
        }
    }

    private VoiceItem parseVoice(JSONObject o) throws Exception {
        return new VoiceItem(
                o.getString("id"),
                o.getString("name"),
                o.optString("description"),
                o.optString("status", "draft"),
                o.optString("engine", "dsp"),
                (float) o.optDouble("pitch_shift", 0.0),
                (float) o.optDouble("sample_duration_sec", 0.0),
                o.isNull("sample_snr_db") ? null : (float) o.optDouble("sample_snr_db"),
                o.optBoolean("has_zeroshot_profile", false),
                o.optBoolean("has_rvc_model", false),
                false,
                o.isNull("error_message") ? null : o.optString("error_message")
        );
    }

    private TrainingJobInfo parseJob(JSONObject o) throws Exception {
        return new TrainingJobInfo(
                o.getString("id"),
                o.getString("voice_id"),
                o.getString("stage"),
                (float) o.optDouble("progress_pct", 0.0),
                o.optInt("epochs_total", 350),
                o.optInt("epochs_done", 0),
                o.optString("f0_method", "rmvpe"),
                o.optString("quality_tier", "best"),
                o.isNull("error_message") ? null : o.optString("error_message")
        );
    }

    private String extractDetail(String raw, int code) {
        try {
            return new JSONObject(raw).optString("detail", "Request failed (" + code + ")");
        } catch (Exception ignored) {
            return "Request failed (" + code + "): " + raw;
        }
    }
}
