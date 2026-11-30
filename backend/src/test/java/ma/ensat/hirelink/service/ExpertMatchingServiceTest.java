package ma.ensat.hirelink.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ExpertMatchingServiceTest {

    private static ExpertMatchingService.ExpertSignals expert(String main, Set<String> secondary, Set<String> skills,
                                                              Double avg, int count, int free) {
        return new ExpertMatchingService.ExpertSignals(main, secondary, skills, Set.of("CV", "ENTRETIEN"), avg, count, free);
    }

    @Test
    void correspondanceParfaite() {
        var c = new ExpertMatchingService.CandidateSignals(Set.of("Informatique"), Set.of("Java", "SQL", "Spring"), "CV");
        var r = ExpertMatchingService.score(c, expert("Informatique", Set.of(), Set.of("java", "sql", "spring", "docker"), 5.0, 1000, 5));
        assertTrue(r.score() >= 99, "score " + r.score());
        assertTrue(r.reasons().contains("Même domaine : informatique"));
        assertTrue(r.reasons().contains("3 compétences en commun"));
        assertTrue(r.reasons().stream().anyMatch(s -> s.startsWith("Propose le pack")));
    }

    @Test
    void domaineSecondaireRapporteMoinsQueLePrincipal() {
        var c = new ExpertMatchingService.CandidateSignals(Set.of("Finance"), Set.of(), null);
        int main = ExpertMatchingService.score(c, expert("Finance", Set.of(), Set.of(), null, 0, 0)).score();
        var sec = ExpertMatchingService.score(c, expert("Services", Set.of("Finance"), Set.of(), null, 0, 0));
        int none = ExpertMatchingService.score(c, expert("Services", Set.of(), Set.of(), null, 0, 0)).score();
        assertTrue(main > sec.score() && sec.score() > none);
        assertTrue(sec.reasons().contains("Domaine proche : finance"));
    }

    @Test
    void normaliseSurLesCriteresDisponibles() {
        // Candidat sans domaine, compétences ni pack : seuls la note et la disponibilité comptent (sur 20 points).
        var c = new ExpertMatchingService.CandidateSignals(Set.of(), Set.of(), null);
        var r = ExpertMatchingService.score(c, expert(null, Set.of(), Set.of(), null, 0, 3));
        // note a priori 3,5 -> 6,25 / 10 ; disponibilité 10 / 10 -> 16,25 / 20 = 81
        assertEquals(81, r.score());
        assertEquals(List.of("3 créneaux libres sous 14 jours"), r.reasons());
    }

    @Test
    void noteBayesienneNeFavorisePasUnSeulAvis() {
        assertEquals(3.5, ExpertMatchingService.bayesian(null, 0));
        double one = ExpertMatchingService.bayesian(5.0, 1);
        double many = ExpertMatchingService.bayesian(4.8, 40);
        assertTrue(many > one, one + " / " + many);
    }

    @Test
    void scoreEntierBorneEtDeterministe() {
        var c = new ExpertMatchingService.CandidateSignals(Set.of("Services"), Set.of("Recrutement"), "COMPLET");
        var e = expert("Informatique", Set.of(), Set.of(), 1.0, 50, 0);
        var a = ExpertMatchingService.score(c, e);
        assertEquals(a, ExpertMatchingService.score(c, e));
        assertTrue(a.score() >= 0 && a.score() <= 100);
        assertTrue(a.reasons().isEmpty());
    }

    @Test
    void domainesReconnusDansLeTexte() {
        assertEquals(Set.of("Informatique"), ExpertMatchingService.sectorsOf("Génie logiciel, Développeur Java"));
        assertTrue(ExpertMatchingService.sectorsOf("Ressources humaines - chargée de recrutement").contains("Services"));
        assertTrue(ExpertMatchingService.sectorsOf("Comptabilité et audit").contains("Finance"));
        assertFalse(ExpertMatchingService.sectorsOf("Architecture").contains("Informatique"));
    }

    @Test
    void competencesComparéesSansCasseNiAccents() {
        var c = new ExpertMatchingService.CandidateSignals(Set.of(), Set.of("Négociation"), null);
        var r = ExpertMatchingService.score(c, expert(null, Set.of(), Set.of("negociation"), null, 0, 0));
        assertTrue(r.reasons().contains("1 compétence en commun"));
    }
}
