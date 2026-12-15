package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.dto.ApiDtos;
import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Organization;
import ma.ensat.hirelink.model.PlanTier;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationQuestionAnswerRepository;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.ApplicationStatusHistoryRepository;
import ma.ensat.hirelink.repository.ApplicationViewRepository;
import ma.ensat.hirelink.repository.CandidateCvRepository;
import ma.ensat.hirelink.repository.InAppNotificationRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.OfferPipelineStageRepository;
import ma.ensat.hirelink.repository.OrganizationRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.security.ClientInfo;
import ma.ensat.hirelink.security.JwtService;
import ma.ensat.hirelink.service.ApplicationService;
import ma.ensat.hirelink.service.CandidateCvLibraryService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.service.SessionService;
import ma.ensat.hirelink.service.SkillMatchingService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Vague 3 — parcours candidat : profil facultatif, matching explicable, CV, dimensions de filtrage,
 * persistance et protection des données. Schéma temporaire HIRELINK_TEST_DB_MAIN uniquement.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/${HIRELINK_TEST_DB_MAIN}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=8000",
        "spring.datasource.username=root",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "hirelink.seed.enabled=false",
        "hirelink.cv.dir=${java.io.tmpdir}/hirelink-cv-wave3-test"
})
class CandidateFlowWave3IntegrationTest {

    @Autowired ApplicationService applications;
    @Autowired CandidateCvLibraryService library;
    @Autowired SkillMatchingService matching;
    @Autowired CvStorage storage;
    @Autowired UserRepository users;
    @Autowired JobOfferRepository offers;
    @Autowired ApplicationRepository apps;
    @Autowired CandidateCvRepository cvs;
    @Autowired OrganizationRepository orgs;
    @Autowired ApplicationStatusHistoryRepository history;
    @Autowired OfferPipelineStageRepository stages;
    @Autowired ApplicationQuestionAnswerRepository answers;
    @Autowired ApplicationViewRepository views;
    @Autowired InAppNotificationRepository notifications;
    @Autowired TestRestTemplate http;
    @Autowired SessionService sessions;
    @Autowired JwtService jwt;

    User candidate;
    User other;
    User recruiter;
    Organization org;
    JobOffer offer;

    @BeforeEach
    void setUp() {
        views.deleteAll();
        answers.deleteAll();
        history.deleteAll();
        apps.deleteAll();
        cvs.deleteAll();
        stages.deleteAll();
        offers.deleteAll();
        organizationsCleanup();
        notifications.deleteAll();
        users.deleteAll();

        recruiter = users.save(user("rec-wave3", "Recruteur Wave3", Role.RECRUTEUR));
        candidate = users.save(user("cand-wave3", "Candidate Wave3", Role.CANDIDAT));
        other = users.save(user("other-wave3", "Autre Candidat", Role.CANDIDAT));

        org = new Organization();
        org.setName("Atlas Tech");
        org.setSector("Informatique");
        org.setVerified(true);
        org = orgs.save(org);

        offer = offers.save(offerOf(org, recruiter, "Dev Java", "CDI", "Casablanca", "Java, Spring"));
    }

    private void organizationsCleanup() {
        orgs.deleteAll();
    }

