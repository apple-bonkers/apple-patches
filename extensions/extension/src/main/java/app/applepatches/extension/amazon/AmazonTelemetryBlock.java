package app.applepatches.extension.amazon;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.util.Locale;

public final class AmazonTelemetryBlock {
    private static final String[] BLOCKED_HOST_SUFFIXES = {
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
            "branch.io",
    };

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
                        new ByteArrayInputStream(new byte[0])
                );
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean isBlockedHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String lower = host.toLowerCase(Locale.US);
        for (String suffix : BLOCKED_HOST_SUFFIXES) {
            if (lower.equals(suffix) || lower.endsWith("." + suffix)) {
                return true;
            }
        }
        return false;
    }
}
