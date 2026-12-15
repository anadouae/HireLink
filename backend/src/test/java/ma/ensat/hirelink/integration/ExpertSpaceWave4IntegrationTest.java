package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.PrepPack;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.TrainerPack;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.model.VerificationEvidence;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.service.ExpertRatingService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.PrepEarningService;
import ma.ensat.hirelink.service.VerificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vague 4 — espace expert : le tableau de bord et le choix des packs ne montrent comme visibles que
 * les packs dont la spécialité est réellement approuvée ; suspension et demande de correction sont
 * exposées avec leur motif ; avis et gains restent liés à une séance terminée.
 * Roule dans la transaction du test (schéma temporaire).
 */
@SpringBootTest
@Transactional
class ExpertSpaceWave4IntegrationTest {

    private static final Map<String, Object> ALL_CHECKS =
            Map.of("identity", true, "qualification", true, "experience", true);

    @Autowired VerificationService verification;
    @Autowired ExpertService experts;
    @Autowired ExpertRatingService ratings;
    @Autowired PrepEarningService earnings;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired VerificationCaseRepository cases;
    @Autowired VerificationEvidenceRepository evidence;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired PrepPackRepository packs;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired PrepReservationRepository reservations;

    /* --------------------------------------------------------- fixtures */

    private User user(Role role, String name) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@wave4.hirelink.local");
        u.setFullName(name);
        u.setFirstName(name);
        u.setRole(role);
        u.setPlanTier(PlanTier.GRATUIT);
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        return users.save(u);
    }

    private Trainer trainer(User expertUser, String domains) {
        Trainer t = new Trainer();
        t.setUser(expertUser);
        t.setFullName(expertUser.getFullName());
        t.setEmail(expertUser.getEmail());
        t.setBio("Coach carrière : dix ans de recrutement et de préparation aux entretiens.");
        t.setDomains(domains);
        t.setStatus("ACTIVE");
        t.setActive(true);
        t.setPublished(false);
        t.setVerificationStatus("PENDING");
        return trainers.save(t);
    }

    private PrepPack pack(String code, String label, int price) {
        // D'autres classes non transactionnelles (port aléatoire) peuvent déjà avoir validé ce code
        // dans le schéma temporaire partagé : on réutilise la ligne au lieu de violer l'unicité.
        PrepPack p = packs.findByCodeIgnoreCase(code).orElseGet(PrepPack::new);
        p.setCode(code);
        p.setLabel(label);
        p.setPriceTtcMad(price);
        p.setActive(true);
        return packs.save(p);
    }

    private User admin() {
        return user(Role.ADMINISTRATEUR, "Admin Wave4");
    }

    private VerificationCase expertCase(User expert) {
        return cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow();
    }

    /** Dossier expert approuvé pour les spécialités demandées, avec ses justificatifs validés. */
    private Trainer approvedExpert(String name, String domains, String... specialtyCodes) {
        User expert = user(Role.FORMATEUR, name);
        Trainer t = trainer(expert, domains);
        verification.ensureCase(expert);
        for (String code : specialtyCodes) verification.requestSpecialty(expert, code, null);
        verification.addEvidence(expert, "IDENTITY", "CIN", "Pièce d'identité", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("cin-" + t.getId()));
        verification.addEvidence(expert, "DIPLOMA", "Diplome", "Diplôme", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("diplome-" + t.getId()));
        verification.submit(expert);
        User admin = admin();
        VerificationCase c = expertCase(expert);
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(c.getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        for (String code : specialtyCodes) {
            VerificationSpecialty s = specialties.findByTrainerIdAndSpecialtyCode(t.getId(), code).orElseThrow();
            verification.decideSpecialty(admin, s.getId(), "APPROVE", null);
        }
        verification.decideCase(admin, c.getId(), "APPROVE", null, ALL_CHECKS);
        Trainer approved = trainers.findById(t.getId()).orElseThrow();
        approved.setCommitmentAccepted(true);
        approved.setCommitmentAcceptedAt(java.time.Instant.now());
        return trainers.save(approved);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> packOf(Map<String, Object> me, String code) {
        return ((List<Map<String, Object>>) me.get("packs")).stream()
                .filter(p -> code.equals(p.get("code"))).findFirst().orElseThrow();
    }

    /* --------------------------------------------------------- packs approuvés */

    @Test
    void packsApprouvesExposesDansLEspaceExpert() {
        Trainer t = approvedExpert("Expert Packs Wave4", "ENTRETIEN,CV", "ENTRETIEN");
        PrepPack interview = pack("ENTRETIEN", "Entretiens Wave4", 500);
        PrepPack cv = pack("CV", "CV Wave4", 300);
        trainerPacks.save(new TrainerPack(t.getId(), interview.getId()));
        trainerPacks.save(new TrainerPack(t.getId(), cv.getId()));

        Map<String, Object> me = experts.me(t.getUser());
        assertEquals("APPROVED", me.get("verificationCaseStatus"));
        assertEquals(Set.of("ENTRETIEN"), Set.copyOf((List<String>) me.get("approvedPackCodes")));
        assertTrue((Boolean) packOf(me, "ENTRETIEN").get("approved"));
        assertFalse((Boolean) packOf(me, "CV").get("approved"), "la spécialité CV n'est pas approuvée");
        assertTrue((Boolean) me.get("published"));
        assertTrue((Boolean) me.get("visibleToCandidates"));

        Map<String, Object> detail = experts.publishedExpert(t.getId(), null);
        assertEquals(List.of("ENTRETIEN"), detail.get("packCodes"));
    }

    @Test
    void dossierEnAttenteInvisibleEtAucunPackValide() {
        User expert = user(Role.FORMATEUR, "Expert En Attente Wave4");
        Trainer t = trainer(expert, "ENTRETIEN");
        verification.ensureCase(expert);
        verification.requestSpecialty(expert, "ENTRETIEN", null);
        PrepPack interview = pack("ENTRETIEN", "Entretiens attente Wave4", 400);
        trainerPacks.save(new TrainerPack(t.getId(), interview.getId()));

        Map<String, Object> me = experts.me(expert);
        assertEquals("DRAFT", me.get("verificationCaseStatus"));
        assertTrue(((List<?>) me.get("approvedPackCodes")).isEmpty());
        assertFalse((Boolean) packOf(me, "ENTRETIEN").get("approved"), "spécialité en attente : pack non validé");
        assertFalse((Boolean) me.get("published"));
        assertFalse((Boolean) me.get("visibleToCandidates"));
        assertTrue(experts.publishedExperts(null, null).stream()
                .noneMatch(m -> t.getId().equals(((Number) m.get("id")).longValue())));
    }

    @Test
    void suspensionCoupeVisibiliteEtExposeLeMotif() {
        Trainer t = approvedExpert("Expert Suspendu Wave4", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(t.getId(), pack("ENTRETIEN", "Entretiens suspendu Wave4", 500).getId()));
        verification.decideCase(admin(), expertCase(t.getUser()).getId(), "SUSPEND",
                "Documents à revalider après signalement.", null);

        Map<String, Object> me = experts.me(t.getUser());
        assertEquals("SUSPENDED", me.get("verificationCaseStatus"));
        assertEquals("SUSPENDED", me.get("verificationStatus"));
        assertEquals("Documents à revalider après signalement.", me.get("verificationNote"));
        assertFalse((Boolean) me.get("published"));
        assertFalse((Boolean) me.get("visibleToCandidates"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> experts.publishedExpert(t.getId(), null));
        assertEquals(HttpStatus.NOT_FOUND.value(), ex.getStatusCode().value());
    }

    @Test
    void correctionsDemandeesExposeesSansPublication() {
        Trainer t = approvedExpert("Expert Correction Wave4", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(t.getId(), pack("ENTRETIEN", "Entretiens correction Wave4", 500).getId()));
        verification.decideCase(admin(), expertCase(t.getUser()).getId(), "REQUEST_CHANGES",
                "Merci de joindre un diplôme lisible.", null);

        Map<String, Object> me = experts.me(t.getUser());
        assertEquals("CHANGES_REQUESTED", me.get("verificationCaseStatus"));
        assertEquals("Merci de joindre un diplôme lisible.", me.get("verificationNote"));
        assertFalse((Boolean) me.get("published"));
        assertFalse((Boolean) me.get("visibleToCandidates"));
    }

    @Test
    void nouveauPackChoisiResteInvisibleSansSpecialiteApprouvee() {
        Trainer t = approvedExpert("Expert Nouveau Pack Wave4", "ENTRETIEN", "ENTRETIEN");
        PrepPack interview = pack("ENTRETIEN", "Entretiens garde Wave4", 500);
        PrepPack cv = pack("CV", "CV à valider Wave4", 300);
        trainerPacks.save(new TrainerPack(t.getId(), interview.getId()));

        experts.updateMe(t.getUser(), Map.of(
                "domains", List.of("ENTRETIEN", "CV"),
                "packIds", List.of(String.valueOf(interview.getId()), String.valueOf(cv.getId()))));

        Map<String, Object> me = experts.me(t.getUser());
        assertTrue((Boolean) packOf(me, "ENTRETIEN").get("approved"));
        assertFalse((Boolean) packOf(me, "CV").get("approved"), "le nouveau pack n'est pas visible sans spécialité approuvée");
        assertEquals(List.of("ENTRETIEN"), me.get("approvedPackCodes"));
        assertTrue((Boolean) me.get("published"), "le pack déjà validé garde le profil publié");

        assertEquals(List.of("ENTRETIEN"), experts.publishedExpert(t.getId(), null).get("packCodes"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void preavisEffectifLePlusLongDesTroisNiveaux() {
        Trainer t = approvedExpert("Expert Préavis Wave4", "ENTRETIEN", "ENTRETIEN");
        PrepPack p = pack("ENTRETIEN", "Entretiens préavis Wave4", 500);
        trainerPacks.save(new TrainerPack(t.getId(), p.getId()));
        assertEquals(12, ((Number) experts.me(t.getUser()).get("effectiveLeadTimeHours")).intValue(),
                "sans réglage, le plancher plateforme de 12 h s'applique");

        experts.updateMe(t.getUser(), Map.of("leadTimeHours", "36"));
        assertEquals(36, ((Number) experts.me(t.getUser()).get("effectiveLeadTimeHours")).intValue());

        p.setLeadTimeHours(48);
        packs.save(p);
        assertEquals(48, ((Number) packOf(experts.me(t.getUser()), "ENTRETIEN").get("leadTimeHours")).intValue(),
                "le préavis du pack, plus long, gagne sur celui de l'expert");
        Map<String, Object> published = experts.publishedExpert(t.getId(), null);
        assertEquals(48, ((Number) ((List<Map<String, Object>>) published.get("packs")).get(0).get("leadTimeHours")).intValue());

        ResponseStatusException tooShort = assertThrows(ResponseStatusException.class,
                () -> experts.updateMe(t.getUser(), Map.of("leadTimeHours", "6")));
        assertEquals(HttpStatus.BAD_REQUEST.value(), tooShort.getStatusCode().value());
        ResponseStatusException tooLong = assertThrows(ResponseStatusException.class,
                () -> experts.updateMe(t.getUser(), Map.of("leadTimeHours", "200")));
        assertEquals(HttpStatus.BAD_REQUEST.value(), tooLong.getStatusCode().value());

        experts.updateMe(t.getUser(), Map.of("leadTimeHours", ""));
        assertEquals(12, ((Number) experts.me(t.getUser()).get("effectiveLeadTimeHours")).intValue(),
                "un préavis effacé revient au plancher plateforme");
    }

    @Test
    @SuppressWarnings("unchecked")
    void plafondDeChargeBloqueLesNouvellesDemandes() {
        Trainer t = approvedExpert("Expert Charge Wave4", "ENTRETIEN", "ENTRETIEN");
        PrepPack p = pack("ENTRETIEN", "Entretiens charge Wave4", 500);
        trainerPacks.save(new TrainerPack(t.getId(), p.getId()));
        t.setPublished(true);
        trainers.save(t);
        User active = user(Role.CANDIDAT, "Candidat Actif Wave4");
        reservation(active, t, p, "CONFIRMED", "AUTHORIZED");

        experts.updateMe(t.getUser(), Map.of("maxActivePacks", "1"));
        Map<String, Object> me = experts.me(t.getUser());
        assertEquals(1, ((Number) me.get("activePacks")).intValue(), "un candidat engagé occupe le siège");
        assertEquals(1, ((Number) me.get("maxActivePacks")).intValue());
        assertEquals(0, ((Number) me.get("remainingSlots")).intValue());
        assertEquals(Boolean.TRUE, me.get("full"));

        Map<String, Object> card = experts.publishedExperts(null, "ENTRETIEN").stream()
                .filter(x -> t.getId().equals(((Number) x.get("id")).longValue())).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, card.get("full"), "la carte candidat signale l'expert complet");

        User newcomer = user(Role.CANDIDAT, "Candidat Nouveau Wave4");
        assertTrue(experts.isFullFor(t, newcomer.getId()), "un nouveau candidat est refusé");
        assertFalse(experts.isFullFor(t, active.getId()), "le candidat déjà accompagné ne prend pas un second siège");

        ResponseStatusException zero = assertThrows(ResponseStatusException.class,
                () -> experts.updateMe(t.getUser(), Map.of("maxActivePacks", "0")));
        assertEquals(HttpStatus.BAD_REQUEST.value(), zero.getStatusCode().value());
        ResponseStatusException above = assertThrows(ResponseStatusException.class,
                () -> experts.updateMe(t.getUser(), Map.of("maxActivePacks", "11")));
        assertEquals(HttpStatus.BAD_REQUEST.value(), above.getStatusCode().value());

        experts.updateMe(t.getUser(), Map.of("maxActivePacks", ""));
        assertEquals(10, ((Number) experts.me(t.getUser()).get("maxActivePacks")).intValue(),
                "un plafond effacé revient au plafond plateforme de 10");
    }

    /* --------------------------------------------------------- avis et revenus */

    private PrepReservation reservation(User candidate, Trainer t, PrepPack p, String status, String payment) {
        PrepReservation r = new PrepReservation();
        r.setCandidate(candidate);
        r.setTrainer(t);
        r.setPack(p);
        r.setStatus(status);
        r.setPaymentStatus(payment);
        r.setAmountTtc(p.getPriceTtcMad());
        r.setSessionsDone("COMPLETED".equals(status) ? p.getSessionCount() : 0);
        return reservations.save(r);
    }

    @Test
    void avisEtGainsUniquementPourUneSeanceTerminee() {
        Trainer t = approvedExpert("Expert Avis Wave4", "ENTRETIEN", "ENTRETIEN");
        PrepPack p = pack("ENTRETIEN", "Entretiens avis Wave4", 500);
        trainerPacks.save(new TrainerPack(t.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Avis Wave4");

        PrepReservation pending = reservation(candidate, t, p, "SCHEDULED", "PAID");
        ResponseStatusException tooEarly = assertThrows(ResponseStatusException.class,
                () -> ratings.rate(candidate, pending.getId(), 5, "Pas encore terminé"));
        assertEquals(HttpStatus.CONFLICT.value(), tooEarly.getStatusCode().value());

        PrepReservation done = reservation(candidate, t, p, "COMPLETED", "PAID");
        ratings.rate(candidate, done.getId(), 5, "Séance très utile.");
        Map<String, Object> summary = ratings.forTrainer(t);
        assertEquals(1, ((Number) summary.get("count")).intValue());
        assertEquals(5.0, ((Number) summary.get("average")).doubleValue(), 0.001);

        earnings.recordFor(done);
        earnings.recordFor(done); // idempotent : une seule ligne par réservation
        Map<String, Object> money = earnings.forTrainer(t);
        List<?> items = (List<?>) money.get("items");
        assertEquals(1, items.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> item = (Map<String, Object>) items.get(0);
        assertEquals(425.0, ((Number) item.get("expertAmount")).doubleValue(), 0.001, "85 % de 500 MAD");
        assertEquals(425.0, ((Number) money.get("totalDue")).doubleValue(), 0.001);
        assertNotNull(item.get("grossAmount"));
    }
}
