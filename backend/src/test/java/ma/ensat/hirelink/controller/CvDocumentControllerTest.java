package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.AiUsageLog;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.AiCreditService;
import ma.ensat.hirelink.service.CvDocumentService;
import ma.ensat.hirelink.service.CvSectionParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CvDocumentControllerTest {

    @Test
    void refusesNonCandidateRoles() {
        CvDocumentService documents = mock(CvDocumentService.class);
        AiCreditService credits = mock(AiCreditService.class);
        CvDocumentController controller = new CvDocumentController(documents, credits);

        User recruiter = new User();
        recruiter.setRole(Role.RECRUTEUR);
        MockMultipartFile file = new MockMultipartFile(
                "file", "cv.pdf", "application/pdf", "x".getBytes(StandardCharsets.UTF_8));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.read(recruiter, file));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verifyNoInteractions(documents, credits);

        User admin = new User();
        admin.setRole(Role.ADMINISTRATEUR);
        ResponseStatusException exAdmin = assertThrows(ResponseStatusException.class,
                () -> controller.read(admin, file));
        assertEquals(HttpStatus.FORBIDDEN, exAdmin.getStatusCode());
    }

    @Test
    void reservesCreditAndOmitsFullTextFromResponse() throws Exception {
        CvDocumentService documents = mock(CvDocumentService.class);
        AiCreditService credits = mock(AiCreditService.class);
        CvDocumentController controller = new CvDocumentController(documents, credits);

        User candidate = new User();
        candidate.setId(3L);
        candidate.setRole(Role.CANDIDAT);

        AiUsageLog reservation = new AiUsageLog();
        when(credits.reserve(eq(candidate), eq("cv-extract"))).thenReturn(reservation);
        when(credits.status(candidate)).thenReturn(new AiCreditService.CreditStatus(
                "GRATUIT", "Gratuit", 0, 5, 1, 4, 1, 20, false, true));

        when(documents.read(any())).thenReturn(new CvDocumentService.ReadResult(
                "cv.pdf",
                "FULL SECRET CV TEXT THAT MUST NOT LEAK",
                "preview...",
                42,
                List.of("Java"),
                Map.of("skills", "Java"),
                List.<CvSectionParser.Experience>of(),
                "Extraction IA",
                "gemini"
        ));

        MockMultipartFile file = new MockMultipartFile(
                "file", "cv.pdf", "application/pdf", "pdf".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> body = controller.read(candidate, file);

        assertFalse(body.containsKey("text"));
        assertEquals("preview...", body.get("textPreview"));
        assertEquals(42, body.get("chars"));
        assertNotNull(body.get("sections"));
        assertNotNull(body.get("credits"));
        verify(credits).reserve(candidate, "cv-extract");
        verify(credits).settle(eq(reservation), any());
    }
}
