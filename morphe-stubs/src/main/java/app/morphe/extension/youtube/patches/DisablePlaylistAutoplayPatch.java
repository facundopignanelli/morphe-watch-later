package app.morphe.extension.youtube.patches;

public class DisablePlaylistAutoplayPatch {
    public static boolean isRepeatingVideo() {
        return false;
    }
}
