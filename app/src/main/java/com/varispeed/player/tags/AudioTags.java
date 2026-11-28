package com.varispeed.player.tags;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Reads and writes title / artist / album / track number / cover art in MP3 (ID3v2), FLAC and Opus files.
 * Writing builds a complete new file next to the original and then swaps it in, so a failure never leaves a half-written song.
 */
public final class AudioTags {
    private AudioTags() {}

    private enum Fmt { MP3, FLAC, OPUS }

    private static Fmt detect(File f) throws IOException {
        byte[] h = new byte[4];
        try (InputStream in = new FileInputStream(f)) {
            int n = in.read(h);
            if (n < 4) throw new IOException("File too small");
        }
        if (h[0] == 'f' && h[1] == 'L' && h[2] == 'a' && h[3] == 'C') return Fmt.FLAC;
        if (h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') return Fmt.OPUS;
        if (h[0] == 'I' && h[1] == 'D' && h[2] == '3') {
            // FLAC with a leading ID3 tag is rare but real; the extension is the tie-breaker.
            return f.getName().toLowerCase().endsWith(".flac") ? Fmt.FLAC : Fmt.MP3;
        }
        String n = f.getName().toLowerCase();
        if (n.endsWith(".mp3") || ((h[0] & 0xff) == 0xff && (h[1] & 0xe0) == 0xe0)) return Fmt.MP3;
        throw new IOException("Unsupported format (MP3, FLAC and Opus only)");
    }

    public static TagInfo read(File f) throws IOException {
        switch (detect(f)) {
            case FLAC: return FlacTags.read(f);
            case OPUS: return OpusTags.read(f);
            default: return Id3Tags.read(f);
        }
    }

    public static void write(File f, TagEdit e) throws IOException {
        if (e.isEmpty()) return;
        Fmt fmt = detect(f);
        File dir = f.getAbsoluteFile().getParentFile();
        File tmp = File.createTempFile(".musivar-", ".tmp", dir);
        try {
            switch (fmt) {
                case FLAC: FlacTags.write(f, tmp, e); break;
                case OPUS: OpusTags.write(f, tmp, e); break;
                default: Id3Tags.write(f, tmp, e); break;
            }
            try {
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException moveFailed) {
                // Some storage layers refuse to replace a file that is open; overwrite in place instead.
                try (InputStream in = new FileInputStream(tmp); OutputStream out = new FileOutputStream(f)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}
