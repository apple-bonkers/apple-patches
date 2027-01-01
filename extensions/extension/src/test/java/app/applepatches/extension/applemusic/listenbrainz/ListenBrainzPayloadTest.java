package app.applepatches.extension.applemusic.listenbrainz;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ListenBrainzPayloadTest {

    @Test
    public void scrobbleThresholdFollowsHalfDurationOrFourMinutes() {
        assertEquals(-1L, ListenBrainzPayload.scrobbleThresholdMs(20_000L));
        assertEquals(15_000L, ListenBrainzPayload.scrobbleThresholdMs(30_000L));
        assertEquals(90_000L, ListenBrainzPayload.scrobbleThresholdMs(180_000L));
        assertEquals(240_000L, ListenBrainzPayload.scrobbleThresholdMs(600_000L));
        assertEquals(30_000L, ListenBrainzPayload.scrobbleThresholdMs(0L));

        assertFalse(ListenBrainzPayload.shouldScrobble(89_999L, 180_000L));
        assertTrue(ListenBrainzPayload.shouldScrobble(90_000L, 180_000L));
        assertFalse(ListenBrainzPayload.shouldScrobble(29_000L, 25_000L));
    }

    @Test
    public void normalizeBaseUrlHandlesDefaultsAndTrailingSlashes() {
        assertEquals("https://api.listenbrainz.org", ListenBrainzPayload.normalizeBaseUrl(null));
        assertEquals("https://api.listenbrainz.org", ListenBrainzPayload.normalizeBaseUrl("   "));
        assertEquals("https://api.listenbrainz.org", ListenBrainzPayload.normalizeBaseUrl("https://api.listenbrainz.org///"));
        assertEquals("https://lb.example.com", ListenBrainzPayload.normalizeBaseUrl("lb.example.com/"));
        assertEquals("http://192.168.1.5:8080", ListenBrainzPayload.normalizeBaseUrl("http://192.168.1.5:8080/"));
    }

    @Test
    public void buildSubmitBodyCreatesValidPlayingNowAndSinglePayloads() throws Exception {
        ListenBrainzPayload.Track track = new ListenBrainzPayload.Track(
                "Midnight City", "M83", "Hurry Up, We're Dreaming", 243_000L, 1, "FR6V81100010");

        JSONObject nowPlaying = new JSONObject(ListenBrainzPayload.buildSubmitBody("playing_now", track, 1700000000L));
        assertEquals("playing_now", nowPlaying.getString("listen_type"));
        JSONObject npItem = nowPlaying.getJSONArray("payload").getJSONObject(0);
        assertFalse(npItem.has("listened_at"));
        JSONObject npMeta = npItem.getJSONObject("track_metadata");
        assertEquals("M83", npMeta.getString("artist_name"));
        assertEquals("Midnight City", npMeta.getString("track_name"));
        assertEquals("Hurry Up, We're Dreaming", npMeta.getString("release_name"));
        JSONObject npInfo = npMeta.getJSONObject("additional_info");
        assertEquals(243_000L, npInfo.getLong("duration_ms"));
        assertEquals(1, npInfo.getInt("tracknumber"));
        assertEquals("FR6V81100010", npInfo.getString("isrc"));
        assertEquals("Apple Patches", npInfo.getString("submission_client"));

        JSONObject single = new JSONObject(ListenBrainzPayload.buildSubmitBody("single", track, 1700000000L));
        assertEquals("single", single.getString("listen_type"));
        JSONObject sItem = single.getJSONArray("payload").getJSONObject(0);
        assertEquals(1700000000L, sItem.getLong("listened_at"));
    }
}
