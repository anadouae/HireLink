package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.ExpertSlot;
import ma.ensat.hirelink.model.ExpertWeeklyHours;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.PrepPack;
import ma.ensat.hirelink.model.PrepReservation;
import ma.ensat.hirelink.model.PrepSession;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.TrainerPack;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.ExpertSlotRepository;
import ma.ensat.hirelink.repository.ExpertWeeklyHoursRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.PrepSessionRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.service.PrepScheduleService;
import ma.ensat.hirelink.service.PrepService;
import ma.ensat.hirelink.service.PrepSessionReminderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Lot 188 — report unique par séance à 48 h, rappel J-1 envoyé une seule fois par séance.
 * Base : schéma temporaire HIRELINK_TEST_DB_MAIN (create-drop via application.properties de test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PrepReportsAndReminderIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");

    @Autowired PrepService prep;
    @Autowired PrepScheduleService schedule;
    @Autowired PrepSessionReminderService reminders;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired PrepPackRepository packs;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired PrepReservationRepository reservations;
    @Autowired PrepSessionRepository sessions;
    @Autowired ExpertSlotRepository expertSlots;
    @Autowired ExpertWeeklyHoursRepository weekly;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired JdbcTemplate jdbc;

    User candidate;
    User formateur;
    Trainer trainer;
    PrepPack pack;

    private void wipe(String table) {
        try { jdbc.update("DELETE FROM " + table); }
        catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente */ }
    }

    @BeforeEach
    void setUp() {
        wipe("notifications");
        wipe("prep_refunds");
        wipe("prep_sessions");
        wipe("prep_earnings");
        wipe("prep_waitlist");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("plan_pack_credits");
        wipe("expert_slots");
        wipe("prep_reservations");
        wipe("expert_weekly_hours");
        wipe("verification_specialties");
        wipe("trainer_packs");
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
        wipe("memberships");
        wipe("organization_departments");
        wipe("organization_invitations");
        wipe("organization_events");
        wipe("organization_notes");
        wipe("organizations");
        wipe("user_sessions");
        wipe("users");

        candidate = saveUser("Cand Report", Role.CANDIDAT);
        formateur = saveUser("Sara Report", Role.FORMATEUR);
        trainer = saveTrainer(formateur);
        pack = savePack("CV", "Pack CV", 320, 3, 2);
        trainerPacks.save(new TrainerPack(trainer.getId(), pack.getId()));
        openWeeklyHours(trainer);
    }

    private User saveUser(String name, Role role) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@test.hirelink.local");
        u.setFullName(name);
        u.setFirstName(name.split("\\s+")[0]);
        u.setRole(role);
        u.setPlanTier(PlanTier.GRATUIT);
        u.setEmailVerified(true);
        u.setProfileComplete(true);
        u.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        return users.save(u);
    }

    private Trainer saveTrainer(User user) {
        Trainer t = new Trainer();
        t.setUser(user);
        t.setFullName(user.getFullName());
        t.setEmail(user.getEmail());
        t.setBio("Coach carrière : dix ans de recrutement et de préparation aux entretiens.");
        t.setDomains("CV");
        t.setStatus("ACTIVE");
        t.setActive(true);
        t.setPublished(true);
        t.setVerificationStatus("APPROVED");
        t.setCommitmentAccepted(true);
        t.setMaxActivePacks(10);
        t = trainers.save(t);
        VerificationSpecialty cv = new VerificationSpecialty();
        cv.setTrainerId(t.getId());
        cv.setSpecialtyCode("CV");
        cv.setLabel("CV et ATS");
        cv.setStatus("APPROVED");
        cv.setSubmittedAt(Instant.now());
        cv.setDecidedAt(Instant.now());
        specialties.save(cv);
        return t;
    }

    private PrepPack savePack(String code, String label, int price, int count, int weeks) {
        PrepPack p = new PrepPack();
        p.setCode(code);
        p.setLabel(label);
        p.setPriceTtcMad(price);
        p.setSessionCount(count);
        p.setSessionMinutes(45);
        p.setDurationWeeks(weeks);
        p.setExpertSharePct(85);
        p.setActive(true);
        return packs.save(p);
    }

    private void openWeeklyHours(Trainer t) {
        for (int day = 1; day <= 5; day++) {
            ExpertWeeklyHours h = new ExpertWeeklyHours();
            h.setTrainerId(t.getId());
            h.setDayOfWeek(day);
            h.setStartMinute(9 * 60);
            h.setEndMinute(11 * 60);
            h.setSlotMinutes(60);
            weekly.save(h);
        }
    }

    private Instant dayAt(int daysAhead, int hour) {
        return LocalDate.now(ZONE).plusDays(daysAhead).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private List<Instant> threeSlots(Trainer t, int firstDay, int hour) {
        List<Instant> out = new ArrayList<>();
        for (int i : new int[]{0, 2, 4}) {
            Instant st = dayAt(firstDay + i, hour);
            ExpertSlot s = new ExpertSlot();
            s.setTrainerId(t.getId());
            s.setStartsAt(st);
            s.setEndsAt(st.plus(Duration.ofMinutes(60)));
            s.setSource("MANUAL");
            expertSlots.save(s);
            out.add(st);
        }
        return out;
    }

    private long bookAndPay(User cand, Trainer t, PrepPack p, List<Instant> dates) {
        Map<String, Object> reserved = prep.reserve(cand, p.getId(), null, t.getId());
        long id = ((Number) reserved.get("id")).longValue();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sessionNo", i + 1);
            m.put("startsAt", dates.get(i).toString());
            rows.add(m);
        }
        prep.scheduleAll(cand, id, Map.of("sessions", rows));
        prep.pay(cand, id, "SUCCESS", "rr-" + System.nanoTime(), Map.of("charterAccepted", true));
        assertEquals("PAID", reservations.findById(id).orElseThrow().getPaymentStatus());
        return id;
    }

    private void moveSessionTo(long reservationId, int sessionNo, Instant startsAt) {
        jdbc.update("UPDATE prep_sessions SET starts_at = ?, ends_at = ? WHERE reservation_id = ? AND session_no = ?",
                java.sql.Timestamp.from(startsAt), java.sql.Timestamp.from(startsAt.plus(Duration.ofMinutes(45))),
                reservationId, sessionNo);
    }

    private int notificationCount(User u, String kind) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND kind = ?",
                Integer.class, u.getId(), kind).intValue();
    }

    /* ------------------------------------------------------------- report */

    @Test
    void unSeulReportParSeanceEtSeulementAJusquA48hAvantLaSeance() {
        List<Instant> dates = threeSlots(trainer, 10, 14);
        long id = bookAndPay(candidate, trainer, pack, dates);

        // Plus de 48 h avant : le report est confirmé immédiatement, sans validation de l'expert.
        Map<String, Object> options = prep.rescheduleSlots(candidate, id, 2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots = (List<Map<String, Object>>) options.get("slots");
        Instant target = slots.stream().map(m -> (Instant) m.get("startsAt"))
                .filter(s -> s.isAfter(dates.get(1))).findFirst().orElseThrow();
        prep.reschedule(candidate, id, 2, Map.of("startsAt", target.toString()));
        PrepSession moved = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow();
        assertEquals("REPORTED", moved.getStatus());
        assertEquals(target, moved.getStartsAt());
        assertTrue(moved.isRescheduleUsed());
        assertTrue(notificationCount(candidate, "PREP_SESSION") >= 1);
        assertTrue(notificationCount(formateur, "INFO") >= 1);

        // Deuxième report de la même séance : refusé (un seul report par séance).
        ResponseStatusException twice = assertThrows(ResponseStatusException.class,
                () -> prep.reschedule(candidate, id, 2, Map.of("startsAt", dates.get(2).plusSeconds(3600).toString())));
        assertEquals(409, twice.getStatusCode().value());
        assertTrue(String.valueOf(twice.getReason()).contains("déjà été reportée"), String.valueOf(twice.getReason()));

        // Une autre séance garde son propre report : le compteur est par séance, pas par accompagnement.
        Map<String, Object> options1 = prep.rescheduleSlots(candidate, id, 1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots1 = (List<Map<String, Object>>) options1.get("slots");
        Instant target1 = slots1.stream().map(m -> (Instant) m.get("startsAt"))
                .filter(s -> s.isAfter(dates.get(0))).findFirst().orElseThrow();
        prep.reschedule(candidate, id, 1, Map.of("startsAt", target1.toString()));
        assertEquals("REPORTED", sessions.findByReservationIdAndSessionNo(id, 1).orElseThrow().getStatus());

        // Séance à moins de 48 h : report refusé, la séance garde sa date et le candidat est averti.
        Instant in30h = Instant.now().plus(Duration.ofHours(30))
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        moveSessionTo(id, 3, in30h);
        ResponseStatusException tooLate = assertThrows(ResponseStatusException.class,
                () -> prep.reschedule(candidate, id, 3, Map.of("startsAt", dates.get(2).plusSeconds(3600).toString())));
        assertEquals(409, tooLate.getStatusCode().value());
        assertTrue(String.valueOf(tooLate.getReason()).contains("moins de 48 heures"), String.valueOf(tooLate.getReason()));
        PrepSession third = sessions.findByReservationIdAndSessionNo(id, 3).orElseThrow();
        assertEquals("PLANNED", third.getStatus());
        assertEquals(in30h.truncatedTo(java.time.temporal.ChronoUnit.SECONDS), third.getStartsAt());
        assertTrue(notificationCount(candidate, "PREP_ALERT") >= 1);
    }

    /* ------------------------------------------------------------ rappel */

    @Test
    void rappelJ1EnvoyeUneSeuleFoisDansLes24Heures() {
        User other = saveUser("Cand Lointain", Role.CANDIDAT);
        long due = bookAndPay(candidate, trainer, pack, threeSlots(trainer, 10, 14));
        long far = bookAndPay(other, trainer, pack, threeSlots(trainer, 11, 15));

        // Une séance du premier pack a lieu dans 10 h ; les autres séances sont à plus de 24 h.
        moveSessionTo(due, 1, Instant.now().plus(Duration.ofHours(10)));

        reminders.remindUpcoming();
        assertNotNull(sessions.findByReservationIdAndSessionNo(due, 1).orElseThrow().getReminderSentAt());
        assertNull(sessions.findByReservationIdAndSessionNo(due, 2).orElseThrow().getReminderSentAt());
        assertNull(sessions.findByReservationIdAndSessionNo(due, 3).orElseThrow().getReminderSentAt());
        assertTrue(sessions.findByReservationIdOrderBySessionNoAsc(far).stream()
                .allMatch(s -> s.getReminderSentAt() == null));
        assertEquals(1, notificationCount(candidate, "PREP_REMINDER"));
        assertEquals(0, notificationCount(other, "PREP_REMINDER"));

        reminders.remindUpcoming();
        assertEquals(1, notificationCount(candidate, "PREP_REMINDER"));
    }
}
