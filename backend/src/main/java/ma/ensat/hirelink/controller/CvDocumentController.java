package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.AiUsageLog;
import ma.ensat.hirelink.model.Role;
import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.AiCreditService;
import ma.ensat.hirelink.service.CvDocumentService;
import ma.ensat.hirelink.service.LlmProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/cv")
@Tag(name = "Documents CV", description = "Fichiers et documents liés au CV.")
public class CvDocumentController {

    private final CvDocumentService documents;
    private final AiCreditService aiCredits;

    public CvDocumentController(CvDocumentService documents, AiCreditService aiCredits) {
        this.documents = documents;
        this.aiCredits = aiCredits;
    }

    @Operation(summary = "Read")
    @PostMapping(value = "/read", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> read(
            @AuthenticationPrincipal User user,
            @RequestPart("file") MultipartFile file
    ) {
        if (user == null || user.getRole() != Role.CANDIDAT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux candidats");
        }
        AiUsageLog reservation = aiCredits.reserve(user, "cv-extract");
        try {
            CvDocumentService.ReadResult result = documents.read(file);
            LlmProvider.LlmResult settleProbe = new LlmProvider.LlmResult(
                    result.extractionNote() == null ? "" : result.extractionNote(),
                    result.extractionProvider(),
                    "cv-extract",
                    result.chars(),
                    0,
                    true
            );
            aiCredits.settle(reservation, settleProbe);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("filename", result.filename());
            body.put("chars", result.chars());
            body.put("suggestedSkills", result.suggestedSkills());
            body.put("textPreview", result.textPreview());
            // Pas de texte intégral : uniquement l'aperçu et l'extraction structurée.
            body.put("sections", result.sections());
            body.put("experiences", result.experiences());
            body.put("extractionNote", result.extractionNote());
            body.put("provider", result.extractionProvider());
            AiCreditService.CreditStatus status = aiCredits.status(user);
            body.put("credits", Map.of(
                    "remaining", status.remaining(),
                    "limit", status.limit(),
                    "costPerAction", AiCreditService.COST_PER_ACTION
            ));
            return body;
        } catch (IllegalArgumentException e) {
            aiCredits.release(reservation);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (ResponseStatusException e) {
            aiCredits.release(reservation);
            throw e;
        } catch (Exception e) {
            aiCredits.release(reservation);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Lecture impossible. Vérifiez que le PDF contient du texte ou que le fichier DOCX est valide.");
        }
    }
}
