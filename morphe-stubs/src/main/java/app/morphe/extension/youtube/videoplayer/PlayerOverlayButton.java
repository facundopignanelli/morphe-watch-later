package app.morphe.extension.youtube.videoplayer;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

public class PlayerOverlayButton {
    public interface PlayerOverlayButtonIsEnabledInterface {
        boolean isButtonCurrentlyEnabled();
    }

    @Nullable
    public static ImageView addButton(
            View sourceButton,
            String drawableName,
            PlayerOverlayButtonIsEnabledInterface isEnabled,
            View.OnClickListener onClickListener,
            @Nullable View.OnLongClickListener onLongClickListener
    ) {
        return null;
    }

    @Nullable
    public static TextView addButtonWithTextOverlay(
            View sourceButton,
            @Nullable PlayerOverlayButtonIsEnabledInterface isEnabled,
            View.OnClickListener onClickListener,
            @Nullable View.OnLongClickListener onLongClickListener
    ) {
        return null;
    }
}
