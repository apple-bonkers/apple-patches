package app.applepatches.extension.amazon;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebView;

import java.util.Locale;
import java.util.regex.Pattern;

public final class AmazonExternalBrowser {
    private static final Pattern AMAZON_DOMAIN = Pattern.compile(
            "(?:^|\\.)(?:amazon\\.(?:com|co\\.uk|de|ca|fr|it|es|co\\.jp|in|com\\.au|com\\.mx|com\\.br|nl|se|pl|sg|ae|sa|com\\.tr|eg|com\\.be)"
                    + "|amzn\\.(?:to|eu|in|asia)"
                    + "|a\\.co"
                    + "|media-amazon\\.com"
                    + "|ssl-images-amazon\\.com"
                    + "|amazon-adsystem\\.com"
                    + "|images-amazon\\.com"
                    + "|primevideo\\.com"
                    + "|audible\\.com"
                    + "|goodreads\\.com"
                    + "|imdb\\.com"
                    + "|wholefoodsmarket\\.com"
                    + "|zappos\\.com)$",
            Pattern.CASE_INSENSITIVE
    );

    private static final String[] STAY_IN_APP_HOST_SUBSTRINGS = {
            "accounts.google.",
            "appleid.apple.",
            "arkoselabs",
            "stripe.",
            "paypal.",
            "affirm.",
            "klarna.",
            "cardinalcommerce",
    };

    private static final String[] STAY_IN_APP_URL_SUBSTRINGS = {
            "captcha",
            "recaptcha",
            "hcaptcha",
            "arkoselabs",
    };

    private static final Pattern THREE_DS_HOST_PATTERN = Pattern.compile(
            "(?:^|[.-])3ds(?:[.-]|$)|(?:^|\\.)acs\\."
    );

    private AmazonExternalBrowser() {}

    public static boolean maybeOpenExternal(WebView view, String url) {
        if (view == null || url == null || url.isEmpty()) return false;
        try {
            if (!shouldOpenExternal(url)) return false;
            Context context = view.getContext();
            if (context == null) return false;
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                return true;
            } catch (ActivityNotFoundException ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean shouldOpenExternal(String url) {
        if (url == null || url.isEmpty()) return false;
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false;
        String host = extractHost(lower);
        if (host == null || host.isEmpty()) return false;
        if (AMAZON_DOMAIN.matcher(host).find()) return false;
        for (String marker : STAY_IN_APP_HOST_SUBSTRINGS) {
            if (host.contains(marker)) return false;
        }
        if (THREE_DS_HOST_PATTERN.matcher(host).find()) return false;
        for (String marker : STAY_IN_APP_URL_SUBSTRINGS) {
            if (lower.contains(marker)) return false;
        }
        return true;
    }

    private static String extractHost(String lowerUrl) {
        int schemeEnd = lowerUrl.indexOf("://");
        if (schemeEnd < 0) return null;
        int start = schemeEnd + 3;
        int end = lowerUrl.length();
        for (int i = start; i < lowerUrl.length(); i++) {
            char c = lowerUrl.charAt(i);
            if (c == '/' || c == '\\' || c == '?' || c == '#' || c == ':') {
                end = i;
                break;
            }
        }
        if (end <= start) return null;
        String host = lowerUrl.substring(start, end);
        int at = host.lastIndexOf('@');
        if (at >= 0) {
            host = host.substring(at + 1);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }
}
