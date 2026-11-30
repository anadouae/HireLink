package ma.ensat.hirelink.service;

import ma.ensat.hirelink.service.FileSignature.Kind;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
public class CvDocumentService {

    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final int MAX_EXPANDED_DOCX_BYTES = 2_000_000;
    private static final int MAX_TEXT_LENGTH = 12_000;
    /** Lexique de secours si l'IA ne renvoie pas de compétences. */
    private static final Set<String> SKILL_LEXICON = Set.of(
            "java", "spring", "spring boot", "mysql", "postgresql", "mongodb",
            "javascript", "typescript", "react", "angular", "vue", "node",
            "python", "django", "fastapi", "docker", "kubernetes", "git",
            "rest", "api", "html", "css", "sql", "hibernate", "jpa",
            "aws", "azure", "linux", "agile", "scrum", "figma", "excel",
            "power bi", "etl", "kafka", "redis", "graphql", "ci/cd"
    );

    public record ReadResult(
            String filename,
            String text,
            String textPreview,
            int chars,
            List<String> suggestedSkills,
            Map<String, String> sections,
            List<CvSectionParser.Experience> experiences,
            String extractionNote,
            String extractionProvider
    ) {}

    private final CvAiExtractionService aiExtraction;

    public CvDocumentService(CvAiExtractionService aiExtraction) {
        this.aiExtraction = aiExtraction;
    }

    public ReadResult read(MultipartFile file) throws Exception {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Fichier vide.");
        if (file.getSize() > MAX_BYTES) throw new IllegalArgumentException("CV trop volumineux (8 Mo maximum).");

        byte[] bytes = file.getBytes();
        Kind kind = FileSignature.detect(bytes);
        rejectUnlessPdfOrDocx(kind, file.getOriginalFilename());

        String text = kind == FileSignature.PDF ? extractPdf(bytes) : extractDocx(bytes);
        text = text == null ? "" : text.replace('\u0000', ' ').trim();
        if (letterCount(text) < 20) {
            if (kind == FileSignature.PDF) {
                throw new IllegalArgumentException(
                        "PDF refuse : aucun texte extractible (PDF scanne ou image integree). Utilisez un PDF texte ou un DOCX.");
            }
            throw new IllegalArgumentException("DOCX refuse : document vide ou sans texte lisible.");
        }
        String clipped = text.length() > MAX_TEXT_LENGTH ? text.substring(0, MAX_TEXT_LENGTH) : text;
        List<String> lexiconSkills = suggestSkills(clipped);
        CvAiExtractionService.ExtractionOutcome outcome = aiExtraction.extract(clipped, lexiconSkills);
        CvSectionParser.Parsed parsed = outcome.parsed();
        List<String> skills = skillsFrom(parsed, lexiconSkills);
        String safeName = FileSignature.safeName(file.getOriginalFilename());
        return new ReadResult(
                safeName,
                clipped,
                clipped.length() > 800 ? clipped.substring(0, 800) + "…" : clipped,
                clipped.length(),
                skills,
                parsed.sections(),
                parsed.experiences(),
                parsed.note(),
                outcome.provider()
        );
    }

    /** PDF texte ou DOCX uniquement — images, TXT, DOC binaire, etc. sont refuses. */
    static void rejectUnlessPdfOrDocx(Kind kind, String originalFilename) {
        String name = originalFilename == null ? "" : originalFilename.toLowerCase(Locale.ROOT).trim();
        if (name.endsWith(".doc") && !name.endsWith(".docx")) {
            throw new IllegalArgumentException("Format .doc (Word ancien) refuse. Enregistrez en .docx ou PDF texte.");
        }
        if (kind == FileSignature.PNG || kind == FileSignature.JPEG
                || kind == FileSignature.WEBP || kind == FileSignature.GIF) {
            throw new IllegalArgumentException(
                    "Images refusees (PNG, JPEG, WEBP, GIF). Importez uniquement un PDF texte ou un DOCX.");
        }
        if (kind == FileSignature.TEXT) {
            throw new IllegalArgumentException(
                    "Fichier texte (.txt) refuse. Importez uniquement un PDF texte ou un DOCX.");
        }
        if (kind != FileSignature.PDF && kind != FileSignature.DOCX) {
            throw new IllegalArgumentException(
                    "Format refuse. Seuls les fichiers PDF (texte selectionnable) et DOCX sont acceptes.");
        }
        if (!name.isBlank()) {
            if (kind == FileSignature.PDF && !name.endsWith(".pdf")) {
                throw new IllegalArgumentException("Extension incorrecte : un PDF doit se terminer par .pdf.");
            }
            if (kind == FileSignature.DOCX && !name.endsWith(".docx")) {
                throw new IllegalArgumentException("Extension incorrecte : un DOCX doit se terminer par .docx.");
            }
        }
    }

