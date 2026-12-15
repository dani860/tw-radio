package com.dani.twradio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class SeedTest {
    @Test public void sameFrequencyDifferentStationByRegion() {
        // 102.0: Radio Tel Aviv in the centre, Radio Eilat in Eilat
        assertEquals("רדיו תל אביב", Seed.guessAt(10200, 32.08, 34.78));
        assertEquals("רדיו אילת", Seed.guessAt(10200, 29.55, 34.95));
    }

    @Test public void smallestRegionWins() {
        // Tsfat lies inside the northern region too; its own table answers
        assertEquals("כאן גימל", Seed.guessAt(8810, 32.965, 35.496));
    }

    @Test public void outsideEveryRegionIsUnknown() {
        assertNull(Seed.guessAt(9210, 30.6, 34.8));   // Mitzpe Ramon area: no table
    }

    @Test public void kolBaramaJerusalem() {
        assertEquals("קול ברמה", Seed.guessAt(9210, 31.80, 35.20));
        assertEquals("קול ברמה", Seed.guessAt(10570, 31.80, 35.20));
    }
}
