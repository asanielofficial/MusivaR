package com.varispeed.player.tags;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Vorbis-comment block shared by FLAC and Opus. */
final class Vorbis {
    String vendor = "MusivaR";
    final List<String> entries = new ArrayList<>();

    static Vorbis parse(byte[] d, int off) {
        Vorbis v = new Vorbis();
        try {
            int p = off;
            int vl = le32(d, p); p += 4;
            v.vendor = new String(d, p, vl, StandardCharsets.UTF_8); p += vl;
            int n = le32(d, p); p += 4;
            for (int i = 0; i < n; i++) {
                int l = le32(d, p); p += 4;
                v.entries.add(new String(d, p, l, StandardCharsets.UTF_8)); p += l;
            }
        } catch (RuntimeException ignored) {
            // Truncated block: keep whatever parsed.
        }
        return v;
    }

    byte[] build() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] vb = vendor.getBytes(StandardCharsets.UTF_8);
        w32(o, vb.length); o.write(vb, 0, vb.length);
        w32(o, entries.size());
        for (String e : entries) {
            byte[] b = e.getBytes(StandardCharsets.UTF_8);
            w32(o, b.length); o.write(b, 0, b.length);
        }
        return o.toByteArray();
    }

    String get(String key) {
        String k = key + "=";
        for (String e : entries) {
            if (e.regionMatches(true, 0, k, 0, k.length())) return e.substring(k.length());
        }
        return "";
    }

    void remove(String key) {
        String k = key + "=";
        entries.removeIf(e -> e.regionMatches(true, 0, k, 0, k.length()));
    }

    void set(String key, String value) {
        if (value == null) return;
        remove(key);
        if (!value.isEmpty()) entries.add(key + "=" + value);
    }

    void applyText(TagEdit e) {
        set("TITLE", e.title);
        set("ARTIST", e.artist);
        set("ALBUM", e.album);
        set("ALBUMARTIST", e.albumArtist);
        set("GENRE", e.genre);
        set("TRACKNUMBER", e.track);
        set("DISCNUMBER", e.disc);
        if (e.year != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{4}").matcher(e.year);
            remove("YEAR");
            set("DATE", m.find() ? m.group() : "");
        }
    }

    boolean hasPicture() {
        for (String e : entries) if (isPictureEntry(e)) return true;
        return false;
    }

    static boolean isPictureEntry(String e) {
        return e.regionMatches(true, 0, "METADATA_BLOCK_PICTURE=", 0, 23);
    }

    /** Opus: drops pictures per the edit and appends the new front cover (as base64 FLAC picture block). */
    void applyPicture(TagEdit e) {
        if (e.art == null && !e.removeArt) return;
        entries.removeIf(x -> {
            if (!isPictureEntry(x)) return false;
            if (e.removeArt && e.art == null) return true;
            try {
                byte[] b = Base64.getDecoder().decode(x.substring(23).trim());
                return b.length < 4 || be32(b, 0) == 3;
            } catch (IllegalArgumentException bad) {
                return true;
            }
        });
        if (e.art != null) {
            entries.add("METADATA_BLOCK_PICTURE=" + Base64.getEncoder().encodeToString(pictureBlock(e.art)));
        }
    }

    /** FLAC METADATA_BLOCK_PICTURE body, type 3 (front cover). */
    static byte[] pictureBlock(byte[] img) {
        String mime = Image.mime(img);
        int[] dim = Image.size(img);
        byte[] m = mime.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream o = new ByteArrayOutputStream(img.length + 64);
        wbe32(o, 3);
        wbe32(o, m.length); o.write(m, 0, m.length);
        wbe32(o, 0); // description
        wbe32(o, dim[0]); wbe32(o, dim[1]); wbe32(o, dim[2]);
        wbe32(o, 0); // indexed colors
        wbe32(o, img.length); o.write(img, 0, img.length);
        return o.toByteArray();
    }

    static int le32(byte[] d, int p) {
        return (d[p] & 0xff) | (d[p + 1] & 0xff) << 8 | (d[p + 2] & 0xff) << 16 | (d[p + 3] & 0xff) << 24;
    }

    static int be32(byte[] d, int p) {
        return (d[p] & 0xff) << 24 | (d[p + 1] & 0xff) << 16 | (d[p + 2] & 0xff) << 8 | (d[p + 3] & 0xff);
    }

    static void w32(ByteArrayOutputStream o, int v) {
        o.write(v); o.write(v >>> 8); o.write(v >>> 16); o.write(v >>> 24);
    }

    static void wbe32(ByteArrayOutputStream o, int v) {
        o.write(v >>> 24); o.write(v >>> 16); o.write(v >>> 8); o.write(v);
    }
}
