package ma.ensat.hirelink.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class OfferAssistServiceTest {

    private final OfferAssistService service = new OfferAssistService();

    @Test
    void parseModeAliases() {
        assertEquals(OfferAssistService.Mode.GENERATE, service.parseMode("generer"));
        assertEquals(OfferAssistService.Mode.CORRECT, service.parseMode("CORRECT"));
        assertEquals(OfferAssistService.Mode.STRUCTURE, service.parseMode("structurer"));
        assertEquals(OfferAssistService.Mode.REFORMULATE, service.parseMode(null));
    }

    @Test
    void parseSuggestionFromJson() {
        String raw = "{\"description\":\"Dev Java\",\"missions\":\"API\",\"requiredSkills\":\"Java,Spring\","
                + "\"niceToHaveSkills\":\"Docker\",\"qualifications\":\"Bac+5\",\"benefits\":\"Mutuelle\"}";
        Map<String, Object> m = service.parseSuggestion(raw, "");
        assertTrue(String.valueOf(m.get("description")).contains("Dev Java"));
        assertEquals("API", m.get("missions"));
        assertEquals("Java,Spring", m.get("requiredSkills"));
        assertEquals("Mutuelle", m.get("benefits"));
    }

    @Test
    void systemPromptForbidsInvention() {
        String p = service.systemPrompt().toLowerCase();
        assertTrue(p.contains("interdit") || p.contains("invent"));
        assertTrue(p.contains("salaire"));
    }

    @Test
    void localFallbackProducesOfferJson() {
        LocalLlmProvider local = new LocalLlmProvider();
        var llm = local.complete(service.systemPrompt(),
                service.userPrompt(OfferAssistService.Mode.REFORMULATE,
                        "Dev Java", "Poste Java Spring a Casablanca.", "CDI", "Casablanca",
                        "HYBRID", "Java", "", ""));
        assertNotNull(llm.text());
        Map<String, Object> sug = service.parseSuggestion(llm.text(), "Poste Java Spring a Casablanca.");
        assertFalse(String.valueOf(sug.get("description")).isBlank());
        assertFalse(String.valueOf(sug.get("description")).toLowerCase().contains("50000"));
    }
}
