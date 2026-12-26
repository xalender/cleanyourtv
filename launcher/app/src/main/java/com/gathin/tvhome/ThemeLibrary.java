package com.gathin.tvhome;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Fork only: themes kept on the TV, chosen in Launcher settings without a computer.
 *
 * <p>A theme is a folder {@code themes/<name>/} under the launcher's external files directory holding
 * the same files tools/theme.sh pushes: config.json and, optionally, wallpaper.jpg or a wallpapers/
 * collection. Picking one copies it over the active files (config.json, wallpaper.jpg, wallpapers/),
 * which is exactly where Config reads a theme pushed from a computer, and writes a fresh theme_revision
 * so the on-TV choices a push clears go too. Picking "No theme" removes the overlay and Home is back on
 * config.xml.
 *
 * <p>The dock is not part of what a theme may change here: Config.load ignores dock_apps from the
 * overlay, so the dock always comes from config.xml (this fork's Siragon apps).
 */
final class ThemeLibrary {
    /** Subdirectory of Config.dir holding one folder per theme. */
    static final String DIR = "themes";
    /** Theme names are folder names: letters, digits, '.', '_' and '-', never a leading dot. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9_.-]*");

    private ThemeLibrary() {}

    static File dir(Context ctx) {
        File base = Config.dir(ctx);
        return base == null ? null : new File(base, DIR);
    }

    /** The themes on the TV, by name: folders under themes/ that hold a config.json. */
    static List<String> names(Context ctx) {
        File dir = dir(ctx);
        File[] folders = dir == null ? null : dir.listFiles(File::isDirectory);
        List<String> names = new ArrayList<>();
        if (folders != null) {
            for (File folder : folders) {
                String name = folder.getName();
                if (NAME.matcher(name).matches() && new File(folder, Config.FILE_NAME).isFile()) {
                    names.add(name);
                }
            }
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** True while some overlay (a library theme or one pushed from a computer) is active. */
    static boolean hasOverlay(Context ctx) {
        File base = Config.dir(ctx);
        return base != null && new File(base, Config.FILE_NAME).isFile();
    }

    /** The library theme whose config.json is the active overlay, or "" (none, or one pushed from a PC). */
    static String active(Context ctx) {
        File base = Config.dir(ctx);
        File overlay = base == null ? null : new File(base, Config.FILE_NAME);
        if (overlay == null || !overlay.isFile()) return "";
        byte[] current = bytes(overlay);
        if (current == null) return "";
        for (String name : names(ctx)) {
            byte[] candidate = bytes(new File(new File(base, DIR), name + File.separator + Config.FILE_NAME));
            if (candidate != null && java.util.Arrays.equals(current, candidate)) return name;
        }
        return "";
    }

    /**
     * Make {@code name} the theme Home shows, or remove the overlay when it is empty. Returns false when
     * the files could not be written (no external storage, or the theme is gone); the previous files are
     * then left as they were as far as this can tell.
     */
    static boolean apply(Context ctx, String name) {
        File base = Config.dir(ctx);
        if (base == null) return false;
        String wanted = name == null ? "" : name.trim();
        File src = null;
        if (!wanted.isEmpty()) {
            if (!NAME.matcher(wanted).matches()) return false;
            src = new File(new File(base, DIR), wanted);
            if (!new File(src, Config.FILE_NAME).isFile()) return false;
        }
        clearActive(base);
        if (src != null) {
            if (!copy(new File(src, Config.FILE_NAME), new File(base, Config.FILE_NAME))) return false;
            File wallpaper = new File(src, Config.WALLPAPER_NAME);
            if (wallpaper.isFile()) copy(wallpaper, new File(base, Config.WALLPAPER_NAME));
            File wallpapers = new File(src, "wallpapers");
            File[] pictures = wallpapers.isDirectory() ? wallpapers.listFiles(File::isFile) : null;
            if (pictures != null) {
                File target = new File(base, "wallpapers");
                if (!target.isDirectory() && !target.mkdirs()) return false;
                for (File picture : pictures) {
                    String file = picture.getName();
                    if (ThemeFiles.collectionImage(file) || WallpaperCaptions.FILE_NAME.equals(file)) {
                        copy(picture, new File(target, file));
                    }
                }
            }
        }
        // A new revision token: Config.syncThemeChoices then clears the on-TV layout and motion choices,
        // the same as after a theme pushed from a computer (tools/theme.sh).
        File revision = new File(base, "theme_revision");
        try (OutputStream out = new FileOutputStream(revision)) {
            out.write(("library:" + wanted + ":" + System.currentTimeMillis()).getBytes(StandardCharsets.US_ASCII));
        } catch (IOException ignored) {
            // The config.json stamp still changes on a different theme; only a same-file pick keeps choices.
        }
        return true;
    }

    /** Remove what theme.sh would remove: the overlay, its single wallpaper and its collection. */
    private static void clearActive(File base) {
        new File(base, Config.FILE_NAME).delete();
        new File(base, Config.WALLPAPER_NAME).delete();
        new File(base, "theme_revision").delete();
        File wallpapers = new File(base, "wallpapers");
        File[] files = wallpapers.isDirectory() ? wallpapers.listFiles() : null;
        if (files != null) for (File file : files) if (file.isFile()) file.delete();
        wallpapers.delete();
    }

    private static boolean copy(File src, File dst) {
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static byte[] bytes(File file) {
        if (!file.isFile() || file.length() > 64 * 1024) return null;
        try (InputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int n = 0, r;
            while (n < data.length && (r = in.read(data, n, data.length - n)) > 0) n += r;
            return n == data.length ? data : java.util.Arrays.copyOf(data, n);
        } catch (IOException e) {
            return null;
        }
    }
}
