package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.*;
import ma.ensat.hirelink.repository.*;
import ma.ensat.hirelink.service.ExpertCalendarService;
import ma.ensat.hirelink.service.PrepEarningService;
import ma.ensat.hirelink.service.PrepLifecycleService;
import ma.ensat.hirelink.service.PrepService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cycle de vie complet d'un pack de préparation : dates fixes choisies avant paiement, case d'engagement,
 * séquestre, report par séance, absence, annulation expert, remboursements, suspension, expiration et espace expert.
 * Base : schéma temporaire HIRELINK_TEST_DB_MAIN (create-drop via application.properties de test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PrepLifecycleIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Casablanca");
    private static final int PRICE = 900;

    @Autowired PrepService prep;
    @Autowired PrepLifecycleService lifecycle;
    @Autowired PrepEarningService earningService;
    @Autowired ExpertCalendarService calendar;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired PrepPackRepository packs;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired VerificationSpecialtyRepository specialties;
    @Autowired ExpertSlotRepository expertSlots;
    @Autowired ExpertWeeklyHoursRepository weekly;
    @Autowired PrepReservationRepository reservations;
    @Autowired PrepSessionRepository sessions;
    @Autowired PrepRefundRepository refunds;
    @Autowired PrepEarningRepository earnings;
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
        wipe("verification_decisions");
        wipe("verification_evidence");
        wipe("verification_specialties");
        wipe("verification_cases");
        wipe("notifications");
        wipe("prep_messages");
        wipe("prep_availabilities");
        wipe("prep_target_offers");
        wipe("expert_ratings");
        wipe("expert_proofs");
        wipe("expert_slots");
        wipe("prep_reservations");
        wipe("prep_sessions");
        wipe("prep_earnings");
        wipe("prep_refunds");
        wipe("prep_waitlist");
        wipe("payment_transactions");
        wipe("billing_invoices");
        wipe("expert_weekly_hours");
        wipe("expert_blocked_days");
        wipe("expert_skills");
        wipe("expert_access_tokens");
        wipe("trainer_packs");
        wipe("expert_applications");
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
        wipe("memberships");
        wipe("organization_invitations");
        wipe("organization_events");
        wipe("organization_notes");
        wipe("organizations");
        wipe("candidate_cvs");
        wipe("profile_versions");
        wipe("user_sessions");
        wipe("users");

        candidate = saveUser("Salma Ouazzani", Role.CANDIDAT);
        formateur = saveUser("Sara Formatrice", Role.FORMATEUR);
        trainer = saveTrainer(formateur, "CV");
        pack = savePack("CV", "Pack CV", PRICE, 3, 2);
        link(trainer, pack);
        openWeeklyHours(trainer);
    }

    /* ------------------------------------------------------------ fixtures */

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

    private Trainer saveTrainer(User user, String... specialtyCodes) {
        Trainer t = new Trainer();
        t.setUser(user);
        t.setFullName(user.getFullName());
        t.setEmail(user.getEmail());
        t.setBio("Coach carrière : dix ans de recrutement et de préparation aux entretiens.");
        t.setDomains(String.join(",", specialtyCodes));
        t.setStatus("ACTIVE");
        t.setActive(true);
        t.setPublished(true);
        t.setVerificationStatus("APPROVED");
        t.setCommitmentAccepted(true);
        t.setMaxActivePacks(10);
        t = trainers.save(t);
        for (String code : specialtyCodes) {
            VerificationSpecialty s = new VerificationSpecialty();
            s.setTrainerId(t.getId());
            s.setSpecialtyCode(code);
            s.setLabel(code);
            s.setStatus("APPROVED");
            s.setSubmittedAt(Instant.now());
            s.setDecidedAt(Instant.now());
            specialties.save(s);
        }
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

    private void link(Trainer t, PrepPack p) {
        trainerPacks.save(new TrainerPack(t.getId(), p.getId()));
    }

    /** 10 h ouvertes par semaine (lundi-vendredi 09:00-11:00) pour dépasser le minimum de 6 h. */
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

    private ExpertSlot manualSlot(Trainer t, Instant start) {
        ExpertSlot s = new ExpertSlot();
        s.setTrainerId(t.getId());
        s.setStartsAt(start);
        s.setEndsAt(start.plus(Duration.ofMinutes(60)));
        s.setSource("MANUAL");
        return expertSlots.save(s);
    }

    private Instant dayAt(int daysAhead, int hour) {
        return LocalDate.now(ZONE).plusDays(daysAhead).atTime(hour, 0).atZone(ZONE).toInstant();
    }

    private List<Instant> threeSlots(Trainer t) {
        return threeSlots(t, 10, 14);
    }

    private List<Instant> threeSlots(Trainer t, int firstDay, int hour) {
        List<Instant> out = new ArrayList<>();
        for (int i : new int[]{0, 2, 4}) {
            Instant st = dayAt(firstDay + i, hour);
            manualSlot(t, st);
            out.add(st);
        }
        return out;
    }

    /** Réserve avec l'expert choisi, choisit les 3 dates (retenues 10 min) et paie. */
    private long bookAndPay(User cand, Trainer t, PrepPack p, List<Instant> dates) {
        Map<String, Object> reserved = prep.reserve(cand, p.getId(), null, t.getId());
        long id = ((Number) reserved.get("id")).longValue();
        scheduleAll(cand, id, dates);
        prep.pay(cand, id, "SUCCESS", "lc-" + System.nanoTime(), Map.of("charterAccepted", true));
        assertEquals("PAID", reservations.findById(id).orElseThrow().getPaymentStatus());
        return id;
    }

    private void scheduleAll(User cand, long id, List<Instant> dates) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sessionNo", i + 1);
            m.put("startsAt", dates.get(i).toString());
            rows.add(m);
        }
        prep.scheduleAll(cand, id, Map.of("sessions", rows));
    }

    private void moveSessionToPast(long reservationId, int sessionNo, int hoursAgo) {
        Instant st = Instant.now().minus(Duration.ofHours(hoursAgo));
        jdbc.update("UPDATE prep_sessions SET starts_at = ?, ends_at = ? WHERE reservation_id = ? AND session_no = ?",
                java.sql.Timestamp.from(st), java.sql.Timestamp.from(st.plus(Duration.ofMinutes(45))), reservationId, sessionNo);
    }

    private void expirePackInDb(long reservationId) {
        Instant past = Instant.now().minus(Duration.ofHours(1));
        jdbc.update("UPDATE prep_reservations SET pack_ends_at = ? WHERE id = ?",
                java.sql.Timestamp.from(past), reservationId);
    }

    private static void assertMoney(String expected, Object actual) {
        assertNotNull(actual, "montant attendu " + expected);
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(String.valueOf(actual))),
                "attendu " + expected + " mais obtenu " + actual);
    }

    private static void assertConflict(ResponseStatusException e, String expectedFragment) {
        assertEquals(HttpStatus.CONFLICT.value(), e.getStatusCode().value());
        assertTrue(String.valueOf(e.getReason()).contains(expectedFragment),
                "message attendu contenant « " + expectedFragment + " » mais reçu : " + e.getReason());
    }

    private int notificationsWithTitle(User u, String fragment) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE user_id = ? AND title LIKE ?",
                Integer.class, u.getId(), "%" + fragment + "%").intValue();
    }

    /* ------------------------------------------------- 1. parcours normal */

    @Test
    void packTroisSeances900MadNormalPayeAFaireEtExpert765Plateforme135() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        // Séquestre : aucun gain tant que le pack n'est pas terminé.
        assertTrue(earnings.findByReservationId(id).isEmpty(), "l'expert n'est jamais payé avant la fin du pack");
        PrepReservation paid = reservations.findById(id).orElseThrow();
        assertNotNull(paid.getPackEndsAt());
        assertEquals(dates.get(0), paid.getScheduledAt());

        // Les 3 séances existent, réalisées une par une par l'expert.
        List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(id);
        assertEquals(3, list.size());
        for (int no = 1; no <= 3; no++) {
            moveSessionToPast(id, no, 5 - no);
            prep.completeSession(formateur, id, no);
            if (no < 3) assertTrue(earnings.findByReservationId(id).isEmpty(), "pas de gain avant la 3e séance");
        }
        PrepReservation done = reservations.findById(id).orElseThrow();
        assertNotNull(done.getFinalizedAt(), "le pack est clôturé après la dernière séance");
        assertEquals("COMPLETED", done.getStatus());

        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("900.00", e.getGrossAmount());
        assertMoney("765.00", e.getExpertAmount());
        assertMoney("135.00", e.getPlatformAmount());
        assertEquals("DUE", e.getStatus(), "le gain attend le versement par l'administration");
        assertTrue(notificationsWithTitle(formateur, "Pack terminé") >= 1);
    }

    /* ------------------------------------------------- 2. case + dates */

    @Test
    void paiementSansCaseEngagementBloqueEtSansToutesLesDatesBloque() {
        Map<String, Object> reserved = prep.reserve(candidate, pack.getId(), null, trainer.getId());
        long id = ((Number) reserved.get("id")).longValue();
        List<Instant> dates = threeSlots(trainer);

        // Sans aucune date retenue : refus avant débit.
        ResponseStatusException noDates = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, id, "SUCCESS", "lc-nodates-" + System.nanoTime(), Map.of("charterAccepted", true)));
        assertConflict(noDates, "toutes les séances");
        assertEquals("UNPAID", reservations.findById(id).orElseThrow().getPaymentStatus());

        // Dates retenues mais case non cochée : refus serveur avant débit.
        scheduleAll(candidate, id, dates);
        ResponseStatusException noCharter = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, id, "SUCCESS", "lc-nocharter-" + System.nanoTime(), Map.of()));
        assertEquals(HttpStatus.BAD_REQUEST.value(), noCharter.getStatusCode().value());
        assertTrue(String.valueOf(noCharter.getReason()).contains("J'ai compris que ces dates sont fixes"));
        assertEquals("UNPAID", reservations.findById(id).orElseThrow().getPaymentStatus());

        // Case cochée : le paiement aboutit et les 3 dates sont fermes.
        Map<String, Object> paid = prep.pay(candidate, id, "SUCCESS", "lc-ok-" + System.nanoTime(),
                Map.of("charterAccepted", true));
        assertEquals("PAID", paid.get("paymentStatus"));
        assertTrue(Boolean.TRUE.equals(reservations.findById(id).orElseThrow().isCharterAccepted()));
    }

    /* ------------------------------------------------- 3. report par séance */

    @Test
    void reportPlusDe48hConfirmePuisDeuxiemeReportRefuseEtMoins48hRefuse() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        // Report séance 2 à plus de 48 h : confirmation immédiate, sans validation de l'expert.
        Map<String, Object> options = prep.rescheduleSlots(candidate, id, 2);
        assertEquals("RESCHEDULE", options.get("mode"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots = (List<Map<String, Object>>) options.get("slots");
        Instant target = slots.stream().map(m -> (Instant) m.get("startsAt"))
                .filter(s -> s.isAfter(dates.get(1)))
                .findFirst().orElseThrow();
        prep.reschedule(candidate, id, 2, Map.of("startsAt", target.toString()));
        PrepSession s2 = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow();
        assertEquals("REPORTED", s2.getStatus());
        assertEquals(target, s2.getStartsAt());
        assertTrue(s2.isRescheduleUsed());
        assertEquals(1, reservations.findById(id).orElseThrow().getReschedules());
        assertTrue(notificationsWithTitle(candidate, "Séance reportée") >= 1);
        assertTrue(notificationsWithTitle(formateur, "Séance reportée") >= 1);

        // L'espace expert affiche bien le statut « Reportée ».
        Map<String, Object> packsView = prep.expertPacks(formateur, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) packsView.get("items");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> viewSessions = (List<Map<String, Object>>) items.get(0).get("sessions");
        assertEquals("Reportée", viewSessions.get(1).get("statusLabel"));

        // Deuxième report de la même séance : refusé (1 report par séance).
        Instant another = slots.stream().map(m -> (Instant) m.get("startsAt"))
                .filter(s -> !s.equals(target) && !s.equals(dates.get(1)))
                .skip(2).findFirst().orElseThrow();
        ResponseStatusException twice = assertThrows(ResponseStatusException.class,
                () -> prep.reschedule(candidate, id, 2, Map.of("startsAt", another.toString())));
        assertConflict(twice, "déjà été reportée");
        assertEquals(target, sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow().getStartsAt());

        // Séance à moins de 48 h : report refusé, la séance garde sa date, candidat averti.
        Instant in30h = Instant.now().plus(Duration.ofHours(30))
                .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        jdbc.update("UPDATE prep_sessions SET starts_at = ?, ends_at = ? WHERE reservation_id = ? AND session_no = 3",
                java.sql.Timestamp.from(in30h), java.sql.Timestamp.from(in30h.plus(Duration.ofMinutes(45))), id);
        ResponseStatusException tooLate = assertThrows(ResponseStatusException.class,
                () -> prep.reschedule(candidate, id, 3, Map.of("startsAt", dates.get(2).plusSeconds(3600).toString())));
        assertConflict(tooLate, "moins de 48");
        assertEquals(in30h.truncatedTo(java.time.temporal.ChronoUnit.SECONDS),
                sessions.findByReservationIdAndSessionNo(id, 3).orElseThrow().getStartsAt());
        assertEquals("PLANNED", sessions.findByReservationIdAndSessionNo(id, 3).orElseThrow().getStatus());
        assertTrue(notificationsWithTitle(candidate, "Report impossible") >= 1);
    }

    /* ------------------------------------------------- 4. absence candidat */

    @Test
    void candidatAbsentSeancePerdueSansRemboursementEtPayeeALExpert() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        moveSessionToPast(id, 1, 3);
        prep.reportProblem(formateur, id, 1, Map.of("type", "CANDIDATE_ABSENT", "note", "Candidat absent au rendez-vous"));
        PrepSession s1 = sessions.findByReservationIdAndSessionNo(id, 1).orElseThrow();
        assertEquals("LOST_CANDIDATE", s1.getStatus());
        assertEquals("CANDIDATE_ABSENT", s1.getIncidentType());

        // Les deux autres séances ont lieu : le pack se clôture avec le brut complet.
        moveSessionToPast(id, 2, 2);
        moveSessionToPast(id, 3, 1);
        prep.completeSession(formateur, id, 2);
        prep.completeSession(formateur, id, 3);

        assertEquals("COMPLETED", reservations.findById(id).orElseThrow().getStatus());
        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("900.00", e.getGrossAmount());
        assertMoney("765.00", e.getExpertAmount());
        assertMoney("135.00", e.getPlatformAmount());
        assertTrue(refunds.findByReservationIdOrderByCreatedAtDesc(id).isEmpty(), "aucun remboursement pour absence candidat");
    }

    /* ------------------------------------------------- 5. annulation expert */

    @Test
    void expertAnnulePuisCandidatChoisitNouvelleDateFinPackReporteeEtExpertPaye765() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);
        Instant oldEnd = reservations.findById(id).orElseThrow().getPackEndsAt();
        Instant oldSession2 = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow().getStartsAt();

        prep.expertCancel(formateur, id, 2, Map.of("note", "Imprévu"));
        assertEquals("CANCELLED_EXPERT", sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow().getStatus());
        Trainer after = trainers.findById(trainer.getId()).orElseThrow();
        assertEquals(1, after.getPenaltyStrikes(), "compteur de pénalité expert");
        assertFalse(after.isReducedVisibility());
        assertTrue(notificationsWithTitle(candidate, "Séance annulée par l'expert") >= 1);

        // Nouvelle date avec le même expert : le pack est prolongé d'autant.
        Map<String, Object> opts = prep.rescheduleSlots(candidate, id, 2);
        assertEquals("REBOOK", opts.get("mode"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> slots = (List<Map<String, Object>>) opts.get("slots");
        Instant newDate = slots.stream().map(m -> (Instant) m.get("startsAt"))
                .filter(s -> s.isAfter(oldSession2)).findFirst().orElseThrow();
        prep.resolveExpertCancel(candidate, id, 2, Map.of("choice", "REBOOK", "startsAt", newDate.toString()));
        PrepSession s2 = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow();
        assertEquals("PLANNED", s2.getStatus());
        assertEquals(newDate, s2.getStartsAt());
        assertFalse(s2.isCancelledByExpert());
        PrepReservation r = reservations.findById(id).orElseThrow();
        assertTrue(r.getPackEndsAt().isAfter(oldEnd), "la fin du pack est reportée");
        assertEquals(0, r.getRefundedTotal().compareTo(BigDecimal.ZERO));

        // Toutes les séances réalisées : l'expert est payé normalement, aucune pénalité financière.
        for (int no = 1; no <= 3; no++) {
            moveSessionToPast(id, no, 5 - no);
            prep.completeSession(formateur, id, no);
        }
        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("900.00", e.getGrossAmount());
        assertMoney("765.00", e.getExpertAmount());
        assertMoney("135.00", e.getPlatformAmount());
    }

    @Test
    void expertAnnuleCandidatDemandeRemboursement300ExpertPerd255Plateforme45() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        prep.expertCancel(formateur, id, 2, Map.of("note", "Indisponible"));
        prep.resolveExpertCancel(candidate, id, 2, Map.of("choice", "REFUND"));

        PrepReservation r = reservations.findById(id).orElseThrow();
        assertMoney("300.00", r.getRefundedTotal());
        PrepSession s2 = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow();
        assertEquals("REFUNDED", s2.getStatus());
        assertMoney("300.00", s2.getRefundedAmount());
        List<PrepRefund> rows = refunds.findByReservationIdOrderByCreatedAtDesc(id);
        assertEquals(1, rows.size());
        assertMoney("300.00", rows.get(0).getAmount());
        assertEquals("EXPERT_CANCEL", rows.get(0).getReason());
        // Rien n'est encore versé : le gain n'existe qu'à la fin du pack.
        assertTrue(earnings.findByReservationId(id).isEmpty());

        moveSessionToPast(id, 1, 3);
        moveSessionToPast(id, 3, 2);
        prep.completeSession(formateur, id, 1);
        prep.completeSession(formateur, id, 3);

        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("600.00", e.getGrossAmount());
        assertMoney("510.00", e.getExpertAmount());
        assertMoney("90.00", e.getPlatformAmount());
        // L'expert perd 765 - 510 = 255 MAD ; la plateforme perd 135 - 90 = 45 MAD.
        assertMoney("255.00", new BigDecimal("765.00").subtract(e.getExpertAmount()));
        assertMoney("45.00", new BigDecimal("135.00").subtract(e.getPlatformAmount()));
    }

    /* ------------------------------------------------- 6. aucun créneau libre */

    @Test
    void reportSansCreneauLibreGardeLaDateEtAvertitLeCandidat() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        // Fin de pack si proche qu'aucun créneau (préavis 12 h) ne peut tenir avant.
        Instant soon = Instant.now().plus(Duration.ofHours(1));
        jdbc.update("UPDATE prep_reservations SET pack_ends_at = ? WHERE id = ?",
                java.sql.Timestamp.from(soon), id);

        Map<String, Object> opts = prep.rescheduleSlots(candidate, id, 2);
        @SuppressWarnings("unchecked")
        List<?> slots = (List<?>) opts.get("slots");
        assertTrue(slots.isEmpty(), "aucun créneau libre avant la fin du pack");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> prep.reschedule(candidate, id, 2, Map.of("startsAt", dates.get(1).plusSeconds(3600).toString())));
        assertConflict(ex, "Aucun créneau libre");
        assertEquals(dates.get(1), sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow().getStartsAt(),
                "la séance garde sa date");
        assertEquals("PLANNED", sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow().getStatus());

        // Candidat averti ; aucun cas administratif n'est créé.
        prep.rescheduleSlots(candidate, id, 2);
        assertTrue(notificationsWithTitle(candidate, "Aucun créneau libre") >= 1);
        int adminCases = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE title LIKE '%Cas exceptionnel%' OR body LIKE '%REPORT_IMPOSSIBLE%'",
                Integer.class);
        assertEquals(0, adminCases);
    }

    /* ------------------------------------------------- 7. expiration du pack */

    @Test
    void packExpireFautCandidatSeancesRestantesPerduesExpertPaye900() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        expirePackInDb(id);
        Map<String, Object> run = lifecycle.processAutomatic();
        assertTrue(((Number) run.get("expiredPacks")).intValue() >= 1);

        PrepReservation r = reservations.findById(id).orElseThrow();
        assertEquals("COMPLETED", r.getStatus());
        assertNotNull(r.getFinalizedAt());
        List<PrepSession> list = sessions.findByReservationIdOrderBySessionNoAsc(id);
        assertTrue(list.stream().allMatch(s -> "LOST_CANDIDATE".equals(s.getStatus())),
                "séances restantes perdues, sans remboursement");
        assertEquals(0, r.getRefundedTotal().compareTo(BigDecimal.ZERO));
        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("900.00", e.getGrossAmount());
        assertMoney("765.00", e.getExpertAmount());
        assertMoney("135.00", e.getPlatformAmount());
        assertTrue(notificationsWithTitle(candidate, "Pack expiré") >= 1);
    }

    @Test
    void packExpireFautExpertSeancesRestantesRemboursees300Chacune() {
        List<Instant> dates = threeSlots(trainer);
        long id = bookAndPay(candidate, trainer, pack, dates);

        // Séance 1 réalisée, séances 2 et 3 annulées par l'expert (fautes expert).
        moveSessionToPast(id, 1, 5);
        prep.completeSession(formateur, id, 1);
        prep.expertCancel(formateur, id, 2, Map.of("note", "Annulée"));
        prep.expertCancel(formateur, id, 3, Map.of("note", "Annulée"));
        assertEquals(2, trainers.findById(trainer.getId()).orElseThrow().getPenaltyStrikes());
        assertTrue(trainers.findById(trainer.getId()).orElseThrow().isReducedVisibility());

        expirePackInDb(id);
        lifecycle.processAutomatic();

        PrepReservation r = reservations.findById(id).orElseThrow();
        assertEquals("COMPLETED", r.getStatus());
        assertMoney("600.00", r.getRefundedTotal());
        PrepSession s1 = sessions.findByReservationIdAndSessionNo(id, 1).orElseThrow();
        PrepSession s2 = sessions.findByReservationIdAndSessionNo(id, 2).orElseThrow();
        PrepSession s3 = sessions.findByReservationIdAndSessionNo(id, 3).orElseThrow();
        assertEquals("DONE", s1.getStatus());
        assertEquals("REFUNDED", s2.getStatus());
        assertEquals("REFUNDED", s3.getStatus());
        assertMoney("300.00", s2.getRefundedAmount());
        assertMoney("300.00", s3.getRefundedAmount());
        assertEquals(2, refunds.findByReservationIdOrderByCreatedAtDesc(id).size());

        // Ce qui reste : la séance réalisée. Expert 85 % de 300 = 255, plateforme 45.
        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        assertMoney("300.00", e.getGrossAmount());
        assertMoney("255.00", e.getExpertAmount());
        assertMoney("45.00", e.getPlatformAmount());
        assertTrue(notificationsWithTitle(candidate, "Pack expiré") >= 1);
    }

    /* ------------------------------------------------- 8. suspension expert */

    @Test
    void troisiemeAvertissementSuspendLExpertEtRembourseToutesLesSeancesNonTerminees() {
        // Un second pack et un second candidat pour vérifier que la suspension touche tous les candidats de l'expert.
        PrepPack pack2 = savePack("ENTRETIEN", "Pack Entretien", PRICE, 3, 2);
        link(trainer, pack2);
        VerificationSpecialty entretien = new VerificationSpecialty();
        entretien.setTrainerId(trainer.getId());
        entretien.setSpecialtyCode("ENTRETIEN");
        entretien.setLabel("ENTRETIEN");
        entretien.setStatus("APPROVED");
        entretien.setSubmittedAt(Instant.now());
        entretien.setDecidedAt(Instant.now());
        specialties.save(entretien);
        User candidate2 = saveUser("Nadia Benali", Role.CANDIDAT);

        List<Instant> dates1 = threeSlots(trainer);
        long res1 = bookAndPay(candidate, trainer, pack, dates1);
        List<Instant> dates2 = threeSlots(trainer, 11, 15);
        long res2 = bookAndPay(candidate2, trainer, pack2, dates2);

        // Sur le pack 2, la séance 1 a eu lieu.
        moveSessionToPast(res2, 1, 4);
        prep.completeSession(formateur, res2, 1);

        // 1re annulation : avertissement.
        prep.expertCancel(formateur, res1, 1, Map.of("note", "x"));
        assertEquals(1, trainers.findById(trainer.getId()).orElseThrow().getPenaltyStrikes());
        assertFalse(trainers.findById(trainer.getId()).orElseThrow().isReducedVisibility());

        // 2e annulation : visibilité réduite, pas encore suspendu.
        prep.expertCancel(formateur, res1, 2, Map.of("note", "x"));
        Trainer reduced = trainers.findById(trainer.getId()).orElseThrow();
        assertEquals(2, reduced.getPenaltyStrikes());
        assertTrue(reduced.isReducedVisibility());
        assertFalse(reduced.isSuspended());
        assertTrue(reduced.isVisibleToCandidates());

        // 3e annulation : suspension + remboursement de toutes les séances non terminées.
        prep.expertCancel(formateur, res1, 3, Map.of("note", "x"));
        Trainer suspended = trainers.findById(trainer.getId()).orElseThrow();
        assertEquals(3, suspended.getPenaltyStrikes());
        assertTrue(suspended.isSuspended());
        assertFalse(suspended.isReducedVisibility());
        assertFalse(suspended.isVisibleToCandidates());
        assertFalse(calendar.isBookable(suspended));

        // Pack 1 : les 3 séances (dont les 2 déjà annulées) sont remboursées, brut 0.
        PrepReservation r1 = reservations.findById(res1).orElseThrow();
        assertMoney("900.00", r1.getRefundedTotal());
        assertTrue(r1.getFinalizedAt() != null);
        for (PrepSession s : sessions.findByReservationIdOrderBySessionNoAsc(res1)) {
            assertEquals("REFUNDED", s.getStatus());
            assertMoney("300.00", s.getRefundedAmount());
        }
        PrepEarning e1 = earnings.findByReservationId(res1).orElseThrow();
        assertMoney("0.00", e1.getGrossAmount());
        assertMoney("0.00", e1.getExpertAmount());

        // Pack 2 : séance 1 réalisée conservée, séances 2 et 3 (non terminées) remboursées -> brut 300.
        PrepReservation r2 = reservations.findById(res2).orElseThrow();
        assertMoney("600.00", r2.getRefundedTotal());
        assertTrue(r2.getFinalizedAt() != null);
        assertEquals("DONE", sessions.findByReservationIdAndSessionNo(res2, 1).orElseThrow().getStatus());
        assertEquals("REFUNDED", sessions.findByReservationIdAndSessionNo(res2, 2).orElseThrow().getStatus());
        assertEquals("REFUNDED", sessions.findByReservationIdAndSessionNo(res2, 3).orElseThrow().getStatus());
        PrepEarning e2 = earnings.findByReservationId(res2).orElseThrow();
        assertMoney("300.00", e2.getGrossAmount());
        assertMoney("255.00", e2.getExpertAmount());
        assertMoney("45.00", e2.getPlatformAmount());

        // Les deux candidats sont prévenus ; un nouvel expert n'est plus accepté.
        assertTrue(notificationsWithTitle(candidate, "Expert suspendu") >= 1);
        assertTrue(notificationsWithTitle(candidate2, "Expert suspendu") >= 1);
        User candidate3 = saveUser("Karim Idrissi", Role.CANDIDAT);
        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> prep.reserve(candidate3, pack.getId(), null, trainer.getId()));
        assertEquals(HttpStatus.BAD_REQUEST.value(), refused.getStatusCode().value());
    }

    /* ------------------------------------------------- 9. espace expert */

    @Test
    void espaceExpertMontreSeulementLesPacksPayesAvecLesMontantsReelsEtLesTotaux() {
        List<Instant> dates = threeSlots(trainer);
        // Une demande non payée ne doit jamais apparaître chez l'expert.
        User other = saveUser("Autre Candidat", Role.CANDIDAT);
        prep.reserve(other, pack.getId(), null, trainer.getId());

        long id = bookAndPay(candidate, trainer, pack, dates);

        Map<String, Object> view = prep.expertPacks(formateur, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) view.get("items");
        assertEquals(1, items.size(), "seuls les packs payés apparaissent");
        Map<String, Object> item = items.get(0);
        assertEquals("Salma", item.get("candidateFirstName"), "prénom du candidat uniquement");
        assertEquals("EN_COURS", item.get("status"));
        assertEquals("En cours", item.get("statusLabel"));
        assertEquals(3, ((Number) item.get("sessionCount")).intValue());
        assertMoney("900.00", item.get("totalPaid"));
        assertMoney("765.00", item.get("expertNet"));
        assertMoney("135.00", item.get("platformCommission"));
        assertNotNull(item.get("expectedPaymentDate"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) item.get("sessions");
        assertEquals(3, list.size());
        assertTrue(list.stream().allMatch(s -> "À venir".equals(s.get("statusLabel"))));
        assertNotNull(list.get(0).get("date"));
        assertNotNull(list.get(0).get("hour"));
        @SuppressWarnings("unchecked")
        Map<String, Object> totals = (Map<String, Object>) view.get("totals");
        assertMoney("765.00", totals.get("enCours"));
        assertMoney("0.00", totals.get("enAttente"));
        assertMoney("0.00", totals.get("dejaRecu"));

        // Toutes les séances réalisées : « Terminé — paiement en attente », gain créé à la fin du pack.
        for (int no = 1; no <= 3; no++) {
            moveSessionToPast(id, no, 5 - no);
            prep.completeSession(formateur, id, no);
        }
        Map<String, Object> view2 = prep.expertPacks(formateur, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> item2 = ((List<Map<String, Object>>) view2.get("items")).get(0);
        assertEquals("TERMINE_PAIEMENT_EN_ATTENTE", item2.get("status"));
        assertEquals("Terminé — paiement en attente", item2.get("statusLabel"));
        @SuppressWarnings("unchecked")
        Map<String, Object> totals2 = (Map<String, Object>) view2.get("totals");
        assertMoney("0.00", totals2.get("enCours"));
        assertMoney("765.00", totals2.get("enAttente"));
        assertMoney("0.00", totals2.get("dejaRecu"));

        // L'administration verse : statut « Payé », date de versement, total du mois.
        PrepEarning e = earnings.findByReservationId(id).orElseThrow();
        User admin = saveUser("Admin Test", Role.ADMINISTRATEUR);
        earningService.markPaid(admin, e.getId(), "VIR-001");
        String month = YearMonth.now(ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        Map<String, Object> view3 = prep.expertPacks(formateur, month);
        @SuppressWarnings("unchecked")
        Map<String, Object> item3 = ((List<Map<String, Object>>) view3.get("items")).get(0);
        assertEquals("PAYE", item3.get("status"));
        assertEquals("Payé", item3.get("statusLabel"));
        assertNotNull(item3.get("paidAt"));
        assertEquals(item3.get("paidAt"), item3.get("expectedPaymentDate"));
        @SuppressWarnings("unchecked")
        Map<String, Object> totals3 = (Map<String, Object>) view3.get("totals");
        assertMoney("0.00", totals3.get("enCours"));
        assertMoney("0.00", totals3.get("enAttente"));
        assertMoney("765.00", totals3.get("dejaRecu"));
        // Un autre mois ne compte pas le versement.
        Map<String, Object> other3 = prep.expertPacks(formateur, "2020-01");
        @SuppressWarnings("unchecked")
        Map<String, Object> totalsOther = (Map<String, Object>) other3.get("totals");
        assertMoney("0.00", totalsOther.get("dejaRecu"));
        assertTrue(notificationsWithTitle(formateur, "Paiement du pack envoyé") >= 1);
    }

    /* ------------------------------------------------- 10. engagement expert */

    @Test
    void acceptationEngagementExpertEnregistree() {
        User freshUser = saveUser("Nouvel Expert", Role.FORMATEUR);
        Trainer fresh = saveTrainer(freshUser, "CV");
        fresh.setCommitmentAccepted(false);
        fresh.setCommitmentAcceptedAt(null);
        fresh = trainers.save(fresh);
        assertTrue(!trainers.findById(fresh.getId()).orElseThrow().isVisibleToCandidates(),
                "sans engagement accepté, l'expert n'est pas visible côté candidats");
        Map<String, Object> res = prep.acceptCommitment(freshUser);
        assertEquals(Boolean.TRUE, res.get("commitmentAccepted"));
        Trainer reloaded = trainers.findById(fresh.getId()).orElseThrow();
        assertTrue(reloaded.isCommitmentAccepted());
        assertNotNull(reloaded.getCommitmentAcceptedAt());
        assertTrue(reloaded.isVisibleToCandidates(), "engagement accepté = visible côté candidats");
    }
}
