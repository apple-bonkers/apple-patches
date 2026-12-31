package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpatialDeviceProfilesTest {
    @Test
    public void classifiesSonyAndSennheiserHeadsets() {
        assertTrue(SpatialDeviceProfiles.isLikelySonyHeadTrackingHeadset("WH-1000XM5"));
        assertTrue(SpatialDeviceProfiles.isLikelySonyHeadTrackingHeadset("Sony WF-1000XM6"));
        assertTrue(SpatialDeviceProfiles.isLikelySonyHeadTrackingHeadset("ULT WEAR"));
        assertFalse(SpatialDeviceProfiles.isLikelySonyHeadTrackingHeadset("MOMENTUM 4"));

        assertTrue(SpatialDeviceProfiles.isLikelySennheiserHeadset("MOMENTUM 4"));
        assertTrue(SpatialDeviceProfiles.isLikelySennheiserHeadset("Sennheiser HD 650"));
        assertTrue(SpatialDeviceProfiles.isLikelySennheiserHeadset("MTW4"));
        assertFalse(SpatialDeviceProfiles.isLikelySennheiserHeadset("WH-1000XM5"));
    }

    @Test
    public void deviceKeyPrefersAddressThenNameThenType() {
        assertEquals("addr:AA:BB:CC:DD:EE:FF",
                SpatialDeviceProfiles.deviceKey(8, "WH-1000XM5", "aa:bb:cc:dd:ee:ff"));
        assertEquals("name:4:hd 600",
                SpatialDeviceProfiles.deviceKey(4, "HD 600", "00:00:00:00:00:00"));
        assertEquals("type:2",
                SpatialDeviceProfiles.deviceKey(2, "", null));
    }

    @Test
    public void samsungSonyNoteOnlyShowsWhenHeadTrackerUnavailable() {
        SpatialDeviceProfiles.StatusSnapshot samsungSonyNoHt = new SpatialDeviceProfiles.StatusSnapshot(
                1, true, true, false, true, false, "WH-1000XM5", "addr:1", true, false,
                SpatialDsp.MODE_OS_SPATIALIZER, false, false);
        assertTrue(samsungSonyNoHt.showSamsungSonyNote());

        SpatialDeviceProfiles.StatusSnapshot pixelSonyHt = new SpatialDeviceProfiles.StatusSnapshot(
                1, true, true, true, false, true, "WH-1000XM5", "addr:1", true, false,
                SpatialDsp.MODE_OS_SPATIALIZER, false, false);
        assertFalse(pixelSonyHt.showSamsungSonyNote());

        SpatialDeviceProfiles.StatusSnapshot samsungSennheiser = new SpatialDeviceProfiles.StatusSnapshot(
                0, false, false, false, true, false, "MOMENTUM 4", "addr:2", false, true,
                SpatialDsp.MODE_CROSSFEED, false, false);
        assertFalse(samsungSennheiser.showSamsungSonyNote());
    }

    @Test
    public void suggestedPresetsMatchHardwareCapabilities() {
        assertEquals(SpatialDsp.MODE_OS_SPATIALIZER,
                SpatialDeviceProfiles.suggestedPreset("WH-1000XM5", true).mode);
        assertEquals(SpatialDsp.MODE_BINAURAL_ATMOS,
                SpatialDeviceProfiles.suggestedPreset("WH-1000XM5", false).mode);
        assertEquals(SpatialDsp.MODE_CROSSFEED,
                SpatialDeviceProfiles.suggestedPreset("MOMENTUM 4", false).mode);
    }
}
