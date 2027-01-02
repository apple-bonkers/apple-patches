package app.applepatches.extension.amazon;

import android.webkit.WebView;

public final class AmazonUpsellFilter {
    private static final String HIDE_UPSELLS_JS = "(function(){"
            + "var id='applepatches-amazon-upsells';"
            + "if(!document.getElementById(id)){"
            + "var s=document.createElement('style');s.id=id;"
            + "s.textContent='"
            + "[data-cel-widget*=\"amazon-live\"],"
            + ".amazon-live-widget,"
            + "[data-cel-widget*=\"prime_\"],"
            + "[data-cel-widget*=\"audible\"],"
            + "[data-cel-widget*=\"kindle_unlimited\"],"
            + "[data-cel-widget*=\"cbcc\"],"
            + "[data-cel-widget*=\"sns_upsell\"],"
            + "[id*=\"sns-upsell\"],"
            + ".sns-banner,"
            + ".prime-upsell-banner,"
            + "#prime-popover-trigger,"
            + "#prime-header-badge,"
            + "#nav-swmslot,"
            + "#sims-fbt,"
            + "[data-cel-widget*=\"desktop-dp-sims\"],"
            + "[data-cel-widget*=\"sims-consolidated\"],"
            + "[data-cel-widget*=\"p13n-\"],"
            + "[data-cel-widget*=\"fbt\"]"
            + "{display:none!important;}"
            + "';"
            + "(document.head||document.documentElement).appendChild(s);"
            + "}"
            + "})();";

    private AmazonUpsellFilter() {}

    public static void injectUpsellHideCss(WebView view) {
        if (view == null) return;
        try {
            view.evaluateJavascript(HIDE_UPSELLS_JS, null);
        } catch (Throwable ignored) {
        }
    }
}
