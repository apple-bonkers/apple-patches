package app.applepatches.extension.amazon;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    public void darkModeScriptSetsPaletteAndPreservesMedia() {
        String js = AmazonWebViewHelper.buildDarkModeJs();
        assertTrue(js.contains("applepatches-amazon-dark"));
        assertTrue(js.contains("color-scheme"));
        assertTrue(js.contains("#0F1111"));
        assertTrue(js.contains("#171B20"));
        assertTrue(js.contains("#F0F2F2"));
        assertTrue(js.contains("brightness(0.92)"));
        assertTrue(js.contains("MutationObserver"));
        assertFalse(js.contains("invert("));
    }
}
