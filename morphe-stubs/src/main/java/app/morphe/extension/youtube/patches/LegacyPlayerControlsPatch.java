package app.morphe.extension.youtube.patches;

public class LegacyPlayerControlsPatch {
    // Non-constant initializer ensures javac emits getstatic rather than inlining false.
    public static final boolean RESTORE_OLD_PLAYER_BUTTONS = Boolean.parseBoolean("false");
}
