package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AutoEqDatabaseTest {
    @Test
    public void parsesIndexLinesAndBuildsRawUrls() {
        String sample = ""
                + "# Index\n"
                + "Some description\n"
                + "- [1MORE Quad Driver](./oratory1990/in-ear/1MORE%20Quad%20Driver) by oratory1990\n"
                + "- [Sony WH-1000XM5 (ANC On)](./Rtings/Bruel%20&%20Kjaer%205128%20over-ear/Sony%20WH-1000XM5%20(ANC%20On)) by Rtings on B&K 5128\n";
        List<AutoEqDatabase.Entry> entries = AutoEqDatabase.parseIndex(sample);
        assertEquals(2, entries.size());
        assertEquals("1MORE Quad Driver", entries.get(0).name);
        assertEquals("oratory1990", entries.get(0).source);
        assertEquals(
                "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/oratory1990/in-ear/1MORE%20Quad%20Driver/1MORE%20Quad%20Driver%20ParametricEQ.txt",
                entries.get(0).parametricEqUrl());
        assertTrue(entries.get(1).parametricEqUrl().endsWith("/Sony%20WH-1000XM5%20(ANC%20On)%20ParametricEQ.txt"));
    }

    @Test
    public void filtersByMultiTokenCaseInsensitiveQuery() {
        String sample = ""
                + "- [Sony WH-1000XM5](./oratory1990/over-ear/Sony%20WH-1000XM5) by oratory1990\n"
                + "- [Apple AirPods Pro 2](./crinacle/711%20in-ear/Apple%20AirPods%20Pro%202) by crinacle on 711\n"
                + "- [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990\n";
        List<AutoEqDatabase.Entry> entries = AutoEqDatabase.parseIndex(sample);

        List<AutoEqDatabase.Entry> xm5 = AutoEqDatabase.filter(entries, "xm5 oratory", 10);
        assertEquals(1, xm5.size());
        assertEquals("Sony WH-1000XM5", xm5.get(0).name);

        List<AutoEqDatabase.Entry> airpods = AutoEqDatabase.filter(entries, "airpods pro", 10);
        assertEquals(1, airpods.size());
        assertEquals("Apple AirPods Pro 2", airpods.get(0).name);

        assertEquals(2, AutoEqDatabase.filter(entries, "", 2).size());
    }
}
