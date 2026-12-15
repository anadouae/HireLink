package ma.ensat.hirelink.support;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;

public final class TestDocuments {

    private TestDocuments() {}

    public static byte[] textPdf() {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            try (PDPageContentStream content = new PDPageContentStream(document, document.getPage(0))) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 750);
                content.showText("Candidate developer with experience in Java and product delivery.");
                content.endText();
            }
            document.save(output);
            return output.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create test PDF", e);
        }
    }

    /**
     * Justificatif de vérification professionnelle : un vrai document, jamais un lien. Le centre refuse
     * toute preuve sans fichier sauf LinkedIn et portfolio, qui sont des pages publiques.
     */
    public static org.springframework.mock.web.MockMultipartFile evidence(String name) {
        return new org.springframework.mock.web.MockMultipartFile("file", name + ".pdf", "application/pdf", textPdf());
    }
}
