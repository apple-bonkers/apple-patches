package app.applepatches.extension.amazon;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AmazonHelpersTest {

    public static final class FakeTab {
        final String name;
        FakeTab(String name) { this.name = name; }
        public String getStackName() { return name; }
    }

    public static final class AltFakeTab {
        final String name;
        AltFakeTab(String name) { this.name = name; }
        public String getStackName() { return name; }
    }

    @Test
    public void rufusFilterRemovesOnlyRufusAndAlexaTabs() {
        List<FakeTab> tabs = new ArrayList<>(Arrays.asList(
                new FakeTab("HOME"),
                new FakeTab("USER_PROFILE"),
                new FakeTab("CART"),
                new FakeTab("MENU"),
                new FakeTab("RUFUS_INGRESS"),
                new FakeTab("rufus")
        ));
        AmazonRufusFilter.filterTabs(tabs);
        assertEquals(4, tabs.size());
        for (FakeTab tab : tabs) {
            assertFalse(AmazonRufusFilter.isRufusStack(tab.getStackName()));
        }
    }

    @Test
    public void adBlockMatchesAmazonAdAndMetricsHostsOnly() {
        assertTrue(AmazonAdBlock.isBlockedHost("aax-us-east.amazon-adsystem.com"));
        assertTrue(AmazonAdBlock.isBlockedHost("sub.AAX-US-EAST.AMAZON-ADSYSTEM.COM."));
        assertTrue(AmazonAdBlock.isBlockedHost("amazon-adsystem.com"));
        assertTrue(AmazonAdBlock.isBlockedHost("unagi.amazon.com"));
        assertFalse(AmazonAdBlock.isBlockedHost("notamazon-adsystem.com"));
        assertFalse(AmazonAdBlock.isBlockedHost("www.amazon.com"));
        assertFalse(AmazonAdBlock.isBlockedHost("m.media-amazon.com"));
        assertFalse(AmazonAdBlock.isBlockedHost(""));
        assertFalse(AmazonAdBlock.isBlockedHost("."));
        assertFalse(AmazonAdBlock.isBlockedHost(null));
    }

    @Test
    public void linkCleanerShortensProductUrlsAndStripsTrackingParams() {
        assertEquals(
                "https://www.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com/Apple-MacBook-13-inch/dp/B08N5WRWNW/ref=sr_1_1?tag=abc-20&qid=123&pd_rd_w=xyz")
        );
        assertEquals(
                "https://www.amazon.co.uk/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.co.uk/gp/aw/d/b08n5wrwnw?ref_=cm_sw_r_cp_ud_dp&social_share=cm_sw_r")
        );
        assertEquals(
                "https://www.amazon.com/s?k=headphones",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com/s?k=headphones&crid=ABC&sprefix=head&ref=nb_sb_noss&tag=foo")
        );
        assertEquals(
                "Check this out: https://www.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrlsInText("Check this out: https://www.amazon.com/dp/B08N5WRWNW?tag=foo&ref=bar")
        );
        assertEquals(
                "https://example.com/item?ref=keep",
                AmazonLinkCleaner.cleanUrl("https://example.com/item?ref=keep")
        );
        // No double-encoding on non-ASIN URLs with percent-encoded query params.
        assertEquals(
                "https://www.amazon.com/s?k=wireless%20headphones",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com/s?k=wireless%20headphones&tag=foo&ref=nb_sb")
        );
        // Match ASIN even when /ref= precedes /dp/.
        assertEquals(
                "https://www.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com/ref=sr_1_1/dp/B08N5WRWNW?tag=foo")
        );
        // Preserve non-www/m subdomains while canonicalizing m.amazon.<tld>.
        assertEquals(
                "https://music.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://music.amazon.com/dp/B08N5WRWNW?tag=foo")
        );
        assertEquals(
                "https://www.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://m.amazon.com/dp/B08N5WRWNW?tag=foo")
        );
        // Trim trailing sentence punctuation before cleaning.
        assertEquals(
                "See https://www.amazon.com/dp/B08N5WRWNW.",
                AmazonLinkCleaner.cleanUrlsInText("See https://www.amazon.com/Apple-MacBook/dp/B08N5WRWNW.")
        );
        // Handle trailing DNS dot on ASIN and non-ASIN URLs.
        assertEquals(
                "https://www.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com./dp/B08N5WRWNW?tag=foo")
        );
        assertEquals(
                "https://music.amazon.com/dp/B08N5WRWNW",
                AmazonLinkCleaner.cleanUrl("https://music.amazon.com./dp/B08N5WRWNW?tag=foo")
        );
        assertEquals(
                "https://www.amazon.com/s?k=wireless%20headphones",
                AmazonLinkCleaner.cleanUrl("https://www.amazon.com./s?k=wireless%20headphones&tag=foo")
        );
    }

    @Test
    public void rufusFilterHandlesTurkishLocaleAndFixedSizeList() {
        Locale prev = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            assertTrue(AmazonRufusFilter.isRufusStack("ALEXA_AI"));
        } finally {
            Locale.setDefault(prev);
        }
        List<FakeTab> fixed = Arrays.asList(new FakeTab("HOME"), new FakeTab("RUFUS_INGRESS"));
        AmazonRufusFilter.filterTabs(fixed);
        assertEquals(2, fixed.size());
        // Cached Method refreshes cleanly across distinct runtime tab classes.
        List<Object> mixed = new ArrayList<>(Arrays.asList(
                new FakeTab("HOME"),
                new FakeTab("RUFUS_INGRESS"),
                new AltFakeTab("CART"),
                new AltFakeTab("ALEXA_AI")
        ));
        AmazonRufusFilter.filterTabs(mixed);
        assertEquals(2, mixed.size());
    }

    @Test
    public void externalBrowserSkipsAmazonAndAuthOrPaymentFlows() {
        assertTrue(AmazonExternalBrowser.shouldOpenExternal("https://example.org/review"));
        assertTrue(AmazonExternalBrowser.shouldOpenExternal("https://example.org/item?ref=3ds"));
        assertTrue(AmazonExternalBrowser.shouldOpenExternal("https://evil.com\\@www.amazon.com/"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://www.amazon.com/dp/B08N5WRWNW"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://www.amazon.com./dp/B08N5WRWNW"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://amzn.to/3abc123"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://www.amazon.co.uk/gp/cart"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://accounts.google.com/o/oauth2/auth"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://www.paypal.com/checkoutnow"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://secure.cardinalcommerce.com/challenge"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://3ds.bank.example/auth"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("https://example.com/captcha-check"));
        assertFalse(AmazonExternalBrowser.shouldOpenExternal("amazon://open"));
    }

    @Test
    public void telemetryBlockMatchesMetricsHostsOnly() {
        assertTrue(AmazonTelemetryBlock.isBlockedHost("api.mshop.bdtelemetry.amazon"));
        assertTrue(AmazonTelemetryBlock.isBlockedHost("device-metrics-us-2.amazon.com"));
        assertTrue(AmazonTelemetryBlock.isBlockedHost("sub.device-metrics-us-2.amazon.com."));
        assertTrue(AmazonTelemetryBlock.isBlockedHost("www.google-analytics.com"));
        assertTrue(AmazonTelemetryBlock.isBlockedHost("branch.io."));
        assertFalse(AmazonTelemetryBlock.isBlockedHost("notbranch.io"));
        assertFalse(AmazonTelemetryBlock.isBlockedHost("www.amazon.com"));
        assertFalse(AmazonTelemetryBlock.isBlockedHost("completion.amazon.com"));
        assertFalse(AmazonTelemetryBlock.isBlockedHost("m.media-amazon.com"));
        assertFalse(AmazonTelemetryBlock.isBlockedHost(""));
        assertFalse(AmazonTelemetryBlock.isBlockedHost("."));
        assertFalse(AmazonTelemetryBlock.isBlockedHost(null));
    }
}
