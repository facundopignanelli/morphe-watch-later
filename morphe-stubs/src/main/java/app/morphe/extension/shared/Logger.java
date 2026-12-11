package app.morphe.extension.shared;

import androidx.annotation.Nullable;

public class Logger {
    public interface LogMessage {
        @Nullable
        String buildMessageString();
    }

    public static void printDebug(LogMessage message) {
    }

    public static void printException(LogMessage message) {
    }

    public static void printException(LogMessage message, @Nullable Throwable ex) {
    }
}
