package ma.ensat.hirelink.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiAssistCvSanitizeTest {

    @Test
    void sanitizeCvTextStripsControlsAndCapsLength() {
        String dirty = "A\u0000B\r\nC" + "x".repeat(5000);
        String clean = AiAssistController.sanitizeCvText(dirty);
        assertFalse(clean.contains("\u0000"));
        assertFalse(clean.contains("\r"));
        assertTrue(clean.startsWith("A"));
        assertTrue(clean.contains("C"));
        assertTrue(clean.length() <= 4000);
    }

    @Test
    void constrainSummaryOutputStripsMarkdownAndCapsLength() {
        String raw = "## Titre\n**gras** " + "y".repeat(3000);
        String out = AiAssistController.constrainSummaryOutput(raw);
        assertFalse(out.startsWith("##"));
        assertFalse(out.contains("**"));
        assertTrue(out.length() <= 2502);
        assertTrue(out.length() < raw.length());
        assertFalse(out.contains("##"));
    }
}
