package app.watchlater.morphe.extension;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.patches.LithoRelayoutPatch;
import app.watchlater.morphe.extension.WatchLaterBadgeCache.BadgeEntry;

/**
 * Decorates Watch Later playlist (VLWL) and Watch Later queue row titles with skip-count chips.
 */
@SuppressWarnings("unused")
public final class WatchLaterChipBadge {

    private static final String CHIP_PLACEHOLDER = "\uFFFC ";
    private static final WeakHashMap<TextView, String> BOUND_VIEWS = new WeakHashMap<>();

    private WatchLaterChipBadge() {
    }

    /**
     * Hooked onto {@code RestoreOriginalTitlesPatch.restoreOriginalTitle(TextView, String)}.
     */
    public static void decorateTitleView(@Nullable TextView view, @Nullable String videoId) {
        try {
            if (view == null) {
                return;
            }
            if (videoId == null || videoId.isEmpty()) {
                synchronized (BOUND_VIEWS) {
                    BOUND_VIEWS.remove(view);
                }
                stripChipIfNeeded(view);
                return;
            }

            synchronized (BOUND_VIEWS) {
                BOUND_VIEWS.put(view, videoId);
            }

            applyDecorationToBoundView(view, videoId);
        } catch (Exception ex) {
            Logger.printException(() -> "decorateTitleView failure", ex);
        }
    }

    /**
     * Hooked onto the return value of {@code RestoreOriginalTitlesPatch.onLithoTextLoaded(ContextInterface, CharSequence)}.
     */
    @Nullable
    public static CharSequence decorateLithoText(@Nullable CharSequence text) {
        try {
            if (text == null
                    || !Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())
                    || !WatchLaterTriageController.isOnWatchLaterBrowsePage()) {
                return text;
            }

            if (hasExistingChip(text)) {
                return text;
            }

            String raw = text.toString();
            if (raw.trim().length() < 2) {
                return text;
            }

            WatchLaterBadgeCache cache = WatchLaterTriageController.getBadgeCache();
            if (!cache.hasLoaded()) {
                WatchLaterTriageController.ensureBadgesLoadedAsync(false);
                return text;
            }

            BadgeEntry entry = cache.getByTitle(raw);
            if (entry == null) {
                return text;
            }

            return prependChip(text, entry.skipsLeft);
        } catch (Exception ex) {
            Logger.printException(() -> "decorateLithoText failure", ex);
            return text;
        }
    }

    /**
     * Updates visible bound queue/playlist TextViews and remounts active Litho lists on the main thread.
     */
    public static void refreshVisibleViews() {
        Utils.runOnMainThread(() -> {
            try {
                List<Map.Entry<TextView, String>> snapshot;
                synchronized (BOUND_VIEWS) {
                    snapshot = new ArrayList<>(BOUND_VIEWS.entrySet());
                }
                for (Map.Entry<TextView, String> entry : snapshot) {
                    TextView view = entry.getKey();
                    String videoId = entry.getValue();
                    if (view != null && videoId != null) {
                        applyDecorationToBoundView(view, videoId);
                    }
                }

                if (WatchLaterTriageController.isOnWatchLaterBrowsePage()) {
                    try {
                        LithoRelayoutPatch.remountListViews();
                    } catch (Throwable ignored) {
                        // Optional if LithoRelayoutPatch is unavailable in the user's patch set.
                    }
                }
            } catch (Exception ex) {
                Logger.printException(() -> "refreshVisibleViews failure", ex);
            }
        });
    }

    private static void applyDecorationToBoundView(TextView view, String videoId) {
        boolean showContext = Boolean.TRUE.equals(WatchLaterTriageSettings.WATCH_LATER_TRIAGE_ENABLED.get())
                && (WatchLaterTriageController.isWatchLaterContextForQueue()
                || WatchLaterTriageController.isOnWatchLaterBrowsePage());
        if (!showContext) {
            stripChipIfNeeded(view);
            return;
        }

        WatchLaterBadgeCache cache = WatchLaterTriageController.getBadgeCache();
        if (!cache.hasLoaded()) {
            WatchLaterTriageController.ensureBadgesLoadedAsync(false);
            stripChipIfNeeded(view);
            return;
        }

        BadgeEntry entry = cache.getByVideoId(videoId);
        if (entry == null) {
            stripChipIfNeeded(view);
            return;
        }

        CharSequence currentText = view.getText();
        Integer currentChipSkips = getExistingChipSkipsLeft(currentText);
        if (currentChipSkips != null && currentChipSkips == entry.skipsLeft) {
            return;
        }

        CharSequence cleanBase = stripExistingChip(currentText);
        if (cleanBase.length() == 0) {
            return;
        }
        view.setText(prependChip(cleanBase, entry.skipsLeft));
    }

    private static void stripChipIfNeeded(TextView view) {
        CharSequence currentText = view.getText();
        if (!hasExistingChip(currentText)) {
            return;
        }
        view.setText(stripExistingChip(currentText));
    }

    private static boolean hasExistingChip(@Nullable CharSequence text) {
        if (!(text instanceof Spanned spanned)) {
            return false;
        }
        WatchLaterSkipChipSpan[] spans = spanned.getSpans(0, spanned.length(), WatchLaterSkipChipSpan.class);
        return spans != null && spans.length > 0;
    }

    @Nullable
    private static Integer getExistingChipSkipsLeft(@Nullable CharSequence text) {
        if (!(text instanceof Spanned spanned)) {
            return null;
        }
        WatchLaterSkipChipSpan[] spans = spanned.getSpans(0, spanned.length(), WatchLaterSkipChipSpan.class);
        if (spans == null || spans.length == 0) {
            return null;
        }
        return spans[0].getSkipsLeft();
    }

    private static CharSequence stripExistingChip(@Nullable CharSequence text) {
        if (text == null) {
            return "";
        }
        if (!(text instanceof Spanned spanned)) {
            return text;
        }
        WatchLaterSkipChipSpan[] spans = spanned.getSpans(0, spanned.length(), WatchLaterSkipChipSpan.class);
        if (spans == null || spans.length == 0) {
            return text;
        }
        SpannableStringBuilder ssb = new SpannableStringBuilder(text);
        int removeEnd = 0;
        for (WatchLaterSkipChipSpan span : spans) {
            int spanEnd = ssb.getSpanEnd(span);
            if (spanEnd > removeEnd) {
                removeEnd = spanEnd;
            }
            ssb.removeSpan(span);
        }
        while (removeEnd < ssb.length() && ssb.charAt(removeEnd) == ' ') {
            removeEnd++;
        }
        if (removeEnd > 0) {
            ssb.delete(0, removeEnd);
        }
        return ssb;
    }

    private static CharSequence prependChip(CharSequence baseText, int skipsLeft) {
        SpannableStringBuilder ssb = new SpannableStringBuilder(CHIP_PLACEHOLDER);
        ssb.setSpan(new WatchLaterSkipChipSpan(skipsLeft), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ssb.append(baseText);
        return ssb;
    }
}
