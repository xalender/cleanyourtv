package com.gathin.tvhome;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The owner's own remote mappings, kept on the TV instead of in config.xml. RemoteButtonsActivity saves
 * "scan:379:org.smarttube.beta" lines under {@link #PREFS_KEY}; Config merges them over config.xml (and a
 * theme's config.json) on every load, and the accessibility helper re-reads them when they change, so a
 * button can be remapped from the couch with no rebuild and no ADB.
 *
 * <p>The entry formats are the ones config.xml's app_keys already uses: "scan:&lt;code&gt;:&lt;target&gt;"
 * or "&lt;keycode or KEYCODE_NAME&gt;:&lt;target&gt;", the target being a package, "input:&lt;id&gt;", an
 * action word (back, home, ..., ignore) or empty. An empty target is a tombstone: that button stops opening
 * anything even while config.xml still maps it, and the press goes on to the TV as it would with no mapping.
 *
 * <p>Pure Java, no Android types, so the JVM tests cover the merge, the parsing and the tombstones.
 */
final class RemoteButtonMap {

    /** SharedPreferences key in Config.SETTINGS_NAME: the saved lines, one entry per line. */
    static final String PREFS_KEY = "app_keys_own";

    private RemoteButtonMap() {
    }

    /** The saved entries, trimmed and without blank lines. */
    static List<String> parse(String stored) {
        List<String> entries = new ArrayList<>();
        if (stored == null) return entries;
        for (String line : stored.split("\n")) {
            String entry = line.trim();
            if (!entry.isEmpty()) entries.add(entry);
        }
        return entries;
    }

    /** The saved entries as one string, the way {@link #parse(String)} reads it back. */
    static String join(List<String> entries) {
        StringBuilder out = new StringBuilder();
        for (String entry : entries) {
            if (out.length() > 0) out.append('\n');
            out.append(entry);
        }
        return out.toString();
    }

    /**
     * The button an entry maps: "scan:379" for a scancode entry, "190" or "KEYCODE_BUTTON_3" for a keycode
     * one; "" when the entry is not a mapping (no colon, unknown shape). A "hold:" or "front:" prefix names
     * the same button, so the owner's entry replaces those variants too.
     */
    static String button(String entry) {
        String text = strip(entry);
        if (text == null || text.isEmpty()) return "";
        String[] parts = text.split(":", 3);
        if (parts.length < 2) return "";
        String key = parts[0].trim();
        if ("scan".equals(key)) {
            if (parts.length != 3) return "";
            String code = parts[1].trim();
            if (!number(code)) return "";
            return "scan:" + Integer.parseInt(code);
        }
        return key;
    }

    /** The target an entry opens: a package, "input:...", an action word, or "" for a tombstone; null if unreadable. */
    static String target(String entry) {
        String text = strip(entry);
        if (text == null || text.isEmpty()) return null;
        String[] parts = text.split(":", 3);
        if ("scan".equals(parts[0].trim())) {
            // "scan:379" alone is not a mapping: a scancode entry without its target is unreadable, and must
            // not be read as a keycode one.
            return parts.length == 3 ? parts[2].trim() : null;
        }
        return parts.length == 2 ? parts[1].trim() : null;
    }

    /** The entry for a button and a target; an empty target writes the tombstone. */
    static String entry(String button, String target) {
        return button + ":" + target;
    }

    /**
     * The theme's and config.xml's entries with the owner's own ones laid over them: every base entry for a
     * button the owner saved is dropped (its "hold:" and "front:" variants too), and the saved entries go
     * last, so they win. An empty saved set leaves the base list untouched.
     */
    static List<String> merge(List<String> base, String stored) {
        List<String> own = parse(stored);
        if (own.isEmpty()) return base;
        Map<String, Boolean> replaced = new LinkedHashMap<>();
        for (String entry : own) {
            String button = button(entry);
            if (!button.isEmpty()) replaced.put(button, Boolean.TRUE);
        }
        List<String> merged = new ArrayList<>();
        for (String entry : base) {
            String button = button(entry);
            if (!button.isEmpty() && replaced.containsKey(button)) continue;
            merged.add(entry);
        }
        merged.addAll(own);
        return merged;
    }

    /**
     * A button's tap target, in the order the launcher lists them: the plain entries only, since a "hold:" or
     * "front:" variant is the same button's other action and must not hide the tap one. Tombstones come back
     * with an empty target, so the screen can show the button as unassigned.
     */
    static Map<String, String> mappings(List<String> appKeys) {
        Map<String, String> out = new LinkedHashMap<>();
        if (appKeys == null) return out;
        for (String entry : appKeys) {
            if (prefixed(entry)) continue;
            String button = button(entry);
            if (button.isEmpty()) continue;
            String target = target(entry);
            if (target == null) continue;
            out.put(button, target);
        }
        return out;
    }

    /** The scancode of a "scan:N" button; -1 for a keycode button. */
    static int scancode(String button) {
        if (button == null || !button.startsWith("scan:")) return -1;
        try {
            return Integer.parseInt(button.substring("scan:".length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean prefixed(String entry) {
        if (entry == null) return false;
        String text = entry.trim();
        return text.startsWith("hold:") || text.startsWith("front:");
    }

    /** The entry without its "hold:" or "front:" prefix. */
    private static String strip(String entry) {
        if (entry == null) return null;
        String text = entry.trim();
        if (text.startsWith("hold:")) text = text.substring("hold:".length()).trim();
        if (text.startsWith("front:")) text = text.substring("front:".length()).trim();
        return text;
    }

    private static boolean number(String text) {
        if (text.isEmpty() || text.length() > 6) return false;
        for (int i = 0; i < text.length(); i++) if (!Character.isDigit(text.charAt(i))) return false;
        return true;
    }
}
