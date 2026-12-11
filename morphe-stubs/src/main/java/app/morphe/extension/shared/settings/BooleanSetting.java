package app.morphe.extension.shared.settings;

public class BooleanSetting extends Setting<Boolean> {
    private final Boolean value;

    public BooleanSetting(String key, Boolean defaultValue, boolean rebootApp) {
        super(key);
        this.value = defaultValue;
    }

    @Override
    public Boolean get() {
        return value;
    }
}
