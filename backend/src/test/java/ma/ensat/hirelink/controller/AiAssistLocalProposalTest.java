package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.service.LlmProvider;
import ma.ensat.hirelink.service.LocalLlmProvider;
import ma.ensat.hirelink.service.OfferAssistService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Démonstration sans clé API : le repli local doit lui aussi sortir un texte applicable,
 * sinon le triptyque Accepter / Refuser / Régénérer afficherait une case vide au candidat.
 */
class AiAssistLocalProposalTest {

    private final LocalLlmProvider provider = new LocalLlmProvider();
    private final OfferAssistService offerAssist = new OfferAssistService();

    private String fallbackForHeadline(String skills, String roles, String level) {
        LlmProvider.LlmResult r = provider.complete(AiAssistController.profileSystemPrompt("HEADLINE"),
                AiAssistController.profilePrompt("HEADLINE", skills, roles, level, ""));
        return AiAssistController.cleanProposal(r.text(), "HEADLINE");
    }

    @Test
    void accrocheDuRepliLocalReprendUnMetierFourni() {
        assertEquals("Développeur Java", fallbackForHeadline("Java, SQL",
                "Développeur Java, Chef de projet", "Junior"));
    }

    @Test
    void accrocheDuRepliLocalSeReplieSurLesCompetences() {
        assertEquals("Analyste de données", fallbackForHeadline("Analyste de données, Python", " ", "Confirmé"));
    }

    @Test
    void presentationDuRepliLocalNeCiteQueLesDonneesDuProfil() {
        LlmProvider.LlmResult r = provider.complete(AiAssistController.profileSystemPrompt("PRESENTATION"),
                AiAssistController.profilePrompt("PRESENTATION", "Java, SQL", "Développeur Java", "Junior", ""));
        String text = AiAssistController.cleanProposal(r.text(), "PRESENTATION");
        assertEquals("Je vise Développeur Java. Mes compétences indiquées : Java, SQL. Niveau d'expérience : Junior.",
                text);
        assertTrue(text.length() <= 800);
    }

    @Test
    void missionsDuRepliLocalGardentLeTexteDuCandidatSansPuce() {
        String draft = "- Concevoir une API de suivi\n\n* Tester les endpoints";
        LlmProvider.LlmResult r = provider.complete(AiAssistController.profileSystemPrompt("EXPERIENCE"),
                AiAssistController.profilePrompt("EXPERIENCE", "Java", "Dev", "Junior", draft));
        String text = AiAssistController.cleanProposal(r.text(), "EXPERIENCE");
        assertEquals("Concevoir une API de suivi\nTester les endpoints", text);
    }

    @Test
    void intituleDuRepliLocalDepuisLeTitreFourni() {
        String prompt = offerAssist.userPrompt(OfferAssistService.Mode.TITLE,
                "developpeur java spring boot confirmé", "Description libre", "CDI", "Rabat",
                "HYBRID", "Java", "", "");
        LlmProvider.LlmResult r = provider.complete(offerAssist.systemPrompt(), prompt);
        String title = offerAssist.parseTitle(r.text(), "developpeur java spring boot confirmé", 160);
        assertEquals("developpeur java spring boot confirmé", title);
    }

    @Test
    void intituleDuRepliLocalDepuisLaDescriptionQuandLeTitreManque() {
        String prompt = offerAssist.userPrompt(OfferAssistService.Mode.TITLE,
                "", "Assistant RH, support aux managers\nDeuxième ligne ignorée", null, null,
                null, null, null, null);
        LlmProvider.LlmResult r = provider.complete(offerAssist.systemPrompt(), prompt);
        String title = offerAssist.parseTitle(r.text(), "", 160);
        assertEquals("Assistant RH, support aux managers", title);
        assertFalse(title.contains("Propose"), "l'instruction ne devient pas l'intitulé");
    }
}
