package com.varispeed.player.tags;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Ogg Opus: rewrites the OpusTags packet, repaginates it, and renumbers/re-checksums the audio pages after it. */
final class OpusTags {
    private static final int[] CRC = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            int r = i << 24;
            for (int k = 0; k < 8; k++) r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04c11db7 : r << 1;
            CRC[i] = r;
        }
    }

    static final class Page {
        int type; long granule; int serial, seq;
        int[] lacing; byte[] body;
    }

    static Page readPage(InputStream in) throws IOException {
        byte[] h = new byte[27];
        int first = in.read();
        if (first < 0) return null;
        h[0] = (byte) first;
        FlacTags.readFully(in, h, 1, 26);
        if (h[0] != 'O' || h[1] != 'g' || h[2] != 'g' || h[3] != 'S') throw new IOException("Broken Ogg page");
        Page p = new Page();
        p.type = h[5] & 0xff;
        long g = 0;
        for (int i = 7; i >= 0; i--) g = (g << 8) | (h[6 + i] & 0xff);
        p.granule = g;
        p.serial = Vorbis.le32(h, 14);
        p.seq = Vorbis.le32(h, 18);
        int n = h[26] & 0xff;
        byte[] seg = new byte[n];
        FlacTags.readFully(in, seg, 0, n);
        p.lacing = new int[n];
        int total = 0;
        for (int i = 0; i < n; i++) { p.lacing[i] = seg[i] & 0xff; total += p.lacing[i]; }
        p.body = new byte[total];
        FlacTags.readFully(in, p.body, 0, total);
        return p;
    }

    static void writePage(OutputStream out, Page p) throws IOException {
        int n = p.lacing.length;
        byte[] b = new byte[27 + n + p.body.length];
        b[0] = 'O'; b[1] = 'g'; b[2] = 'g'; b[3] = 'S';
        b[5] = (byte) p.type;
        for (int i = 0; i < 8; i++) b[6 + i] = (byte) (p.granule >>> (8 * i));
        for (int i = 0; i < 4; i++) { b[14 + i] = (byte) (p.serial >>> (8 * i)); b[18 + i] = (byte) (p.seq >>> (8 * i)); }
        b[26] = (byte) n;
        for (int i = 0; i < n; i++) b[27 + i] = (byte) p.lacing[i];
        System.arraycopy(p.body, 0, b, 27 + n, p.body.length);
        int crc = 0;
        for (byte x : b) crc = (crc << 8) ^ CRC[((crc >>> 24) & 0xff) ^ (x & 0xff)];
        for (int i = 0; i < 4; i++) b[22 + i] = (byte) (crc >>> (8 * i));
        out.write(b);
    }

    /** Reads the two header pages; returns the OpusTags packet and (optionally) the first page. */
    private static byte[] readTagPacket(InputStream in, Page[] first, int[] oldPages) throws IOException {
        Page head = readPage(in);
        if (head == null || head.body.length < 8 || !new String(head.body, 0, 8, StandardCharsets.US_ASCII).equals("OpusHead")) {
            throw new IOException("Not an Opus file");
        }
        first[0] = head;
        ByteArrayOutputStream pkt = new ByteArrayOutputStream();
        boolean done = false;
        int pages = 0;
        while (!done) {
            Page p = readPage(in);
            if (p == null) throw new IOException("Truncated Opus headers");
            if (p.serial != head.serial) throw new IOException("Unsupported Ogg layout");
            pages++;
            int off = 0;
            for (int i = 0; i < p.lacing.length; i++) {
                pkt.write(p.body, off, p.lacing[i]);
                off += p.lacing[i];
                if (p.lacing[i] < 255) {
                    if (i != p.lacing.length - 1) throw new IOException("Unsupported Ogg layout (audio shares the tag page)");
                    done = true;
                }
            }
        }
        oldPages[0] = pages;
        return pkt.toByteArray();
    }

    static TagInfo read(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            byte[] pkt = readTagPacket(in, new Page[1], new int[1]);
            if (pkt.length < 8) throw new IOException("Missing OpusTags");
            Vorbis v = Vorbis.parse(pkt, 8);
            TagInfo t = new TagInfo();
            t.title = v.get("TITLE"); t.artist = v.get("ARTIST"); t.album = v.get("ALBUM"); t.track = v.get("TRACKNUMBER");
            t.albumArtist = v.get("ALBUMARTIST");
            t.genre = v.get("GENRE");
            t.disc = v.get("DISCNUMBER");
            String d = v.get("DATE"); if (d.isEmpty()) d = v.get("YEAR");
            t.year = d.length() >= 4 ? d.substring(0, 4) : d;
            t.hasArt = v.hasPicture();
            return t;
        }
    }

    static void write(File src, File dst, TagEdit e) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
            Page[] first = new Page[1];
            byte[] pkt = readTagPacket(in, first, new int[1]);
            if (pkt.length < 8 || !new String(pkt, 0, 8, StandardCharsets.US_ASCII).equals("OpusTags")) {
                throw new IOException("Missing OpusTags");
            }
            Vorbis v = Vorbis.parse(pkt, 8);
            v.applyText(e);
            v.applyPicture(e);
            byte[] body = v.build();
            byte[] np = new byte[8 + body.length];
            System.arraycopy("OpusTags".getBytes(StandardCharsets.US_ASCII), 0, np, 0, 8);
            System.arraycopy(body, 0, np, 8, body.length);

            int serial = first[0].serial;
            writePage(out, first[0]);

            // Lacing for the whole packet, then cut into pages of up to 255 segments.
            int nseg = np.length / 255 + 1;
            int[] lace = new int[nseg];
            for (int i = 0; i < nseg - 1; i++) lace[i] = 255;
            lace[nseg - 1] = np.length % 255;
            int seq = 1, seg = 0, off = 0;
            while (seg < nseg) {
                int cnt = Math.min(255, nseg - seg);
                Page p = new Page();
                p.type = seg == 0 ? 0 : 1;
                p.granule = seg + cnt >= nseg ? 0 : -1L;
                p.serial = serial; p.seq = seq++;
                p.lacing = java.util.Arrays.copyOfRange(lace, seg, seg + cnt);
                int len = 0;
                for (int x : p.lacing) len += x;
                p.body = java.util.Arrays.copyOfRange(np, off, off + len);
                writePage(out, p);
                seg += cnt; off += len;
            }

            Page p;
            while ((p = readPage(in)) != null) {
                if (p.serial == serial) p.seq = seq++;
                writePage(out, p);
            }
        }
    }
}
