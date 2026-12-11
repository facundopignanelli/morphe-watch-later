package app.morphe.extension.youtube.patches;

public class LoadVideoPatch {
    public static boolean openUrl(String url, boolean closeCurrentPlayer) {
        return false;
    }
}
