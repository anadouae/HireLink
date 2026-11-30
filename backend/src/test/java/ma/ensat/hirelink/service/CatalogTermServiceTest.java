package ma.ensat.hirelink.service;

import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CatalogTermServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CatalogTermService service = new CatalogTermService(jdbc);

    @Test
    void candidateSubmissionIsPendingAndDuplicatesAreNotReinserted() {
        when(jdbc.update(contains("INSERT IGNORE"), any(), any(), any(), anyLong()))
                .thenReturn(1, 0);
        when(jdbc.queryForObject(contains("SELECT status"), eq(String.class), any(), any()))
                .thenReturn("PENDING", "PENDING");
        User candidate = user(Role.CANDIDAT, 7L);

        Map<String, Object> first = service.submit(candidate, "job", "  Ingénieur   qualité ");
        Map<String, Object> duplicate = service.submit(candidate, "job", "Ingénieur qualité");

        assertEquals("PENDING", first.get("status"));
        assertEquals(Boolean.TRUE, first.get("submitted"));
        assertEquals(Boolean.FALSE, duplicate.get("submitted"));
        verify(jdbc, times(2)).update(contains("INSERT IGNORE"), any(), any(), any(), anyLong());
    }

    @Test
    void onlyCandidatesCanSubmitAndOnlyAdminsCanReview() {
        ResponseStatusException recruiterError = assertThrows(ResponseStatusException.class,
                () -> service.submit(user(Role.RECRUTEUR, 8L), "skill", "Rust"));
        ResponseStatusException reviewerError = assertThrows(ResponseStatusException.class,
                () -> service.review(1L, user(Role.CANDIDAT, 7L), "approve"));

        assertEquals(HttpStatus.FORBIDDEN, recruiterError.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, reviewerError.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    @Test
    void malformedTermsAreRejectedBeforeDatabaseAccess() {
        ResponseStatusException invalidKind = assertThrows(ResponseStatusException.class,
                () -> service.submit(user(Role.CANDIDAT, 7L), "arbitrary-sql", "value"));
        ResponseStatusException invalidLabel = assertThrows(ResponseStatusException.class,
                () -> service.submit(user(Role.CANDIDAT, 7L), "skill", "<x>"));

        assertEquals(HttpStatus.BAD_REQUEST, invalidKind.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, invalidLabel.getStatusCode());
        verifyNoInteractions(jdbc);
    }

    private static User user(Role role, long id) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return user;
    }
}
