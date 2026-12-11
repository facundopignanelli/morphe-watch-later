package app.morphe.extension.shared;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;

public class Utils {
    @Nullable
    public static Activity getActivity() {
        return null;
    }

    @Nullable
    public static Context getContext() {
        return null;
    }

    public static void runOnMainThread(Runnable runnable) {
    }

    public static void verifyOnMainThread() throws IllegalStateException {
    }

    public static void showSnackbarShort(String message) {
    }

    public static void showSnackbarLong(String message) {
    }

    public static boolean isDarkModeEnabled() {
        return false;
    }
}
