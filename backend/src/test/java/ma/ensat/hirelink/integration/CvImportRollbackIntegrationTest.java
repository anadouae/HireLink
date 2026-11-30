package ma.ensat.hirelink.integration;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import ma.ensat.hirelink.service.CvImportCommitService;
import ma.ensat.hirelink.service.CvImportRollbackService;
import ma.ensat.hirelink.service.CvStorage;
import ma.ensat.hirelink.support.TestDocuments;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/${HIRELINK_TEST_DB_MAIN}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=8000",
        "spring.datasource.username=root",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "hirelink.seed.enabled=false",
        "hirelink.seed.force-reset=false",
        "hirelink.external-jobs.sync-enabled=false",
        "hirelink.external-jobs.startup-sync=false",
        "hirelink.external-jobs.ats.scheduled-sync=false",
        "hirelink.retention.cron=-",
        "spring.mail.host=127.0.0.1",
        "spring.mail.port=1"
})
class CvImportRollbackIntegrationTest {

    private static final byte[] PDF = TestDocuments.textPdf();

    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired CvImportCommitService commitService;
    @Autowired CvImportRollbackService rollbackService;
    @Autowired CvStorage cvStorage;

    @Test
    void commitCancelAndReimportRestoreThePreviousProfileAndFile() throws Exception {
        User candidate = initialCandidate();
        String oldCv = null;
        Long userId = null;
        String newCv = null;

        try {
            oldCv = cvStorage.save("profiles", "before.pdf", PDF);
            candidate.setCvStorageName(oldCv);
            candidate.setCvFileName("before.pdf");
            candidate = users.saveAndFlush(candidate);
            userId = candidate.getId();
            Map<String, Object> firstImport = commit(candidate, "Nouveau", "Python");
            Long firstVersion = ((Number) firstImport.get("profileVersionId")).longValue();
            User afterImport = users.findById(userId).orElseThrow();
            newCv = afterImport.getCvStorageName();
            assertNotEquals(oldCv, newCv);
            assertEquals("Nouveau Profil", afterImport.getFullName());
            assertEquals("Python", afterImport.getSkills());

            rollbackService.cancel(afterImport, firstVersion);
            User restored = users.findById(userId).orElseThrow();
            assertEquals("Avant Profil", restored.getFullName());
            assertEquals("Java, SQL", restored.getSkills());
            assertEquals("[{\"title\":\"Développeuse\"}]", restored.getProfileExperiences());
            assertEquals("[{\"degree\":\"Ingénieure\"}]", restored.getProfileEducations());
            assertEquals("{\"languages\":\"Français\"}", restored.getCvSections());
            assertEquals(oldCv, restored.getCvStorageName());
            assertNotNull(cvStorage.load(oldCv));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM profile_versions WHERE id = ? AND reason = 'CV_IMPORT'",
                    Integer.class, firstVersion));
            assertThrows(ResponseStatusException.class,
                    () -> rollbackService.cancel(restored, firstVersion));

            Map<String, Object> secondImport = commit(restored, "Réimporté", "TypeScript");
            Long secondVersion = ((Number) secondImport.get("profileVersionId")).longValue();
            User afterSecondImport = users.findById(userId).orElseThrow();
            rollbackService.cancel(afterSecondImport, secondVersion);
            User restoredAfterReimport = users.findById(userId).orElseThrow();
            assertEquals("Avant Profil", restoredAfterReimport.getFullName());
            assertEquals("Java, SQL", restoredAfterReimport.getSkills());
            assertEquals(oldCv, restoredAfterReimport.getCvStorageName());
        } finally {
            if (userId != null) {
                for (String sql : List.of(
                        "DELETE FROM candidate_cvs WHERE user_id = ?",
                        "DELETE FROM profile_versions WHERE user_id = ?",
                        "DELETE FROM user_sessions WHERE user_id = ?")) {
                    try { jdbc.update(sql, userId); }
                    catch (org.springframework.jdbc.BadSqlGrammarException ignored) { /* table absente */ }
                }
            }
            User persisted = userId == null ? null : users.findById(userId).orElse(null);
            if (persisted != null) users.delete(persisted);
            if (oldCv != null) cvStorage.delete(oldCv);
            if (newCv != null) cvStorage.delete(newCv);
        }
    }

    private Map<String, Object> commit(User candidate, String firstName, String skill) {
        String payload = """
                {
                  "profile": {
                    "firstName": "%s",
                    "lastName": "Profil",
                    "skills": "%s",
                    "soughtRoles": "Développeuse"
                  },
                  "career": {
                    "experiences": [{"title":"Nouvelle expérience","company":"HireLink"}],
                    "educations": [{"degree":"Nouveau diplôme","school":"ENSA"}]
                  },
                  "sections": {"languages":"Anglais"},
                  "items": []
                }
                """.formatted(firstName, skill);
        MockMultipartFile file = new MockMultipartFile("file", "nouveau.pdf", "application/pdf", PDF);
        return commitService.commit(candidate, file, payload);
    }

    private User initialCandidate() {
        User user = new User();
        user.setEmail("cancel-import-" + System.nanoTime() + "@test.hirelink.local");
        user.setPasswordHash("$2a$04$unused");
        user.setRole(Role.CANDIDAT);
        user.setEmailVerified(true);
        user.setFullName("Avant Profil");
        user.setFirstName("Avant");
        user.setLastName("Profil");
        user.setPhone("+212600000000");
        user.setCity("Rabat");
        user.setCountry("Maroc");
        user.setSkills("Java, SQL");
        user.setSoughtRoles("Développeuse");
        user.setProfileExperiences("[{\"title\":\"Développeuse\"}]");
        user.setProfileEducations("[{\"degree\":\"Ingénieure\"}]");
        user.setCvSections("{\"languages\":\"Français\"}");
        user.setProfileComplete(true);
        return user;
    }
}
