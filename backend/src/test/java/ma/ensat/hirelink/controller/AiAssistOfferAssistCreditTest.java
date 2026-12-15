package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.AiUsageLog;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.AiCreditService;
import ma.ensat.hirelink.service.HttpLlmProvider;
import ma.ensat.hirelink.service.LanguageCheckService;
import ma.ensat.hirelink.service.LlmProvider;
import ma.ensat.hirelink.service.OfferAssistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiAssistOfferAssistCreditTest {

    private AiCreditService credits;
    private HttpLlmProvider llm;
    private AiAssistController controller;
    private AiUsageLog reservation;
    private User recruiter;

    @BeforeEach
    void setUp() {
        credits = mock(AiCreditService.class);
        llm = mock(HttpLlmProvider.class);
        controller = new AiAssistController(credits, mock(LanguageCheckService.class), llm,
                new OfferAssistService(), mock(ma.ensat.hirelink.service.ApplicationService.class));
        reservation = new AiUsageLog();
        reservation.setCreditsSpent(1);
        when(credits.reserve(any(), eq("offer-assist"))).thenReturn(reservation);
        when(credits.status(any())).thenReturn(new AiCreditService.CreditStatus(
                "ACCES", "Acces", 0, 50, 1, 49, 1, 20, false, true));
        recruiter = new User();
        recruiter.setId(3L);
        recruiter.setRole(Role.RECRUTEUR);
    }

    @Test
    void successSettlesCredits() {
        when(llm.complete(anyString(), anyString())).thenReturn(
                new LlmProvider.LlmResult(
                        "{\"description\":\"Texte\",\"missions\":\"\",\"requiredSkills\":\"Java\","
                                + "\"niceToHaveSkills\":\"\",\"qualifications\":\"\",\"benefits\":\"\"}",
                        "openai", "gpt", 10, 20, true));
        Map<String, Object> out = controller.offerAssist(recruiter, new AiAssistController.OfferAssistRequest(
                "REFORMULATE", "Dev", "Ancien texte", "CDI", "Rabat", "HYBRID", "Java", null, null));
        assertTrue((Boolean) out.get("success"));
        assertNotNull(out.get("suggestion"));
        verify(credits).settle(eq(reservation), any());
        verify(credits, never()).release(any());
    }

    @Test
    void emptyLlmReleasesCredits() {
        when(llm.complete(anyString(), anyString())).thenReturn(
                new LlmProvider.LlmResult("", "openai", "gpt", 1, 0, false));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                controller.offerAssist(recruiter, new AiAssistController.OfferAssistRequest(
                        "CORRECT", "Dev", "Texte", null, null, null, null, null, null)));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, ex.getStatusCode());
        verify(credits).release(reservation);
        verify(credits, never()).settle(any(), any());
    }

    @Test
    void exceptionReleasesCredits() {
        when(llm.complete(anyString(), anyString())).thenThrow(new RuntimeException("down"));
        assertThrows(ResponseStatusException.class, () ->
                controller.offerAssist(recruiter, new AiAssistController.OfferAssistRequest(
                        "GENERATE", "Dev Java", "", "CDI", null, null, null, null, null)));
        verify(credits).release(reservation);
    }
}
