package app.watchlater.morphe.extension;

import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.youtube.addon.AddOnApi;

/**
 * Entry point registered into official Morphe's {@code AddOnManager.registerAddOns()}.
 */
@SuppressWarnings("unused")
public final class WatchLaterTriageAddOn {

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);

    private WatchLaterTriageAddOn() {
    }

    /**
     * Injection point invoked by {@code AddOnManager.registerAddOns()}.
     */
    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            WatchLaterTriageSettings.init();

            // Registered right-to-left beside Fullscreen: [Skip] [Delete] [Audio] [Fullscreen].
            AddOnApi.addPlayerOverlayButtonsListener(controlsView -> {
                WatchLaterAudioButton.initializeButton(controlsView);
                WatchLaterDeleteButton.initializeButton(controlsView);
                WatchLaterSkipButton.initializeButton(controlsView);
            });
            AddOnApi.addVideoIdListener(WatchLaterTriageController::onVideoIdChanged);
            AddOnApi.addVideoStateListener(WatchLaterTriageController::onVideoStateChanged);
            WatchLaterTriageController.ensureBadgesLoadedAsync(false);
        } catch (Throwable ex) {
            Logger.printException(() -> "WatchLaterTriageAddOn register failure", ex);
        }
    }
}
