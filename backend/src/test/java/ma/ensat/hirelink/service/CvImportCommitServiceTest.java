package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class CvImportCommitServiceTest {

    @Test
    void refuseUnEtatInvalideAvantTouteEcriture() {
        UserRepository users = mock(UserRepository.class);
        CandidateCareerService career = mock(CandidateCareerService.class);
        CvStorage storage = mock(CvStorage.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvImportCommitService service = new CvImportCommitService(users, career, storage, mock(CandidateCvLibraryService.class), jdbc);
        User candidate = new User();
        candidate.setId(7L);
        candidate.setRole(Role.CANDIDAT);

        assertThrows(ResponseStatusException.class, () -> service.commit(candidate, null, """
                {"items":[{"id":"skills","status":"BROKEN"}]}
                """));
        verifyNoInteractions(users, career, storage, jdbc);
    }

    @Test
    void echecApresLeFichierNeLaisseAucuneModification() throws Exception {
        UserRepository users = mock(UserRepository.class);
        CandidateCareerService career = mock(CandidateCareerService.class);
        CvStorage storage = mock(CvStorage.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvImportCommitService service = new CvImportCommitService(users, career, storage, mock(CandidateCvLibraryService.class), jdbc);
        User candidate = new User();
        candidate.setId(7L);
        candidate.setRole(Role.CANDIDAT);
        candidate.setFullName("Avant");
        candidate.setSkills("Java");
        candidate.setSoughtRoles("Développeur Java");
        candidate.setCvFileName("ancien.pdf");
        candidate.setCvStorageName("profiles/ancien.pdf");

        when(storage.save(eq("profiles"), eq("nouveau.pdf"), any(byte[].class))).thenReturn("profiles/nouveau.pdf");
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "Échec du parcours"))
                .when(career).save(eq(candidate), anyMap());

        MockMultipartFile file = new MockMultipartFile(
                "file", "nouveau.pdf", "application/pdf", "pdf-test".getBytes(StandardCharsets.UTF_8));
        String payload = """
                {"profile":{"firstName":"Après","skills":"Java, Docker"},"career":{"experiences":[],"educations":[]},
                 "sections":{"skills":"Java, Docker"},"items":[{"id":"skills","status":"ACCEPTED"}]}
                """;

        assertThrows(ResponseStatusException.class, () -> service.commit(candidate, file, payload));
        verify(storage).delete("profiles/nouveau.pdf");
        verify(users, never()).save(candidate);
        verify(jdbc).update(any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                any(org.springframework.jdbc.support.KeyHolder.class));
    }

    @Test
    void refuseExperienceLevelHorsAllowlist() {
        CvImportCommitService service = new CvImportCommitService(
                mock(UserRepository.class), mock(CandidateCareerService.class),
                mock(CvStorage.class), mock(CandidateCvLibraryService.class), mock(JdbcTemplate.class));
        User candidate = candidate();
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.commit(candidate, null, """
                {"profile":{"experienceLevel":"Guru"},"career":{"experiences":[],"educations":[]},
                 "sections":{},"items":[]}
                """));
        assertTrue(ex.getReason() != null && ex.getReason().contains("experienceLevel"));
    }

    @Test
    void refuseWorkModeHorsAllowlist() {
        CvImportCommitService service = new CvImportCommitService(
                mock(UserRepository.class), mock(CandidateCareerService.class),
                mock(CvStorage.class), mock(CandidateCvLibraryService.class), mock(JdbcTemplate.class));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.commit(candidate(), null, """
                {"profile":{"workMode":"Sous-marin"},"career":{"experiences":[],"educations":[]},
                 "sections":{},"items":[]}
                """));
        assertTrue(ex.getReason() != null && ex.getReason().contains("workMode"));
    }

    @Test
    void refuseGenderHorsAllowlist() {
        CvImportCommitService service = new CvImportCommitService(
                mock(UserRepository.class), mock(CandidateCareerService.class),
                mock(CvStorage.class), mock(CandidateCvLibraryService.class), mock(JdbcTemplate.class));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.commit(candidate(), null, """
                {"profile":{"gender":"Autre"},"career":{"experiences":[],"educations":[]},
                 "sections":{},"items":[]}
                """));
        assertTrue(ex.getReason() != null && ex.getReason().contains("gender"));
    }

    @Test
    void refuseTelephoneInvalide() {
        CvImportCommitService service = new CvImportCommitService(
                mock(UserRepository.class), mock(CandidateCareerService.class),
                mock(CvStorage.class), mock(CandidateCvLibraryService.class), mock(JdbcTemplate.class));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> service.commit(candidate(), null, """
                {"profile":{"phone":"abc"},"career":{"experiences":[],"educations":[]},
                 "sections":{},"items":[]}
                """));
        assertTrue(ex.getReason() != null && ex.getReason().toLowerCase().contains("t\u00e9l\u00e9phone"));
    }

    @Test
    void refuseSectionsTropVolumineuses() {
        CvImportCommitService service = new CvImportCommitService(
                mock(UserRepository.class), mock(CandidateCareerService.class),
                mock(CvStorage.class), mock(CandidateCvLibraryService.class), mock(JdbcTemplate.class));
        String fat = "x".repeat(CvImportCommitService.MAX_SECTIONS_JSON_CHARS);
        String payload = "{\"profile\":{},\"career\":{\"experiences\":[],\"educations\":[]},"
                + "\"sections\":{\"blob\":\"" + fat + "\"},\"items\":[]}";
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.commit(candidate(), null, payload));
        assertTrue(ex.getReason() != null && ex.getReason().toLowerCase().contains("volumineuses"));
    }

    @Test
    void remplacementConserveAncienFichierDansBibliotheque() throws Exception {
        UserRepository users = mock(UserRepository.class);
        CandidateCareerService career = mock(CandidateCareerService.class);
        CvStorage storage = mock(CvStorage.class);
        CandidateCvLibraryService library = mock(CandidateCvLibraryService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvImportCommitService service = new CvImportCommitService(users, career, storage, library, jdbc);

        User candidate = candidate();
        candidate.setCvFileName("ancien.pdf");
        candidate.setCvStorageName("profiles/ancien.pdf");
        candidate.setFullName("Sara Test");
        candidate.setSkills("Java");
        candidate.setSoughtRoles("Dev");

        when(storage.save(eq("profiles"), eq("nouveau.pdf"), any(byte[].class)))
                .thenReturn("profiles/nouveau.pdf");
        when(jdbc.update(any(org.springframework.jdbc.core.PreparedStatementCreator.class),
                any(org.springframework.jdbc.support.KeyHolder.class))).thenAnswer(inv -> {
            org.springframework.jdbc.support.KeyHolder kh = inv.getArgument(1);
            java.util.Map<String, Object> keys = new java.util.HashMap<>();
            keys.put("GENERATED_KEY", 42L);
            ((org.springframework.jdbc.support.GeneratedKeyHolder) kh).getKeyList().add(keys);
            return 1;
        });

        MockMultipartFile file = new MockMultipartFile(
                "file", "nouveau.pdf", "application/pdf", "pdf-new".getBytes(StandardCharsets.UTF_8));
        String payload = """
                {"profile":{"firstName":"Sara","lastName":"Test","skills":"Java","soughtRoles":"Dev"},
                 "career":{"experiences":[],"educations":[]},"sections":{"skills":"Java"},"items":[]}
                """;

        service.commit(candidate, file, payload);

        verify(library).retainCurrentProfileCv(candidate);
        verify(storage).save(eq("profiles"), eq("nouveau.pdf"), any(byte[].class));
        verify(storage, never()).delete(any());
        verify(library).syncPrimaryFromUser(candidate);
        verify(users).save(candidate);
        assertEquals("profiles/nouveau.pdf", candidate.getCvStorageName());
        assertEquals("nouveau.pdf", candidate.getCvFileName());
    }

    private static User candidate() {
        User candidate = new User();
        candidate.setId(7L);
        candidate.setRole(Role.CANDIDAT);
        return candidate;
    }
}
