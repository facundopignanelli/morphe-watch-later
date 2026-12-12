package app.watchlater.morphe.extension;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.CountDownTimer;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.youtube.patches.DisablePlaylistAutoplayPatch;
import app.morphe.extension.youtube.patches.LegacyPlayerControlsPatch;
import app.morphe.extension.youtube.patches.LoadVideoPatch;
import app.morphe.extension.youtube.patches.LoopVideoPatch;
import app.morphe.extension.youtube.patches.VideoInformation;
import app.morphe.extension.youtube.shared.PlayerType;
import app.morphe.extension.youtube.shared.ShortsPlayerState;
import app.morphe.extension.youtube.shared.VideoState;
import app.watchlater.morphe.extension.WatchLaterApiClient.ApiException;
import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgeEntry;
import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgesResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.ActionResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.StateResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.VideoLookupResponse;

/**
 * Coordinates Watch Later triage state, Switchyard API calls, Watch Later playlist/queue
 * detection, skip chips, player overlay button updates, and end-of-video completion prompts.
 */
@SuppressWarnings("unused")
public final class WatchLaterTriageController {

    private static final String WATCH_LATER_PLAYLIST_ID = "WL";
    private static final String WATCH_LATER_BROWSE_ID = "VLWL";
    private static final String FULLSCREEN_PLAYLIST_PANEL_ID = "engagement-panel-playlist";
    private static final long END_OF_VIDEO_TOLERANCE_MS = 5_000L;
    private static final long COMPLETION_DEDUPE_WINDOW_MS = 5_000L;
    private static final long PENDING_NEXT_WINDOW_MS = 8_000L;
    private static final long FULLSCREEN_PANEL_SUPPRESS_WINDOW_MS = 5_000L;
    private static final long BADGE_CACHE_STALE_MS = 30_000L;

