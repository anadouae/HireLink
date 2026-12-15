package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.config.PlanTestAccountsSeeder;
import ma.ensat.hirelink.model.ExpertSlot;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.Trainer;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.model.VerificationCase;
import ma.ensat.hirelink.model.VerificationEvidence;
import ma.ensat.hirelink.model.VerificationSpecialty;
import ma.ensat.hirelink.repository.ExpertSlotRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.TrainerRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.repository.VerificationCaseRepository;
import ma.ensat.hirelink.repository.VerificationEvidenceRepository;
import ma.ensat.hirelink.repository.VerificationSpecialtyRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.ExpertProofService;
import ma.ensat.hirelink.service.ExpertService;
import ma.ensat.hirelink.service.OrganizationService;
import ma.ensat.hirelink.service.SessionService;
import ma.ensat.hirelink.service.VerificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comptes de test des formules (idempotents), parcours réel d'un expert (inscription, dossier de justificatifs,
 * vérification par l'administration avec checklist) et écran d'administration « Abonnés Pro ».
 * Aucun expert de démonstration : le profil est créé puis vérifié par les mêmes services que l'application.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PlanTestAccountsAndAdminIntegrationTest {

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired OrganizationService organizationService;
    @Autowired TrainerRepository trainers;
    @Autowired ma.ensat.hirelink.repository.PrepPackRepository packs;
    @Autowired ExpertSlotRepository expertSlots;
    @Autowired ExpertService expertService;
    @Autowired ExpertProofService proofService;
    @Autowired PasswordEncoder encoder;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired VerificationService verification;
    @Autowired VerificationCaseRepository cases;
    @Autowired VerificationEvidenceRepository evidence;
    @Autowired VerificationSpecialtyRepository specialties;

    private static final byte[] PNG = {
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @Test
    void comptesDeTestEtSuiviAdminDesAbonnesPro() {
        User admin = users.findByRole(Role.ADMINISTRATEUR).stream().findFirst().orElseGet(() -> {
            User a = new User();
            a.setEmail("admin-" + System.nanoTime() + "@test.hirelink.local");
            a.setFullName("Admin Formules");
            a.setRole(Role.ADMINISTRATEUR);
            a.setEmailVerified(true);
            a.setProfileComplete(true);
            a.setActive(true);
            a.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
            return users.save(a);
        });
        for (String[] p : new String[][]{{"CV", "CV optimisé ATS", "250"}, {"ENTRETIEN", "Préparation aux entretiens", "350"}, {"COMPLET", "Accompagnement premier emploi", "900"}}) {
            if (packs.findByCodeIgnoreCase(p[0]).isPresent()) continue;
            ma.ensat.hirelink.model.PrepPack pk = new ma.ensat.hirelink.model.PrepPack();
            pk.setCode(p[0]);
            pk.setLabel(p[1]);
            pk.setPriceTtcMad(Integer.parseInt(p[2]));
            pk.setActive(true);
            packs.save(pk);
        }
        PlanTestAccountsSeeder seeder = new PlanTestAccountsSeeder(true, users, organizations, organizationService, verification, encoder);
        seeder.seed();
        seeder.seed(); // idempotent

        User proCand = users.findByEmailIgnoreCase(PlanTestAccountsSeeder.PRO_CANDIDATE).orElseThrow();
        assertEquals(PlanTier.PERFORMANCE, proCand.getPlanTier());
        assertTrue(proCand.getSubscriptionEndsAt().isAfter(Instant.now()));
        assertTrue(encoder.matches(PlanTestAccountsSeeder.PASSWORD, proCand.getPasswordHash()));
        assertEquals(PlanTier.GRATUIT, users.findByEmailIgnoreCase(PlanTestAccountsSeeder.FREE_CANDIDATE).orElseThrow().getPlanTier());

        User proRec = users.findByEmailIgnoreCase(PlanTestAccountsSeeder.PRO_RECRUITER).orElseThrow();
        Organization proOrg = organizations.findById(proRec.getAssignedOrgId()).orElseThrow();
        assertEquals(PlanTier.PROFESSIONNEL, proOrg.getPlanTier());
        assertTrue(verification.canPublishOffers(proRec, proOrg), "un compte de démonstration amorcé doit pouvoir publier");
        User freeRec = users.findByEmailIgnoreCase(PlanTestAccountsSeeder.FREE_RECRUITER).orElseThrow();
        assertEquals(PlanTier.ESSENTIEL, organizations.findById(freeRec.getAssignedOrgId()).orElseThrow().getPlanTier());

        // inscription réelle d'un expert (profil non publié, en attente de vérification)
        User expert = new User();
        expert.setEmail("expert-" + System.nanoTime() + "@test.hirelink.local");
        expert.setFullName("Nadia Berrada");
        expert.setRole(Role.FORMATEUR);
        expert.setEmailVerified(true);
        expert.setProfileComplete(true);
        expert.setActive(true);
        expert.setPasswordHash("$2a$10$integrationtestnopasswordhashunused000000000000000000");
        expert = users.save(expert);
        Trainer trainer = expertService.registerSelf(expert, List.of("ENTRETIEN"), List.of("VISIO"),
                "Coach carrière avec douze ans d'expérience en recrutement et préparation aux entretiens techniques.", null);
        assertEquals("PENDING", trainer.getVerificationStatus());
        assertFalse(trainer.isPublished());
        assertNotNull(trainer.getId());

        // dossier de justificatifs : identité + diplôme, puis référence ajoutée plus tard
        proofService.add(expert, "IDENTITY", "Carte d'identité nationale", null,
                new MockMultipartFile("file", "identite.png", "image/png", PNG));
        proofService.add(expert, "DIPLOMA", "Master GRH, Université Hassan II, 2015", null,
                new MockMultipartFile("file", "diplome.png", "image/png", PNG));

        HttpHeaders hcand = new HttpHeaders();
        hcand.setBearerAuth(jwt.generate(proCand, sessions.create(proCand, new ClientInfo("127.0.0.1", "itest")).session().getId().toString()));
        hcand.setContentType(MediaType.APPLICATION_JSON);

        // expert en attente : invisible dans la liste, fiche 404, réservation refusée
        ResponseEntity<List> list = http.exchange("/api/v1/prep/experts?pack=ENTRETIEN", HttpMethod.GET, new HttpEntity<>(hcand), List.class);
        assertEquals(HttpStatus.OK, list.getStatusCode());
        List<Map<String, Object>> shown = (List<Map<String, Object>>) list.getBody();
        assertTrue(shown.stream().noneMatch(m -> "Nadia Berrada".equals(m.get("fullName"))), "expert en attente invisible");
        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/prep/experts/" + trainer.getId(), HttpMethod.GET, new HttpEntity<>(hcand), Map.class).getStatusCode());
        Long packId = packs.findByCodeIgnoreCase("ENTRETIEN").orElseThrow().getId();
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                new HttpEntity<>(Map.of("packId", packId, "trainerId", trainer.getId()), hcand), Map.class).getStatusCode());

        // administration : justificatifs visibles en lecture, refus sans motif rejeté
        HttpHeaders ha = new HttpHeaders();
        ha.setBearerAuth(jwt.generate(admin, sessions.create(admin, new ClientInfo("127.0.0.1", "itest")).session().getId().toString()));
        ha.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<List> pr = http.exchange("/api/v1/admin/prep/trainers/" + trainer.getId() + "/proofs", HttpMethod.GET, new HttpEntity<>(ha), List.class);
        assertEquals(HttpStatus.OK, pr.getStatusCode());
        assertEquals(2, pr.getBody().size());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainer.getId() + "/verify", HttpMethod.POST,
                new HttpEntity<>(Map.of("approve", false, "note", ""), ha), Map.class).getStatusCode());

        // validation refusée tant que le dossier est incomplet (pas de référence ni portfolio)
        Map<String, Object> checks = Map.of("identity", true, "qualification", true, "experience", true);
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainer.getId() + "/verify", HttpMethod.POST,
                new HttpEntity<>(Map.of("approve", true, "note", "Diplôme vérifié", "checks", checks), ha), Map.class).getStatusCode());

        proofService.add(expert, "REFERENCE", "Lettre de recommandation — Directrice RH, 2024", null,
                new MockMultipartFile("file", "reference.png", "image/png", PNG));

        // validation refusée si la checklist n'est pas cochée
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainer.getId() + "/verify", HttpMethod.POST,
                new HttpEntity<>(Map.of("approve", true, "note", "Dossier complet"), ha), Map.class).getStatusCode());

        // validation par le centre de vérification : preuves validées, spécialité approuvée, checklist complète.

        verification.ensureCase(expert);
        verification.requestSpecialty(expert, "ENTRETIEN", null);
        verification.addEvidence(expert, "IDENTITY", "CIN", "Carte d'identité nationale", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("cin-" + trainer.getId()));
        verification.addEvidence(expert, "DIPLOMA", "Diplôme", "Master GRH, Université Hassan II, 2015", "CASE", null,
                null, ma.ensat.hirelink.support.TestDocuments.evidence("diplome-" + trainer.getId()));
        verification.submit(expert);
        VerificationCase dossier = cases.findByUserIdAndCaseType(expert.getId(), "EXPERT").orElseThrow();
        int archived = 0;
        for (VerificationEvidence e : evidence.findByCaseIdOrderByCreatedAtAsc(dossier.getId())) {
            // Redéposer la même pièce archive la version importée de l'ancien espace : l'équipe décide sur
            // la version en cours, l'autre reste lisible dans l'historique.
            if ("REMPLACE".equals(e.getStatus())) { archived++; continue; }
            verification.decideEvidence(admin, e.getId(), "VALIDATE", null);
        }
        assertEquals(2, archived, "l'identité et le diplôme redéposés remplacent les versions importées");
        VerificationSpecialty interviewSpecialty = specialties
                .findByTrainerIdAndSpecialtyCode(trainer.getId(), "ENTRETIEN").orElseThrow();
        verification.decideSpecialty(admin, interviewSpecialty.getId(), "APPROVE", null);
        verification.decideCase(admin, dossier.getId(), "APPROVE", "Dossier complet", checks);
        Trainer verified = trainers.findById(trainer.getId()).orElseThrow();
        verified.setCommitmentAccepted(true);
        verified.setCommitmentAcceptedAt(Instant.now());
        trainers.save(verified);
        verified = trainers.findById(trainer.getId()).orElseThrow();
        assertEquals("APPROVED", verified.getVerificationStatus());
        assertTrue(verified.isChecklistComplete());
        assertNotNull(verified.getVerifyChecklistAt());
        assertTrue(verified.isPublished());

        // l'expert validé apparaît, sans avis : stars null, isNew vrai, 0 avis
        List<Map<String, Object>> after = (List<Map<String, Object>>) http.exchange("/api/v1/prep/experts?pack=ENTRETIEN", HttpMethod.GET,
                new HttpEntity<>(hcand), List.class).getBody();
        Map<String, Object> card = after.stream().filter(m -> "Nadia Berrada".equals(m.get("fullName"))).findFirst().orElseThrow();
        assertNull(card.get("stars"));
        assertEquals(Boolean.TRUE, card.get("isNew"));
        assertEquals(0, ((Number) card.get("ratingCount")).intValue());
        ResponseEntity<List> byStars = http.exchange("/api/v1/prep/experts?pack=ENTRETIEN&sort=stars", HttpMethod.GET, new HttpEntity<>(hcand), List.class);
        List<Map<String, Object>> sorted = (List<Map<String, Object>>) byStars.getBody();
        for (int i = 1; i < sorted.size(); i++) {
            double before = sorted.get(i - 1).get("stars") == null ? -1.0 : ((Number) sorted.get(i - 1).get("stars")).doubleValue();
            double now = sorted.get(i).get("stars") == null ? -1.0 : ((Number) sorted.get(i).get("stars")).doubleValue();
            assertTrue(before >= now);
        }

        // réservation avec l'expert choisi, créneau retenu puis paiement accepté (aucune mention de simulation)
        ResponseEntity<Map> booked = http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                new HttpEntity<>(Map.of("packId", packId, "trainerId", trainer.getId()), hcand), Map.class);
        assertEquals(HttpStatus.OK, booked.getStatusCode());
        for (int dow = 1; dow <= 5; dow++) {
            jdbc.update("INSERT INTO expert_weekly_hours (trainer_id, day_of_week, start_minute, end_minute, slot_minutes) VALUES (?, ?, ?, ?, 60)",
                    trainer.getId(), dow, 9 * 60, 11 * 60);
        }
        ExpertSlot firstSlot = new ExpertSlot();
        firstSlot.setTrainerId(trainer.getId());
        firstSlot.setStartsAt(Instant.now().plus(java.time.Duration.ofHours(48)));
        firstSlot.setEndsAt(Instant.now().plus(java.time.Duration.ofHours(49)));
        firstSlot = expertSlots.saveAndFlush(firstSlot);
        ResponseEntity<Map> held = http.exchange("/api/v1/prep/reservations/" + booked.getBody().get("id") + "/schedule",
                HttpMethod.POST, new HttpEntity<>(Map.of("sessions", List.of(Map.of("sessionNo", 1, "slotId", firstSlot.getId()))), hcand), Map.class);
        assertEquals(HttpStatus.OK, held.getStatusCode(), () -> String.valueOf(held.getBody()));
        ResponseEntity<Map> paid = http.exchange("/api/v1/prep/reservations/" + booked.getBody().get("id") + "/pay", HttpMethod.POST,
                new HttpEntity<>(Map.of("scenario", "SUCCESS", "idempotencyKey", java.util.UUID.randomUUID().toString(), "charterAccepted", true), hcand), Map.class);
        assertEquals(HttpStatus.OK, paid.getStatusCode());
        assertEquals("PAID", paid.getBody().get("paymentStatus"), "le paiement débite immédiatement le montant");
        assertNotNull(paid.getBody().get("capturedAt"));
        assertFalse(String.valueOf(paid.getBody()).toLowerCase().contains("simul"));

        // comptes de démonstration : liste vide, jamais d'identifiants exposés
        ResponseEntity<List> demo = http.exchange("/api/v1/prep/demo-accounts", HttpMethod.GET, new HttpEntity<>(hcand), List.class);
        assertEquals(HttpStatus.OK, demo.getStatusCode());
        assertTrue(demo.getBody().isEmpty());

        // justificatifs inaccessibles à un candidat
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/admin/prep/trainers/" + trainer.getId() + "/proofs", HttpMethod.GET,
                new HttpEntity<>(hcand), String.class).getStatusCode());

        // suivi d'administration des abonnés Pro
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(jwt.generate(admin, sessions.create(admin, new ClientInfo("127.0.0.1", "itest")).session().getId().toString()));
        ResponseEntity<Map> r = http.exchange("/api/v1/admin/pro-usage", HttpMethod.GET, new HttpEntity<>(h), Map.class);
        assertEquals(HttpStatus.OK, r.getStatusCode());
        List<Map<String, Object>> orgs = (List<Map<String, Object>>) r.getBody().get("organizations");
        assertTrue(orgs.stream().anyMatch(o -> proOrg.getId().equals(((Number) o.get("id")).longValue())
                && ((Number) o.get("monthlyAllowance")).intValue() == 2000));
        List<Map<String, Object>> cands = (List<Map<String, Object>>) r.getBody().get("candidates");
        assertTrue(cands.stream().anyMatch(c -> PlanTestAccountsSeeder.PRO_CANDIDATE.equals(c.get("email"))
                && !String.valueOf(c.get("renewsAt")).isBlank()));

        HttpHeaders hc = new HttpHeaders();
        hc.setBearerAuth(jwt.generate(proCand, sessions.create(proCand, new ClientInfo("127.0.0.1", "itest")).session().getId().toString()));
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/admin/pro-usage", HttpMethod.GET, new HttpEntity<>(hc), Map.class).getStatusCode());
    }
}
