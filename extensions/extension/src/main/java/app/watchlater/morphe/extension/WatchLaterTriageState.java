package app.watchlater.morphe.extension;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-Java thread-safe Watch Later triage queue state and JSON response parser.
 */
public final class WatchLaterTriageState {

    public static final String DEFAULT_SERVER_URL = "https://chaozz.ar";
    public static final int DEFAULT_MAX_SKIPS = 5;
    public static final int DEFAULT_COUNTDOWN_SECONDS = 5;
    public static final String COMPLETE_MODE_COUNTDOWN = "prompt_countdown";
    public static final String COMPLETE_MODE_AUTO_REMOVE = "auto_remove";
    public static final String COMPLETE_MODE_MANUAL = "prompt_manual";

    public static final class VideoItem {
        public final String videoId;
        public final String title;
        public final String channel;
        public final int durationSeconds;
        public final int skipCount;
        public final int skipsLeft;
        public final int maxSkips;
        public final String status;

        public VideoItem(
                String videoId,
                String title,
                String channel,
                int durationSeconds,
                int skipCount,
                int skipsLeft,
                int maxSkips,
                String status
        ) {
            this.videoId = videoId;
            this.title = title;
            this.channel = channel;
            this.durationSeconds = durationSeconds;
            this.skipCount = skipCount;
            this.skipsLeft = skipsLeft;
            this.maxSkips = maxSkips;
            this.status = status;
        }
    }

    public static final class StateResponse {
        @Nullable
        public final VideoItem current;
        public final int queueRemaining;
        public final int overflowCount;
        public final int queueRevision;
        public final boolean authOk;
        public final String authError;
        public final int maxSkips;
        public final String overflowPlaylistTitle;
        public final String onCompleteMode;
        public final int completeCountdownSeconds;

        public StateResponse(
                @Nullable VideoItem current,
                int queueRemaining,
                int overflowCount,
                int queueRevision,
                boolean authOk,
                String authError,
                int maxSkips,
                String overflowPlaylistTitle,
                String onCompleteMode,
                int completeCountdownSeconds
        ) {
            this.current = current;
            this.queueRemaining = queueRemaining;
            this.overflowCount = overflowCount;
            this.queueRevision = queueRevision;
            this.authOk = authOk;
            this.authError = authError;
            this.maxSkips = maxSkips;
            this.overflowPlaylistTitle = overflowPlaylistTitle;
            this.onCompleteMode = onCompleteMode;
            this.completeCountdownSeconds = completeCountdownSeconds;
        }
    }

    public static final class VideoLookupResponse {
        public final boolean found;
        public final boolean inQueue;
        @Nullable
        public final VideoItem item;
        public final int queueRemaining;
        public final int queueRevision;
        public final String overflowPlaylistTitle;
        public final String onCompleteMode;
        public final int completeCountdownSeconds;

        public VideoLookupResponse(
                boolean found,
                boolean inQueue,
                @Nullable VideoItem item,
                int queueRemaining,
                int queueRevision,
                String overflowPlaylistTitle,
                String onCompleteMode,
                int completeCountdownSeconds
        ) {
            this.found = found;
            this.inQueue = inQueue;
            this.item = item;
            this.queueRemaining = queueRemaining;
            this.queueRevision = queueRevision;
            this.overflowPlaylistTitle = overflowPlaylistTitle;
            this.onCompleteMode = onCompleteMode;
            this.completeCountdownSeconds = completeCountdownSeconds;
        }
    }

    public static final class ActionResponse {
        public final String outcome;
        public final String videoId;
        public final int skipCount;
        public final int skipsLeft;
        public final boolean overflowed;
        public final String overflowPlaylistName;
        @Nullable
        public final VideoItem next;
        public final int queueRemaining;
        public final int queueRevision;
        public final boolean idempotentReplay;

        public ActionResponse(
                String outcome,
                String videoId,
                int skipCount,
                int skipsLeft,
                boolean overflowed,
                String overflowPlaylistName,
                @Nullable VideoItem next,
                int queueRemaining,
                int queueRevision,
                boolean idempotentReplay
        ) {
            this.outcome = outcome;
            this.videoId = videoId;
            this.skipCount = skipCount;
            this.skipsLeft = skipsLeft;
            this.overflowed = overflowed;
            this.overflowPlaylistName = overflowPlaylistName;
            this.next = next;
            this.queueRemaining = queueRemaining;
            this.queueRevision = queueRevision;
            this.idempotentReplay = idempotentReplay;
        }
    }

    private boolean triageActive;
    private boolean inQueue;
    @Nullable
    private String currentVideoId;
    private String currentTitle = "";
    private int skipsLeft = DEFAULT_MAX_SKIPS;
    private int maxSkips = DEFAULT_MAX_SKIPS;
    private int queueRemaining;
    private String overflowPlaylistTitle = "Skipped / Limbo";
    private String onCompleteMode = COMPLETE_MODE_COUNTDOWN;
    private int completeCountdownSeconds = DEFAULT_COUNTDOWN_SECONDS;
    private boolean busy;

