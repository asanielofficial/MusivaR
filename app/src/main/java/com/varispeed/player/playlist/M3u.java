package com.varispeed.player.playlist;

import java.util.ArrayList;
import java.util.List;

/** Reads and writes M3U / M3U8 playlists. Pure text handling, no Android classes. */
public final class M3u {
    private M3u() {}

    public static final class Entry {
        public final String path;
        /** From "#EXTINF:123,Artist - Title"; empty when absent. */
        public final String label;
        public final int seconds;

        public Entry(String path, String label, int seconds) {
            this.path = path;
            this.label = label;
            this.seconds = seconds;
        }
    }

    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        if (text.startsWith("﻿")) text = text.substring(1);
        String label = "";
        int seconds = -1;
        for (String raw : text.split("\r\n|\r|\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                if (line.regionMatches(true, 0, "#EXTINF:", 0, 8)) {
                    String rest = line.substring(8);
                    int comma = rest.indexOf(',');
                    String len = comma >= 0 ? rest.substring(0, comma) : rest;
                    label = comma >= 0 ? rest.substring(comma + 1).trim() : "";
                    seconds = -1;
                    try {
                        // Some writers add attributes after the length ("123 tvg-id=..."); only the first token counts.
                        seconds = (int) Double.parseDouble(len.trim().split("\\s+")[0]);
                    } catch (NumberFormatException ignored) {
                    }
                }
                continue;
            }
            out.add(new Entry(line, label, seconds));
            label = "";
            seconds = -1;
        }
        return out;
    }

    public static String write(List<Entry> entries) {
        StringBuilder b = new StringBuilder("#EXTM3U\n");
        for (Entry e : entries) {
            b.append("#EXTINF:").append(e.seconds).append(',').append(oneLine(e.label)).append('\n');
            b.append(oneLine(e.path)).append('\n');
        }
        return b.toString();
    }

    private static String oneLine(String s) {
        return s.replace('\r', ' ').replace('\n', ' ');
    }
}
