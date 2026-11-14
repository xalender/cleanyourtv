package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The night filter's curve: nothing by day, a smooth climb from before sunset, full at night, gone by morning. */
public class NightGlowTest {

    private static final int SUNRISE = 6 * 60;              // 06:00
    private static final int SUNSET = 18 * 60;              // 18:00
    private static final int RAMP = NightGlow.DEFAULT_RAMP; // 120 minutes

    @Test
    public void nothingDuringTheDay() {
        assertEquals(0.0, NightGlow.strength(12 * 60, SUNRISE, SUNSET, RAMP), 1e-9);
        assertEquals(0.0, NightGlow.strength(SUNSET - NightGlow.LEAD - 1, SUNRISE, SUNSET, RAMP), 1e-9);
    }

    @Test
    public void climbsSmoothlyFromBeforeSunsetToTheRamp() {
        int start = SUNSET - NightGlow.LEAD;
        assertEquals(0.0, NightGlow.strength(start, SUNRISE, SUNSET, RAMP), 1e-9);
        // Halfway through the window (LEAD + ramp), the smoothstep is at about 0.39, not 0.5: the curve is
        // flatter at both ends, which is what makes the change hard to notice.
        assertEquals(0.394, NightGlow.strength(start + RAMP / 2, SUNRISE, SUNSET, RAMP), 0.02);
        assertEquals(1.0, NightGlow.strength(SUNSET + RAMP, SUNRISE, SUNSET, RAMP), 1e-9);
        // Monotonic, so the picture warms a little at a time.
        double previous = -1;
        for (int minute = start; minute <= SUNSET + RAMP; minute++) {
            double strength = NightGlow.strength(minute, SUNRISE, SUNSET, RAMP);
            assertTrue(strength >= previous - 1e-9);
            previous = strength;
        }
    }

    @Test
    public void fullThroughTheNight() {
        assertEquals(1.0, NightGlow.strength(SUNSET + RAMP + 1, SUNRISE, SUNSET, RAMP), 1e-9);
        assertEquals(1.0, NightGlow.strength(23 * 60, SUNRISE, SUNSET, RAMP), 1e-9);
        assertEquals(1.0, NightGlow.strength(3 * 60, SUNRISE, SUNSET, RAMP), 1e-9);
        assertEquals(1.0, NightGlow.strength(SUNRISE - NightGlow.MORNING, SUNRISE, SUNSET, RAMP), 1e-9);
    }

    @Test
    public void fadesOutAfterSunrise() {
        assertEquals(0.259, NightGlow.strength(SUNRISE, SUNRISE, SUNSET, RAMP), 0.03);
        assertEquals(0.0, NightGlow.strength(SUNRISE + NightGlow.FADE, SUNRISE, SUNSET, RAMP), 1e-9);
        assertEquals(0.0, NightGlow.strength(SUNRISE + NightGlow.FADE + 60, SUNRISE, SUNSET, RAMP), 1e-9);
    }

    @Test
    public void aZeroRampPutsFullStrengthAtSunset() {
        assertEquals(1.0, NightGlow.strength(SUNSET, SUNRISE, SUNSET, 0), 1e-9);
        assertEquals(0.0, NightGlow.strength(SUNSET - NightGlow.LEAD, SUNRISE, SUNSET, 0), 1e-9);
    }

    @Test
    public void worksAcrossMidnight() {
        // Caracas in December: sunset around 18:10, but a late place works the wrap-around math.
        int sunset = 23 * 60 + 50;
        int start = sunset - NightGlow.LEAD;
        assertEquals(0.0, NightGlow.strength(start, SUNRISE, sunset, 60), 1e-9);
        assertEquals(0.5, NightGlow.strength(10, SUNRISE, sunset, 60), 0.06);   // 00:10, half-way up
        assertEquals(1.0, NightGlow.strength(2 * 60, SUNRISE, sunset, 60), 1e-9);
    }

    @Test
    public void colorIsAmberWithTheChosenAlpha() {
        int full = NightGlow.color(1.0, 35);
        assertEquals(0x59, full >>> 24);                       // 35 % of 255
        assertEquals(NightGlow.AMBER_RGB, full & 0xFFFFFF);
        assertEquals(0, NightGlow.color(0.0, 35));
        assertEquals(0x99, NightGlow.color(1.0, 60) >>> 24);   // the maximum the screen offers
    }

    @Test
    public void settingsClampWhatIsStored() {
        NightGlow.Settings s = new NightGlow.Settings();
        s.percent = 500;
        s.rampMinutes = -10;
        s.latitude = null;
        s.longitude = "x";
        s.clamped();
        assertEquals(NightGlow.MAX_PERCENT, s.percent);
        assertEquals(0, s.rampMinutes);
        assertEquals("", s.latitude);
        assertEquals("x", s.longitude);
    }
}