    @Test
    void profilIncompletPeutPostuler() throws Exception {
        // Aucune compétence, expérience, formation ni langue : le profil n'est pas un prérequis.
        assertNull(candidate.getSkills());
        var cv = library.upload(candidate, pdf("cv-incomplet.pdf", "CV minimal"), "CV minimal", true);

        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) cv.get("id")).longValue(), null, null, null));

        assertNotNull(applied.id());
        assertEquals("SUBMITTED", applied.status().name());
        assertTrue(applied.hasCvFile());
        assertNull(applied.matchScore(), "un profil vide ne produit pas de score");
        assertFalse(applied.matchingAvailable());
    }

    @Test
    void matchingIndisponibleSansDonnees() {
        assertNull(matching.evaluateIfAvailable(candidate, offer),
                "aucune donnée confirmée : pas de score, pas un 0 %");
        assertFalse(matching.hasProfileData(candidate));
        assertTrue(matching.offerHasExploitableCriterion(offer));
    }

    @Test
    void matchingExpliqueCriteresEtAbsences() throws Exception {
        candidate.setSkills("Java");
        users.save(candidate);

        var compat = matching.evaluateIfAvailable(candidate, offer);
        assertNotNull(compat);
        assertFalse(compat.profileIncomplete());
        assertTrue(compat.score() > 0 && compat.score() < 100);
        assertTrue(compat.covered().stream().anyMatch(s -> s.equalsIgnoreCase("Java")));
        assertTrue(compat.missing().stream().anyMatch(s -> s.toLowerCase().contains("spring")));

        var required = compat.criteria().stream().filter(c -> "REQUIRED".equals(c.code())).findFirst().orElseThrow();
        assertTrue(required.applicable());
        assertTrue(required.matched().stream().anyMatch(s -> s.equalsIgnoreCase("Java")));
        assertTrue(required.missing().stream().anyMatch(s -> s.toLowerCase().contains("spring")));

        // Aucun critère discriminatoire : seuls compétences, expérience, langues, formation et bonus.
        for (var c : compat.criteria()) {
            String label = c.label() == null ? "" : c.label().toLowerCase();
            for (String banned : List.of("sexe", "genre", "nationalit", "ethni", "religion", "handicap", "âge")) {
                assertFalse(label.contains(banned), "critère discriminatoire : " + c.label());
            }
        }
        assertTrue(compat.conditions().stream().allMatch(c -> "LOCATION".equals(c.code()) && c.weight() == 0),
                "le lieu reste une condition de poids nul, jamais un critère noté");
        assertTrue(compat.criteria().stream().noneMatch(c -> "LOCATION".equals(c.code())));
    }

    @Test
    void candidatureAvecCvExistant() throws Exception {
        var cv = library.upload(candidate, pdf("cv-existing.pdf", "CV existant"), "CV existant", true);
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) cv.get("id")).longValue(), null, null, null));

        assertEquals("LIBRARY", applied.cvSource());
        assertTrue(applied.hasCvFile());
        Application persisted = apps.findById(applied.id()).orElseThrow();
        assertNotNull(persisted.getCvStorageName());
        assertTrue(persisted.getCvStorageName().startsWith("applications/"));
    }

    @Test
    void candidatureAvecNouveauCvImporteAuDepot() throws Exception {
        // Parcours de l'assistant : le nouveau fichier entre d'abord dans la bibliothèque, puis la
        // candidature garde une copie figée — même si la bibliothèque change ensuite.
        var saved = library.upload(candidate, pdf("cv-nouveau.pdf", "Nouveau CV au dépôt"), "Nouveau CV au dépôt", false);
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) saved.get("id")).longValue(), null, null, null));

        assertTrue(library.list(candidate).stream().anyMatch(x -> x.get("id").equals(saved.get("id"))));
        Application persisted = apps.findById(applied.id()).orElseThrow();
        String snapshot = persisted.getCvStorageName();
        assertNotNull(snapshot);

        library.delete(candidate, ((Number) saved.get("id")).longValue());
        assertNotNull(storage.load(snapshot), "la copie envoyée survit à la suppression du CV de bibliothèque");
        assertNotNull(applications.loadApplicationCv(candidate, applied.id()).resource());
    }

    @Test
    void candidatureAccepteeMalgréScoreFaible() throws Exception {
        candidate.setSkills("Photoshop");
        users.save(candidate);
        var compat = matching.evaluateIfAvailable(candidate, offer);
        assertNotNull(compat);
        assertTrue(compat.score() < 40);

        var cv = library.upload(candidate, pdf("cv-faible.pdf", "CV score faible"), "CV faible", true);
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) cv.get("id")).longValue(), null, null, null));

        assertEquals("SUBMITTED", applied.status().name());
        Application persisted = apps.findById(applied.id()).orElseThrow();
        assertNotNull(persisted.getMatchScore());
        assertTrue(persisted.getMatchScore() < 40, "le score ne bloque jamais la candidature");
    }

    @Test
    void cvEnvoyeConserveApresRenommageEtSuppressionBibliotheque() throws Exception {
        var cv = library.upload(candidate, pdf("cv-original.pdf", "CV original"), "CV original", true);
        long cvId = ((Number) cv.get("id")).longValue();
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, cvId, null, null, null));
        Application persisted = apps.findById(applied.id()).orElseThrow();
        String sentName = persisted.getCvFileName();
        String snapshot = persisted.getCvStorageName();

        library.rename(candidate, cvId, "Nom changé");
        library.delete(candidate, cvId);

        Application after = apps.findById(applied.id()).orElseThrow();
        assertEquals(sentName, after.getCvFileName(), "le nom du CV envoyé ne change pas");
        assertEquals(snapshot, after.getCvStorageName());
        assertNotNull(applications.loadApplicationCv(candidate, applied.id()).resource());
    }

    @Test
    void dimensionsDeFiltrageExposees() throws Exception {
        Organization otherOrg = new Organization();
        otherOrg.setName("Medina Data");
        otherOrg.setSector("Data & IA");
        otherOrg.setVerified(true);
        otherOrg = orgs.save(otherOrg);
        JobOffer second = offers.save(offerOf(otherOrg, recruiter, "Data Analyst", "CDD", "Rabat", "SQL, Excel"));

        var cv = library.upload(candidate, pdf("cv-filtres.pdf", "CV filtres"), "CV filtres", true);
        long cvId = ((Number) cv.get("id")).longValue();
        applications.apply(candidate, new ApiDtos.ApplyRequest(offer.getId(), "LIBRARY", null, cvId, null, null, null));
        applications.apply(candidate, new ApiDtos.ApplyRequest(second.getId(), "LIBRARY", null, cvId, null, null, null));

        List<ApiDtos.ApplicationResponse> mine = applications.mineAsCandidate(candidate);
        assertEquals(2, mine.size());
        ApiDtos.ApplicationResponse dev = mine.stream().filter(a -> "Dev Java".equals(a.jobTitle())).findFirst().orElseThrow();
        ApiDtos.ApplicationResponse data = mine.stream().filter(a -> "Data Analyst".equals(a.jobTitle())).findFirst().orElseThrow();

        assertEquals("Atlas Tech", dev.organizationName());
        assertEquals("Casablanca", dev.offerLocation());
        assertEquals("CDI", dev.offerContractType());
        assertEquals("Informatique", dev.offerSector());
        assertEquals("Medina Data", data.organizationName());
        assertEquals("Rabat", data.offerLocation());
        assertEquals("CDD", data.offerContractType());
        assertEquals("Data & IA", data.offerSector());
        assertEquals("LIBRARY", dev.cvSource());
        assertNotNull(dev.submittedAt(), "la période s'appuie sur la date d'envoi");
    }

    @Test
    void profilEtCvPersistentApresMiseAJour() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token(candidate));
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> patch = Map.of(
                "skills", "Java, Spring",
                "soughtRoles", "Développeuse Java",
                "jobTitle", "Développeuse",
                "school", "ENSA Tétouan",
                "educationDomain", "Génie informatique",
                "graduationYear", 2027);
        ResponseEntity<Map> updated = http.exchange("/api/v1/me", HttpMethod.PATCH,
                new HttpEntity<>(patch, headers), Map.class);
        assertEquals(HttpStatus.OK, updated.getStatusCode(), "corps=" + updated.getBody());

        ResponseEntity<Map> me = http.exchange("/api/v1/me", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);
        assertEquals(HttpStatus.OK, me.getStatusCode());
        assertEquals("Java, Spring Boot", me.getBody().get("skills"));
        assertEquals("Développeuse Java", me.getBody().get("soughtRoles"));
        assertEquals("Développeuse", me.getBody().get("jobTitle"));
        assertEquals("ENSA Tétouan", me.getBody().get("school"));
        assertEquals("Génie informatique", me.getBody().get("educationDomain"));
        assertEquals(2027, ((Number) me.getBody().get("graduationYear")).intValue());

        library.upload(candidate, pdf("cv-persistant.pdf", "CV persistant"), "CV persistant", true);
        List<Map<String, Object>> cvsAfter = library.list(candidate);
        assertEquals(1, cvsAfter.size());
        assertEquals("CV persistant", cvsAfter.get(0).get("label"));
    }

    @Test
    void donneesDuCandidatProtegees() throws Exception {
        var cv = library.upload(candidate, pdf("cv-prive.pdf", "CV privé"), "CV privé", true);
        long cvId = ((Number) cv.get("id")).longValue();
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, cvId, null, null, null));

        assertThrows(ResponseStatusException.class, () -> library.loadFile(other, cvId));
        assertThrows(ResponseStatusException.class, () -> applications.loadApplicationCv(other, applied.id()));
        assertTrue(applications.mineAsCandidate(other).isEmpty(), "un autre candidat ne voit pas ce dossier");
    }

    @Test
    void scoreAuDepotFigeEtScoreActuelRecalcule() throws Exception {
        candidate.setPlanTier(PlanTier.PERFORMANCE);
        candidate.setSubscriptionEndsAt(Instant.now().plusSeconds(86_400));
        candidate.setSkills("Java, Spring");
        users.save(candidate);

        var cv = library.upload(candidate, pdf("cv-score.pdf", "CV score"), "CV score", true);
        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) cv.get("id")).longValue(), null, null, null));

        Application persisted = apps.findById(applied.id()).orElseThrow();
        Double frozen = persisted.getMatchScore();
        assertNotNull(frozen);

        candidate.setSkills("Photoshop");
        users.save(candidate);

        ApiDtos.ApplicationResponse mine = applications.mineAsCandidate(candidate).stream()
                .filter(a -> a.id().equals(applied.id())).findFirst().orElseThrow();
        assertEquals(frozen, mine.matchScoreAtSubmission(), "le score au dépôt ne bouge pas");
        assertNotNull(mine.matchScore(), "le score actuel est recalculé pour un candidat Pro");
        assertNotEquals(mine.matchScoreAtSubmission(), mine.matchScore());
    }

    private String token(User u) {
        return jwt.generate(u, sessions.create(u, new ClientInfo("127.0.0.1", "wave3-itest")).session().getId().toString());
    }

    private static User user(String local, String name, Role role) {
        User u = new User();
        u.setEmail(local + "-" + Long.toHexString(System.nanoTime()) + "@test.ma");
        u.setFullName(name);
        u.setRole(role);
        u.setActive(true);
        u.setEmailVerified(true);
        return u;
    }

    private static JobOffer offerOf(Organization org, User recruiter, String title, String contract,
                                    String location, String skills) {
        JobOffer o = new JobOffer();
        o.setTitle(title);
        o.setDescription("Description détaillée pour une offre de test HireLink.");
        o.setRequiredSkills(skills);
        o.setContractType(contract);
        o.setLocation(location);
        o.setPublished(true);
        o.setRecruiter(recruiter);
        o.setOrganization(org);
        return o;
    }

    private static MockMultipartFile pdf(String name, String text) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText(text + " experience Java Spring Boot");
                cs.endText();
            }
            doc.save(out);
            return new MockMultipartFile("file", name, "application/pdf", out.toByteArray());
        }
    }
}
