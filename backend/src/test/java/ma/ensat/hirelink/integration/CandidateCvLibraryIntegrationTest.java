package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.Application;
import ma.ensat.hirelink.model.JobOffer;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.ApplicationRepository;
import ma.ensat.hirelink.repository.CandidateCvRepository;
import ma.ensat.hirelink.repository.JobOfferRepository;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.service.ApplicationService;
import ma.ensat.hirelink.service.CandidateCvLibraryService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.dto.ApiDtos;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/${HIRELINK_TEST_DB_MAIN}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=8000",
        "spring.datasource.username=root",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "hirelink.seed.enabled=false",
        "hirelink.cv.dir=${java.io.tmpdir}/hirelink-cv-lib-test"
})
class CandidateCvLibraryIntegrationTest {

    @Autowired CandidateCvLibraryService library;
    @Autowired ApplicationService applications;
    @Autowired UserRepository users;
    @Autowired JobOfferRepository offers;
    @Autowired ApplicationRepository apps;
    @Autowired CandidateCvRepository cvs;
    @Autowired CvStorage storage;

    User candidate;
    User other;
    User recruiter;
    JobOffer offer;

    @BeforeEach
    void setUp() {
        apps.deleteAll();
        cvs.deleteAll();
        offers.deleteAll();
        users.deleteAll();

        candidate = users.save(user("cand@test.ma", "Cand Test", Role.CANDIDAT));
        other = users.save(user("other@test.ma", "Other Cand", Role.CANDIDAT));
        recruiter = users.save(user("rec@test.ma", "Rec Test", Role.RECRUTEUR));

        offer = new JobOffer();
        offer.setTitle("Dev Java");
        offer.setDescription("Poste Java Spring pour tests de candidature multi CV.");
        offer.setRequiredSkills("Java, Spring");
        offer.setContractType("CDI");
        offer.setLocation("Casablanca");
        offer.setPublished(true);
        offer.setRecruiter(recruiter);
        offer = offers.save(offer);
    }

    @Test
    void libraryApplySnapshotAndAuth() throws Exception {
        var a = library.upload(candidate, pdf("cv-a.pdf", "CV Alpha"), "CV Alpha", true);
        var b = library.upload(candidate, pdf("cv-b.pdf", "CV Beta"), "CV Beta", false);
        var c = library.upload(candidate, pdf("cv-c.pdf", "CV Gamma"), "CV Gamma", false);
        assertEquals(3, library.list(candidate).size());
        assertTrue((Boolean) a.get("primary"));

        library.setPrimary(candidate, ((Number) b.get("id")).longValue());
        assertTrue(library.list(candidate).stream().anyMatch(x ->
                x.get("id").equals(b.get("id")) && Boolean.TRUE.equals(x.get("primary"))));

        var applied = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offer.getId(), "LIBRARY", null, ((Number) c.get("id")).longValue(), null, null, null));
        assertTrue(applied.hasCvFile());
        assertEquals("LIBRARY", applied.cvSource());
        assertNotNull(applied.cvFileName());

        Application persisted = apps.findById(applied.id()).orElseThrow();
        String snapshotStorage = persisted.getCvStorageName();
        assertNotNull(snapshotStorage);
        assertTrue(snapshotStorage.startsWith("applications/"));

        var uploaded = applications.apply(candidate, new ApiDtos.ApplyRequest(
                offers.save(cloneOffer("Dev 2")).getId(), "UPLOAD", "cv-new.pdf", null, null, null, null));
        applications.attachCv(candidate, uploaded.id(), pdf("cv-new.pdf", "Nouveau CV candidature"), null);
        assertTrue(library.list(candidate).stream().anyMatch(x ->
                String.valueOf(x.get("fileName")).contains("cv-new") || String.valueOf(x.get("label")).toLowerCase().contains("cv")));

        library.delete(candidate, ((Number) c.get("id")).longValue());
        assertTrue(storage.load(snapshotStorage) != null, "Le CV envoy? doit survivre ? la suppression biblioth?que");
        var file = applications.loadApplicationCv(candidate, applied.id());
        assertNotNull(file.resource());

        assertThrows(ResponseStatusException.class, () -> library.loadFile(other, ((Number) b.get("id")).longValue()));
        assertThrows(ResponseStatusException.class, () -> applications.loadApplicationCv(other, applied.id()));
    }

    private JobOffer cloneOffer(String title) {
        JobOffer o = new JobOffer();
        o.setTitle(title);
        o.setDescription("Description longue pour une offre de test HireLink.");
        o.setRequiredSkills("Java");
        o.setContractType("CDI");
        o.setLocation("Rabat");
        o.setPublished(true);
        o.setRecruiter(recruiter);
        return o;
    }

    private static User user(String email, String name, Role role) {
        User u = new User();
        u.setEmail(email);
        u.setFullName(name);
        u.setRole(role);
        u.setActive(true);
        u.setEmailVerified(true);
        return u;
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
