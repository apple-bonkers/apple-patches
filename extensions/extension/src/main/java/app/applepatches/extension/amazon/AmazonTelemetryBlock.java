package app.applepatches.extension.amazon;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.Set;

public final class AmazonTelemetryBlock {
    private static final byte[] EMPTY_BYTES = new byte[0];

    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "api.mshop.bdtelemetry.amazon",
            "bdtelemetry.amazon",
            "device-metrics-us.amazon.com",
            "device-metrics-us-2.amazon.com",
            "device-metrics-eu.amazon.com",
            "device-metrics-eu-2.amazon.com",
            "device-metrics-jp.amazon.com",
            "device-metrics-jp-2.amazon.com",
            "minerva.devices.a2z.com",
            "fls-na.amazon.com",
            "fls-eu.amazon.com",
            "fls-fe.amazon.com",
            "unagi.amazon.com",
            "unagi-na.amazon.com",
            "unagi-eu.amazon.com",
            "unagi-fe.amazon.com",
            "mads-eu.amazon.com",
            "s.amazon-adsystem.com",
            "assoc-amazon.com",
            "google-analytics.com",
            "googletagmanager.com",
            "scorecardresearch.com",
            "app-measurement.com",
            "branch.io"
    );

    private AmazonTelemetryBlock() {}

    public static WebResourceResponse intercept(WebResourceRequest request) {
        if (request == null) return null;
        try {
            Uri uri = request.getUrl();
            if (uri == null) return null;
            if (isBlockedHost(uri.getHost())) {
                return new WebResourceResponse(
                        "text/plain",
                        "utf-8",
                        204,
                        "No Content",
                        null,
                        new ByteArrayInputStream(EMPTY_BYTES)
                );
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean isBlockedHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String candidate = host.toLowerCase(Locale.US);
        int end = candidate.length();
        while (end > 0 && candidate.charAt(end - 1) == '.') {
            end--;
        }
        if (end == 0) return false;
        if (end < candidate.length()) {
            candidate = candidate.substring(0, end);
        }
        int pos = 0;
        while (true) {
            String suffix = pos == 0 ? candidate : candidate.substring(pos);
            if (BLOCKED_HOSTS.contains(suffix)) {
                return true;
            }
            int dot = candidate.indexOf('.', pos);
            if (dot < 0 || dot + 1 >= candidate.length()) {
                return false;
            }
            pos = dot + 1;
        }
    }
}
