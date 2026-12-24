package com.watermeter.core;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PrefsTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Before
    public void useTemporaryPreferences() throws Exception {
        File file = temporaryFolder.newFile("water_prefs.properties");
        System.setProperty("watermeter.prefs", file.getAbsolutePath());
    }

    @After
    public void clearOverride() {
        System.clearProperty("watermeter.prefs");
    }

    @Test
    public void savesAndLoadsAllFields() {
        WaterParams expected = new WaterParams(
                7, 12345, 678, 2, 50, 999, 321, 11, 22, 33, 44, 55, 1
        );
        assertTrue(Prefs.save(expected));
        assertEquals(expected, Prefs.load());
        assertNull(Prefs.lastDeviceNumber());
    }

    @Test
    public void remembersOnlyLastDeviceNumber() {
        assertTrue(Prefs.setLastDeviceNumber(1001));
        assertEquals(Integer.valueOf(1001), Prefs.lastDeviceNumber());
        assertTrue(Prefs.setLastDeviceNumber(2002));
        assertEquals(Integer.valueOf(2002), Prefs.lastDeviceNumber());
    }

    @Test
    public void resetRestoresDefaults() {
        assertTrue(Prefs.save(new WaterParams(
                7, 12345, 678, 2, 50, 999, 321, 11, 22, 33, 44, 55, 1
        )));
        assertTrue(Prefs.reset());
        assertEquals(WaterParams.defaults(), Prefs.load());
    }
}
