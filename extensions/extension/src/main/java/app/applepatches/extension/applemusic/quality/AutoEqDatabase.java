package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fetches, caches, and searches the official {@code jaakkopasanen/AutoEq} headphone database
 * directly from GitHub raw content (no API key required).
 */
public final class AutoEqDatabase {
    private static final String INDEX_URL =
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/INDEX.md";
    private static final String RAW_RESULTS_BASE =
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/";
    private static final String CACHE_FILE_NAME = "applepatches_autoeq_index.md";
    private static final long CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_INDEX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_PROFILE_BYTES = 128 * 1024;

    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();
    private static volatile Handler mainHandler;
    private static volatile List<Entry> memoryCache;

    public static final class Entry {
        public final String name;
        public final String relativePath;
        public final String source;
        public final String searchKey;

        public Entry(String name, String relativePath, String source) {
            this.name = name;
            this.relativePath = relativePath;
            this.source = source == null ? "" : source.trim();
            this.searchKey = (this.name + " " + this.source).toLowerCase(Locale.ROOT);
        }

        public String displayLabel() {
            return source.isEmpty() ? name : (name + "\n" + source);
        }

        public String parametricEqUrl() {
            String path = relativePath.startsWith("/") ? relativePath.substring(1) : relativePath;
            if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            String encodedPath = encodeRelativePath(path);
            String fileName = encodePathSegment(name + " ParametricEQ.txt");
            return RAW_RESULTS_BASE + (encodedPath.isEmpty() ? "" : encodedPath + "/") + fileName;
        }
    }

    public interface IndexCallback {
        void onLoaded(List<Entry> entries);
        void onError(String message);
    }

    public interface ProfileCallback {
        void onLoaded(Entry entry, EqualizerDsp.Profile profile);
        void onError(String message);
    }

    private AutoEqDatabase() {}

