package ma.ensat.hirelink.service;

import ma.ensat.hirelink.support.TestDocuments;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CvDocumentServiceTest {

    /** LLM factice : force le repli local (parser regex) pour les tests de lecture fichier. */
    private final CvDocumentService documents = new CvDocumentService(
            new CvAiExtractionService(
                    (system, user) -> new LlmProvider.LlmResult("not-json", "test", "test", 1, 1, true),
                    new com.fasterxml.jackson.databind.ObjectMapper()));

    @Test
    void extractsTextAndSectionsFromTextPdf() throws Exception {
        var result = documents.read(new MockMultipartFile(
                "file", "cv.pdf", "application/pdf", TestDocuments.textPdf()));

        assertTrue(result.text().contains("Candidate developer"));
        assertTrue(result.chars() > 20);
    }

    @Test
    void extractsTextFromDocxWithoutRunningExternalTools() throws Exception {
        var result = documents.read(new MockMultipartFile(
                "file", "cv.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docx("Candidate developer with experience in Java and product delivery.")));

        assertTrue(result.text().contains("Candidate developer"));
        assertTrue(result.suggestedSkills().contains("Java"));
    }

    @Test
    void rejectsScannedPdfImagesAndArbitraryFiles() {
        assertEquals("pdf", FileSignature.detect(scannedPdf()).ext());
        assertThrows(IllegalArgumentException.class, () -> documents.read(
                new MockMultipartFile("file", "scan.pdf", "application/pdf", scannedPdf())));
        assertThrows(IllegalArgumentException.class, () -> documents.read(
                new MockMultipartFile("file", "photo.png", "image/png", new byte[]{
                        (byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10})));
        assertThrows(IllegalArgumentException.class, () -> documents.read(
                new MockMultipartFile("file", "unknown.bin", "application/octet-stream", "not a CV".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void cvStorageAcceptsOnlyReadablePdfAndDocx() throws Exception {
        var root = java.nio.file.Files.createTempDirectory("hirelink-cv-test-");
        try {
            CvStorage storage = new CvStorage(root.toString());
            assertTrue(storage.save("profiles", "cv.pdf", TestDocuments.textPdf()).endsWith(".pdf"));
            assertTrue(storage.save("profiles", "cv.docx", docx("Candidate developer with experience in Java and product delivery.")).endsWith(".docx"));
            assertThrows(IllegalArgumentException.class, () -> storage.save("profiles", "scan.pdf", scannedPdf()));
            assertThrows(IllegalArgumentException.class, () -> storage.save("profiles", "photo.png", new byte[]{
                    (byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}));
        } finally {
            try (var files = java.nio.file.Files.walk(root)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        java.nio.file.Files.deleteIfExists(path);
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
            }
        }
    }

    private static byte[] docx(String text) throws Exception {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body><w:p><w:r><w:t>%s</w:t></w:r></w:p></w:body>
                </w:document>
                """.formatted(text);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml", "<Types/>");
            put(zip, "word/document.xml", xml);
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, String content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static byte[] scannedPdf() {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
