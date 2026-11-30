package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.SessionService;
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
    @Autowired PrepReservationRepository reservations;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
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
        wipe("prep_messages");
        wipe("prep_availabilities");
        wipe("expert_slots");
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
        // 1. Creer et modifier un formateur
        ResponseEntity<Map> tCreate = http.exchange("/api/v1/admin/prep/trainers", HttpMethod.POST,
                json(adminTok, Map.of("fullName", "Sara Formatrice", "specialties", "CV, entretiens",
                        "availabilityNote", "Lun-Ven", "status", "ACTIVE", "domains", List.of("CV"))), Map.class);
        assertEquals(HttpStatus.OK, tCreate.getStatusCode(), () -> String.valueOf(tCreate.getBody()));
        Number trainerId = (Number) tCreate.getBody().get("id");
        assertEquals("Sara Formatrice", tCreate.getBody().get("fullName"));

        ResponseEntity<Map> tPatch = http.exchange("/api/v1/admin/prep/trainers/" + trainerId, HttpMethod.PATCH,
                json(adminTok, Map.of("fullName", "Sara Mentor", "status", "BUSY")), Map.class);
        assertEquals(HttpStatus.OK, tPatch.getStatusCode());
        assertEquals("Sara Mentor", tPatch.getBody().get("fullName"));
        assertEquals("BUSY", tPatch.getBody().get("status"));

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

        // 3. Reserver un pack
        ResponseEntity<Map> reserved = http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(candTok, Map.of("packId", packId, "note", "Besoin urgent")), Map.class);
        assertEquals(HttpStatus.OK, reserved.getStatusCode(), () -> String.valueOf(reserved.getBody()));
        Number resId = (Number) reserved.getBody().get("id");
        assertEquals("PENDING", reserved.getBody().get("status"));
        assertEquals("UNPAID", reserved.getBody().get("paymentStatus"));
        assertEquals(350, ((Number) reserved.getBody().get("amountTtc")).intValue());
        assertEquals("ONE_SHOT_PACK", reserved.getBody().get("kind"));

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
        ResponseEntity<Map> paid = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", idem)), Map.class);
        assertEquals(HttpStatus.OK, paid.getStatusCode(), () -> String.valueOf(paid.getBody()));
        assertEquals("PAID", paid.getBody().get("paymentStatus"));
        assertEquals("CONFIRMED", paid.getBody().get("status"));
        assertTrue(String.valueOf(paid.getBody().get("paymentRef")).startsWith("PREP-"));
        assertEquals("SIMULATED", paid.getBody().get("paymentMode"));

        ResponseEntity<Map> replay = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", idem)), Map.class);
        assertEquals(HttpStatus.OK, replay.getStatusCode());
        assertEquals(paid.getBody().get("paymentRef"), replay.getBody().get("paymentRef"));

        // 5. Habiliter l'expert pour le pack (domaine CV), puis l'affecter
        ResponseEntity<Map> habilitation = http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/packs", HttpMethod.PUT,
                json(adminTok, Map.of("packIds", List.of(packId))), Map.class);
        assertEquals(HttpStatus.OK, habilitation.getStatusCode(), () -> String.valueOf(habilitation.getBody()));
        ResponseEntity<Map> assigned = http.exchange("/api/v1/admin/prep/reservations/" + resId + "/assign", HttpMethod.POST,
                json(adminTok, Map.of("trainerId", trainerId)), Map.class);
        assertEquals(HttpStatus.OK, assigned.getStatusCode(), () -> String.valueOf(assigned.getBody()));
        assertEquals(trainerId.longValue(), ((Number) assigned.getBody().get("trainerId")).longValue());
        assertEquals("Sara Mentor", assigned.getBody().get("trainerName"));
        assertEquals(Boolean.FALSE, assigned.getBody().get("trainerAccepted"));
        assertNotNull(assigned.getBody().get("piiNote"));
        assertFalse(assigned.getBody().containsKey("cvStorageName"));

        // 6. Suivre et modifier le statut
        ResponseEntity<Map> inProg = http.exchange("/api/v1/admin/prep/reservations/" + resId + "/status", HttpMethod.PATCH,
                json(adminTok, Map.of("status", "IN_PROGRESS", "adminNote", "Seance 1")), Map.class);
        assertEquals(HttpStatus.OK, inProg.getStatusCode());
        assertEquals("IN_PROGRESS", inProg.getBody().get("status"));

        ResponseEntity<Map> done = http.exchange("/api/v1/admin/prep/reservations/" + resId + "/status", HttpMethod.PATCH,
                json(adminTok, Map.of("status", "COMPLETED")), Map.class);
        assertEquals(HttpStatus.OK, done.getStatusCode());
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

        ResponseEntity<List> adminList = http.exchange("/api/v1/admin/prep/reservations", HttpMethod.GET, auth(adminTok), List.class);
        assertEquals(HttpStatus.OK, adminList.getStatusCode());
        assertFalse(adminList.getBody().isEmpty());
    }
}
