package com.osiris.emu.nativeport;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * A game that has a native Android port inside Osiris (no Wine, no Box64): the port's profile, and where its files live.
 *
 * <p>The layout follows Re:3 Recom, which Osiris's native runtime comes from:
 * <ul>
 *   <li>game data (imported from a .zip): {@code Android/data/<package>/files/native/<id>/game}, on the volume with the most free space;</li>
 *   <li>runtime files and the JIT cache: {@code Android/data/<package>/files/native/<id>/user};</li>
 *   <li>saves: {@code Android/media/<package>/saves/<id>}, with a {@code .nomedia} beside it, so they are reachable from a file
 *       manager and survive clearing the app's data. Without a media directory they fall back to {@code user/steam_saves}.</li>
 * </ul>
 */
public final class NativePort {

    /** Resident Evil 3 / Biohazard RE:3, PC (Steam, DirectX 11, non-RT branch). */
    public static final NativePort RE3 = new NativePort("re3", "Resident Evil 3", "re3.exe", "re_chunk_000.pak");

    /** The ports Osiris carries a native runtime for. */
    public static final List<NativePort> ALL = java.util.Collections.singletonList(RE3);

    public final String id;
    public final String title;
    /** The two files that tell a complete copy of the game: its program and its main data pack. */
    public final String mainExe;
    public final String mainPak;

    /** A PC game with no native runtime (it is started through Osiris's Wine library): any zip, nothing in particular to check for. */
    public static NativePort custom(String slug, String title) {
        return new NativePort(slug, title, null, null);
    }

    /** True for a profile made by [custom]: the game's folder is {@code files/games/<id>} and any non-empty folder counts as complete. */
    public boolean isCustom() { return mainExe == null; }

    private String sub() { return isCustom() ? "games/" + id : "native/" + id + "/game"; }

    private NativePort(String id, String title, String mainExe, String mainPak) {
        this.id = id;
        this.title = title;
        this.mainExe = mainExe;
        this.mainPak = mainPak;
    }

    public static NativePort byId(String id) {
        for (NativePort p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    /** Whether this build of Osiris has the native runtime (libre3main.so is only built when its dependencies were prepared). */
    public static boolean runtimeAvailable(Context ctx) {
        File lib = new File(ctx.getApplicationInfo().nativeLibraryDir, "libre3main.so");
        return lib.isFile();
    }

    // ---- where things live -------------------------------------------------------------------------------------------

    /** Every mounted app-specific data directory: internal storage and removable SD cards. */
    @SuppressWarnings("deprecation")
    private static List<File> externalFilesDirs(Context ctx) {
        List<File> out = new ArrayList<>();
        File[] ext = ctx.getExternalFilesDirs(null);
        if (ext != null) {
            for (File f : ext) {
                if (f != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(f))) out.add(f);
            }
        }
        if (out.isEmpty()) {
            File def = ctx.getExternalFilesDir(null);
            if (def != null) out.add(def);
        }
        return out;
    }

    /** Every place the game data may be: {@code Android/data/<package>/files/native/<id>/game} on each mounted volume. */
    public List<File> importDirs(Context ctx) {
        List<File> out = new ArrayList<>();
        for (File base : externalFilesDirs(ctx)) out.add(new File(base, sub()));
        return out;
    }

    /** Where a new import goes: the mounted volume with the most free space (the data packs are large). */
    public File bestImportDir(Context ctx) {
        List<File> dirs = importDirs(ctx);
        File best = dirs.get(0);
        long bestFree = freeBytes(best);
        for (int i = 1; i < dirs.size(); i++) {
            long free = freeBytes(dirs.get(i));
            if (free > bestFree) { best = dirs.get(i); bestFree = free; }
        }
        return best;
    }

    /** The folder holding an installed copy of the game, or where one would be imported to. */
    public File gameDir(Context ctx) {
        for (File d : importDirs(ctx)) if (installed(d)) return d;
        return bestImportDir(ctx);
    }

    public boolean isInstalled(Context ctx) {
        for (File d : importDirs(ctx)) if (installed(d)) return true;
        return false;
    }

    /** Runtime files, JIT cache and logs: always on the primary volume. */
    public File userDir(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        File d = new File(base, "native/" + id + "/user");
        d.mkdirs();
        return d;
    }

    public File jitCacheDir(Context ctx) { return new File(userDir(ctx), "jit_cache"); }

    /**
     * Saves: {@code Android/media/<package>/saves/<id>}, with a {@code .nomedia} in the media directory so galleries skip it.
     * Falls back to {@code user/steam_saves} when there is no mounted media directory.
     */
    @SuppressWarnings("deprecation")
    public File saveDir(Context ctx) {
        File[] media = ctx.getExternalMediaDirs();
        if (media != null && media.length > 0 && media[0] != null
                && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(media[0]))) {
            File s = new File(new File(media[0], "saves"), id);
            s.mkdirs();
            try { new File(media[0], ".nomedia").createNewFile(); } catch (Exception ignored) { }
            return s;
        }
        File fallback = new File(userDir(ctx), "steam_saves");
        fallback.mkdirs();
        return fallback;
    }

