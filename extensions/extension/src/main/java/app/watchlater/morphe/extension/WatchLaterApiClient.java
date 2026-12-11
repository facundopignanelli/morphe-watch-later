package app.watchlater.morphe.extension;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgesResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.ActionResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.StateResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.VideoLookupResponse;

/**
 * HTTP client for the Switchyard Watch Later triage API.
 */
public final class WatchLaterApiClient {

    public static final String CLIENT_NAME = "android-morphe";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    public static final class ApiException extends IOException {
        private final int statusCode;

        public ApiException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public int getStatusCode() {
            return statusCode;
        }

        public boolean isAuthError() {
            return statusCode == HttpURLConnection.HTTP_UNAUTHORIZED
                    || statusCode == HttpURLConnection.HTTP_FORBIDDEN;
        }
    }

    private WatchLaterApiClient() {
    }

    public static StateResponse fetchState(String serverUrl, String token)
            throws IOException, JSONException {
        String body = request("GET", serverUrl, "/api/watch-later/state", token, null);
        return WatchLaterTriageState.parseStateResponse(body);
    }

    public static BadgesResponse fetchBadges(String serverUrl, String token)
            throws IOException, JSONException {
        String body = request("GET", serverUrl, "/api/watch-later/badges", token, null);
        return WatchLaterBadgeCache.parseBadgesResponse(body);
    }

    public static VideoLookupResponse lookupVideo(String serverUrl, String token, String videoId)
            throws IOException, JSONException {
        String path = "/api/watch-later/videos/" + encodeSegment(videoId);
        String body = request("GET", serverUrl, path, token, null);
        return WatchLaterTriageState.parseVideoLookupResponse(body);
    }

    public static ActionResponse skip(
            String serverUrl,
            String token,
            String videoId,
            String idempotencyKey
    ) throws IOException, JSONException {
        JSONObject payload = baseActionPayload(idempotencyKey);
        String path = "/api/watch-later/videos/" + encodeSegment(videoId) + "/skip";
        return WatchLaterTriageState.parseActionResponse(request("POST", serverUrl, path, token, payload));
    }

    public static ActionResponse delete(
            String serverUrl,
            String token,
            String videoId,
            String idempotencyKey
    ) throws IOException, JSONException {
        JSONObject payload = baseActionPayload(idempotencyKey);
        String path = "/api/watch-later/videos/" + encodeSegment(videoId) + "/delete";
        return WatchLaterTriageState.parseActionResponse(request("POST", serverUrl, path, token, payload));
    }

    public static ActionResponse saveAudio(
            String serverUrl,
            String token,
            String videoId,
            String idempotencyKey
    ) throws IOException, JSONException {
        JSONObject payload = baseActionPayload(idempotencyKey);
        String path = "/api/watch-later/videos/" + encodeSegment(videoId) + "/save-audio";
        return WatchLaterTriageState.parseActionResponse(request("POST", serverUrl, path, token, payload));
    }

    public static ActionResponse complete(
            String serverUrl,
            String token,
            String videoId,
            boolean removeFromWl,
            String idempotencyKey
    ) throws IOException, JSONException {
        JSONObject payload = baseActionPayload(idempotencyKey);
        payload.put("remove_from_wl", removeFromWl);
        String path = "/api/watch-later/videos/" + encodeSegment(videoId) + "/complete";
        return WatchLaterTriageState.parseActionResponse(request("POST", serverUrl, path, token, payload));
    }

    public static StateResponse reshuffle(String serverUrl, String token)
            throws IOException, JSONException {
        String body = request("POST", serverUrl, "/api/watch-later/reshuffle", token, new JSONObject());
        return WatchLaterTriageState.parseStateResponse(body);
    }

    public static void syncNow(String serverUrl, String token) throws IOException {
        request("POST", serverUrl, "/api/watch-later/sync", token, new JSONObject());
    }

    private static JSONObject baseActionPayload(String idempotencyKey) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("client", CLIENT_NAME);
        payload.put("idempotency_key", idempotencyKey);
        return payload;
    }

    private static String encodeSegment(String raw) {
        try {
            return URLEncoder.encode(raw, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException ex) {
            throw new IllegalStateException("UTF-8 encoding unavailable", ex);
        }
    }

    private static String request(
            String method,
            String serverUrl,
            String path,
            String token,
            @Nullable JSONObject payload
    ) throws IOException {
        String baseUrl = WatchLaterTriageState.normalizeServerUrl(serverUrl);
        URL url = new URL(baseUrl + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token.trim());
            }

            if (payload != null) {
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(bytes);
                }
            }

            int status = conn.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? conn.getInputStream()
                    : conn.getErrorStream();
            String responseText = readAll(stream);
            if (status < 200 || status >= 300) {
                throw new ApiException(status, extractErrorMessage(status, responseText));
            }
            return responseText;
        } finally {
            conn.disconnect();
        }
    }

    private static String readAll(@Nullable InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(line);
            }
        }
        return sb.toString();
    }

    private static String extractErrorMessage(int statusCode, String body) {
        if (body != null && !body.trim().isEmpty()) {
            try {
                JSONObject obj = new JSONObject(body);
                for (String key : new String[]{"detail", "error", "message"}) {
                    if (obj.has(key) && !obj.isNull(key)) {
                        String val = obj.optString(key, "").trim();
                        if (!val.isEmpty()) {
                            return val;
                        }
                    }
                }
            } catch (JSONException ignored) {
                // Fall back to HTTP status text below.
            }
            if (body.length() <= 140) {
                return body.trim();
            }
        }
        return "HTTP " + statusCode;
    }
}
