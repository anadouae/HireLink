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

/**
 * T3 : une proposition IA doit être applicable telle quelle et ne jamais consommer de crédit
 * quand elle ne peut pas exister (champ inconnu, donnée manquante).
 */
class AiAssistProfileProposalTest {

    private AiCreditService credits;
    private HttpLlmProvider llm;
    private AiAssistController controller;
    private AiUsageLog reservation;
    private User candidate;

    @BeforeEach
    void setUp() {
        credits = mock(AiCreditService.class);
        llm = mock(HttpLlmProvider.class);
        controller = new AiAssistController(credits, mock(LanguageCheckService.class), llm,
                new OfferAssistService(), mock(ma.ensat.hirelink.service.ApplicationService.class));
        reservation = new AiUsageLog();
        reservation.setCreditsSpent(1);
        when(credits.reserve(any(), eq("profile-rewrite"))).thenReturn(reservation);
        when(credits.status(any())).thenReturn(new AiCreditService.CreditStatus(
                "ACCES", "Acces", 0, 50, 1, 49, 1, 20, false, true));
        candidate = new User();
        candidate.setId(7L);
        candidate.setRole(Role.CANDIDAT);
        candidate.setSkills("Java, SQL");
        candidate.setSoughtRoles("Développeur Java");
        candidate.setExperienceLevel("Junior");
    }

    private void answer(String text) {
        when(llm.complete(anyString(), anyString()))
                .thenReturn(new LlmProvider.LlmResult(text, "openai", "gpt", 20, 10, true));
    }

    private Map<String, Object> propose(String field, String draft) {
        return controller.profileRewrite(candidate,
                new AiAssistController.ProfileRewriteRequest(null, null, null, draft, field));
    }

    @Test
    void champInconnuRefuseSansReserverDeCredit() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> propose("SALARY", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void missionsVidesRefuseesSansCredit() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> propose("EXPERIENCE", "   "));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void accrocheSansDonneesDuProfilRefuseeSansCredit() {
        candidate.setSkills("");
        candidate.setSoughtRoles(" ");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> propose("HEADLINE", null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void accrocheProposeeEstUnTexteApplicable() {
        answer("\n**« Développeur Java junior »**\n\net une explication qui ne doit pas suivre.");
        Map<String, Object> out = propose("HEADLINE", null);
        @SuppressWarnings("unchecked")
        Map<String, Object> suggestion = (Map<String, Object>) out.get("suggestion");
        assertEquals("HEADLINE", suggestion.get("field"));
        assertEquals("Développeur Java junior", suggestion.get("text"));
        assertEquals(suggestion.get("text"), out.get("content"));
        assertEquals(120, out.get("maxLength"));
        assertTrue(String.valueOf(out.get("title")).contains("ccroche"));
        verify(credits).settle(eq(reservation), any());
        verify(credits, never()).release(any());
    }

    @Test
    void presentationNettoyeEtBorneeALaLongueurDuChamp() {
        answer("Présentation : " + "a".repeat(900));
        Map<String, Object> out = propose("PRESENTATION", null);
        String text = (String) ((Map<?, ?>) out.get("suggestion")).get("text");
        assertEquals(800, text.length(), "la proposition tient dans le champ");
        assertFalse(text.startsWith("Présentation"), "l'étiquette de section est retirée");
    }

    @Test
    void modeConseilsGardeLeTexteBrutSansProposition() {
        answer("Ajoutez un chiffre concret.");
        Map<String, Object> out = propose(null, null);
        assertEquals("Ajoutez un chiffre concret.", out.get("content"));
        assertFalse(out.containsKey("suggestion"), "le mode conseils ne propose rien à appliquer");
        verify(credits).settle(eq(reservation), any());
    }

    @Test
    void reponseVideAnnuleLaReservation() {
        answer("   ");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> propose("HEADLINE", null));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, ex.getStatusCode());
        verify(credits).release(reservation);
        verify(credits, never()).settle(any(), any());
    }

    @Test
    void intituleOffreProposeDepuisUneReponseEnTexteLibre() {
        answer("- Développeur Java confirmé");
        Map<String, Object> out = controller.offerAssist(recruiter(),
                new AiAssistController.OfferAssistRequest(
                        "TITLE", "dev java", "Description", "CDI", null, null, null, null, null));
        @SuppressWarnings("unchecked")
        Map<String, Object> suggestion = (Map<String, Object>) out.get("suggestion");
        assertEquals("Développeur Java confirmé", suggestion.get("title"));
        assertTrue(String.valueOf(out.get("title")).contains("Intitulé"));
        verify(credits).settle(eq(reservation), any());
    }

    @Test
    void intituleJsonRecupereEtBorneALaLongueurDuChamp() {
        answer("{\"title\": \"# Développeur Java Spring Boot senior back end\"}");
        Map<String, Object> out = controller.offerAssist(recruiter(),
                new AiAssistController.OfferAssistRequest(
                        "TITLE", "dev", "Description", null, null, null, null, null, null));
        String title = (String) ((Map<?, ?>) out.get("suggestion")).get("title");
        assertEquals("Développeur Java Spring Boot senior back end", title);

        answer("{\"title\": \"" + "x".repeat(200) + "\"}");
        Map<String, Object> longOut = controller.offerAssist(recruiter(),
                new AiAssistController.OfferAssistRequest(
                        "TITLE", "dev", "Description", null, null, null, null, null, null));
        String bounded = (String) ((Map<?, ?>) longOut.get("suggestion")).get("title");
        assertEquals(160, bounded.length(), "la proposition tient dans le champ du titre");
    }

    private User recruiter() {
        when(credits.reserve(any(), eq("offer-assist"))).thenReturn(reservation);
        User recruiter = new User();
        recruiter.setId(3L);
        recruiter.setRole(Role.RECRUTEUR);
        return recruiter;
    }
}