    public static List<Entry> parseIndex(String markdown) {
        if (markdown == null || markdown.isEmpty()) return Collections.emptyList();
        List<Entry> result = new ArrayList<>(4096);
        int start = 0;
        int len = markdown.length();
        while (start < len) {
            int end = markdown.indexOf('\n', start);
            if (end < 0) end = len;
            String line = markdown.substring(start, end).trim();
            start = end + 1;
            if (!line.startsWith("- [")) continue;
            int sep = line.indexOf("](./");
            if (sep <= 3) continue;
            String name = line.substring(3, sep).trim();
            int pathStart = sep + 4;
            int depth = 1;
            int pathEnd = -1;
            for (int i = pathStart; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0) {
                        pathEnd = i;
                        break;
                    }
                }
            }
            if (pathEnd <= pathStart) continue;
            String relPath = line.substring(pathStart, pathEnd).trim();
            String tail = line.substring(pathEnd + 1).trim();
            String source = "";
            if (tail.startsWith("by ")) {
                source = tail.substring(3).trim();
            }
            if (!name.isEmpty() && !relPath.isEmpty()) {
                result.add(new Entry(name, relPath, source));
            }
        }
        return result;
    }

    public static List<Entry> filter(List<Entry> entries, String query, int maxResults) {
        if (entries == null || entries.isEmpty() || maxResults <= 0) return Collections.emptyList();
        String trimmed = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            int count = Math.min(entries.size(), maxResults);
            return new ArrayList<>(entries.subList(0, count));
        }
        String[] tokens = trimmed.split("\\s+");
        List<Entry> prefixMatches = new ArrayList<>();
        List<Entry> otherMatches = new ArrayList<>();
        for (Entry e : entries) {
            boolean ok = true;
            for (String tok : tokens) {
                if (!e.searchKey.contains(tok)) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            if (e.searchKey.startsWith(tokens[0])) {
                prefixMatches.add(e);
            } else {
                otherMatches.add(e);
            }
            if (prefixMatches.size() >= maxResults) break;
        }
        if (prefixMatches.size() < maxResults) {
            int need = maxResults - prefixMatches.size();
            int take = Math.min(need, otherMatches.size());
            for (int i = 0; i < take; i++) {
                prefixMatches.add(otherMatches.get(i));
            }
        }
        return prefixMatches;
    }

    public static void loadIndexAsync(Context context, boolean forceRefresh, IndexCallback callback) {
        if (!forceRefresh && memoryCache != null && !memoryCache.isEmpty()) {
            if (callback != null) callback.onLoaded(memoryCache);
            return;
        }
        final Context app = context != null ? context.getApplicationContext() : null;
        IO_EXEC.execute(() -> {
            try {
                String markdown = null;
                File cacheFile = app != null ? new File(app.getCacheDir(), CACHE_FILE_NAME) : null;
                if (!forceRefresh && cacheFile != null && cacheFile.isFile()) {
                    long age = System.currentTimeMillis() - cacheFile.lastModified();
                    if (age >= 0 && age < CACHE_TTL_MS) {
                        markdown = readFile(cacheFile);
                    }
                }
                if (markdown == null || markdown.isEmpty()) {
                    markdown = fetchUrl(INDEX_URL, MAX_INDEX_BYTES);
                    if (cacheFile != null && !markdown.isEmpty()) {
                        writeFile(cacheFile, markdown);
                    }
                }
                List<Entry> parsed = parseIndex(markdown);
                if (parsed.isEmpty()) {
                    postError(callback, "Empty AutoEq index");
                    return;
                }
                memoryCache = parsed;
                postMain(() -> {
                    if (callback != null) callback.onLoaded(parsed);
                });
            } catch (IOException | RuntimeException e) {
                postError(callback, e.getMessage());
            }
        });
    }

    public static void loadProfileAsync(Entry entry, ProfileCallback callback) {
        if (entry == null) {
            if (callback != null) callback.onError("No entry selected");
            return;
        }
        IO_EXEC.execute(() -> {
            try {
                String text = fetchUrl(entry.parametricEqUrl(), MAX_PROFILE_BYTES);
                EqualizerDsp.Profile profile = AutoEqParser.parse(text);
                if (profile == null) {
                    postMain(() -> {
                        if (callback != null) callback.onError("No valid EQ filters");
                    });
                    return;
                }
                postMain(() -> {
                    if (callback != null) callback.onLoaded(entry, profile);
                });
            } catch (IOException | RuntimeException e) {
                postMain(() -> {
                    if (callback != null) callback.onError(e.getMessage());
                });
            }
        });
    }

    private static String encodeRelativePath(String path) {
        if (path == null || path.isEmpty()) return "";
        String[] segments = path.split("/");
        StringBuilder out = new StringBuilder(path.length() + 16);
        for (String seg : segments) {
            if (seg.isEmpty()) continue;
            if (out.length() > 0) out.append('/');
            out.append(encodePathSegmentPreservingEscapes(seg));
        }
        return out.toString();
    }

    private static String encodePathSegmentPreservingEscapes(String segment) {
        StringBuilder out = new StringBuilder(segment.length() + 8);
        int runStart = 0;
        int len = segment.length();
        for (int i = 0; i < len; ) {
            if (segment.charAt(i) == '%' && i + 2 < len
                    && isHexDigit(segment.charAt(i + 1))
                    && isHexDigit(segment.charAt(i + 2))) {
                if (i > runStart) {
                    out.append(encodePathSegment(segment.substring(runStart, i)));
                }
                out.append(segment, i, i + 3);
                i += 3;
                runStart = i;
            } else {
                i++;
            }
        }
        if (runStart < len) {
            out.append(encodePathSegment(segment.substring(runStart)));
        }
        return out.toString();
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F');
    }

    static String encodePathSegment(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8")
                    .replace("+", "%20")
                    .replace("%28", "(")
                    .replace("%29", ")");
        } catch (Exception ignored) {
            return segment.replace(" ", "%20");
        }
    }

    private static void postMain(Runnable action) {
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        handler.post(action);
    }

    private static void postError(IndexCallback callback, String msg) {
        postMain(() -> {
            if (callback != null) callback.onError(msg == null ? "Network error" : msg);
        });
    }

    private static String fetchUrl(String urlStr, int maxBytes) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "ApplePatches/1.0");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                return readStream(in, maxBytes);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readStream(in, MAX_INDEX_BYTES);
        }
    }

    private static void writeFile(File file, String content) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    private static String readStream(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Response exceeds size limit");
            }
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
