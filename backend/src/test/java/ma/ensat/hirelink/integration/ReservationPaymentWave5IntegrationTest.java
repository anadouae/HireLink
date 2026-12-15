package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.BillingInvoice;
import ma.ensat.hirelink.model.ExpertSlot;
import ma.ensat.hirelink.model.ExpertWeeklyHours;
import ma.ensat.hirelink.model.InAppNotification;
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
import ma.ensat.hirelink.repository.BillingInvoiceRepository;
import ma.ensat.hirelink.repository.ExpertSlotRepository;
import ma.ensat.hirelink.repository.ExpertWeeklyHoursRepository;
import ma.ensat.hirelink.repository.InAppNotificationRepository;
import ma.ensat.hirelink.repository.PrepPackRepository;
import ma.ensat.hirelink.repository.PrepReservationRepository;
import ma.ensat.hirelink.repository.TrainerPackRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.PrepService;
import ma.ensat.hirelink.service.VerificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Paiement expert au comptant : le paiement débite immédiatement, émet la facture et confirme
 * la séance ; le créneau retenu avant paiement devient la séance 1 ferme. Il n'y a plus
 * d'acceptation de l'expert : publier un créneau vaut engagement. Roule dans la transaction
 * du test (schéma temporaire).
 */
@SpringBootTest
@Transactional
class ReservationPaymentWave5IntegrationTest {

    private static final Map<String, Object> ALL_CHECKS =
            Map.of("identity", true, "qualification", true, "experience", true);

    @Autowired PrepService prep;
    @Autowired ExpertService experts;
    @Autowired VerificationService verification;
    @Autowired UserRepository users;
    @Autowired TrainerRepository trainers;
    @Autowired PrepPackRepository packs;
    @Autowired TrainerPackRepository trainerPacks;
    @Autowired PrepReservationRepository reservations;
    @Autowired ExpertSlotRepository expertSlots;
    @Autowired ExpertWeeklyHoursRepository weeklyHours;
    @Autowired jakarta.persistence.EntityManager em;
    @Autowired BillingInvoiceRepository invoices;
    @Autowired InAppNotificationRepository notifications;
    @Autowired VerificationCaseRepository cases;
    @Autowired VerificationEvidenceRepository evidence;
    @Autowired VerificationSpecialtyRepository specialties;

    /* --------------------------------------------------------- fixtures */

    private User user(Role role, String name) {
        User u = new User();
        u.setEmail(role.name().toLowerCase() + "-" + Long.toHexString(System.nanoTime()) + "@wave5.hirelink.local");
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
        p.setSessionCount(1);
        p.setSessionMinutes(60);
        p.setDurationWeeks(2);
        return packs.save(p);
    }

    /** 10 h ouvrées par semaine : l'expert est réservable (minimum 6 h). */
    private void openHours(Trainer t) {
        for (int dow = 1; dow <= 5; dow++) {
            ExpertWeeklyHours h = new ExpertWeeklyHours();
            h.setTrainerId(t.getId());
            h.setDayOfWeek(dow);
            h.setStartMinute(9 * 60);
            h.setEndMinute(11 * 60);
            h.setSlotMinutes(60);
            weeklyHours.save(h);
        }
    }

