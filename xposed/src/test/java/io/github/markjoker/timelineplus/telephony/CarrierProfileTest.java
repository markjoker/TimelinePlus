package io.github.markjoker.timelineplus.telephony;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CarrierProfileTest {
    @Test
    public void operatorPropertiesAreOverridden() {
        assertEquals("310030", CarrierProfile.propertyOverride("gsm.operator.numeric"));
        assertEquals("310030", CarrierProfile.propertyOverride("gsm.sim.operator.numeric"));
        assertEquals("us", CarrierProfile.propertyOverride("gsm.operator.iso-country"));
        assertEquals("us", CarrierProfile.propertyOverride("gsm.sim.operator.iso-country"));
    }

    @Test
    public void slotSuffixesAreAccepted() {
        assertEquals("310030", CarrierProfile.propertyOverride("gsm.sim.operator.numeric.0"));
        assertEquals("310030", CarrierProfile.propertyOverride("gsm.operator.numeric,1"));
        assertEquals("us", CarrierProfile.propertyOverride("gsm.operator.iso-country.12"));
    }

    @Test
    public void otherKeysPassThrough() {
        assertNull(CarrierProfile.propertyOverride(null));
        assertNull(CarrierProfile.propertyOverride(""));
        assertNull(CarrierProfile.propertyOverride("ro.build.version.sdk"));
        assertNull(CarrierProfile.propertyOverride("gsm.operator.alpha"));
        // 后缀必须是分隔符加数字
        assertNull(CarrierProfile.propertyOverride("gsm.operator.numeric."));
        assertNull(CarrierProfile.propertyOverride("gsm.operator.numeric.x"));
        assertNull(CarrierProfile.propertyOverride("gsm.operator.numeric.0a"));
        assertNull(CarrierProfile.propertyOverride("gsm.operator.numericx"));
        assertNull(CarrierProfile.propertyOverride("xgsm.operator.numeric"));
    }

    @Test
    public void profileValuesAreConsistent() {
        assertEquals(CarrierProfile.MCC_TEXT + CarrierProfile.MNC_TEXT, CarrierProfile.MCC_MNC);
        assertEquals(String.valueOf(CarrierProfile.MCC), CarrierProfile.MCC_TEXT);
        assertEquals(CarrierProfile.MNC, Integer.parseInt(CarrierProfile.MNC_TEXT));
        assertEquals(CarrierProfile.COUNTRY.toUpperCase(java.util.Locale.ROOT), CarrierProfile.COUNTRY_UPPER);
    }
}
