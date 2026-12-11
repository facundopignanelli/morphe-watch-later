package app.watchlater.morphe.extension;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Compact inline pill badge showing remaining Watch Later skips before video titles.
 */
public final class WatchLaterSkipChipSpan extends ReplacementSpan {

    private static final float CHIP_TEXT_SCALE = 0.72f;
    private static final float PAD_X_FACTOR = 0.45f;
    private static final float PAD_Y_FACTOR = 0.16f;
    private static final float GAP_FACTOR = 0.35f;

    private final int skipsLeft;
    private final String label;
    private final RectF pillRect = new RectF();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public WatchLaterSkipChipSpan(int skipsLeft) {
        this.skipsLeft = Math.max(0, skipsLeft);
        this.label = this.skipsLeft + " left";
    }

    public int getSkipsLeft() {
        return skipsLeft;
    }

    private void configurePaints(Paint sourcePaint) {
        float chipTextSize = Math.max(10f, sourcePaint.getTextSize() * CHIP_TEXT_SCALE);
        chipPaint.set(sourcePaint);
        chipPaint.setTextSize(chipTextSize);
        chipPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        int sourceColor = sourcePaint.getColor();
        double luminance = (0.299 * Color.red(sourceColor)
                + 0.587 * Color.green(sourceColor)
                + 0.114 * Color.blue(sourceColor)) / 255.0;
        boolean darkTheme = luminance >= 0.5;

        if (skipsLeft <= 1) {
            bgPaint.setColor(darkTheme ? 0x40FF5252 : 0x26DC2626);
            chipPaint.setColor(darkTheme ? 0xFFFF8A80 : 0xFFB91C1C);
        } else if (skipsLeft <= 3) {
            bgPaint.setColor(darkTheme ? 0x3DFFB300 : 0x29D97706);
            chipPaint.setColor(darkTheme ? 0xFFFFCA28 : 0xFFB45309);
        } else {
            bgPaint.setColor(darkTheme ? 0x2EFFFFFF : 0x1A000000);
            chipPaint.setColor(darkTheme ? 0xFFEAEAEA : 0xFF333333);
        }
    }

    @Override
    public int getSize(
            @NonNull Paint paint,
            CharSequence text,
            int start,
            int end,
            @Nullable Paint.FontMetricsInt fontMetrics
    ) {
        if (fontMetrics != null) {
            paint.getFontMetricsInt(fontMetrics);
        }
        configurePaints(paint);
        float chipTextSize = chipPaint.getTextSize();
        float padX = chipTextSize * PAD_X_FACTOR;
        float gap = paint.getTextSize() * GAP_FACTOR;
        float textWidth = chipPaint.measureText(label);
        return Math.round(textWidth + 2f * padX + gap);
    }

    @Override
    public void draw(
            @NonNull Canvas canvas,
            CharSequence text,
            int start,
            int end,
            float x,
            int top,
            int y,
            int bottom,
            @NonNull Paint paint
    ) {
        configurePaints(paint);
        Paint.FontMetrics baseFm = paint.getFontMetrics();
        Paint.FontMetrics chipFm = chipPaint.getFontMetrics();

        float chipTextSize = chipPaint.getTextSize();
        float padX = chipTextSize * PAD_X_FACTOR;
        float padY = chipTextSize * PAD_Y_FACTOR;
        float textWidth = chipPaint.measureText(label);

        float pillWidth = textWidth + 2f * padX;
        float pillHeight = (chipFm.descent - chipFm.ascent) + 2f * padY;
        float midY = y + (baseFm.ascent + baseFm.descent) / 2f;

        pillRect.set(x, midY - pillHeight / 2f, x + pillWidth, midY + pillHeight / 2f);
        float radius = pillHeight / 2f;
        canvas.drawRoundRect(pillRect, radius, radius, bgPaint);

        float textBaseline = midY - (chipFm.ascent + chipFm.descent) / 2f;
        canvas.drawText(label, x + padX, textBaseline, chipPaint);
    }
}
