package com.varispeed.player.tags;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** ID3v2.3 / v2.4 for MP3. Frames we don't touch are copied byte-for-byte. */
final class Id3Tags {
    private static final class Frame {
        final String id; final byte[] flags; final byte[] data;
        Frame(String id, byte[] flags, byte[] data) { this.id = id; this.flags = flags; this.data = data; }
    }

    private static final class Tag {
        int version = 4;
        final List<Frame> frames = new ArrayList<>();
    }

    /** Parses the leading tag (if any) and leaves [in] positioned at the first audio byte. */
    private static Tag parse(PushbackInputStream in) throws IOException {
        Tag t = new Tag();
        byte[] h = new byte[10];
        int got = 0;
        while (got < 10) {
            int n = in.read(h, got, 10 - got);
            if (n < 0) break;
            got += n;
        }
        if (got < 10 || h[0] != 'I' || h[1] != 'D' || h[2] != '3') {
            if (got > 0) in.unread(h, 0, got);
            return t;
        }
        int ver = h[3] & 0xff;
        if (ver != 3 && ver != 4) throw new IOException("ID3v2." + ver + " tags aren't supported");
        t.version = ver;
        int flags = h[5] & 0xff;
        int size = syncsafe(h, 6);
        byte[] body = new byte[size];
        FlacTags.readFully(in, body, 0, size);
        if ((flags & 0x10) != 0 && ver == 4) { // footer
            byte[] foot = new byte[10];
            FlacTags.readFully(in, foot, 0, 10);
        }
        if ((flags & 0x80) != 0 && ver == 3) body = deUnsync(body);
        int p = 0;
        if ((flags & 0x40) != 0 && body.length >= 4) { // extended header: dropped
            p = ver == 4 ? syncsafe(body, 0) : 4 + Vorbis.be32(body, 0);
        }
        while (p + 10 <= body.length) {
            if (body[p] == 0) break; // padding
            String id = new String(body, p, 4, StandardCharsets.ISO_8859_1);
            int fs = ver == 4 ? syncsafe(body, p + 4) : Vorbis.be32(body, p + 4);
            if (fs < 0 || p + 10 + fs > body.length) break;
            t.frames.add(new Frame(id, new byte[]{body[p + 8], body[p + 9]}, java.util.Arrays.copyOfRange(body, p + 10, p + 10 + fs)));
            p += 10 + fs;
        }
        return t;
    }

    static TagInfo read(File f) throws IOException {
        try (PushbackInputStream in = new PushbackInputStream(new BufferedInputStream(new FileInputStream(f)), 16)) {
            Tag t = parse(in);
            TagInfo i = new TagInfo();
            for (Frame fr : t.frames) {
                switch (fr.id) {
                    case "TIT2": i.title = text(fr.data); break;
                    case "TPE1": i.artist = text(fr.data); break;
                    case "TALB": i.album = text(fr.data); break;
                    case "TPE2": i.albumArtist = text(fr.data); break;
                    case "TCON": i.genre = text(fr.data).replaceFirst("^\\(\\d+\\)", ""); break;
                    case "TRCK": i.track = text(fr.data); break;
                    case "TPOS": i.disc = text(fr.data); break;
                    case "TYER": case "TDRC": if (i.year.isEmpty()) { String y = text(fr.data); i.year = y.length() >= 4 ? y.substring(0, 4) : y; } break;
                    case "APIC": i.hasArt = true; break;
                    default: break;
                }
            }
            return i;
        }
    }