    // ---- checks ------------------------------------------------------------------------------------------------------

    private static boolean hasFileCI(File dir, String want) {
        if (dir == null || !dir.isDirectory()) return false;
        if (new File(dir, want).isFile()) return true;
        File[] list = dir.listFiles();
        if (list == null) return false;
        for (File f : list) if (f.isFile() && f.getName().equalsIgnoreCase(want)) return true;
        return false;
    }

    /** True when [dir] holds a complete copy: the program and the main data pack. */
    public boolean installed(File dir) {
        if (isCustom()) {
            String[] any = dir == null ? null : dir.list();
            return any != null && any.length > 0;
        }
        return hasFileCI(dir, mainExe) && hasFileCI(dir, mainPak);
    }

    /** Every PC game imported without a native runtime, on every mounted volume: {@code Android/data/<package>/files/games/<slug>}. */
    public static List<NativePort> importedGames(Context ctx) {
        List<NativePort> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (File base : externalFilesDirs(ctx)) {
            File[] dirs = new File(base, "games").listFiles();
            if (dirs == null) continue;
            for (File d : dirs) {
                if (d.isDirectory() && seen.add(d.getName())) out.add(custom(d.getName(), d.getName().replace('_', ' ')));
            }
        }
        java.util.Collections.sort(out, (a, b) -> a.title.compareToIgnoreCase(b.title));
        return out;
    }

    /** A folder name made from what the player called the file: letters, digits, spaces, dots, dashes; never empty. */
    public static String slugOf(String name) {
        String n = name == null ? "" : name;
        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) n = n.substring(0, n.length() - 4);
        n = n.replaceAll("[^\\p{L}\\p{N} ._-]", "_").trim();
        while (n.startsWith(".")) n = n.substring(1);
        return n.isEmpty() ? "game" : (n.length() > 80 ? n.substring(0, 80) : n);
    }

    public static long freeBytes(File dir) {
        try {
            dir.mkdirs();
            return new StatFs(dir.getAbsolutePath()).getAvailableBytes();
        } catch (Exception e) {
            return 0L;
        }
    }

    /** Size of everything below [f]. */
    public static long sizeOf(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        File[] list = f.listFiles();
        if (list == null) return 0L;
        long s = 0L;
        for (File c : list) s += sizeOf(c);
        return s;
    }

    /** Removes the imported game data (not the saves, which live in Android/media). */
    public void deleteGame(Context ctx) {
        for (File d : importDirs(ctx)) deleteRecursive(d);
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] list = f.listFiles();
        if (list != null) for (File c : list) deleteRecursive(c);
        f.delete();
    }

    /** Short description of where a path is, for the screen: relative to the storage root. */
    public static String shortPath(File f) {
        String p = f.getAbsolutePath();
        int i = p.indexOf("/Android/");
        return i >= 0 ? p.substring(i + 1) : p;
    }
}
