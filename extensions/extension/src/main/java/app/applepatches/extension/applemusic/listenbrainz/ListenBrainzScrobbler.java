package app.applepatches.extension.applemusic.listenbrainz;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Observes Apple Music's platform {@link MediaSession} instances and submits Now Playing
 * notifications and scrobbles to the ListenBrainz v1 API.
 */
public final class ListenBrainzScrobbler {
    private static final String TAG = "AppleMusicListenBrainz";
    private static final String PREFS_NAME = "applepatches_listenbrainz";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_NOW_PLAYING = "now_playing";
    private static final String KEY_TOKEN = "user_token";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_QUEUE = "pending_listens";
    private static final String KEY_SCROBBLE_COUNT = "scrobble_count";
    private static final String KEY_LAST_STATUS = "last_status";
    private static final int MAX_QUEUE_SIZE = 50;
    private static final int HTTP_TIMEOUT_MS = 10_000;

    private static ListenBrainzScrobbler instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler worker;
    private final ExecutorService http = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ListenBrainzHTTP");
        t.setDaemon(true);
        return t;
    });
    private final List<Observer> sessions = new ArrayList<>();
    private final Runnable refreshTask = this::evaluatePlayback;
    private final Runnable scrobbleCheckTask = this::onScrobbleTimer;

    private ListenBrainzPayload.Track activeTrack;
    private String activeTrackKey;
    private long activeStartEpochSec;
    private long accumulatedPlayMs;
    private long playSegmentStartElapsedMs = -1L;
    private boolean nowPlayingSent;
    private boolean scrobbled;

    private ListenBrainzScrobbler(Context context) {
        this.context = context;
        this.prefs = preferences(context);
        HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        this.worker = new Handler(thread.getLooper());
    }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(SharedPreferences prefs) {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    public static boolean sendNowPlaying(SharedPreferences prefs) {
        return prefs.getBoolean(KEY_NOW_PLAYING, true);
    }

    public static String token(SharedPreferences prefs) {
        String value = prefs.getString(KEY_TOKEN, "");
        return value == null ? "" : value.trim();
    }

    public static String baseUrl(SharedPreferences prefs) {
        return ListenBrainzPayload.normalizeBaseUrl(prefs.getString(KEY_BASE_URL, ListenBrainzPayload.DEFAULT_BASE_URL));
    }

    public static int scrobbleCount(SharedPreferences prefs) {
        return prefs.getInt(KEY_SCROBBLE_COUNT, 0);
    }

    public static String lastStatus(SharedPreferences prefs) {
        return prefs.getString(KEY_LAST_STATUS, "");
    }

    public static int pendingCount(SharedPreferences prefs) {
        try {
            return new JSONArray(prefs.getString(KEY_QUEUE, "[]")).length();
        } catch (JSONException e) {
            return 0;
        }
    }

    public static synchronized void observe(Context context, MediaSession session) {
        if (context == null || session == null) return;
        if (instance == null) {
            Context app = context.getApplicationContext();
            instance = new ListenBrainzScrobbler(app != null ? app : context);
        }
        ListenBrainzScrobbler owner = instance;
        MediaController controller = session.getController();
        owner.worker.post(() -> owner.attach(controller));
    }

    public static synchronized void refreshSettings(Context context) {
        if (context == null) return;
        if (instance == null) {
            Context app = context.getApplicationContext();
            instance = new ListenBrainzScrobbler(app != null ? app : context);
        }
        instance.worker.post(instance::evaluatePlayback);
    }

    public static void validateToken(String rawBaseUrl, String rawToken, Consumer<String> resultCallback) {
        String base = ListenBrainzPayload.normalizeBaseUrl(rawBaseUrl);
        String tok = rawToken == null ? "" : rawToken.trim();
        if (tok.isEmpty()) {
            resultCallback.accept("ERROR:Missing token");
            return;
        }
        Thread t = new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(base + "/1/validate-token");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(HTTP_TIMEOUT_MS);
                conn.setReadTimeout(HTTP_TIMEOUT_MS);
                conn.setRequestProperty("Authorization", "Token " + tok);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                String body = readStream(code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream());
                if (code == 200) {
                    JSONObject json = new JSONObject(body);
                    if (json.optBoolean("valid", false)) {
                        String user = json.optString("user_name", "");
                        resultCallback.accept("OK:" + user);
                    } else {
                        resultCallback.accept("ERROR:" + json.optString("message", "Invalid token"));
                    }
                } else {
                    resultCallback.accept("ERROR:HTTP " + code);
                }
            } catch (Throwable err) {
                resultCallback.accept("ERROR:" + (err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "ListenBrainzValidate");
        t.setDaemon(true);
        t.start();
    }

    private void attach(MediaController controller) {
        Observer observer = new Observer(controller);
        sessions.add(observer);
        controller.registerCallback(observer, worker);
        scheduleEvaluate();
    }

    private void scheduleEvaluate() {
        worker.removeCallbacks(refreshTask);
        worker.post(refreshTask);
    }

    private void evaluatePlayback() {
        long nowElapsed = SystemClock.elapsedRealtime();
        boolean enabled = isEnabled(prefs);
        String tok = token(prefs);
        if (!enabled || tok.isEmpty()) {
            pauseAccumulator(nowElapsed);
            worker.removeCallbacks(scrobbleCheckTask);
            return;
        }

        ListenBrainzPayload.Track selectedTrack = null;
        boolean playing = false;
        for (int i = sessions.size() - 1; i >= 0; i--) {
            MediaController controller = sessions.get(i).controller;
            PlaybackState state = controller.getPlaybackState();
            if (state == null) continue;
            boolean isPlaying = state.getState() == PlaybackState.STATE_PLAYING;
            if (!isPlaying && (selectedTrack != null || state.getState() != PlaybackState.STATE_PAUSED)) {
                continue;
            }
            MediaMetadata metadata = controller.getMetadata();
            ListenBrainzPayload.Track track = readTrack(metadata);
            if (track == null || !track.isValid()) continue;
            selectedTrack = track;
            playing = isPlaying;
            if (isPlaying) break;
        }

        if (selectedTrack == null) {
            finalizeActiveIfReady(nowElapsed);
            clearActive();
            worker.removeCallbacks(scrobbleCheckTask);
            return;
        }

        String nextKey = selectedTrack.key();
        if (!nextKey.equals(activeTrackKey)) {
            finalizeActiveIfReady(nowElapsed);
            activeTrack = selectedTrack;
            activeTrackKey = nextKey;
            activeStartEpochSec = System.currentTimeMillis() / 1000L;
            accumulatedPlayMs = 0L;
            playSegmentStartElapsedMs = playing ? nowElapsed : -1L;
            nowPlayingSent = false;
            scrobbled = false;
        } else if (playing && playSegmentStartElapsedMs < 0L) {
            playSegmentStartElapsedMs = nowElapsed;
        } else if (!playing && playSegmentStartElapsedMs >= 0L) {
            pauseAccumulator(nowElapsed);
        }

        if (playing) {
            if (sendNowPlaying(prefs) && !nowPlayingSent) {
                nowPlayingSent = true;
                submitAsync("playing_now", activeTrack, activeStartEpochSec, false);
            }
            scheduleScrobbleTimer(nowElapsed);
        } else {
            worker.removeCallbacks(scrobbleCheckTask);
        }
    }

    private void onScrobbleTimer() {
        long nowElapsed = SystemClock.elapsedRealtime();
        if (activeTrack == null || scrobbled || !isEnabled(prefs) || token(prefs).isEmpty()) return;
        long totalPlayed = currentPlayedMs(nowElapsed);
        if (ListenBrainzPayload.shouldScrobble(totalPlayed, activeTrack.durationMs)) {
            scrobbled = true;
            submitAsync("single", activeTrack, activeStartEpochSec, true);
        } else if (playSegmentStartElapsedMs >= 0L) {
            scheduleScrobbleTimer(nowElapsed);
        }
    }

    private void scheduleScrobbleTimer(long nowElapsed) {
        worker.removeCallbacks(scrobbleCheckTask);
        if (activeTrack == null || scrobbled) return;
        long threshold = ListenBrainzPayload.scrobbleThresholdMs(activeTrack.durationMs);
        if (threshold <= 0L) return;
        long remaining = threshold - currentPlayedMs(nowElapsed);
        if (remaining <= 0L) {
            scrobbled = true;
            submitAsync("single", activeTrack, activeStartEpochSec, true);
        } else {
            worker.postDelayed(scrobbleCheckTask, remaining + 250L);
        }
    }

    private void finalizeActiveIfReady(long nowElapsed) {
        if (activeTrack == null || scrobbled || !isEnabled(prefs) || token(prefs).isEmpty()) return;
        if (ListenBrainzPayload.shouldScrobble(currentPlayedMs(nowElapsed), activeTrack.durationMs)) {
            scrobbled = true;
            submitAsync("single", activeTrack, activeStartEpochSec, true);
        }
    }

    private void pauseAccumulator(long nowElapsed) {
        if (playSegmentStartElapsedMs >= 0L) {
            accumulatedPlayMs += Math.max(0L, nowElapsed - playSegmentStartElapsedMs);
            playSegmentStartElapsedMs = -1L;
        }
    }

    private long currentPlayedMs(long nowElapsed) {
        if (playSegmentStartElapsedMs >= 0L) {
            return accumulatedPlayMs + Math.max(0L, nowElapsed - playSegmentStartElapsedMs);
        }
        return accumulatedPlayMs;
    }

    private void clearActive() {
        activeTrack = null;
        activeTrackKey = null;
        activeStartEpochSec = 0L;
        accumulatedPlayMs = 0L;
        playSegmentStartElapsedMs = -1L;
        nowPlayingSent = false;
        scrobbled = false;
    }

    private void submitAsync(String listenType, ListenBrainzPayload.Track track, long epochSec, boolean queueOnFailure) {
        final String base = baseUrl(prefs);
        final String tok = token(prefs);
        if (tok.isEmpty()) return;
        final String body;
        try {
            body = ListenBrainzPayload.buildSubmitBody(listenType, track, epochSec);
        } catch (JSONException e) {
            Log.w(TAG, "Failed encoding ListenBrainz payload", e);
            return;
        }
        http.execute(() -> {
            int code = postJson(base + "/1/submit-listens", tok, body);
            if (code >= 200 && code < 300) {
                if ("single".equals(listenType)) {
                    int nextCount = scrobbleCount(prefs) + 1;
                    prefs.edit()
                            .putInt(KEY_SCROBBLE_COUNT, nextCount)
                            .putString(KEY_LAST_STATUS, "Scrobbled: " + track.artist + " - " + track.title)
                            .apply();
                    flushPendingQueue(base, tok);
                } else {
                    prefs.edit()
                            .putString(KEY_LAST_STATUS, "Now playing: " + track.artist + " - " + track.title)
                            .apply();
                }
            } else {
                String msg = code < 0 ? "Network error" : "HTTP " + code;
                prefs.edit().putString(KEY_LAST_STATUS, msg + " (" + listenType + ")").apply();
                if (queueOnFailure && (code < 0 || code >= 500 || code == 429)) {
                    enqueuePending(body);
                }
            }
        });
    }

    private void enqueuePending(String body) {
        try {
            JSONArray queue = new JSONArray(prefs.getString(KEY_QUEUE, "[]"));
            if (queue.length() >= MAX_QUEUE_SIZE) {
                JSONArray trimmed = new JSONArray();
                for (int i = queue.length() - MAX_QUEUE_SIZE + 1; i < queue.length(); i++) {
                    trimmed.put(queue.get(i));
                }
                queue = trimmed;
            }
            queue.put(body);
            prefs.edit().putString(KEY_QUEUE, queue.toString()).apply();
        } catch (JSONException e) {
            Log.w(TAG, "Failed queueing offline listen", e);
        }
    }

    private void flushPendingQueue(String base, String tok) {
        try {
            JSONArray queue = new JSONArray(prefs.getString(KEY_QUEUE, "[]"));
            if (queue.length() == 0) return;
            JSONArray remaining = new JSONArray();
            int flushed = 0;
            boolean stop = false;
            for (int i = 0; i < queue.length(); i++) {
                String item = queue.getString(i);
                if (stop) {
                    remaining.put(item);
                    continue;
                }
                int code = postJson(base + "/1/submit-listens", tok, item);
                if (code >= 200 && code < 300) {
                    flushed++;
                } else if (code < 0 || code >= 500 || code == 429) {
                    remaining.put(item);
                    stop = true;
                }
                // Drop permanent 4xx entries so they don't block the queue forever.
            }
            SharedPreferences.Editor ed = prefs.edit().putString(KEY_QUEUE, remaining.toString());
            if (flushed > 0) {
                ed.putInt(KEY_SCROBBLE_COUNT, scrobbleCount(prefs) + flushed);
            }
            ed.apply();
        } catch (JSONException e) {
            Log.w(TAG, "Failed flushing offline queue", e);
        }
    }

    private static int postJson(String endpoint, String tok, String jsonBody) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(HTTP_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_TIMEOUT_MS);
            conn.setRequestProperty("Authorization", "Token " + tok);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            int code = conn.getResponseCode();
            if (code >= 400) {
                String err = readStream(conn.getErrorStream());
                Log.w(TAG, "Submit failed HTTP " + code + ": " + err);
            }
            return code;
        } catch (Throwable err) {
            Log.w(TAG, "Submit failed: " + err.getMessage());
            return -1;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStream(InputStream stream) {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static ListenBrainzPayload.Track readTrack(MediaMetadata metadata) {
        if (metadata == null) return null;
        String title = first(metadata, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = first(metadata, MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        String album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
        long durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        int trackNum = (int) metadata.getLong(MediaMetadata.METADATA_KEY_TRACK_NUMBER);
        String isrc = metadata.getString("com.apple.android.music.playback.metadata.ISRC");
        return new ListenBrainzPayload.Track(title, artist, album, durationMs, trackNum, isrc);
    }

    private static String first(MediaMetadata metadata, String... keys) {
        for (String key : keys) {
            String value = metadata.getString(key);
            if (value != null && !value.trim().isEmpty()) return value;
        }
        return null;
    }

    private final class Observer extends MediaController.Callback {
        final MediaController controller;

        Observer(MediaController controller) {
            this.controller = controller;
        }

        @Override public void onMetadataChanged(MediaMetadata metadata) { scheduleEvaluate(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { scheduleEvaluate(); }

        @Override public void onSessionDestroyed() {
            sessions.remove(this);
            controller.unregisterCallback(this);
            scheduleEvaluate();
        }
    }
}
