package com.varispeed.player.tags;

/** Minimal JPEG/PNG sniffing so picture blocks carry the right mime type and size. */
final class Image {
    static String mime(byte[] d) {
        if (d.length > 8 && (d[0] & 0xff) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
        return "image/jpeg";
    }

    /** {width, height, bits per pixel}; zeros when unknown. */
    static int[] size(byte[] d) {
        try {
            if (mime(d).equals("image/png")) {
                int w = Vorbis.be32(d, 16), h = Vorbis.be32(d, 20);
                int bd = d[24] & 0xff, ct = d[25] & 0xff;
                int ch = ct == 2 ? 3 : ct == 4 ? 2 : ct == 6 ? 4 : 1;
                return new int[]{w, h, bd * ch};
            }
            int p = 2;
            while (p + 9 < d.length) {
                if ((d[p] & 0xff) != 0xff) { p++; continue; }
                int m = d[p + 1] & 0xff;
                if (m == 0xff) { p++; continue; }
                int len = (d[p + 2] & 0xff) << 8 | (d[p + 3] & 0xff);
                if (m >= 0xc0 && m <= 0xcf && m != 0xc4 && m != 0xc8 && m != 0xcc) {
                    int prec = d[p + 4] & 0xff;
                    int h = (d[p + 5] & 0xff) << 8 | (d[p + 6] & 0xff);
                    int w = (d[p + 7] & 0xff) << 8 | (d[p + 8] & 0xff);
                    int comps = d[p + 9] & 0xff;
                    return new int[]{w, h, prec * comps};
                }
                p += 2 + len;
            }
        } catch (RuntimeException ignored) {
        }
        return new int[]{0, 0, 0};
    }
}
