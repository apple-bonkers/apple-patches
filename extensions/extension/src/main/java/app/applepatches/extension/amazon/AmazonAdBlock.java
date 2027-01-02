package app.applepatches.extension.amazon;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.Set;

public final class AmazonAdBlock {
    private static final byte[] EMPTY_BYTES = new byte[0];

    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "amazon-adsystem.com",
            "adsystem.amazon.com",
            "fls-na.amazon.com",
            "fls-eu.amazon.com",
            "fls-fe.amazon.com",
            "unagi.amazon.com",
            "unagi-na.amazon.com",
            "unagi-eu.amazon.com",
            "unagi-fe.amazon.com",
            "device-metrics-us.amazon.com",
            "device-metrics-eu.amazon.com",
            "device-metrics-jp.amazon.com",
            "doubleclick.net",
            "googlesyndication.com"
    );

    private static final String HIDE_ADS_JS = "(function(){"
            + "var id='applepatches-amazon-adblock';"
            + "if(!document.getElementById(id)){"
            + "var s=document.createElement('style');s.id=id;"
            + "s.textContent='"
            + "[data-component-type=\"sp-sponsored-result\"],"
            + ".AdHolder,"
            + "[data-ad-feedback],"
            + ".s-widget-sponsored-header,"
            + ".sb-h-ad,"
            + "[id^=\"ape_\"],"
            + "[data-cel-widget*=\"ad_placement\"],"
            + "[data-cel-widget*=\"sponsored\"],"
            + ".s-sponsored-label-info-icon"
            + "{display:none!important;}"
            + "';"
            + "(document.head||document.documentElement).appendChild(s);"
            + "}"
            + "})();";

    private AmazonAdBlock() {}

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

    public static void injectAdHideCss(WebView view) {
        if (view == null) return;
        try {
            view.evaluateJavascript(HIDE_ADS_JS, null);
        } catch (Throwable ignored) {
        }
    }
}
