package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The owner's own app_keys: parsing, the merge over a theme's entries, and the tombstones. */
public class RemoteButtonMapTest {

    private static final List<String> BASE = Arrays.asList(
            "scan:379:org.smarttube.beta",
            "scan:398:org.videolan.vlc",
            "399:com.spotify.tv.android",
            "hold:scan:400:sleep",
            "front:scan:401:ignore");

    @Test
    public void parsesLinesAndDropsBlanks() {
        assertEquals(Arrays.asList("scan:379:a.b", "400:ignore"),
                RemoteButtonMap.parse(" scan:379:a.b \n\n  400:ignore  \n"));
        assertTrue(RemoteButtonMap.parse(null).isEmpty());
        assertEquals(Arrays.asList("1:a", "2:b"), RemoteButtonMap.parse("1:a\n2:b"));
    }

    @Test
    public void buttonReadsScancodesKeycodesAndPrefixes() {
        assertEquals("scan:379", RemoteButtonMap.button("scan:379:org.smarttube.beta"));
        assertEquals("scan:379", RemoteButtonMap.button("hold:scan:379:org.smarttube.beta"));
        assertEquals("scan:379", RemoteButtonMap.button("front:scan:379:org.smarttube.beta"));
        assertEquals("190", RemoteButtonMap.button("190:com.google.android.youtube.tv"));
        assertEquals("KEYCODE_BUTTON_3", RemoteButtonMap.button("KEYCODE_BUTTON_3:com.google.android.youtube.tv"));
        assertEquals("scan:379", RemoteButtonMap.button("scan:379:"));
        assertEquals("", RemoteButtonMap.button("scan:379"));
        assertEquals("", RemoteButtonMap.button("scan:x:com.spotify.tv.android"));
        assertEquals("", RemoteButtonMap.button("nothing"));
        assertEquals("", RemoteButtonMap.button(null));
    }

    @Test
    public void targetReadsTheSameShapes() {
        assertEquals("org.smarttube.beta", RemoteButtonMap.target("scan:379:org.smarttube.beta"));
        assertEquals("com.spotify.tv.android", RemoteButtonMap.target("hold:399:com.spotify.tv.android"));
        assertEquals("", RemoteButtonMap.target("scan:379:"));
        assertEquals("inputs", RemoteButtonMap.target("190:inputs"));
        assertEquals("input:com.tcl.tvinput/x", RemoteButtonMap.target("scan:227:input:com.tcl.tvinput/x"));
        assertEquals(null, RemoteButtonMap.target("scan:379"));
    }

    @Test
    public void entryRoundTrips() {
        String entry = RemoteButtonMap.entry("scan:379", "org.smarttube.beta");
        assertEquals("scan:379:org.smarttube.beta", entry);
        assertEquals("scan:379", RemoteButtonMap.button(entry));
        assertEquals("org.smarttube.beta", RemoteButtonMap.target(entry));
        assertEquals("scan:379:", RemoteButtonMap.entry("scan:379", ""));
    }

    @Test
    public void noOwnEntriesLeavesTheThemeAlone() {
        assertEquals(BASE, RemoteButtonMap.merge(BASE, ""));
        assertEquals(BASE, RemoteButtonMap.merge(BASE, null));
    }

    @Test
    public void anOwnEntryReplacesTheButtonAndItsHoldAndFrontVariants() {
        List<String> merged = RemoteButtonMap.merge(BASE, "scan:400:tv.pluto.android\nscan:401:com.spotify.tv.android");
        assertTrue(merged.contains("scan:400:tv.pluto.android"));
        assertTrue(merged.contains("scan:401:com.spotify.tv.android"));
        assertFalse(merged.contains("hold:scan:400:sleep"));
        assertFalse(merged.contains("front:401:ignore"));
        // The buttons nobody touched keep the theme's entry.
        assertTrue(merged.contains("scan:379:org.smarttube.beta"));
        assertTrue(merged.contains("scan:398:org.videolan.vlc"));
    }

    @Test
    public void aTombstoneUnmapsAButtonTheThemeStillMaps() {
        List<String> merged = RemoteButtonMap.merge(BASE, "scan:379:");
        assertFalse(merged.contains("scan:379:org.smarttube.beta"));
        assertTrue(merged.contains("scan:379:"));
        // Parseable, but with no target, so the helpers skip it and the key goes on to the TV.
        assertEquals("scan:379", RemoteButtonMap.button(merged.get(merged.size() - 1)));
        assertEquals("", RemoteButtonMap.target(merged.get(merged.size() - 1)));
    }

    @Test
    public void ownEntriesGoLastSoTheyWin() {
        List<String> merged = RemoteButtonMap.merge(Collections.singletonList("scan:379:a.b"), "scan:379:c.d");
        assertEquals(1, merged.size());
        assertEquals("scan:379:c.d", merged.get(0));
    }

    @Test
    public void mappingsShowsTapTargetsOnlyAndKeepsTombstones() {
        Map<String, String> mappings = RemoteButtonMap.mappings(RemoteButtonMap.merge(BASE, "scan:379:"));
        assertEquals("", mappings.get("scan:379"));
        assertEquals("com.spotify.tv.android", mappings.get("399"));
        assertFalse(mappings.containsKey("scan:400"));       // only its hold entry exists
        assertFalse(mappings.containsKey("scan:401"));       // only its front entry exists
    }

    @Test
    public void scancodeOnlyForScanButtons() {
        assertEquals(379, RemoteButtonMap.scancode("scan:379"));
        assertEquals(-1, RemoteButtonMap.scancode("190"));
        assertEquals(-1, RemoteButtonMap.scancode("KEYCODE_BUTTON_3"));
    }
}
