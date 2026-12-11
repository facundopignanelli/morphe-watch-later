package app.watchlater.morphe.extension;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import app.morphe.extension.shared.Utils;

/**
 * Compact inline pill badge showing remaining Watch Later skips before video titles.
 */
public final class WatchLaterSkipChipSpan extends ReplacementSpan {

    private static final float CHIP_TEXT_SCALE = 0.74f;
    private static final float PAD_X_FACTOR = 0.48f;
    private static final float PAD_Y_FACTOR = 0.18f;
    private static final float GAP_FACTOR = 0.38f;

    private final int skipsLeft;
    private final String label;
    private final RectF pillRect = new RectF();
    private final RectF borderRect = new RectF();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    static final class ChipColors {
        final int backgroundColor;
        final int borderColor;
        final int textColor;

        ChipColors(int backgroundColor, int borderColor, int textColor) {
            this.backgroundColor = backgroundColor;
            this.borderColor = borderColor;
            this.textColor = textColor;
        }
    }

    public WatchLaterSkipChipSpan(int skipsLeft) {
        this.skipsLeft = Math.max(0, skipsLeft);
        this.label = this.skipsLeft + " left";
    }

    public int getSkipsLeft() {
        return skipsLeft;
    }

    static boolean isLightColor(int color) {
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) {
            return false;
        }
        int r = (color >>> 16) & 0xFF;
        int g = (color >>> 8) & 0xFF;
        int b = color & 0xFF;
        double luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        return luminance >= 0.5;
    }

    static ChipColors resolveColors(int skipsLeft, boolean darkTheme) {
        if (skipsLeft <= 1) {
            return darkTheme
                    ? new ChipColors(0xFF52181E, 0xFFEF5350, 0xFFFFB4AB)
                    : new ChipColors(0xFFFEE2E2, 0xFFEF4444, 0xFF991B1B);
        }
        if (skipsLeft <= 3) {
            return darkTheme
                    ? new ChipColors(0xFF47300A, 0xFFD97706, 0xFFFFDF70)
                    : new ChipColors(0xFFFEF3C7, 0xFFF59E0B, 0xFF92400E);
        }
        return darkTheme
                ? new ChipColors(0xFF2B2F36, 0xFF4B5563, 0xFFF5F5F5)
                : new ChipColors(0xFFE5E7EB, 0xFFD1D5DB, 0xFF1F2937);
    }

    private static boolean detectDarkTheme(@Nullable CharSequence text, int end, Paint sourcePaint) {
        try {
            if (Utils.isDarkModeEnabled()) {
                return true;
            }
        } catch (Throwable ignored) {
            // Fall back to paint / span luminance inspection if shared Utils is unavailable.
        }

        if (isLightColor(sourcePaint.getColor())) {
            return true;
        }

        if (text instanceof Spanned spanned) {
            int len = spanned.length();
            int searchStart = Math.max(0, Math.min(end, len));
            ForegroundColorSpan[] fgSpans = spanned.getSpans(searchStart, len, ForegroundColorSpan.class);
            if (fgSpans != null) {
                for (ForegroundColorSpan span : fgSpans) {
                    if (isLightColor(span.getForegroundColor())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void configurePaints(@Nullable CharSequence text, int end, Paint sourcePaint) {
        float chipTextSize = Math.max(10f, sourcePaint.getTextSize() * CHIP_TEXT_SCALE);
        ChipColors colors = resolveColors(skipsLeft, detectDarkTheme(text, end, sourcePaint));

        chipPaint.set(sourcePaint);
        chipPaint.setStyle(Paint.Style.FILL);
        chipPaint.clearShadowLayer();
        chipPaint.setUnderlineText(false);
        chipPaint.setStrikeThruText(false);
        chipPaint.setTextSize(chipTextSize);
        chipPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        chipPaint.setColor(colors.textColor);

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(colors.backgroundColor);

        float strokeWidth = Math.max(1f, chipTextSize * 0.06f);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(strokeWidth);
        borderPaint.setColor(colors.borderColor);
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
        configurePaints(text, end, paint);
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
        configurePaints(text, end, paint);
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

        float halfStroke = borderPaint.getStrokeWidth() / 2f;
        borderRect.set(
                pillRect.left + halfStroke,
                pillRect.top + halfStroke,
                pillRect.right - halfStroke,
                pillRect.bottom - halfStroke
        );
        float borderRadius = Math.max(0f, radius - halfStroke);
        canvas.drawRoundRect(borderRect, borderRadius, borderRadius, borderPaint);

        float textBaseline = midY - (chipFm.ascent + chipFm.descent) / 2f;
        canvas.drawText(label, x + padX, textBaseline, chipPaint);
    }
}
