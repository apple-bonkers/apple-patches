package app.applepatches.extension.amazon;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AmazonHelpersTest {

    public static final class FakeTab {
        final String name;
        FakeTab(String name) { this.name = name; }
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
        assertTrue(AmazonAdBlock.isBlockedHost("amazon-adsystem.com"));
        assertTrue(AmazonAdBlock.isBlockedHost("unagi.amazon.com"));
        assertFalse(AmazonAdBlock.isBlockedHost("www.amazon.com"));
        assertFalse(AmazonAdBlock.isBlockedHost("m.media-amazon.com"));
    }

    @Test
    public void priceHistoryExtractsAsinAndRegion() {
        assertEquals("B08N5WRWNW", AmazonPriceHistory.extractAsin("https://www.amazon.com/dp/B08N5WRWNW?ref=sr_1_1"));
        assertEquals("B08N5WRWNW", AmazonPriceHistory.extractAsin("https://www.amazon.co.uk/gp/aw/d/b08n5wrwnw/"));
        assertNull(AmazonPriceHistory.extractAsin("https://www.amazon.com/s?k=headphones"));
        assertEquals("uk", AmazonPriceHistory.regionFromUrl("https://www.amazon.co.uk/dp/B08N5WRWNW"));
        assertEquals("de", AmazonPriceHistory.regionFromUrl("https://www.amazon.de/dp/B08N5WRWNW"));
        assertEquals("us", AmazonPriceHistory.regionFromUrl("https://www.amazon.com/dp/B08N5WRWNW"));
        assertTrue(AmazonPriceHistory.chartUrl("us", "B08N5WRWNW", "6m").contains("/us/B08N5WRWNW/"));
    }
}
