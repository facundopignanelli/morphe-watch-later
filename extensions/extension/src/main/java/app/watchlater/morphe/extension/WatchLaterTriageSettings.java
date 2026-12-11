package app.watchlater.morphe.extension;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.settings.StringSetting;

/**
 * Settings registered by the standalone Watch Later triage add-on.
 */
public final class WatchLaterTriageSettings {

    public static final BooleanSetting WATCH_LATER_TRIAGE_ENABLED =
            new BooleanSetting("morphe_wl_triage_enabled", Boolean.TRUE, false);

    public static final StringSetting WATCH_LATER_TRIAGE_SERVER_URL =
            new StringSetting(
                    "morphe_wl_triage_server_url",
                    "https://chaozz.ar",
                    false,
                    Setting.parent(WATCH_LATER_TRIAGE_ENABLED)
            );

    public static final StringSetting WATCH_LATER_TRIAGE_API_TOKEN =
            new StringSetting(
                    "morphe_wl_triage_api_token",
                    "",
                    false,
                    Setting.parent(WATCH_LATER_TRIAGE_ENABLED)
            );

    public static final StringSetting WATCH_LATER_TRIAGE_COUNTDOWN_SECONDS =
            new StringSetting(
                    "morphe_wl_triage_countdown_sec",
                    "5",
                    false,
                    Setting.parent(WATCH_LATER_TRIAGE_ENABLED)
            );

    private WatchLaterTriageSettings() {
    }

    /**
     * Forces class initialization so all settings register in {@link Setting}.
     */
    public static void init() {
        // Static initializers register every Setting instance on load.
    }
}