    public synchronized boolean isTriageActive() {
        return triageActive;
    }

    public synchronized boolean isTriageControlsVisible() {
        return triageActive
                && inQueue
                && currentVideoId != null
                && !currentVideoId.isEmpty();
    }

    @Nullable
    public synchronized String getCurrentVideoId() {
        return currentVideoId;
    }

    public synchronized String getCurrentTitle() {
        return currentTitle;
    }

    public synchronized int getSkipsLeft() {
        return skipsLeft;
    }

    public synchronized int getQueueRemaining() {
        return queueRemaining;
    }

    public synchronized String getOverflowPlaylistTitle() {
        return overflowPlaylistTitle;
    }

    public synchronized String getOnCompleteMode() {
        return onCompleteMode;
    }

    public synchronized int getCompleteCountdownSeconds() {
        return completeCountdownSeconds;
    }

    public synchronized boolean isBusy() {
        return busy;
    }

    public synchronized void setBusy(boolean busy) {
        this.busy = busy;
    }

    public synchronized String formatSkipOverlayText() {
        if (busy) {
            return "...";
        }
        return "\u00BB" + Math.max(0, skipsLeft);
    }

    public synchronized void applyStateResponse(StateResponse state, boolean activateTriage) {
        this.queueRemaining = Math.max(0, state.queueRemaining);
        this.maxSkips = Math.max(1, state.maxSkips);
        if (!state.overflowPlaylistTitle.isEmpty()) {
            this.overflowPlaylistTitle = state.overflowPlaylistTitle;
        }
        if (!state.onCompleteMode.isEmpty()) {
            this.onCompleteMode = state.onCompleteMode;
        }
        if (state.completeCountdownSeconds > 0) {
            this.completeCountdownSeconds = state.completeCountdownSeconds;
        }

        if (state.current != null && !state.current.videoId.isEmpty()) {
            this.triageActive = activateTriage || this.triageActive;
            this.inQueue = true;
            this.currentVideoId = state.current.videoId;
            this.currentTitle = state.current.title;
            this.skipsLeft = Math.max(0, state.current.skipsLeft);
        } else {
            this.triageActive = false;
            this.inQueue = false;
            this.currentVideoId = null;
            this.currentTitle = "";
            this.skipsLeft = this.maxSkips;
        }
    }

    public synchronized void applyVideoLookup(String videoId, VideoLookupResponse lookup) {
        this.queueRemaining = Math.max(0, lookup.queueRemaining);
        if (!lookup.overflowPlaylistTitle.isEmpty()) {
            this.overflowPlaylistTitle = lookup.overflowPlaylistTitle;
        }
        if (!lookup.onCompleteMode.isEmpty()) {
            this.onCompleteMode = lookup.onCompleteMode;
        }
        if (lookup.completeCountdownSeconds > 0) {
            this.completeCountdownSeconds = lookup.completeCountdownSeconds;
        }

        if (lookup.found && lookup.inQueue && lookup.item != null) {
            this.inQueue = true;
            this.currentVideoId = lookup.item.videoId;
            this.currentTitle = lookup.item.title;
            this.skipsLeft = Math.max(0, lookup.item.skipsLeft);
            this.maxSkips = Math.max(1, lookup.item.maxSkips);
        } else {
            this.triageActive = false;
            this.inQueue = false;
            this.currentVideoId = videoId;
            this.currentTitle = "";
            this.skipsLeft = this.maxSkips;
        }
    }

    public synchronized void applyActionResponse(ActionResponse action) {
        this.queueRemaining = Math.max(0, action.queueRemaining);
        if (!action.overflowPlaylistName.isEmpty()) {
            this.overflowPlaylistTitle = action.overflowPlaylistName;
        }

        if (action.next != null && !action.next.videoId.isEmpty()) {
            this.triageActive = true;
            this.inQueue = true;
            this.currentVideoId = action.next.videoId;
            this.currentTitle = action.next.title;
            this.skipsLeft = Math.max(0, action.next.skipsLeft);
            this.maxSkips = Math.max(1, action.next.maxSkips);
        } else if ("kept".equals(action.outcome)) {
            this.inQueue = true;
            this.skipsLeft = Math.max(0, action.skipsLeft);
        } else {
            this.triageActive = false;
            this.inQueue = false;
            this.currentVideoId = null;
            this.currentTitle = "";
            this.skipsLeft = this.maxSkips;
        }
    }

    public synchronized void activateOnVideo(
            String videoId,
            @Nullable String title,
            int skipsLeft,
            int maxSkips
    ) {
        this.triageActive = true;
        this.inQueue = true;
        this.currentVideoId = videoId;
        if (title != null) {
            this.currentTitle = title;
        }
        this.maxSkips = Math.max(1, maxSkips);
        this.skipsLeft = Math.max(0, skipsLeft);
    }

