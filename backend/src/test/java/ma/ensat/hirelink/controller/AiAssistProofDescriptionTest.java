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
 * T3 : la description d'un justificatif proposée par l'IA reste une proposition applicable,
 * réservée aux comptes qui déposent des preuves, et ne consomme un crédit que si elle existe.
 */
class AiAssistProofDescriptionTest {

    private AiCreditService credits;
    private HttpLlmProvider llm;
    private AiAssistController controller;
    private AiUsageLog reservation;
    private User expert;

    @BeforeEach
    void setUp() {
        credits = mock(AiCreditService.class);
        llm = mock(HttpLlmProvider.class);
        controller = new AiAssistController(credits, mock(LanguageCheckService.class), llm,
                new OfferAssistService(), mock(ma.ensat.hirelink.service.ApplicationService.class));
        reservation = new AiUsageLog();
        reservation.setCreditsSpent(1);
        when(credits.reserve(any(), eq("proof-description"))).thenReturn(reservation);
        when(credits.status(any())).thenReturn(new AiCreditService.CreditStatus(
                "ESSENTIEL", "Gratuit", 0, 5, 1, 4, 1, 20, false, true));
        expert = new User();
        expert.setId(11L);
        expert.setRole(Role.FORMATEUR);
    }

    private void answer(String text) {
        when(llm.complete(anyString(), anyString()))
                .thenReturn(new LlmProvider.LlmResult(text, "openai", "gpt", 20, 10, true));
    }

    private Map<String, Object> describe(String kind, String scope, String specialty, String detail) {
        return controller.proofDescription(expert,
                new AiAssistController.ProofDescriptionRequest(kind, scope, specialty, detail));
    }

    @Test
    void candidatRefuseSansReserverDeCredit() {
        candidate(expert);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> describe("DIPLOMA", "CASE", null, null));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void sansTypeNiPrecisionRefuseSansReserverDeCredit() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> describe("", "CASE", null, "   "));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void typeInconnuSansPrecisionRefuseSansReserverDeCredit() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> describe("PAS_UN_TYPE", "CASE", null, null));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(credits, never()).reserve(any(), anyString());
    }

    @Test
    void intituleProposeAppliqueSansMarkdownNiLigneSupplementaire() {
        answer("**Diplôme de Master en GRH.**\n\nExplication ajoutée par le modèle.");
        Map<String, Object> out = describe("DIPLOMA", "SPECIALTY", "CV", null);
        @SuppressWarnings("unchecked")
        Map<String, Object> suggestion = (Map<String, Object>) out.get("suggestion");
        assertEquals("PROOF_LABEL", suggestion.get("field"));
        assertEquals("Diplôme de Master en GRH", suggestion.get("text"));
        assertEquals(suggestion.get("text"), out.get("content"));
        assertEquals(200, out.get("maxLength"));
        assertEquals("Intitulé proposé", out.get("title"));
        verify(credits).settle(eq(reservation), any());
        verify(credits, never()).release(any());
    }

    @Test
    void precisionSeuleSuffitPourProposer() {
        answer("Attestation de formation continue");
        Map<String, Object> out = describe("", "CASE", null, "Attestation de formation continue");
        assertEquals("Attestation de formation continue",
                ((Map<?, ?>) out.get("suggestion")).get("text"));
        verify(credits).settle(eq(reservation), any());
    }

    @Test
    void reponseTropLongueBorneeALaLongueurDuChamp() {
        answer("a".repeat(260));
        Map<String, Object> out = describe("OTHER", "CASE", null, "Document divers");
        String text = (String) ((Map<?, ?>) out.get("suggestion")).get("text");
        assertEquals(200, text.length(), "la proposition tient dans le champ « Intitulé »");
    }

    @Test
    void reponseVideAnnuleLaReservation() {
        answer("   ");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> describe("RIB", "CASE", null, null));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, ex.getStatusCode());
        verify(credits).release(reservation);
        verify(credits, never()).settle(any(), any());
    }

    @Test
    void leTypeRecuEstTraduitEnFrancaisDansLInvite() {
        answer("Relevé d'identité bancaire");
        describe("RIB", "CASE", null, "Compte de l'entreprise");
        verify(llm).complete(anyString(),
                contains("Type de justificatif=Relevé d'identité bancaire"));
    }

    private static void candidate(User user) {
        user.setRole(Role.CANDIDAT);
    }
}