    private Map<String, Object> scheduleOne(User candidate, long id, ExpertSlot slot, Long trainerId) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        if (trainerId != null) body.put("trainerId", trainerId);
        body.put("sessions", List.of(Map.of("sessionNo", 1, "slotId", slot.getId())));
        return prep.scheduleAll(candidate, id, body);
    }

    private static Map<String, Object> charter() {
        return Map.of("charterAccepted", true);
    }

    private User admin() {
        return user(Role.ADMINISTRATEUR, "Admin Wave5");
    }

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
        VerificationCase c = cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow();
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
        approved = trainers.save(approved);
        openHours(approved);
        return approved;
    }

    private List<BillingInvoice> invoicesOf(User candidate) {
        return invoices.findByDebtorUserIdOrderByIssuedAtDesc(candidate.getId());
    }

    private ExpertSlot slot(Long trainerId, Instant start) {
        ExpertSlot s = new ExpertSlot();
        s.setTrainerId(trainerId);
        s.setStartsAt(start);
        s.setEndsAt(start.plus(Duration.ofMinutes(60)));
        return expertSlots.save(s);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> firstSlot(Map<String, Object> reservation) {
        return (Map<String, Object>) reservation.get("firstSlot");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sessionList(Map<String, Object> reservation) {
        return (List<Map<String, Object>>) reservation.get("sessions");
    }

    /* --------------------------------------------------------- débit immédiat */

    @Test
    void paiementSansCreneauRefusePuisDebiteAvecCreneauRetenu() {
        PrepPack p = pack("ENTRETIEN", "Entretiens Wave5", 500);
        // Un expert non publié pour ce pack : il ne doit jamais être choisi automatiquement.
        User draftUser = user(Role.FORMATEUR, "Draft Wave5");
        Trainer draft = trainer(draftUser, "ENTRETIEN");
        verification.ensureCase(draftUser);
        verification.requestSpecialty(draftUser, "ENTRETIEN", null);
        trainerPacks.save(new TrainerPack(draft.getId(), p.getId()));

        Trainer alpha = publishedExpert("Alpha Wave5");
        Trainer zoe = publishedExpert("Zoe Wave5");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        trainerPacks.save(new TrainerPack(zoe.getId(), p.getId()));

        User candidate = user(Role.CANDIDAT, "Candidat Wave5");

        Map<String, Object> reserved = prep.reserve(candidate, p.getId(), "Préparer mon entretien", null);
        assertNull(reserved.get("trainerId"), "aucun expert choisi à la réservation");
        long id = (Long) reserved.get("id");

        // Un pack payé sans première séance vendrait un accompagnement sans date : refus avant tout débit.
        ResponseStatusException noSlot = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, id, "SUCCESS", "wave5-sans-creneau-" + System.nanoTime(), charter()));
        assertEquals(HttpStatus.CONFLICT.value(), noSlot.getStatusCode().value());
        assertTrue(String.valueOf(noSlot.getReason()).contains("toutes les séances"),
                "le paiement exige que toutes les dates soient retenues");
        assertEquals("UNPAID", reservations.findById(id).orElseThrow().getPaymentStatus(), "aucun montant engagé");
        assertTrue(invoicesOf(candidate).isEmpty(), "aucune facture sans créneau ni débit");

        ExpertSlot first = slot(alpha.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(candidate, id, first, alpha.getId());

        String key = "wave5-" + System.nanoTime();
        Map<String, Object> paid = prep.pay(candidate, id, "SUCCESS", key, charter());
        assertEquals("PAID", paid.get("paymentStatus"), "le paiement débite immédiatement");
        assertEquals("SCHEDULED", paid.get("status"), "la séance 1 est fixée au paiement");
        assertEquals(alpha.getId(), paid.get("trainerId"), "l'expert du créneau retenu accompagne le candidat");
        assertNotNull(paid.get("paymentRef"));
        assertTrue(String.valueOf(paid.get("paymentRef")).startsWith("CAP-"), "référence de capture");
        assertNotNull(paid.get("capturedAt"));
        assertNotNull(paid.get("firstSlot"), "le créneau retenu devient la séance 1");
        assertEquals(first.getStartsAt(), paid.get("scheduledAt"));
        assertEquals(Boolean.TRUE, paid.get("dateCertaine"));
        assertEquals("CARD", paid.get("paymentMode"));
        assertFalse(paid.containsKey("acceptTimeoutHours"), "plus de délai d'acceptation");

        List<BillingInvoice> mine = invoicesOf(candidate);
        assertEquals(1, mine.size(), "la facture est émise au paiement");
        assertEquals(500.0, mine.get(0).getAmountTtc(), 0.001);

        List<Map<String, Object>> trainerRows = prep.listTrainerReservations(alpha.getUser(), null);
        Map<String, Object> row = trainerRows.stream()
                .filter(m -> ((Number) m.get("id")).longValue() == id)
                .findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("425.00").compareTo(new BigDecimal(String.valueOf(row.get("expertAmount")))),
                "85 % du montant débité revient à l'expert");

        String ref = String.valueOf(paid.get("paymentRef"));
        Map<String, Object> replay = prep.pay(candidate, id, "SUCCESS", key, charter());
        assertEquals(ref, replay.get("paymentRef"), "rejouer le paiement ne débite pas deux fois");
        assertEquals(1, invoicesOf(candidate).size());

        List<InAppNotification> expertInbox = notifications.findByUserIdOrderByCreatedAtDescIdDesc(alpha.getUser().getId());
        assertTrue(expertInbox.stream().anyMatch(n -> "Nouvelle séance confirmée".equals(n.getTitle())
                        && n.getBody().contains("paiement est réglé")),
                "l'expert attribué est prévenu que le paiement est réglé");
        assertTrue(notifications.findByUserIdOrderByCreatedAtDescIdDesc(draftUser.getId()).isEmpty(),
                "un expert non publié ne reçoit rien");
        assertTrue(notifications.findByUserIdOrderByCreatedAtDescIdDesc(candidate.getId()).stream()
                        .anyMatch(n -> "Séance confirmée".equals(n.getTitle())),
                "le candidat est prévenu que sa séance est confirmée");
    }

    @Test
    void expertChoisiParLeCandidatEstConserveEtNotifie() {
        PrepPack p = pack("CV", "CV Wave5", 300);
        Trainer alpha = approvedExpert("Alpha CV Wave5", "CV", "CV");
        Trainer zoe = approvedExpert("Zoe CV Wave5", "CV", "CV");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        trainerPacks.save(new TrainerPack(zoe.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Choix Wave5");

        Map<String, Object> reserved = prep.reserve(candidate, p.getId(), null, zoe.getId());
        assertEquals(zoe.getId(), reserved.get("trainerId"));
        long id = (Long) reserved.get("id");
        ExpertSlot first = slot(zoe.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(candidate, id, first, null);

        Map<String, Object> paid = prep.pay(candidate, id, "SUCCESS",
                "wave5-choix-" + System.nanoTime(), charter());
        assertEquals(zoe.getId(), paid.get("trainerId"), "l'attribution automatique ne remplace pas le choix du candidat");
        assertEquals("PAID", paid.get("paymentStatus"));

        List<InAppNotification> inbox = notifications.findByUserIdOrderByCreatedAtDescIdDesc(zoe.getUser().getId());
        assertTrue(inbox.stream().anyMatch(n -> n.getBody().contains("vous a choisi")),
                "l'expert choisi reçoit le message correspondant");
        assertTrue(notifications.findByUserIdOrderByCreatedAtDescIdDesc(alpha.getUser().getId()).stream()
                .noneMatch(n -> "Nouvelle séance confirmée".equals(n.getTitle())));
    }

    @Test
    void sansExpertEligibleLePaiementEstRefuseSansDebit() {
        // Code propre à ce scénario : le schéma temporaire partagé peut déjà contenir un expert approuvé « CV ».
        PrepPack p = pack("SANS_EXPERT_W5", "Pack sans expert Wave5", 250);
        User candidate = user(Role.CANDIDAT, "Candidat Sans Expert Wave5");

        Map<String, Object> reserved = prep.reserve(candidate, p.getId(), null, null);
        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, (Long) reserved.get("id"), "SUCCESS",
                        "wave5-seul-" + System.nanoTime(), charter()));
        assertEquals(HttpStatus.CONFLICT.value(), refused.getStatusCode().value());
        assertTrue(String.valueOf(refused.getReason()).contains("toutes les séances"),
                "un débit sans dates retenues ni expert disponible est refusé avant paiement");

        PrepReservation after = reservations.findById((Long) reserved.get("id")).orElseThrow();
        assertEquals("UNPAID", after.getPaymentStatus(), "aucun montant n'a été engagé");
        assertNull(after.getTrainer());
        assertTrue(invoicesOf(candidate).isEmpty(), "aucune facture sans paiement");
    }

    /* --------------------------------------------------------- idempotence et échec */

    @Test
    void cleIdempotenceRefuseePourUnAutreCandidat() {
        PrepPack p = pack("ENTRETIEN", "Entretiens clé Wave5", 400);
        Trainer expert = approvedExpert("Clé Wave5", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(expert.getId(), p.getId()));
        User first = user(Role.CANDIDAT, "Candidat Un Wave5");
        User second = user(Role.CANDIDAT, "Candidat Deux Wave5");
        long firstRes = (Long) prep.reserve(first, p.getId(), null, null).get("id");
        long secondRes = (Long) prep.reserve(second, p.getId(), null, null).get("id");
        ExpertSlot firstSlot = slot(expert.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(first, firstRes, firstSlot, expert.getId());
        String key = "wave5-globale-" + System.nanoTime();

        prep.pay(first, firstRes, "SUCCESS", key, charter());
        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> prep.pay(second, secondRes, "SUCCESS", key, charter()));
        assertEquals(HttpStatus.CONFLICT.value(), refused.getStatusCode().value());
        assertEquals("UNPAID", reservations.findById(secondRes).orElseThrow().getPaymentStatus());
    }

    @Test
    void paiementRefusePuisPaiementReussiUneSeuleFacture() {
        PrepPack p = pack("ENTRETIEN", "Entretiens reprise Wave5", 350);
        Trainer expert = approvedExpert("Reprise Wave5", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(expert.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Reprise Wave5");
        long id = (Long) prep.reserve(candidate, p.getId(), null, null).get("id");

        Map<String, Object> failed = prep.pay(candidate, id, "FAILURE", "wave5-fail-" + System.nanoTime(), Map.of());
        assertEquals("FAILED", failed.get("paymentStatus"));
        assertNull(failed.get("trainerId"), "un paiement refusé n'attribue personne");
        assertTrue(invoicesOf(candidate).isEmpty(), "aucune facture pour un paiement refusé");

        // Après l'échec, le créneau doit être retenu à nouveau avant de pouvoir débiter.
        ExpertSlot first = slot(expert.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(candidate, id, first, expert.getId());
        Map<String, Object> paid = prep.pay(candidate, id, "SUCCESS", "wave5-retry-" + System.nanoTime(), charter());
        assertEquals("PAID", paid.get("paymentStatus"));
        assertEquals(expert.getId(), paid.get("trainerId"));
        assertEquals(1, invoicesOf(candidate).size(), "une seule facture après débit");
    }

    @Test
    void annulationAvantPaiementPuisAnnulationRefuseeApresDebit() {
        PrepPack p = pack("ENTRETIEN", "Entretiens annulation Wave5", 300);
        Trainer expert = approvedExpert("Annulation Wave5", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(expert.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Annulation Wave5");
        long unpaid = (Long) prep.reserve(candidate, p.getId(), null, null).get("id");

        Map<String, Object> cancelledUnpaid = prep.cancel(candidate, unpaid);
        assertEquals("CANCELLED", cancelledUnpaid.get("status"));

        ResponseStatusException payCancelled = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, unpaid, "SUCCESS", "wave5-annul-" + System.nanoTime(), Map.of()));
        assertEquals(HttpStatus.CONFLICT.value(), payCancelled.getStatusCode().value());

        long paidId = (Long) prep.reserve(candidate, p.getId(), null, null).get("id");
        ExpertSlot first = slot(expert.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(candidate, paidId, first, expert.getId());
        prep.pay(candidate, paidId, "SUCCESS", "wave5-paye-" + System.nanoTime(), charter());
        ResponseStatusException cancelPaid = assertThrows(ResponseStatusException.class,
                () -> prep.cancel(candidate, paidId));
        assertEquals(HttpStatus.CONFLICT.value(), cancelPaid.getStatusCode().value());
        assertTrue(String.valueOf(cancelPaid.getReason()).contains("déjà été débité"),
                "un montant débité passe par le support, pas par une annulation en ligne");
        assertEquals(1, invoicesOf(candidate).size());
    }

    @Test
    void secondAchatDuMemePackRefuseTantQuIlEstEnCours() {
        PrepPack p = pack("ENTRETIEN", "Entretiens doublon Wave5", 260);
        Trainer expert = approvedExpert("Doublon Wave5", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(expert.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Doublon Wave5");
        long first = (Long) prep.reserve(candidate, p.getId(), null, null).get("id");
        ExpertSlot firstSlot = slot(expert.getId(), Instant.now().plus(Duration.ofHours(30)));
        scheduleOne(candidate, first, firstSlot, expert.getId());
        prep.pay(candidate, first, "SUCCESS", "wave5-doublon-" + System.nanoTime(), charter());

        ResponseStatusException twice = assertThrows(ResponseStatusException.class,
                () -> prep.reserve(candidate, p.getId(), null, null));
        assertEquals(HttpStatus.CONFLICT.value(), twice.getStatusCode().value());
        assertEquals(1, reservations.findByCandidateIdOrderByCreatedAtDesc(candidate.getId()).size(),
                "un pack réglé et en cours ne s'achète pas une seconde fois");

        PrepReservation done = reservations.findById(first).orElseThrow();
        done.setStatus("COMPLETED");
        reservations.save(done);
        long renewed = (Long) prep.reserve(candidate, p.getId(), null, null).get("id");
        assertTrue(renewed != first, "un pack terminé peut être racheté");
    }

    /* --------------------------------------------------------- date certaine : créneau retenu avant paiement */

    private Trainer publishedExpert(String name) {
        Trainer t = approvedExpert(name, "ENTRETIEN", "ENTRETIEN");
        t.setPublished(true);
        return trainers.save(t);
    }

    @Test
    void creneauRetenuAvantPaiementBloqueLesAutresEtDevientSeance1AuPaiement() {
        PrepPack p = pack("ENTRETIEN", "Entretiens créneau tenu Wave5", 320);
        Trainer alpha = publishedExpert("Créneau Wave5");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Créneau Wave5");
        User other = user(Role.CANDIDAT, "Autre Créneau Wave5");
        ExpertSlot first = slot(alpha.getId(), Instant.now().plus(Duration.ofHours(30)));
        slot(alpha.getId(), Instant.now().plus(Duration.ofHours(54)));

        List<Map<String, Object>> offered = prep.firstSlots(candidate, p.getId(), alpha.getId());
        assertTrue(offered.size() >= 2, "les créneaux libres de l'expert sont proposés avant paiement");
        assertTrue(offered.stream().anyMatch(m -> first.getId().equals(m.get("slotId"))),
                "le créneau libre de l'expert est proposé");
        int offeredSize = offered.size();

        long id = (Long) prep.reserve(candidate, p.getId(), null, alpha.getId()).get("id");
        Map<String, Object> held = scheduleOne(candidate, id, first, null);
        Map<String, Object> fs = firstSlot(held);
        assertEquals("HELD", fs.get("state"));
        assertNotNull(fs.get("holdsUntil"), "le créneau n'est retenu que quelques minutes avant paiement");

        List<Map<String, Object>> otherView = prep.firstSlots(other, p.getId(), alpha.getId());
        assertEquals(offeredSize - 1, otherView.size(), "un créneau retenu disparaît des propositions des autres candidats");
        assertTrue(otherView.stream().noneMatch(m -> first.getId().equals(m.get("slotId"))));

        Map<String, Object> paid = prep.pay(candidate, id, "SUCCESS", "hold-" + System.nanoTime(), charter());
        assertEquals("PAID", paid.get("paymentStatus"), "le paiement débite immédiatement");
        assertEquals("SCHEDULED", paid.get("status"), "la séance 1 est fixée au paiement");
        assertNotNull(paid.get("scheduledAt"), "le créneau retenu devient la 1re séance");
        assertEquals(first.getStartsAt(), paid.get("scheduledAt"));
        assertEquals(first.getStartsAt(), sessionList(paid).get(0).get("startsAt"));
        assertEquals("BOOKED", firstSlot(paid).get("state"), "le créneau tenu devient ferme");
        assertNull(firstSlot(paid).get("holdsUntil"), "le créneau ferme n'expire plus");
        assertEquals(Boolean.TRUE, paid.get("dateCertaine"));
    }

    @Test
    void creneauRetenuExpireNePeutPlusEtrePaye() {
        PrepPack p = pack("ENTRETIEN", "Entretiens expiration Wave5", 320);
        Trainer alpha = publishedExpert("Expiration Wave5");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Expiration Wave5");
        ExpertSlot first = slot(alpha.getId(), Instant.now().plus(Duration.ofHours(30)));
        long id = (Long) prep.reserve(candidate, p.getId(), null, alpha.getId()).get("id");
        scheduleOne(candidate, id, first, null);

        ExpertSlot stored = expertSlots.findById(first.getId()).orElseThrow();
        stored.setHeldUntil(Instant.now().minus(Duration.ofMinutes(1)));
        expertSlots.saveAndFlush(stored);

        ResponseStatusException expired = assertThrows(ResponseStatusException.class,
                () -> prep.pay(candidate, id, "SUCCESS", "expire-" + System.nanoTime(), charter()));
        assertEquals(HttpStatus.CONFLICT.value(), expired.getStatusCode().value());
        assertTrue(String.valueOf(expired.getReason()).contains("10 minutes"),
                "le candidat doit choisir un nouveau créneau après expiration");
    }

    @Test
    void balayageLibereLeCreneauRetenuExpireEtPrevientLeCandidat() {
        PrepPack p = pack("ENTRETIEN", "Entretiens balayage Wave5", 320);
        Trainer alpha = publishedExpert("Balayage Wave5");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Balayage Wave5");
        ExpertSlot first = slot(alpha.getId(), Instant.now().plus(Duration.ofHours(30)));
        long id = (Long) prep.reserve(candidate, p.getId(), null, alpha.getId()).get("id");
        scheduleOne(candidate, id, first, null);

        ExpertSlot stored = expertSlots.findById(first.getId()).orElseThrow();
        stored.setHeldUntil(Instant.now().minus(Duration.ofMinutes(1)));
        expertSlots.saveAndFlush(stored);

        assertTrue(prep.releaseExpiredHolds() >= 1);
        em.flush();
        em.clear();

        ExpertSlot after = expertSlots.findById(first.getId()).orElseThrow();
        assertNull(after.getReservationId(), "le créneau redevient libre");
        assertNull(after.getHeldUntil());
        assertTrue(notifications.findByUserIdOrderByCreatedAtDescIdDesc(candidate.getId()).stream()
                        .anyMatch(n -> "Créneau libéré".equals(n.getTitle())),
                "le candidat est prévenu que son créneau a expiré");
        assertTrue(prep.firstSlots(candidate, p.getId(), alpha.getId()).stream()
                        .anyMatch(m -> first.getId().equals(m.get("slotId"))),
                "le créneau réapparaît dans les propositions");
    }

    /* --------------------------------------------------------- rattrapage de l'ancien flux */

    @Test
    void autorisationAncienneEstDebiteeEtConfirmeeAuDemarrage() {
        PrepPack p = pack("ENTRETIEN", "Entretiens héritage Wave5", 360);
        Trainer alpha = approvedExpert("Héritage Wave5", "ENTRETIEN", "ENTRETIEN");
        trainerPacks.save(new TrainerPack(alpha.getId(), p.getId()));
        User candidate = user(Role.CANDIDAT, "Candidat Héritage Wave5");
        ExpertSlot first = slot(alpha.getId(), Instant.now().plus(Duration.ofHours(40)));
        long id = (Long) prep.reserve(candidate, p.getId(), null, alpha.getId()).get("id");
        scheduleOne(candidate, id, first, null);

        // État laissé par l'ancien flux : montant autorisé, expert attribué, rien de débité.
        PrepReservation legacy = reservations.findById(id).orElseThrow();
        legacy.setPaymentStatus("AUTHORIZED");
        legacy.setPaymentRef("AUTH-LEGACY" + id);
        legacy.setAuthorizedAt(Instant.now().minus(Duration.ofHours(10)));
        legacy.setStatus("CONFIRMED");
        reservations.saveAndFlush(legacy);

        assertTrue(prep.confirmLegacyAuthorizations() >= 1);

        PrepReservation after = reservations.findById(id).orElseThrow();
        assertEquals("PAID", after.getPaymentStatus(), "l'ancienne autorisation est débitée");
        assertNotNull(after.getCapturedAt());
        assertTrue(after.getPaymentRef().startsWith("CAP-"));
        assertEquals("SCHEDULED", after.getStatus(), "le créneau tenu devient la séance 1");
        assertEquals(1, invoicesOf(candidate).size(), "la facture est émise");

        prep.confirmLegacyAuthorizations();
        assertEquals(1, invoicesOf(candidate).size(), "le rattrapage est idempotent : aucune seconde facture");
    }
}
