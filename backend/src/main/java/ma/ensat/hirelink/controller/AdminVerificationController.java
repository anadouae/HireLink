package ma.ensat.hirelink.controller;

import ma.ensat.hirelink.model.User;
import ma.ensat.hirelink.service.VerificationService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Administration : centre de vérification des organisations, représentants et experts.
 * Chaque décision est motivée, tracée dans l'historique et notifiée au titulaire.
 */
@PreAuthorize("hasRole('ADMINISTRATEUR')")
@RestController
@RequestMapping("/api/v1/admin/verification")
@Tag(name = "Admin — vérification", description = "Dossiers recruteurs et experts, preuves et spécialités.")
public class AdminVerificationController {

    private final VerificationService verification;

    public AdminVerificationController(VerificationService verification) {
        this.verification = verification;
    }

    @Operation(summary = "Indicateurs du centre de vérification")
    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return verification.adminOverview();
    }

    @Operation(summary = "Dossiers à examiner")
    @GetMapping("/cases")
    public List<Map<String, Object>> cases(@RequestParam(required = false) String status,
                                           @RequestParam(required = false) String type,
                                           @RequestParam(required = false) String q) {
        return verification.adminCases(status, type, q);
    }

    @Operation(summary = "Détail d'un dossier")
    @GetMapping("/cases/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return verification.adminDetail(id);
    }

    @Operation(summary = "Décision sur un dossier")
    @PostMapping("/cases/{id}/decision")
    public Map<String, Object> decideCase(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                          @RequestBody Map<String, Object> body) {
        return verification.decideCase(admin, id, text(body.get("decision")), text(body.get("reason")),
                checks(body.get("checks")));
    }

    @Operation(summary = "Lire un justificatif du dossier (aperçu sécurisé, journalisé)")
    @GetMapping("/evidence/{id}/file")
    public ResponseEntity<Resource> evidenceFile(@AuthenticationPrincipal User admin, @PathVariable Long id) {
        VerificationService.FileOut f = verification.evidenceFile(admin, id);
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(f.fileName() == null ? "justificatif" : f.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(f.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(f.resource());
    }

    @Operation(summary = "Décision sur un justificatif")
    @PostMapping("/evidence/{id}/decision")
    public Map<String, Object> decideEvidence(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                              @RequestBody Map<String, Object> body) {
        return verification.decideEvidence(admin, id, text(body.get("decision")), text(body.get("reason")));
    }

    @Operation(summary = "Décision sur une spécialité")
    @PostMapping("/specialties/{id}/decision")
    public Map<String, Object> decideSpecialty(@AuthenticationPrincipal User admin, @PathVariable Long id,
                                               @RequestBody Map<String, Object> body) {
        return verification.decideSpecialty(admin, id, text(body.get("decision")), text(body.get("reason")));
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> checks(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }
}
