package com.varispeed.player.tags;

/** What to change in a file. A null text field means "leave it alone"; an empty string removes that tag. */
public final class TagEdit {
    public String title, artist, album, track, albumArtist, genre, year, disc;
    /** Replacement front-cover image (JPEG or PNG bytes), or null to leave the art alone. */
    public byte[] art;
    /** Remove all embedded pictures. Ignored when [art] is set. */
    public boolean removeArt;

    public boolean isEmpty() {
        return title == null && artist == null && album == null && track == null && albumArtist == null && genre == null && year == null && disc == null && art == null && !removeArt;
    }
}
