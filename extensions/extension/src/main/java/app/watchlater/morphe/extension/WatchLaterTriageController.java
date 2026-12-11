package app.watchlater.morphe.extension;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.CountDownTimer;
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

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.CustomDialog;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.youtube.patches.LegacyPlayerControlsPatch;
import app.morphe.extension.youtube.patches.LoadVideoPatch;
import app.morphe.extension.youtube.patches.LoopVideoPatch;
import app.morphe.extension.youtube.patches.VideoInformation;
import app.morphe.extension.youtube.shared.ShortsPlayerState;
import app.morphe.extension.youtube.shared.VideoState;
import app.watchlater.morphe.extension.WatchLaterApiClient.ApiException;
import app.watchlater.morphe.extension.WatchLaterTriageState.ActionResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.StateResponse;
import app.watchlater.morphe.extension.WatchLaterTriageState.VideoLookupResponse;

/**
 * Coordinates Watch Later triage state, Switchyard API calls, native playback navigation,
 * player overlay button updates, and end-of-video completion prompts.
 */
@SuppressWarnings("unused")
public final class WatchLaterTriageController {

    private static final long END_OF_VIDEO_TOLERANCE_MS = 1_500L;
    private static final long COMPLETION_DEDUPE_WINDOW_MS = 4_000L;

    private static final WatchLaterTriageState STATE = new WatchLaterTriageState();
    private static final AtomicBoolean ACTION_IN_FLIGHT = new AtomicBoolean(false);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "morphe-wl-triage");
        t.setDaemon(true);
        return t;
    });

    @Nullable
    private static volatile String lastSeenVideoId;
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

    public static boolean isTriageControlsVisible() {
        return Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())
                && STATE.isTriageControlsVisible();
    }

    public static boolean isLegacyPlayerControlsEnabled() {
        try {
            return LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS;
        } catch (Throwable ignored) {
            return false;
        }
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

            if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())
                    || !STATE.isTriageActive()) {
                return;
            }

            dismissCompletionUi();

            String expectedId = STATE.getCurrentVideoId();
            if (videoId.equals(expectedId)) {
                refreshOverlayButtons();
                return;
            }

            String token = getToken();
            if (token.isEmpty()) {
                STATE.exitTriage();
                refreshOverlayButtons();
                return;
            }

            String serverUrl = getServerUrl();
            EXECUTOR.execute(() -> {
                try {
                    VideoLookupResponse lookup = WatchLaterApiClient.lookupVideo(serverUrl, token, videoId);
                    STATE.applyVideoLookup(videoId, lookup);
                } catch (Exception ex) {
                    Logger.printDebug(() -> "Watch Later video lookup failed: " + ex.getMessage());
                    STATE.exitTriage();
                } finally {
                    refreshOverlayButtons();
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
            if (!isTriageControlsVisible() || state != VideoState.ENDED) {
                return;
            }
            if (isLoopVideoEnabled() || isSleepTimerEndingVideo() || isShortsOpen()) {
                return;
            }

            long videoLength = getVideoLengthSafe();
            if (videoLength > 0 && getVideoTimeSafe() + END_OF_VIDEO_TOLERANCE_MS < videoLength) {
                return;
            }

            String videoId = STATE.getCurrentVideoId();
            if (videoId == null || videoId.isEmpty()) {
                return;
            }

            long now = System.currentTimeMillis();
            synchronized (WatchLaterTriageController.class) {
                if (videoId.equals(lastCompletionVideoId)
                        && (now - lastCompletionTimestampMs) < COMPLETION_DEDUPE_WINDOW_MS) {
                    return;
                }
                lastCompletionVideoId = videoId;
                lastCompletionTimestampMs = now;
            }

            String mode = STATE.getOnCompleteMode();
            if (WatchLaterTriageState.COMPLETE_MODE_AUTO_REMOVE.equals(mode)) {
                performComplete(true);
            } else {
                Utils.runOnMainThread(() -> showCompletionDialog(videoId));
            }
        } catch (Exception ex) {
            Logger.printException(() -> "onVideoStateChanged failure", ex);
        }
    }

    public static void performSkip() {
        executeVideoAction(ActionType.SKIP, false);
    }

    public static void performDelete() {
        executeVideoAction(ActionType.DELETE, false);
    }

    public static void performSaveAudio() {
        executeVideoAction(ActionType.SAVE_AUDIO, false);
    }

    public static void performComplete(boolean removeFromWl) {
        executeVideoAction(ActionType.COMPLETE, removeFromWl);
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
            } catch (Exception ex) {
                handleApiError("performSyncNow", ex);
            }
        });
    }

    public static void exitTriage() {
        dismissCompletionUi();
        STATE.exitTriage();
        refreshOverlayButtons();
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
                            if (launchAfterSave && !enteredToken.isEmpty()) {
                                launchTriage();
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

    private static void executeVideoAction(ActionType actionType, boolean removeFromWl) {
        if (!Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
            return;
        }
        String videoId = STATE.getCurrentVideoId();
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
            }
        });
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
            if (!videoId.equals(STATE.getCurrentVideoId())) {
                return;
            }
            Activity activity = Utils.getActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                return;
            }

            dismissCompletionUi();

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
                        performComplete(true);
                    })
                    .setNeutralButton(str("morphe_wl_triage_complete_keep_next"), () -> {
                        cancelCompletionTimerOnly();
                        performComplete(false);
                    })
                    .setCancelButton(WatchLaterTriageController::cancelCompletionTimerOnly)
                    .build();

            dialog.getDialog().setOnDismissListener(d -> {
                cancelCompletionTimerOnly();
                if (activeCompletionDialog == dialog) {
                    activeCompletionDialog = null;
                }
            });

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
                        if (videoId.equals(STATE.getCurrentVideoId())) {
                            performComplete(true);
                        }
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

    private static void dismissCompletionUi() {
        Utils.runOnMainThread(() -> {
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
        });
    }

    private static void openWatchLaterVideo(String nextVideoId) {
        String watchUrl = "https://www.youtube.com/watch?v=" + nextVideoId;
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
