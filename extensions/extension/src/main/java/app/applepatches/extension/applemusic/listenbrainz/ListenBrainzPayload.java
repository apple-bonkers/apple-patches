package app.applepatches.extension.applemusic.listenbrainz;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-Java payload builder and scrobble threshold logic for the ListenBrainz v1 API.
 */
public final class ListenBrainzPayload {
    public static final String DEFAULT_BASE_URL = "https://api.listenbrainz.org";
    public static final long MIN_TRACK_DURATION_MS = 30_000L;
    public static final long MAX_SCROBBLE_WAIT_MS = 240_000L;
    public static final long UNKNOWN_DURATION_SCROBBLE_MS = 30_000L;

    public static final class Track {
        public final String title;
        public final String artist;
        public final String album;
        public final long durationMs;
        public final int trackNumber;
        public final String isrc;

        public Track(String title, String artist, String album, long durationMs, int trackNumber, String isrc) {
            this.title = title == null ? "" : title.trim();
            this.artist = artist == null ? "" : artist.trim();
            this.album = album == null ? "" : album.trim();
            this.durationMs = Math.max(0L, durationMs);
            this.trackNumber = Math.max(0, trackNumber);
            this.isrc = isrc == null ? "" : isrc.trim();
        }

        public boolean isValid() {
            return !title.isEmpty() && !artist.isEmpty();
        }

        public String key() {
            return title + "\u0000" + artist + "\u0000" + album + "\u0000" + durationMs;
        }
    }

    private ListenBrainzPayload() {}

    /**
     * Returns the playback threshold in milliseconds before a track should be scrobbled,
     * or {@code -1} if the track is shorter than {@link #MIN_TRACK_DURATION_MS}.
     * Follows the standard rule: half the track duration or 4 minutes, whichever comes first.
     */
    public static long scrobbleThresholdMs(long durationMs) {
        if (durationMs <= 0L) {
            return UNKNOWN_DURATION_SCROBBLE_MS;
        }
        if (durationMs < MIN_TRACK_DURATION_MS) {
            return -1L;
        }
        return Math.min(durationMs / 2L, MAX_SCROBBLE_WAIT_MS);
    }

    public static boolean shouldScrobble(long playedMs, long durationMs) {
        long threshold = scrobbleThresholdMs(durationMs);
        return threshold > 0L && playedMs >= threshold;
    }

    public static String normalizeBaseUrl(String raw) {
        if (raw == null) return DEFAULT_BASE_URL;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return DEFAULT_BASE_URL;
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            trimmed = "https://" + trimmed;
        }
        return trimmed;
    }

    public static String buildSubmitBody(String listenType, Track track, long listenedAtSeconds) throws JSONException {
        JSONObject item = new JSONObject();
        if ("single".equals(listenType)) {
            item.put("listened_at", listenedAtSeconds);
        }

        JSONObject meta = new JSONObject();
        meta.put("artist_name", track.artist);
        meta.put("track_name", track.title);
        if (!track.album.isEmpty()) {
            meta.put("release_name", track.album);
        }

        JSONObject info = new JSONObject();
        info.put("media_player", "Apple Music");
        info.put("submission_client", "Apple Patches");
        if (track.durationMs > 0L) {
            info.put("duration_ms", track.durationMs);
        }
        if (track.trackNumber > 0) {
            info.put("tracknumber", track.trackNumber);
        }
        if (!track.isrc.isEmpty()) {
            info.put("isrc", track.isrc);
        }
        meta.put("additional_info", info);
        item.put("track_metadata", meta);

        JSONArray payload = new JSONArray();
        payload.put(item);

        JSONObject root = new JSONObject();
        root.put("listen_type", listenType);
        root.put("payload", payload);
        return root.toString();
    }
}
