package app.watchlater.morphe.extension;

import static app.morphe.extension.shared.StringRef.str;

import android.view.View;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.youtube.videoplayer.PlayerOverlayButton;

/**
 * Player overlay Skip button showing live remaining Watch Later skips.
 */
@SuppressWarnings("unused")
public final class WatchLaterSkipButton {

    private static WeakReference<TextView> overlayTextRef = new WeakReference<>(null);

    private WatchLaterSkipButton() {
    }

    public static void initializeButton(View controlsView) {
        try {
            if (WatchLaterTriageController.isLegacyPlayerControlsEnabled()
                    || !Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())) {
                return;
            }

            overlayTextRef = new WeakReference<>(PlayerOverlayButton.addButtonWithTextOverlay(
                    controlsView,
                    WatchLaterTriageController::isTriageControlsVisible,
                    v -> WatchLaterTriageController.performSkip(),
                    v -> {
                        WatchLaterTriageController.showQuickMenu();
                        return true;
                    }
            ));
            refresh();
        } catch (Exception ex) {
            Logger.printException(() -> "WatchLaterSkipButton initializeButton failure", ex);
        }
    }

    public static void refresh() {
        TextView view = overlayTextRef.get();
        if (view == null) {
            return;
        }
        WatchLaterTriageState state = WatchLaterTriageController.getState();
        view.setText(state.formatSkipOverlayText());
        view.setContentDescription(str("morphe_wl_triage_skip_desc", Math.max(0, state.getSkipsLeft())));
        view.requestLayout();
        view.invalidate();
        if (view.getParent() instanceof View parent) {
            parent.requestLayout();
            parent.invalidate();
        }
    }
}
