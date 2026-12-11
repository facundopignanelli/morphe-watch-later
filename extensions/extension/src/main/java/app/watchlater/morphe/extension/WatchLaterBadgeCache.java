package app.watchlater.morphe.extension;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java thread-safe cache of Watch Later skip-count badges keyed by video ID and normalized title.
 */
public final class WatchLaterBadgeCache {

    public static final class BadgeEntry {
        public final String videoId;
        public final String title;
        public final int skipCount;
        public final int skipsLeft;

        public BadgeEntry(String videoId, String title, int skipCount, int skipsLeft) {
            this.videoId = videoId;
            this.title = title;
            this.skipCount = skipCount;
            this.skipsLeft = skipsLeft;
        }
    }

    public static final class BadgesResponse {
        public final int queueRevision;
        public final int maxSkips;
        public final List<BadgeEntry> items;

        public BadgesResponse(int queueRevision, int maxSkips, List<BadgeEntry> items) {
            this.queueRevision = queueRevision;
            this.maxSkips = maxSkips;
            this.items = Collections.unmodifiableList(items);
        }
    }

    private final ConcurrentHashMap<String, BadgeEntry> byVideoId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, BadgeEntry> byTitle = new ConcurrentHashMap<>();
    private volatile int queueRevision;
    private volatile int maxSkips = WatchLaterTriageState.DEFAULT_MAX_SKIPS;
    private volatile long lastLoadedMs;
    private volatile boolean loaded;

    public boolean hasLoaded() {
        return loaded;
    }

    public int getQueueRevision() {
        return queueRevision;
    }

    public int getMaxSkips() {
        return maxSkips;
    }

    public boolean isStale(long maxAgeMs) {
        if (!loaded) {
            return true;
        }
        return (System.currentTimeMillis() - lastLoadedMs) >= maxAgeMs;
    }

    @Nullable
    public BadgeEntry getByVideoId(@Nullable String videoId) {
        if (videoId == null || videoId.isEmpty()) {
            return null;
        }
        return byVideoId.get(videoId);
    }

    @Nullable
    public BadgeEntry getByTitle(@Nullable String rawTitle) {
        String normalized = normalizeTitle(rawTitle);
        if (normalized.length() < 2) {
            return null;
        }
        return byTitle.get(normalized);
    }

    public synchronized void applyBadgesResponse(BadgesResponse response) {
        this.queueRevision = response.queueRevision;
        this.maxSkips = Math.max(1, response.maxSkips);

        ConcurrentHashMap<String, BadgeEntry> nextById = new ConcurrentHashMap<>();
        ConcurrentHashMap<String, BadgeEntry> nextByTitle = new ConcurrentHashMap<>();
        for (BadgeEntry entry : response.items) {
            nextById.put(entry.videoId, entry);
            String normalized = normalizeTitle(entry.title);
            if (!normalized.isEmpty()) {
                nextByTitle.putIfAbsent(normalized, entry);
            }
        }

        byVideoId.clear();
        byVideoId.putAll(nextById);
        byTitle.clear();
        byTitle.putAll(nextByTitle);

        this.lastLoadedMs = System.currentTimeMillis();
        this.loaded = true;
    }

    public synchronized void upsertSkipState(
            @Nullable String videoId,
            @Nullable String title,
            int skipCount,
            int skipsLeft
    ) {
        if (videoId == null || videoId.isEmpty()) {
            return;
        }
        BadgeEntry existing = byVideoId.get(videoId);
        String resolvedTitle = (title != null && !title.isEmpty())
                ? title
                : (existing != null ? existing.title : "");
        BadgeEntry updated = new BadgeEntry(
                videoId,
                resolvedTitle,
                Math.max(0, skipCount),
                Math.max(0, skipsLeft)
        );
        byVideoId.put(videoId, updated);
        String normalized = normalizeTitle(resolvedTitle);
        if (!normalized.isEmpty()) {
            byTitle.put(normalized, updated);
        }
        if (existing != null && !existing.title.isEmpty()) {
            String prevNormalized = normalizeTitle(existing.title);
            if (!prevNormalized.isEmpty() && !prevNormalized.equals(normalized)) {
                byTitle.remove(prevNormalized, existing);
            }
        }
    }

    public synchronized void removeVideo(@Nullable String videoId) {
        if (videoId == null || videoId.isEmpty()) {
            return;
        }
        BadgeEntry removed = byVideoId.remove(videoId);
        if (removed != null) {
            String normalized = normalizeTitle(removed.title);
            if (!normalized.isEmpty()) {
                byTitle.remove(normalized, removed);
            }
        }
    }

    public static String normalizeTitle(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        boolean prevSpace = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!prevSpace) {
                    sb.append(' ');
                    prevSpace = true;
                }
            } else {
                sb.append(ch);
                prevSpace = false;
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    public static BadgesResponse parseBadgesResponse(String jsonBody) throws JSONException {
        JSONObject root = new JSONObject(jsonBody);
        int revision = root.optInt("queue_revision", 0);
        int maxSkips = Math.max(1, root.optInt("max_skips", WatchLaterTriageState.DEFAULT_MAX_SKIPS));
        JSONArray itemsArray = root.optJSONArray("items");
        List<BadgeEntry> items = new ArrayList<>();
        if (itemsArray != null) {
            for (int i = 0; i < itemsArray.length(); i++) {
                JSONObject itemObj = itemsArray.optJSONObject(i);
                if (itemObj == null) {
                    continue;
                }
                String videoId = optNonNullString(itemObj, "video_id", "");
                if (videoId.isEmpty()) {
                    continue;
                }
                String title = optNonNullString(itemObj, "title", "");
                int skipCount = Math.max(0, itemObj.optInt("skip_count", 0));
                int skipsLeft = Math.max(0, itemObj.optInt("skips_left", Math.max(0, maxSkips - skipCount)));
                items.add(new BadgeEntry(videoId, title, skipCount, skipsLeft));
            }
        }
        return new BadgesResponse(revision, maxSkips, items);
    }

    private static String optNonNullString(JSONObject obj, String key, String fallback) {
        if (!obj.has(key) || obj.isNull(key)) {
            return fallback;
        }
        String value = obj.optString(key, fallback);
        return value != null ? value : fallback;
    }
}
