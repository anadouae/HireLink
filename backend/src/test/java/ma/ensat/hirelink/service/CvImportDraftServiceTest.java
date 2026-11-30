package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CvImportDraftServiceTest {

    @Test
    void updateWithoutExpectedUpdatedAtConflicts() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvStorage storage = mock(CvStorage.class);
        CvImportDraftService service = new CvImportDraftService(jdbc, storage);

        User candidate = new User();
        candidate.setId(9L);
        candidate.setRole(Role.CANDIDAT);

        Timestamp updated = Timestamp.from(Instant.parse("2026-11-23T10:00:00Z"));
        Map<String, Object> existing = new LinkedHashMap<>();
        existing.put("id", 1L);
        existing.put("updated_at", updated);
        existing.put("cv_file_name", null);
        existing.put("cv_storage_name", null);
        existing.put("status", "DRAFT");
        existing.put("step", "REVIEW");
        existing.put("payload_json", "{}");
        existing.put("expires_at", null);
        existing.put("created_at", updated);

        when(jdbc.queryForMap(anyString(), eq(9L))).thenReturn(existing);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.save(candidate, null, "{\"sections\":{}}", "REVIEW", null));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(jdbc, never()).update(startsWith("UPDATE"), any(), any(), any(), any(), any());
    }

    @Test
    void staleExpectedUpdatedAtConflicts() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvStorage storage = mock(CvStorage.class);
        CvImportDraftService service = new CvImportDraftService(jdbc, storage);

        User candidate = new User();
        candidate.setId(9L);
        candidate.setRole(Role.CANDIDAT);

        Timestamp updated = Timestamp.from(Instant.parse("2026-11-23T12:00:00Z"));
        Map<String, Object> existing = new LinkedHashMap<>();
        existing.put("id", 1L);
        existing.put("updated_at", updated);
        existing.put("cv_file_name", null);
        existing.put("cv_storage_name", null);
        existing.put("status", "DRAFT");
        existing.put("step", "REVIEW");
        existing.put("payload_json", "{}");
        existing.put("expires_at", null);
        existing.put("created_at", updated);

        when(jdbc.queryForMap(anyString(), eq(9L))).thenReturn(existing);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.save(candidate, null, "{\"sections\":{}}", "REVIEW",
                        "2026-11-23T10:00:00Z"));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void parseExpectedAcceptsIsoInstant() {
        Instant i = CvImportDraftService.parseExpected("2026-11-23T10:15:30Z");
        assertEquals(Instant.parse("2026-11-23T10:15:30Z"), i);
    }

    @Test
    void firstSaveInsertsWithoutLock() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CvStorage storage = mock(CvStorage.class);
        CvImportDraftService service = new CvImportDraftService(jdbc, storage);

        User candidate = new User();
        candidate.setId(9L);
        candidate.setRole(Role.CANDIDAT);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", 2L);
        row.put("updated_at", Timestamp.from(Instant.parse("2026-11-23T13:00:00Z")));
        row.put("cv_file_name", null);
        row.put("cv_storage_name", null);
        row.put("status", "DRAFT");
        row.put("step", "IMPORT");
        row.put("payload_json", "{}");
        row.put("expires_at", null);
        row.put("created_at", Timestamp.from(Instant.parse("2026-11-23T13:00:00Z")));

        when(jdbc.queryForMap(anyString(), eq(9L)))
                .thenThrow(new EmptyResultDataAccessException(1))
                .thenReturn(row)
                .thenReturn(row);

        Map<String, Object> result = service.save(candidate, null, "{}", "IMPORT", null);
        assertNotNull(result.get("draft"));
        verify(jdbc).update(contains("INSERT INTO cv_import_drafts"), eq(9L), isNull(), isNull(),
                eq("IMPORT"), eq("{}"));
    }
}
