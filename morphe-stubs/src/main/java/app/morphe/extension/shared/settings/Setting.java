package app.morphe.extension.shared.settings;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

public abstract class Setting<T> {
    public interface Availability {
        boolean isAvailable();

        default List<Setting<?>> getParentSettings() {
            return Collections.emptyList();
        }
    }

    public final String key;

    protected Setting(String key) {
        this.key = key;
    }

    public static Availability parent(BooleanSetting parent) {
        return () -> Boolean.TRUE.equals(parent.get());
    }

    @Nullable
    public static Setting<?> getSettingFromPath(String str) {
        return null;
    }

    public final void save(T newValue) {
    }

    public abstract T get();
}
