package app.morphe.extension.shared.ui;

import android.app.Dialog;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.annotation.Nullable;

public final class CustomDialog {
    public static final class Builder {
        public Builder(Context context) {
        }

        public Builder setTitle(@Nullable CharSequence title) {
            return this;
        }

        public Builder setMessage(@Nullable CharSequence message) {
            return this;
        }

        public Builder addContent(View view) {
            return this;
        }

        public Builder setOkButton(@Nullable CharSequence text, @Nullable Runnable onClick) {
            return this;
        }

        public Builder setNeutralButton(@Nullable CharSequence text, @Nullable Runnable onClick) {
            return this;
        }

        public Builder setCancelButton() {
            return this;
        }

        public Builder setCancelButton(@Nullable Runnable onClick) {
            return this;
        }

        public CustomDialog build() {
            return new CustomDialog();
        }

        public CustomDialog show() {
            return new CustomDialog();
        }
    }

    public static EditText createEditText(Context context) {
        return new EditText(context);
    }

    public Dialog getDialog() {
        return null;
    }

    @Nullable
    public Button getOkButton() {
        return null;
    }

    public void show() {
    }

    public void dismiss() {
    }
}
