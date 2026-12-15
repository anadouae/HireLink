package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.ExpertSlot;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.model.VerificationEvidence;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.ExpertSlotRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.SessionService;
import ma.ensat.hirelink.service.VerificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * T10/T11 — formateurs, packs ponctuels, reservation, paiement simule, affectation, statuts, auth.
 * Base : schéma temporaire HIRELINK_TEST_DB_MAIN (create-drop via application.properties de test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PrepPacksAndTrainersIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired PrepPackRepository packs;
    @Autowired ExpertSlotRepository expertSlots;
    @Autowired PrepReservationRepository reservations;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
    @Autowired VerificationService verification;
    @Autowired VerificationCaseRepository cases;
    @Autowired VerificationEvidenceRepository evidence;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired JdbcTemplate jdbc;

    User admin;
    User candidate;
    User other;
    String adminTok;
    String candTok;
    String otherTok;

    private void wipe(String table) {
        try { jdbc.update("DELETE FROM " + table); }
        catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente selon le schéma create-drop */ }
    }

    @BeforeEach
    void setUp() {
        wipe("verification_decisions");
        wipe("verification_evidence");
        wipe("verification_specialties");
        wipe("verification_cases");
        wipe("prep_messages");
        wipe("prep_availabilities");
        wipe("prep_target_offers");
        wipe("expert_ratings");
        wipe("expert_proofs");
        wipe("expert_slots");
        wipe("prep_sessions");
        wipe("prep_refunds");
        wipe("prep_waitlist");
        wipe("expert_skills");
        wipe("expert_weekly_hours");
        wipe("expert_blocked_days");
        wipe("prep_earnings");
        wipe("expert_access_tokens");
        wipe("trainer_packs");
        wipe("expert_applications");
        wipe("prep_reservations");
        wipe("prep_packs");
        wipe("trainers");
        wipe("application_status_history");
        wipe("applications");
        wipe("scorecard_entries");
        wipe("scorecard_criteria");
        wipe("offer_application_questions");
        wipe("job_offer_tags");
        wipe("offer_pipeline_stages");
        wipe("job_offers");
        wipe("organization_departments");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("memberships");
        wipe("organization_invitations");
        wipe("organization_events");
        wipe("organization_notes");
        wipe("organizations");
        wipe("candidate_cvs");
        wipe("profile_versions");
        wipe("user_sessions");
        wipe("users");

        admin = save(Role.ADMINISTRATEUR, "Admin Prep");
        candidate = save(Role.CANDIDAT, "Cand Prep");
        other = save(Role.CANDIDAT, "Other Prep");
        adminTok = token(admin);
        candTok = token(candidate);
        otherTok = token(other);
    }

    private User save(Role role, String name) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        u.setFullName(name);
        u.setFirstName(name);
        u.setRole(role);
        u.setPlanTier(PlanTier.GRATUIT);
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        return users.save(u);
    }

    private String token(User user) {
        return jwt.generate(user, sessions.create(user, new ClientInfo("127.0.0.1", "itest")).session().getId().toString());
    }

    private HttpEntity<Object> json(String tok, Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(tok);
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private HttpEntity<Void> auth(String tok) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(tok);
        return new HttpEntity<>(h);
    }

    @Test
    void formateurPackReservationPaiementAffectationStatutAuthEtPersistance() {
        // 1. Creer et modifier un formateur, lie a un compte expert
        User expertAccount = save(Role.FORMATEUR, "Sara Mentor");
        String expertTok = token(expertAccount);
        ResponseEntity<Map> tCreate = http.exchange("/api/v1/admin/prep/trainers", HttpMethod.POST,
                json(adminTok, Map.of("fullName", "Sara Formatrice", "specialties", "CV, entretiens",
                        "availabilityNote", "Lun-Ven", "status", "ACTIVE", "domains", List.of("CV"),
                        "userId", expertAccount.getId())), Map.class);
        assertEquals(HttpStatus.OK, tCreate.getStatusCode(), () -> String.valueOf(tCreate.getBody()));
        Number trainerId = (Number) tCreate.getBody().get("id");
        assertEquals("Sara Formatrice", tCreate.getBody().get("fullName"));

        ResponseEntity<Map> tPatch = http.exchange("/api/v1/admin/prep/trainers/" + trainerId, HttpMethod.PATCH,
                json(adminTok, Map.of("fullName", "Sara Mentor", "status", "BUSY")), Map.class);
        assertEquals(HttpStatus.OK, tPatch.getStatusCode());
        assertEquals("Sara Mentor", tPatch.getBody().get("fullName"));
        assertEquals("BUSY", tPatch.getBody().get("status"));
        // Etat reel : dossier de verification complet, preuves validees et specialite CV approuvee.
        Trainer reviewed = trainers.findById(trainerId.longValue()).orElseThrow();
        reviewed.setBio("Recruteuse pendant dix ans, elle prepare les candidats au CV et aux entretiens.");
        trainers.save(reviewed);
        verification.ensureCase(expertAccount);
        verification.requestSpecialty(expertAccount, "CV", null);
        verification.addEvidence(expertAccount, "IDENTITY", "CIN", "Piece d'identite", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("cin-" + trainerId));
        verification.addEvidence(expertAccount, "DIPLOMA", "Diplome", "Diplome", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("diplome-" + trainerId));
        verification.submit(expertAccount);
        VerificationCase dossier = cases.findByUserIdAndCaseType(expertAccount.getId(), "EXPERT").orElseThrow();
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(dossier.getId())) {
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        VerificationSpecialty cvSpecialty = specialties
                .findByTrainerIdAndSpecialtyCode(trainerId.longValue(), "CV").orElseThrow();
        verification.decideSpecialty(admin, cvSpecialty.getId(), "APPROVE", null);
        verification.decideCase(admin, dossier.getId(), "APPROVE", null,
                Map.of("identity", true, "qualification", true, "experience", true));
        assertEquals("APPROVED", trainers.findById(trainerId.longValue()).orElseThrow().getVerificationStatus());
        Trainer approvedTrainer = trainers.findById(trainerId.longValue()).orElseThrow();
        approvedTrainer.setCommitmentAccepted(true);
        approvedTrainer.setCommitmentAcceptedAt(java.time.Instant.now());
        trainers.save(approvedTrainer);

        // 2. Creer et modifier un pack (tarifs configurables)
        ResponseEntity<Map> pCreate = http.exchange("/api/v1/admin/prep/packs", HttpMethod.POST,
                json(adminTok, Map.of("code", "CV", "label", "Pack CV", "description", "Optimisation CV",
                        "contentSummary", "Relecture", "priceTtcMad", 320, "sortOrder", 10)), Map.class);
        assertEquals(HttpStatus.OK, pCreate.getStatusCode(), () -> String.valueOf(pCreate.getBody()));
        Number packId = (Number) pCreate.getBody().get("id");
        assertEquals(320, ((Number) pCreate.getBody().get("priceTtcMad")).intValue());
        assertEquals(Boolean.TRUE, pCreate.getBody().get("notSubscription"));

        ResponseEntity<Map> pPatch = http.exchange("/api/v1/admin/prep/packs/" + packId, HttpMethod.PATCH,
                json(adminTok, Map.of("label", "Pack CV Plus", "priceTtcMad", 350)), Map.class);
        assertEquals(HttpStatus.OK, pPatch.getStatusCode());
        assertEquals("Pack CV Plus", pPatch.getBody().get("label"));
        assertEquals(350, ((Number) pPatch.getBody().get("priceTtcMad")).intValue());

        // Catalogue candidat
        ResponseEntity<List> catalog = http.exchange("/api/v1/prep/packs", HttpMethod.GET, auth(candTok), List.class);
        assertEquals(HttpStatus.OK, catalog.getStatusCode());
        assertFalse(catalog.getBody().isEmpty());
        // La part expert est publique : l'aide affiche la valeur du catalogue, pas une constante recopiée.
        Map<?, ?> firstPack = (Map<?, ?>) catalog.getBody().get(0);
        assertEquals(85, ((Number) firstPack.get("expertSharePct")).intValue());

        // L'expert s'inscrit lui-meme au pack depuis son espace (l'administration ne peut que le retirer).
        ResponseEntity<Map> habilitation = http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH,
                json(expertTok, Map.of("packIds", List.of(packId))), Map.class);
        assertEquals(HttpStatus.OK, habilitation.getStatusCode(), () -> String.valueOf(habilitation.getBody()));

        // 3. Reserver un pack en choisissant l'expert : l'affectation precede le paiement.
        ResponseEntity<Map> reserved = http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(candTok, Map.of("packId", packId, "note", "Besoin urgent", "trainerId", trainerId)), Map.class);
        assertEquals(HttpStatus.OK, reserved.getStatusCode(), () -> String.valueOf(reserved.getBody()));
        Number resId = (Number) reserved.getBody().get("id");
        assertEquals("PENDING", reserved.getBody().get("status"));
        assertEquals("UNPAID", reserved.getBody().get("paymentStatus"));
        assertEquals(350, ((Number) reserved.getBody().get("amountTtc")).intValue());
        assertEquals("ONE_SHOT_PACK", reserved.getBody().get("kind"));
        assertEquals(trainerId.longValue(), ((Number) reserved.getBody().get("trainerId")).longValue());
        assertEquals("Sara Mentor", reserved.getBody().get("trainerName"));

        // 7. Autorisations : autre candidat ne peut pas payer / admin seul pour formateurs
        ResponseEntity<Map> forbiddenPay = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(otherTok, Map.of("scenario", "SUCCESS", "idempotencyKey", "x-" + UUID.randomUUID())), Map.class);
        assertEquals(HttpStatus.NOT_FOUND, forbiddenPay.getStatusCode());

        ResponseEntity<Map> forbiddenTrainer = http.exchange("/api/v1/admin/prep/trainers", HttpMethod.POST,
                json(candTok, Map.of("fullName", "Hack")), Map.class);
        assertTrue(forbiddenTrainer.getStatusCode().is4xxClientError());

        // 4. Paiement simule (refus carte)
        ResponseEntity<Map> card = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", "card-" + UUID.randomUUID(), "pan", "4242")), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, card.getStatusCode());

        String idem = "prep-ok-" + UUID.randomUUID();

        // 6. Le paiement débite immédiatement, émet la facture et confirme la séance.
        //    Il exige toutes les dates retenues (10 jours ouvrés × 2 h = 10 h ouvertes) et la case d'engagement.
        for (int dow = 1; dow <= 5; dow++) {
            jdbc.update("INSERT INTO expert_weekly_hours (trainer_id, day_of_week, start_minute, end_minute, slot_minutes) VALUES (?, ?, ?, ?, 60)",
                    trainerId.longValue(), dow, 9 * 60, 11 * 60);
        }
        ExpertSlot firstSlot = new ExpertSlot();
        firstSlot.setTrainerId(trainerId.longValue());
        firstSlot.setStartsAt(java.time.Instant.now().plus(java.time.Duration.ofHours(48)));
        firstSlot.setEndsAt(java.time.Instant.now().plus(java.time.Duration.ofHours(49)));
        firstSlot = expertSlots.saveAndFlush(firstSlot);
        ResponseEntity<Map> scheduled = http.exchange("/api/v1/prep/reservations/" + resId + "/schedule", HttpMethod.POST,
                json(candTok, Map.of("sessions", List.of(Map.of("sessionNo", 1, "slotId", firstSlot.getId())))), Map.class);
        assertEquals(HttpStatus.OK, scheduled.getStatusCode(), () -> String.valueOf(scheduled.getBody()));

        ResponseEntity<Map> paid = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", idem, "charterAccepted", true)), Map.class);
        assertEquals(HttpStatus.OK, paid.getStatusCode(), () -> String.valueOf(paid.getBody()));
        assertEquals("PAID", paid.getBody().get("paymentStatus"), "le paiement débite le montant tout de suite");
        assertEquals("SCHEDULED", paid.getBody().get("status"), "la séance 1 est fixée au paiement");
        assertNotNull(paid.getBody().get("scheduledAt"), "le créneau retenu devient la 1re séance");
        assertTrue(String.valueOf(paid.getBody().get("paymentRef")).startsWith("CAP-"), "référence de capture");
        assertEquals("CARD", paid.getBody().get("paymentMode"));
        assertNotNull(paid.getBody().get("capturedAt"));

        ResponseEntity<Map> replay = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", idem, "charterAccepted", true)), Map.class);
        assertEquals(HttpStatus.OK, replay.getStatusCode());
        assertEquals(paid.getBody().get("paymentRef"), replay.getBody().get("paymentRef"));

        // 6. La séance réalisée clôture le pack (une seule séance dans ce pack).
        jdbc.update("UPDATE prep_sessions SET starts_at = ?, ends_at = ? WHERE reservation_id = ? AND session_no = 1",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(7200)),
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(3600)), resId);
        ResponseEntity<Map> done = http.exchange("/api/v1/prep/trainer/reservations/" + resId + "/sessions/1/complete",
                HttpMethod.POST, auth(expertTok), Map.class);
        assertEquals(HttpStatus.OK, done.getStatusCode(), () -> String.valueOf(done.getBody()));
        assertEquals("COMPLETED", done.getBody().get("status"));

        // 8. Persistance apres relecture
        ResponseEntity<List> mine = http.exchange("/api/v1/prep/reservations", HttpMethod.GET, auth(candTok), List.class);
        assertEquals(HttpStatus.OK, mine.getStatusCode());
        assertEquals(1, mine.getBody().size());
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) mine.getBody().get(0);
        assertEquals("COMPLETED", row.get("status"));
        assertEquals("PAID", row.get("paymentStatus"));
        assertEquals("Sara Mentor", row.get("trainerName"));

        // Les routes héritées de l'ancienne gestion admin ont été retirées.
        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/admin/prep/reservations", HttpMethod.GET, auth(adminTok), Map.class).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/admin/prep/exceptional-cases", HttpMethod.GET, auth(adminTok), Map.class).getStatusCode());
    }
}
