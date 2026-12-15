package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.AuthThrottle;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.service.FileSignature;
import ma.ensat.hirelink.service.LegalConsentService;
import ma.ensat.hirelink.service.SessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Experts partenaires de bout en bout : inscription directe à vérifier, ancienne candidature avec justificatif,
 * validation, lien d'accès à usage unique, profil publié, packs limités aux domaines, planning croisé,
 * séance terminée, gain 85 / 15 et avis du candidat. Schéma temporaire (create-drop).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExpertPartnersIntegrationTest {

    private static final String[] TABLES = {
            "verification_decisions", "verification_evidence", "verification_specialties", "verification_cases",
            "payment_transactions", "billing_invoices", "plan_pack_credits", "expert_ratings", "expert_skills", "expert_weekly_hours", "expert_blocked_days", "prep_messages", "prep_availabilities", "expert_slots", "prep_sessions", "prep_refunds", "prep_earnings", "prep_waitlist", "expert_access_tokens",
            "expert_proofs", "trainer_packs", "expert_applications", "prep_reservations", "prep_packs", "notifications",
            "trainers", "legal_acceptances", "application_status_history", "applications", "scorecard_entries", "scorecard_criteria",
            "offer_application_questions", "job_offer_tags", "offer_pipeline_stages", "job_offers", "memberships",
            "organization_departments", "organization_invitations", "organization_events", "organization_notes", "organizations",
            "candidate_cvs", "profile_versions", "user_sessions", "users"};

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuthThrottle throttle;
    @Autowired CvStorage storage;
    @Autowired LegalConsentService legal;

    User admin;
    User candidate;
    User other;
    String adminTok;
    String candTok;
    String otherTok;

    private void wipe(String table) {
        try { jdbc.update("DELETE FROM " + table); }
        catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente */ }
    }

    private void cleanAll() {
        try {
            jdbc.queryForList("SELECT proof_storage FROM expert_applications", String.class).forEach(storage::delete);
            jdbc.queryForList("SELECT photo_storage FROM trainers WHERE photo_storage IS NOT NULL", String.class).forEach(storage::delete);
        } catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* schéma vide */ }
        for (String t : TABLES) wipe(t);
    }

    @BeforeEach
    void setUp() {
        cleanAll();
        for (String ip : List.of("127.0.0.1", "0:0:0:0:0:0:0:1")) {
            throttle.reset("expert-link:ip:" + ip);
        }
        admin = save(Role.ADMINISTRATEUR, "Admin Experts");
        candidate = save(Role.CANDIDAT, "Candidate Experts");
        other = save(Role.CANDIDAT, "Other Experts");
        adminTok = token(admin);
        candTok = token(candidate);
        otherTok = token(other);
        jdbc.update("INSERT INTO prep_packs (code, label, description, content_summary, price_ttc_mad, currency, active, sort_order, created_at, updated_at) "
                + "VALUES ('CV','CV test','d','s',299,'MAD',1,10,NOW(6),NOW(6)), ('ENTRETIEN','Entretiens test','d','s',249,'MAD',1,20,NOW(6),NOW(6)), "
                + "('COMPLET','Premier emploi test','d','s',549,'MAD',1,30,NOW(6),NOW(6))");
    }

    @AfterEach
    void tearDown() {
        cleanAll();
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
        if (tok != null) h.setBearerAuth(tok);
        h.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, h);
    }

    private HttpEntity<Void> auth(String tok) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(tok);
        return new HttpEntity<>(h);
    }

    /**
     * Justificatif déposé par l'expert : un document PDF dès que le type n'est pas donné par lien.
     * Le serveur exige un fichier pour IDENTITY, DIPLOMA et les autres preuves documentaires.
     */
    private ResponseEntity<Map> uploadEvidence(String tok, String kind, String label, String scope, String url,
                                               String specialtyCode) {
        org.springframework.util.LinkedMultiValueMap<String, Object> form = new org.springframework.util.LinkedMultiValueMap<>();
        form.add("kind", kind);
        form.add("label", label);
        form.add("scope", scope);
        if (specialtyCode != null) form.add("specialtyCode", specialtyCode);
        if (url != null) {
            form.add("url", url);
        } else {
            form.add("file", new org.springframework.core.io.ByteArrayResource(pdf()) {
                @Override
                public String getFilename() {
                    return label + ".pdf";
                }
            });
        }
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(tok);
        h.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.exchange("/api/v1/verification/me/evidence", HttpMethod.POST, new HttpEntity<>(form, h), Map.class);
    }

    private long packId(String code) {
        return jdbc.queryForObject("SELECT id FROM prep_packs WHERE code = ?", Long.class, code);
    }

    /** Candidature reçue par l'ancien formulaire public (données déjà en base). */
    private void seedApplication(String email, List<String> domains) throws java.io.IOException {
        String stored = storage.saveDocument("experts", pdf(), java.util.Set.of(FileSignature.PDF), 5_000_000, "Justificatif");
        jdbc.update("INSERT INTO expert_applications (full_name, email, phone, domains, delivery_methods, bio, profile_url, "
                + "proof_storage, proof_name, proof_size, consent_at, status, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(6), 'PENDING', NOW(6), NOW(6))",
                "Nadia Experte", email, "+212 600 000 000", String.join(",", domains), "VISIO,EMAIL",
                "Recruteuse pendant dix ans, j'aide les jeunes diplômés à préparer leurs entretiens.",
                "https://exemple.ma/nadia", stored, "attestation.pdf", pdf().length);
    }

    private static byte[] pdf() {
        return "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    @SuppressWarnings("unchecked")
    void inscriptionDirecteExpertVerifieeParLEquipe() {
        User expert = save(Role.FORMATEUR, "Samir Expert");
        expert.setProfileComplete(false);
        users.save(expert);
        String tok = token(expert);
        Map<String, Object> versions = legal.publicVersions();
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("role", "FORMATEUR");
        body.put("firstName", "Samir");
        body.put("lastName", "Expert");
        body.put("phone", "+212 611 111 111");
        body.put("city", "Tétouan");
        body.put("password", "Atlas-Vert-Soleil-2026!");
        body.put("acceptTermsVersion", versions.get("termsVersion"));
        body.put("acceptPrivacyVersion", versions.get("privacyVersion"));
        body.put("expertBio", "Responsable RH depuis huit ans, je prépare les candidats aux entretiens techniques.");
        body.put("expertMethods", List.of("VISIO"));
        body.put("expertCommitment", true);
        // Pack inconnu : refus, rien n'est créé.
        body.put("expertDomains", List.of("DESIGN"));
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/auth/complete-profile", HttpMethod.POST,
                json(tok, body), Map.class).getStatusCode());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM trainers", Integer.class));

        body.put("expertDomains", List.of("ENTRETIEN"));
        ResponseEntity<Map> done = http.exchange("/api/v1/auth/complete-profile", HttpMethod.POST, json(tok, body), Map.class);
        assertEquals(HttpStatus.OK, done.getStatusCode(), () -> String.valueOf(done.getBody()));

        // En attente : profil non visible, pas d'attribution possible.
        ResponseEntity<Map> me = http.exchange("/api/v1/prep/trainer/me", HttpMethod.GET, auth(tok), Map.class);
        assertEquals("PENDING", me.getBody().get("verificationStatus"));
        assertEquals(1, ((List<?>) me.getBody().get("packs")).size());
        assertEquals(0, http.exchange("/api/v1/prep/experts", HttpMethod.GET, auth(candTok), List.class).getBody().size());
        Number trainerId = jdbc.queryForObject("SELECT id FROM trainers", Long.class);
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(candTok, Map.of("packId", packId("ENTRETIEN"), "trainerId", trainerId)), Map.class).getStatusCode(),
                "un expert non vérifié ne peut pas être choisi");

        // Vérification par l'équipe : administration seule, dossier de justificatifs et checklist des trois points.
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(tok, Map.of("approve", true)), Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Sans justificatif",
                        "checks", Map.of("identity", true, "qualification", true, "experience", true))), Map.class).getStatusCode(),
                "aucune validation sans dossier complet");
        // Dossier de justificatifs (l'upload multipart réel est couvert par le parcours navigateur).
        jdbc.update("INSERT INTO expert_proofs (trainer_id, kind, label, file_size, created_at) VALUES (?, 'IDENTITY', 'CIN', 0, NOW(6)), (?, 'DIPLOMA', 'Master RH', 0, NOW(6)), (?, 'REFERENCE', 'Attestation employeur', 0, NOW(6))",
                trainerId, trainerId, trainerId);
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Incomplet",
                        "checks", Map.of("identity", true))), Map.class).getStatusCode(),
                "les trois points de la checklist sont obligatoires");

        // Spécialité et preuves passent par le centre de vérification : la route historique ne peut plus
        // approuver un profil sans preuve validée ni spécialité approuvée.
        ResponseEntity<Map> specialty = http.exchange("/api/v1/verification/me/specialties", HttpMethod.POST,
                json(tok, Map.of("code", "ENTRETIEN")), Map.class);
        assertEquals(HttpStatus.OK, specialty.getStatusCode(), () -> String.valueOf(specialty.getBody()));
        Number specialtyId = (Number) specialty.getBody().get("id");
        ResponseEntity<Map> identity = uploadEvidence(tok, "IDENTITY", "CIN", "CASE", null, null);
        assertEquals(HttpStatus.OK, identity.getStatusCode(), () -> String.valueOf(identity.getBody()));
        Number identityId = (Number) identity.getBody().get("id");
        ResponseEntity<Map> diploma = uploadEvidence(tok, "DIPLOMA", "Master RH", "CASE", null, null);
        assertEquals(HttpStatus.OK, diploma.getStatusCode(), () -> String.valueOf(diploma.getBody()));
        Number diplomaId = (Number) diploma.getBody().get("id");
        // Un lien seul ne justifie pas une pièce d'identité : la route HTTP refuse le dépôt.
        assertEquals(HttpStatus.BAD_REQUEST, uploadEvidence(tok, "IDENTITY", "CIN en lien", "CASE",
                "https://exemple.ma/cin-2", null).getStatusCode(), "le document est obligatoire");

        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Preuves non validées",
                        "checks", Map.of("identity", true, "qualification", true, "experience", true))), Map.class).getStatusCode(),
                "aucune approbation avec des preuves seulement déposées");
        assertEquals("PENDING", jdbc.queryForObject("SELECT verification_status FROM trainers WHERE id = ?", String.class, trainerId));

        for (Number evId : List.of(identityId, diplomaId)) {
            assertEquals(HttpStatus.OK, http.exchange("/api/v1/admin/verification/evidence/" + evId + "/decision",
                    HttpMethod.POST, json(adminTok, Map.of("decision", "VALIDATE")), Map.class).getStatusCode());
        }
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Spécialité non approuvée",
                        "checks", Map.of("identity", true, "qualification", true, "experience", true))), Map.class).getStatusCode(),
                "aucune approbation sans spécialité approuvée");
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/admin/verification/specialties/" + specialtyId + "/decision",
                HttpMethod.POST, json(adminTok, Map.of("decision", "APPROVE")), Map.class).getStatusCode());

        ResponseEntity<Map> ok = http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Profil vérifié",
                        "checks", Map.of("identity", true, "qualification", true, "experience", true))), Map.class);
        assertEquals("APPROVED", ok.getBody().get("verificationStatus"));
        assertEquals(1, http.exchange("/api/v1/prep/experts", HttpMethod.GET, auth(candTok), List.class).getBody().size());
        ResponseEntity<Map> chosen = http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(candTok, Map.of("packId", packId("ENTRETIEN"), "trainerId", trainerId)), Map.class);
        assertEquals(HttpStatus.OK, chosen.getStatusCode(), () -> String.valueOf(chosen.getBody()));
        assertEquals(trainerId.longValue(), ((Number) chosen.getBody().get("trainerId")).longValue());
        assertEquals("Samir Expert", chosen.getBody().get("trainerName"));

        // Part de l'expert réglable par pack, bornée entre 0 et 100 %.
        long pack = packId("ENTRETIEN");
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/admin/prep/packs/" + pack, HttpMethod.PATCH,
                json(adminTok, Map.of("label", "Entretiens test", "expertSharePct", 120)), Map.class).getStatusCode());
        ResponseEntity<Map> share = http.exchange("/api/v1/admin/prep/packs/" + pack, HttpMethod.PATCH,
                json(adminTok, Map.of("label", "Entretiens test", "expertSharePct", 80)), Map.class);
        assertEquals(20, share.getBody().get("platformSharePct"));

        // Message de l'équipe à l'expert.
        ResponseEntity<Map> sent = http.exchange("/api/v1/admin/prep/notify", HttpMethod.POST,
                json(adminTok, Map.of("trainerId", trainerId, "title", "Bienvenue", "body", "Ajoutez vos créneaux.")), Map.class);
        assertEquals(1, sent.getBody().get("sent"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void parcoursCompletExpertCandidat() throws java.io.IOException {
        String email = "nadia-" + UUID.randomUUID() + "@exemple.ma";
        seedApplication(email, List.of("CV", "ENTRETIEN"));
        assertEquals(0, users.findByEmailIgnoreCase(email).map(u -> 1).orElse(0), "aucun compte avant validation");
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/admin/prep/expert-applications", HttpMethod.GET,
                auth(candTok), Map.class).getStatusCode());

        ResponseEntity<List> pending = http.exchange("/api/v1/admin/prep/expert-applications?status=PENDING",
                HttpMethod.GET, auth(adminTok), List.class);
        assertEquals(1, pending.getBody().size());
        Number appId = (Number) ((Map<String, Object>) pending.getBody().get(0)).get("id");
        ResponseEntity<byte[]> proof = http.exchange("/api/v1/admin/prep/expert-applications/" + appId + "/proof",
                HttpMethod.GET, auth(adminTok), byte[].class);
        assertEquals(HttpStatus.OK, proof.getStatusCode());
        assertTrue(MediaType.APPLICATION_PDF.isCompatibleWith(proof.getHeaders().getContentType()));

        // Validation : compte expert, profil publié, packs des domaines, lien d'accès.
        ResponseEntity<Map> approved = http.exchange("/api/v1/admin/prep/expert-applications/" + appId + "/approve",
                HttpMethod.POST, json(adminTok, Map.of("note", "Profil solide")), Map.class);
        assertEquals(HttpStatus.OK, approved.getStatusCode(), () -> String.valueOf(approved.getBody()));
        Number trainerId = (Number) approved.getBody().get("trainerId");
        // L'expert déclare 10 h ouvrées par semaine : il est réservable (minimum 6 h).
        for (int dow = 1; dow <= 5; dow++) {
            jdbc.update("INSERT INTO expert_weekly_hours (trainer_id, day_of_week, start_minute, end_minute, slot_minutes) VALUES (?, ?, ?, ?, 60)",
                    trainerId, dow, 9 * 60, 11 * 60);
        }
        String link = (String) ((Map<String, Object>) approved.getBody().get("invite")).get("link");
        String raw = link.substring(link.indexOf("#t=") + 3);
        String hash = jdbc.queryForObject("SELECT token_hash FROM expert_access_tokens", String.class);
        assertNotEquals(raw, hash, "le jeton n'est jamais stocké en clair");
        assertEquals(SessionService.sha256(raw), hash);
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/admin/prep/expert-applications/" + appId + "/approve",
                HttpMethod.POST, json(adminTok, Map.of()), Map.class).getStatusCode());

        // Lien sans mot de passe : ouvre une session une seule fois.
        ResponseEntity<Map> login = http.postForEntity("/api/v1/auth/expert-link", json(null, Map.of("token", raw)), Map.class);
        assertEquals(HttpStatus.OK, login.getStatusCode(), () -> String.valueOf(login.getBody()));
        assertEquals("FORMATEUR", login.getBody().get("role"));
        String expertTok = (String) login.getBody().get("accessToken");
        assertEquals(HttpStatus.BAD_REQUEST, http.postForEntity("/api/v1/auth/expert-link",
                json(null, Map.of("token", raw)), Map.class).getStatusCode());

        // Lien expiré : refusé.
        ResponseEntity<Map> reissued = http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/invite",
                HttpMethod.POST, json(adminTok, Map.of()), Map.class);
        String raw2 = ((String) reissued.getBody().get("link")).split("#t=")[1];
        jdbc.update("UPDATE expert_access_tokens SET expires_at = ? WHERE token_hash = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), SessionService.sha256(raw2));
        assertEquals(HttpStatus.BAD_REQUEST, http.postForEntity("/api/v1/auth/expert-link",
                json(null, Map.of("token", raw2)), Map.class).getStatusCode());

        // Profil expert : pas de champ prix, domaines imposés par la liste.
        ResponseEntity<Map> me = http.exchange("/api/v1/prep/trainer/me", HttpMethod.GET, auth(expertTok), Map.class);
        assertEquals(HttpStatus.OK, me.getStatusCode());
        assertEquals(2, ((List<?>) me.getBody().get("packs")).size());
        // La candidature portait un mode retiré : seul le mode encore proposé arrive dans le profil.
        assertEquals(List.of("VISIO"), me.getBody().get("deliveryCodes"),
                "« E-mail » n'est plus une façon d'accompagner");
        assertEquals(List.of("Visio"), me.getBody().get("deliveryMethods"));
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/prep/trainer/me", HttpMethod.GET, auth(candTok), Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH,
                json(expertTok, Map.of("domains", List.of("DESIGN"))), Map.class).getStatusCode());

        // Profil détaillé : secteurs de la liste de référence, compétences notées de 1 à 5, langues au niveau CECRL.
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH,
                json(expertTok, Map.of("mainSector", "ASTROLOGIE")), Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH,
                json(expertTok, Map.of("skills", List.of(Map.of("name", "Java", "category", "Technique", "level", 6)))), Map.class).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH,
                json(expertTok, Map.of("languages", List.of(Map.of("code", "fr", "level", "Z9")))), Map.class).getStatusCode());
        ResponseEntity<Map> rich = http.exchange("/api/v1/prep/trainer/me", HttpMethod.PATCH, json(expertTok, Map.of(
                "headline", "Responsable recrutement IT",
                "mainSector", "informatique",
                "secondarySectors", List.of("Services", "Informatique"),
                "yearsExperience", 8,
                "languages", List.of(Map.of("code", "fr", "level", "C2"), Map.of("code", "en", "level", "B2")),
                "certifications", "Certification agile\nCoaching professionnel",
                "skills", List.of(Map.of("name", "Java", "category", "Technique", "level", 4),
                        Map.of("name", "Entretien structuré", "category", "Méthodes", "level", 5)))), Map.class);
        assertEquals(HttpStatus.OK, rich.getStatusCode(), () -> String.valueOf(rich.getBody()));
        assertEquals("Informatique", rich.getBody().get("mainSector"), "valeur de référence du filtre Secteur des offres");
        assertEquals(List.of("Services"), rich.getBody().get("secondarySectors"), "le domaine principal n'est pas répété");
        assertEquals(2, ((List<?>) rich.getBody().get("skills")).size());
        assertEquals(2, ((List<?>) rich.getBody().get("certifications")).size());

        // Pack hors domaine : refusé par le serveur.
        ResponseEntity<Map> badPacks = http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/packs", HttpMethod.PUT,
                json(adminTok, Map.of("packIds", List.of(packId("COMPLET")))), Map.class);
        assertEquals(HttpStatus.BAD_REQUEST, badPacks.getStatusCode());

        // Candidature validée : le compte existe, mais le profil n'est pas publié tant que le centre de
        // vérification n'a pas validé les preuves et une spécialité.
        assertEquals(0, http.exchange("/api/v1/prep/experts", HttpMethod.GET, auth(candTok), List.class).getBody().size(),
                "un expert issu d'une candidature reste invisible avant la vérification");
        ResponseEntity<Map> idDoc = uploadEvidence(expertTok, "IDENTITY", "CIN Nadia", "CASE", null, null);
        assertEquals(HttpStatus.OK, idDoc.getStatusCode(), () -> String.valueOf(idDoc.getBody()));
        Number identityId = (Number) idDoc.getBody().get("id");
        // La spécialité ne s'approuve que sur une preuve qui l'étaye : ni la pièce d'identité, ni le
        // justificatif de candidature (OTHER) ne disent quoi que ce soit d'une compétence.
        ResponseEntity<Map> cert = uploadEvidence(expertTok, "CERTIFICATION", "Certification entretien",
                "SPECIALTY", null, "ENTRETIEN");
        assertEquals(HttpStatus.OK, cert.getStatusCode(), () -> String.valueOf(cert.getBody()));
        Number certId = (Number) cert.getBody().get("id");
        Number applicationProofId = jdbc.queryForObject(
                "SELECT e.id FROM verification_evidence e JOIN verification_cases c ON c.id = e.case_id "
                        + "WHERE c.trainer_id = ? AND e.kind = 'OTHER'", Long.class, trainerId);
        for (Number evId : List.of(identityId, certId, applicationProofId)) {
            assertEquals(HttpStatus.OK, http.exchange("/api/v1/admin/verification/evidence/" + evId + "/decision",
                    HttpMethod.POST, json(adminTok, Map.of("decision", "VALIDATE")), Map.class).getStatusCode());
        }
        Number entretienSpec = jdbc.queryForObject(
                "SELECT id FROM verification_specialties WHERE trainer_id = ? AND specialty_code = 'ENTRETIEN'", Long.class, trainerId);
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/admin/verification/specialties/" + entretienSpec + "/decision",
                HttpMethod.POST, json(adminTok, Map.of("decision", "APPROVE")), Map.class).getStatusCode());
        ResponseEntity<Map> dossier = http.exchange("/api/v1/admin/prep/trainers/" + trainerId + "/verify",
                HttpMethod.POST, json(adminTok, Map.of("approve", true, "note", "Dossier approuvé",
                        "checks", Map.of("identity", true, "qualification", true, "experience", true))), Map.class);
        assertEquals("APPROVED", dossier.getBody().get("verificationStatus"));

        // L'engagement expert conditionne la visibilité : validé mais sans engagement accepté, il reste invisible.
        assertEquals(0, http.exchange("/api/v1/prep/experts", HttpMethod.GET, auth(candTok), List.class).getBody().size(),
                "expert validé sans engagement accepté : invisible côté candidats");
        ResponseEntity<Map> commitment = http.exchange("/api/v1/prep/trainer/commitment", HttpMethod.POST, auth(expertTok), Map.class);
        assertEquals(HttpStatus.OK, commitment.getStatusCode(), () -> String.valueOf(commitment.getBody()));
        assertEquals(Boolean.TRUE, commitment.getBody().get("commitmentAccepted"));

        // Le candidat voit le profil publié.
        ResponseEntity<List> published = http.exchange("/api/v1/prep/experts", HttpMethod.GET, auth(candTok), List.class);
        assertEquals(1, published.getBody().size());
        Map<String, Object> pub = (Map<String, Object>) published.getBody().get(0);
        assertEquals("NE", pub.get("initials"));
        assertFalse(pub.containsKey("email"), "pas de coordonnées dans le profil public");
        assertEquals("Informatique", pub.get("mainSectorLabel"));
        assertNotNull(pub.get("matchScore"), "score de correspondance pour le candidat");
        assertEquals(Boolean.TRUE, pub.get("topPick"));
        assertEquals(1, http.exchange("/api/v1/prep/experts?domaine=informatique", HttpMethod.GET, auth(candTok), List.class).getBody().size());
        assertEquals(1, http.exchange("/api/v1/prep/experts?domaine=Services", HttpMethod.GET, auth(candTok), List.class).getBody().size());
        assertEquals(0, http.exchange("/api/v1/prep/experts?domaine=Finance", HttpMethod.GET, auth(candTok), List.class).getBody().size());
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/experts?domaine=XYZ", HttpMethod.GET, auth(candTok), Map.class).getStatusCode());
        ResponseEntity<Map> detail = http.exchange("/api/v1/prep/experts/" + trainerId, HttpMethod.GET, auth(candTok), Map.class);
        assertEquals(HttpStatus.OK, detail.getStatusCode());
        assertEquals("Responsable recrutement IT", detail.getBody().get("headline"));
        assertEquals(0, ((Map<String, Object>) detail.getBody().get("reviews")).get("count"));
        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/prep/experts/999999", HttpMethod.GET, auth(candTok), Map.class).getStatusCode());

        // Réservation du pack Entretiens : le candidat choisit l'expert nommé, qui accompagne le pack.
        long entretien = packId("ENTRETIEN");
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(otherTok, Map.of("packId", packId("COMPLET"), "trainerId", trainerId)), Map.class).getStatusCode(),
                "expert non habilité ni vérifié pour le pack Complet");
        ResponseEntity<Map> chosenRes = http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(candTok, Map.of("packId", entretien, "trainerId", trainerId)), Map.class);
        assertEquals(HttpStatus.OK, chosenRes.getStatusCode(), () -> String.valueOf(chosenRes.getBody()));
        assertEquals(trainerId.longValue(), ((Number) chosenRes.getBody().get("trainerId")).longValue());
        Number resId = (Number) chosenRes.getBody().get("id");

        // Tant que le candidat n'a pas payé, la demande n'existe pas encore pour l'expert.
        assertEquals(0, http.exchange("/api/v1/prep/trainer/reservations?packId=" + entretien,
                HttpMethod.GET, auth(expertTok), List.class).getBody().size(),
                "une demande non payée n'est pas encore confiée à l'expert");

        // Le paiement exige toutes les dates retenues et la case d'engagement cochée.
        Instant firstAt = Instant.now().plus(96, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS);
        jdbc.update("INSERT INTO expert_slots (trainer_id, starts_at, ends_at, source, created_at) VALUES (?, ?, ?, 'MANUAL', NOW(6))",
                trainerId, Timestamp.from(firstAt), Timestamp.from(firstAt.plusSeconds(3600)));
        ResponseEntity<Map> scheduledRes = http.exchange("/api/v1/prep/reservations/" + resId + "/schedule", HttpMethod.POST,
                json(candTok, Map.of("sessions", List.of(Map.of("sessionNo", 1, "startsAt", firstAt.toString())))), Map.class);
        assertEquals(HttpStatus.OK, scheduledRes.getStatusCode(), () -> String.valueOf(scheduledRes.getBody()));

        ResponseEntity<Map> paidRes = http.exchange("/api/v1/prep/reservations/" + resId + "/pay", HttpMethod.POST,
                json(candTok, Map.of("scenario", "SUCCESS", "idempotencyKey", "e-" + UUID.randomUUID(), "charterAccepted", true)), Map.class);
        assertEquals(HttpStatus.OK, paidRes.getStatusCode(), () -> String.valueOf(paidRes.getBody()));
        assertEquals("PAID", paidRes.getBody().get("paymentStatus"), "le paiement débite immédiatement");

        ResponseEntity<List> mine = http.exchange("/api/v1/prep/trainer/reservations?packId=" + entretien,
                HttpMethod.GET, auth(expertTok), List.class);
        assertEquals(1, mine.getBody().size());
        assertNotNull(((Map<String, Object>) mine.getBody().get(0)).get("candidateEmail"),
                "le contact devient possible une fois le paiement réglé");
        assertEquals(0, http.exchange("/api/v1/prep/trainer/reservations?packId=" + packId("CV"),
                HttpMethod.GET, auth(expertTok), List.class).getBody().size());

        // Créneaux de l'expert : deux créneaux ponctuels publiés et des créneaux plus lointains.
        Instant base = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS);
        Number slotA = (Number) http.exchange("/api/v1/prep/trainer/slots", HttpMethod.POST,
                json(expertTok, Map.of("startsAt", base.toString(), "endsAt", base.plusSeconds(3600).toString())), Map.class).getBody().get("id");
        http.exchange("/api/v1/prep/trainer/slots", HttpMethod.POST,
                json(expertTok, Map.of("startsAt", base.plusSeconds(7200).toString(), "endsAt", base.plusSeconds(10800).toString())), Map.class);
        // Premiers créneaux avant paiement : avec un expert nommé, tout l'horizon est proposé (pas seulement les 12 premiers).
        Instant lastExtra = null;
        for (int i = 6; i < 20; i++) {
            lastExtra = base.plus(i, ChronoUnit.DAYS).minus(8, ChronoUnit.HOURS);
            jdbc.update("INSERT INTO expert_slots (trainer_id, starts_at, ends_at, source, created_at) VALUES (?, ?, ?, 'MANUAL', NOW(6))",
                    trainerId, Timestamp.from(lastExtra), Timestamp.from(lastExtra.plusSeconds(3600)));
        }
        ResponseEntity<List> allFirst = http.exchange("/api/v1/prep/packs/" + entretien + "/first-slots?trainerId=" + trainerId,
                HttpMethod.GET, auth(candTok), List.class);
        assertEquals(HttpStatus.OK, allFirst.getStatusCode(), () -> String.valueOf(allFirst.getBody()));
        assertTrue(allFirst.getBody().size() >= 15, () -> String.valueOf(allFirst.getBody()));
        String lastIso = lastExtra.toString();
        assertTrue(allFirst.getBody().stream().anyMatch(x -> lastIso.equals(String.valueOf(((Map<?, ?>) x).get("startsAt")))),
                () -> String.valueOf(allFirst.getBody()));
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/slots", HttpMethod.POST,
                json(expertTok, Map.of("startsAt", base.plusSeconds(1800).toString(), "endsAt", base.plusSeconds(5400).toString())), Map.class).getStatusCode(),
                "chevauchement refusé");

        // Report de la séance 1 vers le créneau publié slotA : confirmé immédiatement (plus de 48 h avant),
        // une seule fois par séance, et le créneau reste verrouillé pour cette réservation.
        ResponseEntity<Map> rescheduleOptions = http.exchange("/api/v1/prep/reservations/" + resId + "/sessions/1/reschedule-slots",
                HttpMethod.GET, auth(candTok), Map.class);
        assertEquals(HttpStatus.OK, rescheduleOptions.getStatusCode(), () -> String.valueOf(rescheduleOptions.getBody()));
        assertEquals("RESCHEDULE", rescheduleOptions.getBody().get("mode"));
        List<Map<String, Object>> opts = (List<Map<String, Object>>) rescheduleOptions.getBody().get("slots");
        assertTrue(opts.stream().anyMatch(s -> s.get("slotId") != null && slotA.longValue() == ((Number) s.get("slotId")).longValue()),
                () -> String.valueOf(opts));
        ResponseEntity<Map> moved = http.exchange("/api/v1/prep/reservations/" + resId + "/sessions/1/reschedule", HttpMethod.POST,
                json(candTok, Map.of("startsAt", base.toString())), Map.class);
        assertEquals(HttpStatus.OK, moved.getStatusCode(), () -> String.valueOf(moved.getBody()));
        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM prep_reservations WHERE id = ?", String.class, resId));
        assertEquals(resId.longValue(), jdbc.queryForObject("SELECT reservation_id FROM expert_slots WHERE id = ?", Long.class, slotA),
                "le verrou du créneau doit rester enregistré après le flush de la séance");
        assertNotNull(jdbc.queryForObject("SELECT scheduled_at FROM prep_reservations WHERE id = ?", Timestamp.class, resId),
                "la prochaine séance planifiée doit être enregistrée");
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/prep/trainer/slots/" + slotA, HttpMethod.DELETE,
                auth(expertTok), Void.class).getStatusCode(), "créneau réservé non supprimable");

        // Deuxième candidat sur le pack : il choisit le même expert et paie avec son propre créneau libre.
        Number res2 = (Number) http.exchange("/api/v1/prep/reservations", HttpMethod.POST,
                json(otherTok, Map.of("packId", entretien, "trainerId", trainerId)), Map.class).getBody().get("id");
        Number freeSlot = jdbc.queryForObject("SELECT id FROM expert_slots WHERE trainer_id = ? AND reservation_id IS NULL AND starts_at = ?",
                Number.class, trainerId, Timestamp.from(base.plusSeconds(7200)));
        ResponseEntity<Map> scheduledSecond = http.exchange("/api/v1/prep/reservations/" + res2 + "/schedule", HttpMethod.POST,
                json(otherTok, Map.of("sessions", List.of(Map.of("sessionNo", 1, "slotId", freeSlot)))), Map.class);
        assertEquals(HttpStatus.OK, scheduledSecond.getStatusCode(), () -> String.valueOf(scheduledSecond.getBody()));
        ResponseEntity<Map> paidSecond = http.exchange("/api/v1/prep/reservations/" + res2 + "/pay", HttpMethod.POST,
                json(otherTok, Map.of("scenario", "SUCCESS", "idempotencyKey", "e-" + UUID.randomUUID(), "charterAccepted", true)), Map.class);
        assertEquals(HttpStatus.OK, paidSecond.getStatusCode(), () -> String.valueOf(paidSecond.getBody()));
        assertEquals("PAID", paidSecond.getBody().get("paymentStatus"));
        // Le créneau du premier candidat est verrouillé : pas de double réservation.
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/prep/reservations/" + res2 + "/sessions/1/reschedule", HttpMethod.POST,
                json(otherTok, Map.of("slotId", slotA)), Map.class).getStatusCode());

        // Calendrier : horaires de la semaine -> créneaux générés proposés au report, journée fermée, délai minimal.
        java.time.ZoneId zone = java.time.ZoneId.of("Africa/Casablanca");
        java.time.LocalDate day = base.plus(4, ChronoUnit.DAYS).atZone(zone).toLocalDate();
        Instant nine = day.atTime(9, 0).atZone(zone).toInstant();
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/trainer/weekly-hours", HttpMethod.PUT,
                json(expertTok, List.of(Map.of("dayOfWeek", day.getDayOfWeek().getValue(), "start", "11:00", "end", "10:00"))), Map.class).getStatusCode());
        ResponseEntity<Map> cal = http.exchange("/api/v1/prep/trainer/weekly-hours", HttpMethod.PUT,
                json(expertTok, List.of(Map.of("dayOfWeek", day.getDayOfWeek().getValue(), "start", "09:00", "end", "11:00", "slotMinutes", 60))), Map.class);
        assertEquals(HttpStatus.OK, cal.getStatusCode(), () -> String.valueOf(cal.getBody()));
        assertEquals(7, ((List<?>) http.exchange("/api/v1/prep/trainer/calendar?from=" + day, HttpMethod.GET, auth(expertTok), Map.class)
                .getBody().get("days")).size());
        ResponseEntity<Map> calendarSlots = http.exchange("/api/v1/prep/reservations/" + res2 + "/sessions/1/reschedule-slots",
                HttpMethod.GET, auth(otherTok), Map.class);
        assertEquals(HttpStatus.OK, calendarSlots.getStatusCode(), () -> String.valueOf(calendarSlots.getBody()));
        List<Map<String, Object>> options2 = (List<Map<String, Object>>) calendarSlots.getBody().get("slots");
        assertTrue(options2.stream().anyMatch(s -> s.get("slotId") == null && nine.toString().equals(String.valueOf(s.get("startsAt")))),
                () -> String.valueOf(options2));
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/prep/reservations/" + res2 + "/sessions/1/reschedule", HttpMethod.POST,
                json(otherTok, Map.of("startsAt", Instant.now().plusSeconds(3600).toString())), Map.class).getStatusCode(), "délai minimal");
        ResponseEntity<Map> closed = http.exchange("/api/v1/prep/trainer/blocked-days", HttpMethod.POST,
                json(expertTok, Map.of("day", day.toString(), "note", "Congé")), Map.class);
        assertEquals(HttpStatus.OK, closed.getStatusCode());
        ResponseEntity<Map> closedSlots = http.exchange("/api/v1/prep/reservations/" + res2 + "/sessions/1/reschedule-slots",
                HttpMethod.GET, auth(otherTok), Map.class);
        List<Map<String, Object>> optionsClosed = (List<Map<String, Object>>) closedSlots.getBody().get("slots");
        assertFalse(optionsClosed.stream().anyMatch(s -> s.get("slotId") == null && nine.toString().equals(String.valueOf(s.get("startsAt")))),
                "journée fermée absente des créneaux proposés");
        Number closedId = (Number) ((Map<String, Object>) ((List<?>) closed.getBody().get("blockedDays")).get(0)).get("id");
        http.exchange("/api/v1/prep/trainer/blocked-days/" + closedId, HttpMethod.DELETE, auth(expertTok), Map.class);
        ResponseEntity<Map> gen = http.exchange("/api/v1/prep/reservations/" + res2 + "/sessions/1/reschedule", HttpMethod.POST,
                json(otherTok, Map.of("startsAt", nine.toString())), Map.class);
        assertEquals(HttpStatus.OK, gen.getStatusCode(), () -> String.valueOf(gen.getBody()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM expert_slots WHERE source = 'WEEKLY' AND reservation_id = ? AND session_no = 1",
                Integer.class, res2));
        assertEquals("REPORTED", jdbc.queryForObject("SELECT status FROM prep_sessions WHERE reservation_id = ? AND session_no = 1",
                String.class, res2));

        // Séance pas encore commencée : clôture refusée. Une fois passée : terminée, gain 85 %.
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/prep/trainer/reservations/" + resId + "/complete",
                HttpMethod.POST, json(expertTok, Map.of()), Map.class).getStatusCode());
        Instant past = Instant.now().minusSeconds(3600);
        jdbc.update("UPDATE prep_sessions SET starts_at = ?, ends_at = ? WHERE reservation_id = ? AND session_no = 1",
                Timestamp.from(past), Timestamp.from(past.plusSeconds(3600)), resId);
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/prep/trainer/reservations/" + resId + "/sessions/1/complete",
                HttpMethod.POST, json(expertTok, Map.of()), Map.class).getStatusCode());
        ResponseEntity<Map> earnings = http.exchange("/api/v1/prep/trainer/earnings", HttpMethod.GET, auth(expertTok), Map.class);
        List<Map<String, Object>> items = (List<Map<String, Object>>) earnings.getBody().get("items");
        assertEquals(1, items.size());
        assertEquals(0, new java.math.BigDecimal("211.65").compareTo(new java.math.BigDecimal(String.valueOf(items.get(0).get("expertAmount")))));
        assertEquals(0, new java.math.BigDecimal("37.35").compareTo(new java.math.BigDecimal(String.valueOf(items.get(0).get("platformAmount")))));
        assertEquals("DUE", items.get(0).get("status"));

        Number earningId = (Number) items.get(0).get("id");
        assertEquals(HttpStatus.FORBIDDEN, http.exchange("/api/v1/admin/prep/earnings/" + earningId + "/paid",
                HttpMethod.POST, json(expertTok, Map.of()), Map.class).getStatusCode());
        ResponseEntity<Map> paid = http.exchange("/api/v1/admin/prep/earnings/" + earningId + "/paid", HttpMethod.POST,
                json(adminTok, Map.of("reference", "VIR-001")), Map.class);
        assertEquals("PAID", paid.getBody().get("status"));

        // Avis du candidat : une fois par séance terminée, masquable par l'administration.
        assertEquals(HttpStatus.BAD_REQUEST, http.exchange("/api/v1/prep/reservations/" + resId + "/rating",
                HttpMethod.POST, json(candTok, Map.of("stars", 6)), Map.class).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/prep/reservations/" + resId + "/rating",
                HttpMethod.POST, json(otherTok, Map.of("stars", 5)), Map.class).getStatusCode());
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/prep/reservations/" + resId + "/rating",
                HttpMethod.POST, json(candTok, Map.of("stars", 5, "comment", "Très utile")), Map.class).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, http.exchange("/api/v1/prep/reservations/" + resId + "/rating",
                HttpMethod.POST, json(candTok, Map.of("stars", 4)), Map.class).getStatusCode());
        ResponseEntity<Map> notes = http.exchange("/api/v1/prep/trainer/ratings", HttpMethod.GET, auth(expertTok), Map.class);
        assertEquals(1, notes.getBody().get("count"));
        assertEquals(5.0, ((Number) notes.getBody().get("average")).doubleValue(), 0.01);
        ResponseEntity<Map> trainerNotes = http.exchange("/api/v1/prep/trainer/ratings", HttpMethod.GET, auth(expertTok), Map.class);
        Number myRating = (Number) ((Map<String, Object>) ((List<?>) trainerNotes.getBody().get("items")).get(0)).get("id");
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/prep/trainer/ratings/" + myRating + "/reply", HttpMethod.POST,
                json(expertTok, Map.of("reply", "Merci, bonne suite !")), Map.class).getStatusCode());
        Map<String, Object> reviews = (Map<String, Object>) http.exchange("/api/v1/prep/experts/" + trainerId, HttpMethod.GET,
                auth(otherTok), Map.class).getBody().get("reviews");
        assertEquals(1, reviews.get("count"));
        assertEquals(1, ((Map<String, Object>) reviews.get("breakdown")).get("5"));
        Map<String, Object> review = (Map<String, Object>) ((List<?>) reviews.get("items")).get(0);
        assertEquals("Merci, bonne suite !", review.get("expertReply"));
        assertNotNull(review.get("author"));
        assertFalse(review.containsKey("candidateName"), "auteur anonymisé");
        ResponseEntity<List> adminNotes = http.exchange("/api/v1/admin/prep/ratings", HttpMethod.GET, auth(adminTok), List.class);
        Number ratingId = (Number) ((Map<String, Object>) adminNotes.getBody().get(0)).get("id");
        http.exchange("/api/v1/admin/prep/ratings/" + ratingId, HttpMethod.PATCH, json(adminTok, Map.of("hidden", true)), Map.class);
        assertEquals(0, http.exchange("/api/v1/prep/trainer/ratings", HttpMethod.GET, auth(expertTok), Map.class)
                .getBody().get("count"));
    }

    /**
     * E4 : le relevé bancaire d'un expert reste privé et sa consultation par l'équipe laisse une trace.
     * La preuve se fait ici, hors transaction annulée : l'audit s'écrit dans sa propre transaction.
     */
    @Test
    void releveBancairePriveEtLectureAdministrationTracee() {
        User expert = save(Role.FORMATEUR, "Nabil Relevé");
        String expertTok = token(expert);
        // Un recruteur a le droit d'ouvrir le centre de vérification : c'est lui qui ne doit pas voir le relevé.
        String recruiterTok = token(save(Role.RECRUTEUR, "Recruteur Relevé"));
        ResponseEntity<Map> rib = uploadEvidence(expertTok, "RIB", "RIB Attijariwafa", "CASE", null, null);
        assertEquals(HttpStatus.OK, rib.getStatusCode(), () -> String.valueOf(rib.getBody()));
        assertEquals(Boolean.TRUE, rib.getBody().get("bankDetail"), "la preuve est signalée comme donnée de paiement");
        Number ribId = (Number) rib.getBody().get("id");
        Number caseId = jdbc.queryForObject("SELECT id FROM verification_cases WHERE user_id = ?", Long.class, expert.getId());
        String traced = "SELECT COUNT(*) FROM audit_logs WHERE action = 'VERIFICATION_RIB_VIEWED' "
                + "AND target_type = 'VERIFICATION' AND target_id = ?";

        assertEquals(HttpStatus.NOT_FOUND, http.exchange("/api/v1/verification/evidence/" + ribId + "/file",
                HttpMethod.GET, auth(recruiterTok), byte[].class).getStatusCode(), "un autre compte ne télécharge pas le relevé");
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/verification/evidence/" + ribId + "/file",
                HttpMethod.GET, auth(expertTok), byte[].class).getStatusCode());
        assertEquals(0, jdbc.queryForObject(traced, Integer.class, String.valueOf(caseId)),
                "la lecture par le propriétaire n'est pas une consultation d'administration");
        assertEquals(HttpStatus.OK, http.exchange("/api/v1/admin/verification/evidence/" + ribId + "/file",
                HttpMethod.GET, auth(adminTok), byte[].class).getStatusCode());
        assertEquals(1, jdbc.queryForObject(traced, Integer.class, String.valueOf(caseId)),
                "la consultation d'un relevé bancaire est tracée");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE action = 'VERIFICATION_RIB_VIEWED' "
                + "AND target_type = 'VERIFICATION' AND target_id = ? AND success = 0", Integer.class, String.valueOf(caseId)));
    }
}
