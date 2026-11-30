package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CvImportRollbackServiceTest {

    @Mock UserRepository users;
    @Mock JdbcTemplate jdbc;
    @Mock CvStorage cvStorage;

    @Test
    void restoresAllCvProfileDataAndMarksVersionAsUsed() {
        User user = candidate();
        user.setCvStorageName("profiles/new-cv.pdf");
        long versionId = 42L;
        String snapshot = """
                {
                  "snapshotVersion": 2,
                  "firstName": "Sara",
                  "lastName": "El Amrani",
                  "fullName": "Sara El Amrani",
                  "phone": "+212600000000",
                  "city": "Rabat",
                  "country": "Maroc",
                  "birthDate": "1998-02-03",
                  "gender": "F",
                  "availability": "Immédiate",
                  "nationality": "Marocaine",
                  "jobTitle": "Développeuse",
                  "companyPresentation": "Présentation",
                  "skills": "Java, SQL",
                  "soughtRoles": "Développeuse",
                  "preferredLocations": "Rabat",
                  "preferredContracts": "CDI",
                  "experienceLevel": "Confirmé",
                  "school": "ENSA",
                  "educationDomain": "Informatique",
                  "graduationYear": 2022,
                  "workMode": "Hybride",
                  "cvFileName": "ancien.pdf",
                  "cvStorageName": null,
                  "cvSections": "{\\"languages\\":\\"Français\\"}",
                  "profileExperiences": "[{\\"title\\":\\"Développeuse\\"}]",
                  "profileEducations": "[{\\"degree\\":\\"Ingénieure\\"}]",
                  "profileComplete": true
                }
                """;
        doReturn(Map.of(
                "id", versionId,
                "reason", "CV_IMPORT",
                "snapshot_json", snapshot,
                "created_at", Timestamp.from(Instant.now().minusSeconds(10)),
                "expires_at", Timestamp.from(Instant.now().plusSeconds(86_400))
        )).when(jdbc).queryForMap(anyString(), eq(versionId), eq(user.getId()));
        when(jdbc.update(anyString(), eq(versionId), eq(user.getId()))).thenReturn(1);
        when(users.save(user)).thenReturn(user);

        CvImportRollbackService service = new CvImportRollbackService(users, jdbc, cvStorage);
        Map<String, Object> result = service.cancel(user, versionId);

        assertEquals(true, result.get("restored"));
        assertEquals("Sara El Amrani", user.getFullName());
        assertEquals("+212600000000", user.getPhone());
        assertEquals("Java, SQL", user.getSkills());
        assertEquals("Rabat", user.getPreferredLocations());
        assertEquals("ancien.pdf", user.getCvFileName());
        assertEquals(null, user.getCvStorageName());
        assertEquals("[{\"title\":\"Développeuse\"}]", user.getProfileExperiences());
        assertEquals("[{\"degree\":\"Ingénieure\"}]", user.getProfileEducations());
        assertEquals("{\"languages\":\"Français\"}", user.getCvSections());
        assertEquals(true, user.isProfileComplete());
        verify(users).save(user);
        verify(jdbc).update(anyString(), eq(versionId), eq(user.getId()));
    }

    @Test
    void expiredVersionIsRejectedWithoutSavingTheProfile() {
        User user = candidate();
        long versionId = 99L;
        doReturn(Map.of(
                "id", versionId,
                "reason", "CV_IMPORT",
                "snapshot_json", "{\"snapshotVersion\":2,\"cvStorageName\":null}",
                "created_at", Timestamp.from(Instant.now().minusSeconds(8 * 86_400L)),
                "expires_at", Timestamp.from(Instant.now().minusSeconds(1))
        )).when(jdbc).queryForMap(anyString(), eq(versionId), eq(user.getId()));

        CvImportRollbackService service = new CvImportRollbackService(users, jdbc, cvStorage);
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.cancel(user, versionId)
        );

        assertEquals(410, error.getStatusCode().value());
    }

    @Test
    void aMissingVersionReturnsAnExplicitExpiredMessage() {
        User user = candidate();
        doReturn(Map.of(
                "id", 1L,
                "created_at", Timestamp.from(Instant.now().minusSeconds(9 * 86_400L)),
                "expires_at", Timestamp.from(Instant.now().minusSeconds(1))
        )).when(jdbc).queryForMap(org.mockito.ArgumentMatchers.contains("SELECT id, created_at"), eq(user.getId()));

        CvImportRollbackService service = new CvImportRollbackService(users, jdbc, cvStorage);
        Map<String, Object> status = service.cancelable(user);

        assertEquals(false, status.get("available"));
        assertEquals(true, status.get("expired"));
    }

    @Test
    void missingOrForeignVersionIsReportedAsUnavailable() {
        User user = candidate();
        org.mockito.Mockito.doThrow(new EmptyResultDataAccessException(1))
                .when(jdbc).queryForMap(anyString(), eq(123L), eq(user.getId()));

        CvImportRollbackService service = new CvImportRollbackService(users, jdbc, cvStorage);
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.cancel(user, 123L)
        );

        assertEquals(410, error.getStatusCode().value());
    }

    private User candidate() {
        User user = new User();
        user.setId(7L);
        user.setRole(Role.CANDIDAT);
        user.setFullName("Profil modifié");
        user.setSkills("JavaScript");
        return user;
    }
}
