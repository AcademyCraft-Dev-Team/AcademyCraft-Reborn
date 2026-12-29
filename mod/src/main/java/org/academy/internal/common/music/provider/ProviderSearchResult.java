package org.academy.internal.common.music.provider;

import java.util.Objects;

/**
 * 提供者无关的搜索结果，客户端与服务端共用喵。
 */
public record ProviderSearchResult(
        String trackId,
        String title,
        String artist,
        int durationSeconds,
        boolean vip,
        String artworkUrl
) {
    public ProviderSearchResult {
        trackId = Objects.toString(trackId, "");
        title = Objects.toString(title, "");
        artist = Objects.toString(artist, "");
        artworkUrl = Objects.toString(artworkUrl, "");
        durationSeconds = Math.max(0, durationSeconds);
    }

    public String displayText() {
        if (title.isBlank()) {
            return artist.isBlank() ? "" : artist;
        }
        return artist.isBlank() ? title : title + " - " + artist;
    }
}