    static void write(File src, File dst, TagEdit e) throws IOException {
        try (PushbackInputStream in = new PushbackInputStream(new BufferedInputStream(new FileInputStream(src), 1 << 16), 16);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(dst), 1 << 16)) {
            Tag t = parse(in);
            setText(t, "TIT2", e.title);
            setText(t, "TPE1", e.artist);
            setText(t, "TALB", e.album);
            setText(t, "TPE2", e.albumArtist);
            setText(t, "TCON", e.genre);
            setText(t, "TRCK", e.track);
            setText(t, "TPOS", e.disc);
            if (e.year != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{4}").matcher(e.year);
                String y = m.find() ? m.group() : "";
                t.frames.removeIf(f -> f.id.equals("TYER") || f.id.equals("TDRC"));
                if (!y.isEmpty()) t.frames.add(new Frame(t.version == 4 ? "TDRC" : "TYER", new byte[2], encodeText(y, t.version)));
            }
            if (e.art != null || e.removeArt) {
                t.frames.removeIf(f -> f.id.equals("APIC"));
                if (e.art != null) t.frames.add(new Frame("APIC", new byte[2], apic(e.art)));
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (Frame f : t.frames) {
                body.write(f.id.getBytes(StandardCharsets.ISO_8859_1));
                if (t.version == 4) writeSyncsafe(body, f.data.length);
                else Vorbis.wbe32(body, f.data.length);
                body.write(f.flags);
                body.write(f.data);
            }
            if (body.size() >= (1 << 28)) throw new IOException("Tag too large");
            out.write(new byte[]{'I', 'D', '3', (byte) t.version, 0, 0});
            writeSyncsafe(out, body.size());
            body.writeTo(out);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static void setText(Tag t, String id, String value) {
        if (value == null) return;
        t.frames.removeIf(f -> f.id.equals(id));
        if (value.isEmpty()) return;
        t.frames.add(new Frame(id, new byte[2], encodeText(value, t.version)));
    }

    private static byte[] encodeText(String s, int version) {
        boolean latin = true;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0xff) { latin = false; break; }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try {
            if (latin) { o.write(0); o.write(s.getBytes(StandardCharsets.ISO_8859_1)); }
            else if (version == 4) { o.write(3); o.write(s.getBytes(StandardCharsets.UTF_8)); }
            else { o.write(1); o.write(0xff); o.write(0xfe); o.write(s.getBytes(StandardCharsets.UTF_16LE)); }
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return o.toByteArray();
    }

    private static byte[] apic(byte[] img) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(img.length + 32);
        try {
            o.write(0); // ISO-8859-1 for mime + description
            o.write(Image.mime(img).getBytes(StandardCharsets.US_ASCII));
            o.write(0);
            o.write(3); // front cover
            o.write(0); // empty description
            o.write(img);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return o.toByteArray();
    }

    private static String text(byte[] d) {
        if (d.length < 2) return "";
        int enc = d[0] & 0xff;
        Charset cs;
        switch (enc) {
            case 1: cs = StandardCharsets.UTF_16; break; // honours the BOM
            case 2: cs = StandardCharsets.UTF_16BE; break;
            case 3: cs = StandardCharsets.UTF_8; break;
            default: cs = StandardCharsets.ISO_8859_1;
        }
        String s = new String(d, 1, d.length - 1, cs);
        // Multiple values are NUL separated; show them joined.
        String[] parts = s.split("\u0000");
        StringBuilder b = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || part.equals("﻿")) continue;
            if (b.length() > 0) b.append("; ");
            b.append(part.startsWith("﻿") ? part.substring(1) : part);
        }
        return b.toString();
    }

    private static byte[] deUnsync(byte[] b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(b.length);
        for (int i = 0; i < b.length; i++) {
            o.write(b[i]);
            if ((b[i] & 0xff) == 0xff && i + 1 < b.length && b[i + 1] == 0) i++;
        }
        return o.toByteArray();
    }

    private static int syncsafe(byte[] b, int p) {
        return (b[p] & 0x7f) << 21 | (b[p + 1] & 0x7f) << 14 | (b[p + 2] & 0x7f) << 7 | (b[p + 3] & 0x7f);
    }

    private static void writeSyncsafe(OutputStream o, int v) throws IOException {
        o.write((v >>> 21) & 0x7f); o.write((v >>> 14) & 0x7f); o.write((v >>> 7) & 0x7f); o.write(v & 0x7f);
    }
}
