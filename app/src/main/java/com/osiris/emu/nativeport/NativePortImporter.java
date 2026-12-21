package com.osiris.emu.nativeport;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * Unpacks a game's .zip (ZIP and ZIP64, stored or deflated) into its folder under Android/data, reading the archive in place
 * through its file descriptor, so a multi-gigabyte pack is never copied first. Adapted from Re:3 Recom's GameImporter.
 *
 * <p>The archive may hold the game at its top or inside one folder; the folder that holds the port's program is the root.
 * Existing files of the right size are kept, so an interrupted import carries on where it stopped.
 */
public final class NativePortImporter {

    public interface Progress { void update(String file, long done, long total, long bytesPerSecond); }

    public static final class Result {
        public final boolean ok;
        public final String message;
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }

    private final NativePort port;
    private final ContentResolver cr;
    private final File dest;
    private final Progress progress;
    private volatile boolean cancelled;
    private long done, total, t0, lastUi;
    private final byte[] buf = new byte[2 << 20];

    public NativePortImporter(Context ctx, NativePort port, File dest, Progress progress) {
        this.port = port;
        this.cr = ctx.getApplicationContext().getContentResolver();
        this.dest = dest;
        this.progress = progress;
    }

    public void cancel() { cancelled = true; }

    /** Redistributables and installer leftovers the port never reads. */
    static boolean skipped(String rel) {
        String l = rel.toLowerCase(Locale.ROOT).replace('\\', '/');
        return l.startsWith("_commonredist/")
            || l.startsWith("directx/")
            || l.startsWith("dotnet/")
            || l.startsWith("redist/")
            || l.startsWith("__macosx/")
            || l.endsWith(".part")
            || l.equals("installscript.vdf");
    }

    private static final class ZEntry {
        String name;
        int method;
        long compSize, size, localOff;
    }

    /** Imports the archive at [zip] (a document or file address the player picked). */
    public Result importZip(Uri zip) {
        try (ParcelFileDescriptor pfd = cr.openFileDescriptor(zip, "r");
             FileInputStream in = new FileInputStream(pfd.getFileDescriptor())) {
            return extract(in.getChannel());
        } catch (Exception e) {
            return new Result(false, "Could not open the zip: " + e.getMessage());
        }
    }

    private static void readFully(FileChannel ch, long pos, ByteBuffer dst) throws IOException {
        while (dst.hasRemaining()) {
            int n = ch.read(dst, pos);
            if (n < 0) throw new IOException("unexpected end of the zip file");
            pos += n;
        }
    }

