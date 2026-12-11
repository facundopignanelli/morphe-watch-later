package app.morphe.extension.shared.settings;

public class StringSetting extends Setting<String> {
    private final String value;

    public StringSetting(String key, String defaultValue, boolean rebootApp, Availability availability) {
        super(key);
        this.value = defaultValue;
    }

    @Override
    public String get() {
        return value;
    }
}
