package app.watchlater.morphe.extension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.junit.Test;

import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgeEntry;
import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgesResponse;

public class WatchLaterBadgeCacheTest {

    @Test
    public void normalizeTitleCollapsesWhitespaceAndLowercases() {
        assertEquals("", WatchLaterBadgeCache.normalizeTitle(null));
        assertEquals("", WatchLaterBadgeCache.normalizeTitle("   "));
        assertEquals("hello world 123", WatchLaterBadgeCache.normalizeTitle("  Hello   WORLD\n\t123  "));
    }

    @Test
    public void parsesBadgesAndSupportsByIdByTitleAndLiveUpdates() throws JSONException {
        String json = """
                {
                  "queue_revision": 12,
                  "max_skips": 5,
                  "items": [
                    {
                      "video_id": "vid00000001",
                      "title": "  How Databases   Work  ",
                      "skip_count": 2,
                      "skips_left": 3
                    },
                    {
                      "video_id": "vid00000002",
                      "title": "Short Documentary",
                      "skip_count": 5,
                      "skips_left": 0
                    }
                  ]
                }
                """;

        WatchLaterBadgeCache cache = new WatchLaterBadgeCache();
        assertFalse(cache.hasLoaded());
        assertTrue(cache.isStale(60_000L));

        BadgesResponse parsed = WatchLaterBadgeCache.parseBadgesResponse(json);
        assertEquals(12, parsed.queueRevision);
        assertEquals(5, parsed.maxSkips);
        assertEquals(2, parsed.items.size());

        cache.applyBadgesResponse(parsed);
        assertTrue(cache.hasLoaded());
        assertFalse(cache.isStale(60_000L));

        BadgeEntry e1 = cache.getByVideoId("vid00000001");
        assertNotNull(e1);
        assertEquals(3, e1.skipsLeft);

        BadgeEntry byTitle = cache.getByTitle("how databases work");
        assertNotNull(byTitle);
        assertEquals("vid00000001", byTitle.videoId);
        assertEquals(3, byTitle.skipsLeft);

        // Single-char or empty strings must not match
        assertNull(cache.getByTitle("a"));
        assertNull(cache.getByTitle(""));

        // Upsert after skip updates both videoId and title lookups
        cache.upsertSkipState("vid00000001", null, 3, 2);
        assertEquals(2, cache.getByVideoId("vid00000001").skipsLeft);
        assertEquals(2, cache.getByTitle("HOW DATABASES WORK").skipsLeft);

        // Removing on overflow/delete clears both lookups
        cache.removeVideo("vid00000002");
        assertNull(cache.getByVideoId("vid00000002"));
        assertNull(cache.getByTitle("Short Documentary"));
    }
}