    private static List<String> skillsFrom(CvSectionParser.Parsed parsed, List<String> lexicon) {
        if (parsed != null && parsed.sections() != null) {
            String block = parsed.sections().getOrDefault("skills", "");
            if (block != null && !block.isBlank()) {
                List<String> fromAi = Arrays.stream(block.split("[,;|/\\n]+"))
                        .map(String::trim)
                        .filter(s -> !s.isBlank() && s.length() <= 80)
                        .distinct()
                        .limit(20)
                        .toList();
                if (!fromAi.isEmpty()) return fromAi;
            }
        }
        return lexicon == null ? List.of() : lexicon;
    }

    public static boolean hasReadablePdfText(byte[] bytes) {
        try {
            return letterCount(extractPdf(bytes)) >= 20;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean hasReadableDocxText(byte[] bytes) {
        try {
            return letterCount(extractDocx(bytes)) >= 20;
        } catch (Exception e) {
            return false;
        }
    }

    private static String extractPdf(byte[] bytes) throws Exception {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }

    private static String extractDocx(byte[] bytes) throws Exception {
        byte[] documentXml = null;
        int expanded = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (!"word/document.xml".equals(entry.getName())) {
                    zip.closeEntry();
                    continue;
                }
                ByteArrayOutputStream xml = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    expanded += read;
                    if (expanded > MAX_EXPANDED_DOCX_BYTES) {
                        throw new IllegalArgumentException("Le document DOCX est trop volumineux une fois décompressé.");
                    }
                    xml.write(buffer, 0, read);
                }
                documentXml = xml.toByteArray();
                break;
            }
        }
        if (documentXml == null) throw new IllegalArgumentException("Fichier DOCX invalide : document.xml absent.");
        return readWordXml(documentXml);
    }

    private static String readWordXml(byte[] bytes) throws Exception {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
        StringBuilder text = new StringBuilder();
        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes)) {
            XMLStreamReader reader = factory.createXMLStreamReader(input, StandardCharsets.UTF_8.name());
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String name = reader.getLocalName();
                        if ("tab".equals(name)) text.append('\t');
                        else if ("br".equals(name)) text.append('\n');
                    } else if (event == XMLStreamConstants.CHARACTERS) {
                        text.append(reader.getText());
                    } else if (event == XMLStreamConstants.END_ELEMENT
                            && "p".equals(reader.getLocalName())) {
                        text.append('\n');
                    }
                    if (text.length() > MAX_TEXT_LENGTH * 2) {
                        throw new IllegalArgumentException("Texte DOCX trop volumineux.");
                    }
                }
            } finally {
                reader.close();
            }
        }
        return text.toString();
    }

    private static int letterCount(String text) {
        if (text == null) return 0;
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) count++;
        }
        return count;
    }

    private static List<String> suggestSkills(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> found = new ArrayList<>();
        for (String skill : SKILL_LEXICON) {
            if (Pattern.compile("\\b" + Pattern.quote(skill) + "\\b", Pattern.CASE_INSENSITIVE)
                    .matcher(lower).find()) {
                found.add(Arrays.stream(skill.split(" "))
                        .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1))
                        .collect(Collectors.joining(" ")));
            }
        }
        return found.stream().distinct().limit(20).toList();
    }
}