    private List<ZEntry> readCentralDirectory(FileChannel ch) throws IOException {
        long fileSize = ch.size();
        if (fileSize < 22) throw new IOException("the file is too small to be a zip");
        int tailLen = (int) Math.min(fileSize, 65557L);
        long tailOff = fileSize - tailLen;
        ByteBuffer tail = ByteBuffer.allocate(tailLen).order(ByteOrder.LITTLE_ENDIAN);
        readFully(ch, tailOff, tail);
        int eocd = -1;
        for (int i = tailLen - 22; i >= 0; i--) {
            if (tail.getInt(i) == 0x06054b50) { eocd = i; break; }
        }
        if (eocd < 0) throw new IOException("this is not a zip file (no central directory)");
        long cdEntries = tail.getShort(eocd + 10) & 0xFFFFL;
        long cdSize = tail.getInt(eocd + 12) & 0xFFFFFFFFL;
        long cdOff = tail.getInt(eocd + 16) & 0xFFFFFFFFL;
        long eocdFileOff = tailOff + eocd;
        if (eocdFileOff >= 20) {
            ByteBuffer loc = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
            readFully(ch, eocdFileOff - 20, loc);
            if (loc.getInt(0) == 0x07064b50) {
                long z64Off = loc.getLong(8);
                ByteBuffer z64 = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN);
                readFully(ch, z64Off, z64);
                if (z64.getInt(0) != 0x06064b50) throw new IOException("invalid ZIP64 header");
                cdEntries = z64.getLong(32);
                cdSize = z64.getLong(40);
                cdOff = z64.getLong(48);
            }
        }
        if (cdSize <= 0 || cdSize > (64L << 20)) throw new IOException("zip directory too large: " + cdSize);
        ByteBuffer cd = ByteBuffer.allocate((int) cdSize).order(ByteOrder.LITTLE_ENDIAN);
        readFully(ch, cdOff, cd);
        List<ZEntry> out = new ArrayList<>((int) Math.min(cdEntries, 4096));
        int p = 0;
        for (long i = 0; i < cdEntries && p + 46 <= cd.capacity(); i++) {
            if (cd.getInt(p) != 0x02014b50) throw new IOException("corrupt zip entry at offset " + p);
            int method = cd.getShort(p + 10) & 0xFFFF;
            long csz = cd.getInt(p + 20) & 0xFFFFFFFFL;
            long usz = cd.getInt(p + 24) & 0xFFFFFFFFL;
            int nlen = cd.getShort(p + 28) & 0xFFFF;
            int elen = cd.getShort(p + 30) & 0xFFFF;
            int clen = cd.getShort(p + 32) & 0xFFFF;
            long loff = cd.getInt(p + 42) & 0xFFFFFFFFL;
            byte[] nb = new byte[nlen];
            cd.position(p + 46);
            cd.get(nb);
            String name = new String(nb, StandardCharsets.UTF_8);
            int ep = p + 46 + nlen, eend = ep + elen;
            while (ep + 4 <= eend) {
                int tag = cd.getShort(ep) & 0xFFFF;
                int sz = cd.getShort(ep + 2) & 0xFFFF;
                ep += 4;
                if (tag == 0x0001 && ep + sz <= eend) {
                    int q = ep;
                    if (usz == 0xFFFFFFFFL && q + 8 <= ep + sz) { usz = cd.getLong(q); q += 8; }
                    if (csz == 0xFFFFFFFFL && q + 8 <= ep + sz) { csz = cd.getLong(q); q += 8; }
                    if (loff == 0xFFFFFFFFL && q + 8 <= ep + sz) { loff = cd.getLong(q); }
                }
                ep += sz;
            }
            p += 46 + nlen + elen + clen;
            if (name.endsWith("/") || name.contains("..") || name.startsWith("/")) continue;
            ZEntry ze = new ZEntry();
            ze.name = name; ze.method = method; ze.compSize = csz; ze.size = usz; ze.localOff = loff;
            out.add(ze);
        }
        return out;
    }

    private InputStream openEntry(final FileChannel ch, ZEntry e) throws IOException {
        ByteBuffer lh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        readFully(ch, e.localOff, lh);
        if (lh.getInt(0) != 0x04034b50) throw new IOException("corrupt zip local header for " + e.name);
        int nlen = lh.getShort(26) & 0xFFFF;
        int elen = lh.getShort(28) & 0xFFFF;
        final long start = e.localOff + 30L + nlen + elen;
        InputStream bounded = new InputStream() {
            long pos = start, rem = e.compSize;
            @Override public int read() throws IOException {
                byte[] b = new byte[1];
                int n = read(b, 0, 1);
                return n < 0 ? -1 : (b[0] & 0xFF);
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (len == 0) return 0;
                if (rem <= 0) return -1;
                int want = (int) Math.min(len, rem);
                int n = ch.read(ByteBuffer.wrap(b, off, want), pos);
                if (n < 0) return -1;
                pos += n; rem -= n;
                return n;
            }
        };
        if (e.method == 0) return bounded;
        if (e.method == 8) {
            final Inflater inf = new Inflater(true);
            return new InflaterInputStream(bounded, inf, 65536) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { inf.end(); }
                }
            };
        }
        throw new IOException("unsupported zip compression (" + e.method + ") for " + e.name);
    }

    private Result extract(FileChannel ch) {
        try {
            List<ZEntry> es = readCentralDirectory(ch);
            String strip = "";
            if (port.isCustom()) {
                // any game: when everything sits inside one folder, that folder is the root
                String top = null;
                boolean same = true;
                for (ZEntry e : es) {
                    String n = e.name.replace('\\', '/');
                    if (skipped(n)) continue;
                    int sl = n.indexOf('/');
                    String first = sl >= 0 ? n.substring(0, sl + 1) : "";
                    if (first.isEmpty() || (top != null && !top.equals(first))) { same = false; break; }
                    top = first;
                }
                if (same && top != null) strip = top;
            } else {
                // the game is at the top of the archive or inside one folder: the folder holding the program is the root
                boolean found = false;
                for (ZEntry e : es) {
                    String n = e.name.replace('\\', '/');
                    int sl = n.lastIndexOf('/');
                    String base = sl >= 0 ? n.substring(sl + 1) : n;
                    if (port.mainExe.equalsIgnoreCase(base) && (!found || n.length() < strip.length() + base.length())) {
                        strip = sl >= 0 ? n.substring(0, sl + 1) : "";
                        found = true;
                    }
                }
            }
            boolean hasExe = false, hasPak = false;
            List<ZEntry> files = new ArrayList<>();
            for (ZEntry e : es) {
                String n = e.name.replace('\\', '/');
                if (!strip.isEmpty()) {
                    if (!n.startsWith(strip)) continue;
                    n = n.substring(strip.length());
                }
                if (n.isEmpty() || skipped(n)) continue;
                e.name = n;
                if (!port.isCustom()) {
                    if (port.mainExe.equalsIgnoreCase(n)) hasExe = true;
                    if (port.mainPak.equalsIgnoreCase(n)) hasPak = true;
                }
                files.add(e);
            }
            if (files.isEmpty()) return new Result(false, "The zip holds no files.");
            if (!port.isCustom() && (!hasExe || !hasPak)) {
                return new Result(false, "This zip does not hold " + port.title + ": " + port.mainExe + " and "
                    + port.mainPak + " were not found at its top or inside one folder.");
            }
            if (!port.isCustom()) files.sort((a, b) -> Integer.compare(port.mainExe.equalsIgnoreCase(a.name) ? 0 : 1, port.mainExe.equalsIgnoreCase(b.name) ? 0 : 1));
            total = 0;
            long need = 0;
            for (ZEntry e : files) {
                total += e.size;
                File f = new File(dest, e.name);
                if (!(f.isFile() && f.length() == e.size)) need += e.size;
            }
            long free = NativePort.freeBytes(dest);
            if (need > free - (500L << 20)) {
                return new Result(false, String.format(Locale.US, "Not enough free storage: %.1f GB needed, %.1f GB free.", need / 1e9, free / 1e9));
            }
            String root = dest.getCanonicalPath() + File.separator;
            t0 = System.nanoTime(); done = 0;
            for (ZEntry e : files) {
                if (cancelled) return new Result(false, "Import cancelled. What was unpacked is kept; import again to carry on.");
                File out = new File(dest, e.name);
                if (!out.getCanonicalPath().startsWith(root)) continue; // never write outside the game's folder
                if (out.isFile() && out.length() == e.size) { done += e.size; tick(e.name); }
                else try (InputStream in = openEntry(ch, e)) { copy(in, out, e.name); }
            }
        } catch (Exception e) {
            return new Result(false, "Import failed: " + e.getMessage());
        }
        if (!port.installed(dest)) return new Result(false, "The import finished but the game is incomplete.");
        return new Result(true, String.format(Locale.US, "%s imported: %.2f GB.", port.title, total / 1e9));
    }

    private void copy(InputStream in, File out, String rel) throws IOException {
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        File part = new File(out.getPath() + ".part");
        try (OutputStream o = new FileOutputStream(part)) {
            int k;
            while ((k = in.read(buf)) > 0) {
                if (cancelled) throw new IOException("cancelled");
                o.write(buf, 0, k); done += k; tick(rel);
            }
        }
        if (!part.renameTo(out)) {
            out.delete();
            if (!part.renameTo(out)) throw new IOException("cannot write " + out.getPath());
        }
    }

    private void tick(String rel) {
        long now = System.nanoTime();
        if (now - lastUi < 200_000_000L && done < total) return;
        lastUi = now;
        double s = (now - t0) / 1e9;
        progress.update(rel, done, total, s > 0.5 ? (long) (done / s) : 0);
    }
}
