package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.ExpertWeeklyHours;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.PrepPack;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.TrainerPack;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.ExpertWeeklyHoursRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Lot 187 — liste d'attente « me prévenir » : inscription refusée quand une place existe, alerte
 * unique par pack/expert, notification du premier inscrit quand une place se libère, désinscription.
 * Base : schéma temporaire HIRELINK_TEST_DB_MAIN (create-drop via application.properties de test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PrepWaitlistIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired PrepPackRepository packs;
    @Autowired PrepReservationRepository reservations;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired ExpertWeeklyHoursRepository weekly;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;

    User candidate;
    User other;
    String candTok;
    String otherTok;
    Trainer trainer;
    PrepPack pack;

    private void wipe(String table) {
        try { jdbc.update("DELETE FROM " + table); }
        catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente */ }
    }

    @BeforeEach
    void setUp() {
        wipe("verification_decisions");
        wipe("verification_evidence");
        wipe("verification_specialties");
        wipe("verification_cases");
        wipe("expert_access_tokens");
        wipe("expert_proofs");
        wipe("expert_ratings");
        wipe("expert_skills");
        wipe("expert_blocked_days");
        wipe("prep_messages");
        wipe("prep_availabilities");
        wipe("expert_slots");
        wipe("prep_sessions");
        wipe("prep_refunds");
        wipe("prep_earnings");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("plan_pack_credits");
        wipe("prep_waitlist");
        wipe("prep_reservations");
        wipe("expert_weekly_hours");
        wipe("trainer_packs");
        wipe("prep_packs");
        wipe("notifications");
        wipe("trainers");
        wipe("application_status_history");
        wipe("applications");
        wipe("scorecard_entries");
        wipe("scorecard_criteria");
        wipe("offer_application_questions");
        wipe("job_offer_tags");
        wipe("offer_pipeline_stages");
        wipe("job_offers");
        wipe("memberships");
        wipe("organization_departments");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("organization_invitations");
        wipe("organization_events");
        wipe("organization_notes");
        wipe("organizations");
        wipe("legal_acceptances");
        wipe("user_sessions");
        wipe("users");

        candidate = saveUser("Cand Alertes");
        other = saveUser("Autre Candidat");
        candTok = token(candidate);
        otherTok = token(other);

        trainer = new Trainer();
        trainer.setFullName("Sara Formatrice");
        trainer.setEmail("sara-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        trainer.setActive(true);
        trainer.setPublished(true);
        trainer.setVerificationStatus("APPROVED");
        trainer.setCommitmentAccepted(true);
        trainer.setCommitmentAcceptedAt(Instant.now());
        trainer.setMaxActivePacks(1);
        trainer = trainers.save(trainer);

        VerificationSpecialty cv = new VerificationSpecialty();
        cv.setTrainerId(trainer.getId());
        cv.setSpecialtyCode("CV");
        cv.setLabel("CV et ATS");
        cv.setStatus("APPROVED");
        cv.setSubmittedAt(Instant.now());
        cv.setDecidedAt(Instant.now());
        specialties.save(cv);

        pack = new PrepPack();
        pack.setCode("CV");
        pack.setLabel("Pack CV");
        pack.setPriceTtcMad(320);
        pack = packs.save(pack);
        trainerPacks.save(new TrainerPack(trainer.getId(), pack.getId()));

        for (int day = 1; day <= 7; day++) {
            ExpertWeeklyHours h = new ExpertWeeklyHours();
            h.setTrainerId(trainer.getId());
            h.setDayOfWeek(day);
            h.setStartMinute(8 * 60);
            h.setEndMinute(20 * 60);
            h.setSlotMinutes(60);
            weekly.save(h);
        }
    }

    private User saveUser(String name) {
        User u = new User();
        u.setEmail("wait-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        u.setFullName(name);
        u.setFirstName(name);
        u.setRole(Role.CANDIDAT);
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

    /** Siège réellement occupé : montant bloqué sur l'expert, qui atteint alors son plafond de 1. */
    private PrepReservation occupySeat() {
        PrepReservation r = new PrepReservation();
        r.setCandidate(other);
        r.setPack(pack);
        r.setTrainer(trainer);
        r.setStatus("CONFIRMED");
        r.setPaymentStatus("AUTHORIZED");
        r.setAmountTtc(pack.getPriceTtcMad());
        r.setAuthorizedAt(Instant.now());
        return reservations.save(r);
    }

    private ResponseEntity<Map> joinWaitlist(String tok, Long trainerId) {
        return http.exchange("/api/v1/prep/packs/" + pack.getId() + "/waitlist", HttpMethod.POST,
                json(tok, trainerId == null ? Map.of() : Map.of("trainerId", trainerId)), Map.class);
    }

    @Test
    void expertPleinInscriptionUniquePuisAnnulationPrevieLePremierInscrit() {
        PrepReservation seat = occupySeat();

        ResponseEntity<Map> first = joinWaitlist(candTok, trainer.getId());
        assertEquals(HttpStatus.OK, first.getStatusCode(), () -> String.valueOf(first.getBody()));
        assertEquals("WAITING", first.getBody().get("status"));
        assertEquals("Pack CV", first.getBody().get("packLabel"));
        assertEquals(trainer.getId().longValue(), ((Number) first.getBody().get("trainerId")).longValue());
        assertEquals(1, ((Number) first.getBody().get("position")).intValue());

        // Réinscription : une seule alerte, ré-armée, jamais de doublon.
        ResponseEntity<Map> again = joinWaitlist(candTok, trainer.getId());
        assertEquals(HttpStatus.OK, again.getStatusCode(), () -> String.valueOf(again.getBody()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prep_waitlist WHERE candidate_user_id = ?",
                Integer.class, candidate.getId()).intValue());

        // Le candidat déjà accompagné annule : sa place se libère et le premier inscrit est prévenu.
        ResponseEntity<Map> cancel = http.exchange("/api/v1/prep/reservations/" + seat.getId() + "/cancel",
                HttpMethod.POST, json(otherTok, Map.of()), Map.class);
        assertEquals(HttpStatus.OK, cancel.getStatusCode(), () -> String.valueOf(cancel.getBody()));

        ResponseEntity<List> mine = http.exchange("/api/v1/prep/waitlist", HttpMethod.GET, auth(candTok), List.class);
        assertEquals(HttpStatus.OK, mine.getStatusCode());
        assertEquals(1, mine.getBody().size());
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) mine.getBody().get(0);
        assertEquals("NOTIFIED", row.get("status"));
        assertNotNull(row.get("notifiedAt"));
        assertNull(row.get("position"));

        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND kind = 'PREP_WAITLIST'",
                Integer.class, candidate.getId()).intValue());
    }

    @Test
    void placeDisponibleRefuseLInscription() {
        ResponseEntity<Map> res = joinWaitlist(candTok, trainer.getId());
        assertEquals(HttpStatus.CONFLICT, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        assertTrue(String.valueOf(res.getBody()).contains("réservez directement"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prep_waitlist", Integer.class).intValue());
    }

    @Test
    void desinscriptionRetireLAlerte() {
        occupySeat();
        ResponseEntity<Map> joined = joinWaitlist(candTok, trainer.getId());
        assertEquals(HttpStatus.OK, joined.getStatusCode(), () -> String.valueOf(joined.getBody()));
        Number id = (Number) joined.getBody().get("id");

        // Une alerte d'un autre candidat n'est jamais supprimable.
        ResponseEntity<Map> foreign = http.exchange("/api/v1/prep/waitlist/" + id, HttpMethod.DELETE, auth(otherTok), Map.class);
        assertEquals(HttpStatus.NOT_FOUND, foreign.getStatusCode());

        ResponseEntity<Map> left = http.exchange("/api/v1/prep/waitlist/" + id, HttpMethod.DELETE, auth(candTok), Map.class);
        assertEquals(HttpStatus.OK, left.getStatusCode());
        assertEquals(Boolean.TRUE, left.getBody().get("deleted"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prep_waitlist", Integer.class).intValue());
    }

    @Test
    void expertNonVerifiePourLePackRefuse() {
        PrepPack entretien = new PrepPack();
        entretien.setCode("ENTRETIEN");
        entretien.setLabel("Pack Entretien");
        entretien.setPriceTtcMad(450);
        entretien = packs.save(entretien);
        trainerPacks.save(new TrainerPack(trainer.getId(), entretien.getId()));

        ResponseEntity<Map> res = http.exchange("/api/v1/prep/packs/" + entretien.getId() + "/waitlist",
                HttpMethod.POST, json(candTok, Map.of("trainerId", trainer.getId())), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        assertTrue(String.valueOf(res.getBody()).contains("vérifié"));
    }
}
