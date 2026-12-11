package app.watchlater.morphe.extension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import app.watchlater.morphe.extension.WatchLaterSkipChipSpan.ChipColors;

public class WatchLaterSkipChipSpanTest {

    @Test
    public void isLightColorHandlesTransparentAndThemeTextColors() {
        assertFalse(WatchLaterSkipChipSpan.isLightColor(0x00000000));
        assertFalse(WatchLaterSkipChipSpan.isLightColor(0x00FFFFFF));
        assertFalse(WatchLaterSkipChipSpan.isLightColor(0xFF000000));
        assertFalse(WatchLaterSkipChipSpan.isLightColor(0xFF333333));
        assertFalse(WatchLaterSkipChipSpan.isLightColor(0xFF0F0F0F));

        assertTrue(WatchLaterSkipChipSpan.isLightColor(0xFFFFFFFF));
        assertTrue(WatchLaterSkipChipSpan.isLightColor(0xFFF1F1F1));
    }

    @Test
    public void resolveColorsUsesOpaqueHighContrastPalettesForAllSkipTiers() {
        int[] tiers = new int[] {0, 1, 2, 3, 4, 5};
        for (int skipsLeft : tiers) {
            ChipColors dark = WatchLaterSkipChipSpan.resolveColors(skipsLeft, true);
            assertEquals(0xFF, (dark.backgroundColor >>> 24) & 0xFF);
            assertEquals(0xFF, (dark.borderColor >>> 24) & 0xFF);
            assertEquals(0xFF, (dark.textColor >>> 24) & 0xFF);
            assertFalse("Dark mode background should stay dark for skipsLeft=" + skipsLeft,
                    WatchLaterSkipChipSpan.isLightColor(dark.backgroundColor));
            assertTrue("Dark mode text should stay bright for skipsLeft=" + skipsLeft,
                    WatchLaterSkipChipSpan.isLightColor(dark.textColor));

            ChipColors light = WatchLaterSkipChipSpan.resolveColors(skipsLeft, false);
            assertEquals(0xFF, (light.backgroundColor >>> 24) & 0xFF);
            assertEquals(0xFF, (light.borderColor >>> 24) & 0xFF);
            assertEquals(0xFF, (light.textColor >>> 24) & 0xFF);
            assertTrue("Light mode background should stay light for skipsLeft=" + skipsLeft,
                    WatchLaterSkipChipSpan.isLightColor(light.backgroundColor));
            assertFalse("Light mode text should stay dark for skipsLeft=" + skipsLeft,
                    WatchLaterSkipChipSpan.isLightColor(light.textColor));
        }
    }
}
