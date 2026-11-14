package com.gathin.tvhome;

/**
 * The night filter: the arithmetic behind the amber layer that fades in as the sun goes down, with no
 * Android types, so the JVM tests cover the whole curve. The layer is the one NightGlowService draws over
 * every app; the times come from {@link Sun} through {@link WallpaperMood#sun}, computed offline from
 * config.xml's latitude and longitude.
 *
 * <p>The curve, all in local minutes of the day:
 * <ul>
 *   <li>day: nothing;</li>
 *   <li>evening: from {@link #LEAD} minutes before sunset to the ramp's end, a smooth climb from 0 to the
 *       chosen strength, so it comes in "little by little" as the light goes;</li>
 *   <li>night: full strength until the morning fade;</li>
 *   <li>morning: smooth decay from {@link #MORNING} minutes before sunrise to {@link #FADE} minutes after it.</li>
 * </ul>
 */
final class NightGlow {

    static final int DAY = 24 * 60;

    /** The climb starts this many minutes before sunset: at sunset the light is already going. */
    static final int LEAD = 20;
    /** From sunset, the climb reaches full strength after this many minutes (the default). */
    static final int DEFAULT_RAMP = 120;
    static final int MAX_RAMP = 240;
    /** The morning fade starts this long before sunrise and is over this long after it. */
    static final int MORNING = 60;
    static final int FADE = 30;

    /** The chosen strength is a share of this amber; 30 % of it is a warm picture, not an orange one. */
    static final int DEFAULT_PERCENT = 30;
    static final int MIN_PERCENT = 10;
    static final int MAX_PERCENT = 60;

    /** The layer's colour, with the alpha added by {@link #color}: warm amber, no blue to speak of. */
    static final int AMBER_RGB = 0xFFAA50;

    private NightGlow() {
    }

    /** The owner's choices, clamped to what the screen offers. */
    static final class Settings {
        boolean on = true;
        int percent = DEFAULT_PERCENT;
        /** Minutes from sunset to full strength. */
        int rampMinutes = DEFAULT_RAMP;
        String latitude = "";
        String longitude = "";

        Settings clamped() {
            percent = clamp(percent, MIN_PERCENT, MAX_PERCENT);
            rampMinutes = clamp(rampMinutes, 0, MAX_RAMP);
            if (latitude == null) latitude = "";
            if (longitude == null) longitude = "";
            return this;
        }
    }

    /**
     * How much of the filter applies at this minute, 0 to 1. {@code sunrise} and {@code sunset} are minutes
     * of the day; a ramp of 0 puts the full strength exactly at sunset.
     */
    static double strength(int minute, int sunrise, int sunset, int rampMinutes) {
        int start = wrap(sunset - LEAD);
        int full = wrap(sunset + Math.max(0, rampMinutes));
        int fadeStart = wrap(sunrise - MORNING);
        int fadeEnd = wrap(sunrise + FADE);
        if (inWindow(start, full, minute)) return smooth(progress(minute, start, full));
        if (inWindow(fadeStart, fadeEnd, minute)) return 1 - smooth(progress(minute, fadeStart, fadeEnd));
        if (inWindow(full, fadeStart, minute)) return 1;
        return 0;
    }

    /** The layer's ARGB colour for a strength and the chosen percentage; alpha 0 means no layer at all. */
    static int color(double strength, int percent) {
        double share = clamp(strength, 0, 1) * clamp(percent, 0, MAX_PERCENT) / 100.0;
        int alpha = (int) Math.round(share * 255);
        if (alpha <= 0) return 0;
        return alpha << 24 | AMBER_RGB;
    }

    /** True from start up to, not including, end; a window may run past midnight. start == end is never on. */
    static boolean inWindow(int start, int end, int minute) {
        if (start == end) return false;
        return start < end ? minute >= start && minute < end : minute >= start || minute < end;
    }

    static int wrap(int minute) {
        return ((minute % DAY) + DAY) % DAY;
    }

    static int clamp(int value, int lo, int hi) {
        return Math.max(lo, Math.min(hi, value));
    }

    static double clamp(double value, double lo, double hi) {
        return Math.max(lo, Math.min(hi, value));
    }

    /** How far minute is into the window that starts at start and ends at end, 0 to 1. */
    private static double progress(int minute, int start, int end) {
        int length = wrap(end - start);
        if (length <= 0) return 1;
        return clamp(wrap(minute - start) / (double) length, 0, 1);
    }

    /** Smoothstep: no jump at either end of the ramp, which is what keeps it from being noticed. */
    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }
}
