package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AutoEqParserTest {
    @Test
    public void parsesParametricEqWithPreampAndShelves() {
        String text = ""
                + "Preamp: -6.2 dB\n"
                + "Filter 1: ON LSC Fc 105 Hz Gain 4.5 dB Q 0.70\n"
                + "Filter 2: ON PK Fc 1000 Hz Gain -3.0 dB Q 1.80\n"
                + "Filter 3: ON HSC Fc 10000 Hz Gain 2.5 dB Q 0.70\n";
        EqualizerDsp.Profile p = AutoEqParser.parse(text);
        assertNotNull(p);
        assertEquals(EqualizerDsp.PRESET_AUTO_EQ, p.preset);
        assertEquals(-6.2f, p.preampDb, 0.05f);
        assertEquals(4.5f, p.bassShelfDb, 0.05f);
        assertEquals(2.5f, p.trebleShelfDb, 0.05f);
        assertEquals(-3.0f, p.gainsDb[5], 0.05f);
        assertEquals(1.8f, p.qs[5], 0.05f);
    }

    @Test
    public void autoAttenuatesPreampWhenMissingAndBoostPresent() {
        String text = "Filter 1: ON PK Fc 63 Hz Gain 5.0 dB Q 1.2\n";
        EqualizerDsp.Profile p = AutoEqParser.parse(text);
        assertNotNull(p);
        assertEquals(-5.0f, p.preampDb, 0.05f);
        assertEquals(5.0f, p.gainsDb[1], 0.05f);
    }

    @Test
    public void parsesAndResamplesGraphicEqLine() {
        String text = "GraphicEQ: 20 -2.0; 63 4.0; 1000 0.0; 16000 -3.0";
        EqualizerDsp.Profile p = AutoEqParser.parse(text);
        assertNotNull(p);
        assertEquals(EqualizerDsp.PRESET_AUTO_EQ, p.preset);
        assertEquals(4.0f, p.gainsDb[1], 0.1f);
        assertEquals(0.0f, p.gainsDb[5], 0.1f);
        assertEquals(-3.0f, p.gainsDb[9], 0.1f);
        assertEquals(-4.0f, p.preampDb, 0.1f);
        assertFalse(p.isUnity());
    }

    @Test
    public void rejectsBlankOrInvalidInput() {
        assertNull(AutoEqParser.parse(""));
        assertNull(AutoEqParser.parse("hello world"));
        assertNull(AutoEqParser.parse(null));
    }
}
