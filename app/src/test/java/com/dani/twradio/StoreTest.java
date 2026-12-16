package com.dani.twradio;

import static org.junit.Assert.*;

import org.junit.Test;

/** The merging rules are the most delicate part of the app: these pin them down. */
public class StoreTest {

    private static Store fresh() throws Exception {
        Store s = Store.forTest();
        s.lists.add(new Store.PresetList("test"));
        s.activeList = 0;
        return s;
    }

    @Test public void samePiOnTwoFrequenciesIsOneStation() throws Exception {
        Store s = fresh();
        Store.Station a = s.observe(9480, "GALEY E", 0x441C, false);
        Store.Station b = s.observe(10650, "GALEY IL", 0x441C, false);
        assertSame(a, b);
        assertEquals(1, s.stations.size());
        assertEquals(2, a.freqs.size());
    }

    @Test public void echoesBesideAStationJoinTheCentre() throws Exception {
        Store s = fresh();
        s.observe(9740, "GIMEL", 0x42E3, false);
        s.observe(9750, "GIMEL", 0x42E3, false);
        Store.Station st = s.observe(9760, "GIMEL", 0x42E3, false);
        assertEquals(1, st.freqs.size());
        assertEquals(9750, st.freqs.get(0).raw);
        assertTrue(st.ghosts.contains(9740));
        assertTrue(st.ghosts.contains(9760));
    }

    @Test public void realTransmittersPointTwoApartStaySeparate() throws Exception {
        Store s = fresh();
        s.observe(9280, "KOLHAI J", 0x4414, false);
        Store.Station st = s.observe(9300, "KOLHAI J", 0x4414, false);
        assertEquals(2, st.freqs.size());
    }

    @Test public void frequenciesSnapToTheTenthGrid() throws Exception {
        Store s = fresh();
        Store.Station st = s.observe(9285, "X", 0x1111, false);
        assertEquals(9290, st.freqs.get(0).raw);
    }

    @Test public void mergeMovesButtonsAndKeepsOnePerList() throws Exception {
        Store s = fresh();
        Store.Station a = s.observe(9000, "AAA", 0x1001, false);
        Store.Station b = s.observe(9500, "BBB", 0x1002, false);
        s.active().set(0, a.id);
        s.active().set(1, b.id);
        s.merge(a, b);
        assertEquals(1, s.stations.size());
        assertEquals(a.id, s.active().get(0));
        assertEquals(1, s.active().size());
        assertTrue(a.knowsName("BBB"));
    }

    @Test public void splitMakesAFrequencyItsOwnStation() throws Exception {
        Store s = fresh();
        s.observe(9000, "AAA", 0x1001, false);
        Store.Station a = s.observe(9500, "AAA", 0x1001, false);
        Store.Station other = s.split(a, 9500);
        assertNotNull(other);
        assertEquals(2, s.stations.size());
        assertNull(a.find(9500));
    }

    @Test public void unnamedButtonFollowsWhenTheStationIsRecognised() throws Exception {
        Store s = fresh();
        Store.Station bare = s.observe(8930, "", 0, false);
        if (bare == null) return; // nothing is stored without RDS: nothing to follow
        s.active().set(0, bare.id);
        Store.Station named = s.observe(8930, "GALEY IL", 0x441C, false);
        assertEquals(named.id, s.active().get(0));
    }

    @Test public void attachJoinsAnUnnamedFrequencyWithItsButton() throws Exception {
        Store s = fresh();
        Store.Station g = s.observe(10650, "GALEY IL", 0x441C, false);
        Store.Station bare = new Store.Station();
        bare.id = "F:8930";
        bare.freqs.add(new Store.Freq(8930));
        s.stations.put(bare.id, bare);
        s.active().set(0, bare.id);
        s.attachFreq(g, 8930);
        assertNotNull(g.find(8930));
        assertFalse(s.stations.containsKey("F:8930"));
        assertEquals(g.id, s.active().get(0));
    }

    @Test public void backupRoundTripKeepsEverything() throws Exception {
        Store s = fresh();
        Store.Station a = s.observe(9480, "GALEY E", 0x441C, false);
        s.observe(9740, "GIMEL", 0x42E3, false);
        s.observe(9750, "GIMEL", 0x42E3, false);
        s.active().set(0, a.id);
        s.active().area = "1:2";
        s.afWanted = true;
        s.scannedAreas.add("3:4");
        s.builtInVersion = Store.BUILT_IN_VERSION;   // an older backup would get the built-in stations added
        String json = s.toJson();
        Store t = Store.forTest();
        t.restore(json);
        assertEquals(json, t.toJson());
        assertTrue(t.afWanted);
        assertEquals("1:2", t.active().area);
        assertTrue(t.scannedAreas.contains("3:4"));
    }

    @Test public void anotherStationOnTheSameFrequencyDoesNotTakeItAway() throws Exception {
        Store s = fresh();
        Store.Station galey = s.observe(9480, "GALEY E", 0x441C, false);
        s.observe(10650, "GALEY IL", 0x441C, false);
        s.active().set(0, galey.id);
        Store.Station other = s.observe(9480, "MONTE CA", 0x5A01, false);
        assertNotSame(galey, other);
        assertNotNull(galey.find(9480));   // still Galey's frequency (elsewhere)
        assertEquals(2, galey.freqs.size());
        assertEquals(galey.id, s.active().get(0)); // the button did not change
    }

    @Test public void aNamedStationWinsOverAnUnnamedEntryOnTheSameFrequency() throws Exception {
        Store s = fresh();
        Store.Station kb = s.observe(10570, "k.barama", 0x4416, false);
        Store.Station bare = new Store.Station();
        bare.id = "F:9210";
        bare.freqs.add(new Store.Freq(9210));
        s.stations.put(bare.id, bare);
        kb.freqs.add(new Store.Freq(9210));
        assertSame(kb, s.byFreq(9210));
    }
}
