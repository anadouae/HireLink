package ma.ensat.hirelink.service;

import ma.ensat.hirelink.config.PlanSettings;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Règles pures des formules Gratuit / Pro (30/11/2026), sans base de données. */
class PlanFreeProRulesTest {

    // ---------- mise en avant : épinglage plafonné par page ----------

    @Test
    void boostedOffersArePinnedButCappedPerPage() {
        List<String> ranked = List.of("n0", "b1", "n2", "b3", "b4", "b5", "n6", "n7", "n8", "n9");
        List<String> out = SponsoredVisibilityService.pinBoosted(ranked, Set.of(1, 3, 4, 5), 5, 3);
        assertEquals(ranked.size(), out.size(), "aucune offre perdue");
        assertEquals(List.of("b1", "b3", "b4", "n0", "n2"), out.subList(0, 5), "3 offres mises en avant au plus en page 1");
        assertEquals("b5", out.get(5), "la suivante passe en tête de la page 2");
        assertTrue(Set.copyOf(out).containsAll(ranked));
    }

    @Test
    void withoutPageCapEveryBoostedRelevantOfferLeads() {
        List<String> ranked = List.of("n0", "b1", "n2", "b3", "b4", "b5", "n6");
        List<String> out = SponsoredVisibilityService.pinBoosted(ranked, Set.of(1, 3, 4, 5), 5,
                ma.ensat.hirelink.config.PlanSettings.SPONSORED_MAX_PER_PAGE);
        assertEquals(List.of("b1", "b3", "b4", "b5", "n0", "n2", "n6"), out);
    }

    @Test
    void noBoostLeavesRankingUntouched() {
        List<String> ranked = List.of("a", "b", "c");
        assertSame(ranked, SponsoredVisibilityService.pinBoosted(ranked, Set.of(), 20, 3));
    }

    // ---------- crédits IA HireLink Pro : 5 / semaine + 400 bonus / mois ----------

    @Test
    void proWeeklyCreditsAreUsedBeforeMonthlyBonus() {
        AiCreditService.ProAllowance fresh = AiCreditService.proAllowance(List.of(0), 5, 400, 7);
        assertEquals(5, fresh.weeklyRemaining());
        assertEquals(400, fresh.bonusRemaining());
        assertEquals(405, fresh.remaining());

        AiCreditService.ProAllowance a = AiCreditService.proAllowance(List.of(3), 5, 400, 4);
        assertEquals(2, a.weeklyRemaining());
        assertEquals(400, a.bonusRemaining(), "le bonus n'est pas touché tant qu'il reste du crédit hebdomadaire");

        // Semaine 1 : 12 utilisés (5 hebdo + 7 bonus) ; semaine en cours : 6 (5 hebdo + 1 bonus).
        AiCreditService.ProAllowance b = AiCreditService.proAllowance(List.of(12, 6), 5, 400, 2);
        assertEquals(0, b.weeklyRemaining());
        assertEquals(400 - 8, b.bonusRemaining());
        assertEquals(18, b.monthUsed());
        assertEquals(18 + 392, b.limit());
    }

    @Test
    void proBonusNeverGoesNegative() {
        AiCreditService.ProAllowance x = AiCreditService.proAllowance(List.of(500), 5, 400, 1);
        assertEquals(0, x.bonusRemaining());
        assertEquals(0, x.remaining());
    }

    // ---------- alerte instantanée Pro ----------

    @Test
    void alertThresholdFollowsConfig() {
        assertTrue(CandidateOfferAlertService.qualifies(PlanSettings.CANDIDATE_OFFER_ALERT_MIN_SCORE));
        assertTrue(CandidateOfferAlertService.qualifies(92.0));
        assertFalse(CandidateOfferAlertService.qualifies(PlanSettings.CANDIDATE_OFFER_ALERT_MIN_SCORE - 0.1));
        assertFalse(CandidateOfferAlertService.qualifies(null));
    }

    // ---------- qui voit le score ----------

    private static User candidate(PlanTier tier, Instant endsAt) {
        User u = new User();
        u.setRole(Role.CANDIDAT);
        u.setPlanTier(tier);
        u.setSubscriptionEndsAt(endsAt);
        return u;
    }

    private static Organization org(PlanTier tier, Instant endsAt) {
        Organization o = new Organization();
        o.setPlanTier(tier);
        o.setSubscriptionEndsAt(endsAt);
        return o;
    }

    @Test
    void scoreIsProOnlyForCandidates() {
        Instant future = Instant.now().plus(10, ChronoUnit.DAYS);
        Instant past = Instant.now().minus(1, ChronoUnit.DAYS);
        assertFalse(PlanSettings.candidateSeesMatch(candidate(PlanTier.GRATUIT, null)));
        assertFalse(PlanSettings.candidateSeesMatch(candidate(null, null)));
        assertTrue(PlanSettings.candidateSeesMatch(candidate(PlanTier.PERFORMANCE, future)));
        assertTrue(PlanSettings.candidateSeesMatch(candidate(PlanTier.PERFORMANCE, null)));
        assertFalse(PlanSettings.candidateSeesMatch(candidate(PlanTier.PERFORMANCE, past)), "abonnement expiré");
    }

    @Test
    void scoreIsProOnlyForRecruiters() {
        Instant future = Instant.now().plus(10, ChronoUnit.DAYS);
        assertFalse(PlanSettings.orgSeesMatch(org(PlanTier.ESSENTIEL, null)));
        assertFalse(PlanSettings.orgSeesMatch(null));
        assertTrue(PlanSettings.orgSeesMatch(org(PlanTier.PROFESSIONNEL, future)));
        assertTrue(PlanSettings.orgSeesMatch(org(PlanTier.ENTREPRISE, future)), "ancienne formule Entreprise = Pro");
        assertFalse(PlanSettings.orgSeesMatch(org(PlanTier.PROFESSIONNEL, Instant.now().minus(1, ChronoUnit.DAYS))));
    }
}
