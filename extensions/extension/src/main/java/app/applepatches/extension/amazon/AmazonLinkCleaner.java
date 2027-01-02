package app.applepatches.extension.amazon;

import android.content.Intent;
import android.os.Bundle;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AmazonLinkCleaner {
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"')]+");
    private static final Pattern ASIN_PATTERN = Pattern.compile(
            "(?:/dp/|/gp/product/|/gp/aw/d/|/product/)([A-Z0-9]{10})(?:[/?#]|$)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern AMAZON_HOST_PATTERN = Pattern.compile(
            "(?:^|\\.)amazon\\.(com|co\\.uk|de|ca|fr|it|es|co\\.jp|in|com\\.au|com\\.mx|com\\.br|nl|se|pl|sg|ae|sa|com\\.tr|eg|com\\.be)$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> TRACKING_PARAMS = Set.of(
            "ref", "ref_", "tag", "linkcode", "camp", "creative", "creativeasin",
            "qid", "sr", "sprefix", "crid", "dib", "dib_tag", "th", "psc", "ie",
            "social_share", "starsleft", "skiptwisterog", "fbclid", "gclid",
            "mcid", "hvadid", "hvpos", "hvnetw", "hvrand", "hvpone", "hvptwo",
            "hvqmt", "hvdev", "hvdvcmdl", "hvlocint", "hvlocphy", "hvtargid",
            "hydadcr", "ufe"
    );

    private AmazonLinkCleaner() {}

    public static void cleanShareIntent(Intent intent) {
        if (intent == null) return;
        try {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null && !text.isEmpty()) {
                String cleaned = cleanUrlsInText(text);
                if (!cleaned.equals(text)) {
                    intent.putExtra(Intent.EXTRA_TEXT, cleaned);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                String url = extras.getString("url");
                if (url != null && !url.isEmpty()) {
                    String cleaned = cleanUrl(url);
                    if (!cleaned.equals(url)) {
                        intent.putExtra("url", cleaned);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static String cleanUrlsInText(String text) {
        if (text == null || text.isEmpty()) return text;
        Matcher m = URL_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        boolean changed = false;
        while (m.find()) {
            String original = m.group();
            String cleaned = cleanUrl(original);
            if (!cleaned.equals(original)) {
                changed = true;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(cleaned));
        }
        if (!changed) return text;
        m.appendTail(sb);
        return sb.toString();
    }

    public static String cleanUrl(String url) {
        if (url == null || url.isEmpty()) return url;
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return url;
        }
        String host = uri.getHost();
        if (host == null) return url;
        Matcher hostMatch = AMAZON_HOST_PATTERN.matcher(host);
        if (!hostMatch.find()) return url;

        String tld = hostMatch.group(1).toLowerCase(Locale.US);
        String path = uri.getRawPath();
        if (path != null) {
            // Strip trailing /ref=... segment from Amazon paths.
            int refIdx = path.indexOf("/ref=");
            String normalizedPath = refIdx >= 0 ? path.substring(0, refIdx) : path;
            Matcher asinMatch = ASIN_PATTERN.matcher(normalizedPath);
            if (asinMatch.find()) {
                return "https://www.amazon." + tld + "/dp/" + asinMatch.group(1).toUpperCase(Locale.US);
            }
            path = normalizedPath;
        }

        String rawQuery = uri.getRawQuery();
        String filteredQuery = null;
        if (rawQuery != null && !rawQuery.isEmpty()) {
            StringBuilder qb = new StringBuilder();
            for (String pair : rawQuery.split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                String key = (eq >= 0 ? pair.substring(0, eq) : pair).toLowerCase(Locale.US);
                if (isTrackingParam(key)) continue;
                if (qb.length() > 0) qb.append('&');
                qb.append(pair);
            }
            if (qb.length() > 0) {
                filteredQuery = qb.toString();
            }
        }

        try {
            return new URI(
                    uri.getScheme() != null ? uri.getScheme() : "https",
                    uri.getRawAuthority(),
                    path,
                    filteredQuery,
                    null
            ).toString();
        } catch (URISyntaxException e) {
            return url;
        }
    }

    private static boolean isTrackingParam(String lowerKey) {
        return TRACKING_PARAMS.contains(lowerKey)
                || lowerKey.startsWith("pd_rd_")
                || lowerKey.startsWith("pf_rd_")
                || lowerKey.startsWith("utm_")
                || lowerKey.startsWith("content-id");
    }
}
