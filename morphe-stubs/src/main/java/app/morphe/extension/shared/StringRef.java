package app.morphe.extension.shared;

import androidx.annotation.NonNull;

public class StringRef {
    public static String str(@NonNull String id) {
        return id;
    }

    public static String str(@NonNull String id, Object... args) {
        return id;
    }
}
