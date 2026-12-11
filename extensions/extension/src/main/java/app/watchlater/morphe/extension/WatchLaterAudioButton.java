package app.watchlater.morphe.extension;

import static app.morphe.extension.shared.StringRef.str;

import android.view.View;
import android.widget.ImageView;

import java.lang.ref.WeakReference;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.youtube.videoplayer.PlayerOverlayButton;

/**
 * Player overlay Save as Audio button (adds video to Audio Listen Later and removes from Watch Later).
 */
@SuppressWarnings("unused")
public final class WatchLaterAudioButton {

    private static WeakReference<ImageView> overlayButtonRef = new WeakReference<>(null);

    private WatchLaterAudioButton() {
    }

    public static void initializeButton(View controlsView) {
        try {
            if (WatchLaterTriageController.isLegacyPlayerControlsEnabled()
                    || !Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
                return;
            }

            overlayButtonRef = new WeakReference<>(PlayerOverlayButton.addButton(
                    controlsView,
                    "morphe_yt_wl_audio",
                    WatchLaterTriageController::isTriageControlsVisible,
                    v -> WatchLaterTriageController.performSaveAudio(),
                    v -> {
                        WatchLaterTriageController.showQuickMenu();
                        return true;
                    }
            ));
            refresh();
        } catch (Exception ex) {
            Logger.printException(() -> "WatchLaterAudioButton initializeButton failure", ex);
        }
    }

    public static void refresh() {
        ImageView view = overlayButtonRef.get();
        if (view == null) {
            return;
        }
        view.setContentDescription(str("morphe_wl_triage_audio_desc"));
        view.requestLayout();
        view.invalidate();
        if (view.getParent() instanceof View parent) {
            parent.requestLayout();
            parent.invalidate();
        }
    }
}