    public synchronized void exitTriage() {
        this.triageActive = false;
        this.inQueue = false;
        this.currentVideoId = null;
        this.currentTitle = "";
        this.busy = false;
    }

    public static String normalizeServerUrl(@Nullable String rawUrl) {
        String trimmed = rawUrl == null ? "" : rawUrl.trim();
        if (trimmed.isEmpty()) {
            return DEFAULT_SERVER_URL;
        }
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            trimmed = "https://" + trimmed;
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.isEmpty() ? DEFAULT_SERVER_URL : trimmed;
    }

    @Nullable
    public static VideoItem parseVideoItem(@Nullable JSONObject obj) {
        if (obj == null) {
            return null;
        }
        String videoId = optNonNullString(obj, "video_id", "");
        if (videoId.isEmpty()) {
            return null;
        }
        int maxSkips = obj.optInt("max_skips", DEFAULT_MAX_SKIPS);
        return new VideoItem(
                videoId,
                optNonNullString(obj, "title", ""),
                optNonNullString(obj, "channel", ""),
                obj.optInt("duration_seconds", 0),
                obj.optInt("skip_count", 0),
                obj.optInt("skips_left", maxSkips),
                maxSkips,
                optNonNullString(obj, "status", "queued")
        );
    }

    public static StateResponse parseStateResponse(String jsonBody) throws JSONException {
        JSONObject root = new JSONObject(jsonBody);
        JSONObject currentObj = root.isNull("current") ? null : root.optJSONObject("current");
        JSONObject settingsObj = root.isNull("settings") ? null : root.optJSONObject("settings");

        int maxSkips = settingsObj != null ? settingsObj.optInt("max_skips", DEFAULT_MAX_SKIPS) : DEFAULT_MAX_SKIPS;
        String overflowTitle = settingsObj != null
                ? optNonNullString(settingsObj, "overflow_playlist_title", "Skipped / Limbo")
                : "Skipped / Limbo";
        String completeMode = settingsObj != null
                ? optNonNullString(settingsObj, "on_complete_mode", COMPLETE_MODE_COUNTDOWN)
                : COMPLETE_MODE_COUNTDOWN;
        int countdownSec = settingsObj != null
                ? settingsObj.optInt("complete_countdown_seconds", DEFAULT_COUNTDOWN_SECONDS)
                : DEFAULT_COUNTDOWN_SECONDS;

        return new StateResponse(
                parseVideoItem(currentObj),
                root.optInt("queue_remaining", 0),
                root.optInt("overflow_count", 0),
                root.optInt("queue_revision", 0),
                root.optBoolean("auth_ok", true),
                optNonNullString(root, "auth_error", ""),
                maxSkips,
                overflowTitle,
                completeMode,
                countdownSec
        );
    }

    public static VideoLookupResponse parseVideoLookupResponse(String jsonBody) throws JSONException {
        JSONObject root = new JSONObject(jsonBody);
        JSONObject itemObj = root.isNull("item") ? null : root.optJSONObject("item");
        JSONObject settingsObj = root.isNull("settings") ? null : root.optJSONObject("settings");

        String overflowTitle = settingsObj != null
                ? optNonNullString(settingsObj, "overflow_playlist_title", "Skipped / Limbo")
                : "Skipped / Limbo";
        String completeMode = settingsObj != null
                ? optNonNullString(settingsObj, "on_complete_mode", COMPLETE_MODE_COUNTDOWN)
                : COMPLETE_MODE_COUNTDOWN;
        int countdownSec = settingsObj != null
                ? settingsObj.optInt("complete_countdown_seconds", DEFAULT_COUNTDOWN_SECONDS)
                : DEFAULT_COUNTDOWN_SECONDS;

        return new VideoLookupResponse(
                root.optBoolean("found", false),
                root.optBoolean("in_queue", false),
                parseVideoItem(itemObj),
                root.optInt("queue_remaining", 0),
                root.optInt("queue_revision", 0),
                overflowTitle,
                completeMode,
                countdownSec
        );
    }

    public static ActionResponse parseActionResponse(String jsonBody) throws JSONException {
        JSONObject root = new JSONObject(jsonBody);
        JSONObject nextObj = root.isNull("next") ? null : root.optJSONObject("next");
        return new ActionResponse(
                optNonNullString(root, "outcome", ""),
                optNonNullString(root, "video_id", ""),
                root.optInt("skip_count", 0),
                root.optInt("skips_left", DEFAULT_MAX_SKIPS),
                root.optBoolean("overflowed", false),
                optNonNullString(root, "overflow_playlist_name", "Skipped / Limbo"),
                parseVideoItem(nextObj),
                root.optInt("queue_remaining", 0),
                root.optInt("queue_revision", 0),
                root.optBoolean("idempotent_replay", false)
        );
    }

    private static String optNonNullString(JSONObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.isNull(key)) {
            return fallback;
        }
        String value = obj.optString(key, fallback);
        return value != null ? value : fallback;
    }
}
