package com.varispeed.player.tags;

import java.io.*;
import java.util.ArrayList;
import java.util.List;

final class FlacTags {
    private static final class Block {
        final int type; final byte[] data;
        Block(int type, byte[] data) { this.type = type; this.data = data; }
    }

    private static final class Parsed {
        byte[] prefix = new byte[0]; // ID3v2 sometimes sits in front of fLaC
        final List<Block> blocks = new ArrayList<>();
    }

    private static Parsed parse(InputStream in) throws IOException {
        Parsed p = new Parsed();
        byte[] four = new byte[4];
        readFully(in, four, 0, 4);
        if (four[0] == 'I' && four[1] == 'D' && four[2] == '3') {
            byte[] rest = new byte[6];
            readFully(in, rest, 0, 6);
            int size = (rest[2] & 0x7f) << 21 | (rest[3] & 0x7f) << 14 | (rest[4] & 0x7f) << 7 | (rest[5] & 0x7f);
            byte[] body = new byte[size];
            readFully(in, body, 0, size);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write(four); o.write(rest); o.write(body);
            p.prefix = o.toByteArray();
            readFully(in, four, 0, 4);
        }
        if (four[0] != 'f' || four[1] != 'L' || four[2] != 'a' || four[3] != 'C') throw new IOException("Not a FLAC file");
        while (true) {
            int h = in.read();
            if (h < 0) throw new IOException("Truncated FLAC header");
            byte[] l = new byte[3];
            readFully(in, l, 0, 3);
            int len = (l[0] & 0xff) << 16 | (l[1] & 0xff) << 8 | (l[2] & 0xff);
            byte[] d = new byte[len];
            readFully(in, d, 0, len);
            p.blocks.add(new Block(h & 0x7f, d));
            if ((h & 0x80) != 0) break;
        }
        return p;
    }

    static TagInfo read(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            Parsed p = parse(in);
            TagInfo t = new TagInfo();
            for (Block b : p.blocks) {
                if (b.type == 4) {
                    Vorbis v = Vorbis.parse(b.data, 0);
                    t.title = v.get("TITLE"); t.artist = v.get("ARTIST");
                    t.album = v.get("ALBUM"); t.track = v.get("TRACKNUMBER");
                    t.albumArtist = v.get("ALBUMARTIST");
                    t.genre = v.get("GENRE");
                    t.disc = v.get("DISCNUMBER");
                    String d = v.get("DATE"); if (d.isEmpty()) d = v.get("YEAR");
                    t.year = d.length() >= 4 ? d.substring(0, 4) : d;
                } else if (b.type == 6) t.hasArt = true;
            }
            return t;
        }
    }

    static void write(File src, File dst, TagEdit e) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(src), 1 << 16);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
            Parsed p = parse(in);
            Vorbis v = null;
            List<Block> keep = new ArrayList<>();
            for (Block b : p.blocks) {
                if (b.type == 4) { if (v == null) v = Vorbis.parse(b.data, 0); continue; }
                if (b.type == 1) continue; // padding: dropped, the file is rewritten anyway
                if (b.type == 6 && (e.art != null || e.removeArt)) {
                    boolean front = b.data.length >= 4 && Vorbis.be32(b.data, 0) == 3;
                    if (e.removeArt && e.art == null) continue;
                    if (front) continue;
                }
                keep.add(b);
            }
            if (v == null) v = new Vorbis();
            v.applyText(e);
            keep.add(new Block(4, v.build()));
            if (e.art != null) keep.add(new Block(6, Vorbis.pictureBlock(e.art)));

            out.write(p.prefix);
            out.write(new byte[]{'f', 'L', 'a', 'C'});
            for (int i = 0; i < keep.size(); i++) {
                Block b = keep.get(i);
                if (b.data.length >= (1 << 24)) throw new IOException("Tag block too large (" + b.data.length + " bytes)");
                out.write((b.type & 0x7f) | (i == keep.size() - 1 ? 0x80 : 0));
                out.write(b.data.length >>> 16); out.write(b.data.length >>> 8); out.write(b.data.length);
                out.write(b.data);
            }
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    static void readFully(InputStream in, byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            int n = in.read(b, off, len);
            if (n < 0) throw new EOFException();
            off += n; len -= n;
        }
    }
}
