package app.watchlater.morphe.extension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.junit.Test;

import app.watchlater.morphe.extension.WatchLaterTriageState.ActionResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.StateResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.VideoLookupResponse;

public class WatchLaterTriageStateTest {

    @Test
    public void normalizeServerUrlHandlesDefaultsAndSlashes() {
        assertEquals("https://chaozz.ar", WatchLaterTriageState.normalizeServerUrl(""));
        assertEquals("https://chaozz.ar", WatchLaterTriageState.normalizeServerUrl(null));
        assertEquals("https://chaozz.ar", WatchLaterTriageState.normalizeServerUrl("https://chaozz.ar///"));
        assertEquals("https://example.com", WatchLaterTriageState.normalizeServerUrl("example.com/"));
        assertEquals("http://localhost:8080", WatchLaterTriageState.normalizeServerUrl("http://localhost:8080/"));
    }

    @Test
    public void parsesStateAndControlsVisibilityTransitions() throws JSONException {
        String stateJson = """
                {
                  "current": {
                    "video_id": "abc12345678",
                    "title": "Test Video",
                    "channel": "Channel One",
                    "duration_seconds": 320,
                    "skip_count": 2,
                    "skips_left": 3,
                    "max_skips": 5,
                    "status": "queued"
                  },
                  "queue_remaining": 42,
                  "overflow_count": 1,
                  "queue_revision": 7,
                  "auth_ok": true,
                  "auth_error": null,
                  "settings": {
                    "max_skips": 5,
                    "overflow_playlist_title": "Skipped / Limbo",
                    "on_complete_mode": "prompt_countdown",
                    "complete_countdown_seconds": 6
                  }
                }
                """;

        WatchLaterTriageState triage = new WatchLaterTriageState();
        assertFalse(triage.isTriageControlsVisible());

        StateResponse parsed = WatchLaterTriageState.parseStateResponse(stateJson);
        assertNotNull(parsed.current);
        assertEquals("abc12345678", parsed.current.videoId);
        assertEquals(3, parsed.current.skipsLeft);
        assertEquals("", parsed.authError);
        assertEquals(6, parsed.completeCountdownSeconds);

        triage.applyStateResponse(parsed, true);
        assertTrue(triage.isTriageActive());
        assertTrue(triage.isTriageControlsVisible());
        assertEquals("abc12345678", triage.getCurrentVideoId());
        assertEquals(3, triage.getSkipsLeft());
        assertEquals("\u00BB3", triage.formatSkipOverlayText());

        triage.setBusy(true);
        assertEquals("...", triage.formatSkipOverlayText());
        triage.setBusy(false);

        VideoLookupResponse outsideLookup = WatchLaterTriageState.parseVideoLookupResponse("""
                {
                  "found": false,
                  "in_queue": false,
                  "item": null,
                  "queue_remaining": 42,
                  "queue_revision": 7,
                  "settings": {}
                }
                """);
        triage.applyVideoLookup("not_in_wl01", outsideLookup);
        assertFalse(triage.isTriageActive());
        assertFalse(triage.isTriageControlsVisible());
    }

