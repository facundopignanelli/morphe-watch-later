package app.watchlater.morphe.extension;

import static app.morphe.extension.shared.StringRef.str;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.theme.ThemeUtils;
import app.morphe.extension.shared.ui.Dim;

/**
 * Adds a 1-tap Watch Later triage launcher button beside Search in the top toolbar.
 */
@SuppressWarnings("unused")
public final class WatchLaterToolbarButton {

    private static final int TOOLBAR_ID = ResourceUtils.getIdIdentifier("toolbar");
    private static final String BUTTON_TAG = "morphe_wl_triage_toolbar_button";

    private static WeakReference<View> toolbarButtonRef = new WeakReference<>(null);
    private static WeakReference<View> searchButtonParentRef = new WeakReference<>(null);

    private WatchLaterToolbarButton() {
    }

    /**
     * Injection point added into official Morphe's {@code ToolBarPatch.hookToolBar}.
     */
    public static void onToolbarButton(String enumName, View parentView, ImageView imageView) {
        try {
            if (!"SEARCH".equals(enumName)
                    && !"SEARCH_BOLD".equals(enumName)
                    && !"SEARCH_CAIRO".equals(enumName)) {
                return;
            }
            searchButtonParentRef = new WeakReference<>(parentView);
            updateToolbarButton();
            parentView.post(WatchLaterToolbarButton::updateToolbarButton);
        } catch (Exception ex) {
            Logger.printException(() -> "onToolbarButton failure", ex);
        }
    }

    private static void updateToolbarButton() {
        try {
            boolean enabled = Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get());
            View originalParent = searchButtonParentRef.get();
            ViewGroup toolbar = null;
            View toolbarItem = originalParent;

            if (originalParent != null) {
                View current = originalParent;
                while (current.getParent() instanceof ViewGroup parent) {
                    if (current.getId() != View.NO_ID) {
                        String entryName = current.getResources().getResourceEntryName(current.getId());
                        if (entryName.startsWith("menu_item_")) {
                            toolbar = parent;
                            toolbarItem = current;
                            break;
                        }
                    }
                    if (TOOLBAR_ID != 0 && parent.getId() == TOOLBAR_ID) {
                        toolbar = parent;
                        toolbarItem = current;
                        break;
                    }
                    current = parent;
                }
            }

            View existing = toolbarButtonRef.get();
            if (existing == null && toolbar != null) {
                existing = toolbar.findViewWithTag(BUTTON_TAG);
                if (existing != null) {
                    toolbarButtonRef = new WeakReference<>(existing);
                }
            }

            if (existing != null) {
                existing.setVisibility(enabled ? View.VISIBLE : View.GONE);
                if (existing.getParent() == toolbar) {
                    return;
                }
                if (existing.getParent() instanceof ViewGroup oldParent) {
                    oldParent.removeView(existing);
                }
                toolbarButtonRef = new WeakReference<>(null);
            }

            if (!enabled || originalParent == null || toolbar == null) {
                return;
            }

            if (toolbar.findViewWithTag(BUTTON_TAG) != null) {
                return;
            }

            Drawable iconDrawable = ResourceUtils.getDrawable("morphe_yt_wl_triage");
            if (iconDrawable == null) {
                Logger.printException(() -> "morphe_yt_wl_triage drawable not found");
                return;
            }
            iconDrawable.setTint(ThemeUtils.getAppForegroundColor());

            ViewGroup.LayoutParams buttonParams = copyLayoutParams(toolbarItem.getLayoutParams());
            if (buttonParams instanceof LinearLayout.LayoutParams linearParams) {
                linearParams.width = Dim.dp48;
                linearParams.weight = 0;
            }

            FrameLayout triageButton = new FrameLayout(toolbarItem.getContext());
            triageButton.setTag(BUTTON_TAG);
            triageButton.setLayoutParams(buttonParams);
            triageButton.setContentDescription(str("morphe_wl_triage_toolbar_desc"));
            triageButton.setFocusable(true);
            triageButton.setClickable(true);

            ImageView icon = new ImageView(originalParent.getContext());
            icon.setImageDrawable(iconDrawable);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            triageButton.addView(icon, new FrameLayout.LayoutParams(Dim.dp24, Dim.dp24, Gravity.CENTER));

            triageButton.setOnClickListener(v -> WatchLaterTriageController.launchTriage());
            triageButton.setOnLongClickListener(v -> {
                WatchLaterTriageController.showQuickMenu();
                return true;
            });

            int index = toolbar.indexOfChild(toolbarItem);
            toolbar.addView(triageButton, Math.max(index, 0));
            toolbarButtonRef = new WeakReference<>(triageButton);
        } catch (Exception ex) {
            Logger.printException(() -> "updateToolbarButton failure", ex);
        }
    }

    private static ViewGroup.LayoutParams copyLayoutParams(@Nullable ViewGroup.LayoutParams original) {
        if (original == null) {
            return new ViewGroup.LayoutParams(Dim.dp48, Dim.dp48);
        }
        if (original instanceof LinearLayout.LayoutParams linear) {
            return new LinearLayout.LayoutParams(linear);
        }
        if (original instanceof FrameLayout.LayoutParams frame) {
            return new FrameLayout.LayoutParams(frame);
        }
        if (original instanceof ViewGroup.MarginLayoutParams margins) {
            return new ViewGroup.MarginLayoutParams(margins);
        }
        return new ViewGroup.LayoutParams(original);
    }
}