    private static final WatchLaterTriageState STATE = new WatchLaterTriageState();
    private static final WatchLaterBadgeCache BADGE_CACHE = new WatchLaterBadgeCache();
    private static final AtomicBoolean ACTION_IN_FLIGHT = new AtomicBoolean(false);
    private static final AtomicBoolean BADGES_FETCH_IN_FLIGHT = new AtomicBoolean(false);
    private static final AtomicLong COMPLETION_DIALOG_GENERATION = new AtomicLong(0L);

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "morphe-wl-triage");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService BADGE_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "morphe-wl-badges");
        t.setDaemon(true);
        return t;
    });

    private static volatile String currentBrowseId = "";
    @Nullable
    private static volatile String lastSeenVideoId;
    @Nullable
    private static volatile String pendingNextVideoId;
    private static volatile long pendingNextUntilMs;
    private static volatile long suppressPlaylistPanelUntilMs;

    @Nullable
    private static String lastCompletionVideoId;
    private static long lastCompletionTimestampMs;

    @Nullable
    private static CustomDialog activeCompletionDialog;
    @Nullable
    private static CountDownTimer activeCompletionTimer;

    private WatchLaterTriageController() {
    }

    public static WatchLaterTriageState getState() {
        return STATE;
    }

    public static WatchLaterBadgeCache getBadgeCache() {
        return BADGE_CACHE;
    }

    public static boolean isTriageControlsVisible() {
        return Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())
                && STATE.isTriageControlsVisible();
    }

    public static boolean isOnWatchLaterBrowsePage() {
        return WATCH_LATER_BROWSE_ID.equals(currentBrowseId);
    }

    public static boolean isPlayingWatchLaterPlaylist() {
        try {
            return WATCH_LATER_PLAYLIST_ID.equals(VideoInformation.getPlaylistId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isWatchLaterContextForQueue() {
        return isPlayingWatchLaterPlaylist() || STATE.isTriageActive();
    }

    public static boolean isLegacyPlayerControlsEnabled() {
        try {
            return LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hooked onto browse fragment ID updates to detect when the Watch Later playlist view (VLWL) opens.
     */
    public static void onBrowseIdChanged(@Nullable String browseId) {
        try {
            String normalized = browseId == null ? "" : browseId.trim();
            if (normalized.equals(currentBrowseId)) {
                if (WATCH_LATER_BROWSE_ID.equals(normalized)) {
                    ensureBadgesLoadedAsync(false);
                }
                return;
            }
            currentBrowseId = normalized;
            if (WATCH_LATER_BROWSE_ID.equals(normalized)
                    && Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
                ensureBadgesLoadedAsync(false);
                WatchLaterChipBadge.refreshVisibleViews();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "onBrowseIdChanged failure", ex);
        }
    }

    /**
     * Pre-warms or refreshes the Watch Later badge cache asynchronously if stale or forced.
     */
    public static void ensureBadgesLoadedAsync(boolean force) {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return;
        }
        String token = getToken();
        if (token.isEmpty()) {
            return;
        }
        if (!force && !BADGE_CACHE.isStale(BADGE_CACHE_STALE_MS)) {
            return;
        }
        if (!BADGES_FETCH_IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }

        String serverUrl = getServerUrl();
        BADGE_EXECUTOR.execute(() -> {
            try {
                BadgesResponse response = WatchLaterApiClient.fetchBadges(serverUrl, token);
                BADGE_CACHE.applyBadgesResponse(response);

                String activeId = STATE.getCurrentVideoId();
                if (activeId != null && STATE.isTriageControlsVisible()) {
                    BadgeEntry currentEntry = BADGE_CACHE.getByVideoId(activeId);
                    if (currentEntry != null) {
                        STATE.activateOnVideo(
                                currentEntry.videoId,
                                currentEntry.title,
                                currentEntry.skipsLeft,
                                BADGE_CACHE.getMaxSkips()
                        );
                    }
                }

                WatchLaterChipBadge.refreshVisibleViews();
                refreshOverlayButtons();
            } catch (Exception ex) {
                Logger.printDebug(() -> "Watch Later badge fetch failed: " + ex.getMessage());
            } finally {
                BADGES_FETCH_IN_FLIGHT.set(false);
            }
        });
    }

    /**
     * Launches shuffled Watch Later triage from Switchyard state.
     */
    public static void launchTriage() {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return;
        }
        String token = getToken();
        if (token.isEmpty()) {
            Utils.runOnMainThread(() -> showSetupDialog(true));
            return;
        }
        if (!ACTION_IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        STATE.setBusy(true);
        refreshOverlayButtons();
        Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_loading")));

        String serverUrl = getServerUrl();
        EXECUTOR.execute(() -> {
            try {
                StateResponse state = WatchLaterApiClient.fetchState(serverUrl, token);
                STATE.applyStateResponse(state, true);
                ensureBadgesLoadedAsync(false);
                if (!state.authOk) {
                    String msg = state.authError.isEmpty()
                            ? str("morphe_wl_triage_toast_cookies_expired")
                            : state.authError;
                    Utils.runOnMainThread(() -> Utils.showSnackbarLong(msg));
                }
                if (state.current != null && !state.current.videoId.isEmpty()) {
                    openWatchLaterVideo(state.current.videoId);
                } else {
                    Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_queue_empty")));
                }
            } catch (Exception ex) {
                handleApiError("launchTriage", ex);
            } finally {
                STATE.setBusy(false);
                ACTION_IN_FLIGHT.set(false);
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
            }
        });
    }

    /**
     * Listener subscribed to {@code AddOnApi.addVideoIdListener}.
     */
    public static void onVideoIdChanged(@Nullable String videoId) {
        try {
            if (videoId == null || videoId.isEmpty() || videoId.equals(lastSeenVideoId)) {
                return;
            }
            lastSeenVideoId = videoId;
            dismissCompletionUi();

            if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
                return;
            }

            boolean inWlPlaylist = isPlayingWatchLaterPlaylist();
            boolean isPendingNext = videoId.equals(pendingNextVideoId)
                    && System.currentTimeMillis() < pendingNextUntilMs;
            if (isPendingNext) {
                pendingNextVideoId = null;
                pendingNextUntilMs = 0L;
            }

            if (inWlPlaylist) {
                activateForWatchLaterVideo(videoId);
                return;
            }

            if (!isPendingNext && !STATE.isTriageActive()) {
                WatchLaterChipBadge.refreshVisibleViews();
                return;
            }

            String token = getToken();
            if (token.isEmpty()) {
                STATE.exitTriage();
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
                return;
            }

            if (videoId.equals(STATE.getCurrentVideoId())) {
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
                return;
            }

            String serverUrl = getServerUrl();
            EXECUTOR.execute(() -> {
                try {
                    VideoLookupResponse lookup = WatchLaterApiClient.lookupVideo(serverUrl, token, videoId);
                    STATE.applyVideoLookup(videoId, lookup);
                    if (lookup.found && lookup.inQueue && lookup.item != null) {
                        BADGE_CACHE.upsertSkipState(
                                lookup.item.videoId,
                                lookup.item.title,
                                lookup.item.skipCount,
                                lookup.item.skipsLeft
                        );
                    }
                } catch (Exception ex) {
                    Logger.printDebug(() -> "Watch Later video lookup failed: " + ex.getMessage());
                    if (!isPlayingWatchLaterPlaylist()) {
                        STATE.exitTriage();
                    }
                } finally {
                    refreshOverlayButtons();
                    WatchLaterChipBadge.refreshVisibleViews();
                }
            });
        } catch (Exception ex) {
            Logger.printException(() -> "onVideoIdChanged failure", ex);
        }
    }

    /**
     * Listener subscribed to {@code AddOnApi.addVideoStateListener}.
     */
    public static void onVideoStateChanged(@Nullable VideoState state) {
        try {
            if (state == null || !Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
                return;
            }

            if ((state == VideoState.NEW || state == VideoState.PLAYING) && isPlayingWatchLaterPlaylist()) {
                String currentVid = lastSeenVideoId;
                if (currentVid != null && !currentVid.isEmpty()
                        && (!STATE.isTriageControlsVisible() || !currentVid.equals(STATE.getCurrentVideoId()))) {
                    activateForWatchLaterVideo(currentVid);
                }
                return;
            }

            if (state == VideoState.ENDED) {
                handleVideoCompleted(true);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "onVideoStateChanged failure", ex);
        }
    }

    private static void handleVideoCompleted(boolean checkEndTolerance) {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return;
        }
        if (!isTriageControlsVisible()) {
            return;
        }
        if (isLoopVideoEnabled() || isSleepTimerEndingVideo() || isShortsOpen() || isRepeatingVideoSafe()) {
            return;
        }

        if (checkEndTolerance) {
            long videoLength = getVideoLengthSafe();
            if (videoLength > 0 && getVideoTimeSafe() + END_OF_VIDEO_TOLERANCE_MS < videoLength) {
                return;
            }
        }

        String finishedVideoId = STATE.getCurrentVideoId();
        if (finishedVideoId == null || finishedVideoId.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        synchronized (WatchLaterTriageController.class) {
            if (finishedVideoId.equals(lastCompletionVideoId)
                    && (now - lastCompletionTimestampMs) < COMPLETION_DEDUPE_WINDOW_MS) {
                return;
            }
            lastCompletionVideoId = finishedVideoId;
            lastCompletionTimestampMs = now;
        }

        String mode = STATE.getOnCompleteMode();
        if (WatchLaterTriageState.COMPLETE_MODE_AUTO_REMOVE.equals(mode)) {
            performCompleteForVideo(finishedVideoId, true);
        } else {
            Utils.runOnMainThread(() -> showCompletionDialog(finishedVideoId));
        }
    }

    private static void activateForWatchLaterVideo(String videoId) {
        String token = getToken();
        if (token.isEmpty()) {
            return;
        }

        BadgeEntry cached = BADGE_CACHE.getByVideoId(videoId);
        int initialSkipsLeft = cached != null ? cached.skipsLeft : BADGE_CACHE.getMaxSkips();
        String initialTitle = cached != null ? cached.title : null;
        STATE.activateOnVideo(videoId, initialTitle, initialSkipsLeft, BADGE_CACHE.getMaxSkips());
        refreshOverlayButtons();
        ensureBadgesLoadedAsync(false);
        WatchLaterChipBadge.refreshVisibleViews();

        String serverUrl = getServerUrl();
        EXECUTOR.execute(() -> {
            try {
                VideoLookupResponse lookup = WatchLaterApiClient.lookupVideo(serverUrl, token, videoId);
                if (!videoId.equals(lastSeenVideoId) && !isPlayingWatchLaterPlaylist()) {
                    return;
                }
                if (lookup.found && lookup.inQueue && lookup.item != null) {
                    STATE.applyVideoLookup(videoId, lookup);
                    BADGE_CACHE.upsertSkipState(
                            lookup.item.videoId,
                            lookup.item.title,
                            lookup.item.skipCount,
                            lookup.item.skipsLeft
                    );
                } else if (isPlayingWatchLaterPlaylist()) {
                    // Video is newly in YouTube WL before Switchyard periodic sync; keep controls active.
                    STATE.activateOnVideo(
                            videoId,
                            null,
                            BADGE_CACHE.getMaxSkips(),
                            BADGE_CACHE.getMaxSkips()
                    );
                } else {
                    STATE.applyVideoLookup(videoId, lookup);
                }
            } catch (Exception ex) {
                Logger.printDebug(() -> "WL video sync lookup failed: " + ex.getMessage());
            } finally {
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
            }
        });
    }

    public static void performSkip() {
        executeVideoAction(ActionType.SKIP, STATE.getCurrentVideoId(), false);
    }

    public static void performDelete() {
        executeVideoAction(ActionType.DELETE, STATE.getCurrentVideoId(), false);
    }

    public static void performSaveAudio() {
        executeVideoAction(ActionType.SAVE_AUDIO, STATE.getCurrentVideoId(), false);
    }

    public static void performComplete(boolean removeFromWl) {
        performCompleteForVideo(STATE.getCurrentVideoId(), removeFromWl);
    }

    public static void performCompleteForVideo(@Nullable String videoId, boolean removeFromWl) {
        executeVideoAction(ActionType.COMPLETE, videoId, removeFromWl);
    }

    public static void performReshuffle() {
        String token = getToken();
        if (token.isEmpty()) {
            Utils.runOnMainThread(() -> showSetupDialog(true));
            return;
        }
        if (!ACTION_IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        STATE.setBusy(true);
        refreshOverlayButtons();
        String serverUrl = getServerUrl();

        EXECUTOR.execute(() -> {
            try {
                StateResponse state = WatchLaterApiClient.reshuffle(serverUrl, token);
                STATE.applyStateResponse(state, true);
                ensureBadgesLoadedAsync(false);
                Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_reshuffled")));
                if (state.current != null && !state.current.videoId.isEmpty()) {
                    openWatchLaterVideo(state.current.videoId);
                } else {
                    Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_queue_empty")));
                }
            } catch (Exception ex) {
                handleApiError("performReshuffle", ex);
            } finally {
                STATE.setBusy(false);
                ACTION_IN_FLIGHT.set(false);
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
            }
        });
    }

    public static void performSyncNow() {
        String token = getToken();
        if (token.isEmpty()) {
            Utils.runOnMainThread(() -> showSetupDialog(false));
            return;
        }
        String serverUrl = getServerUrl();
        EXECUTOR.execute(() -> {
            try {
                WatchLaterApiClient.syncNow(serverUrl, token);
                Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_sync_started")));
                ensureBadgesLoadedAsync(true);
            } catch (Exception ex) {
                handleApiError("performSyncNow", ex);
            }
        });
    }

    public static void exitTriage() {
        dismissCompletionUi();
        STATE.exitTriage();
        refreshOverlayButtons();
        WatchLaterChipBadge.refreshVisibleViews();
        Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_exited")));
    }

    public static void showQuickMenu() {
        Utils.runOnMainThread(() -> {
            try {
                Activity activity = Utils.getActivity();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                boolean active = STATE.isTriageActive();
                String[] items = active
                        ? new String[]{
                        str("morphe_wl_triage_menu_start"),
                        str("morphe_wl_triage_menu_reshuffle"),
                        str("morphe_wl_triage_menu_sync"),
                        str("morphe_wl_triage_menu_configure"),
                        str("morphe_wl_triage_menu_exit")
                }
                        : new String[]{
                        str("morphe_wl_triage_menu_start"),
                        str("morphe_wl_triage_menu_reshuffle"),
                        str("morphe_wl_triage_menu_sync"),
                        str("morphe_wl_triage_menu_configure")
                };

                new AlertDialog.Builder(activity)
                        .setTitle(str("morphe_wl_triage_menu_title"))
                        .setItems(items, (dialog, which) -> {
                            switch (which) {
                                case 0 -> launchTriage();
                                case 1 -> performReshuffle();
                                case 2 -> performSyncNow();
                                case 3 -> showSetupDialog(false);
                                case 4 -> exitTriage();
                                default -> {
                                }
                            }
                        })
                        .show();
            } catch (Exception ex) {
                Logger.printException(() -> "showQuickMenu failure", ex);
            }
        });
    }

    public static void showSetupDialog(boolean launchAfterSave) {
        Utils.runOnMainThread(() -> {
            try {
                Activity activity = Utils.getActivity();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }

                LinearLayout content = new LinearLayout(activity);
                content.setOrientation(LinearLayout.VERTICAL);

                EditText urlInput = CustomDialog.createEditText(activity);
                urlInput.setHint(str("morphe_wl_triage_setup_server_hint"));
                urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
                urlInput.setSingleLine(true);
                urlInput.setText(getServerUrl());

                EditText tokenInput = CustomDialog.createEditText(activity);
                tokenInput.setHint(str("morphe_wl_triage_setup_token_hint"));
                tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                tokenInput.setSingleLine(true);
                tokenInput.setText(getToken());

                LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                inputParams.topMargin = Dim.dp8;

                content.addView(urlInput, inputParams);
                content.addView(tokenInput, inputParams);

                new CustomDialog.Builder(activity)
                        .setTitle(str("morphe_wl_triage_setup_title"))
                        .setMessage(str("morphe_wl_triage_setup_message"))
                        .addContent(content)
                        .setOkButton(str("morphe_wl_triage_setup_save"), () -> {
                            String enteredUrl = WatchLaterTriageState.normalizeServerUrl(
                                    urlInput.getText() != null ? urlInput.getText().toString() : ""
                            );
                            String enteredToken = tokenInput.getText() != null
                                    ? tokenInput.getText().toString().trim()
                                    : "";
                            WatchLaterTriageSettings.WATCH_LATER_TRIAGE_SERVER_URL.save(enteredUrl);
                            WatchLaterTriageSettings.WATCH_LATER_TRIAGE_API_TOKEN.save(enteredToken);
                            if (!enteredToken.isEmpty()) {
                                ensureBadgesLoadedAsync(true);
                                if (launchAfterSave) {
                                    launchTriage();
                                }
                            }
                        })
                        .setCancelButton()
                        .show();
            } catch (Exception ex) {
                Logger.printException(() -> "showSetupDialog failure", ex);
            }
        });
    }

    private enum ActionType {
        SKIP,
        DELETE,
        SAVE_AUDIO,
        COMPLETE
    }

    private static void executeVideoAction(
            ActionType actionType,
            @Nullable String targetVideoId,
            boolean removeFromWl
    ) {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return;
        }
        String videoId = targetVideoId != null ? targetVideoId : STATE.getCurrentVideoId();
        if (videoId == null || videoId.isEmpty()) {
            return;
        }
        String token = getToken();
        if (token.isEmpty()) {
            Utils.runOnMainThread(() -> showSetupDialog(false));
            return;
        }
        if (!ACTION_IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }

        dismissCompletionUi();
        STATE.setBusy(true);
        refreshOverlayButtons();

        String serverUrl = getServerUrl();
        String idempotencyKey = UUID.randomUUID().toString();

        EXECUTOR.execute(() -> {
            try {
                ActionResponse response = switch (actionType) {
                    case SKIP -> WatchLaterApiClient.skip(serverUrl, token, videoId, idempotencyKey);
                    case DELETE -> WatchLaterApiClient.delete(serverUrl, token, videoId, idempotencyKey);
                    case SAVE_AUDIO -> WatchLaterApiClient.saveAudio(serverUrl, token, videoId, idempotencyKey);
                    case COMPLETE -> WatchLaterApiClient.complete(serverUrl, token, videoId, removeFromWl, idempotencyKey);
                };

                updateBadgeCacheAfterAction(actionType, videoId, removeFromWl, response);
                STATE.applyActionResponse(response);
                showActionFeedback(actionType, removeFromWl, response);

                if (response.next != null && !response.next.videoId.isEmpty()) {
                    openWatchLaterVideo(response.next.videoId);
                } else if (!"kept".equals(response.outcome)) {
                    Utils.runOnMainThread(() -> Utils.showSnackbarShort(str("morphe_wl_triage_toast_queue_empty")));
                }
            } catch (Exception ex) {
                handleApiError(actionType.name(), ex);
            } finally {
                STATE.setBusy(false);
                ACTION_IN_FLIGHT.set(false);
                refreshOverlayButtons();
                WatchLaterChipBadge.refreshVisibleViews();
            }
        });
    }

    private static void updateBadgeCacheAfterAction(
            ActionType actionType,
            String videoId,
            boolean removeFromWl,
            ActionResponse response
    ) {
        switch (actionType) {
            case SKIP -> {
                if (response.overflowed) {
                    BADGE_CACHE.removeVideo(videoId);
                } else {
                    BADGE_CACHE.upsertSkipState(videoId, null, response.skipCount, response.skipsLeft);
                }
            }
            case DELETE, SAVE_AUDIO -> BADGE_CACHE.removeVideo(videoId);
            case COMPLETE -> {
                if (removeFromWl) {
                    BADGE_CACHE.removeVideo(videoId);
                }
            }
        }
    }

    private static void showActionFeedback(
            ActionType actionType,
            boolean removeFromWl,
            ActionResponse response
    ) {
        final String message = switch (actionType) {
            case SKIP -> response.overflowed
                    ? str("morphe_wl_triage_toast_overflowed", response.overflowPlaylistName)
                    : str("morphe_wl_triage_toast_skipped", Math.max(0, response.skipsLeft));
            case DELETE -> str("morphe_wl_triage_toast_deleted");
            case SAVE_AUDIO -> str("morphe_wl_triage_toast_saved_audio");
            case COMPLETE -> removeFromWl
                    ? str("morphe_wl_triage_toast_completed_removed")
                    : str("morphe_wl_triage_toast_completed_kept");
        };
        Utils.runOnMainThread(() -> Utils.showSnackbarShort(message));
    }

    private static void showCompletionDialog(String videoId) {
        Utils.verifyOnMainThread();
        try {
            Activity activity = Utils.getActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                return;
            }

            COMPLETION_DIALOG_GENERATION.incrementAndGet();
            dismissCompletionUiOnMainThread();

            boolean isManual = WatchLaterTriageState.COMPLETE_MODE_MANUAL.equals(STATE.getOnCompleteMode());
            int seconds = resolveCountdownSeconds();

            TextView messageView = new TextView(activity);
            messageView.setTextColor(ThemeUtils.getDialogTextColor());
            messageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            messageView.setPadding(0, Dim.dp4, 0, Dim.dp8);
            messageView.setText(isManual
                    ? str("morphe_wl_triage_complete_manual")
                    : str("morphe_wl_triage_complete_countdown", seconds));

            CustomDialog dialog = new CustomDialog.Builder(activity)
                    .setTitle(str("morphe_wl_triage_complete_title"))
                    .addContent(messageView)
                    .setOkButton(str("morphe_wl_triage_complete_remove_next"), () -> {
                        cancelCompletionTimerOnly();
                        performCompleteForVideo(videoId, true);
                    })
                    .setNeutralButton(str("morphe_wl_triage_complete_keep_next"), () -> {
                        cancelCompletionTimerOnly();
                        performCompleteForVideo(videoId, false);
                    })
                    .setCancelButton(WatchLaterTriageController::cancelCompletionTimerOnly)
                    .build();

            if (dialog.getDialog() != null) {
                dialog.getDialog().setCanceledOnTouchOutside(false);
                dialog.getDialog().setOnDismissListener(d -> {
                    cancelCompletionTimerOnly();
                    if (activeCompletionDialog == dialog) {
                        activeCompletionDialog = null;
                    }
                });
            }

            activeCompletionDialog = dialog;
            dialog.show();

            if (!isManual) {
                CountDownTimer timer = new CountDownTimer(seconds * 1_000L, 1_000L) {
                    @Override
                    public void onTick(long millisUntilFinished) {
                        int remaining = (int) Math.max(1L, (millisUntilFinished + 999L) / 1_000L);
                        messageView.setText(str("morphe_wl_triage_complete_countdown", remaining));
                        Button okButton = dialog.getOkButton();
                        if (okButton != null) {
                            okButton.setText(str("morphe_wl_triage_complete_remove_next") + " (" + remaining + "s)");
                        }
                    }

                    @Override
                    public void onFinish() {
                        if (activeCompletionDialog == dialog) {
                            activeCompletionDialog = null;
                        }
                        activeCompletionTimer = null;
                        dialog.dismiss();
                        performCompleteForVideo(videoId, true);
                    }
                };
                activeCompletionTimer = timer;
                timer.start();
            }
        } catch (Exception ex) {
            Logger.printException(() -> "showCompletionDialog failure", ex);
        }
    }

    private static void cancelCompletionTimerOnly() {
        CountDownTimer timer = activeCompletionTimer;
        activeCompletionTimer = null;
        if (timer != null) {
            timer.cancel();
        }
    }

    static boolean shouldDismissForGeneration(long expectedGen, long currentGen) {
        return expectedGen == currentGen;
    }

    private static void dismissCompletionUiOnMainThread() {
        cancelCompletionTimerOnly();
        CustomDialog dialog = activeCompletionDialog;
        activeCompletionDialog = null;
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
                // Dialog window may already be detached.
            }
        }
    }

    private static void dismissCompletionUi() {
        long targetGen = COMPLETION_DIALOG_GENERATION.incrementAndGet();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissCompletionUiOnMainThread();
            return;
        }
        Utils.runOnMainThread(() -> {
            if (shouldDismissForGeneration(targetGen, COMPLETION_DIALOG_GENERATION.get())) {
                dismissCompletionUiOnMainThread();
            }
        });
    }

    /**
     * Hooked onto {@code DisablePlaylistAutoplayPatch.shouldSkipPlaylistAutoplay(Enum)} so
     * YouTube's built-in {@code &list=WL} auto-advance does not skip past our end-of-video
     * completion countdown dialog while Watch Later triage is active.
     */
    public static boolean shouldSkipPlaylistAutoplay(@Nullable Enum<?> navigationIntent) {
        String intentName = navigationIntent != null ? navigationIntent.name() : null;
        boolean enabled = Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get());
        boolean repeating = isRepeatingVideoSafe();
        boolean skip = shouldSkipPlaylistAutoplayName(
                intentName,
                enabled,
                STATE.isTriageActive(),
                repeating
        );
        if (skip) {
            Logger.printDebug(() -> "Cancelling WL playlist AUTOPLAY while Watch Later triage handles completion");
            handleVideoCompleted(false);
        }
        return skip;
    }

    static boolean shouldSkipPlaylistAutoplayName(
            @Nullable String intentName,
            boolean enabled,
            boolean triageActive,
            boolean repeating
    ) {
        return enabled
                && triageActive
                && !repeating
                && ("AUTOPLAY".equals(intentName) || "AUTONAV".equals(intentName));
    }

    private static boolean isRepeatingVideoSafe() {
        try {
            return DisablePlaylistAutoplayPatch.isRepeatingVideo();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Hooked onto YouTube's EngagementPanelController so advancing Watch Later videos while
     * in landscape fullscreen does not pop open the side playlist queue overlay.
     */
    public static boolean shouldSuppressEngagementPanel(@Nullable String panelId) {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return false;
        }
        return shouldSuppressPanelWithinWindow(
                panelId,
                suppressPlaylistPanelUntilMs,
                System.currentTimeMillis(),
                isFullscreenPlayer()
        );
    }

    static boolean shouldSuppressPanelWithinWindow(
            @Nullable String panelId,
            long suppressUntilMs,
            long nowMs,
            boolean fullscreen
    ) {
        if (!fullscreen || !FULLSCREEN_PLAYLIST_PANEL_ID.equals(panelId)) {
            return false;
        }
        return suppressUntilMs > 0L && nowMs <= suppressUntilMs;
    }

    private static boolean isFullscreenPlayer() {
        try {
            PlayerType type = PlayerType.getCurrent();
            return type == PlayerType.WATCH_WHILE_FULLSCREEN
                    || type == PlayerType.WATCH_WHILE_SLIDING_MAXIMIZED_FULLSCREEN;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void openWatchLaterVideo(String nextVideoId) {
        pendingNextVideoId = nextVideoId;
        long now = System.currentTimeMillis();
        pendingNextUntilMs = now + PENDING_NEXT_WINDOW_MS;
        suppressPlaylistPanelUntilMs = isFullscreenPlayer()
                ? now + FULLSCREEN_PANEL_SUPPRESS_WINDOW_MS
                : 0L;
        String watchUrl = "https://www.youtube.com/watch?v=" + nextVideoId + "&list=" + WATCH_LATER_PLAYLIST_ID;
        Utils.runOnMainThread(() -> {
            try {
                if (LoadVideoPatch.openUrl(watchUrl, false)) {
                    return;
                }
            } catch (Throwable ignored) {
                // Fall back to direct in-app Intent when LoadVideoPatch is unavailable.
            }
            Activity activity = Utils.getActivity();
            if (activity != null && !activity.isFinishing()) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(watchUrl));
                intent.setPackage(activity.getPackageName());
                intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                activity.startActivity(intent);
            }
        });
    }

    private static void refreshOverlayButtons() {
        Utils.runOnMainThread(() -> {
            WatchLaterSkipButton.refresh();
            WatchLaterDeleteButton.refresh();
            WatchLaterAudioButton.refresh();
        });
    }

    private static void handleApiError(String operation, Exception ex) {
        Logger.printException(() -> operation + " failure", ex);
        final String message;
        if (ex instanceof ApiException apiEx && apiEx.isAuthError()) {
            message = str("morphe_wl_triage_toast_auth_invalid");
        } else {
            String raw = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            message = str("morphe_wl_triage_toast_error", raw);
        }
        Utils.runOnMainThread(() -> Utils.showSnackbarLong(message));
    }

    private static boolean isLoopVideoEnabled() {
        try {
            Setting<?> setting = Setting.getSettingFromPath("morphe_loop_video");
            return setting != null && Boolean.TRUE.equals(setting.get());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isSleepTimerEndingVideo() {
        try {
            return LoopVideoPatch.isSleepTimerEndingVideo();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isShortsOpen() {
        try {
            return ShortsPlayerState.isOpen();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static long getVideoLengthSafe() {
        try {
            return VideoInformation.getVideoLength();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static long getVideoTimeSafe() {
        try {
            return VideoInformation.getVideoTime();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static String getServerUrl() {
        return WatchLaterTriageState.normalizeServerUrl(
                WatchLaterTriageSettings.WATCH_LATER_TRIAGE_SERVER_URL.get()
        );
    }

    private static String getToken() {
        String token = WatchLaterTriageSettings.WATCH_LATER_TRIAGE_API_TOKEN.get();
        return token != null ? token.trim() : "";
    }

    private static int resolveCountdownSeconds() {
        int serverSeconds = STATE.getCompleteCountdownSeconds();
        if (serverSeconds > 0) {
            return Math.min(30, serverSeconds);
        }
        try {
            int local = Integer.parseInt(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_COUNTDOWN_SECONDS.get().trim());
            return Math.max(1, Math.min(30, local));
        } catch (Exception ignored) {
            return WatchLaterTriageState.DEFAULT_COUNTDOWN_SECONDS;
        }
    }
}
