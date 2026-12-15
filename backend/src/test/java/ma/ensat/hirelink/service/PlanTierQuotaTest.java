package ma.ensat.hirelink.service;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Formules du 30/11/2026 : Gratuit / HireLink Pro (entreprise), Gratuit / Pro (candidat). */
class PlanTierQuotaTest {

    @Test
    void mappingLegacyAliases() {
        assertEquals(PlanTier.ESSENTIEL, PlanTier.normalize(PlanTier.ACCES, Role.RECRUTEUR));
        assertEquals(PlanTier.PROFESSIONNEL, PlanTier.normalize(PlanTier.PREMIUM, Role.RECRUTEUR));
        assertEquals(PlanTier.PROFESSIONNEL, PlanTier.normalize(PlanTier.ENTREPRISE, Role.RECRUTEUR));
        assertEquals(PlanTier.GRATUIT, PlanTier.normalize(PlanTier.ESSENTIEL, Role.CANDIDAT));
        assertEquals(PlanTier.GRATUIT, PlanTier.normalize(null, Role.CANDIDAT));
    }

    @Test
    void recruiterQuotas() {
        assertEquals(1, PlanTier.ESSENTIEL.seatLimit());
        assertEquals(20, PlanTier.ESSENTIEL.monthlyPublishLimit());
        assertFalse(PlanTier.ESSENTIEL.unlimitedOffers());
        assertEquals(5, PlanTier.PROFESSIONNEL.seatLimit());
        assertTrue(PlanTier.PROFESSIONNEL.unlimitedOffers());
        assertEquals(-1, PlanTier.PROFESSIONNEL.monthlyPublishLimit());
        // Plus de plafond d'offres actives par formule : seul le garde-fou technique reste.
        assertEquals(PlanSettings.ACTIVE_OFFERS_SAFETY_CAP, PlanTier.ESSENTIEL.activeOfferLimit());
        assertEquals(PlanSettings.ACTIVE_OFFERS_SAFETY_CAP, PlanTier.PROFESSIONNEL.activeOfferLimit());
        assertEquals(5, PlanTier.ESSENTIEL.defaultAiCredits());
        assertEquals(400, PlanTier.PROFESSIONNEL.defaultAiCredits());
        assertEquals(299, PlanTier.PROFESSIONNEL.defaultMonthlyMadTtc());
        assertEquals("Gratuit", PlanTier.ESSENTIEL.displayLabel());
        assertEquals("HireLink Pro", PlanTier.PROFESSIONNEL.displayLabel());
        assertEquals("HireLink Pro", PlanTier.ENTREPRISE.displayLabel());
    }

    @Test
    void candidateQuotas() {
        assertEquals(5, PlanTier.GRATUIT.defaultAiCredits());
        assertTrue(PlanTier.GRATUIT.rollingThirtyDayCredits());
        assertEquals(500, PlanTier.PERFORMANCE.defaultAiCredits());
        assertEquals(49, PlanTier.PERFORMANCE.defaultMonthlyMadTtc());
        assertFalse(PlanTier.PERFORMANCE.rollingThirtyDayCredits());
        assertEquals("Pro", PlanTier.PERFORMANCE.displayLabel());
    }
}