    @Test
    public void parsesSkipOverflowDeleteAndKeepCompleteResponses() throws JSONException {
        WatchLaterTriageState triage = new WatchLaterTriageState();

        ActionResponse overflowSkip = WatchLaterTriageState.parseActionResponse("""
                {
                  "outcome": "overflowed",
                  "video_id": "vid1",
                  "skip_count": 6,
                  "skips_left": 0,
                  "overflowed": true,
                  "overflow_playlist_name": "Skipped / Limbo",
                  "next": {
                    "video_id": "vid2",
                    "title": "Next Video",
                    "channel": "Ch2",
                    "duration_seconds": 120,
                    "skip_count": 0,
                    "skips_left": 5,
                    "max_skips": 5,
                    "status": "queued"
                  },
                  "queue_remaining": 41,
                  "queue_revision": 8,
                  "idempotent_replay": false
                }
                """);
        assertTrue(overflowSkip.overflowed);
        assertEquals("Skipped / Limbo", overflowSkip.overflowPlaylistName);
        triage.applyActionResponse(overflowSkip);
        assertTrue(triage.isTriageControlsVisible());
        assertEquals("vid2", triage.getCurrentVideoId());
        assertEquals("\u00BB5", triage.formatSkipOverlayText());

        ActionResponse keepComplete = WatchLaterTriageState.parseActionResponse("""
                {
                  "outcome": "kept",
                  "video_id": "vid2",
                  "skip_count": 0,
                  "skips_left": 5,
                  "overflowed": false,
                  "overflow_playlist_name": "Skipped / Limbo",
                  "next": null,
                  "queue_remaining": 41,
                  "queue_revision": 8,
                  "idempotent_replay": false
                }
                """);
        triage.applyActionResponse(keepComplete);
        assertEquals("vid2", triage.getCurrentVideoId());
        assertEquals("\u00BB5", triage.formatSkipOverlayText());

        ActionResponse emptyDelete = WatchLaterTriageState.parseActionResponse("""
                {
                  "outcome": "deleted",
                  "video_id": "vid2",
                  "skip_count": 0,
                  "skips_left": 5,
                  "overflowed": false,
                  "overflow_playlist_name": "Skipped / Limbo",
                  "next": null,
                  "queue_remaining": 0,
                  "queue_revision": 9,
                  "idempotent_replay": false
                }
                """);
        assertNull(emptyDelete.next);
        triage.applyActionResponse(emptyDelete);
        assertFalse(triage.isTriageActive());
        assertFalse(triage.isTriageControlsVisible());
        assertNull(triage.getCurrentVideoId());
    }

    @Test
    public void activateOnVideoEnablesControlsImmediatelyForWlPlayback() {
        WatchLaterTriageState triage = new WatchLaterTriageState();
        assertFalse(triage.isTriageControlsVisible());

        triage.activateOnVideo("wlVideo0001", "WL Item", 2, 5);
        assertTrue(triage.isTriageActive());
        assertTrue(triage.isTriageControlsVisible());
        assertEquals("wlVideo0001", triage.getCurrentVideoId());
        assertEquals("WL Item", triage.getCurrentTitle());
        assertEquals(2, triage.getSkipsLeft());
        assertEquals("\u00BB2", triage.formatSkipOverlayText());
    }

    @Test
    public void suppressesFullscreenPlaylistPanelOnlyWithinTransitionWindow() {
        long until = 10_000L;
        assertTrue(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                "engagement-panel-playlist", until, 8_000L, true));
        assertTrue(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                "engagement-panel-playlist", until, 10_000L, true));

        // Expired window, non-fullscreen, or other panels must not be suppressed.
        assertFalse(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                "engagement-panel-playlist", until, 10_001L, true));
        assertFalse(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                "engagement-panel-playlist", until, 8_000L, false));
        assertFalse(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                "comment-section", until, 8_000L, true));
        assertFalse(WatchLaterTriageController.shouldSuppressPanelWithinWindow(
                null, until, 8_000L, true));
    }

    @Test
    public void cancelsPlaylistAutoplayOnlyDuringActiveNonRepeatingTriage() {
        assertTrue(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTOPLAY", true, true, false));
        assertTrue(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTONAV", true, true, false));

        // Must not interfere with repeat-one, manual NEXT, disabled triage, or normal browsing.
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTOPLAY", true, true, true));
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTONAV", true, true, true));
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "NEXT", true, true, false));
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTOPLAY", false, true, false));
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                "AUTOPLAY", true, false, false));
        assertFalse(WatchLaterTriageController.shouldSkipPlaylistAutoplayName(
                null, true, true, false));
    }

    @Test
    public void completionDismissalOnlyAppliesWhenGenerationMatches() {
        assertTrue(WatchLaterTriageController.shouldDismissForGeneration(4L, 4L));
        assertFalse(WatchLaterTriageController.shouldDismissForGeneration(4L, 5L));
        assertFalse(WatchLaterTriageController.shouldDismissForGeneration(5L, 4L));
    }
}
