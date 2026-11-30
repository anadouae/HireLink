package ma.ensat.hirelink.service.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WadifaInfoWebJobSourceTest {

    @Test
    void wadifaIsMoroccoOnlyLicensedAndCached() {
        WadifaInfoWebJobSource source = new WadifaInfoWebJobSource(
                new JobGeoVerifier(),
                new WebJobFetchCache(),
                true,
                "https://www.wadifa-info.com/api/v1/concours",
                3600);

        assertEquals("WADIFA_INFO", source.code());
        assertEquals("Wadifa Info", source.label());
        assertEquals(java.util.Set.of("MA"), source.countryHints());
        assertTrue(source.isReady());
        assertTrue(source.coverageNote().contains("CC BY 4.0"));
        assertTrue(source.coverageNote().contains("Source"));
        assertTrue(source.fetch("aucune-offre-synthetique", "FR", null, 5).isEmpty());
        assertFalse(source.fetch("développeur", "FR", null, 5).size() > 200);
    }

    @Test
    void wadifaCanBeDisabledByConfiguration() {
        WadifaInfoWebJobSource source = new WadifaInfoWebJobSource(
                new JobGeoVerifier(),
                new WebJobFetchCache(),
                false,
                "https://www.wadifa-info.com/api/v1/concours",
                3600);
        assertFalse(source.isReady());
        assertTrue(source.notReadyReason().contains("désactivé"));
        assertTrue(source.fetch("développeur", "MA", "Rabat", 5).isEmpty());
    }
}
